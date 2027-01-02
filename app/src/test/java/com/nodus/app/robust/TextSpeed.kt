package com.nodus.app
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.Test
import java.io.File
class Perf55 {
    private fun line(i: Int, j: Int) = "2026-12-25T10:%02d:%02d host$i sshd[%d]: Accepted publickey for user%d from 10.0.%d.%d port %d ssh2: 0x%x\n".format(j % 60, i % 60, i * 31 + j, j, i % 250, j % 250, 20000 + i * 7 + j, i * 7919L * j)
    private fun output(i: Int) = buildString { append("> /ssh cat log$i\n--- 출력 ---\n"); var j = 0; while (length < 16000) append(line(i, j++)) }
    private inline fun ms(name: String, f: () -> Unit) { val t = System.nanoTime(); f(); println("PERF $name ${(System.nanoTime() - t) / 1_000_000} ms") }
    @Test fun run() {
        TokenCounter.install(Bpe(File("src/main/assets/o200k_base.bin").readBytes()))
        val warm = (0 until 60).map { output(9000 + it) }; warm.forEach { estimateTokens(it) }
        for (n in listOf(100, 400, 600)) {
            val texts = (0 until n).map(::output)
            ms("tokens $n first") { texts.sumOf(::estimateTokens) }
            ms("tokens $n second") { texts.sumOf(::estimateTokens) }
            ms("tokens $n third") { texts.sumOf(::estimateTokens) }
        }
        val session = ChatSession(messages = (0 until 600).map { ChatMessage(role = Role.USER, content = output(it)) })
        repeat(4) { ms("encode ${session.messages.sumOf { it.content.length }} chars") { val o = java.io.ByteArrayOutputStream(); Backup.encodeSession(session).let { println("PERF type ${it.javaClass.simpleName}") } } }
        val o = output(1)
        repeat(3) { ms("mask 16K x100") { repeat(100) { Secrets.mask(o) } } }
        repeat(3) { ms("segments 16K x100") { repeat(100) { parseSegments(o) } } }
    }
}
