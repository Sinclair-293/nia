package com.nodus.app.data

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nodus.app.logic.Ssh
import com.nodus.app.logic.cleanName
import com.nodus.app.logic.makeTitle
import com.nodus.app.net.count
import com.nodus.app.net.dbl
import com.nodus.app.net.int
import com.nodus.app.net.items
import com.nodus.app.net.money
import com.nodus.app.net.obj
import com.nodus.app.net.str
import com.nodus.app.tr
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class BackupData(val sessions: List<ChatSession>, val personalization: Personalization?)

object Backup {
    /** 앱 이름이 Nodus였을 때 만든 백업도 읽도록 그대로 둔다. */
    private const val FORMAT = "nodus-backup"

    /** 텍스트 첨부는 512KB까지라 이보다 많을 수 없다. 큰 값을 그대로 두면 합계가 넘쳐 음수가 된다. */
    private const val MAX_FILE_TOKENS = 1_000_000
    private val gson = Gson()
    private val pretty = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    /** 세션과 첨부 ID는 파일 이름이 되므로 경로 문자가 섞인 ID를 받아들이지 않는다. */
    private val safeId = Regex("[A-Za-z0-9-]{1,64}")

    fun encodeSession(session: ChatSession): String = gson.toJson(session)

    fun decodeSession(json: String): ChatSession? =
        runCatching { decodeSession(JsonParser.parseString(json).asJsonObject) }.getOrNull()

    /** API 키는 백업에 넣지 않는다. */
    fun exportJson(sessions: List<ChatSession>, personalization: Personalization): String =
        pretty.toJson(
            linkedMapOf(
                "format" to FORMAT,
                "version" to 1,
                "exportedAt" to System.currentTimeMillis(),
                "personalization" to personalization,
                "sessions" to sessions,
            ),
        )

    fun importJson(text: String): BackupData {
        val root = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
        require(root != null && root.str("format") == FORMAT) { tr("Caerbannog JSON 백업 파일이 아닙니다.", "This is not a Caerbannog JSON backup file.") }
        val sessions = root.items("sessions").filter { it.isJsonObject }
            .map { decodeSession(it.asJsonObject) }
        return BackupData(sessions, root.obj("personalization")?.let(::decodePersonalization))
    }

    fun exportMarkdown(sessions: List<ChatSession>): String = buildString {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        append(tr("# Caerbannog 대화 백업\n", "# Caerbannog chat backup\n"))
        for (session in sessions) {
            append("\n---\n\n## ${session.title}\n\n")
            append(tr(
                "- 모델: ${session.model}\n- 마지막 수정: ${time.format(Date(session.updatedAt))}\n",
                "- Model: ${session.model}\n- Last modified: ${time.format(Date(session.updatedAt))}\n",
            ))
            for (message in session.messages) {
                val who = when (message.role) {
                    Role.USER -> tr("사용자", "User")
                    Role.ASSISTANT -> "AI (${message.model})"
                    else -> tr("안내", "Notice")
                }
                append("\n### $who\n\n${message.content}\n")
                message.attachments.forEach { append(tr("\n첨부: ${it.name}\n", "\nAttachment: ${it.name}\n")) }
                message.error?.let { append("\n> $it\n") }
                // 합치지 않은 글에는 조각의 결과가 그대로 들어 있다.
                message.parallel?.takeIf { it.merged }?.pieces?.forEachIndexed { i, piece ->
                    append(tr("\n#### 조각 ${i + 1}: ${piece.title}\n", "\n#### Part ${i + 1}: ${piece.title}\n"))
                    append("\n${piece.answer.content}\n")
                }
                message.citations.forEach { append("\n- [${it.title}](${it.url})") }
                if (message.citations.isNotEmpty()) append("\n")
            }
        }
    }

    private fun decodeSession(o: JsonObject): ChatSession {
        val now = System.currentTimeMillis()
        val updated = o.dbl("updatedAt")?.toLong() ?: now
        return ChatSession(
            id = o.str("id")?.takeIf { safeId.matches(it) } ?: UUID.randomUUID().toString(),
            title = o.str("title")?.let(::withoutCommand) ?: tr("가져온 대화", "Imported chat"),
            model = o.str("model").orEmpty(),
            createdAt = o.dbl("createdAt")?.toLong() ?: updated,
            updatedAt = updated,
            messages = uniqueIds(o.items("messages").filter { it.isJsonObject }.map { decodeMessage(it.asJsonObject) }),
            pinned = o.str("pinned") == "true",
        )
    }

    /** 1.22.0까지는 SSH 결과로 시작한 대화의 제목에 명령이 들어갔다. 제목은 잠겨도 보인다. */
    private fun withoutCommand(title: String) = if (title.startsWith(Ssh.PREFIX)) makeTitle(title) else title

    /**
     * 메시지 ID는 화면 목록(LazyColumn)의 key라서 한 대화 안에서 겹치면 앱이 종료된다.
     * 가려진 버전도 화면에 나올 수 있으므로 함께 확인하고, 겹치는 메시지는 버리고 겹치는 버전에는 새 ID를 준다.
     */
    private fun uniqueIds(messages: List<ChatMessage>): List<ChatMessage> {
        val shown = messages.distinctBy { it.id }
        val used = shown.mapTo(mutableSetOf()) { it.id }
        return shown.map { m ->
            m.copy(versions = m.versions.map { if (used.add(it.id)) it else it.copy(id = UUID.randomUUID().toString()) })
        }
    }

    private fun decodeMessage(o: JsonObject): ChatMessage {
        val versions = o.items("versions").filter { it.isJsonObject }.map { decodeVersion(it.asJsonObject) }
        return decodeVersion(o).copy(versions = versions, versionIndex = (o.int("versionIndex") ?: 0).coerceIn(0, versions.size))
    }

    private fun decodeVersion(o: JsonObject) = decodeAnswer(o).copy(parallel = o.obj("parallel")?.let(::decodeParallel))

    private fun decodeParallel(o: JsonObject): Parallel? {
        val pieces = o.items("pieces").filter { it.isJsonObject }.take(Parallel.MAX_PIECES).map {
            val p = it.asJsonObject
            Piece(
                title = p.str("title").orEmpty(),
                task = p.str("task").orEmpty(),
                messages = p.strings("messages"),
                files = p.strings("files"),
                model = p.str("model").orEmpty(),
                turns = p.items("turns").filter { turn -> turn.isJsonObject }.map { turn -> decodeAnswer(turn.asJsonObject) },
                answer = p.obj("answer")?.let(::decodeAnswer) ?: ChatMessage(role = Role.ASSISTANT),
                started = p.str("started") == "true",
                done = p.str("done") == "true",
                seconds = p.money("seconds") ?: 0.0,
                after = p.numbers("after"),
                skipped = p.str("skipped") == "true",
                from = p.numbers("from"),
                retest = p.numbers("retest"),
                asked = p.str("asked").orEmpty(),
                criteria = p.obj("criteria")?.let { c -> Criteria(c.str("success").orEmpty(), c.str("failure").orEmpty(), c.str("stop").orEmpty()) } ?: Criteria(),
            )
        }
        if (pieces.isEmpty()) return null
        return Parallel(
            pieces = pieces.mapIndexed { i, piece -> piece.copy(after = piece.after.filter { it in pieces.indices && it != i }) },
            limit = (o.int("limit") ?: 1).coerceIn(1, Parallel.MAX_PLANNED),
            judge = o.obj("judge")?.let(::decodeAnswer) ?: ChatMessage(role = Role.ASSISTANT),
            merger = o.str("merger").orEmpty(),
            merge = o.obj("merge")?.let(::decodeAnswer),
            repair = o.obj("repair")?.let(::decodeAnswer),
            report = o.obj("report")?.let {
                MergeReport(it.count("lost") ?: 0, it.strings("added"), it.strings("misplaced"), it.numbers("uncited"))
            },
            requests = o.count("requests") ?: 0,
            seconds = o.money("seconds") ?: 0.0,
            earlierCost = o.money("earlierCost") ?: 0.0,
            goals = o.items("goals").filter { it.isJsonObject }.map {
                val g = it.asJsonObject
                Goal(g.str("text").orEmpty(), g.str("met") == "true", g.numbers("evidence"))
            },
            facts = o.items("facts").filter { it.isJsonObject }.take(Parallel.MAX_FACTS).map {
                val f = it.asJsonObject
                Fact(f.int("piece") ?: 0, f.str("text").orEmpty(), f.str("asset").orEmpty())
            },
            findings = o.items("findings").filter { it.isJsonObject }.take(Parallel.MAX_FINDINGS).map {
                val f = it.asJsonObject
                Finding(
                    f.int("piece") ?: 0, f.str("text").orEmpty(), f.str("quote").orEmpty(),
                    proven = f.str("proven") == "true", verdict = Verdict.entries.firstOrNull { v -> v.name == f.str("verdict") } ?: Verdict.NONE,
                    asset = f.str("asset").orEmpty(),
                )
            },
            fixes = o.items("fixes").filter { it.isJsonObject }.take(Parallel.MAX_FIXES).mapNotNull {
                val f = it.asJsonObject
                val kind = Correction.Kind.entries.firstOrNull { k -> k.name == f.str("kind") } ?: return@mapNotNull null
                Correction(kind, f.int("place") ?: -1, f.str("wrong").orEmpty(), f.str("text").orEmpty(), f.numbers("evidence"))
            },
            todo = o.strings("todo"),
            hints = o.strings("hints").take(Parallel.MAX_HINTS),
            tokens = o.long("tokens"),
            earlierTokens = o.long("earlierTokens"),
            capped = o.str("capped") == "true",
            plans = o.items("plans").filter { it.isJsonObject }.map { decodeAnswer(it.asJsonObject) },
            refines = o.items("refines").filter { it.isJsonObject }.map { decodeAnswer(it.asJsonObject) },
            returned = o.strings("returned"),
        )
    }

    private fun JsonObject.long(key: String) = str(key)?.toLongOrNull()?.coerceAtLeast(0) ?: 0

    private fun JsonObject.numbers(key: String) = strings(key).mapNotNull(String::toIntOrNull)

    private fun JsonObject.strings(key: String) = items(key).filter { it.isJsonPrimitive }.map { it.asString }

    private fun decodeAnswer(o: JsonObject) = ChatMessage(
        id = o.str("id") ?: UUID.randomUUID().toString(),
        role = o.str("role")?.takeIf { it == Role.USER || it == Role.ASSISTANT } ?: Role.NOTICE,
        content = o.str("content").orEmpty(),
        original = o.str("original").orEmpty(),
        reasoning = o.str("reasoning").orEmpty(),
        model = o.str("model").orEmpty(),
        cost = o.money("cost"),
        outputTokens = o.count("outputTokens"),
        outputEstimated = o.str("outputEstimated") == "true",
        promptTokens = o.count("promptTokens"),
        cachedTokens = o.count("cachedTokens") ?: 0,
        hiddenTokens = o.count("hiddenTokens") ?: 0,
        seconds = o.money("seconds"),
        citations = o.items("citations").filter { it.isJsonObject }.mapNotNull {
            val c = it.asJsonObject
            c.str("url")?.let { url -> Citation(c.str("title") ?: url, url) }
        },
        attachments = o.items("attachments").filter { it.isJsonObject }.mapNotNull {
            val a = it.asJsonObject
            val id = a.str("id")?.takeIf(safeId::matches) ?: return@mapNotNull null
            Attachment(
                id = id,
                name = cleanName(a.str("name").orEmpty()),
                size = a.money("size")?.toLong() ?: 0,
                tokens = (a.count("tokens") ?: 0).coerceAtMost(MAX_FILE_TOKENS),
                repoPath = a.str("repoPath").orEmpty(),
                repoSha = a.str("repoSha").orEmpty(),
                mime = a.str("mime").orEmpty(),
            )
        },
        error = o.str("error"),
        createdAt = o.dbl("createdAt")?.toLong() ?: 0L,
    )

    private fun decodePersonalization(o: JsonObject) = Personalization(
        enabled = o.str("enabled") != "false",
        memories = o.items("memories").filter { it.isJsonObject }
            .mapNotNull { it.asJsonObject.str("text") }.map { MemoryItem(text = it) },
        preferences = o.str("preferences").orEmpty(),
        formatChips = o.strings("formatChips"),
        customFormat = o.str("customFormat").orEmpty(),
    )
}
