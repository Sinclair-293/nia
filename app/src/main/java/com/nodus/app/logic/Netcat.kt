package com.nodus.app.logic

import com.nodus.app.plural
import com.nodus.app.tr
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

sealed interface NcCommand {
    class Request(val host: String, val port: Int, val payload: ByteArray) : NcCommand
    data class Invalid(val message: String) : NcCommand
}

object Netcat {
    const val PREFIX = "> /nc"
    val RUNNING: String get() = tr("[진행 중]", "[Running]")

    /** /nc나 /ssh로 연결 중에 끊긴 결과면 상태를 [reason]으로 바꾸고, 아니면 null. 그사이 언어를 바꿨을 수 있어 둘 다 확인한다. */
    fun interrupted(content: String, reason: String): String? {
        if (!content.startsWith(PREFIX) && !content.startsWith(Ssh.PREFIX)) return null
        val mark = listOf("[진행 중]", "[Running]").firstOrNull(content::endsWith) ?: return null
        return content.removeSuffix(mark) + reason
    }

    private val USAGE: String get() = tr("사용법: /nc <IP> <PORT> [페이로드]\n", "Usage: /nc <IP> <PORT> [payload]\n") +
        tr(
            "이스케이프: \\x90 \\n \\r \\t \\0 \\\\ (줄바꿈 자동 추가 없음, 끝 공백은 \\x20)",
            "Escapes: \\x90 \\n \\r \\t \\0 \\\\ (no newline is added; write a trailing space as \\x20)",
        )
    private const val MAX_TEXT = 4000
    private const val MAX_HEX = 1024
    private const val COLUMNS = 8 // S24+ 세로 화면에서 스크롤 없이 한 줄에 들어간다.

    private val command = Regex("""^/nc(?:\s(.*))?$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    /** /nc 명령이 아니면 null. */
    fun parse(input: String): NcCommand? {
        val rest = (command.matchEntire(input.trim()) ?: return null).groupValues[1].trimStart()
        val host = rest.takeWhile { !it.isWhitespace() }
        val more = rest.drop(host.length).trimStart()
        val portText = more.takeWhile { !it.isWhitespace() }
        if (host.isEmpty() || portText.isEmpty()) return NcCommand.Invalid(tr(
            "오류: 주소와 포트를 입력하세요.\n$USAGE",
            "Error: Enter an address and a port.\n$USAGE",
        ))
        val payload = more.drop(portText.length + 1)
        val port = portText.toIntOrNull()?.takeIf { it in 1..65535 }
            ?: return NcCommand.Invalid(tr("오류: 포트는 1~65535 사이의 숫자여야 합니다.\n$USAGE", "Error: The port must be a number from 1 to 65535.\n$USAGE"))
        val bytes = try {
            unescape(payload)
        } catch (e: IllegalArgumentException) {
            return NcCommand.Invalid(tr("오류: ${e.message}\n$USAGE", "Error: ${e.message}\n$USAGE"))
        }
        return NcCommand.Request(host.removeSurrounding("[", "]"), port, bytes)
    }

    /** 잘못된 이스케이프를 추측해서 보내면 엉뚱한 바이트가 나가므로 오류로 알린다. */
    fun unescape(text: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < text.length) {
            if (text[i] != '\\') {
                val end = text.indexOf('\\', i).let { if (it < 0) text.length else it }
                out.write(text.substring(i, end).toByteArray())
                i = end
                continue
            }
            val simple = when (text.getOrNull(i + 1)) {
                'n' -> 0x0A
                'r' -> 0x0D
                't' -> 0x09
                '0' -> 0x00
                '\\' -> 0x5C
                else -> null
            }
            if (simple != null) {
                out.write(simple)
                i += 2
                continue
            }
            val hex = text.drop(i + 2).take(2)
            require(text.getOrNull(i + 1) == 'x' && hex.length == 2 && hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                tr("해석할 수 없는 이스케이프: ${text.drop(i).take(4)}", "Unknown escape: ${text.drop(i).take(4)}")
            }
            out.write(hex.toInt(16))
            i += 4
        }
        return out.toByteArray()
    }

    /** 보이지 않는 바이트와 UTF-8이 아닌 바이트는 \xNN으로 적는다. */
    fun printable(bytes: ByteArray): String = buildString {
        var i = 0
        while (i < bytes.size) {
            val b = bytes[i].toInt() and 0xFF
            val length = when {
                b < 0x80 -> 1
                b in 0xC2..0xDF -> 2
                b in 0xE0..0xEF -> 3
                b in 0xF0..0xF4 -> 4
                else -> 0
            }
            val text = if (length == 0 || i + length > bytes.size) null else decode(bytes, i, length)
            when {
                b == 0x0D && bytes.getOrNull(i + 1) == 0x0A.toByte() -> i++ // CRLF는 줄바꿈 하나로 보인다.
                b == 0x0A || b == 0x09 -> {
                    append(b.toChar())
                    i++
                }
                text == null || text[0].isISOControl() || Character.getType(text.codePointAt(0)) == Character.FORMAT.toInt() -> {
                    val count = maxOf(1, if (text == null) 1 else length)
                    repeat(count) { append("\\x").append(hex(bytes[i + it])) }
                    i += count
                }
                else -> {
                    append(text)
                    i += length
                }
            }
        }
    }

    private fun decode(bytes: ByteArray, from: Int, length: Int): String? = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, from, length)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

    private fun hex(byte: Byte) = (byte.toInt() and 0xFF).toString(16).padStart(2, '0')

    fun hexDump(bytes: ByteArray): String = bytes.toList().chunked(COLUMNS).withIndex().joinToString("\n") { (row, line) ->
        val ascii = line.joinToString("") { if (it in 0x20..0x7E) it.toInt().toChar().toString() else "." }
        "${(row * COLUMNS).toString(16).padStart(4, '0')}  ${line.joinToString(" ", transform = ::hex).padEnd(COLUMNS * 3 - 1)}  $ascii"
    }

    /** @param status 끝난 이유 또는 [RUNNING] */
    fun report(input: String, connection: String?, sent: ByteArray?, received: ByteArray, status: String): String = buildString {
        append("> ").append(input.trim())
        if (connection != null) append(tr("\n연결  ", "\nConnected  ")).append(connection)
        if (sent != null) {
            append(tr("\n송신  ${sent.size}바이트", "\nSent  ${plural(sent.size, "byte")}"))
            if (sent.isNotEmpty()) append("\n").append(limitedDump(sent))
        }
        if (connection != null) append(tr("\n수신  ${received.size}바이트", "\nReceived  ${plural(received.size, "byte")}"))
        if (received.isNotEmpty()) {
            val text = printable(received)
            append(tr("\n--- 텍스트 ---\n", "\n--- TEXT ---\n")).append(text.take(MAX_TEXT).trimEnd('\n'))
            if (text.length > MAX_TEXT) append(tr("\n(뒤의 ${text.length - MAX_TEXT}자 생략)", "\n(last ${text.length - MAX_TEXT} characters omitted)"))
            append("\n--- HEX ---\n").append(limitedDump(received))
        }
        append("\n").append(status)
    }

    private fun limitedDump(bytes: ByteArray) = hexDump(bytes.copyOf(minOf(bytes.size, MAX_HEX))) +
        if (bytes.size > MAX_HEX) tr("\n(뒤의 ${bytes.size - MAX_HEX}바이트 생략)", "\n(last ${bytes.size - MAX_HEX} bytes omitted)") else ""
}
