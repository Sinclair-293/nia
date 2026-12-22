package com.nodus.app

import com.google.gson.Gson
import com.nodus.app.data.AppSettings
import com.nodus.app.data.MemoryItem
import com.nodus.app.data.PdfEngine
import com.nodus.app.data.Personalization
import com.nodus.app.data.PresetMode
import com.nodus.app.logic.CachePolicy
import com.nodus.app.logic.DataPolicy
import com.nodus.app.logic.ErrorAnalysis
import com.nodus.app.logic.FORMAT_CHIPS
import com.nodus.app.logic.FollowUp
import com.nodus.app.logic.NcCommand
import com.nodus.app.logic.Netcat
import com.nodus.app.logic.PromptBuilder
import com.nodus.app.logic.ReasoningEffort
import com.nodus.app.logic.SearchMode
import com.nodus.app.logic.makeTitle
import com.nodus.app.net.TcpClient
import java.net.SocketTimeoutException
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageTest {
    private val hangul = Regex("[가-힣]")

    @After
    fun korean() = Language.use(AppLanguage.KO)

    private fun assertEnglish(text: String) = assertFalse(text, hangul.containsMatchIn(text))

    @Test
    fun followsDeviceUnlessChosen() {
        Language.use(AppLanguage.AUTO, Locale.KOREA)
        assertFalse(Language.english)
        Language.use(AppLanguage.AUTO, Locale.JAPAN)
        assertTrue(Language.english)
        Language.use(AppLanguage.KO, Locale.US)
        assertFalse(Language.english)
        Language.use(AppLanguage.EN, Locale.KOREA)
        assertTrue(Language.english)
        // 언어 항목이 없는 이전 설정과 모르는 값은 시스템 설정을 따른다.
        assertEquals(AppLanguage.AUTO, AppLanguage.of(Gson().fromJson("{}", AppSettings::class.java).language))
        assertEquals(AppLanguage.AUTO, AppLanguage.of("FR"))
    }

    @Test
    fun englishHasNoKorean() {
        Language.use(AppLanguage.EN)
        val labels = PresetMode.entries.map { it.label } + PdfEngine.entries.map { it.label } + DataPolicy.entries.map { it.label } +
            CachePolicy.entries.map { it.label } + ReasoningEffort.entries.map { it.label } + SearchMode.entries.map { it.label + it.description } +
            FORMAT_CHIPS.map { it.label } + FollowUp.ESCALATE + FollowUp.CONTINUE + ErrorAnalysis.fromCode("c", "x", "y".repeat(9000))
        labels.forEach(::assertEnglish)
        PresetMode.entries.forEach { mode ->
            val settings = AppSettings(mode = mode.name, strictMode = true, researchFraming = true, webSearch = "AUTO")
            val personal = Personalization(
                memories = listOf(MemoryItem(text = "m")), preferences = "p", formatChips = FORMAT_CHIPS.map { it.id }, customFormat = "c",
            )
            assertEnglish(PromptBuilder.build(settings, personal))
        }
        assertEnglish((Netcat.parse("/nc a") as NcCommand.Invalid).message)
        assertEnglish(Netcat.report("/nc a 1", "1.2.3.4", byteArrayOf(1), ByteArray(5000) { 65 }, Netcat.RUNNING))
    }

    /** 1.17.3까지 저장한 값과 다른 언어로 만든 대화를 그대로 알아봐야 한다. */
    @Test
    fun savedValuesSurviveSwitching() {
        val old = Personalization(formatChips = listOf("음슴체/간결체"))
        assertTrue(PromptBuilder.build(AppSettings(), old).contains("음슴체(~함, ~임)"))
        val korean = Netcat.report("/nc a 1", null, null, ByteArray(0), Netcat.RUNNING)
        val question = ErrorAnalysis.fromLog("boom")
        Language.use(AppLanguage.EN)
        assertTrue(PromptBuilder.build(AppSettings(), old).contains("terse"))
        assertEquals("> /nc a 1\nX", Netcat.interrupted(korean, "X"))
        assertEquals("Error analysis", makeTitle(question))
        val english = Netcat.report("/nc a 1", null, null, ByteArray(0), Netcat.RUNNING)
        Language.use(AppLanguage.KO)
        assertEquals("> /nc a 1\nX", Netcat.interrupted(english, "X"))
        assertNull(Netcat.interrupted("> /nc a 1\nclosed", "X"))
    }

    /** 직접 만든 시간 초과 설명은 어느 언어로든 일반적인 말로 바뀌지 않아야 한다. */
    @Test
    fun timeoutReasonIsKept() {
        Language.use(AppLanguage.EN)
        val reason = "Could not connect within 10 seconds."
        assertEquals(reason, TcpClient.describe(SocketTimeoutException(reason)))
        assertEquals("The connection timed out.", TcpClient.describe(SocketTimeoutException("Read timed out")))
    }

    @Test
    fun plurals() = assertEquals("0 lines, 1 line, 2 lines", listOf(0, 1, 2).joinToString { plural(it, "line") })
}
