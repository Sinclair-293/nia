package com.nodus.app.logic

sealed interface Segment {
    data class Text(val text: String) : Segment

    /** closed=false이면 아직 스트리밍 중이라 닫는 펜스가 오지 않은 블록이다. */
    data class Code(val language: String, val code: String, val closed: Boolean) : Segment
}

private class FenceOpen(val indent: Int, val mark: String, val info: String)

/** 코드 블록을 여는 줄이면 그 내용. 기기의 정규식 엔진(ICU)은 수십만 번 되풀이하는 글에서 예외를 던지므로 직접 읽는다. */
private fun fenceOpen(line: String): FenceOpen? {
    val content = line.trimStart()
    val first = content.firstOrNull()?.takeIf { it == '`' || it == '~' } ?: return null
    val mark = content.takeWhile { it == first }
    val info = content.drop(mark.length)
    return if (mark.length < 3 || '`' in info) null else FenceOpen(line.length - content.length, mark, info.trim())
}

fun parseSegments(markdown: String): List<Segment> {
    val result = mutableListOf<Segment>()
    val buffer = mutableListOf<String>()
    var fence: String? = null
    var indent = 0
    var language = ""

    fun flushText() {
        val text = buffer.joinToString("\n").trim('\n')
        if (text.isNotBlank()) result += Segment.Text(text)
        buffer.clear()
    }

    fun flushCode(closed: Boolean) {
        result += Segment.Code(language, buffer.joinToString("\n"), closed)
        buffer.clear()
    }

    for (line in markdown.replace("\r\n", "\n").split("\n")) {
        val open = fence
        if (open == null) {
            val opened = fenceOpen(line)
            if (opened != null) {
                flushText()
                indent = opened.indent
                fence = opened.mark
                language = opened.info.substringBefore(' ').lowercase()
            } else {
                buffer += line
            }
        } else {
            val trimmed = line.trim()
            if (trimmed.length >= open.length && trimmed.all { it == open[0] }) {
                flushCode(closed = true)
                fence = null
            } else {
                // 목록 안의 코드 블록은 여는 펜스만큼 들여쓰기를 제거한다.
                val leading = line.takeWhile { it == ' ' || it == '\t' }.length
                buffer += line.drop(minOf(indent, leading))
            }
        }
    }
    if (fence != null) flushCode(closed = false) else flushText()
    return result
}

object ArtifactPreview {
    private const val THREE = "https://cdn.jsdelivr.net/npm/three@0.170.0"
    private val threeImport = Regex("""import\s+\*\s+as\s+THREE\b""")
    private val closingScript = Regex("</(script)", RegexOption.IGNORE_CASE)
    private const val VIEWPORT = """<meta name="viewport" content="width=device-width, initial-scale=1">"""

    /** WebView에 넣을 HTML 문서. 미리보기를 할 수 없는 언어면 null이다. */
    fun document(language: String, code: String): String? {
        val head = code.trimStart().take(200).lowercase()
        return when {
            head.startsWith("<!doctype html") || head.startsWith("<html") -> code
            head.startsWith("<svg") || language == "svg" -> wrap(code)
            language == "html" || language == "htm" ->
                if (code.contains("<html", ignoreCase = true)) code else wrap(code)
            language in setOf("js", "javascript", "mjs", "threejs") -> wrapScript(code)
            else -> null
        }
    }

    private fun wrap(body: String) =
        """<!DOCTYPE html><html><head><meta charset="utf-8">$VIEWPORT</head><body>$body</body></html>"""

    private fun wrapScript(code: String): String {
        val import = if (threeImport.containsMatchIn(code)) "" else "import * as THREE from 'three';\n"
        // <!--와 <script가 함께 있으면 HTML 해석기가 마지막 </script>까지 코드로 읽어 아무것도 실행되지 않는다.
        val opened = if (code.contains("<script", ignoreCase = true)) code.replace("<!--", "<\\!--") else code
        val safe = closingScript.replace(opened) { "<\\/" + it.groupValues[1] }
        return """<!DOCTYPE html><html><head><meta charset="utf-8">$VIEWPORT
<style>html,body{margin:0;height:100%;background:#000;color:#f0f1f2}canvas{display:block}</style>
<script type="importmap">{"imports":{"three":"$THREE/build/three.module.js","three/addons/":"$THREE/examples/jsm/"}}</script>
</head><body><script type="module">
$import$safe
</script></body></html>"""
    }
}
