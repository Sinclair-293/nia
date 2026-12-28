package com.nodus.app

import com.nodus.app.logic.ArtifactPreview
import com.nodus.app.logic.hiddenCount
import com.nodus.app.logic.linkText
import com.nodus.app.logic.maskHidden
import com.nodus.app.logic.revealHidden
import com.nodus.app.ui.inlineText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HiddenTextTest {
    @Test
    fun revealsCharactersThatHideCode() {
        // Trojan Source 논문(CVE-2021-42574)의 C 예제
        val trojan = "/*\u202E } \u2066if (isAdmin)\u2069 \u2066 begin admins only */"
        assertEquals(4, hiddenCount(trojan))
        assertEquals("/*‹U+202E› } ‹U+2066›if (isAdmin)‹U+2069› ‹U+2066› begin admins only */", revealHidden(trojan))
        assertEquals("const { t,‹U+3164› } = q", revealHidden("const { t,\u3164 } = q"))
        assertEquals("is‹U+200C›Admin", revealHidden("is\u200CAdmin"))
        assertEquals("a‹U+E0041›", revealHidden("a\uDB40\uDC41"))
        assertEquals("a‹U+E0100›‹U+FE01›", revealHidden("a\uDB40\uDD00\uFE01"))
        for (text in listOf(trojan, "x\uDB40\uDC41y", "is\u200DAdmin")) {
            assertEquals(text.length, maskHidden(text).length)
            assertEquals(0, hiddenCount(maskHidden(text)))
        }
    }

    @Test
    fun leavesOrdinaryTextAlone() {
        for (text in listOf("int main() {}\t\r\n", "// 한글 주석 ㅋㅋ ㅏ", "\uFEFFusing System;", "👨\u200D👩\u200D👧 ❤\uFE0F 1\uFE0F\u20E3", "नमस्ते क्\u200Dष", "")) {
            assertEquals(0, hiddenCount(text))
            assertEquals(text, revealHidden(text))
            assertEquals(text, maskHidden(text))
        }
    }

    @Test
    fun showsRealSiteOfMisleadingLinks() {
        assertEquals("https://nvd.nist.gov/vuln (evil.com)", linkText("https://nvd.nist.gov/vuln", "https://evil.com/a"))
        assertEquals("github.com (evil.com)", linkText("github.com", "https://github.com@evil.com/"))
        assertEquals("www.a.kr (b.kr)", linkText("www.a.kr", "http://b.kr:8080/x"))
        assertEquals("https://github.com (github.com.evil.io)", linkText("https://github.com", "https://github.com.evil.io/"))
        for ((label, url) in listOf(
            "NVD" to "https://nvd.nist.gov", "https://nvd.nist.gov" to "https://nvd.nist.gov/vuln/1", "GitHub.com/a" to "https://www.github.com/a",
            "printf.c" to "https://github.com/x", "Node.js 문서" to "https://nodejs.org", "https://www.a.kr" to "https://a.kr/", "www.a.kr/b" to "https://a.kr/b",
        )) assertEquals(label, linkText(label, url))
        assertEquals("보기 https://a.com (b.com)", inlineText("보기 [https://a.com](https://b.com/x)").text)
    }

    @Test
    fun keepsScriptOpenWhenCodeWritesHtml() {
        val html = ArtifactPreview.document("js", "a.innerHTML = '<!-- <script>';")!!
        assertTrue("'<\\!-- <script>'" in html)
        assertTrue("x <!--y" in ArtifactPreview.document("js", "if (x <!--y) z()")!!)
    }
}
