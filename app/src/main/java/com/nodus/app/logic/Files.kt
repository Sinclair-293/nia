package com.nodus.app.logic

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale


/** limit를 넘으면 끝까지 읽지 않고 null을 돌려준다. */
fun readLimited(stream: InputStream, limit: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = stream.read(buffer)
        if (count < 0) return out.toByteArray()
        if (out.size() + count > limit) return null
        out.write(buffer, 0, count)
    }
}

/** UTF-8, 안 되면 한국어 Windows의 CP949로 해석한다. NUL이 있거나 해석할 수 없으면 바이너리로 보고 null이다. */
fun decodeText(bytes: ByteArray): String? {
    if (bytes.any { it == 0.toByte() }) return null
    val charsets = listOf("UTF-8", "x-windows-949", "windows-949", "EUC-KR")
    for (name in charsets) {
        if (!runCatching { Charset.isSupported(name) }.getOrDefault(false)) continue
        try {
            return Charset.forName(name).newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        } catch (_: CharacterCodingException) {
            continue
        }
    }
    return null
}

/** 저장해 둔 텍스트 첨부의 글. 예전 버전에서 붙인 PDF는 글로 읽을 수 없으므로 null이다. */
fun attachedText(bytes: ByteArray): String? =
    if (bytes.size >= 5 && String(bytes, 0, 5, Charsets.ISO_8859_1) == "%PDF-") null else bytes.toString(Charsets.UTF_8)

/** 내용에 들어 있는 백틱보다 긴 펜스로 감싸 코드 블록이 중간에 닫히지 않게 한다. */
fun fenced(text: String, fileName: String): String = fencedAs(text, languageOf(fileName))

fun fencedAs(text: String, language: String): String {
    val longest = Regex("`+").findAll(text).maxOfOrNull { it.value.length } ?: 0
    val fence = "`".repeat(maxOf(3, longest + 1))
    return "$fence$language\n$text\n$fence"
}

fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "${bytes}B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1fKB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.1fMB", bytes / 1024.0 / 1024.0)
}

/** 시스템은 content 주소에서 '@' 앞의 사용자 번호를 떼고 제공자를 찾는다. "0@com.nodus.app.files"도 이 앱의 주소다. */
fun isOwnAuthority(authority: String?, packageName: String): Boolean =
    authority?.substringAfterLast('@')?.startsWith(packageName) == true

/** 미리보기마다 저장 공간(localStorage 등)을 나누기 위한, 실제로 존재하지 않는 출처. 같은 [seed]는 늘 같은 출처를 받는다. */
fun sandboxOrigin(seed: String): String {
    val hash = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray())
    return "https://a" + hash.take(16).joinToString("") { "%02x".format(it) } + ".artifact.invalid/"
}

private const val MAX_NAME = 300
private const val NAME_END = 80

/**
 * 다른 앱이 알려 준 파일 이름. AI에게도 그대로 보내므로, 줄바꿈이나 보이지 않는 문자로 파일 이름이 아닌 글을 끼워 넣지 못하게 한다.
 * 너무 길면 가운데를 줄이고 확장자는 남긴다.
 */
fun cleanName(name: String): String {
    val line = String(CharArray(name.length) { i -> name[i].let { if (it.isISOControl() || it == '\u2028' || it == '\u2029') ' ' else it } })
    val shown = revealHidden(line).trim()
    if (shown.length <= MAX_NAME) return shown
    return takeWhole(shown, MAX_NAME - NAME_END - 1) + "…" + shown.takeLast(NAME_END).trimStart { it.isLowSurrogate() }
}
