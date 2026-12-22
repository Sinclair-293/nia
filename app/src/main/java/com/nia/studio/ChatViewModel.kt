package com.nia.studio

import android.app.Application
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nia.studio.data.AppSettings
import com.nia.studio.data.Attachment
import com.nia.studio.data.AttachmentStore
import com.nia.studio.data.Backup
import com.nia.studio.data.CatalogStore
import com.nia.studio.data.ChatMessage
import com.nia.studio.data.ChatSession
import com.nia.studio.data.Citation
import com.nia.studio.data.DraftStore
import com.nia.studio.data.Drafts
import com.nia.studio.data.MemoryItem
import com.nia.studio.data.ModelInfo
import com.nia.studio.data.Personalization
import com.nia.studio.data.PrefsStore
import com.nia.studio.data.Role
import com.nia.studio.data.SessionStore
import com.nia.studio.data.TextScanner
import com.nia.studio.data.TokenCalibration
import com.nia.studio.data.UsageRecord
import com.nia.studio.logic.Bpe
import com.nia.studio.logic.Budget
import com.nia.studio.logic.Compression
import com.nia.studio.logic.ErrorAnalysis
import com.nia.studio.logic.MESSAGE_OVERHEAD
import com.nia.studio.logic.NcCommand
import com.nia.studio.logic.Netcat
import com.nia.studio.logic.PromptBuilder
import com.nia.studio.logic.ReasoningChoice
import com.nia.studio.logic.ReasoningEffort
import com.nia.studio.logic.RefusalDetector
import com.nia.studio.logic.RepoFile
import com.nia.studio.logic.RepoLink
import com.nia.studio.logic.Segment
import com.nia.studio.logic.SpendPlanner
import com.nia.studio.logic.TokenCounter
import com.nia.studio.logic.artifactFileName
import com.nia.studio.logic.calibrate
import com.nia.studio.logic.estimateTokens
import com.nia.studio.logic.fencedAs
import com.nia.studio.logic.find
import com.nia.studio.logic.formatSize
import com.nia.studio.logic.formatUsd
import com.nia.studio.logic.languageOf
import com.nia.studio.logic.makeTitle
import com.nia.studio.logic.parseMemoryCommand
import com.nia.studio.logic.reasoningFor
import com.nia.studio.logic.runLocalCommand
import com.nia.studio.net.ApiException
import com.nia.studio.net.Balance
import com.nia.studio.net.ChatRequest
import com.nia.studio.net.OpenRouterClient
import com.nia.studio.net.StreamEvent
import com.nia.studio.net.TcpClient
import com.nia.studio.net.TcpEvent
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class Screen { CHAT, SETTINGS, MEMORY }

enum class AlertAction { NONE, SETTINGS, TOP_UP }

data class Alert(val message: String, val action: AlertAction = AlertAction.NONE)

private const val MAX_RECENT_MODELS = 5
private const val MAX_DRAFTS = 30
private const val MAX_INLINE_CODE = 20_000
private const val MODELS_MAX_AGE_MS = 12 * 60 * 60 * 1000L
private const val COMPRESS_TIMEOUT_MS = 30_000L
private const val MAX_REQUEST_ATTACHMENT_BYTES = 20L * 1024 * 1024

/** OpenRouter의 잔액은 사용 직후 잠시 이전 값을 돌려줄 수 있다. */
private const val BALANCE_LAG_MS = 60_000L

private const val BRANCH_SUFFIX = " (분기)"

private fun messageTokens(message: ChatMessage): Int =
    if (message.role == Role.NOTICE) 0 else MESSAGE_OVERHEAD + estimateTokens(message.content) + message.attachments.sumOf { it.tokens }

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = PrefsStore(app)
    private val store = SessionStore(app)
    private val catalogStore = CatalogStore(app)
    private val files = AttachmentStore(app)
    private val draftStore = DraftStore(app)
    private var draftsLoaded = false
    private val client = OpenRouterClient()
    private val tcp = TcpClient()
    private val scanner = TextScanner(app)
    private val startedAt = System.currentTimeMillis()

    var settings by mutableStateOf(prefs.settings)
        private set
    var personalization by mutableStateOf(prefs.personalization)
        private set
    var usage by mutableStateOf(Budget.rollover(prefs.usage, today()))
        private set
    var balance by mutableStateOf<Balance?>(null)
        private set
    var balanceError by mutableStateOf<String?>(null)
        private set

    /** 최근 수정 순. 아직 메시지가 없는 새 대화는 포함하지 않는다. */
    var sessions by mutableStateOf<List<ChatSession>>(emptyList())
        private set
    private var draft by mutableStateOf(ChatSession())
    private var currentId by mutableStateOf(draft.id)
    val current: ChatSession by derivedStateOf { sessions.firstOrNull { it.id == currentId } ?: draft }

    var streamingSessionId by mutableStateOf<String?>(null)
        private set
    private var job: Job? = null

    /** 보내기 전에 프롬프트를 압축하는 중인지. */
    var compressing by mutableStateOf(false)
        private set
    /** /nc로 연결하고 있는 대화. */
    var ncSessionId by mutableStateOf<String?>(null)
        private set
    val busy: Boolean get() = streamingSessionId != null || compressing || ncSessionId != null

    var screen by mutableStateOf(Screen.CHAT)
    var artifact by mutableStateOf<ArtifactState?>(null)
        private set

    /** 고친 코드는 창을 닫아도 앱이 켜져 있는 동안 남는다. */
    private val editedArtifacts = mutableMapOf<Segment.Code, ArtifactState>()
    private val openedRepoFiles = mutableMapOf<String, ArtifactState>()

    // 위장 화면 위에는 알림도 띄우지 않는다.
    val github = GitHubState(viewModelScope, { settings }, ::toast)
    var input by mutableStateOf("")

    /** 위장 화면이 켜져 있는지. 켜져 있어도 생성과 저장은 계속된다. */
    var stealth by mutableStateOf(false)

    var alert by mutableStateOf<Alert?>(null)

    /** 모든 OpenRouter 모델. */
    var catalog by mutableStateOf<List<ModelInfo>>(emptyList())
        private set
    var loadingModels by mutableStateOf(false)
        private set
    var modelsError by mutableStateOf<String?>(null)
        private set

    /** 지금 목록을 서버에서 받은 시각(밀리초). 모르면 0이다. */
    var modelsUpdatedAt by mutableLongStateOf(0L)
        private set
    var newestFirst by mutableStateOf(false)

    var checkingKey by mutableStateOf(false)
        private set
    var keyError by mutableStateOf<String?>(null)
        private set

    /** 아직 보내지 않은 첨부 파일. */
    var pending by mutableStateOf<List<Attachment>>(emptyList())
        private set
    var attaching by mutableStateOf(false)
        private set

    /** 사진에서 글자를 읽는 중인지. 끝나면 입력창이 바뀌므로 그동안 보내지 않는다. */
    var scanning by mutableStateOf(false)
        private set
    val preparing: Boolean get() = attaching || scanning

    private var calibration by mutableStateOf(prefs.calibration)

    /** 토크나이저 사전을 읽으면 값이 바뀌어 아래 토큰 수를 다시 계산하게 한다. */
    private var tokenizerReady by mutableStateOf(false)
    private var countedTokens by mutableIntStateOf(0)
    private val systemTokens by derivedStateOf {
        tokenizerReady
        MESSAGE_OVERHEAD + estimateTokens(PromptBuilder.build(settings, personalization))
    }

    /** 지금 보낼 요청 전체(시스템 프롬프트 + 이전 대화 + 입력)의 추정 입력 토큰. PDF는 빠져 있다. */
    val requestTokens by derivedStateOf {
        calibrated(settings.primaryModel, countedTokens + pending.sumOf { it.tokens })
    }

    /** 대화나 첨부에 PDF가 있어 토큰 수에서 빠진 부분이 있는지. */
    val hasPdf by derivedStateOf { (pending + current.messages.flatMap { it.attachments }).any { it.isPdf } }
    val primaryInfo by derivedStateOf { catalog.find(settings.primaryModel) }

    init {
        viewModelScope.launch {
            val loaded = store.loadAll().map(::markInterrupted)
            sessions = (sessions + loaded).distinctBy { it.id }.sortedByDescending { it.updatedAt }
            val used = sessions.flatMap { s -> s.messages.flatMap { m -> m.attachments.map { it.id } } }.toSet()
            restoreDrafts(draftStore.load())
            files.deleteOrphans(used + pending.map { it.id }, startedAt)
        }
        viewModelScope.launch {
            val cached = catalogStore.load()
            val savedAt = catalogStore.savedAt()
            if (catalog.isEmpty()) {
                catalog = cached
                modelsUpdatedAt = savedAt
            }
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { TokenCounter.install(Bpe(app.assets.open("o200k_base.bin").use { it.readBytes() })) }
                    .onFailure { Log.e("ChatViewModel", "토크나이저를 읽지 못함", it) }
            }
            tokenizerReady = true
        }
        viewModelScope.launch {
            // 긴 글을 붙여 넣거나 긴 대화를 열어도 화면이 멈추지 않게 다른 스레드에서 센다. 답변을 받는 동안은 쉰다.
            snapshotFlow {
                tokenizerReady
                if (busy) null else Triple(systemTokens, current.messages, input)
            }.filterNotNull().collectLatest { (system, messages, text) ->
                countedTokens = withContext(Dispatchers.Default) {
                    system + messages.sumOf(::messageTokens) + MESSAGE_OVERHEAD + estimateTokens(text)
                }
            }
        }
        refreshModels()
        viewModelScope.launch { snapshotFlow { busy }.collect { GenerationService.setActive(app, it) } }
        viewModelScope.launch {
            while (true) {
                val rolled = Budget.rollover(usage, today())
                if (rolled != usage) setUsageRecord(rolled)
                delay(30_000)
            }
        }
    }

    override fun onCleared() = GenerationService.setActive(getApplication(), false)

    /** 충전하고 돌아왔을 때 잔액이 바로 바뀌게 하고, 오프라인이었거나 오래된 모델 목록을 다시 받는다. */
    fun onResume() {
        refreshBalance()
        if (modelsError != null || System.currentTimeMillis() - modelsUpdatedAt > MODELS_MAX_AGE_MS) refreshModels()
    }

    // ---- 작업 중이던 내용 ----

    /** 화면을 벗어난 앱은 언제든 종료될 수 있으므로 그때마다 저장한다. */
    fun saveDrafts() {
        if (!draftsLoaded) return // 다 읽기 전에 저장하면 이전 내용을 지운다.
        val kept = editedArtifacts.values + openedRepoFiles.values + listOfNotNull(artifact)
        val artifacts = kept.distinct().filter { it.shouldKeep }.takeLast(MAX_DRAFTS).map { it.saved() }
        draftStore.save(Drafts(input, pending, artifacts))
    }

    private fun restoreDrafts(saved: Drafts) {
        // 카메라에서 돌아오는 사이 앱이 다시 시작됐다면 인식한 글이 먼저 들어와 있을 수 있다.
        input = listOf(saved.input, input).filter { it.isNotEmpty() }.joinToString("\n")
        // 갈래로 불러온 첨부는 원래 대화에도 있으므로, 이미 보낸 적이 있는지는 따지지 않는다.
        pending = saved.pending.filter(files::exists) + pending
        saved.artifacts.map(ArtifactState::restore).forEach { state ->
            val link = state.link
            if (state.fromRepo && link != null) openedRepoFiles.putIfAbsent(link.key, state)
            else editedArtifacts.putIfAbsent(state.source, state)
        }
        draftsLoaded = true
    }

    /** 생성을 마친 답변에는 토큰 수나 비용, 오류 중 하나가 반드시 있다. */
    private fun markInterrupted(session: ChatSession) = session.copy(
        messages = session.messages.map {
            val cut = it.role == Role.ASSISTANT && it.error == null && it.outputTokens == null && it.cost == null
            when {
                cut -> it.copy(error = "답변을 받는 도중 앱이 종료되어 중단되었습니다.")
                it.role == Role.NOTICE && it.content.startsWith(Netcat.PREFIX) && it.content.endsWith(Netcat.RUNNING) ->
                    it.copy(content = it.content.removeSuffix(Netcat.RUNNING) + "앱이 종료되어 중단됨")
                else -> it
            }
        },
    )

    // ---- 설정 / 메모리 ----

    fun updateSettings(change: (AppSettings) -> AppSettings) {
        settings = change(settings)
        prefs.settings = settings
    }

    fun updatePersonalization(change: (Personalization) -> Personalization) {
        personalization = change(personalization)
        prefs.personalization = personalization
    }

    private var balanceJob: Job? = null
    private var lastChargeAt = 0L

    fun resetTodayUsage() = setUsageRecord(usage.copy(date = today(), today = 0.0))

    fun resetTotalUsage() = setUsageRecord(usage.copy(total = 0.0))

    fun refreshBalance() {
        balanceJob?.cancel()
        val key = settings.apiKey.trim()
        if (key.isEmpty()) {
            balance = null
            balanceError = null
            return
        }
        balanceJob = viewModelScope.launch {
            try {
                while (true) {
                    val loaded = client.balance(key)
                    val shown = balance?.takeIf { it.isKeyLimit == loaded.isKeyLimit }
                    // 방금 쓴 금액이 서버 잔액에 아직 반영되지 않았으면 이미 뺀 값을 유지하고 나중에 다시 확인한다.
                    val lag = lastChargeAt + BALANCE_LAG_MS - System.currentTimeMillis()
                    balance = if (lag > 0 && shown != null && shown.remaining < loaded.remaining) shown else loaded
                    balanceError = null
                    if (lag <= 0) break
                    delay(lag + 1000)
                }
            } catch (e: IOException) {
                balance = null
                balanceError = describe(e)
            }
        }
    }

    // ---- 세션 ----

    fun newChat() {
        draft = ChatSession()
        currentId = draft.id
        screen = Screen.CHAT
    }

    fun openSession(id: String) {
        currentId = id
        screen = Screen.CHAT
    }

    fun deleteSession(id: String) {
        if (streamingSessionId == id || ncSessionId == id) job?.cancel()
        val attachments = sessions.firstOrNull { it.id == id }?.messages.orEmpty().flatMap { it.attachments }
        sessions = sessions.filterNot { it.id == id }
        store.delete(id)
        if (currentId == id) newChat()
        deleteUnused(attachments)
    }

    /** 분기한 대화들은 첨부 파일을 함께 쓰므로 아무 데서도 쓰지 않을 때만 지운다. */
    private fun deleteUnused(attachments: List<Attachment>) {
        val used = (sessions + draft).flatMap { s -> s.messages.flatMap { it.attachments } } + pending
        val ids = used.map { it.id }.toSet()
        files.delete(attachments.filter { it.id !in ids })
    }

    private var branched: Pair<String, List<Attachment>>? = null

    /**
     * 사용자의 이전 메시지로 되돌아간다. 그 메시지부터 뒤를 뺀 새 갈래를 열고 원래 글과 첨부를 입력창에 되돌린다.
     * 뒤에 답변이나 다른 기록이 있으면 원래 대화는 목록에 그대로 남고, 잃을 내용이 없으면 그 자리에서 잘라 낸다.
     */
    fun branchFrom(message: ChatMessage) {
        if (busy || preparing) return
        val session = current
        val index = session.messages.indexOfFirst { it.id == message.id }
        if (index < 0) return
        val kept = session.messages.take(index)
        val stored = sessions.any { it.id == session.id }
        val answered = session.messages.drop(index + 1).any { it.content.isNotBlank() }
        val text = message.original.ifEmpty { message.content }

        // 연달아 되돌아갈 때는 앞서 불러온 글을 바꾸고, 직접 쓰던 글은 뒤에 남긴다.
        val last = branched
        val typed = if (input.isBlank() || input == last?.first) "" else input
        val own = pending.filter { file -> last == null || last.second.none { it.id == file.id } }
        val removed = session.messages.drop(index).flatMap { it.attachments } + pending
        input = if (typed.isEmpty()) text else "$text\n\n$typed"
        pending = (message.attachments + own).distinctBy { it.id }
        branched = text to message.attachments

        if (stored && answered || kept.isEmpty()) {
            if (stored && !answered) {
                sessions = sessions.filterNot { it.id == session.id }
                store.delete(session.id)
            }
            draft = ChatSession(title = session.title.removeSuffix(BRANCH_SUFFIX) + BRANCH_SUFFIX, messages = kept)
            currentId = draft.id
        } else if (stored) {
            updateSession(session.id) { it.copy(messages = kept, updatedAt = System.currentTimeMillis()) }
            persist(session.id)
        } else {
            draft = draft.copy(messages = kept)
        }
        deleteUnused(removed)
        saveDrafts()
        if (stored && answered) toast("새 갈래를 열었습니다. 원래 대화는 목록에 남아 있습니다.")
    }

    private fun toast(message: String) {
        if (!stealth) Toast.makeText(getApplication(), message, Toast.LENGTH_LONG).show()
    }

    // ---- OCR ----

    fun cameraTarget(): Uri = scanner.cameraTarget()

    fun cancelPhoto() = scanner.deletePhoto()

    /** 사진은 기기 안에서만 처리하고 읽은 글자만 입력창에 넣는다. */
    fun scanText(uri: Uri, captured: Boolean) {
        if (scanning) return
        scanning = true
        viewModelScope.launch {
            try {
                val text = scanner.scan(uri)
                if (text.isBlank()) {
                    alert = Alert("사진에서 글자를 찾지 못했습니다. 더 가까이, 기울지 않게 찍어 보세요.")
                } else {
                    input = if (input.isBlank()) text else input.trimEnd() + "\n" + text
                    toast("${text.lines().size}줄을 읽었습니다. 0과 O, 1과 l을 확인하세요.")
                }
            } catch (e: IOException) {
                alert = Alert(e.message ?: "사진을 읽지 못했습니다.")
            } finally {
                scanning = false
                if (captured) scanner.deletePhoto()
            }
        }
    }

    // ---- 전송 ----

    fun send() {
        val text = input.trim()
        if ((text.isEmpty() && pending.isEmpty()) || busy || preparing) return

        runLocalCommand(text)?.let {
            input = ""
            append(currentId, ChatMessage(role = Role.NOTICE, content = it))
            return
        }
        Netcat.parse(text)?.let { command ->
            input = ""
            when (command) {
                is NcCommand.Invalid -> append(currentId, ChatMessage(role = Role.NOTICE, content = "> $text\n${command.message}"))
                is NcCommand.Request -> connect(text, command)
            }
            return
        }
        val memory = parseMemoryCommand(text)
        if (memory != null) {
            val notice = if (memory.isEmpty()) {
                "사용법: /기억해 <내용> 또는 /memory <내용>"
            } else {
                updatePersonalization { it.copy(memories = it.memories + MemoryItem(text = memory)) }
                "메모리에 저장되었습니다: $memory"
            }
            input = ""
            append(currentId, ChatMessage(role = Role.NOTICE, content = notice))
            return
        }
        sendInput(text)
    }

    /** API를 쓰지 않고 기기에서 바로 연결한다. 받는 대로 화면에 보여 준다. */
    private fun connect(text: String, request: NcCommand.Request) {
        val sessionId = currentId
        val message = ChatMessage(role = Role.NOTICE, content = Netcat.report(text, null, null, ByteArray(0), Netcat.RUNNING))
        append(sessionId, message)
        ncSessionId = sessionId
        job = viewModelScope.launch {
            val received = ByteArrayOutputStream()
            var connection: String? = null
            var sent: ByteArray? = null
            var status = Netcat.RUNNING
            var changed = false
            fun show() {
                changed = false
                val content = Netcat.report(text, connection, sent, received.toByteArray(), status)
                replaceMessage(sessionId, message.id) { it.copy(content = content) }
            }
            // 서버가 한 바이트씩 보내도 화면은 0.1초에 한 번만 다시 그린다.
            val painter = launch {
                while (true) {
                    delay(100)
                    if (changed) show()
                }
            }
            try {
                tcp.exchange(request.host, request.port, request.payload).collect { event ->
                    when (event) {
                        is TcpEvent.Connected -> connection = "${event.address} (${event.millis}ms)"
                        is TcpEvent.Sent -> sent = request.payload
                        is TcpEvent.Data -> received.write(event.bytes)
                        is TcpEvent.End -> status = event.reason
                    }
                    changed = event !is TcpEvent.End
                }
                if (status == Netcat.RUNNING) status = "연결을 닫음"
            } catch (e: CancellationException) {
                status = "사용자가 중단함"
                throw e
            } catch (e: IOException) {
                status = "오류: ${TcpClient.describe(e)}"
            } finally {
                painter.cancel()
                show()
                ncSessionId = null
                persist(sessionId)
            }
        }
    }

    private fun sendInput(content: String) {
        if (submit(content, pending)) {
            input = ""
            pending = emptyList()
            saveDrafts()
        }
    }

    /** 보냈으면 true. 막혔으면 이유를 경고로 띄우고 false를 돌려준다. */
    private fun submit(
        content: String,
        attachments: List<Attachment>,
        original: String = "",
        notice: String? = null,
    ): Boolean {
        val message = ChatMessage(role = Role.USER, content = content, original = original, attachments = attachments)
        val models = route(settings)
        val plan = preflight(current.messages + message, models) ?: return false
        val id = currentId
        if (notice != null) append(id, ChatMessage(role = Role.NOTICE, content = notice))
        append(id, message)
        generate(id, models, plan)
        return true
    }

    /** 입력을 압축한 뒤 보낸다. 중단하거나 막히면 원문이 입력창에 그대로 남는다. */
    fun compressAndSend() {
        val text = input.trim()
        if (text.isEmpty() || busy || preparing) return
        if (runLocalCommand(text) != null || Netcat.parse(text) != null || parseMemoryCommand(text) != null) return send()
        val sessionId = currentId
        // 어차피 보낼 수 없는 요청이면 압축에 돈을 쓰지 않는다.
        preflight(current.messages + ChatMessage(content = text, attachments = pending), route(settings)) ?: return
        compressing = true
        job = viewModelScope.launch {
            val result = try {
                compress(text)
            } finally {
                compressing = false
            }
            ensureActive() // 중단했다면 여기서 끝나고 보내지 않는다.
            if (currentId != sessionId) {
                alert = Alert("압축하는 동안 다른 대화로 이동해 보내지 않았습니다. 입력한 글은 그대로 있습니다.")
                return@launch
            }
            val original = if (result.text == text) "" else text
            if (submit(result.text, pending, original, result.notice)) {
                input = ""
                pending = emptyList()
                saveDrafts()
            }
        }
    }

    private class Compressed(val text: String, val notice: String)

    private suspend fun compress(text: String): Compressed {
        val tidy = Compression.tidy(text)
        val before = estimateTokens(text)
        fun result(output: String, how: String): Compressed {
            val after = estimateTokens(output)
            val saved = if (before > 0) (before - after) * 100 / before else 0
            return Compressed(output, "압축: 약 $before -> ${after}토큰 (-$saved%) · $how")
        }

        val masked = Compression.mask(tidy) ?: return result(tidy, "공백과 중복만 정리")
        val available = listOfNotNull(balance?.remaining, Budget.remaining(settings, usage, today())).minOrNull()
        val model = Compression.chooseModel(catalog, primaryInfo, masked.tokens, available)
            ?: return result(tidy, "공백과 중복만 정리 (AI 압축은 이득이 없음)")
        val apiKey = settings.apiKey.trim()
        val answer = StringBuilder()
        var finish: String? = null
        var cost: Double? = null
        var generationId: String? = null
        val completed = try {
            withTimeoutOrNull(COMPRESS_TIMEOUT_MS) {
                client.stream(apiKey, ChatRequest.compress(model.id, masked.text, masked.tokens + 64)).collect { event ->
                    when (event) {
                        is StreamEvent.Meta -> generationId = event.id
                        is StreamEvent.Text -> answer.append(event.delta)
                        is StreamEvent.Finish -> finish = event.reason
                        is StreamEvent.Usage -> cost = event.cost ?: cost
                        else -> Unit
                    }
                }
                true
            } ?: false
        } catch (_: IOException) {
            false
        } finally {
            recordCost(apiKey, null, null, generationId, cost)
        }
        val output = if (completed && finish == "stop") masked.restore(answer.toString()) else null
        val price = cost?.let { " ${formatUsd(it)}" }.orEmpty()
        return when {
            output != null -> result(output, "${model.id.substringAfter('/')}$price")
            completed -> result(tidy, "공백과 중복만 정리 (AI 결과에 빠진 내용이 있어 버림$price)")
            else -> result(tidy, "공백과 중복만 정리 (AI 압축 실패)")
        }
    }

    /** 입력창에 붙여 넣은 에러 로그를 분석 지침과 함께 보낸다. */
    fun analyzeInput() {
        if (input.isBlank() || busy || preparing) return
        sendInput(ErrorAnalysis.fromLog(input))
    }

    // ---- Artifacts ----

    fun openArtifact(code: Segment.Code) {
        closeArtifact() // 넓은 화면에서는 다른 코드를 편집하던 중에도 열 수 있다.
        artifact = editedArtifacts[code] ?: ArtifactState(code)
    }

    fun closeArtifact() {
        val state = artifact ?: return
        val link = state.link
        if (state.fromRepo && link != null) {
            if (state.shouldKeep) openedRepoFiles[link.key] = state else openedRepoFiles.remove(link.key)
        } else {
            if (state.shouldKeep) editedArtifacts[state.source] = state else editedArtifacts.remove(state.source)
        }
        artifact = null
    }

    // ---- GitHub ----

    fun saveGitHub(token: String, repo: String, branch: String) {
        updateSettings { it.copy(githubToken = token, githubRepo = repo, githubBranch = branch) }
        github.reset()
        if (github.configured) github.refresh()
    }

    /** 아직 푸시하지 않은 수정본이 있으면 그것을 이어서 연다. 원격이 바뀌었다면 푸시할 때 충돌로 알려 준다. */
    fun openRepoFile(file: RepoFile) {
        closeArtifact()
        artifact = openedRepoFiles[file.link.key] ?: newRepoArtifact(file)
        github.closeSheet()
    }

    fun replaceWithLatest(file: RepoFile) {
        openedRepoFiles.remove(file.link.key)
        artifact = newRepoArtifact(file)
    }

    private fun newRepoArtifact(file: RepoFile) =
        ArtifactState(Segment.Code(languageOf(file.link.path), file.text, closed = true), file.link)

    /** 파일 전체를 첨부한다. 같은 파일을 다시 고르면 최신 내용으로 바꾼다. */
    fun askAboutRepoFile(file: RepoFile) = attachText(file.link.path, file.text, file.link) { github.closeSheet() }

    private fun attachText(name: String, text: String, link: RepoLink?, onDone: () -> Unit) {
        if (attaching) return
        attaching = true
        viewModelScope.launch {
            try {
                val added = files.import(name, text, link)
                val old = pending.filter { link != null && it.repoPath == link.path }
                pending = pending - old.toSet() + added
                deleteUnused(old)
                onDone()
            } catch (e: IOException) {
                alert = Alert(e.message ?: "파일을 첨부하지 못했습니다.")
            } finally {
                attaching = false
            }
        }
    }

    fun pushArtifact() {
        val state = artifact ?: return
        if (!github.configured) {
            alert = Alert("설정에서 GitHub 토큰과 저장소를 먼저 입력해 주세요.", AlertAction.SETTINGS)
            return
        }
        // AI가 고친 코드라면 이 대화에 마지막으로 첨부한 같은 종류의 저장소 파일이 대상일 가능성이 높다.
        val fallback = artifactFileName(state.language, LocalDateTime.now())
        val based = current.messages.flatMap { it.attachments }.lastOrNull {
            it.repoPath.isNotEmpty() && languageOf(it.repoPath) == languageOf(fallback)
        }
        github.startPush(state, fallback, based)
    }

    /** 쓰던 글은 지우지 않고 그 뒤에 코드 블록을 붙인다. 긴 코드는 입력창이 느려지므로 파일로 첨부한다. */
    fun attachArtifactToChat() {
        val state = artifact ?: return
        if (state.code.length > MAX_INLINE_CODE) {
            val link = state.link
            return attachText(link?.path ?: artifactFileName(state.language, LocalDateTime.now()), state.code, link, ::closeArtifact)
        }
        val block = fencedAs(state.code, state.language)
        input = (if (input.isBlank()) block else input.trimEnd() + "\n\n" + block) + "\n"
        closeArtifact()
    }

    fun analyzeArtifactError(log: String) {
        val state = artifact ?: return
        if (busy) {
            alert = Alert("다른 답변을 생성하는 중입니다. 끝난 뒤 다시 눌러 주세요.")
            return
        }
        if (submit(ErrorAnalysis.fromCode(state.language, state.code, log), emptyList())) closeArtifact()
    }

    /** 마지막 사용자 메시지 이후를 지우고 다시 생성한다. */
    fun regenerate() {
        if (busy) return
        val session = current
        val lastUser = session.messages.indexOfLast { it.role == Role.USER }
        if (lastUser < 0) return
        val kept = session.messages.take(lastUser + 1)
        val models = route(settings)
        val plan = preflight(kept, models) ?: return
        // 아직 목록에 없는 새 갈래에서도 다시 생성할 수 있다.
        sessions = listOf(session.copy(messages = kept)) + sessions.filterNot { it.id == session.id }
        generate(session.id, models, plan)
    }

    fun stop() {
        job?.cancel()
    }

    /** 보낼 수 있으면 요청 계획을, 막아야 하면 경고를 띄우고 null을 돌려준다. */
    private fun preflight(history: List<ChatMessage>, models: List<String>): SpendPlanner.Plan.Send? {
        if (settings.apiKey.isBlank()) {
            alert = Alert("OpenRouter API 키를 먼저 입력해 주세요.", AlertAction.SETTINGS)
            return null
        }
        if (models.first().isBlank()) {
            alert = Alert("모델을 먼저 선택해 주세요.", AlertAction.SETTINGS)
            return null
        }
        Budget.reachedLimit(settings, usage, today())?.let {
            alert = Alert(
                "설정한 사용 한도(${formatUsd(it)})에 도달했습니다. 설정에서 한도를 늘리거나 초기화해 주세요.",
                AlertAction.SETTINGS,
            )
            return null
        }
        if (history.sumOf { m -> m.attachments.sumOf { it.size } } > MAX_REQUEST_ATTACHMENT_BYTES) {
            alert = Alert("이 대화의 첨부 파일이 합계 ${formatSize(MAX_REQUEST_ATTACHMENT_BYTES)}를 넘어 보낼 수 없습니다. 새 대화를 시작해 주세요.")
            return null
        }
        val left = balance?.remaining
        val limitLeft = Budget.remaining(settings, usage, today())
        val tokens = calibrated(models.first(), systemTokens + history.sumOf(::messageTokens))
        val plan = SpendPlanner.plan(
            settings.maxTokens, models.map(catalog::find), tokens, listOfNotNull(left, limitLeft).minOrNull(),
        )
        if (plan is SpendPlanner.Plan.Send) return plan
        alert = if (limitLeft != null && (left == null || limitLeft < left)) {
            Alert("남은 사용 한도(${formatUsd(limitLeft)})로는 이 요청을 보낼 수 없습니다.", AlertAction.SETTINGS)
        } else if (balance?.isKeyLimit == true) {
            refreshBalance()
            Alert("이 API 키에 걸린 한도가 부족합니다 (잔여 ${formatUsd(left ?: 0.0)}). OpenRouter의 키 설정에서 한도를 늘려 주세요.")
        } else {
            refreshBalance()
            Alert(
                "선불 크레딧이 부족합니다 (잔액 ${formatUsd(left ?: 0.0)}). 충전하거나 더 저렴한 모델을 선택해 주세요.",
                AlertAction.TOP_UP,
            )
        }
        return null
    }

    /** 주력 모델과, 자동 전환이 켜져 있고 실제로 존재하는 예비 모델. */
    private fun route(config: AppSettings): List<String> {
        val primary = config.primaryModel.trim()
        val fallback = config.fallbackModel.trim().takeIf {
            config.autoFallback && it.isNotEmpty() && it != primary && (catalog.isEmpty() || catalog.find(it)?.chat == true)
        }
        return listOfNotNull(primary, fallback)
    }

    // ---- API 키 / 모델 / 첨부 ----

    fun saveApiKey(input: String) {
        val key = input.trim()
        if (key.isEmpty() || checkingKey) return
        checkingKey = true
        keyError = null
        viewModelScope.launch {
            try {
                client.checkKey(key)
                updateSettings { it.copy(apiKey = key) }
                balance = null // 다른 계정의 잔액과 비교하지 않는다.
                lastChargeAt = 0
                refreshBalance()
            } catch (e: IOException) {
                keyError = if (e is ApiException && e.code == 401) "유효하지 않은 키입니다." else "키를 확인하지 못했습니다. ${describe(e)}"
            } finally {
                checkingKey = false
            }
        }
    }

    fun removeApiKey() {
        updateSettings { it.copy(apiKey = "") }
        refreshBalance()
    }

    /** @param manual 사용자가 직접 눌렀으면 결과를 알려 준다. */
    fun refreshModels(manual: Boolean = false) {
        if (loadingModels) return
        loadingModels = true
        viewModelScope.launch {
            try {
                val loaded = client.models()
                val known = catalog.map { it.id }.toSet()
                val added = loaded.count { it.id !in known }
                catalog = loaded
                if (manual) toast("모델 ${loaded.size}개" + if (known.isEmpty()) "" else " · 새로 추가 ${added}개")
                modelsError = null
                modelsUpdatedAt = System.currentTimeMillis()
                catalogStore.save(loaded)
            } catch (e: IOException) {
                modelsError = describe(e)
                if (manual) toast("모델 목록을 받지 못했습니다. $modelsError")
            } finally {
                loadingModels = false
            }
        }
    }

    fun selectModel(id: String, asFallback: Boolean = false) = updateSettings {
        val recent = (listOf(id) + it.recentModels).distinct().take(MAX_RECENT_MODELS)
        if (asFallback) it.copy(fallbackModel = id, recentModels = recent)
        else it.copy(primaryModel = id, recentModels = recent)
    }

    fun attach(uri: Uri) {
        attaching = true
        viewModelScope.launch {
            try {
                pending = pending + files.import(uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                alert = Alert(e.message ?: "파일을 읽지 못했습니다.")
            } finally {
                attaching = false
            }
        }
    }

    fun detach(attachment: Attachment) {
        pending = pending - attachment
        deleteUnused(listOf(attachment))
    }

    private fun generate(sessionId: String, models: List<String>, plan: SpendPlanner.Plan.Send) {
        val config = settings
        val primary = models.first()
        val fallback = models.getOrNull(1)
        streamingSessionId = sessionId
        updateSession(sessionId) { it.copy(model = primary) }
        job = viewModelScope.launch {
            try {
                val first = attempt(config, sessionId, primary, fallback, plan)
                // models 라우팅으로 이미 예비 모델이 답했다면 다시 시도할 이유가 없다.
                val servedByFallback = fallback != null && first.model.startsWith(fallback.substringBefore(':'))
                if (fallback != null && first.refused && !servedByFallback) {
                    replaceMessage(sessionId, first.messageId) {
                        ChatMessage(
                            id = it.id,
                            role = Role.NOTICE,
                            content = "과잉 거부 감지됨 — 예비 모델($fallback)로 자동 전환하여 분석을 이어갑니다...",
                        )
                    }
                    // 첫 응답의 비용이 반영된 잔액과 한도로 다시 검사한다.
                    val history = sessions.firstOrNull { it.id == sessionId }?.messages.orEmpty()
                    preflight(history, listOf(fallback))?.let { attempt(config, sessionId, fallback, null, it) }
                }
            } finally {
                streamingSessionId = null
                persist(sessionId)
                refreshBalance()
            }
        }
    }

    private class Outcome(val messageId: String, val model: String, val refused: Boolean)

    /** 한 번의 API 호출을 어시스턴트 메시지 하나로 스트리밍한다. 네트워크 오류는 메시지에 기록한다. */
    private suspend fun attempt(
        config: AppSettings,
        sessionId: String,
        model: String,
        fallback: String?,
        plan: SpendPlanner.Plan.Send,
    ): Outcome {
        val apiKey = config.apiKey.trim()
        val history = sessions.firstOrNull { it.id == sessionId }?.messages.orEmpty()
        val system = PromptBuilder.build(config, personalization)
        val message = ChatMessage(role = Role.ASSISTANT, model = model)
        append(sessionId, message)

        val text = StringBuilder()
        val reasoning = StringBuilder()
        val citations = LinkedHashMap<String, Citation>()
        var served = model
        var generationId: String? = null
        var finish: String? = null
        var cost: Double? = null
        var outputTokens: Int? = null
        var promptTokens: Int? = null
        var reasoningTokens = 0
        var firstDeltaAt = 0L
        var firstTextAt = 0L
        var lastDeltaAt = 0L
        var ended = false
        var error: String? = null
        var lastFlush = 0L
        var lastSave = System.currentTimeMillis()

        fun flush() = replaceMessage(sessionId, message.id) {
            // 서버 값이 없을 때만, 다 받은 뒤 한 번 센다.
            fun estimated() = (estimateTokens(text.toString()) + estimateTokens(reasoning.toString())).takeIf { n -> n > 0 }
            // 추론은 요약만 오거나 아예 오지 않기도 해서, 추론 토큰 수를 알면 본문이 온 시간만 잰다.
            val startedAt = if (reasoningTokens > 0) firstTextAt else firstDeltaAt
            it.copy(
                outputTokens = if (ended) outputTokens ?: estimated() else null,
                promptTokens = promptTokens,
                hiddenTokens = reasoningTokens,
                outputEstimated = ended && outputTokens == null,
                seconds = ((lastDeltaAt - startedAt) / 1e9).takeIf { ended && startedAt != 0L },
                content = text.toString(),
                reasoning = reasoning.toString(),
                citations = citations.values.toList(),
                model = served,
                cost = cost,
                error = error,
            )
        }

        suspend fun collect(includeSampling: Boolean, reasoningChoice: ReasoningChoice) {
            val body = withContext(Dispatchers.IO) {
                ChatRequest.build(config, model, fallback, system, history, plan.maxTokens, includeSampling, reasoningChoice, files::read)
            }
            client.stream(apiKey, body).collect { event ->
                if (event is StreamEvent.Text || event is StreamEvent.Reasoning) {
                    lastDeltaAt = System.nanoTime()
                    if (firstDeltaAt == 0L) firstDeltaAt = lastDeltaAt
                }
                when (event) {
                    is StreamEvent.Meta -> {
                        generationId = event.id
                        if (event.model.isNotEmpty()) served = event.model
                    }
                    is StreamEvent.Text -> {
                        if (firstTextAt == 0L) firstTextAt = lastDeltaAt
                        text.append(event.delta)
                    }
                    is StreamEvent.Reasoning -> reasoning.append(event.delta)
                    is StreamEvent.Cite -> citations[event.citation.url] = event.citation
                    is StreamEvent.Finish -> finish = event.reason
                    is StreamEvent.Usage -> {
                        cost = event.cost ?: cost
                        outputTokens = event.outputTokens ?: outputTokens
                        promptTokens = event.promptTokens ?: promptTokens
                        reasoningTokens = event.reasoningTokens
                    }
                }
                val now = System.currentTimeMillis()
                // 답변이 길수록 화면을 다시 그리는 비용이 커지므로 간격을 늘린다.
                if (now - lastFlush >= 60 + text.length / 200) {
                    lastFlush = now
                    flush()
                }
                // 생성 도중 앱이 종료돼도 받은 내용은 남도록 주기적으로 저장한다.
                if (now - lastSave >= 3000) {
                    lastSave = now
                    persist(sessionId)
                }
            }
        }

        try {
            var sampling = true
            var choice = reasoningFor(catalog.find(model), ReasoningEffort.of(config.reasoningEffort))
            while (true) {
                try {
                    collect(sampling, choice)
                    break
                } catch (e: ApiException) {
                    // 일부 모델은 temperature/top_p(또는 둘의 동시 지정)나 추론 설정을 거부하므로 거부한 값만 빼고 재시도한다.
                    fun rejected(names: String) = e.code == 400 && text.isEmpty() && reasoning.isEmpty() &&
                        Regex(names, RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty())
                    when {
                        sampling && rejected("temperature|top_p|sampling") -> sampling = false
                        choice != ReasoningChoice.Default && rejected("reasoning|effort|thinking") -> choice = ReasoningChoice.Default
                        else -> throw e
                    }
                }
            }
            when {
                finish == "length" && text.isBlank() ->
                    error = "추론에 응답 토큰을 모두 써서 답변이 나오지 않았습니다. " +
                        if (plan.limited) "남은 크레딧이나 사용 한도가 적으니 설정에서 추론 강도를 낮춰 주세요."
                        else "설정에서 추론 강도를 낮추거나 최대 응답 토큰을 늘려 주세요."
                finish == "length" && plan.limited ->
                    error = "남은 크레딧 또는 사용 한도에 맞춰 답변 길이를 ${plan.maxTokens}토큰으로 줄여 잘렸습니다."
                finish == "length" -> error = "최대 응답 토큰에 도달해 답변이 잘렸습니다. 설정에서 늘릴 수 있습니다."
                text.isBlank() && finish != "content_filter" && finish != "refusal" -> error = "모델이 빈 응답을 보냈습니다."
            }
        } catch (e: CancellationException) {
            error = "사용자가 중단함"
            throw e
        } catch (e: IOException) {
            error = describe(e)
        } finally {
            ended = true
            flush()
            recordCost(apiKey, sessionId, message.id, generationId, cost)
            // 검색 결과와 PDF는 앱이 셀 수 없으므로 그런 요청으로는 보정하지 않는다.
            val countable = !config.webSearch && history.none { m -> m.attachments.any { it.isPdf } }
            val actual = promptTokens
            if (actual != null && countable && sameModel(served, model)) learn(model, system, history, actual)
        }
        return Outcome(message.id, served, error == null && RefusalDetector.isRefusal(text.toString(), finish))
    }

    /** 모델마다 토크나이저가 다르므로 서버가 알려 준 실제 입력 토큰 수로 다음 추정을 보정한다. */
    private fun learn(model: String, system: String, history: List<ChatMessage>, actual: Int) {
        viewModelScope.launch {
            val counted = withContext(Dispatchers.Default) {
                MESSAGE_OVERHEAD + estimateTokens(system) + history.sumOf(::messageTokens)
            }
            val key = modelKey(model)
            val ratio = calibrate(calibration.ratios[key], counted, actual) ?: return@launch
            calibration = TokenCalibration(calibration.ratios + (key to ratio))
            prefs.calibration = calibration
        }
    }

    /** 서버는 별칭 대신 날짜가 붙은 이름(gpt-4o-2024-08-06)을 돌려주기도 한다. */
    private fun sameModel(served: String, asked: String): Boolean =
        Regex(Regex.escape(modelKey(asked)) + """(-\d{4,}.*)?""").matches(modelKey(served))

    private fun modelKey(slug: String) = slug.trim().substringBefore(':')

    private fun calibrated(model: String, counted: Int): Int =
        (counted * (calibration.ratios[modelKey(model)] ?: 1.0)).roundToInt()

    private fun recordCost(apiKey: String, sessionId: String?, messageId: String?, generationId: String?, cost: Double?) {
        if (cost != null) {
            charge(cost)
        } else if (generationId != null) {
            viewModelScope.launch {
                val late = client.generationCost(apiKey, generationId) ?: return@launch
                charge(late)
                if (sessionId == null || messageId == null) return@launch
                // 그사이 이 답변을 포함한 갈래가 생겼을 수 있다.
                (sessions + draft).filter { s -> s.messages.any { it.id == messageId } }.forEach { s ->
                    replaceMessage(s.id, messageId) { it.copy(cost = late) }
                    persist(s.id)
                }
            }
        }
    }

    /** 서버의 잔액 갱신이 늦을 수 있어 화면의 잔액에서도 바로 뺀다. */
    private fun charge(cost: Double) {
        if (cost > 0) lastChargeAt = System.currentTimeMillis()
        setUsageRecord(Budget.add(usage, today(), cost))
        balance = balance?.let { it.copy(remaining = it.remaining - cost) }
    }

    // ---- 백업 ----

    fun exportBackup(uri: Uri, markdown: Boolean) {
        val snapshot = sessions
        val personal = personalization
        viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    val text = if (markdown) Backup.exportMarkdown(snapshot) else Backup.exportJson(snapshot, personal)
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                        ?: throw IOException("파일을 열 수 없습니다.")
                    out.use { it.write(text.toByteArray()) }
                }
                "대화 ${snapshot.size}개를 내보냈습니다."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "내보내기 실패: ${e.message}"
            }
            alert = Alert(result)
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            val result = try {
                val data = withContext(Dispatchers.IO) {
                    val stream = getApplication<Application>().contentResolver.openInputStream(uri)
                        ?: throw IOException("파일을 열 수 없습니다.")
                    Backup.importJson(stream.use { it.readBytes() }.toString(Charsets.UTF_8))
                }
                // 같은 대화가 있으면 더 최근에 수정된 쪽을 남긴다. 생성 중인 대화는 건드리지 않는다.
                val existing = sessions.associateBy { it.id }
                val incoming = data.sessions.distinctBy { it.id }.filter { s ->
                    s.id != streamingSessionId && s.id != ncSessionId && (existing[s.id]?.let { it.updatedAt < s.updatedAt } ?: true)
                }
                sessions = (incoming + sessions).distinctBy { it.id }.sortedByDescending { it.updatedAt }
                incoming.forEach(store::save)
                data.personalization?.let(::mergePersonalization)
                "대화 ${incoming.size}개를 불러왔습니다. (이미 최신인 대화 ${data.sessions.size - incoming.size}개 제외)"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "불러오기 실패: ${e.message}"
            }
            alert = Alert(result)
        }
    }

    private fun mergePersonalization(incoming: Personalization) = updatePersonalization { mine ->
        val known = mine.memories.map { it.text }.toSet()
        mine.copy(
            memories = mine.memories + incoming.memories.filter { it.text !in known },
            preferences = mine.preferences.ifBlank { incoming.preferences },
            formatChips = mine.formatChips.ifEmpty { incoming.formatChips },
            customFormat = mine.customFormat.ifBlank { incoming.customFormat },
        )
    }

    // ---- 내부 도우미 ----

    private fun append(sessionId: String, message: ChatMessage) {
        val base = sessions.firstOrNull { it.id == sessionId }
            ?: draft.takeIf { it.id == sessionId }?.copy(model = settings.primaryModel)
            ?: return
        val titled = if (message.role == Role.USER && base.messages.none { it.role == Role.USER }) {
            val suffix = if (base.title.endsWith(BRANCH_SUFFIX)) BRANCH_SUFFIX else ""
            base.copy(title = makeTitle(message.original.ifEmpty { message.content }) + suffix)
        } else {
            base
        }
        val updated = titled.copy(messages = titled.messages + message, updatedAt = System.currentTimeMillis())
        sessions = listOf(updated) + sessions.filterNot { it.id == sessionId }
        persist(sessionId)
    }

    private fun updateSession(id: String, change: (ChatSession) -> ChatSession) {
        sessions = sessions.map { if (it.id == id) change(it) else it }
        if (draft.id == id && draft.messages.isNotEmpty()) draft = change(draft)
    }

    private fun replaceMessage(sessionId: String, messageId: String, change: (ChatMessage) -> ChatMessage) =
        updateSession(sessionId) { session ->
            session.copy(
                messages = session.messages.map { if (it.id == messageId) change(it) else it },
                updatedAt = System.currentTimeMillis(),
            )
        }

    private fun persist(id: String) {
        sessions.firstOrNull { it.id == id }?.let(store::save)
    }

    private fun setUsageRecord(value: UsageRecord) {
        usage = value
        prefs.usage = value
    }

    private fun today(): String = LocalDate.now().toString()

    private fun describe(e: IOException): String {
        if (e !is ApiException) return "네트워크 오류: ${e.message ?: e.javaClass.simpleName}"
        val tooLong = e.code in setOf(400, 413) && Regex("context|too long|too large", RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty())
        if (tooLong) return "대화가 이 모델의 컨텍스트 한도를 넘었습니다. 새 대화를 시작하거나 컨텍스트가 더 큰 모델을 선택해 주세요. (${e.message})"
        val hint = when (e.code) {
            401 -> "API 키가 올바른지 확인해 주세요."
            402 -> "선불 크레딧이 부족합니다. 충전하거나 최대 응답 토큰을 줄이거나 더 저렴한 모델을 선택해 주세요."
            403 -> "키의 권한 또는 키에 걸린 한도를 확인해 주세요."
            404 -> "모델 이름을 확인해 주세요."
            429 -> "요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."
            else -> ""
        }
        return "오류 ${e.code}: ${e.message} $hint".trim()
    }
}
