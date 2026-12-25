package com.nodus.app.logic

import kotlin.math.ceil

/**
 * OpenAI 공개 토크나이저 o200k_base. 최근 OpenAI 모델에서는 본문의 실제 토큰 수와 같고, 토크나이저가 공개되지 않은
 * Claude 등에서는 어림값이므로 서버가 알려 준 실제 값으로 모델별 비율을 보정해서 쓴다.
 *
 * @param data 순위 순서로 늘어놓은 토큰. 토큰마다 길이 1바이트와 본문이 온다.
 */
class Bpe(private val data: ByteArray) {
    private val offsets: IntArray

    /** 토큰의 바이트로 순위를 찾는 열린 주소 해시표. 객체 20만 개를 만들지 않으려고 배열만 쓴다. */
    private val table = IntArray(1 shl TABLE_BITS) { -1 }

    init {
        var count = 0
        var at = 0
        while (at < data.size) {
            at += 1 + (data[at].toInt() and 0xFF)
            count++
        }
        offsets = IntArray(count)
        at = 0
        for (rank in 0 until count) {
            offsets[rank] = at + 1
            val length = data[at].toInt() and 0xFF
            var slot = hash(data, at + 1, at + 1 + length)
            while (table[slot] >= 0) slot = (slot + 1) and (table.size - 1)
            table[slot] = rank
            at += 1 + length
        }
    }

    fun count(text: String): Int = splitter.findAll(text).sumOf { countPiece(it.value.toByteArray()) }

    private fun hash(bytes: ByteArray, from: Int, to: Int): Int {
        var h = -2128831035 // FNV-1a
        for (i in from until to) h = (h xor bytes[i].toInt()) * 16777619
        return (h xor (h ushr 15)) and ((1 shl TABLE_BITS) - 1)
    }

    /** 토큰이 아니면 Int.MAX_VALUE. */
    private fun rank(bytes: ByteArray, from: Int, to: Int): Int {
        var slot = hash(bytes, from, to)
        while (true) {
            val rank = table[slot]
            if (rank < 0) return Int.MAX_VALUE
            val at = offsets[rank]
            if ((data[at - 1].toInt() and 0xFF) == to - from && (0 until to - from).all { data[at + it] == bytes[from + it] }) return rank
            slot = (slot + 1) and (table.size - 1)
        }
    }

    /** 순위가 가장 낮은 이웃부터 합쳐 나간다. 비정상적으로 긴 조각은 시간이 제곱으로 늘지 않게 잘라서 센다. */
    private fun countPiece(bytes: ByteArray): Int {
        if (bytes.size > MAX_PIECE) {
            return (bytes.indices step MAX_PIECE).sumOf { countPiece(bytes.copyOfRange(it, minOf(it + MAX_PIECE, bytes.size))) }
        }
        if (bytes.size == 1 || rank(bytes, 0, bytes.size) != Int.MAX_VALUE) return 1
        val start = IntArray(bytes.size + 1) { it }
        var parts = bytes.size
        fun pair(i: Int) = if (i + 2 <= parts) rank(bytes, start[i], start[i + 2]) else Int.MAX_VALUE
        val ranks = IntArray(bytes.size) { pair(it) }
        while (parts > 1) {
            var best = 0
            for (i in 1 until parts - 1) if (ranks[i] < ranks[best]) best = i
            if (ranks[best] == Int.MAX_VALUE) break
            // best와 다음 조각을 합치고 뒤를 한 칸씩 당긴다.
            System.arraycopy(start, best + 2, start, best + 1, parts - best - 1)
            if (best + 2 < parts) System.arraycopy(ranks, best + 2, ranks, best + 1, parts - best - 2)
            parts--
            ranks[best] = pair(best)
            if (best > 0) ranks[best - 1] = pair(best - 1)
        }
        return parts
    }

    private companion object {
        const val TABLE_BITS = 19
        const val MAX_PIECE = 2048

        // 자바와 ICU(안드로이드)의 \s 범위가 달라 유니코드 White_Space를 직접 적는다.
        const val WS = "\\t\\n\\x0B\\f\\r \\u0085\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000"
        const val SUFFIX = "(?:'(?:[sS]|[tT]|[rR][eE]|[vV][eE]|[mM]|[lL][lL]|[dD]))?"
        val splitter = Regex(
            "[^\\r\\n\\p{L}\\p{N}]?[\\p{Lu}\\p{Lt}\\p{Lm}\\p{Lo}\\p{M}]*[\\p{Ll}\\p{Lm}\\p{Lo}\\p{M}]+$SUFFIX" +
                "|[^\\r\\n\\p{L}\\p{N}]?[\\p{Lu}\\p{Lt}\\p{Lm}\\p{Lo}\\p{M}]+[\\p{Ll}\\p{Lm}\\p{Lo}\\p{M}]*$SUFFIX" +
                "|\\p{N}{1,3}| ?[^$WS\\p{L}\\p{N}]+[\\r\\n/]*|[$WS]*[\\r\\n]+|[$WS]+(?![^$WS])|[$WS]+",
        )
    }
}

/** 같은 글을 화면에 그릴 때마다 다시 세지 않도록 최근 결과를 기억한다. */
object TokenCounter {
    /** 명령을 많이 실행한 병렬 작업 여럿을 한꺼번에 담을 수 있는 수. 모자라면 요청마다 전부 다시 세게 된다. */
    private const val CACHE_SIZE = 8192

    /** 기억하는 글의 길이를 모두 더한 한도 */
    private const val CACHE_CHARS = 16_000_000

    @Volatile
    private var bpe: Bpe? = null
    private val cache = LinkedHashMap<String, Int>(64, 0.75f, true)
    private var cachedChars = 0

    fun install(value: Bpe?) {
        bpe = value
        synchronized(cache) {
            cache.clear()
            cachedChars = 0
        }
    }

    fun count(text: String): Int {
        val engine = bpe ?: return approximate(text)
        synchronized(cache) { cache[text] }?.let { return it }
        return engine.count(text).also { remember(text, it) }
    }

    /** 오래 쓰지 않은 것부터 버린다. 방금 센 것은 아무리 길어도 남긴다. */
    private fun remember(text: String, count: Int) = synchronized(cache) {
        if (cache.put(text, count) == null) cachedChars += text.length
        val oldest = cache.keys.iterator()
        while (cache.size > 1 && (cache.size > CACHE_SIZE || cachedChars > CACHE_CHARS)) {
            cachedChars -= oldest.next().length
            oldest.remove()
        }
    }

    /** 사전을 읽기 전에만 쓰는 어림값: ASCII 약 4자, 그 외 문자 약 1.25자를 1토큰으로 본다. */
    private fun approximate(text: String): Int {
        val ascii = text.count { it.code < 128 }
        return ceil(ascii / 4.0 + (text.length - ascii) * 0.8).toInt()
    }
}

fun estimateTokens(text: String): Int = TokenCounter.count(text)

/** 역할 표시와 구분자처럼 메시지마다 붙는 토큰 */
const val MESSAGE_OVERHEAD = 4

/**
 * 서버가 센 입력 토큰과 앱이 센 값의 비율. 새 관측이 오면 이전 값과 평균한다.
 * 짧은 요청은 고정 비용의 비중이 커서 쓰지 않는다.
 */
fun calibrate(previous: Double?, counted: Int, actual: Int): Double? {
    if (counted < 100 || actual <= 0) return previous
    val ratio = (actual.toDouble() / counted).coerceIn(0.3, 4.0)
    return if (previous == null) ratio else (previous + ratio) / 2
}

/** 이미지 입력 토큰의 어림값. Anthropic이 공개한 식(가로 x 세로 / 750)이며 모델마다 다르다. */
fun imageTokens(width: Int, height: Int): Int = width * height / 750
