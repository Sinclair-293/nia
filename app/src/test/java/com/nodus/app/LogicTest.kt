package com.nodus.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nodus.app.data.AppSettings
import com.nodus.app.data.Attachment
import com.nodus.app.data.Backup
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.ChatSession
import com.nodus.app.data.MemoryItem
import com.nodus.app.data.ModelInfo
import com.nodus.app.data.Personalization
import com.nodus.app.data.PresetMode
import com.nodus.app.data.ReasoningSupport
import com.nodus.app.data.Role
import com.nodus.app.data.UsageRecord
import com.nodus.app.logic.ArtifactPreview
import com.nodus.app.logic.Budget
import com.nodus.app.logic.Compression
import com.nodus.app.logic.EditHistory
import com.nodus.app.logic.EditSnapshot
import com.nodus.app.logic.ErrorAnalysis
import com.nodus.app.logic.PromptBuilder
import com.nodus.app.logic.RefusalDetector
import com.nodus.app.logic.Segment
import com.nodus.app.logic.SpendPlanner
import com.nodus.app.logic.SpendPlanner.Plan
import com.nodus.app.logic.artifactFileName
import com.nodus.app.logic.consoleRuntime
import com.nodus.app.logic.decodeText
import com.nodus.app.logic.fenced
import com.nodus.app.logic.formatUsd
import com.nodus.app.logic.freeFallbacks
import com.nodus.app.logic.insert
import com.nodus.app.logic.isPdf
import com.nodus.app.logic.lineNumbers
import com.nodus.app.logic.makeTitle
import com.nodus.app.logic.parseMemoryCommand
import com.nodus.app.logic.parseSegments
import com.nodus.app.logic.readLimited
import com.nodus.app.logic.runLocalCommand
import com.nodus.app.logic.rouletteCandidates
import com.nodus.app.logic.searchModels
import com.nodus.app.logic.telemetry
import com.nodus.app.net.needsApproval
import com.nodus.app.ui.Palette
import com.nodus.app.ui.highlight
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    @Test
    fun splitsCodeFromText() {
        val parts = parseSegments("앞\n```C title=x\nint a;\n\nint b;\n```\n뒤")
        assertEquals(
            listOf(Segment.Text("앞"), Segment.Code("c", "int a;\n\nint b;", true), Segment.Text("뒤")),
            parts,
        )
    }

    @Test
    fun handlesOpenNestedAndIndentedFences() {
        assertEquals(listOf(Segment.Code("html", "<p>", false)), parseSegments("```html\n<p>"))
        assertEquals(listOf(Segment.Code("md", "```c\nx\n```", true)), parseSegments("````md\n```c\nx\n```\n````"))
        assertEquals(listOf(Segment.Code("py", "a\n  b", true)), parseSegments("   ```py\n   a\n     b\n   ```"))
        assertEquals(listOf(Segment.Text("인라인 ```x``` 코드")), parseSegments("인라인 ```x``` 코드"))
    }

    @Test
    fun detectsRefusalOnlyInShortReplies() {
        assertTrue(RefusalDetector.isRefusal("I apologize, but I cannot help.", "stop"))
        assertTrue(RefusalDetector.isRefusal("I’m sorry, but I can’t assist with that.", "stop"))
        assertTrue(RefusalDetector.isRefusal("죄송하지만 해당 요청에는 응답할 수 없습니다.", "stop"))
        assertTrue(RefusalDetector.isRefusal("", "content_filter"))
        assertFalse(RefusalDetector.isRefusal("", "stop"))
        assertFalse(RefusalDetector.isRefusal("힙은 동적 메모리 영역입니다.", "stop"))
        assertFalse(RefusalDetector.isRefusal("도와드릴 수 없습니다" + "가".repeat(600), "stop"))
    }

    @Test
    fun enforcesLimitsAndResetsDaily() {
        val s = AppSettings(budgetLock = true, dailyLimit = 1.0, totalLimit = 5.0)
        val used = Budget.add(UsageRecord("2026-01-01", 0.4, 3.0), "2026-01-01", 0.6)
        assertEquals(1.0, Budget.reachedLimit(s, used, "2026-01-01")!!, 0.0)
        assertNull(Budget.reachedLimit(s, used, "2026-01-02"))
        assertNull(Budget.reachedLimit(s.copy(budgetLock = false), used, "2026-01-01"))
        assertEquals(5.0, Budget.reachedLimit(s, UsageRecord("2026-01-01", 0.0, 5.0), "2026-01-02")!!, 0.0)
        assertNull(Budget.reachedLimit(s.copy(totalLimit = 0.0), UsageRecord("x", 0.0, 9.0), "2026-01-02"))
        assertEquals(3.6, Budget.rollover(used, "2026-01-02").total, 1e-9)
    }

    @Test
    fun formatsUsd() {
        assertEquals("$4.82", formatUsd(4.82))
        assertEquals("$0.0012", formatUsd(0.0012))
        assertEquals("$0.00", formatUsd(0.0))
        assertEquals("<$0.0001", formatUsd(0.00004))
        assertEquals("$0.6543", formatUsd(0.65432))
        assertEquals("-$1.50", formatUsd(-1.5))
    }

    @Test
    fun parsesMemoryCommand() {
        assertEquals("관심: Heap", parseMemoryCommand(" /기억해 관심: Heap "))
        assertEquals("a\nb", parseMemoryCommand("/memory a\nb"))
        assertEquals("", parseMemoryCommand("/memory"))
        assertNull(parseMemoryCommand("/memoryx a"))
        assertNull(parseMemoryCommand("기억해 a"))
    }

    @Test
    fun mergesPromptInOrder() {
        val s = AppSettings(strictMode = true, researchFraming = true)
        val p = Personalization(
            memories = listOf(MemoryItem(text = "MEM")),
            preferences = "PREF",
            formatChips = listOf("서론/인사말 생략"),
            customFormat = "FMT",
        )
        val full = PromptBuilder.build(s, p)
        val order = listOf(PresetMode.PWN.prompt, "MEM", "PREF", "본론으로", "FMT", PromptBuilder.STRICT_RULE)
            .map { full.indexOf(it) }
        assertTrue(order.all { it >= 0 })
        assertEquals(order.sorted(), order)
        assertTrue(full.contains(PromptBuilder.RESEARCH_RULE))
        assertEquals(PresetMode.PWN.prompt, PromptBuilder.build(AppSettings(), p.copy(enabled = false)))
        assertEquals("X", PromptBuilder.build(AppSettings(promptOverrides = mapOf("PWN" to "X")), Personalization()))
    }

    @Test
    fun backupRoundTripAndUnsafeId() {
        val session = ChatSession(
            title = "제목", model = "m",
            messages = listOf(ChatMessage(content = "a", attachments = listOf(Attachment(name = "f.pdf", isPdf = true, size = 9))), ChatMessage(role = Role.ASSISTANT, content = "b", cost = 0.1)),
        )
        val personal = Personalization(memories = listOf(MemoryItem(text = "기억")), preferences = "선호")
        val json = Backup.exportJson(listOf(session), personal)
        val data = Backup.importJson(json)
        assertEquals(listOf(session), data.sessions)
        assertEquals("기억", data.personalization!!.memories.single().text)

        val evil = Backup.importJson(json.replace(session.id, "../../shared_prefs/x")).sessions.single()
        assertNotEquals("../../shared_prefs/x", evil.id)
        val partial = Backup.importJson("""{"format":"nodus-backup","sessions":[{"title":null,"messages":[{"content":null}]}]}""")
        assertEquals("", partial.sessions.single().messages.single().content)
        assertThrows(IllegalArgumentException::class.java) { Backup.importJson("not json") }
        assertThrows(IllegalArgumentException::class.java) { Backup.importJson("""{"sessions":[]}""") }
    }

    @Test
    fun buildsPreviewDocument() {
        val html = "<!DOCTYPE html><html></html>"
        assertEquals(html, ArtifactPreview.document("", html))
        assertNull(ArtifactPreview.document("c", "int main(){}"))
        assertTrue(ArtifactPreview.document("svg", "<svg/>")!!.contains("<body><svg/></body>"))
        val js = ArtifactPreview.document("js", "const s = '</script>$1';")!!
        assertTrue(js.contains("import * as THREE from 'three'"))
        assertTrue(js.contains("'<\\/script>$1'"))
        assertEquals(1, Regex("import \\* as THREE").findAll(ArtifactPreview.document("js", "import * as THREE from 'three'")!!).count())
    }

    @Test
    fun searchesAllModelsByKeywords() {
        val models = listOf(
            ModelInfo("x/img-claude", "Img", chat = false),
            ModelInfo("anthropic/claude-a", "Anthropic: Claude A"),
            ModelInfo("openai/gpt-mini", "OpenAI: GPT Mini"),
        )
        assertEquals(listOf("anthropic/claude-a", "openai/gpt-mini", "x/img-claude"), searchModels(models, " ").map { it.id })
        assertEquals(listOf("openai/gpt-mini"), searchModels(models, "MINI openai").map { it.id })
        assertEquals(listOf("anthropic/claude-a", "x/img-claude"), searchModels(models, "claude").map { it.id })
        assertTrue(searchModels(models, "claude gpt").isEmpty())
    }

    @Test
    fun fitsMaxTokensToPrepaidCredit() {
        val model = ModelInfo("m", contextLength = 100_000, promptPrice = 1e-6, completionPrice = 1e-5, maxOutput = 8000)
        fun plan(requested: Int, available: Double?, input: Int = 1000, m: ModelInfo? = model) =
            SpendPlanner.plan(requested, listOf(m), input, available)
        assertEquals(Plan.Send(8000, false), plan(16000, 10.0))
        assertEquals(Plan.Send(null, false), plan(0, 10.0))
        assertEquals(Plan.Send(1880, true), plan(16000, 0.02))
        assertEquals(Plan.Insufficient, plan(16000, 0.003))
        assertEquals(Plan.Insufficient, plan(16000, 0.0))
        assertEquals(Plan.Send(16000, false), plan(16000, 0.0, m = null))
        assertEquals(Plan.Send(8000, false), plan(16000, null))
        val free = model.copy(promptPrice = 0.0, completionPrice = 0.0)
        assertEquals(Plan.Send(8000, false), plan(16000, 0.0, m = free))
        assertEquals(Plan.Insufficient, plan(16000, -0.01, m = free))
    }

    /** 유료 예비 모델 때문에 무료 모델까지 크레딧을 요구하면 안 된다. */
    @Test
    fun freeModelNeedsNoCredit() {
        val paid = ModelInfo("p", contextLength = 100_000, promptPrice = 1e-6, completionPrice = 1e-5, maxOutput = 8000)
        val free = paid.copy(id = "f", promptPrice = 0.0, completionPrice = 0.0)
        fun plan(available: Double?, vararg models: ModelInfo?) = SpendPlanner.planRoute(16000, models.toList(), 1000, available)
        assertEquals(Plan.Send(8000, false, alone = true), plan(0.0, free, paid))
        assertEquals("무료 답변은 잔액 때문에 짧아지지 않는다", Plan.Send(8000, false, alone = true), plan(0.02, free, paid))
        assertEquals(Plan.Send(8000, false), plan(10.0, free, paid))
        assertEquals(Plan.Send(8000, false), plan(null, free, paid))
        assertEquals("OpenRouter는 잔액이 마이너스면 무료 모델도 막는다", Plan.Insufficient, plan(-0.01, free, paid))
        assertEquals(Plan.Insufficient, plan(0.0, paid, free))
        assertEquals(Plan.Send(1880, true), plan(0.02, paid, paid))
        val cheap = paid.copy(id = "c", promptPrice = 1e-8, completionPrice = 1e-7)
        assertEquals("싼 주력 모델도 비싼 예비 모델 때문에 막히지 않는다", Plan.Send(8000, false, alone = true), plan(0.0011, cheap, paid))
    }

    /** 무료 모델을 고른 사용자에게 요금이 나오면 안 되고, 글로 답하지 못하는 모델로 넘어가도 안 된다. */
    @Test
    fun choosesFreeFallbacks() {
        fun free(id: String, context: Int = 100_000) = ModelInfo(
            id, contextLength = context, promptPrice = 0.0, completionPrice = 0.0, tools = true, vision = false,
            reasoning = ReasoningSupport(emptyList(), mandatory = false),
        )
        val models = listOf(
            free("a/one:free"), free("a/two:free", 900_000), free("b/small:free", 200_000), free("b/big:free", 300_000),
            free("c/sees:free", 250_000).copy(vision = true),
            free("d/paid", 900_000).copy(completionPrice = 1e-6),
            free("d/unknown", 900_000).copy(promptPrice = null),
            free("d/toolcall:free", 900_000).copy(reasoning = null, sampling = false),
            free("d/no-tools:free", 900_000).copy(tools = false),
            free("d/ending:free", 900_000).copy(expires = "2027-01-01"),
            free("d/locked:free", 900_000).copy(restricted = true),
            free("d/embed:free", 900_000).copy(chat = false),
            free("~d/latest:free", 900_000),
        )
        assertEquals(listOf("b/big:free", "c/sees:free"), freeFallbacks(models, "a/one:free", images = false).map { it.id })
        assertEquals(listOf("c/sees:free"), freeFallbacks(models, "a/one:free", images = true).map { it.id })
        assertEquals(listOf("a/two:free", "b/big:free"), freeFallbacks(models, "c/sees:free", images = false).map { it.id })
    }

    @Test
    fun reportsRemainingBudget() {
        val s = AppSettings(budgetLock = true, dailyLimit = 1.0, totalLimit = 5.0)
        assertEquals(0.25, Budget.remaining(s, UsageRecord("d", 0.75, 2.0), "d")!!, 1e-9)
        assertEquals(1.0, Budget.remaining(s, UsageRecord("d", 0.75, 2.0), "e")!!, 1e-9)
        assertNull(Budget.remaining(s.copy(budgetLock = false), UsageRecord(), "d"))
    }

    @Test
    fun decodesTextAndRejectsBinary() {
        assertEquals("한글", decodeText("\uFEFF한글".toByteArray()))
        assertEquals("한글", decodeText("한글".toByteArray(charset("x-windows-949"))))
        assertNull(decodeText(byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1, 1, 0)))
        assertTrue(isPdf("%PDF-1.7".toByteArray()))
        assertFalse(isPdf("text".toByteArray()))
        assertNull(readLimited(ByteArray(11).inputStream(), 10))
        assertEquals(10, readLimited(ByteArray(10).inputStream(), 10)!!.size)
        assertEquals("````md\n```c\n```\n````", fenced("```c\n```", "a.md"))
    }

    @Test
    fun convertsDecimalToHexAndLittleEndian() {
        assertEquals(
            "> /hex 4198742\nhex  0x401156\ndec  4198742\nu64  0x0000000000401156\nLE   56 11 40 00 00 00 00 00\n" +
                "p64  \\x56\\x11\\x40\\x00\\x00\\x00\\x00\\x00\np32  \\x56\\x11\\x40\\x00",
            runLocalCommand(" /hex 4198742 "),
        )
        assertTrue(runLocalCommand("/hex 0")!!.contains("hex  0x0\n"))
        assertTrue(runLocalCommand("/hex -1")!!.contains("LE   ff ff ff ff ff ff ff ff"))
        assertTrue(runLocalCommand("/hex 18446744073709551615")!!.contains("0xffffffffffffffff"))
        assertTrue(runLocalCommand("/hex 18446744073709551616")!!.contains("범위"))
        fun result(input: String) = runLocalCommand("/hex $input")!!.substringAfter('\n')
        assertEquals(result("4198742"), result("0x401156"))
        assertEquals(result("-16"), result("-0x10"))
        assertTrue(result("0xffffffffffffffff").contains("dec  18446744073709551615 (부호 있음 -1)"))
        // p32는 32비트에 들어가는 값에만 나온다.
        assertTrue(result("4294967295").endsWith("p32  \\xff\\xff\\xff\\xff"))
        assertFalse(result("4294967296").contains("p32"))
        assertTrue(result("-2147483648").endsWith("p32  \\x00\\x00\\x00\\x80"))
        assertFalse(result("-2147483649").contains("p32"))
        for (wrong in listOf("0x", "0xzz", "7fff", "1 2")) assertTrue(wrong, result(wrong).contains("사용법"))
        assertTrue(result("0x10000000000000000").contains("범위"))
        assertTrue(runLocalCommand("/hex")!!.contains("사용법"))
        assertNull(runLocalCommand("/hexdump 1"))
        assertNull(runLocalCommand("hex 1"))
    }

    @Test
    fun calculatesAddressOffset() {
        assertTrue(runLocalCommand("/offset 0x7ffff7dc0000 0x7ffff7e12290")!!.endsWith("= 0x52290 (336528)"))
        assertTrue(runLocalCommand("/OFFSET 20 0x10")!!.endsWith("= -0x10 (-16)"))
        assertTrue(runLocalCommand("/offset 0 ffffffffffffffff")!!.endsWith("= 0xffffffffffffffff (18446744073709551615)"))
        assertTrue(runLocalCommand("/offset 0x10")!!.contains("사용법"))
        assertTrue(runLocalCommand("/offset zz 1")!!.contains("사용법"))
    }

    @Test
    fun formatsTelemetry() {
        val message = ChatMessage(role = Role.ASSISTANT, outputTokens = 512, seconds = 10.0, cost = 0.0031)
        assertEquals("[↓512 tok | 51.2 t/s | $0.0031]", telemetry(message))
        assertEquals("[↑1234 ↓512 tok | 31.2 t/s | $0.0031]", telemetry(message.copy(promptTokens = 1234, hiddenTokens = 200)))
        assertEquals("[↓~512 tok | ~51.2 t/s | $ -]", telemetry(message.copy(outputEstimated = true, cost = null)))
        assertEquals("[↓512 tok | - t/s | $0.0031]", telemetry(message.copy(seconds = 0.0)))
        assertNull(telemetry(ChatMessage(role = Role.ASSISTANT)))
    }

    private fun snap(text: String) = EditSnapshot(text, text.length, text.length)

    @Test
    fun undoGroupsFastTypingAndKeepsToolbarSteps() {
        val h = EditHistory(snap(""))
        h.record(snap("a"), 0); h.record(snap("ab"), 100); h.record(snap("abc"), 200)
        h.record(snap("abcd"), 2000)
        h.record(snap("abcd{"), 2100, typing = false)
        h.record(snap("abcd{x"), 2150)
        assertEquals("abcd{", h.undo()!!.text)
        assertEquals("abcd", h.undo()!!.text)
        assertEquals("abc", h.undo()!!.text)
        assertEquals("abcd", h.redo()!!.text)
        assertEquals("abc", h.undo()!!.text)
        assertEquals("", h.undo()!!.text)
        assertNull(h.undo())
        h.record(snap("z"), 9000)
        assertFalse(h.canRedo)
    }

    @Test
    fun undoSeparatesPasteAndCursorMoves() {
        val h = EditHistory(snap("a"))
        h.record(snap("ab"), 0)
        h.record(EditSnapshot("ab", 0, 0), 10)
        h.record(EditSnapshot("xab", 1, 1), 20)
        h.record(EditSnapshot("x pasted ab", 9, 9), 30)
        assertEquals("xab", h.undo()!!.text)
        assertEquals(EditSnapshot("ab", 0, 0), h.undo())
        assertEquals("a", h.undo()!!.text)
        repeat(1000) { h.record(snap("n".repeat(it * 3 + 5)), it.toLong()) }
        var steps = 0
        while (h.undo() != null) steps++
        assertEquals(200, steps)
    }

    @Test
    fun editorHelpers() {
        assertEquals(EditSnapshot("a{c", 2, 2), EditSnapshot("abc", 1, 2).insert("{"))
        assertEquals(EditSnapshot("a{c", 2, 2), EditSnapshot("abc", 2, 1).insert("{"))
        assertEquals("1", lineNumbers(""))
        assertEquals("1\n2\n3", lineNumbers("a\n\n"))
        assertEquals("python", consoleRuntime("py"))
        assertNull(consoleRuntime("c"))
        val time = LocalDateTime.of(2026, 1, 2, 3, 4, 5)
        assertEquals("artifact_20260102_030405.py", artifactFileName("python", time))
        assertEquals("artifact_20260102_030405.c", artifactFileName("c", time))
        assertEquals("artifact_20260102_030405.txt", artifactFileName("../x", time))
    }

    @Test
    fun buildsErrorAnalysisPrompt() {
        assertEquals("${ErrorAnalysis.INSTRUCTION}\n\n```\nboom\n```", ErrorAnalysis.fromLog("boom\n"))
        val both = ErrorAnalysis.fromCode("python", "x = 1", "NameError")
        assertTrue(both.contains("```python\nx = 1\n```") && both.contains("```\nNameError\n```"))
        val long = ErrorAnalysis.fromLog("s".repeat(20000) + "END")
        assertTrue(long.length < 9000 && long.contains("END") && long.contains("앞부분 생략"))
        assertEquals("에러 분석", makeTitle(both))
    }

    private fun colorOf(code: String, language: String, token: String): Color? {
        val at = code.indexOf(token)
        return highlight(code, language).spanStyles.firstOrNull { it.start <= at && at + token.length <= it.end }?.item?.color
    }

    @Test
    fun highlightsAddressesMnemonicsAndSymbols() {
        val dump = "0000000000401136 <main>:\n  401136:\t55                   \tpush   rbp\n  40113e:\te8 fd fe ff ff       \tcall   401040 <puts@plt>\n  db 0x90"
        assertEquals(Palette.Number, colorOf(dump, "asm", "0000000000401136"))
        assertEquals(Palette.Function, colorOf(dump, "asm", "main"))
        assertEquals(Palette.Number, colorOf(dump, "asm", "40113e"))
        assertEquals(Palette.Number, colorOf(dump, "asm", "e8"))
        assertEquals(Palette.Keyword, colorOf(dump, "asm", "push"))
        assertEquals(Palette.Keyword, colorOf(dump, "asm", "call"))
        assertEquals(Palette.Function, colorOf(dump, "asm", "puts@plt"))
        assertEquals(Palette.Keyword, colorOf(dump, "asm", "db"))
        assertEquals(Palette.Variable, colorOf(dump, "asm", "rbp"))
        val c = "int main(void) { return f(0x10UL, 00007fff1234abcd); }"
        assertEquals(Palette.Number, colorOf(c, "c", "0x10UL"))
        assertEquals(Palette.Number, colorOf(c, "c", "00007fff1234abcd"))
        assertEquals(Palette.Function, colorOf(c, "c", "main"))
        assertEquals(Palette.Control, colorOf("if (x) {}", "c", "if"))
        assertEquals(Palette.Type, colorOf(c, "c", "int"))
        assertEquals(Palette.Control, colorOf("#include <stdio.h>", "c", "#include"))
        assertEquals(Palette.Comment, colorOf("x = 1 // if", "c", "// if"))
        assertEquals(Palette.Literal, colorOf("p.send(b'if')", "python", "'if'"))
        assertEquals(Palette.Keyword, colorOf("def f(): pass", "python", "def"))
        val html = "<div class=\"a\">x</div><!-- c -->"
        assertEquals(Palette.Type, colorOf(html, "html", "div"))
        assertEquals(Palette.Attribute, colorOf(html, "html", "class"))
        assertEquals(Palette.Comment, colorOf(html, "html", "<!-- c -->"))
        assertEquals(Palette.Number, colorOf("rip 0x401136 <main+4>", "", "0x401136"))
        assertEquals(Palette.Function, colorOf("rip 0x401136 <main+4>", "", "main"))
        assertNull(colorOf("feedback effaced", "", "effaced"))
    }

    @Test
    fun locksOnlyModelsThatNeedApproval() {
        assertTrue(needsApproval("offered by Anthropic to organizations verified through its verification programs"))
        assertTrue(needsApproval("cybersecurity model for approved defenders conducting authorized research"))
        assertTrue(needsApproval("verify fixes. Access is limited..."))
        assertFalse(needsApproval("Mythos-class model from Anthropic, built for autonomous knowledge work"))
        assertFalse(needsApproval("performance on SWE-bench Verified, verifying its own work"))
        val list = listOf(ModelInfo("a/image", chat = false), ModelInfo("a/locked", restricted = true), ModelInfo("a/open"))
        assertEquals(listOf("a/open", "a/locked", "a/image"), searchModels(list, "a/").map { it.id })
    }

    @Test
    fun tidyKeepsCodeAndCollapsesRepeats() {
        val code = "```c\nint a;   \n\n\n\nx\nx\nx\n```"
        assertEquals("a\n\n\nb (같은 줄 4회)\n$code\nend", Compression.tidy("  a  \n\n\n\n\nb\nb\nb\nb\n$code\nend\n\n"))
        assertEquals("```\nopen   ", Compression.tidy("```\nopen   ").let { it + "   " })
    }

    @Test
    fun compressionRestoresCodeAndRejectsLosses() {
        val text = "안녕하세요, 주소 0x401156 에서 `rip` 를 덮는 과정을 아주 자세하게 부탁드립니다 64비트입니다\n```c\nint x = 77;\n```"
        val masked = Compression.mask(text)!!
        assertFalse(masked.text.contains("int x"))
        assertFalse(masked.text.contains("rip"))
        assertEquals("0x401156 `rip` 덮기, 64비트\n```c\nint x = 77;\n```", masked.restore("0x401156 [[2]] 덮기, 64비트\n[[1]]"))
        assertNull(masked.restore("0x401157 [[2]] 덮기, 64비트 [[1]]"))
        assertNull(masked.restore("0x401156 덮기, 64비트 [[1]]"))
        assertNull(masked.restore("0x401156 [[2]] [[2]] 64비트 [[1]]"))
        assertNull(masked.restore(""))
        assertNull(masked.restore(masked.text + " 더 길어진 글"))
        assertNull(Compression.mask("a [[1]] b"))
        assertTrue(Compression.mask("값 \$1 `a\$1b` " + "글 ".repeat(20))!!.restore("[[1]]") == "`a\$1b`")
    }

    @Test
    fun compressesWithAiOnlyWhenItPays() {
        val cheap = ModelInfo("openai/gpt-4o-mini", promptPrice = 0.15e-6, completionPrice = 0.6e-6)
        val big = ModelInfo("a/big", promptPrice = 2e-6, completionPrice = 10e-6)
        val all = listOf(cheap, big)
        assertEquals(cheap, Compression.chooseModel(all, big, 1000, 1.0))
        assertNull(Compression.chooseModel(all, cheap, 1000, 1.0))
        assertNull(Compression.chooseModel(all, big, 20, 1.0))
        assertNull(Compression.chooseModel(all, big, 1000, 0.0001))
        assertNull(Compression.chooseModel(all, null, 1000, 1.0))
        assertNull(Compression.chooseModel(listOf(big), big, 1000, 1.0))
    }

    @Test
    fun rouletteSkipsUnusableAndCurrentModels() {
        val list = listOf(ModelInfo("a/now"), ModelInfo("a/ok"), ModelInfo("a/img", chat = false), ModelInfo("a/lock", restricted = true))
        assertEquals(listOf("a/ok"), rouletteCandidates(list, "a/now").map { it.id })
    }
}
