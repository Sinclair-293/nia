package com.nodus.app.net

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nodus.app.Outside
import com.nodus.app.tr
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** GitHub REST API. 실패하면 HTTP 코드를 담은 ApiException을 던진다. */
class GitHubClient(baseUrl: String = Outside.urls.gitHub) {
    private val base = baseUrl.toHttpUrl()
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()

    /** truncated이면 저장소가 너무 커서 GitHub이 목록 일부만 준 것이다. */
    class Tree(val paths: List<String>, val truncated: Boolean)

    /** bytes가 null이면 1MB가 넘어 API가 내용을 주지 않은 것이다. */
    class Content(val sha: String, val size: Long, val bytes: ByteArray?)

    class Pushed(val sha: String, val commit: String)

    suspend fun tree(token: String, repo: String, branch: String): Tree {
        // 브랜치 이름의 '/'는 %2F로 인코딩해야 한다. addPathSegment가 처리한다.
        val url = repoUrl(repo).addPathSegments("git/trees").addPathSegment(branch)
            .addQueryParameter("recursive", "1").build()
        val root = call(token, Request.Builder().url(url))
        val paths = root.items("tree").filter { it.isJsonObject }.map { it.asJsonObject }
            // 폴더, 서브모듈(commit), 심볼릭 링크(120000)는 편집 대상이 아니다.
            .filter { it.str("type") == "blob" && it.str("mode") != "120000" }.mapNotNull { it.str("path") }
        return Tree(paths, root.str("truncated") == "true")
    }

    suspend fun content(token: String, repo: String, branch: String, path: String): Content {
        val root = call(token, Request.Builder().url(contentUrl(repo, path).addQueryParameter("ref", branch).build()))
        val sha = root.str("sha")
        if (root.str("type") != "file" || sha == null) throw IOException(tr("파일이 아닌 경로입니다.", "This path is not a file."))
        val bytes = root.str("content")?.takeIf { root.str("encoding") == "base64" }?.let { text ->
            // GitHub은 60자마다 줄바꿈을 넣어 보내므로 MIME 디코더를 쓴다.
            runCatching { Base64.getMimeDecoder().decode(text) }.getOrElse { throw IOException(tr(
                "파일 내용을 해석할 수 없습니다.",
                "Could not decode the file contents.",
            )) }
        }
        return Content(sha, root.dbl("size")?.toLong() ?: 0, bytes)
    }

    /** sha가 null이면 새 파일을 만든다. sha가 원격의 현재 값과 다르면 409로 실패한다. */
    suspend fun put(
        token: String,
        repo: String,
        branch: String,
        path: String,
        message: String,
        bytes: ByteArray,
        sha: String?,
    ): Pushed {
        val body = JsonObject().apply {
            addProperty("message", message)
            addProperty("content", Base64.getEncoder().encodeToString(bytes))
            addProperty("branch", branch)
            if (sha != null) addProperty("sha", sha)
        }
        val root = call(
            token,
            Request.Builder().url(contentUrl(repo, path).build()).put(body.toString().toRequestBody("application/json".toMediaType())),
        )
        return Pushed(
            root.obj("content")?.str("sha") ?: throw IOException(tr("푸시 응답 형식이 다릅니다.", "Unexpected response format from the push.")),
            root.obj("commit")?.str("sha").orEmpty(),
        )
    }

    private fun repoUrl(repo: String): HttpUrl.Builder = base.newBuilder().addPathSegment("repos").addPathSegments(repo)

    private fun contentUrl(repo: String, path: String): HttpUrl.Builder =
        repoUrl(repo).addPathSegment("contents").apply { path.split('/').forEach { addPathSegment(it) } }

    private suspend fun call(token: String, request: Request.Builder): JsonObject = withContext(Dispatchers.IO) {
        request.header("Accept", "application/vnd.github+json")
        request.bearer(token)
        http.newCall(request.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val json = runCatching { JsonParser.parseString(text) }.getOrNull()
            if (!response.isSuccessful) {
                val message = json?.takeIf { it.isJsonObject }?.asJsonObject?.str("message")
                throw ApiException(response.code, message ?: tr("알 수 없는 오류", "Unknown error"))
            }
            // 폴더를 조회하면 객체 대신 배열이 온다.
            json?.takeIf { it.isJsonObject }?.asJsonObject ?: throw IOException(tr(
                "파일이 아닌 경로이거나 응답 형식이 다릅니다.",
                "This path is not a file, or the response format is unexpected.",
            ))
        }
    }
}
