package com.nia.studio

import com.google.gson.JsonParser
import com.nia.studio.logic.decodeUtf8
import com.nia.studio.logic.isAllCrlf
import com.nia.studio.logic.isRepoPath
import com.nia.studio.logic.languageOf
import com.nia.studio.logic.lineCount
import com.nia.studio.logic.normalizeRepo
import com.nia.studio.logic.searchPaths
import com.nia.studio.net.ApiException
import com.nia.studio.net.GitHubClient
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GitHubClientTest {
    private val server = MockWebServer()
    private lateinit var client: GitHubClient

    @Before
    fun start() {
        server.start()
        client = GitHubClient(server.url("/").toString())
    }

    @After
    fun stop() = server.shutdown()

    private fun reply(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))

    @Test
    fun listsOnlyRegularFilesAndEncodesBranch() = runBlocking {
        reply(
            """{"truncated":true,"tree":[{"path":"a","mode":"040000","type":"tree"},{"path":"a/b.c","mode":"100644","type":"blob"},
            {"path":"link","mode":"120000","type":"blob"},{"path":"sub","mode":"160000","type":"commit"}]}""",
        )
        val tree = client.tree("TOK", "me/app", "feature/x")
        assertEquals(listOf("a/b.c"), tree.paths)
        assertTrue(tree.truncated)
        val request = server.takeRequest()
        assertEquals("/repos/me/app/git/trees/feature%2Fx?recursive=1", request.path)
        assertEquals("Bearer TOK", request.getHeader("Authorization"))
    }

    @Test
    fun readsWrappedBase64() = runBlocking {
        val text = "한글 주석 ".repeat(20)
        val wrapped = Base64.getMimeEncoder(60, "\n".toByteArray()).encodeToString(text.toByteArray()).replace("\n", "\\n")
        reply("""{"type":"file","encoding":"base64","size":300,"sha":"s1","content":"$wrapped\n"}""")
        val content = client.content("T", "me/app", "main", "src/한 글.kt")
        assertEquals(text, decodeUtf8(content.bytes!!))
        assertEquals("s1", content.sha)
        assertEquals("/repos/me/app/contents/src/%ED%95%9C%20%EA%B8%80.kt?ref=main", server.takeRequest().path)
        reply("""{"type":"file","encoding":"none","size":2000000,"sha":"s2","content":""}""")
        assertNull(client.content("T", "me/app", "main", "big").bytes)
        reply("""[{"type":"file"}]""")
        assertThrows(IOException::class.java) { runBlocking { client.content("T", "me/app", "main", "dir") } }
        Unit
    }

    @Test
    fun sendsShaOnlyForExistingFiles() = runBlocking {
        val ok = """{"content":{"sha":"new"},"commit":{"sha":"c0ffee"}}"""
        reply(ok)
        val pushed = client.put("T", "me/app", "main", "a.py", "메시지", "print(1)\n".toByteArray(), "old")
        assertEquals("new", pushed.sha)
        assertEquals("c0ffee", pushed.commit)
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        val body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
        assertEquals("old", body.get("sha").asString)
        assertEquals("main", body.get("branch").asString)
        assertEquals("메시지", body.get("message").asString)
        assertEquals("print(1)\n", String(Base64.getDecoder().decode(body.get("content").asString)))
        reply(ok, 201)
        client.put("T", "me/app", "main", "b.py", "m", ByteArray(0), null)
        assertFalse(JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject.has("sha"))
        reply("""{"message":"b.py does not match old"}""", 409)
        val error = assertThrows(ApiException::class.java) {
            runBlocking { client.put("T", "me/app", "main", "b.py", "m", ByteArray(0), "old") }
        }
        assertEquals(409, error.code)
    }

    @Test
    fun repoHelpers() {
        assertEquals("me/app", normalizeRepo(" https://github.com/me/app.git "))
        assertEquals("me/app.kt", normalizeRepo("me/app.kt"))
        listOf("app", "me/app/x", "me/..", "me/", "https://evil.com/me/app").forEach { assertNull(it, normalizeRepo(it)) }
        assertTrue(isRepoPath(".github/workflows/a b.yml"))
        listOf("", "/a", "a/", "a//b", "../x", "a/../../user", "a/./b").forEach { assertFalse(it, isRepoPath(it)) }
        assertEquals(listOf("x/main.c", "main/y.c"), searchPaths(listOf("main/y.c", "z.h", "x/main.c"), "MAIN .c"))
        assertEquals("kt", languageOf("a.b/MainActivity.kt"))
        assertEquals("makefile", languageOf("src.d/Makefile"))
        assertEquals("", languageOf("a.b/LICENSE"))
        assertTrue(isAllCrlf("a\r\nb\r\n"))
        assertFalse(isAllCrlf("a\r\nb\n"))
        assertFalse(isAllCrlf("a"))
        assertNull(decodeUtf8(byteArrayOf(0xB0.toByte(), 0xA1.toByte())))
        assertNull(decodeUtf8(byteArrayOf(65, 0)))
        assertEquals(listOf(0, 1, 1, 2), listOf("", "a", "a\n", "a\nb").map(::lineCount))
    }
}
