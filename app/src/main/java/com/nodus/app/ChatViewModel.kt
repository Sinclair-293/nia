package com.nodus.app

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
import com.nodus.app.data.AppSettings
import com.nodus.app.data.Attachment
import com.nodus.app.data.AttachmentStore
import com.nodus.app.data.Backup
import com.nodus.app.data.CatalogStore
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.ChatSession
import com.nodus.app.data.Citation
import com.nodus.app.data.DraftStore
import com.nodus.app.data.Drafts
import com.nodus.app.data.MemoryItem
import com.nodus.app.data.ModelInfo
import com.nodus.app.data.Personalization
import com.nodus.app.data.PrefsStore
import com.nodus.app.data.Role
import com.nodus.app.data.SessionStore
import com.nodus.app.data.Speaker
import com.nodus.app.data.TextScanner
import com.nodus.app.data.TokenCalibration
import com.nodus.app.data.UsageRecord
import com.nodus.app.logic.Bpe
import com.nodus.app.logic.Budget
import com.nodus.app.logic.Compression
import com.nodus.app.logic.ErrorAnalysis
import com.nodus.app.logic.FollowUp
import com.nodus.app.logic.MESSAGE_OVERHEAD
import com.nodus.app.logic.NcCommand
import com.nodus.app.logic.Netcat
import com.nodus.app.logic.PromptBuilder
import com.nodus.app.logic.PromptCache
import com.nodus.app.logic.ReasoningChoice
import com.nodus.app.logic.ReasoningEffort
import com.nodus.app.logic.RefusalDetector
import com.nodus.app.logic.RepoFile
import com.nodus.app.logic.RepoLink
import com.nodus.app.logic.Segment
import com.nodus.app.logic.SpendPlanner
import com.nodus.app.logic.TokenCounter
import com.nodus.app.logic.artifactFileName
import com.nodus.app.logic.calibrate
import com.nodus.app.logic.cost
import com.nodus.app.logic.estimateTokens
import com.nodus.app.logic.fencedAs
import com.nodus.app.logic.find
import com.nodus.app.logic.formatSize
import com.nodus.app.logic.formatUsd
import com.nodus.app.logic.languageOf
import com.nodus.app.logic.makeTitle
import com.nodus.app.logic.parseMemoryCommand
import com.nodus.app.logic.rate
import com.nodus.app.logic.readLimited
import com.nodus.app.logic.reasoningFor
import com.nodus.app.logic.runLocalCommand
import com.nodus.app.logic.sameLanguage
import com.nodus.app.logic.sameModel
import com.nodus.app.logic.speakable
import com.nodus.app.net.ApiException
import com.nodus.app.net.Balance
import com.nodus.app.net.ChatRequest
import com.nodus.app.net.DirectClient
import com.nodus.app.net.DirectRequest
import com.nodus.app.net.OpenRouterClient
import com.nodus.app.net.Provider
import com.nodus.app.net.StreamEvent
import com.nodus.app.net.TcpClient
import com.nodus.app.net.TcpEvent
import com.nodus.app.ui.clearSandboxStorage
import java.io.ByteArrayOutputStream
import java.io.File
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

data class Alert(val message: String, val action: AlertAction = AlertAction.NONE, val isError: Boolean = true)

private const val MAX_RECENT_MODELS = 5
private const val MAX_DRAFTS = 30
private const val MAX_INLINE_CODE = 20_000
private const val MODELS_MAX_AGE_MS = 12 * 60 * 60 * 1000L
private const val COMPRESS_TIMEOUT_MS = 30_000L
private const val MAX_BACKUP_BYTES = 50 * 1024 * 1024
private const val MAX_REQUEST_ATTACHMENT_BYTES = 20L * 1024 * 1024

/** OpenRouter의 잔액은 사용 직후 잠시 이전 값을 돌려줄 수 있다. */
private const val BALANCE_LAG_MS = 60_000L

private const val BRANCH_SUFFIX = " (분기)"

private fun total(a: Double?, b: Double?): Double? = if (a == null) b else a + (b ?: 0.0)

private fun sum(a: Int?, b: Int?): Int? = if (a == null) b else a + (b ?: 0)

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
    private val directClient = DirectClient()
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

    /** 임시 대화에서 고친 코드. 파일에 저장하지 않고 대화를 벗어나면 버린다. */
    private val temporaryArtifacts = mutableMapOf<Segment.Code, ArtifactState>()

    /** 임시 대화에서 미리보기나 콘솔을 썼다는 표시. 앱이 강제로 종료돼도 다음에 켤 때 남은 데이터를 지운다. */
    private val sandboxMark = File(app.noBackupFilesDir, "temporary-sandbox")
    private var sandboxUsed = false
    private val openedRepoFiles = mutableMapOf<String, ArtifactState>()

    // 위장 화면 위에는 알림도 띄우지 않는다.
    val github = GitHubState(viewModelScope, { settings }, ::toast)
    var input by mutableStateOf("")

    /** 화면에 보이는지. 보이지 않을 때 답변이 끝나면 알린다. */
    var visible = true

    /** 소리 내어 읽고 있는 답변. */
    var speakingId by mutableStateOf<String?>(null)
        private set
    private val speaker = Speaker(
        app,
        onDone = { viewModelScope.launch { speakingId = null } },
        onFail = {
            speakingId = null
            alert = Alert("음성을 재생할 수 없습니다. 휴대전화 설정에서 텍스트 음성 변환(TTS) 엔진을 확인하세요.")
        },
    )

    /** 앱이 다시 시작돼도 채팅이 드러나지 않게 남겨 두는 표시. 다른 기기로 옮겨지지 않는 폴더에 둔다. */
    private val stealthMark = File(app.noBackupFilesDir, "stealth")
    private var covered by mutableStateOf(stealthMark.exists())

    /** 방금 켠 것이 아니라 앱을 다시 열었을 때 이미 켜져 있던 위장 화면인지. */
    var stealthRestored = covered
        private set

    /** 위장 화면(시계)이 켜져 있는지. 켜져 있어도 생성과 저장은 계속된다. */
    var stealth: Boolean
        get() = covered
        set(value) {
            covered = value
            stealthRestored = false
            runCatching { if (value) stealthMark.createNewFile() else stealthMark.delete() }
                .onFailure { Log.e("ChatViewModel", "위장 화면 상태를 저장하지 못함", it) }
        }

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

    /** 키를 확인하고 있는 제공사 */
    var checkingProvider by mutableStateOf<Provider?>(null)
        private set
    var providerError by mutableStateOf<Pair<Provider, String>?>(null)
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
        prefs.takeProblem()?.let { alert = Alert(it, AlertAction.SETTINGS) }
        if (sandboxMark.exists()) clearSandbox()
        viewModelScope.launch {
            val loaded = store.loadAll().map(::markInterrupted)
            sessions = (sessions + loaded).distinctBy { it.id }.sortedByDescending { it.updatedAt }
            val used = sessions.flatMap { s -> s.messages.flatMap { m -> m.attachments.map { it.id } } }.toSet()
            restoreDrafts(draftStore.load())
            if (!store.damaged) files.deleteOrphans(used + pending.map { it.id }, startedAt)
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
        viewModelScope.launch { snapshotFlow { stealth }.collect { if (it) stopSpeaking() } }
        viewModelScope.launch { snapshotFlow { busy }.collect { GenerationService.setActive(app, it) } }
        viewModelScope.launch {
            while (true) {
                val rolled = Budget.rollover(usage, today())
                if (rolled != usage) setUsageRecord(rolled)
                delay(30_000)
            }
        }
    }

    override fun onCleared() {
        speaker.shutdown()
        GenerationService.setActive(getApplication(), false)
    }

    /** 다른 앱에서 공유한 글과 파일을 입력창에 넣는다. 자동으로 보내지는 않으며, 위장 화면은 켜진 채로 둔다. */
    fun receiveShared(text: String, uris: List<Uri>) {
        screen = Screen.CHAT
        if (text.isNotBlank()) input = if (input.isBlank()) text else input.trimEnd() + "\n\n" + text
        if (attaching && uris.isNotEmpty()) alert = Alert("다른 파일을 읽는 중입니다. 잠시 후 다시 공유하세요.") else attach(uris)
    }

    // ---- 소리 내어 읽기 ----

    fun toggleSpeaking(message: ChatMessage) {
        if (speakingId == message.id) return stopSpeaking()
        speakingId = message.id
        speaker.speak(speakable(message.content))
    }

    private fun stopSpeaking() {
        speakingId = null
        speaker.stop()
    }

    /** 충전하고 돌아왔을 때 잔액이 바로 바뀌게 하고, 오프라인이었거나 오래된 모델 목록을 다시 받는다. */
    fun onResume() {
        refreshBalance()
        if (modelsError != null || System.currentTimeMillis() - modelsUpdatedAt > MODELS_MAX_AGE_MS) refreshModels()
    }

    // ---- 작업 중이던 내용 ----

    /** 화면을 벗어난 앱은 언제든 종료될 수 있으므로 그때마다 저장한다. 임시 대화에서 쓴 내용은 남기지 않는다. */
    fun saveDrafts() {
        if (!draftsLoaded) return // 다 읽기 전에 저장하면 이전 내용을 지운다.
        val kept = editedArtifacts.values + openedRepoFiles.values + listOfNotNull(artifact)
        val artifacts = kept.distinct().filter { it.shouldKeep && it.temporaryId == null }.takeLast(MAX_DRAFTS).map { it.saved() }
        draftStore.save(if (current.temporary) Drafts(artifacts = artifacts) else Drafts(input, pending, artifacts))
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

    /** 생성을 마친 답변에는 토큰 수나 오류가 있다. 내용 없이 거절된 답변만 비용밖에 없을 수 있다. */
    private fun markInterrupted(session: ChatSession) = session.copy(
        messages = session.messages.map {
            if (it.role == Role.ASSISTANT && it.content.isBlank() && it.error == null && it.versions.isNotEmpty()) return@map it.withoutBlank()
            val cut = it.role == Role.ASSISTANT && it.error == null && it.outputTokens == null &&
                (it.cost == null || it.content.isNotBlank())
            when {
                cut -> it.copy(error = "앱이 종료되어 답변이 중단되었습니다.")
                it.role == Role.NOTICE && it.content.startsWith(Netcat.PREFIX) && it.content.endsWith(Netcat.RUNNING) ->
                    it.copy(content = it.content.removeSuffix(Netcat.RUNNING) + "오류: 앱이 종료되어 연결 중단")
                else -> it
            }
        },
    )

    // ---- 설정 / 메모리 ----

    fun updateSettings(change: (AppSettings) -> AppSettings) {
        settings = change(settings)
        prefs.settings = settings
        prefs.takeProblem()?.let { alert = Alert(it) }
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
                // 연결이 잠깐 끊겼다고 알던 잔액을 버리면 비용 검사를 건너뛰게 된다. 키가 거절됐을 때만 지운다.
                if (e is ApiException && (e.code == 401 || e.code == 403)) balance = null
                balanceError = describe(e)
            }
        }
    }

    // ---- 세션 ----

    fun newChat(temporary: Boolean = false) {
        dropTemporary()
        draft = ChatSession(temporary = temporary)
        currentId = draft.id
        screen = Screen.CHAT
    }

    /** 임시 대화는 벗어나는 순간 쓰던 글, 첨부 파일, 고친 코드까지 함께 없앤다. */
    private fun dropTemporary() {
        val session = current
        if (!session.temporary) return
        if (streamingSessionId == session.id || ncSessionId == session.id) job?.cancel()
        sessions = sessions.filterNot { it.id == session.id }
        draft = ChatSession()
        currentId = draft.id
        val unsent = pending
        input = ""
        pending = emptyList()
        branched = null
        deleteUnused(session.messages.flatMap { it.attachments } + unsent)
        temporaryArtifacts.clear()
        if (artifact?.temporaryId != null) artifact = null
        if (sandboxUsed) viewModelScope.launch {
            sandboxUsed = false
            delay(1000) // 닫히는 미리보기가 마지막으로 저장한 것까지 지운다.
            clearSandbox()
        }
    }

    /** 저장된 코드의 미리보기가 남긴 데이터도 함께 지워진다. WebView에는 하나만 확실히 지우는 방법이 없다. */
    private fun clearSandbox() {
        clearSandboxStorage()
        if (!sandboxUsed) sandboxMark.delete()
    }

    /** 미리보기나 콘솔을 열었을 때 부른다. */
    fun onSandboxUsed() {
        if (artifact?.temporaryId == null || sandboxUsed) return
        sandboxUsed = true
        runCatching { sandboxMark.createNewFile() }.onFailure { Log.e("ChatViewModel", "임시 대화의 실행 기록을 남기지 못함", it) }
    }

    fun renameSession(id: String, title: String) {
        val name = title.trim().ifEmpty { return }
        updateSession(id) { it.copy(title = name) }
        persist(id)
    }

    fun togglePin(id: String) {
        updateSession(id) { it.copy(pinned = !it.pinned) }
        persist(id)
    }

    /** 답변의 [index]번째 버전을 보여 준다. 이어지는 질문에는 보이는 버전이 전송된다. */
    fun showVersion(message: ChatMessage, index: Int) {
        if (busy || index !in message.pages.indices) return
        val id = current.id
        updateSession(id) { s -> s.copy(messages = s.messages.map { if (it.id == message.id) it.showing(index) else it }) }
        persist(id)
    }

    fun openSession(id: String) {
        if (id != currentId) dropTemporary()
        currentId = id
        screen = Screen.CHAT
    }

    fun deleteSession(id: String) {
        if (streamingSessionId == id || ncSessionId == id) job?.cancel()
        val attachments = sessions.firstOrNull { it.id == id }?.messages.orEmpty().flatMap { it.attachments }
        if (currentId == id) newChat() // 임시 대화였다면 목록에서 빼기 전에 정리해야 쓰던 글까지 지워진다.
        sessions = sessions.filterNot { it.id == id }
        store.delete(id)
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
        // 임시 대화는 원래 대화를 남겨 둘 곳이 없으므로 항상 그 자리에서 잘라 낸다.
        val answered = !session.temporary && session.messages.drop(index + 1).any { it.content.isNotBlank() }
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
            draft = ChatSession(
                title = session.title.removeSuffix(BRANCH_SUFFIX) + BRANCH_SUFFIX,
                messages = kept,
                temporary = session.temporary,
            )
            currentId = draft.id
        } else if (stored) {
            updateSession(session.id) { it.copy(messages = kept, updatedAt = System.currentTimeMillis()) }
            persist(session.id)
        } else {
            draft = draft.copy(messages = kept)
        }
        deleteUnused(removed)
        saveDrafts()
        if (stored && answered) toast("새 분기 생성됨 · 원래 대화는 목록에 유지")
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
        val from = current
        viewModelScope.launch {
            try {
                val text = scanner.scan(uri)
                if (leftTemporary(from)) return@launch
                if (text.isBlank()) {
                    alert = Alert("사진에서 글자를 찾지 못했습니다. 가까이에서 수평을 맞춰 다시 촬영하세요.")
                } else {
                    input = if (input.isBlank()) text else input.trimEnd() + "\n" + text
                    toast("${text.lines().size}줄 인식 완료 · 0과 O, 1과 l은 확인하세요.")
                }
            } catch (e: IOException) {
                alert = Alert(e.message ?: "사진을 읽지 못했습니다.")
            } finally {
                scanning = false
                if (captured) scanner.deletePhoto()
            }
        }
    }

    /** 파일을 읽는 사이 임시 대화를 벗어났는지. 그랬다면 읽은 내용도 버린다. */
    private fun leftTemporary(from: ChatSession) = from.temporary && currentId != from.id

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
                "오류: 저장할 내용이 없습니다.\n사용법: /기억해 <내용> 또는 /memory <내용>"
            } else {
                updatePersonalization { it.copy(memories = it.memories + MemoryItem(text = memory)) }
                "메모리에 저장됨: $memory"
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
                if (status == Netcat.RUNNING) status = "연결 종료"
            } catch (e: CancellationException) {
                status = ChatMessage.STOPPED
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
                val kept = if (input.trim().startsWith(text)) " 입력한 내용은 그대로 유지됩니다." else ""
                alert = Alert("압축 중 다른 대화로 이동해 전송을 취소했습니다.$kept")
                return@launch
            }
            val original = if (result.text == text) "" else text
            if (submit(result.text, pending, original, result.notice)) {
                input = input.trim().removePrefix(text).trim() // 압축하는 사이 다른 앱에서 공유한 글은 남긴다.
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

        // 제공사에 직접 보내려는 글을 압축하려고 다른 회사의 모델에 보내지 않는다.
        if (directProvider(settings.primaryModel) != null) return result(tidy, "공백과 중복만 정리 (직접 연결 모델은 AI 압축 안 함)")
        val apiKey = settings.apiKey.trim()
        val masked = Compression.mask(tidy)?.takeIf { apiKey.isNotEmpty() } ?: return result(tidy, "공백과 중복만 정리")
        val available = listOfNotNull(balance?.remaining, Budget.remaining(settings, usage, today())).minOrNull()
        val model = Compression.chooseModel(catalog, primaryInfo, masked.tokens, available)
            ?: return result(tidy, "공백과 중복만 정리 (AI 압축 효과 없음)")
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
            completed -> result(tidy, "공백과 중복만 정리 (AI 결과에 누락이 있어 제외$price)")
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
        val session = current
        artifact = if (session.temporary) {
            temporaryArtifacts[code] ?: ArtifactState(code, temporaryId = session.id)
        } else {
            editedArtifacts[code] ?: ArtifactState(code)
        }
    }

    fun closeArtifact() {
        val state = artifact ?: return
        val link = state.link
        if (state.fromRepo && link != null) {
            if (state.shouldKeep) openedRepoFiles[link.key] = state else openedRepoFiles.remove(link.key)
        } else {
            val edited = if (state.temporaryId != null) temporaryArtifacts else editedArtifacts
            if (state.shouldKeep) edited[state.source] = state else edited.remove(state.source)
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
        val from = current
        viewModelScope.launch {
            try {
                val added = files.import(name, text, link)
                if (leftTemporary(from)) return@launch files.delete(listOf(added))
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
            alert = Alert("GitHub 토큰과 저장소를 먼저 설정하세요.", AlertAction.SETTINGS)
            return
        }
        // AI가 고친 코드라면 이 대화에 마지막으로 첨부한 같은 종류의 저장소 파일이 대상일 가능성이 높다.
        val fallback = artifactFileName(state.language, LocalDateTime.now())
        val based = current.messages.flatMap { it.attachments }.lastOrNull {
            it.repoPath.isNotEmpty() && sameLanguage(it.repoPath, fallback)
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
            alert = Alert("다른 답변을 생성 중입니다. 완료 후 다시 시도하세요.")
            return
        }
        if (submit(ErrorAnalysis.fromCode(state.language, state.code, log), emptyList())) closeArtifact()
    }

    /** 같은 질문에 다시 답하게 한다. 이전 답변은 버전으로 남는다. */
    fun regenerate() {
        val session = current
        val lastUser = session.messages.indexOfLast { it.role == Role.USER }
        if (busy || lastUser < 0) return
        val answers = session.messages.drop(lastUser + 1).filter { it.role == Role.ASSISTANT }
        answerAgain(session.messages.take(lastUser + 1), answers.lastOrNull(), route(settings))
    }

    /** 마지막 답변의 검토를 [model]에 맡긴다. 질문과 이전 답변을 함께 보내고, 새 답변은 같은 자리의 다음 버전이 된다. */
    fun escalate(model: String) {
        val answer = current.messages.lastOrNull()?.takeIf { it.role == Role.ASSISTANT } ?: return
        if (busy) return
        val review = if (answer.content.isBlank()) emptyList() else {
            listOf(answer, ChatMessage(role = Role.USER, content = FollowUp.ESCALATE))
        }
        // 더 약할 수 있는 예비 모델로 넘어가지 않도록 고른 모델 하나에만 보낸다.
        answerAgain(current.messages.dropLast(1), answer, listOf(model.trim()), review)
    }

    /** 상위 모델에 검토를 맡길 때의 대략적인 입력 비용 */
    fun escalationCost(model: String): Double? = catalog.find(model)?.rate(requestTokens)?.let { it.first * requestTokens }

    private fun answerAgain(kept: List<ChatMessage>, old: ChatMessage?, models: List<String>, extra: List<ChatMessage> = emptyList()) {
        val session = current
        val plan = preflight(kept + extra, models) ?: return
        // 아직 목록에 없는 새 갈래에서도 다시 생성할 수 있다.
        sessions = listOf(session.copy(messages = kept)) + sessions.filterNot { it.id == session.id }
        // 내용 없이 오류로 끝난 답변은 남겨 둘 이유가 없다.
        generate(session.id, models, plan, Turn(old?.pages.orEmpty().filter { it.content.isNotBlank() }, extra, shown = old?.id))
    }

    /** 길이 제한이나 중단, 연결 끊김으로 잘린 답변을 이어서 받는다. */
    fun continueAnswer() {
        val session = current
        val cut = session.messages.lastOrNull()?.takeIf { it.role == Role.ASSISTANT && it.error != null && it.content.isNotBlank() } ?: return
        if (busy) return
        val primary = settings.primaryModel.trim()
        // 응답에 적힌 이름은 주소로 쓸 수 없는 별칭일 수 있어 목록에서 찾는다.
        val model = if (sameModel(cut.model, primary)) primary else {
            catalog.find(cut.model)?.id ?: catalog.firstOrNull { it.chat && sameModel(cut.model, it.id) }?.id ?: primary
        }
        val extra = listOf(ChatMessage(role = Role.USER, content = FollowUp.CONTINUE))
        val plan = preflight(session.messages + extra, listOf(model)) ?: return
        generate(session.id, listOf(model), plan, Turn(extra = extra, base = cut))
    }

    fun stop() {
        job?.cancel()
    }

    /** 보낼 수 있으면 요청 계획을, 막아야 하면 경고를 띄우고 null을 돌려준다. */
    private fun preflight(history: List<ChatMessage>, models: List<String>): SpendPlanner.Plan.Send? {
        val direct = directProvider(models.first())
        if (direct == null && settings.apiKey.isBlank()) {
            alert = Alert("OpenRouter API 키를 먼저 등록하세요.", AlertAction.SETTINGS)
            return null
        }
        if (models.first().isBlank()) {
            alert = Alert("모델을 먼저 선택하세요.", AlertAction.SETTINGS)
            return null
        }
        if (direct != null && settings.webSearch) {
            alert = Alert("${direct.label}에 직접 연결하는 모델은 웹 검색을 지원하지 않습니다. 웹 검색을 끄고 다시 보내세요.")
            return null
        }
        // 지난 질문의 이미지는 빼고 보낼 수 있지만, 지금 묻는 이미지가 빠지면 답이 틀린다.
        val question = history.lastOrNull { it.role == Role.USER && it.content != FollowUp.ESCALATE && it.content != FollowUp.CONTINUE }
        if (question != null && question.attachments.any { it.isImage } && !readsImages(models.first())) {
            alert = Alert("${models.first()} 모델은 이미지를 읽지 못합니다. 이미지를 지원하는 모델을 선택하세요.")
            return null
        }
        Budget.reachedLimit(settings, usage, today())?.let {
            alert = Alert(
                "설정한 사용 한도(${formatUsd(it)})에 도달했습니다. 설정에서 한도를 늘리거나 사용량을 초기화하세요.",
                AlertAction.SETTINGS,
            )
            return null
        }
        if (history.sumOf { m -> m.attachments.sumOf { it.size } } > MAX_REQUEST_ATTACHMENT_BYTES) {
            alert = Alert("대화의 첨부 파일 합계가 ${formatSize(MAX_REQUEST_ATTACHMENT_BYTES)}를 초과했습니다. 새 대화를 시작하세요.")
            return null
        }
        // 직접 연결한 요청의 요금은 제공사가 청구하므로 OpenRouter 잔액과 무관하다.
        val left = if (direct == null) balance?.remaining else null
        val routed = if (direct == null) models.filter { directProvider(it) == null } else models.take(1)
        val inputFactor = if (PromptCache.supports(settings, models.first())) PromptCache.WRITE_FACTOR else 1.0
        val limitLeft = Budget.remaining(settings, usage, today())
        // 제공사는 금액을 알려 주지 않으므로, 목록에 가격이 없으면 얼마를 썼는지 셀 수 없어 한도도 지킬 수 없다.
        if (direct != null && limitLeft != null && catalog.find(models.first())?.rate(0) == null) {
            alert = Alert(
                "${models.first()} 모델은 목록에 가격이 없어 사용 한도를 적용할 수 없습니다. " +
                    "모델 목록을 새로고침하거나, 한도 없이 쓰려면 설정에서 한도 잠금을 끄세요.",
                AlertAction.SETTINGS,
            )
            return null
        }
        val tokens = calibrated(models.first(), systemTokens + history.sumOf(::messageTokens))
        fun plan(available: Double?) = SpendPlanner.plan(settings.maxTokens, routed.map(catalog::find), tokens, available, inputFactor)
        var plan = plan(listOfNotNull(left, limitLeft).minOrNull())
        // 조회에 실패해 옛 잔액만 안다면 그사이 충전했을 수 있으므로 막지 않고 서버의 판단에 맡긴다.
        if (plan is SpendPlanner.Plan.Insufficient && balanceError != null) plan = plan(limitLeft)
        if (plan is SpendPlanner.Plan.Send) return plan
        alert = if (limitLeft != null && (direct != null || left == null || limitLeft < left || balanceError != null)) {
            Alert("남은 사용 한도(${formatUsd(limitLeft)})로는 전송할 수 없습니다.", AlertAction.SETTINGS)
        } else if (balance?.isKeyLimit == true) {
            refreshBalance()
            Alert("API 키 한도가 부족합니다 (잔여 ${formatUsd(left ?: 0.0)}). OpenRouter 키 설정에서 한도를 늘리세요.")
        } else {
            refreshBalance()
            Alert(
                "선불 크레딧이 부족합니다 (잔액 ${formatUsd(left ?: 0.0)}). 충전하거나 더 저렴한 모델을 선택하세요.",
                AlertAction.TOP_UP,
            )
        }
        return null
    }

    /** 제공사의 키가 등록돼 있어 OpenRouter를 거치지 않고 직접 연결할 제공사. 아니면 null이다. */
    fun directProvider(model: String, config: AppSettings = settings): Provider? =
        Provider.of(model, catalog.find(model)?.restricted == true)?.takeIf { it.key(config).isNotEmpty() }

    /** 목록에서 고를 수 있는 모델인지. 승인이 필요한 모델은 그 제공사의 키가 있어야 한다. */
    fun usable(model: ModelInfo): Boolean = model.chat && (!model.restricted || directProvider(model.id) != null)

    /** 지금 모델을 쓰는 데 필요한 키가 없는지. */
    val keyMissing: Boolean get() = settings.apiKey.isBlank() && directProvider(settings.primaryModel) == null

    private fun readsImages(model: String): Boolean = catalog.find(model)?.vision ?: true

    /**
     * 주력 모델과, 자동 전환이 켜져 있고 실제로 존재하는 예비 모델.
     * 제공사에 직접 보내던 대화가 다른 회사로 넘어가지 않도록, 그때는 같은 제공사에 직접 연결하는 예비 모델만 쓴다.
     */
    private fun route(config: AppSettings): List<String> {
        val primary = config.primaryModel.trim()
        val direct = directProvider(primary, config)
        val fallback = config.fallbackModel.trim().takeIf {
            config.autoFallback && it.isNotEmpty() && it != primary && (catalog.isEmpty() || catalog.find(it)?.chat == true) &&
                (direct == null || directProvider(it, config) == direct) &&
                // 제공사에 직접 연결하는 모델은 웹 검색을 할 수 없다.
                (if (directProvider(it, config) != null) !config.webSearch else config.apiKey.isNotBlank())
        }
        return listOfNotNull(primary, fallback)
    }

    // ---- API 키 / 모델 / 첨부 ----

    fun clearKeyError() {
        keyError = null
    }

    /** @param onSaved 확인과 저장을 마쳤을 때 부른다. 이미 등록된 키를 다시 입력했을 때도 마찬가지다. */
    fun saveApiKey(input: String, onSaved: () -> Unit = {}) {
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
                onSaved()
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

    fun clearProviderError() {
        providerError = null
    }

    /** 제공사에 모델 목록을 물어 키를 확인한 뒤 저장한다. */
    fun saveProviderKey(provider: Provider, input: String, onSaved: () -> Unit) {
        val key = input.trim()
        if (key.isEmpty() || checkingProvider != null) return
        checkingProvider = provider
        providerError = null
        viewModelScope.launch {
            try {
                // 모델 목록을 볼 권한만 없는 키(403)일 수 있어, 그때는 저장하고 확인하지 못했다고 알린다.
                val models = try {
                    directClient.models(provider, key)
                } catch (e: ApiException) {
                    if (e.code == 403) null else throw e
                }
                updateSettings { provider.withKey(it, key) }
                val limited = models?.filter(provider::isLimited)
                alert = Alert(
                    "${provider.label} API 키를 등록했습니다.\n\n" + when {
                        limited == null -> "이 키로는 모델 목록을 볼 수 없어 승인된 모델을 확인하지 못했습니다."
                        limited.isEmpty() -> "이 키의 모델 목록에 승인이 필요한 모델이 없습니다. 제공사의 승인 여부를 확인하세요."
                        else -> "사용할 수 있는 모델: ${limited.joinToString(", ")}"
                    },
                    isError = false,
                )
                onSaved()
            } catch (e: IOException) {
                providerError = provider to
                    if (e is ApiException && e.code == 401) "유효하지 않은 키입니다." else "키를 확인하지 못했습니다. ${describe(e, provider)}"
            } finally {
                checkingProvider = null
            }
        }
    }

    fun removeProviderKey(provider: Provider) = updateSettings { provider.withKey(it, "") }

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

    suspend fun thumbnail(attachment: Attachment) = files.thumbnail(attachment)

    fun attach(uris: List<Uri>) {
        if (uris.isEmpty() || attaching) return
        attaching = true
        val from = current
        viewModelScope.launch {
            try {
                uris.forEach {
                    // 읽는 사이 목록이 바뀔 수 있어 다 읽은 뒤의 목록에 더한다.
                    val added = files.import(it)
                    if (leftTemporary(from)) return@launch files.delete(listOf(added))
                    pending = pending + added
                }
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

    /**
     * 요청 하나의 종류.
     * @property previous 새 답변과 함께 버전으로 묶을 이전 답변들
     * @property extra 요청에만 넣고 대화에는 남기지 않는 메시지
     * @property shown 새 답변을 받기 전에 보이던 버전의 ID
     * @property base 이어서 쓸 답변. 있으면 새 메시지를 만들지 않고 이 메시지의 뒤에 붙인다.
     */
    private class Turn(
        val previous: List<ChatMessage> = emptyList(),
        val extra: List<ChatMessage> = emptyList(),
        val base: ChatMessage? = null,
        val shown: String? = null,
    )

    /** 새 답변이 비어 있으면 [shown]이나 마지막 버전을 다시 보인다. 가려 둔 채 두면 다음 질문에 이전 답변이 빠진다. */
    private fun ChatMessage.withoutBlank(shown: String? = null): ChatMessage {
        if (content.isNotBlank() || versions.isEmpty()) return this
        return ChatMessage.of(versions, versions.indexOfFirst { it.id == shown }.takeIf { it >= 0 } ?: versions.lastIndex)
    }

    /** 다시 생성하거나 검토를 맡긴 답변이 내용 없이 끝났으면 이전 답변으로 되돌리고 이유를 알린다. */
    private fun restorePrevious(sessionId: String, turn: Turn) {
        val blank = sessions.firstOrNull { it.id == sessionId }?.messages?.lastOrNull()
            ?.takeIf { it.role == Role.ASSISTANT && it.content.isBlank() && it.versions.isNotEmpty() } ?: return
        replaceMessage(sessionId, blank.id) { it.withoutBlank(turn.shown) }
        if (blank.error != ChatMessage.STOPPED) {
            alert = Alert("${blank.error ?: "모델이 답변을 거절했습니다."}\n\n새 답변을 받지 못해 이전 답변을 유지합니다.")
        }
    }

    private fun generate(sessionId: String, models: List<String>, plan: SpendPlanner.Plan.Send, turn: Turn = Turn()) {
        val config = settings
        val primary = models.first()
        val fallback = models.getOrNull(1)
        streamingSessionId = sessionId
        updateSession(sessionId) { it.copy(model = primary) }
        job = viewModelScope.launch {
            try {
                val first = attempt(config, sessionId, primary, fallback, plan, turn)
                // models 라우팅으로 이미 예비 모델이 답했다면 다시 시도할 이유가 없다.
                val servedByFallback = fallback != null && sameModel(first.model, fallback)
                if (fallback != null && first.refused && !servedByFallback) {
                    // 첫 응답의 비용이 반영된 잔액과 한도로 다시 검사한다. 보낼 수 없으면 거절한 답변을 그대로 둔다.
                    val history = sessions.firstOrNull { it.id == sessionId }?.messages.orEmpty().filterNot { it.id == first.messageId }
                    val next = preflight(history + turn.extra, listOf(fallback))
                    if (next != null) {
                        replaceMessage(sessionId, first.messageId) {
                            ChatMessage(
                                id = it.id,
                                role = Role.NOTICE,
                                content = "응답 거절 감지 · 예비 모델($fallback)로 자동 전환",
                            )
                        }
                        attempt(config, sessionId, fallback, null, next, turn)
                    }
                }
                val failed = sessions.firstOrNull { it.id == sessionId }?.messages?.lastOrNull()?.error != null
                if (config.notifyDone && !visible && !stealth) AnswerNotice.show(getApplication(), failed)
            } finally {
                restorePrevious(sessionId, turn)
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
        turn: Turn,
    ): Outcome {
        val apiKey = config.apiKey.trim()
        val direct = directProvider(model, config)
        val info = catalog.find(model)
        val base = turn.base
        val history = sessions.firstOrNull { it.id == sessionId }?.messages.orEmpty() + turn.extra
        val system = PromptBuilder.build(config, personalization)
        val earlier = history + turn.previous + listOfNotNull(base)
        var caching = PromptCache.use(config, model, earlier, System.currentTimeMillis())
        val message = base ?: ChatMessage(
            role = Role.ASSISTANT,
            model = model,
            versions = turn.previous,
            versionIndex = turn.previous.size,
        ).also { append(sessionId, it) }

        val text = StringBuilder()
        val reasoning = StringBuilder()
        val citations = LinkedHashMap<String, Citation>()
        var served = model
        var generationId: String? = null
        var finish: String? = null
        var cost: Double? = null
        var outputTokens: Int? = null
        var promptTokens: Int? = null
        var cachedTokens = 0
        var writtenTokens = 0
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
            val seconds = ((lastDeltaAt - startedAt) / 1e9).takeIf { startedAt != 0L }
            // 이어 쓴 답변의 토큰, 시간, 비용은 앞부분과 합친다.
            it.copy(
                outputTokens = if (ended) sum(base?.outputTokens, outputTokens ?: estimated()) else null,
                promptTokens = sum(base?.promptTokens, promptTokens),
                cachedTokens = (base?.cachedTokens ?: 0) + cachedTokens,
                hiddenTokens = (base?.hiddenTokens ?: 0) + reasoningTokens,
                outputEstimated = ended && (outputTokens == null || base?.outputEstimated == true),
                seconds = if (ended) listOfNotNull(base?.seconds, seconds).takeIf { all -> all.isNotEmpty() }?.sum() else null,
                content = if (base == null) text.toString() else FollowUp.join(base.content, text.toString()),
                reasoning = listOfNotNull(base?.reasoning, reasoning.toString()).filter { r -> r.isNotEmpty() }.joinToString("\n\n"),
                citations = (base?.citations.orEmpty() + citations.values).distinctBy { c -> c.url },
                model = served,
                cost = if (ended) total(it.cost, cost) else it.cost,
                error = error,
            )
        }

        suspend fun collect(includeSampling: Boolean, reasoningChoice: ReasoningChoice, summary: Boolean) {
            val body = withContext(Dispatchers.IO) {
                val images = history.any { m -> m.attachments.any { it.isImage } }
                // 서버가 이미지를 못 읽는 예비 모델로 넘기면 오류가 나므로 그런 모델은 목록에서 뺀다.
                // 제공사에 직접 연결하는 모델은 OpenRouter의 자동 전환과 함께 쓸 수 없다.
                val routed = fallback?.takeIf { direct == null && directProvider(it, config) == null && (!images || readsImages(it)) }
                val limit = plan.maxTokens ?: info?.maxOutput.takeIf { direct != null }
                val request = ChatRequest.build(
                    config, model, routed, system, history, limit, includeSampling, reasoningChoice, readsImages(model),
                    sessionId.takeIf { caching }, files::read,
                )
                if (direct == null) request else DirectRequest.from(direct, request, summary)
            }
            val events = if (direct == null) client.stream(apiKey, body) else directClient.stream(direct, direct.key(config), model, body)
            events.collect { event ->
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
                        cachedTokens = event.cachedTokens ?: cachedTokens
                        writtenTokens = event.writtenTokens ?: writtenTokens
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
            var summary = direct != null
            var choice = reasoningFor(info, ReasoningEffort.of(config.reasoningEffort))
            while (true) {
                try {
                    collect(sampling, choice, summary)
                    break
                } catch (e: ApiException) {
                    // 일부 모델은 temperature/top_p(또는 둘의 동시 지정)나 추론 설정을 거부하므로 거부한 값만 빼고 재시도한다.
                    fun rejected(names: String) = e.code == 400 && text.isEmpty() && reasoning.isEmpty() &&
                        Regex(names, RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty())
                    when {
                        sampling && rejected("temperature|top_p|sampling") -> sampling = false
                        caching && rejected("cache_control|session_id") -> caching = false
                        // 조직 인증을 마치지 않은 OpenAI 계정은 추론 요약을 받을 수 없다.
                        summary && rejected("summar|display") -> summary = false
                        choice != ReasoningChoice.Default && rejected("reasoning|effort|thinking") -> choice = ReasoningChoice.Default
                        else -> throw e
                    }
                }
            }
            when {
                finish == "length" && text.isBlank() ->
                    error = "추론에 응답 토큰을 모두 써서 답변이 없습니다. " +
                        if (plan.limited) "잔액이나 사용 한도가 부족하므로 설정에서 추론 강도를 낮추세요."
                        else "설정에서 추론 강도를 낮추거나 최대 응답 토큰을 늘리세요."
                finish == "length" && plan.limited ->
                    error = "잔액 또는 사용 한도에 맞춘 ${plan.maxTokens}토큰 제한에 도달해 답변이 잘렸습니다."
                finish == "length" -> error = "최대 응답 토큰에 도달해 답변이 잘렸습니다. 설정에서 늘리세요."
                text.isBlank() && finish != "content_filter" && finish != "refusal" -> error = "모델이 빈 응답을 보냈습니다."
            }
        } catch (e: CancellationException) {
            error = ChatMessage.STOPPED
            throw e
        } catch (e: IOException) {
            error = describe(e, direct)
        } finally {
            ended = true
            // 제공사는 금액을 알려 주지 않으므로 토큰 수와 목록의 가격으로 계산한다. 응답이 시작되기 전에 실패했으면 요금이 없다.
            if (direct != null && generationId != null) {
                val input = promptTokens ?: calibrated(model, systemTokens + history.sumOf(::messageTokens))
                val output = outputTokens ?: (estimateTokens(text.toString()) + estimateTokens(reasoning.toString()))
                cost = info?.cost(input, output, cachedTokens, writtenTokens)
            }
            flush()
            if (direct == null) recordCost(apiKey, sessionId, message.id, generationId, cost)
            else cost?.let { setUsageRecord(Budget.add(usage, today(), it)) }
            // 검색 결과와 PDF는 앱이 셀 수 없으므로 그런 요청으로는 보정하지 않는다.
            val countable = !config.webSearch && history.none { m -> m.attachments.any { it.isPdf || it.isImage } }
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
                (sessions + draft).filter { s -> s.messages.any { it.has(messageId) } }.forEach { s ->
                    replaceMessage(s.id, messageId) { it.copy(cost = total(it.cost, late)) }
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
        val snapshot = sessions.filterNot { it.temporary }
        val personal = personalization
        viewModelScope.launch {
            alert = try {
                withContext(Dispatchers.IO) {
                    val text = if (markdown) Backup.exportMarkdown(snapshot) else Backup.exportJson(snapshot, personal)
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                        ?: throw IOException("파일을 열 수 없습니다.")
                    out.use { it.write(text.toByteArray()) }
                }
                Alert("대화 ${snapshot.size}개를 내보냈습니다.", isError = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Alert("내보내기 실패: ${e.message}")
            }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            alert = try {
                val data = withContext(Dispatchers.IO) {
                    val stream = getApplication<Application>().contentResolver.openInputStream(uri)
                        ?: throw IOException("파일을 열 수 없습니다.")
                    val bytes = stream.use { readLimited(it, MAX_BACKUP_BYTES) }
                        ?: throw IOException("파일이 너무 큽니다. 최대 ${MAX_BACKUP_BYTES / 1024 / 1024}MB입니다.")
                    Backup.importJson(bytes.toString(Charsets.UTF_8))
                }
                // 같은 대화가 있으면 더 최근에 수정된 쪽을 남긴다. 생성 중인 대화는 건드리지 않는다.
                val existing = sessions.associateBy { it.id }
                val incoming = data.sessions.distinctBy { it.id }.filter { s ->
                    s.id != streamingSessionId && s.id != ncSessionId && (existing[s.id]?.let { it.updatedAt < s.updatedAt } ?: true)
                }
                sessions = (incoming + sessions).distinctBy { it.id }.sortedByDescending { it.updatedAt }
                incoming.forEach(store::save)
                deleteUnused(incoming.flatMap { s -> existing[s.id]?.messages.orEmpty().flatMap { it.attachments } })
                val before = personalization
                data.personalization?.let(::mergePersonalization)
                // 남이 만든 백업이면 모든 답변에 영향을 주는 지시가 들어 있을 수 있다.
                val changed = if (personalization == before) "" else {
                    "\n\n메모리·맞춤 설정도 추가되었습니다. 모든 답변에 반영되므로 설정의 메모리·맞춤 설정에서 내용을 확인하세요."
                }
                Alert("대화 ${incoming.size}개를 불러왔습니다. (이미 최신인 ${data.sessions.size - incoming.size}개 제외)$changed", isError = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Alert("불러오기 실패: ${e.message}")
            }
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
                messages = session.messages.map { it.update(messageId, change) },
                updatedAt = System.currentTimeMillis(),
            )
        }

    private fun persist(id: String) {
        sessions.firstOrNull { it.id == id && !it.temporary }?.let(store::save)
    }

    private fun setUsageRecord(value: UsageRecord) {
        usage = value
        prefs.usage = value
    }

    private fun today(): String = LocalDate.now().toString()

    private fun askApproval(provider: Provider) = "이 키의 조직이 ${provider.label}에서 이 모델의 사용을 승인받았는지 확인하세요."

    /** @param direct OpenRouter를 거치지 않고 직접 연결한 제공사 */
    private fun describe(e: IOException, direct: Provider? = null): String {
        if (e !is ApiException) return "네트워크 오류: ${e.message ?: e.javaClass.simpleName}"
        val tooLong = e.code in setOf(400, 413) && Regex("context|too long|too large", RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty())
        if (tooLong) return "모델의 컨텍스트 한도를 초과했습니다. 새 대화를 시작하거나 컨텍스트가 더 큰 모델을 선택하세요. (${e.message})"
        val hint = when (e.code) {
            401 -> if (direct == null) "API 키를 확인하세요." else "설정의 ${direct.label} API 키를 확인하세요."
            402 -> if (direct != null) "${direct.label} 계정의 크레딧을 확인하세요." else "크레딧이 부족합니다. 충전하거나 최대 응답 토큰을 줄이거나 더 저렴한 모델을 선택하세요."
            403 -> direct?.let(::askApproval) ?: "API 키의 권한과 한도를 확인하세요."
            404 -> direct?.let(::askApproval) ?: "모델 이름을 확인하세요."
            429 -> "요청 한도를 초과했습니다. 잠시 후 다시 시도하세요."
            else -> ""
        }
        val code = if (e.code > 0) " ${e.code}" else ""
        return "오류$code: ${e.message} $hint".trim()
    }
}
