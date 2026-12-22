package com.nia.studio.logic

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

const val EDITOR_TAB = "    "
val EDITOR_SYMBOLS = listOf("{", "}", "[", "]", "(", ")", ";", "\"", "'", "=")

data class EditSnapshot(val text: String, val start: Int, val end: Int)

/** 실행 취소 기록. 빠르게 이어 친 글자는 한 단계로 묶는다. */
class EditHistory(initial: EditSnapshot) {
    private val undo = ArrayDeque<EditSnapshot>()
    private val redo = ArrayDeque<EditSnapshot>()
    private var lastTypedAt = Long.MIN_VALUE

    var current = initial
        private set
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    /** @param typing 키보드 입력이면 true. 툴바 입력은 항상 독립된 단계로 남긴다. */
    fun record(next: EditSnapshot, now: Long, typing: Boolean = true) {
        if (next.text == current.text) {
            if (next != current) lastTypedAt = Long.MIN_VALUE // 커서를 옮기면 묶음을 끊는다.
            current = next
            return
        }
        // 한글 조합은 길이가 그대로이거나 한 글자만 달라진다. 붙여넣기는 더 크게 달라진다.
        val small = abs(next.text.length - current.text.length) <= 1 && !next.text.endsWithNewLineAt(next.start)
        val merge = typing && small && undo.isNotEmpty() && lastTypedAt != Long.MIN_VALUE && now - lastTypedAt < MERGE_MS
        if (!merge) undo.addLast(current)
        while (undo.size > MAX_STEPS || (undo.size > 1 && undo.sumOf { it.text.length } > MAX_CHARS)) undo.removeFirst()
        redo.clear()
        current = next
        lastTypedAt = if (typing && small) now else Long.MIN_VALUE
    }

    fun undo(): EditSnapshot? = move(undo, redo)

    fun redo(): EditSnapshot? = move(redo, undo)

    private fun move(from: ArrayDeque<EditSnapshot>, to: ArrayDeque<EditSnapshot>): EditSnapshot? {
        val target = from.removeLastOrNull() ?: return null
        to.addLast(current)
        current = target
        lastTypedAt = Long.MIN_VALUE
        return target
    }

    private fun String.endsWithNewLineAt(cursor: Int) = cursor in 1..length && this[cursor - 1] == '\n'

    private companion object {
        const val MERGE_MS = 700L
        const val MAX_STEPS = 200
        const val MAX_CHARS = 4_000_000
    }
}

/** 선택 영역을 text로 바꾸고 커서를 그 뒤에 둔다. */
fun EditSnapshot.insert(insertion: String): EditSnapshot {
    val from = minOf(start, end)
    val cursor = from + insertion.length
    return EditSnapshot(text.replaceRange(from, maxOf(start, end), insertion), cursor, cursor)
}

fun lineNumbers(text: String): String = (1..text.count { it == '\n' } + 1).joinToString("\n")

/** 콘솔에서 실행할 수 있으면 실행기 이름, 아니면 null. */
fun consoleRuntime(language: String): String? = when (language) {
    "python", "py", "python3" -> "python"
    "javascript", "js", "mjs", "node" -> "javascript"
    else -> null
}

fun artifactFileName(language: String, now: LocalDateTime): String {
    val extension = when (language) {
        "python", "py", "python3" -> "py"
        "javascript", "js", "mjs", "node", "threejs" -> "js"
        "typescript", "ts" -> "ts"
        "html", "htm" -> "html"
        "c++", "cpp", "cc" -> "cpp"
        "csharp", "cs" -> "cs"
        "bash", "sh", "shell", "zsh", "console" -> "sh"
        "asm", "nasm", "assembly", "x86asm" -> "asm"
        "kotlin", "kt" -> "kt"
        "rust", "rs" -> "rs"
        "markdown", "md" -> "md"
        "yaml", "yml" -> "yml"
        else -> language.takeIf { it.matches(Regex("[a-z0-9]{1,8}")) && it != "text" && it != "plaintext" } ?: "txt"
    }
    return "artifact_${now.format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))}.$extension"
}

object ErrorAnalysis {
    const val INSTRUCTION =
        "다음 에러 로그의 근본 원인을 1줄로 요약하고, 불필요한 서론 없이 수정된 해결 코드만 즉시 제시하라"
    private const val MAX_LOG = 8000

    fun fromLog(log: String): String = "$INSTRUCTION\n\n${block(log)}"

    fun fromCode(language: String, code: String, log: String): String =
        "$INSTRUCTION\n\n[코드]\n${fencedAs(code, language)}\n\n[에러 로그]\n${block(log)}"

    /** 오류의 핵심은 보통 끝에 있으므로 길면 앞부분을 버린다. */
    private fun block(log: String): String {
        val text = log.trim('\n')
        return fencedAs(if (text.length > MAX_LOG) "(앞부분 생략)\n" + text.takeLast(MAX_LOG) else text, "")
    }
}
