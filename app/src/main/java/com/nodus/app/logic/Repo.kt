package com.nodus.app.logic

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/** 저장소에서 읽었거나 푸시한 파일의 위치와 그때의 버전(blob sha). */
data class RepoLink(
    val repo: String,
    val branch: String,
    val path: String,
    val sha: String,
    /** 원본의 줄바꿈이 모두 CRLF였는지. 편집은 LF로 하고 푸시할 때 되돌린다. */
    val crlf: Boolean = false,
) {
    val name: String get() = path.substringAfterLast('/')
    val key: String get() = "$repo@$branch:$path"
}

data class RepoFile(val link: RepoLink, val text: String)

/** owner/repo 또는 GitHub 주소를 owner/repo로 바꾼다. 형식이 틀리면 null이다. */
fun normalizeRepo(input: String): String? {
    val text = input.trim().replace(Regex("^(?:https?://)?(?:www\\.)?github\\.com/", RegexOption.IGNORE_CASE), "")
        .removeSuffix("/").removeSuffix(".git")
    return text.takeIf { Regex("[\\w-]+/[\\w.-]+").matches(it) && it.substringAfter('/').any { c -> c != '.' } }
}

/** 저장소 안의 상대 경로로 쓸 수 있는지. "..", 빈 구간은 다른 API 주소로 이어질 수 있어 막는다. */
fun isRepoPath(path: String): Boolean =
    path.isNotEmpty() && path.split('/').none { it.isBlank() || it == "." || it == ".." } && path.none { it.isISOControl() }

fun searchPaths(paths: List<String>, query: String): List<String> {
    val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return paths
    // 파일 이름에 키워드가 많이 든 것을 앞에 둔다.
    return paths.filter { path -> path.lowercase().let { p -> words.all { it in p } } }
        .sortedByDescending { path -> path.substringAfterLast('/').lowercase().let { n -> words.count { it in n } } }
}

fun languageOf(path: String): String {
    val name = path.substringAfterLast('/').lowercase()
    return when {
        name.startsWith("makefile") -> "makefile"
        name.startsWith("dockerfile") || name == "containerfile" -> "dockerfile"
        name == "cmakelists.txt" -> "cmake"
        name == "gemfile" || name == "rakefile" -> "ruby"
        else -> name.substringAfterLast('.', "")
    }
}

/** a.cc와 b.cpp, Makefile과 b.mk처럼 확장자가 달라도 같은 언어의 파일인지. */
fun sameLanguage(path: String, other: String): Boolean =
    canonicalLanguage(languageOf(path)) == canonicalLanguage(languageOf(other))

fun isAllCrlf(text: String): Boolean = "\r\n" in text && !Regex("(?<!\r)\n|\r(?!\n)").containsMatchIn(text)

/** 다시 저장해도 내용이 변하지 않도록 UTF-8만 받는다. 바이너리나 다른 인코딩이면 null이다. */
fun decodeUtf8(bytes: ByteArray): String? {
    if (bytes.any { it == 0.toByte() }) return null
    return try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }
}

fun commitMessage(path: String): String = "Update ${path.substringAfterLast('/')} via Caerbannog"

fun lineCount(text: String): Int = if (text.isEmpty()) 0 else text.removeSuffix("\n").count { it == '\n' } + 1
