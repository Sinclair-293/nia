package com.nodus.app.logic

import com.nodus.app.data.ChatMessage
import com.nodus.app.tr
import java.math.BigInteger
import java.util.Locale

private val command = Regex("""^/(hex|offset)(?:\s(.*))?$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val decimal = Regex("""[+-]?[0-9]+""")
private val prefixedHex = Regex("""([+-]?)0[xX]([0-9a-fA-F]+)""")
private val hexadecimal = Regex("""(?:0[xX])?[0-9a-fA-F]{1,16}""")
private val maxUnsigned = BigInteger.ONE.shiftLeft(64) - BigInteger.ONE
private val minSigned = -BigInteger.ONE.shiftLeft(63)
private val maxUnsigned32 = BigInteger.ONE.shiftLeft(32) - BigInteger.ONE
private val minSigned32 = -BigInteger.ONE.shiftLeft(31)
private const val MAX_DIGITS = 1000

/** /hex, /offset을 기기 안에서 계산한다. 이 명령이 아니면 null이다. */
fun runLocalCommand(input: String): String? {
    val match = command.matchEntire(input.trim()) ?: return null
    val args = match.groupValues[2].trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
    val result = if (match.groupValues[1].lowercase(Locale.ROOT) == "hex") hex(args) else offset(args)
    return "> ${input.trim()}\n$result"
}

private fun hex(args: List<String>): String {
    // 수십만 자리 수는 바꾸는 데 오래 걸려 화면이 멈춘다.
    if (args.any { it.length > MAX_DIGITS }) return tr("오류: 숫자가 너무 깁니다. 최대 ${MAX_DIGITS}자입니다.", "Error: The number is too long. The limit is $MAX_DIGITS characters.")
    val value = args.singleOrNull()?.let(::parseInteger)
        ?: return tr(
            "오류: 정수 하나를 입력하세요. 16진수는 0x를 붙입니다.\n사용법: /hex <10진수 또는 0x 16진수>",
            "Error: Enter one integer. Prefix hexadecimal with 0x.\nUsage: /hex <decimal or 0x hexadecimal>",
        )
    if (value < minSigned || value > maxUnsigned) return tr("오류: 64비트 범위 초과 (-2^63 ~ 2^64-1)", "Error: Out of 64-bit range (-2^63 to 2^64-1)")
    // 음수는 2의 보수 비트열로 바꾼다.
    val unsigned = value.and(maxUnsigned)
    val digits = unsigned.toString(16).padStart(16, '0')
    val bytes = digits.chunked(2).reversed()
    val signed = if (unsigned.testBit(63)) tr(
        " (부호 있음 ${unsigned - maxUnsigned - BigInteger.ONE})",
        " (signed ${unsigned - maxUnsigned - BigInteger.ONE})",
    ) else ""
    fun escaped(count: Int) = bytes.take(count).joinToString("") { "\\x$it" }
    return listOfNotNull(
        "hex  0x${digits.trimStart('0').ifEmpty { "0" }}",
        "dec  $unsigned$signed",
        "u64  0x$digits",
        "LE   ${bytes.joinToString(" ")}",
        "p64  ${escaped(8)}",
        // 32비트에 들어가는 값만 4바이트로 줄일 수 있다.
        "p32  ${escaped(4)}".takeIf { value in minSigned32..maxUnsigned32 },
    ).joinToString("\n")
}

/** 10진수나 0x로 시작하는 16진수. 0x 없는 16진수는 10진수와 구별할 수 없어 받지 않는다. */
private fun parseInteger(text: String): BigInteger? {
    if (decimal.matches(text)) return BigInteger(text)
    val (sign, digits) = prefixedHex.matchEntire(text)?.destructured ?: return null
    return BigInteger(sign + digits, 16)
}

private fun offset(args: List<String>): String {
    if (args.size != 2 || args.any { !hexadecimal.matches(it) }) {
        return tr(
            "오류: 16진수 주소 두 개를 입력하세요.\n사용법: /offset <주소1> <주소2>  (16진수, 최대 64비트, 0x 생략 가능)",
            "Error: Enter two hexadecimal addresses.\nUsage: /offset <address1> <address2>  (hexadecimal, up to 64 bits, 0x optional)",
        )
    }
    val (from, to) = args.map { BigInteger(it.lowercase(Locale.ROOT).removePrefix("0x"), 16) }
    val diff = to - from
    val sign = if (diff.signum() < 0) "-" else ""
    return tr("주소2 - 주소1 = ${sign}0x${diff.abs().toString(16)} ($diff)", "address2 - address1 = ${sign}0x${diff.abs().toString(16)} ($diff)")
}

/** 예: [↑1234 ↓512 tok | 43.2 t/s | $0.0031]. ↑는 입력, ↓는 출력, 캐시는 입력 중 할인받은 토큰이고 추정값에는 ~를 붙인다. 표시할 값이 없으면 null이다. */
fun telemetry(message: ChatMessage): String? {
    val tokens = message.outputTokens
    if (tokens == null && message.cost == null) return null
    val mark = if (message.outputEstimated) "~" else ""
    // 한꺼번에 도착한 짧은 응답은 시간이 0에 가까워 속도를 계산할 수 없다.
    val seconds = message.seconds?.takeIf { it >= 0.05 }
    val visible = tokens?.minus(message.hiddenTokens)?.takeIf { it > 0 }
    val speed = if (visible != null && seconds != null) mark + String.format(Locale.US, "%.1f t/s", visible / seconds) else "- t/s"
    val input = message.promptTokens?.let { "↑$it " + if (message.cachedTokens > 0) tr(
        "(캐시 ${message.cachedTokens}) ",
        "(cached ${message.cachedTokens}) ",
    ) else "" }.orEmpty()
    return "[$input↓${tokens?.let { "$mark$it" } ?: "-"} tok | $speed | ${message.cost?.let(::formatUsd) ?: "$ -"}]"
}
