package com.nodus.app

import androidx.compose.ui.text.LinkAnnotation
import com.nodus.app.data.AppSettings
import com.nodus.app.data.Attachment
import com.nodus.app.data.Backup
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.ChatSession
import com.nodus.app.data.Role
import com.nodus.app.data.splitSpeech
import com.nodus.app.logic.FollowUp
import com.nodus.app.logic.Notice
import com.nodus.app.logic.parseNotices
import com.nodus.app.logic.renderMath
import com.nodus.app.logic.sameModel
import com.nodus.app.logic.searchSessions
import com.nodus.app.logic.searchSnippet
import com.nodus.app.logic.speakable
import com.nodus.app.net.ChatRequest
import com.nodus.app.net.parseModels
import com.nodus.app.ui.highlight
import com.nodus.app.ui.inlineText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FollowUpTest {
    private fun answer(id: String) = ChatMessage(id = id, role = Role.ASSISTANT, content = "답 $id", cost = 0.1)

    @Test
    fun versionsKeepOrderAndIds() {
        val pages = listOf(answer("a"), answer("b"), answer("c"))
        val last = ChatMessage.of(pages, 2)
        assertEquals("c", last.id)
        assertEquals(listOf("a", "b", "c"), last.pages.map { it.id })
        val first = last.showing(0)
        assertEquals("a", first.id)
        assertEquals(listOf("a", "b", "c"), first.pages.map { it.id })
        assertEquals(last, first.showing(2))
        // 가려진 버전의 비용이 늦게 와도 그 버전에 기록된다.
        val updated = first.update("c") { it.copy(cost = 9.0) }
        assertEquals(0.1, updated.cost!!, 0.0)
        assertEquals(9.0, updated.showing(2).cost!!, 0.0)
        assertFalse(first.has("d"))
    }

    @Test
    fun backupKeepsVersionsPinAndImages() {
        val image = Attachment(name = "a.png", mime = "image/jpeg", tokens = 7)
        val session = ChatSession(
            title = "t",
            pinned = true,
            messages = listOf(
                ChatMessage(role = Role.USER, content = "q", attachments = listOf(image)),
                ChatMessage.of(listOf(answer("a"), answer("b"), answer("c")), 1),
            ),
        )
        assertEquals(session, Backup.decodeSession(Backup.encodeSession(session)))
        // 손상된 번호 때문에 화면이 죽지 않아야 한다.
        val broken = Backup.encodeSession(session).replace("\"versionIndex\":1", "\"versionIndex\":99")
        assertEquals(3, Backup.decodeSession(broken)!!.messages[1].pages.size)
    }

    @Test
    fun recognizesServedModelNames() {
        assertTrue(sameModel("openai/gpt-4o-2024-08-06", "openai/gpt-4o"))
        assertTrue(sameModel("anthropic/claude-5.6-opus-20261201", "anthropic/claude-opus-5.6"))
        assertTrue(sameModel("a/b", "a/b:free"))
        assertFalse(sameModel("openai/gpt-4o-mini", "openai/gpt-4o"))
        assertFalse(sameModel("openai/gpt-4o", "openai/gpt-4o-mini"))
    }

    @Test
    fun joinsContinuedAnswers() {
        assertEquals("가나", FollowUp.join("가", "나"))
        assertEquals("```c\nint a;\nint b;\n```", FollowUp.join("```c\nint a;\n", "```c\nint b;\n```"))
        // 닫는 펜스와, 닫힌 뒤에 여는 새 블록은 그대로 둔다.
        assertEquals("```c\nint a;\n```\n끝", FollowUp.join("```c\nint a;\n", "```\n끝"))
        assertEquals("끝.\n```c\nx\n```", FollowUp.join("끝.\n", "```c\nx\n```"))
    }

    @Test
    fun findsSessionsByTitleAndBody() {
        val a = ChatSession(title = "Heap 정리", messages = listOf(ChatMessage(content = "앞 글\n여기서 tcache poisoning을 설명")))
        val b = ChatSession(title = "ROP")
        assertEquals(listOf(a), searchSessions(listOf(a, b), "heap TCACHE"))
        assertEquals(listOf(a, b), searchSessions(listOf(a, b), "  "))
        assertTrue(searchSnippet(a, "tcache")!!.contains("tcache poisoning"))
        assertNull(searchSnippet(a, "heap"))
    }

    @Test
    fun rendersSimpleMathAndLeavesCodeAlone() {
        assertEquals("O(n²)", renderMath("O(\$n^2\$)"))
        assertEquals("2⁶⁴ − 1".replace('−', '-'), renderMath("\\(2^{64} - 1\\)"))
        assertEquals("(a+b)/c", renderMath("\$\$\\frac{a+b}{c}\$\$"))
        assertEquals("x ≤ √(y+1)", renderMath("\\[x \\le \\sqrt{y+1}\\]"))
        assertEquals("aᵢ × 90°", renderMath("\$a_i \\times 90^\\circ\$"))
        assertEquals("A ⊕ B", renderMath("\$\\text{A} \\oplus \\mathrm{B}\$"))
        assertEquals("addr mod 16 = 0", renderMath("\$addr \\bmod 16 = 0\$"))
        for (same in listOf("`\$x^2\$`", "\$5 and \$10", "\$rax, \$rbx", "echo \$HOME/\$USER", "C:\\temp\\new", "a_b^c")) {
            assertEquals(same, renderMath(same))
        }
        renderMath("\$" + "{".repeat(5000) + "^\$") // 짝이 안 맞아도 끝나야 한다.
    }

    @Test
    fun speechSkipsMarksAndCode() {
        val text = speakable("## 제목\n**굵게** [링크](https://a.b)\n```c\nint a;\n```\n끝")
        assertFalse(text.any { it in "#*[`" } || "int a" in text || "https" in text)
        assertTrue("링크" in text && "끝" in text && "코드는 생략" in text)
        val parts = splitSpeech("가나다. 라마바. 사아자", 7)
        assertEquals("가나다. 라마바. 사아자", parts.joinToString(""))
        assertTrue(parts.all { it.length <= 7 })
        assertEquals(3, splitSpeech("a".repeat(25), 10).size)
    }

    @Test
    fun sendsImagesOnlyToModelsThatReadThem() {
        val image = Attachment(name = "a.png", mime = "image/jpeg")
        val history = listOf(ChatMessage(role = Role.USER, content = "뭐야", attachments = listOf(image)))
        fun body(vision: Boolean) =
            ChatRequest.build(AppSettings(), "a/b", null, "s", history, null, vision = vision) { byteArrayOf(1, 2, 3) }.toString()
        assertTrue(body(true).contains("\"image_url\":{\"url\":\"data:image/jpeg;base64,AQID\"}"))
        assertFalse(body(false).contains("image_url"))
        assertTrue(body(false).contains("a.png"))
        val models = parseModels(
            """{"data":[{"id":"a/v","architecture":{"input_modalities":["text","image"]}},""" +
                """{"id":"a/t","architecture":{"input_modalities":["text"]}},{"id":"a/u"}]}""",
        )
        assertEquals(listOf(true, false, true), models.map { it.vision })
    }

    @Test
    fun linksKeepParenthesesAndDropTrailingPunctuation() {
        fun urls(text: String) = inlineText(text).let { s -> s.getLinkAnnotations(0, s.length).map { (it.item as LinkAnnotation.Url).url } }
        val wiki = "https://en.wikipedia.org/wiki/Stack_(abstract_data_type)"
        assertEquals(listOf(wiki), urls("[스택]($wiki) 참고"))
        assertEquals(listOf("https://a.b/c"), urls("주소는 https://a.b/c."))
        assertEquals(emptyList<String>(), urls("`https://a.b`"))
        assertEquals("취소 굵기울", inlineText("~~취소~~ ***굵기울***").text)
    }

    @Test
    fun keepsParenthesesOfScriptsWithoutUnicodeForm() {
        assertEquals("addr_(ret) = x^(ab)", renderMath("\\(addr_{ret} = x^{ab}\\)"))
    }

    @Test
    fun colorsPythonDocstringsAsOneString() {
        val quotes = "\"\"\""
        for (code in listOf("$quotes\nif x: # y\n$quotes\nreturn 1", "'''\nif x: # y\n'''\nreturn 1")) {
            val span = highlight(code, "python").spanStyles.first()
            assertEquals(0 to code.indexOf("\nreturn"), span.start to span.end)
        }
        highlight(quotes + "a\n".repeat(40_000), "python") // 닫히지 않은 긴 문자열도 끝나야 한다.
    }

    @Test
    fun reviewThinksHarder() {
        fun effort(name: String) = FollowUp.reviewSettings(AppSettings(reasoningEffort = name)).reasoningEffort
        assertEquals("HIGH", effort("AUTO"))
        assertEquals("HIGH", effort("NONE"))
        assertEquals("HIGH", effort("MEDIUM"))
        assertEquals("MAX", effort("MAX"))
        fun limit(tokens: Int) = FollowUp.reviewSettings(AppSettings(maxTokens = tokens)).maxTokens
        assertEquals(32000, limit(16000))
        assertEquals(0, limit(0)) // 0은 제한 없음
        assertTrue(limit(Int.MAX_VALUE) > 0)
    }

    @Test
    fun hidesModelsThatMakeMedia() {
        fun model(id: String, outputs: String) = """{"id":"$id","architecture":{"output_modalities":[$outputs]}}"""
        val models = parseModels(
            """{"data":[${model("a/text", "\"text\"")},${model("google/nano-banana", "\"image\",\"text\"")},""" +
                """${model("a/audio", "\"text\",\"audio\"")},${model("a/embed", "\"embeddings\"")},""" +
                """${model("openrouter/auto", "\"text\",\"image\"")},{"id":"a/unknown"}]}""",
        )
        assertEquals(listOf("google/nano-banana", "a/audio"), models.filter { it.media }.map { it.id })
        assertTrue(models.none { it.media && it.chat })
        assertTrue(models.first { it.id == "openrouter/auto" }.chat)
    }

    @Test
    fun readsLicenseNotices() {
        val text = File("src/main/assets/licenses/notices.txt").readText()
        val notices = parseNotices(text)
        assertTrue(notices.size > 100)
        assertTrue(notices.all { it.name.isNotBlank() && it.parts.first().isNotBlank() })
        for (name in listOf("OkHttp", "JetBrains Mono", "Pretendard", "o200k_base", "TensorFlow")) {
            assertTrue(name, notices.any { name in it.name })
        }
        val long = Notice("a", listOf((1..60).joinToString("\n"), "61"))
        assertEquals(listOf(long), parseNotices("a\n" + (1..61).joinToString("\n")))
    }
}
