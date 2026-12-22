package com.nodus.app.logic

/**
 * 화면에 보이지 않는 문자. 코드에 섞이면 보이는 순서와 실행되는 순서가 달라지거나(Trojan Source, CVE-2021-42574)
 * 없는 것처럼 보이는 이름이나 데이터를 숨길 수 있다.
 * - 글자 방향 제어: U+061C, U+200E~F, U+202A~E, U+2066~9
 * - 폭이 없거나 빈칸으로 보이는 문자: U+00AD, U+115F~1160, U+180E, U+200B, U+2060~F, U+3164, U+FFA0
 * - 보이지 않는 선택자와 태그: U+FE00~D, U+E0000~E03FF
 *
 * 파일 맨 앞의 BOM(U+FEFF)과 이모지를 잇는 U+200D는 정상적으로도 쓰이므로 뺀다.
 */
private val hidden = Regex(
    """[\u00AD\u061C\u115F\u1160\u180E\u200B\u200E\u200F\u202A-\u202E\u2060-\u206F\u3164\uFE00-\uFE0D\uFFA0\x{E0000}-\x{E03FF}]""" +
        """|(?<=[\x00-\x7F])[\u200C\u200D]|(?!\A)\uFEFF""",
)

fun hiddenCount(code: String): Int = if (isPlain(code)) 0 else hidden.findAll(code).count()

/** 보이지 않는 문자를 ‹U+202E›처럼 적는다. */
fun revealHidden(code: String): String =
    if (isPlain(code)) code else hidden.replace(code) { "‹U+%04X›".format(it.value.codePointAt(0)) }

/** 편집기처럼 글자 수가 달라지면 안 되는 곳에서 쓴다. */
fun maskHidden(code: String): String =
    if (isPlain(code)) code else hidden.replace(code) { "\uFFFD".repeat(it.value.length) }

private fun isPlain(code: String) = code.all { it < '\u0080' }

private val shownHost = Regex("""^(?:https?://(?:www\.)?|www\.)([^\s/\\?#:@]+)|^([\w-]+(?:\.[\w-]+)*\.(?:com|org|net|io|dev|app|ai|kr|gov|edu|mil))(?=/|$)""", RegexOption.IGNORE_CASE)
private val realHost = Regex("""^https?://(?:[^/\\?#]*@)?(?:www\.)?([^/\\?#:]+)""", RegexOption.IGNORE_CASE)

/** 링크에 쓸 글. 다른 사이트의 주소처럼 보이는 글이면 실제로 열리는 사이트를 덧붙인다. */
fun linkText(label: String, url: String): String {
    val shown = shownHost.find(label.trim())?.let { it.groupValues[1] + it.groupValues[2] } ?: return label
    val real = realHost.find(url)?.groupValues?.get(1) ?: return label
    return if (shown.removePrefix("www.").equals(real, ignoreCase = true)) label else "$label ($real)"
}
