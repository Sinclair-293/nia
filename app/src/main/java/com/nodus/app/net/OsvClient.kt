package com.nodus.app.net

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.nodus.app.Outside
import com.nodus.app.tr
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** OSV가 아는 생태계. label은 OSV에 보내는 값, display는 화면에 보여 줄 이름이다. */
enum class OsvEcosystem(val osv: String, private val ko: String, private val en: String) {
    PYPI("PyPI", "pip (PyPI)", "pip (PyPI)"),
    NPM("npm", "npm", "npm"),
    CARGO("crates.io", "Rust (crates.io)", "Rust (crates.io)"),
    GO("Go", "Go", "Go"),
    RUBYGEMS("RubyGems", "Ruby (RubyGems)", "Ruby (RubyGems)"),
    MAVEN("Maven", "Java (Maven)", "Java (Maven)"),
    NUGET("NuGet", ".NET (NuGet)", ".NET (NuGet)"),
    PACKAGIST("Packagist", "PHP (Packagist)", "PHP (Packagist)"),
    HEX("Hex", "Elixir (Hex)", "Elixir (Hex)"),
    PUB("Pub", "Dart (Pub)", "Dart (Pub)");

    fun display(): String = tr(ko, en)
}

/** 조회할 패키지 하나 */
data class OsvPackage(val ecosystem: String, val name: String, val version: String)

/** 취약점 하나. cve는 번호나 별칭 중 첫 CVE 번호(없으면 null), id는 OSV/GHSA 번호다. */
data class OsvVuln(val id: String, val cve: String?, val summary: String)

/** 취약점이 하나라도 있는 패키지와 그 취약점들 */
data class OsvFinding(val pkg: OsvPackage, val vulns: List<OsvVuln>)

/**
 * 붙여 넣은 패키지 목록을 OsvPackage로 바꾼다. 생태계마다 흔한 형식(pip freeze, npm ls, mvn dependency:tree, gem list 등)을 받는다.
 * 범위(^4.17.0, >=1.0)로 적은 것은 설치된 버전을 알 수 없으므로 읽지 않는다.
 */
object Osv {
    /** @property unread 패키지로 읽지 못한 줄 */
    data class Parsed(val packages: List<OsvPackage>, val unread: List<String>)

    private val version = Regex("""^v?\d[0-9A-Za-z.+_~-]*$""")
    private val looseVersion = Regex("""^[0-9A-Za-z][0-9A-Za-z._+-]*$""") // Maven은 Finchley.SR1처럼 글자로 시작하기도 한다.
    private val tree = Regex("""^(?:\[INFO]\s*)?[\s├└│─┬|+\\`>*-]*""")
    private val gem = Regex("""^(\S+)\s+\(([^)]+)\)!?$""")
    private val gemPlatform = Regex("""-(?:x86|x64|arm|aarch64|java|universal|mingw|mswin).*$""")
    private val extras = Regex("""\[[^]]*]""")
    private val json = Regex("""^"([^"]+)"\s*:\s*"([^"]+)",?$""")
    private val scopes = setOf("compile", "runtime", "test", "provided", "system", "import")

    fun parse(text: String, eco: OsvEcosystem): Parsed {
        val packages = linkedSetOf<OsvPackage>()
        val unread = mutableListOf<String>()
        text.lineSequence().map(String::trim).filterNot { skipped(it, eco) }.forEach { line ->
            val found = read(line, eco)
            if (found.isEmpty()) unread += line else packages += found
        }
        return Parsed(packages.toList(), unread)
    }

    /** 빈 줄, 주석, 제목 줄처럼 패키지가 아닌 줄 */
    private fun skipped(line: String, eco: OsvEcosystem): Boolean {
        if (line.isEmpty() || line.startsWith("#") || line.startsWith("//") || line.none { it.isLetterOrDigit() }) return true
        val words = line.lowercase().split(Regex("\\s+"))
        return when (eco) {
            OsvEcosystem.PYPI -> words.take(2) == listOf("package", "version") || line.startsWith("-") && !line.startsWith("-e") && !line.startsWith("--editable")
            OsvEcosystem.RUBYGEMS -> line.startsWith("***")
            OsvEcosystem.GO -> words[0] == "module" || words[0] == "go" || words[0] == "toolchain" || line == "require (" || words.getOrNull(1)?.endsWith("/go.mod") == true
            else -> false
        }
    }

    /** gem list처럼 한 줄에 버전이 여럿이면 여러 개가 된다. */
    private fun read(raw: String, eco: OsvEcosystem): List<OsvPackage> {
        val line = when (eco) {
            OsvEcosystem.PYPI -> raw.substringBefore('#').substringBefore(';').trim().trimEnd('\\').replace(extras, "")
            OsvEcosystem.GO -> raw.substringBefore("//").removePrefix("require ")
            OsvEcosystem.RUBYGEMS -> raw
            else -> raw.substringBefore(" #").replace(tree, "")
        }.trim()
        if (eco == OsvEcosystem.MAVEN) return listOfNotNull(maven(line))
        if (eco == OsvEcosystem.RUBYGEMS) gem.matchEntire(line)?.let { match ->
            return match.groupValues[2].split(',').mapNotNull { make(eco, match.groupValues[1], it.trim().removePrefix("default: ").substringBefore(' ').replace(gemPlatform, "")) }
        }
        json.matchEntire(line)?.let { return listOfNotNull(make(eco, it.groupValues[1], it.groupValues[2])) }
        val words = line.split(Regex("\\s+"))
        // npm의 @scope/name@1.0.0은 마지막 @ 뒤가 버전이다.
        val first = words[0].replaceFirst("===", "==")
        val cut = if ("==" in first) first.indexOf("==") else first.lastIndexOf('@')
        if (cut > 0) return listOfNotNull(make(eco, first.substring(0, cut), first.substring(cut).trimStart('=', '@')))
        if (words.size < 2) return emptyList()
        // dotnet list package는 요청한 버전과 설치된 버전을 차례로 적는다.
        val at = if (eco == OsvEcosystem.NUGET && words.size == 3 && version.matches(words[2])) 2 else 1
        // name == 1.2.3처럼 띄어 쓴 것
        return listOfNotNull(make(eco, words[0], if (words[1] == "==" && words.size == 3) words[2] else words[at]))
    }

    /** group:artifact:version, 또는 mvn의 group:artifact:jar[:classifier]:version:scope, Gradle의 group:artifact:1.0 -> 1.2 (*) */
    private fun maven(line: String): OsvPackage? {
        val parts = line.substringBefore(' ').split(':').let { if (it.last() in scopes) it.dropLast(1) else it }
        if (parts.size < 2) return null
        val chosen = line.substringAfter("-> ", "").substringBefore(' ')
        val number = chosen.ifEmpty { parts.drop(2).lastOrNull() ?: return null }
        if (parts[0].isEmpty() || parts[1].isEmpty() || !looseVersion.matches(number) || number == "jar") return null
        return OsvPackage(OsvEcosystem.MAVEN.osv, "${parts[0]}:${parts[1]}", number)
    }

    private fun make(eco: OsvEcosystem, name: String, number: String): OsvPackage? {
        if (name.isEmpty() || name.none { it.isLetterOrDigit() } || !version.matches(number)) return null
        return OsvPackage(eco.osv, name, number.removePrefix("v"))
    }

    /** 같은 취약점이 GHSA와 PYSEC처럼 여러 번호로 올라온 것을 하나로 모은다. 요약은 짧게 적힌 쪽을 쓴다. */
    internal fun merge(entries: List<JsonObject>): List<OsvVuln> {
        class Group(val names: MutableSet<String>, val entries: MutableList<JsonObject>)
        val groups = mutableListOf<Group>()
        for (entry in entries) {
            if (entry.str("withdrawn") != null) continue
            val id = entry.str("id")?.takeIf { it.isNotEmpty() } ?: continue
            val names = entry.items("aliases").mapNotNull { (it as? JsonPrimitive)?.asString } + id
            val group = groups.firstOrNull { group -> names.any { it in group.names } } ?: Group(mutableSetOf(), mutableListOf()).also { groups += it }
            group.names += names
            group.entries += entry
        }
        return groups.map { group ->
            val best = group.entries.firstOrNull { !it.str("summary").isNullOrBlank() } ?: group.entries.first()
            OsvVuln(
                id = best.str("id").orEmpty(),
                cve = group.names.firstOrNull { it.startsWith("CVE-") },
                summary = best.str("summary")?.takeIf { it.isNotBlank() } ?: best.str("details").orEmpty().replace(Regex("\\s+"), " ").trim().take(200),
            )
        }
    }
}

/** osv.dev에 폰에서 직접 조회한다. 패키지 목록은 AI 제공사로 가지 않는다. 실패하면 IOException을 던진다. */
class OsvClient(baseUrl: String = Outside.urls.osv) {
    private val base = baseUrl.toHttpUrl()
    private val jsonType = "application/json".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .dispatcher(manyStreams())
        .followSslRedirects(false)
        .build()

    /**
     * 취약점이 있는 패키지만 돌려준다. 먼저 querybatch로 어느 패키지가 걸리는지 한 번에 보고,
     * 걸린 패키지만 query로 다시 불러 CVE 번호와 요약을 채운다.
     */
    suspend fun scan(packages: List<OsvPackage>): List<OsvFinding> = withContext(Dispatchers.IO) {
        packages.chunked(BATCH).flatMap { part ->
            ensureActive()
            val hits = queryBatch(part)
            part.filterIndexed { i, _ -> hits[i] }
        }.chunked(PARALLEL).flatMap { part ->
            part.map { async { OsvFinding(it, detail(it)) } }.awaitAll()
        }.filter { it.vulns.isNotEmpty() }
    }

    /** 패키지별로 취약점이 하나라도 있는지. 입력 순서와 같은 길이로 돌려준다. */
    private suspend fun queryBatch(packages: List<OsvPackage>): List<Boolean> {
        val queries = JsonArray()
        packages.forEach { queries.add(queryBody(it)) }
        val results = post("v1/querybatch", JsonObject().apply { add("queries", queries) }).items("results")
        // 순서로 짝을 맞추므로 수가 다르면 어느 패키지의 결과인지 알 수 없다.
        if (results.size != packages.size) throw unreadable()
        return results.map { (it as? JsonObject)?.run { items("vulns").isNotEmpty() || str("next_page_token") != null } == true }
    }

    /** 패키지 하나의 취약점을 CVE 번호, 요약과 함께 불러온다. 많으면 여러 쪽으로 나뉘어 온다. */
    private suspend fun detail(pkg: OsvPackage): List<OsvVuln> {
        val all = mutableListOf<JsonObject>()
        var page: String? = null
        do {
            val root = post("v1/query", queryBody(pkg).apply { page?.let { addProperty("page_token", it) } })
            all += root.items("vulns").filterIsInstance<JsonObject>()
            page = root.str("next_page_token")?.takeIf { it.isNotEmpty() && it != page }
        } while (page != null)
        return Osv.merge(all)
    }

    private fun queryBody(pkg: OsvPackage) = JsonObject().apply {
        add("package", JsonObject().apply {
            addProperty("ecosystem", pkg.ecosystem)
            addProperty("name", pkg.name)
        })
        addProperty("version", pkg.version)
    }

    private suspend fun post(path: String, body: JsonObject): JsonObject {
        val url = base.newBuilder().addPathSegments(path).build()
        val request = Request.Builder().url(url).post(body.toString().toRequestBody(jsonType)).build()
        return http.newCall(request).read { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException(tr(
                "CVE 조회에 실패했습니다 (HTTP ${response.code}).",
                "CVE lookup failed (HTTP ${response.code}).",
            ))
            runCatching { JsonParser.parseString(text) }.getOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                ?: throw unreadable()
        }
    }

    private fun unreadable() = IOException(tr("CVE 조회 응답을 해석하지 못했습니다.", "Could not parse the CVE lookup response."))

    private companion object {
        /** querybatch가 한 번에 받는 수 */
        const val BATCH = 1000
        const val PARALLEL = 6
    }
}
