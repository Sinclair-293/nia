package com.nodus.app.logic

import java.text.Normalizer

/**
 * 화면에 보이지 않는 문자. 코드에 섞이면 보이는 순서와 실행되는 순서가 달라지거나(Trojan Source, CVE-2021-42574)
 * 없는 것처럼 보이는 이름이나 데이터를 숨길 수 있다.
 * - 줄바꿈: 뒤에 \n이 없는 \r, U+2028~9. 화면에서는 한 줄이지만 Python과 JavaScript는 줄이 끝난 것으로 보아,
 *   주석처럼 보이는 줄의 뒷부분이 실행된다.
 * - 제어 문자: U+0000~1F, U+007F~9F. ESC는 터미널에 붙여 넣으면 명령이 된다. 탭, 줄바꿈과 옛 소스의 쪽 나눔(\f)은 뺀다.
 * - 글자 방향 제어: U+061C, U+200E~F, U+202A~E, U+2066~9
 * - 폭이 없거나 빈칸으로 보이는 문자: U+00AD, U+034F, U+115F~1160, U+17B4~5, U+180B~F, U+200B, U+2060~F, U+3164, U+FFA0, U+1D173~A
 * - 보이지 않는 선택자와 태그: U+FE00~D, U+E0000~E03FF
 *
 * 파일 맨 앞의 BOM(U+FEFF)과 이모지를 잇는 U+200D는 정상적으로도 쓰이므로 뺀다.
 */
private val hidden = Regex(
    """[\x00-\x08\x0B\x0E-\x1F\x7F-\x9F\u00AD\u034F\u061C\u115F\u1160\u17B4\u17B5\u180B-\u180F\u200B\u200E\u200F\u2028-\u202E""" +
        """\u2060-\u206F\u3164\uFE00-\uFE0D\uFFA0\x{1D173}-\x{1D17A}\x{E0000}-\x{E03FF}]""" +
        """|\r(?!\n|\z)|(?<=[\x00-\x7F])[\u200C\u200D]|(?!\A)\uFEFF""",
)

fun hiddenCount(code: String): Int = if (isPlain(code)) 0 else hidden.findAll(code).count()

/** 보이지 않는 문자를 ‹U+202E›처럼 적는다. */
fun revealHidden(code: String): String =
    if (isPlain(code)) code else hidden.replace(code) { "‹U+%04X›".format(it.value.codePointAt(0)) }

/**
 * 셸 명령에서는 정상적인 글에 쓰이는 것도 숨은 문자로 본다. 모든 \r과 쪽 나눔, 폭이 없는 문자, 그리고 빈칸처럼 보이지만
 * 셸이 단어의 일부로 읽는 특수한 공백이다.
 */
private val hiddenInCommand = Regex("""${hidden.pattern}|[\x0C\r\u00A0\u1680\u2000-\u200D\u202F\u205F\u2800\u3000\uFEFF]|(?<=[\x00-\x7F])[\uFE0E\uFE0F](?!\u20E3)""")

fun hasHiddenInCommand(command: String): Boolean = !isPlain(command) && hiddenInCommand.containsMatchIn(command)

/** 허락받을 명령을 보여 주는 글. 숨은 문자와 함께 줄바꿈과 탭도 표시해, 화면 너비 때문에 넘어간 줄과 구분한다. */
fun revealCommand(command: String): String = hiddenInCommand.replace(command) { "‹U+%04X›".format(it.value.codePointAt(0)) }
    .replace("\t", "⇥\t").replace("\n", "↵\n")

/** 편집기처럼 글자 수가 달라지면 안 되는 곳에서 쓴다. */
fun maskHidden(code: String): String =
    if (isPlain(code)) code else hidden.replace(code) { "\uFFFD".repeat(it.value.length) }

private fun isPlain(code: String) = code.all { it in ' '..'~' || it == '\n' || it == '\t' }

/** 파일 이름(main.rs, setup.py)과 섞이지 않게, 두 글자 도메인은 흔한 것만 본다. */
private const val DOMAINS =
    "com|org|net|io|dev|app|ai|gov|edu|mil|info|biz|xyz|online|site|top|cloud|tech|shop|page|live|link|" +
        "kr|jp|cn|tw|hk|sg|uk|de|fr|it|es|nl|eu|ch|se|ru|ua|br|au|ca|us|co|me|tv|gg|to|(?:co|com|or|go|ne|ac|net|org|gov|edu)\\.[a-z]{2}"
private val shownHost = Regex(
    """^(?:(?:https?:)?[/\\]{2,}(?:[^/\\?#]*@)?(?:www\.)?|www\.)([^\s/\\?#:@]+)|""" +
        """^((?:[^\s/\\?#:@.]+\.)+(?:$DOMAINS)|\d{1,3}(?:\.\d{1,3}){3})(?=\.?(?:[\s/:?#]|$))""",
    RegexOption.IGNORE_CASE,
)

/** 브라우저는 https: 뒤의 빗금이 하나든 셋이든 같은 주소로 연다. */
private val realHost = Regex("""^https?:[/\\]*(?:[^/\\?#]*@)?(?:www\.)?([^/\\?#:]+)""", RegexOption.IGNORE_CASE)

/** 링크에 쓸 글. 다른 사이트의 주소처럼 보이는 글이면 실제로 열리는 사이트를 덧붙인다. */
fun linkText(label: String, url: String): String {
    // 보이지 않는 문자나 모양만 다른 마침표로 검사를 피하지 못하게 한다.
    val clean = (if (isPlain(label)) label else hidden.replace(label, "")).trim()
    val shown = shownHost.find(Normalizer.normalize(clean, Normalizer.Form.NFKC))?.let { it.groupValues[1] + it.groupValues[2] } ?: return clean
    val real = realHost.find(url)?.groupValues?.get(1) ?: url
    return if (shown.removePrefix("www.").equals(real, ignoreCase = true)) clean else "$clean ($real)"
}
