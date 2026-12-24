package com.nodus.app.net

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nodus.app.tr
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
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

/** 취약점 하나. cve는 별칭 중 첫 CVE 번호(없으면 null), id는 OSV/GHSA 번호다. */
data class OsvVuln(val id: String, val cve: String?, val summary: String)

/** 취약점이 하나라도 있는 패키지와 그 취약점들 */
data class OsvFinding(val pkg: OsvPackage, val vulns: List<OsvVuln>)

/** 붙여 넣은 패키지 목록을 OsvPackage로 바꾼다. 생태계마다 흔한 형식을 받는다. */
object Osv {
    /** 한 번에 조회할 수 있는 패키지 수. 넘으면 앞에서부터 자른다. */
    const val MAX = 100

    /** 패키지 하나가 가질 수 있는 취약점 수. 넘으면 앞에서부터 자른다. */
    const val MAX_VULNS = 30

    private val nameVersion = Regex("""^(\S+)==(\S+)$""") // pip freeze: name==version
    private val gemRe = Regex("""^(\S+)\s+\(([^)]+)\)$""") // RubyGems: gem (1.2.3)
    private val spaceRe = Regex("""^(\S+)\s+(\S+)$""") // name version

    fun parse(text: String, eco: OsvEcosystem): List<OsvPackage> =
        text.lineSequence().mapNotNull { parseLine(it, eco) }.take(MAX).toList()

    private fun parseLine(raw: String, eco: OsvEcosystem): OsvPackage? {
        val line = raw.substringBefore('#').trim()
        if (line.isEmpty()) return null
        if (eco == OsvEcosystem.MAVEN) {
            val parts = line.split(':')
            if (parts.size >= 3) return make(eco, "${parts[0].trim()}:${parts[1].trim()}", parts.last())
        }
        nameVersion.matchEntire(line)?.let { return make(eco, it.groupValues[1], it.groupValues[2]) }
        gemRe.matchEntire(line)?.let { return make(eco, it.groupValues[1], it.groupValues[2]) }
        // npm 범위 패키지(@scope/name@1.0.0) 포함: 버전은 마지막 @ 뒤에 온다.
        val at = line.lastIndexOf('@')
        if (at > 0) {
            val name = line.substring(0, at).trim()
            val version = line.substring(at + 1).trim()
            if (name.isNotEmpty() && version.isNotEmpty() && ' ' !in version) return make(eco, name, version)
        }
        spaceRe.matchEntire(line)?.let { return make(eco, it.groupValues[1], it.groupValues[2]) }
        return null
    }

    private fun make(eco: OsvEcosystem, name: String, version: String): OsvPackage? {
        val v = version.trim().let { if (it.length > 1 && it[0] == 'v' && it[1].isDigit()) it.substring(1) else it }
        val n = name.trim()
        return if (n.isEmpty() || v.isEmpty()) null else OsvPackage(eco.osv, n, v)
    }
}

/** osv.dev에 폰에서 직접 조회한다. 패키지 목록은 AI 제공사로 가지 않는다. 실패하면 IOException을 던진다. */
class OsvClient(baseUrl: String = "https://api.osv.dev/") {
    private val base = baseUrl.toHttpUrl()
    private val jsonType = "application/json".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /**
     * 취약점이 있는 패키지만 돌려준다. 먼저 querybatch로 어느 패키지가 걸리는지 한 번에 보고,
     * 걸린 패키지만 query로 다시 불러 CVE 번호와 요약을 채운다. 요청 수를 1 + 취약 패키지 수로 줄인다.
     */
    suspend fun scan(packages: List<OsvPackage>): List<OsvFinding> = withContext(Dispatchers.IO) {
        if (packages.isEmpty()) return@withContext emptyList()
        val hits = queryBatch(packages)
        packages.filterIndexed { i, _ -> hits.getOrElse(i) { false } }
            .map { pkg -> OsvFinding(pkg, detail(pkg).take(Osv.MAX_VULNS)) }
            .filter { it.vulns.isNotEmpty() }
    }

    /** 패키지별로 취약점이 하나라도 있는지. 입력 순서와 같은 길이로 돌려준다. */
    private fun queryBatch(packages: List<OsvPackage>): List<Boolean> {
        val queries = JsonArray()
        packages.forEach { queries.add(queryBody(it)) }
        val body = JsonObject().apply { add("queries", queries) }
        val root = post("v1/querybatch", body)
        val results = root.items("results")
        return packages.indices.map { i ->
            (results.getOrNull(i) as? JsonObject)?.items("vulns")?.isNotEmpty() == true
        }
    }

    /** 패키지 하나의 취약점을 CVE 번호, 요약과 함께 불러온다. */
    private fun detail(pkg: OsvPackage): List<OsvVuln> {
        val root = post("v1/query", queryBody(pkg))
        return root.items("vulns").filterIsInstance<JsonObject>().map { v ->
            val aliases = v.items("aliases").mapNotNull { (it as? com.google.gson.JsonPrimitive)?.asString }
            OsvVuln(
                id = v.str("id").orEmpty(),
                cve = aliases.firstOrNull { it.startsWith("CVE-") },
                summary = v.str("summary") ?: v.str("details")?.take(200).orEmpty(),
            )
        }.filter { it.id.isNotEmpty() }
    }

    private fun queryBody(pkg: OsvPackage) = JsonObject().apply {
        add("package", JsonObject().apply {
            addProperty("ecosystem", pkg.ecosystem)
            addProperty("name", pkg.name)
        })
        addProperty("version", pkg.version)
    }

    private fun post(path: String, body: JsonObject): JsonObject {
        val url = base.newBuilder().addPathSegments(path).build()
        val request = Request.Builder().url(url).post(body.toString().toRequestBody(jsonType)).build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException(tr(
                "CVE 조회에 실패했습니다 (HTTP ${response.code}).",
                "CVE lookup failed (HTTP ${response.code}).",
            ))
            return runCatching { JsonParser.parseString(text) }.getOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                ?: throw IOException(tr("CVE 조회 응답을 해석하지 못했습니다.", "Could not parse the CVE lookup response."))
        }
    }
}
