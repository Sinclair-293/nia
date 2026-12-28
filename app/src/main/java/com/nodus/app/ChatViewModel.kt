package com.nodus.app

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nodus.app.data.AppSettings
import com.nodus.app.data.Attachment
import com.nodus.app.data.AttachmentStore
import com.nodus.app.data.AuthException
import com.nodus.app.data.CatalogStore
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.ChatSession
import com.nodus.app.data.DraftStore
import com.nodus.app.data.Drafts
import com.nodus.app.data.LockRules
import com.nodus.app.data.MemoryItem
import com.nodus.app.data.ModelInfo
import com.nodus.app.data.Parallel
import com.nodus.app.data.Personalization
import com.nodus.app.data.Piece
import com.nodus.app.data.PrefsStore
import com.nodus.app.data.Role
import com.nodus.app.data.WhitelistMode
import com.nodus.app.data.SessionStore
import com.nodus.app.data.ServerMap
import com.nodus.app.data.SshLog
import com.nodus.app.data.SshServer
import com.nodus.app.data.SystemAuth
import com.nodus.app.data.TextScanner
import com.nodus.app.data.UsageRecord
import com.nodus.app.logic.Danger
import com.nodus.app.logic.ErrorAnalysis
import com.nodus.app.logic.FollowUp
import com.nodus.app.logic.NcCommand
import com.nodus.app.logic.Netcat
import com.nodus.app.logic.ReasoningChoice
import com.nodus.app.logic.ReasoningEffort
import com.nodus.app.logic.RepoFile
import com.nodus.app.logic.Secrets
import com.nodus.app.logic.Segment
import com.nodus.app.logic.SpendPlanner
import com.nodus.app.logic.Splitter
import com.nodus.app.logic.Ssh
import com.nodus.app.logic.Whitelist
import com.nodus.app.logic.artifactFileName
import com.nodus.app.logic.fencedAs
import com.nodus.app.logic.find
import com.nodus.app.logic.isEndpointModel
import com.nodus.app.logic.parseMemoryCommand
import com.nodus.app.logic.rate
import com.nodus.app.logic.reasoningFor
import com.nodus.app.logic.runLocalCommand
import com.nodus.app.logic.sameLanguage
import com.nodus.app.net.Balance
import com.nodus.app.net.Direct
import com.nodus.app.net.OpenRouterClient
import com.nodus.app.net.Provider
import com.nodus.app.state.AnswerGenerator
import com.nodus.app.state.ApiKeys
import com.nodus.app.state.AppLock
import com.nodus.app.state.ArtifactShelf
import com.nodus.app.state.ArtifactState
import com.nodus.app.state.BackupTool
import com.nodus.app.state.ComposerState
import com.nodus.app.state.Conversations
import com.nodus.app.state.CveState
import com.nodus.app.state.EndpointState
import com.nodus.app.state.GitHubState
import com.nodus.app.state.ModelCall
import com.nodus.app.state.ModelCatalog
import com.nodus.app.state.NetcatRunner
import com.nodus.app.state.ParallelDraft
import com.nodus.app.state.ParallelWork
import com.nodus.app.state.PromptCompressor
import com.nodus.app.state.SandboxCleaner
import com.nodus.app.state.SecretGuard
import com.nodus.app.state.SendCheck
import com.nodus.app.state.SettingsState
import com.nodus.app.state.Spending
import com.nodus.app.state.SshState
import com.nodus.app.state.TokenMeter
import com.nodus.app.state.Turn
import com.nodus.app.state.WorkerShell
import com.nodus.app.tr
import java.io.IOException
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val MAX_RECENT_MODELS = 5
private const val MAX_INLINE_CODE = 20_000

/**
 * 허락을 기다리는 명령. 창에 보여 준 문자열이 그대로 실행되도록 만든 뒤에는 바꿀 수 없다.
 * @property dangers 위험해 보이는 이유. 비어 있어도 안전하다는 뜻은 아니다.
 * @property typed 사용자가 /ssh로 직접 입력했는지
 * @property auto 설정에 따라 묻지 않고 실행하는 것인지
 */
class SshApproval(val command: String, val dangers: List<String>, val server: SshServer, val ask: Boolean, val typed: Boolean, val auto: Boolean = false)

/**
 * 화면이 쓰는 창구. 상태와 규칙은 state 패키지의 클래스가 나눠 맡고,
 * 여기서는 여러 상태를 함께 바꾸는 흐름(보내기, 대화 전환, 되돌리기)만 조율한다.
 */
class ChatViewModel(app: Application) : AndroidViewModel(app) {
    var alert by mutableStateOf<Alert?>(null)
    var screen by mutableStateOf(Screen.CHAT)

    /** 화면에 보이는지. 보이지 않을 때 답변이 끝나면 알린다. */
    var visible by mutableStateOf(true)

    // 아래 init에서 바로 읽으므로 그보다 먼저 선언해야 한다.
    private var job: Job? = null

    /** 잠겼거나 다른 대화로 옮겨서 미뤄 둔 자동 실행의 다음 단계 */
    private class Held(val sessionId: String, val next: () -> Unit)

    private var held by mutableStateOf<Held?>(null)

    /** 답변을 받고 있는 대화 */
    var streamingSessionId by mutableStateOf<String?>(null)
        private set

    /** /nc로 연결하고 있는 대화 */
    var ncSessionId by mutableStateOf<String?>(null)
        private set

    /** SSH로 명령을 실행하고 있는 대화 */
    var sshSessionId by mutableStateOf<String?>(null)
        private set

    /** 보내기 전에 프롬프트를 압축하는 중인지 */
    var compressing by mutableStateOf(false)
        private set

    /** 병렬로 나눌 수 있는지 판단하는 중인지 */
    var judging by mutableStateOf(false)
        private set

    /** [judging]을 시작한 시각. 기기를 켠 뒤로 흐른 시간이다. */
    var judgingSince = 0L
        private set

    /** 사용자의 확인을 기다리는 병렬 작업 계획 */
    var parallelDraft by mutableStateOf<ParallelDraft?>(null)
        private set

    /** 사용자의 허락을 기다리는 명령 */
    var approval by mutableStateOf<SshApproval?>(null)
        private set
    val busy: Boolean get() = streamingSessionId != null || compressing || judging || ncSessionId != null || sshSessionId != null

    private val startedAt = System.currentTimeMillis()
    private val show: (Alert) -> Unit = { alert = it }

    private val prefs = PrefsStore(app)
    private val files = AttachmentStore(app)
    private val draftStore = DraftStore(app)
    private var draftsLoaded = false
    private val client = OpenRouterClient()

    private val config = SettingsState(prefs, show)
    private val chats = Conversations(SessionStore(app)) { settings.primaryModel }
    private val composer = ComposerState(viewModelScope, files, TextScanner(app), chats, show, ::toast)
    private val shelf = ArtifactShelf()
    private val sandbox = SandboxCleaner(app, viewModelScope)
    private val models = ModelCatalog(viewModelScope, CatalogStore(app), client, config, ::toast)
    private val spending = Spending(viewModelScope, prefs, client, config, ::toast)
    private val keys = ApiKeys(viewModelScope, config, spending, client, show)
    val endpoints = EndpointState(viewModelScope, config, ::toast)
    private val tokens = TokenMeter(viewModelScope, prefs, config, chats, composer)
    private val check = SendCheck(config, models, spending, tokens, show)
    private val generator = AnswerGenerator(client, config, models, chats, files, tokens, spending, check, show)
    private val compressor = PromptCompressor(client, config, models, spending)
    private val netcat = NetcatRunner(chats)
    private val backup = BackupTool(viewModelScope, app.contentResolver, config, chats, composer, show)
    private val secrets = SecretGuard(viewModelScope, files, chats, composer, show)
    val serverMap = ServerMap(app, viewModelScope)
    private val parallel = ParallelWork(config, chats, files, composer, check, secrets, models, ModelCall(client, config, models, files, tokens, spending), serverMap)
    val auth = SystemAuth(app)
    val lock = AppLock(viewModelScope, prefs, auth)
    val sshLog = SshLog(app, viewModelScope)
    val ssh = SshState(viewModelScope, config, lock, sshLog, show)
    val github = GitHubState(viewModelScope, { settings }, ::toast)

    /** OSV로 폰에서 직접 CVE를 조회하는 상태 */
    val cve = CveState(viewModelScope)

    /** 화면이 꺼지면 항상 잠근다. 이 신호는 앱이 실행 중일 때 등록한 수신기에만 온다. */
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = lock.screenOff()
    }

    init {
        lock.onLock = {
            approval = null
            ssh.close()
        }
        ssh.onRemove = serverMap::clear
        ContextCompat.registerReceiver(app, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        config.reportProblem(AlertAction.SETTINGS)
        sandbox.finishLeftover()
        viewModelScope.launch {
            chats.load()
            restoreDrafts(draftStore.load())
            if (!chats.damaged) files.deleteOrphans(chats.attachmentIds + pending.map { it.id }, startedAt)
        }
        models.loadSaved()
        models.refresh()
        tokens.loadTokenizer(app)
        tokens.follow(::busy)
        config.autoRun = { lock.rules.autoRun }
        viewModelScope.launch { resumeHeld() }
        viewModelScope.launch {
            // 창이 떠 있으면 자동 실행이 이어지지 않으므로 하던 일이 모두 끝난 뒤에 알린다.
            combine(chats.unsaved, snapshotFlow { !busy && held == null }) { unsaved, idle -> unsaved && idle }.distinctUntilChanged().collectLatest {
                if (!it) return@collectLatest
                delay(2000)
                alert = Alert(tr(
                    "대화를 저장하지 못했습니다. 앱이 종료되면 저장하지 못한 내용이 사라집니다. 기기의 저장 공간을 확인하고 앱으로 돌아오면 다시 저장합니다.",
                    "Your chat could not be saved. Anything unsaved is lost if the app closes. Check your device's free storage; the app saves again when you return to it.",
                ))
            }
        }
        viewModelScope.launch {
            var active = false
            snapshotFlow { busy }.collectLatest {
                if (!it) chats.flush() // 일이 끝나면 시스템이 앱을 얼릴 수 있으므로, 미뤄 둔 저장부터 한다.
                // 자동 실행은 답변과 명령 사이에 잠깐 쉰다. 그 틈에 서비스를 끄면, 앱이 화면에 없을 때는 다시 켤 수 없어 작업이 얼어붙는다.
                if (!it && lock.rules.autoRun) delay(5000)
                if (it != active) GenerationService.setActive(app, it)
                active = it
            }
        }
        viewModelScope.launch {
            while (true) {
                spending.rollover()
                delay(30_000)
            }
        }
    }

    override fun onCleared() {
        getApplication<Application>().unregisterReceiver(screenOff)
        ssh.close()
        GenerationService.setActive(getApplication(), false)
    }

    /** 충전하고 돌아왔을 때 잔액이 바로 바뀌게 하고, 저장 공간을 비우고 돌아왔을 때 대화를 다시 저장한다. */
    fun onResume() {
        // 백그라운드에서 시간 한도에 닿아 서비스가 꺼졌을 수 있다. 켜져 있으면 한도만 새로 센다.
        if (busy) GenerationService.setActive(getApplication(), true)
        chats.retrySaving()
        spending.refreshBalance()
        models.refreshIfStale()
    }

    /** 잠금 화면 위에는 알림도 띄우지 않는다. */
    private fun toast(message: String) {
        if (!covered) Toast.makeText(getApplication(), message, Toast.LENGTH_LONG).show()
    }

    // ---- 설정 ----

    val settings: AppSettings get() = config.settings
    val personalization: Personalization get() = config.personalization

    fun applyLanguage() = config.applyLanguage()
    fun updateSettings(change: (AppSettings) -> AppSettings) = config.update(change)
    fun updatePersonalization(change: (Personalization) -> Personalization) = config.updatePersonalization(change)

    /** 앱의 내용을 다른 화면으로 덮고 있는지. 그동안 새 창을 띄우지 않는다. */
    val covered: Boolean get() = lock.appCovered

    // ---- 잠금 ----

    /** SSH 명령과 결과를 가릴지. 서버를 등록하지 않았으면 지킬 것이 없다. 등록한 서버를 지우려면 인증이 필요하다. */
    val sshCovered: Boolean get() = lock.sshCovered && settings.ssh != null

    fun unlock() = unlockThen {}

    /** SSH 명령이나 출력을 화면 밖으로 내보낼 때, 가려져 있으면 먼저 잠금을 푼다. [hasSsh]가 아니면 바로 한다. */
    fun revealSsh(hasSsh: Boolean, action: () -> Unit) = if (hasSsh && sshCovered) unlockThen(action) else action()

    private fun unlockThen(action: () -> Unit) {
        viewModelScope.launch {
            try {
                ssh.unlock()
            } catch (e: IOException) {
                return@launch report(e)
            }
            action()
        }
    }

    /** 잠금 설정을 바꾼다. 느슨하게 바꿀 때는 인증을 통과해야 바뀐다. */
    fun changeLock(edit: (LockRules) -> LockRules) {
        viewModelScope.launch {
            val before = lock.rules
            try {
                lock.change(edit)
            } catch (e: IOException) {
                return@launch report(e)
            }
            when {
                before.sshNever == lock.rules.sshNever -> Unit
                lock.rules.sshNever -> ssh.close()
                else -> ssh.renewKey()
            }
        }
    }

    /** 사용자가 스스로 그만둔 인증은 오류가 아니다. */
    private fun report(e: IOException) {
        if (e is AuthException && e.canceled) toast(e.message.orEmpty()) else alert = Alert(e.message.orEmpty())
    }

    // ---- 비용 ----

    val usage: UsageRecord get() = spending.usage
    val balance: Balance? get() = spending.balance
    val balanceError: String? get() = spending.balanceError

    fun resetTodayUsage() = spending.resetToday()
    fun resetTotalUsage() = spending.resetTotal()
    fun refreshBalance() = spending.refreshBalance(manual = true)

    /** 지금 보낼 요청의 추정 입력 토큰 */
    val requestTokens: Int get() = tokens.requestTokens

    // ---- API 키 ----

    val checkingKey: Boolean get() = keys.checking
    val keyError: String? get() = keys.error
    val checkingProvider: Provider? get() = keys.checkingProvider
    val providerError: Pair<Provider, String>? get() = keys.providerError

    fun saveApiKey(input: String, onSaved: () -> Unit = {}) = keys.save(input, onSaved)
    fun removeApiKey() = keys.remove()
    fun clearKeyError() = keys.clearError()
    fun saveProviderKey(provider: Provider, input: String, onSaved: () -> Unit) = keys.saveProvider(provider, input, onSaved)
    fun removeProviderKey(provider: Provider) = keys.removeProvider(provider)
    fun clearProviderError() = keys.clearProviderError()

    // ---- 모델 ----

    val catalog: List<ModelInfo> get() = models.choices

    /** OpenRouter의 모델 목록을 받았는지. 받기 전에는 목록에 없는 모델이라고 말할 수 없다. */
    val openRouterListed: Boolean get() = models.models.isNotEmpty()

    fun modelInfo(slug: String): ModelInfo? = models.find(slug)
    val loadingModels: Boolean get() = models.loading
    val modelsError: String? get() = models.error
    val modelsUpdatedAt: Long get() = models.updatedAt
    var newestFirst by mutableStateOf(false)

    /** 자동 전환할 때 차례로 쓸 예비 모델 */
    val fallbacks: List<String> get() = models.route().drop(1)

    /** 웹 검색이 자동일 때 정말 모델이 검색할지를 정하는지. 아니면 질문마다 검색한다. */
    fun reachesWeb(model: String): Boolean = models.reachesWeb(model)

    val searchesByTool: Boolean get() = models.canSearchByTool(models.route())
    val primaryInfo by derivedStateOf { models.find(settings.primaryModel) }
    val keyMissing: Boolean get() = models.keyMissing

    fun refreshModels(manual: Boolean = false) {
        models.refresh(manual)
        if (manual) endpoints.refresh(quiet = true)
    }

    fun usable(model: ModelInfo): Boolean = models.usable(model)
    fun againstPolicy(model: String): Boolean = models.againstPolicy(model)
    fun directProvider(model: String): Direct? = models.directProvider(model)

    /** 등록을 지운 AI 서버의 모델인지 */
    fun isGone(model: String): Boolean = models.isGone(model)

    fun selectModel(id: String, asFallback: Boolean = false) = updateSettings {
        val recent = (listOf(id) + it.recentModels).distinct().take(MAX_RECENT_MODELS)
        if (asFallback) it.copy(fallbackModel = id, recentModels = recent)
        else it.copy(primaryModel = id, recentModels = recent)
    }

    /** 상위 모델에 검토를 맡길 때의 대략적인 입력 비용 */
    fun escalationCost(model: String): Double? {
        val input = tokens.reviewTokens(model)
        return models.find(model)?.rate(input)?.let { it.first * input }
    }

    /** 검토할 때 이 모델에 적용되는 추론 강도. 추론을 조절할 수 없으면 null이다. */
    fun escalationEffort(model: String): String? {
        val wanted = ReasoningEffort.of(FollowUp.reviewSettings(settings).reasoningEffort)
        return (reasoningFor(models.find(model), wanted) as? ReasoningChoice.Effort)?.effort?.label
    }

    /** 이 모델에 보낼 키가 있는지 */
    fun hasKey(model: String): Boolean = directProvider(model) != null || !isEndpointModel(model) && settings.apiKey.isNotBlank()

    /** 병렬 작업에 이 모델을 쓸 수 없는 이유 */
    fun parallelProblem(model: String): String? = when {
        model.isBlank() -> tr("모델을 선택하세요.", "Choose a model.")
        isGone(model) -> escalationProblem(model)
        !hasKey(model) -> tr("이 모델을 쓸 키가 없습니다 · 설정에서 등록", "No key for this model · register one in Settings")
        else -> escalationProblem(model)
    }

    /** 이 모델에 검토를 맡길 수 없는 이유. 목록을 아직 받지 못했으면 막지 않는다. */
    fun escalationProblem(model: String): String? {
        if (isGone(model)) return tr("등록을 지운 AI 서버의 모델 · 설정에서 변경", "Model of a removed AI server · change it in Settings")
        if (!openRouterListed || directProvider(model) != null) return null
        val info = models.find(model) ?: return tr("목록에 없는 모델 · 설정에서 변경", "Model not in the list · change it in Settings")
        return when {
            !usable(info) -> tr("사용할 수 없는 모델 · 설정에서 변경", "Model not available · change it in Settings")
            againstPolicy(model) -> tr("대화를 보관하는 모델 · 설정에서 변경", "Model keeps chats · change it in Settings")
            else -> null
        }
    }

    // ---- 입력창 ----

    var input: String by composer::input
    val pending: List<Attachment> get() = composer.pending
    val attaching: Boolean get() = composer.attaching
    val scanning: Boolean get() = composer.scanning
    val preparing: Boolean get() = composer.preparing || secrets.checking

    fun attach(uris: List<Uri>) = composer.attach(uris)
    fun cancelAttach() = composer.cancelAttach()

    /** 입력한 내용을 보내려고 검사하거나 압축하는 중인지. 그동안 첨부를 지우면 내용 없는 첨부가 전송된다. */
    val sending: Boolean get() = compressing || judging || secrets.checking

    fun detach(attachment: Attachment) {
        if (!sending) composer.detach(attachment)
    }

    suspend fun thumbnail(attachment: Attachment): Bitmap? = files.thumbnail(attachment)
    fun cameraTarget(): Uri = composer.cameraTarget()
    fun cancelPhoto() = composer.cancelPhoto()
    fun scanText(uri: Uri, captured: Boolean) = composer.scanText(uri, captured)

    /**
     * 보안 점검이나 CVE 조회 결과 같은 글을 입력창에 넣고 채팅으로 옮긴다. 자동으로 보내지 않는다.
     * 사용자가 확인하고 직접 보낼 때 비로소 AI 제공사로 전송된다.
     */
    fun askInChat(question: String) {
        screen = Screen.CHAT
        composer.addText(question)
    }

    /** 다른 앱에서 공유한 글과 파일을 입력창에 넣는다. 자동으로 보내지는 않는다. */
    fun receiveShared(text: String, uris: List<Uri>) {
        screen = Screen.CHAT
        if (text.isNotBlank()) composer.addText(text)
        if (attaching && uris.isNotEmpty()) alert = Alert(tr(
            "다른 파일을 읽는 중입니다. 잠시 후 다시 공유하세요.",
            "Another file is still being read. Share again in a moment.",
        )) else attach(uris)
    }

    /** 화면에서 사라질 때 부른다. 그 뒤로는 시스템이 언제든 앱을 종료할 수 있다. */
    fun saveNow() {
        chats.flush()
        saveDrafts()
    }

    /** 입력하던 내용을 저장한다. 임시 대화에서 쓴 것은 남기지 않는다. */
    fun saveDrafts() {
        if (!draftsLoaded) return // 다 읽기 전에 저장하면 이전 내용을 지운다.
        val artifacts = shelf.saved()
        draftStore.save(if (current.temporary) Drafts(artifacts = artifacts) else Drafts(input, pending, artifacts))
    }

    private fun restoreDrafts(saved: Drafts) {
        composer.restore(saved)
        shelf.restore(saved.artifacts)
        draftsLoaded = true
    }

    // ---- 대화 목록 ----

    val sessions: List<ChatSession> get() = chats.list
    val current: ChatSession get() = chats.current

    fun newChat(temporary: Boolean = false) {
        dropTemporary()
        chats.start(ChatSession(temporary = temporary))
        screen = Screen.CHAT
    }

    fun openSession(id: String) {
        if (id != current.id) dropTemporary()
        chats.open(id)
        screen = Screen.CHAT
    }

    fun deleteSession(id: String) {
        stopIfIn(id)
        val attachments = chats.find(id)?.attachments.orEmpty()
        if (current.id == id) newChat() // 임시 대화였다면 목록에서 빼기 전에 정리해야 쓰던 글까지 지워진다.
        chats.delete(id)
        composer.deleteUnused(attachments)
    }

    fun renameSession(id: String, title: String) = chats.rename(id, title)
    fun togglePin(id: String) = chats.togglePin(id)
    fun exportBackup(uri: Uri, markdown: Boolean) = backup.export(uri, markdown)
    fun importBackup(uri: Uri) = backup.import(uri) { setOfNotNull(streamingSessionId, ncSessionId, sshSessionId, current.id.takeIf { sending }) }

    /** 임시 대화는 벗어나는 순간 쓰던 글, 첨부 파일, 고친 코드까지 함께 없앤다. */
    private fun dropTemporary() {
        val session = current
        if (!session.temporary) return
        stopIfIn(session.id)
        chats.remove(session.id)
        chats.start(ChatSession())
        composer.deleteUnused(session.attachments + composer.discard())
        shelf.dropTemporary()
        sandbox.clearIfUsed()
    }

    /** 답변의 [index]번째 버전을 보여 준다. 이어지는 질문에는 보이는 버전이 전송된다. */
    fun showVersion(message: ChatMessage, index: Int) {
        if (busy || index !in message.pages.indices) return
        val id = current.id
        chats.update(id) { s -> s.copy(messages = s.messages.map { if (it.id == message.id) it.showing(index) else it }) }
        chats.persist(id)
    }

    /** 사용자의 이전 메시지로 되돌아간다. 그 메시지부터 뒤를 빼고 원래 글과 첨부를 입력창에 되돌린다. */
    fun branchFrom(message: ChatMessage) {
        if (busy || preparing) return
        val index = current.messages.indexOfFirst { it.id == message.id }
        if (index < 0) return
        val removed = current.messages.drop(index).flatMap { it.attachments } + pending
        composer.takeBack(message)
        val branched = chats.branchBefore(index)
        composer.deleteUnused(removed)
        saveDrafts()
        if (branched) toast(tr("새 분기 생성됨 · 원래 대화는 목록에 유지", "New branch created · the original chat stays in the list"))
    }

    // ---- 보내기 ----

    fun stop() {
        held = null
        job?.cancel()
    }

    /**
     * 중단 버튼으로 멈출 일을 시작한다. 시작하기 전에 [job]에 넣는다. [work]가 한 번도 멈추지 않고 다음 일까지 시작하면,
     * 나중에 넣을 때 이미 끝난 앞의 일이 돌고 있는 다음 일을 덮어써 중단할 수 없게 된다.
     */
    private fun begin(work: suspend CoroutineScope.() -> Unit) {
        val next = viewModelScope.launch(start = CoroutineStart.LAZY, block = work)
        job = next
        next.start()
    }

    private fun stopIfIn(sessionId: String) {
        if (sessionId in listOf(streamingSessionId, ncSessionId, sshSessionId)) stop()
    }

    fun send() {
        val text = input.trim()
        if ((text.isEmpty() && pending.isEmpty()) || busy || preparing) return
        if (!runCommand(text)) sendInput(text)
    }

    /** API에 보내지 않고 앱이 처리하는 명령이면 처리하고 true를 돌려준다. */
    private fun runCommand(text: String): Boolean {
        val notice = runLocalCommand(text) ?: when (val command = Netcat.parse(text)) {
            is NcCommand.Invalid -> "> $text\n${command.message}"
            is NcCommand.Request -> {
                input = ""
                connect(text, command)
                return true
            }
            null -> {
                val typed = Ssh.parse(text)
                if (typed != null) {
                    // 허락하지 않은 명령은 고쳐 쓸 수 있게 입력창에 남긴다.
                    requestSsh(typed, ask = false, typed = true)
                    return true
                }
                remember(parseMemoryCommand(text) ?: return false)
            }
        }
        input = ""
        addNotice(notice)
        return true
    }

    private fun isCommand(text: String) = runLocalCommand(text) != null || Netcat.parse(text) != null || Ssh.parse(text) != null || parseMemoryCommand(text) != null

    /** 메모리에 저장하고 결과를 알리는 말을 돌려준다. */
    private fun remember(memory: String): String {
        if (memory.isEmpty()) return tr("오류: 저장할 내용이 없습니다.\n사용법: /기억해 <내용> 또는 /memory <내용>", "Error: Nothing to save.\nUsage: /memory <text>")
        updatePersonalization { it.copy(memories = it.memories + MemoryItem(text = memory)) }
        return tr("메모리에 저장됨: $memory", "Saved to memory: $memory") + if (Secrets.find(memory).isEmpty()) "" else tr(
            "\n오류: 비밀로 보이는 값이 있습니다. 메모리는 질문마다 묻지 않고 AI에게 전송되니 메모리 화면에서 지우세요.",
            "\nError: This looks like it contains a secret. Memory is sent to the AI with every question without asking, so remove it on the memory screen.",
        )
    }

    private fun addNotice(text: String) = chats.append(current.id, ChatMessage(role = Role.NOTICE, content = text))

    private fun connect(command: String, request: NcCommand.Request) {
        val sessionId = current.id
        val message = netcat.placeholder(command)
        chats.append(sessionId, message)
        ncSessionId = sessionId
        begin {
            try {
                netcat.run(sessionId, message.id, command, request)
            } finally {
                ncSessionId = null
                chats.persist(sessionId)
            }
        }
    }

    private fun sendInput(content: String) {
        val typed = input
        val files = pending
        secrets.check(ChatMessage(role = Role.USER, content = content, attachments = files)) { message ->
            if (message != null && submit(message)) sent(typed, files)
        }
    }

    private fun sent(typed: String, files: List<Attachment>) {
        composer.clearSent(typed, files)
        secrets.onSent()
        saveDrafts()
    }

    /** 보내기 전에 답을 기다리는 비밀 검사 */
    val secretQuestion: SecretGuard.Question? get() = secrets.question

    fun answerSecrets(question: SecretGuard.Question, mask: Boolean) = secrets.answer(question, mask)
    fun cancelSecrets() = secrets.cancel()

    /** 입력창에 붙여 넣은 에러 로그를 분석 지침과 함께 보낸다. */
    fun analyzeInput() {
        if (input.isBlank() || busy || preparing) return
        sendInput(ErrorAnalysis.fromLog(input))
    }

    /** 이 대화를 보낼 모델들 */
    private fun routeFor(history: List<ChatMessage>) = models.route(images = history.any { m -> m.attachments.any { it.isImage } })

    /** 비밀 검사를 마친 메시지를 보낸다. 보냈으면 true. 막혔으면 이유를 경고로 띄우고 false를 돌려준다. */
    private fun submit(message: ChatMessage, notice: String? = null): Boolean {
        if (busy) return false
        val route = routeFor(current.messages + message)
        val plan = check.plan(current.messages + message, route) ?: return false
        val id = current.id
        if (notice != null) addNotice(notice)
        chats.append(id, message)
        generate(id, route, plan)
        return true
    }

    /** 입력을 압축한 뒤 보낸다. 중단하거나 막히면 원문이 입력창에 그대로 남는다. */
    fun compressAndSend() {
        val text = input.trim()
        if (text.isEmpty() || busy || preparing) return
        if (isCommand(text)) return send()
        val files = pending
        // 압축도 다른 모델에 보내는 일이므로 그보다 먼저 검사한다.
        secrets.check(ChatMessage(role = Role.USER, content = text, attachments = files)) { message ->
            if (message != null && !busy) compress(message, text, files)
        }
    }

    private fun compress(message: ChatMessage, typed: String, files: List<Attachment>) {
        val sessionId = current.id
        // 어차피 보낼 수 없는 요청이면 압축에 돈을 쓰지 않는다.
        val question = current.messages + message
        check.plan(question, routeFor(question)) ?: return
        compressing = true
        begin {
            val result = try {
                compressor.compress(message.content)
            } finally {
                compressing = false
            }
            ensureActive() // 중단했다면 여기서 끝나고 보내지 않는다.
            if (current.id != sessionId) {
                val kept = if (input.trim().startsWith(typed)) tr(" 입력한 내용은 그대로 유지됩니다.", " Your text is still in the input box.") else ""
                alert = Alert(tr("압축 중 다른 대화로 이동해 전송을 취소했습니다.$kept", "Sending was canceled because you switched chats during compression.$kept"))
                return@begin
            }
            val original = if (result.text == message.content) "" else message.content
            if (submit(message.copy(content = result.text, original = original), result.notice)) sent(typed, files)
        }
    }

    private fun generate(sessionId: String, route: List<String>, plan: SpendPlanner.Plan.Send, turn: Turn = Turn()) {
        val notify = settings.notifyDone
        streamingSessionId = sessionId
        chats.update(sessionId) { it.copy(model = route.first()) }
        begin {
            val received = try {
                generator.answer(sessionId, route, plan, turn)
            } finally {
                streamingSessionId = null
                chats.persist(sessionId)
                spending.refreshBalance()
            }
            if (received) autoRun(sessionId)
            // 이어서 명령을 실행하면 아직 끝난 것이 아니다.
            if (notify && !visible && sshSessionId == null) AnswerNotice.show(getApplication(), failed = !received)
        }
    }

    // ---- 병렬 작업 ----

    /** 입력한 요청을 동시에 처리할 조각으로 나눌 수 있는지 판단받는다. 나눌 수 없으면 평소처럼 보낸다. */
    fun splitAndSend() {
        val text = input.trim()
        if (!settings.parallel || text.isEmpty() || busy || preparing) return
        if (isCommand(text)) return send()
        val typed = input to pending
        secrets.check(ChatMessage(role = Role.USER, content = text, attachments = pending)) { message ->
            if (message != null && !busy) judge(message, typed)
        }
    }

    private fun judge(message: ChatMessage, typed: Pair<String, List<Attachment>>) {
        val sessionId = current.id
        val messages = current.messages + message
        fun oneByOne(reason: String) {
            val notice = tr("병렬로 나누지 않고 순서대로 처리합니다 · $reason", "Handled as one request, not in parallel · $reason")
            if (submit(message, notice)) sent(typed.first, typed.second)
        }
        val planned = settings.parallelPlan
        // 순서를 말로 밝힌 요청은 모델에 물을 것도 없이 나누지 않는다. Planner는 순서가 있는 일도 맡긴다.
        if (!planned) Splitter.sequential(message.content)?.let {
            return oneByOne(tr("앞의 결과를 쓰는 작업으로 보입니다 (\"$it\")", "it seems to use an earlier result (\"$it\")"))
        }
        parallelProblem(settings.judgeModel)?.let {
            alert = Alert(tr("판단할 모델을 쓸 수 없어 실행하지 않았습니다.\n${settings.judgeModel}: $it", "Nothing was run because the deciding model cannot be used.\n${settings.judgeModel}: $it"), AlertAction.SETTINGS)
            return
        }
        // 나누지 못하면 그대로 보내야 하므로, 보낼 수 없는 요청이면 판단에 돈을 쓰지 않는다.
        check.plan(messages, routeFor(messages)) ?: return
        val server = workerServer
        judgingSince = SystemClock.elapsedRealtime()
        judging = true
        begin {
            val (verdict, record) = try {
                parallel.judge(messages, parallel.judgeRequest(messages, server, planned) ?: return@begin discardCopies(message), planned, server)
            } catch (e: CancellationException) {
                discardCopies(message)
                throw e
            } finally {
                judging = false
                spending.refreshBalance()
            }
            ensureActive() // 중단했다면 여기서 끝나고 보내지 않는다.
            if (current.id != sessionId) {
                alert = Alert(tr("판단하는 중 다른 대화로 이동해 전송을 취소했습니다.", "Sending was canceled because you switched chats while the request was being checked."))
                discardCopies(message)
                return@begin
            }
            when (verdict) {
                is Splitter.Verdict.Single -> oneByOne(verdict.reason)
                is Splitter.Verdict.Split -> parallelDraft = ParallelDraft(
                    sessionId, verdict.reason, verdict.pieces.mapIndexed { i, piece -> piece.copy(model = settings.pieceModel(i)) }, question = message, typed = typed, judged = record,
                    server = server?.takeIf { it.sameAs(workerServer) }, goals = record.goals, merger = settings.mergeModel,
                )
            }
        }
    }

    fun cancelParallel() {
        parallelDraft?.question?.let { discardCopies(it) }
        parallelDraft = null
    }

    /** 보내지 않게 된 메시지에 가린 사본이 있으면 지운다. 원본은 입력창에 남아 있다. */
    private fun discardCopies(message: ChatMessage) = composer.deleteUnused(message.attachments)

    /** 나누지 않고 요청 하나로 보낸다. */
    fun runAsOne(draft: ParallelDraft) {
        val question = draft.question ?: return
        if (parallelDraft !== draft || busy || preparing) return
        parallelDraft = null
        if (current.id == draft.sessionId && submit(question)) sent(draft.typed.first, draft.typed.second)
    }

    /** 확인한 계획대로 조각들을 동시에 실행한다. 보낼 수 없는 조각이 있으면 하나도 보내지 않고 계획을 그대로 둔다. */
    fun runParallel(draft: ParallelDraft) {
        if (parallelDraft !== draft || busy || preparing || secretQuestion != null) return
        if ((draft.pieces.map { it.model } + draft.merger).any { parallelProblem(it) != null }) return
        val sessionId = draft.sessionId
        viewModelScope.launch {
            val messages = current.messages + listOfNotNull(draft.question)
            // Planner가 이끄는 작업은 앞의 결과에 따라 보낼 글이 달라지므로 조각을 시작할 때 만들고 검사한다.
            var limit = settings.parallelLimit.coerceIn(1, Parallel.MAX)
            val ready = if (draft.planned) {
                limit = parallel.workers(draft, messages.filter { it.role == Role.USER }) ?: return@launch
                ParallelWork.Ready(emptyList(), draft.pieces.toList(), emptyList())
            } else parallel.prepare(draft, messages) {
                alert = Alert(tr("조각에 필요한 메시지나 파일이 대화에 없습니다.", "A message or file that a part needs is no longer in this chat."))
            } ?: return@launch
            val open = parallelDraft === draft && !busy && current.id == sessionId
            val messageId = if (open) place(draft, ready.pieces, limit) else null
            if (messageId == null) return@launch composer.deleteUnused(ready.copies)
            parallelDraft = null
            shell = draft.server?.let { server ->
                WorkerShell(server, ssh, record = !current.temporary) {
                    if (!server.sameAs(workerServer)) false else true.takeIf { shellOpen }
                }
            }
            receiveParallel(sessionId) {
                if (draft.planned) parallel.runPlanned(sessionId, messageId, shell) else parallel.run(sessionId, messageId, draft.indexes, ready, shell)
            }
        }
    }

    /** 질문과 조각들을 대화에 적는다. 다시 실행하는 것이면 그 조각만 새로 시작하게 한다. */
    private fun place(draft: ParallelDraft, pieces: List<Piece>, limit: Int): String? {
        val question = draft.question
        if (question != null) {
            chats.append(draft.sessionId, question)
            sent(draft.typed.first, draft.typed.second)
            val answer = ChatMessage(role = Role.ASSISTANT, parallel = draft.judged.copy(
                pieces = pieces,
                limit = limit,
                merger = draft.merger,
            ))
            chats.append(draft.sessionId, answer)
            return answer.id
        }
        val id = draft.messageId ?: return null
        val old = current.messages.lastOrNull()?.takeIf { it.id == id }?.parallel ?: return null
        chats.replaceMessage(draft.sessionId, id) { message ->
            val kept = old.unmerged()
            message.copy(parallel = kept.copy(
                pieces = old.pieces.mapIndexed { i, piece -> pieces.getOrNull(draft.indexes.indexOf(i)) ?: piece },
                limit = limit,
                merger = draft.merger,
                earlierTokens = kept.tokens,
                capped = false,
                earlierCost = kept.earlierCost + draft.indexes.sumOf { old.pieces[it].cost } - pieces.sumOf { it.cost },
            ))
        }
        return id
    }

    private fun receiveParallel(sessionId: String, work: suspend () -> Unit) {
        val notify = settings.notifyDone
        streamingSessionId = sessionId
        begin {
            try {
                work()
                if (notify && !visible) {
                    val done = chats.messages(sessionId).lastOrNull()?.parallel?.let { it.merged || settings.parallelJoin && it.joined } == true
                    AnswerNotice.show(getApplication(), failed = !done)
                }
            } finally {
                shell = null
                streamingSessionId = null
                chats.persist(sessionId)
                spending.refreshBalance()
            }
        }
    }

    /** 병렬 작업의 조각들이 명령을 스스로 실행할 서버. 자동 실행을 켰을 때만 있다. */
    private val workerServer: SshServer? get() = settings.activeSsh?.takeIf { lock.rules.autoRun }

    /** 지금 병렬 작업의 조각들이 명령을 실행하는 길 */
    private var shell: WorkerShell? = null

    /** 실패한 조각만 다시 실행하는 계획을 보여 준다. Planner가 이끌던 작업은 실패한 것이 없어도 다음 계획부터 이어 간다. 명령을 스스로 실행하던 조각은 실패하기 전까지의 과정에 이어서 한다. */
    fun retryParallel(message: ChatMessage) {
        val work = message.parallel ?: return
        if (busy || preparing || current.messages.lastOrNull()?.id != message.id) return
        val failed = work.pieces.indices.filter { work.pieces[it].failed }
        if (failed.isEmpty() && !work.planned) return
        val server = workerServer
        val pieces = failed.map { i ->
            work.pieces[i].let { Piece(it.title, it.task, it.messages, it.files, it.model, if (server != null) it.turns else emptyList(), after = it.after, from = it.from, retest = it.retest, asked = it.asked, criteria = it.criteria) }
        }
        parallelDraft = ParallelDraft(current.id, "", pieces, failed, messageId = message.id, server = server, goals = work.goals, merger = work.merger)
    }

    /** 병렬 작업의 연결이 끊겨 다시 연결하고 있는지 */
    val reconnecting: Boolean get() = parallel.reconnecting

    /** 이 답변의 병렬 작업이 지시를 더 받을 수 있는지. 합치기 시작하면 받지 않는다. */
    fun canHint(message: ChatMessage): Boolean = parallel.hintable == message.id

    /** 도는 병렬 작업에 지시를 더한다. 비밀로 보이는 값은 가려서 보낸다. 더했으면 true다. */
    fun hintParallel(message: ChatMessage, text: String): Boolean = streamingSessionId == current.id && parallel.addHint(current.id, message.id, text)

    /** 성공한 결과만으로 [model]이 합친다. */
    fun mergeParallel(message: ChatMessage, model: String) {
        val sessionId = current.id
        if (busy || preparing || current.messages.lastOrNull()?.id != message.id) return
        parallelProblem(model)?.let {
            alert = Alert("$model: $it", AlertAction.SETTINGS)
            return
        }
        chats.replaceMessage(sessionId, message.id) { m ->
            m.copy(parallel = m.parallel?.unmerged()?.copy(merger = model))
        }
        receiveParallel(sessionId) { parallel.merge(sessionId, message.id) }
    }

    // ---- 다시 답하기 ----

    /** 같은 질문에 다시 답하게 한다. 이전 답변은 버전으로 남는다. */
    fun regenerate() = afterCheck {
        val messages = current.messages
        val lastUser = messages.indexOfLast { it.role == Role.USER }
        if (lastUser < 0) return@afterCheck
        val answer = messages.drop(lastUser + 1).lastOrNull { it.role == Role.ASSISTANT }
        val kept = messages.take(lastUser + 1)
        answerAgain(kept, answer, routeFor(kept))
    }

    /** 새 메시지 없이 대화를 다시 보내는 일도 비밀 검사를 마친 뒤에 한다. */
    private fun afterCheck(send: () -> Unit) {
        if (!busy) secrets.check(null) {
            secrets.onSent()
            if (!busy) send()
        }
    }

    /** 마지막 답변의 검토를 [model]에 맡긴다. 질문과 이전 답변을 함께 보내고, 새 답변은 같은 자리의 다음 버전이 된다. */
    fun escalate(model: String) = afterCheck {
        val answer = current.messages.lastOrNull()?.takeIf { it.role == Role.ASSISTANT } ?: return@afterCheck
        val review = if (answer.content.isBlank()) emptyList() else {
            listOf(answer, ChatMessage(role = Role.USER, content = FollowUp.ESCALATE))
        }
        // 더 약할 수 있는 예비 모델로 넘어가지 않도록 고른 모델 하나에만 보낸다.
        answerAgain(current.messages.dropLast(1), answer, listOf(model.trim()), review, isReview = true)
    }

    private fun answerAgain(
        kept: List<ChatMessage>,
        old: ChatMessage?,
        route: List<String>,
        extra: List<ChatMessage> = emptyList(),
        isReview: Boolean = false,
    ) {
        val session = current
        val wanted = models.searchSettings(if (isReview) FollowUp.reviewSettings(settings) else settings, kept, route)
        val plan = check.plan(kept + extra, route, wanted) ?: return
        // 아직 목록에 없는 새 갈래에서도 다시 생성할 수 있다.
        chats.moveToFront(session.copy(messages = kept))
        // 내용 없이 오류로 끝난 답변은 남겨 둘 이유가 없다.
        val previous = old?.pages.orEmpty().filter { it.content.isNotBlank() }
        generate(session.id, route, plan, Turn(previous, extra, shown = old?.id, review = isReview))
    }

    /** 길이 제한이나 중단, 연결 끊김으로 잘린 답변을 이어서 받는다. */
    fun continueAnswer() = afterCheck {
        val session = current
        val cut = session.messages.lastOrNull()?.takeIf { it.role == Role.ASSISTANT && it.error != null && it.content.isNotBlank() && it.parallel == null } ?: return@afterCheck
        val route = listOf(models.slugOf(cut.model))
        val extra = listOf(ChatMessage(role = Role.USER, content = FollowUp.CONTINUE))
        val plan = check.plan(session.messages + extra, route, models.searchSettings(settings, session.messages, route, more = true)) ?: return@afterCheck
        generate(session.id, route, plan, Turn(extra = extra, base = cut))
    }

    // ---- Artifacts ----

    val artifact: ArtifactState? get() = shelf.open

    fun openArtifact(code: Segment.Code) = shelf.openCode(code, current)
    fun closeArtifact() = shelf.close()

    /** 미리보기를 열었을 때 부른다. */
    fun onSandboxUsed() {
        if (artifact?.temporaryId != null) sandbox.onUsed()
    }

    /** 쓰던 글은 지우지 않고 그 뒤에 코드 블록을 붙인다. 긴 코드는 입력창이 느려지므로 파일로 첨부한다. */
    fun attachArtifactToChat() {
        val state = artifact ?: return
        if (state.code.length > MAX_INLINE_CODE) {
            if (attaching) {
                alert = Alert(tr("다른 파일을 읽는 중입니다. 잠시 후 다시 첨부하세요.", "Another file is still being read. Attach it again in a moment."))
                return
            }
            val name = state.link?.path ?: artifactFileName(state.language, LocalDateTime.now())
            return composer.attachText(name, state.code, state.link, ::closeArtifact)
        }
        composer.addText(fencedAs(state.code, state.language) + "\n")
        closeArtifact()
    }

    // ---- SSH ----

    /** 끄면 실행 중인 명령도 멈춘다. 등록한 서버는 남는다. */
    fun setSshEnabled(on: Boolean) {
        if (!on) {
            if (sshSessionId != null || shell != null) stop()
            ssh.stop()
        }
        updateSettings { it.copy(sshEnabled = on) }
        if (!on && lock.rules.autoRun) changeLock { it.copy(autoRun = false) }
    }

    /**
     * AI가 낸 명령에서 실행 버튼을 눌렀거나 사용자가 /ssh를 입력했다. 위험해 보이거나 직접 입력한 명령은 창에서 한 번 더 확인받는다.
     * @param ask 끝나면 결과를 AI에게 보낼지
     */
    fun requestSsh(command: String, ask: Boolean, typed: Boolean = false) {
        if (busy) return
        val server = settings.activeSsh
        val problem = if (server == null) tr("설정에서 SSH를 켜고 서버를 등록하세요.", "Turn on SSH and register a server in Settings.") else Ssh.problem(command)
        if (server == null || problem != null) {
            alert = Alert(problem.orEmpty(), if (server == null) AlertAction.SETTINGS else AlertAction.NONE)
            return
        }
        // 허용 목록: 전체 차단이면 막고, 경고만이면 창에 경고를 띄워 한 번 더 확인받는다. 끄기면 offLimits가 비어 있다.
        val offLimits = Whitelist.offLimits(command, settings)
        if (offLimits.isNotEmpty() && settings.whitelistMode == WhitelistMode.BLOCK) {
            alert = Alert(Whitelist.blocked(offLimits))
            return
        }
        val warn = if (offLimits.isNotEmpty()) listOf(Whitelist.warning(offLimits)) else emptyList()
        val wanted = SshApproval(command, Danger.reasons(command) + warn, server, ask, typed)
        if (typed || wanted.dangers.isNotEmpty()) approval = wanted else runSsh(wanted)
    }

    /** 묻지 않고 명령을 실행해도 되는지. 앱을 보고 있지 않으면 SSH가 잠기지 않은 동안만 된다. */
    private val shellOpen: Boolean get() = visible && !covered || ssh.open

    private val mayAutoRun: Boolean get() = lock.rules.autoRun && shellOpen

    /** 미뤄 둔 것을 할 수 있게 되면 이어서 한다. 그사이 자동 실행을 껐으면 버린다. 다시 켰을 때 예전 명령이 실행되면 안 된다. */
    private suspend fun resumeHeld() = snapshotFlow {
        val waiting = held
        if (waiting != null && (!lock.rules.autoRun || mayAutoRun && !busy && alert == null && approval == null && current.id == waiting.sessionId)) waiting else null
    }.filterNotNull().collect {
        held = null
        if (lock.rules.autoRun) it.next()
    }

    /**
     * 방금 받은 답변이 명령을 요청했고 '매우 위험' 설정이 켜져 있으면, 위험해 보이는 명령이라도 묻지 않고 실행한 뒤 결과를 AI에게 보낸다.
     * AI가 명령을 그만 내거나 사용자가 중단하거나 끌 때까지 횟수 제한 없이 되풀이한다.
     * 잠겼거나 다른 대화로 옮겼으면 돌아왔을 때 이어서 한다. 그 밖에 어긋난 것이 있으면 실행하지 않고 답변의 버튼을 그대로 둔다.
     */
    private fun autoRun(sessionId: String) {
        val server = settings.activeSsh
        val answer = chats.messages(sessionId).lastOrNull()
        if (!lock.rules.autoRun || server == null || answer?.role != Role.ASSISTANT || answer.error != null || answer.parallel != null) return
        val command = Ssh.requested(answer.content, auto = true) ?: return
        if (!mayAutoRun || current.id != sessionId) {
            held = Held(sessionId) { if (current.messages.lastOrNull()?.id == answer.id) autoRun(sessionId) }
            return
        }
        if (busy || approval != null || alert != null) return
        // 허용 목록 전체 차단이면 자동 실행도 막고, 왜 안 했는지 기록을 남긴다. 경고만/끄기면 그대로 실행한다.
        val offLimits = Whitelist.offLimits(command, settings)
        if (offLimits.isNotEmpty() && settings.whitelistMode == WhitelistMode.BLOCK) {
            addNotice(Whitelist.blocked(offLimits))
            return
        }
        runSsh(SshApproval(command, Danger.reasons(command), server, ask = true, typed = false, auto = true))
    }

    /** 창에 보여 준 바로 그 명령을 한 번 실행한다. 그사이 닫혔거나 바뀐 창이면 아무것도 하지 않는다. */
    fun approve(shown: SshApproval) {
        if (approval !== shown) return
        approval = null
        if (!busy && shown.server.sameAs(settings.activeSsh)) runSsh(shown)
    }

    fun decline() {
        approval = null
    }

    /** 허락받은 명령을 서버에서 실행한다. */
    private fun runSsh(approved: SshApproval) {
        val sessionId = current.id
        val temporary = current.temporary
        sshSessionId = sessionId
        begin {
            var started = false
            val finished = try {
                ssh.prepare(approved.server)
                // 인증하고 접속하는 사이 설정을 껐거나 다시 잠겼으면 실행하지 않는다.
                if (current.id != sessionId || approved.auto && !mayAutoRun) return@begin
                started = true
                // 그사이 새로 쓴 글은 지우지 않는다.
                if (approved.typed && Ssh.parse(input) == approved.command) input = ""
                if (approved.auto) addNotice(tr("묻지 않고 자동 실행", "Ran automatically without asking"))
                val message = ChatMessage(role = Role.NOTICE, content = Ssh.started(approved.command))
                chats.append(sessionId, message)
                // 임시 대화에서 실행한 명령은 흔적을 남기지 않는다.
                val done = ssh.run(approved.server, approved.command, record = !temporary, auto = approved.auto) { shown ->
                    chats.replaceMessage(sessionId, message.id) { it.copy(content = shown) }
                }
                message.id.takeIf { done }
            } catch (e: AuthException) {
                // 인증 창이 떠 있는 사이 앱을 벗어난 것은 거절한 것이 아니다. 돌아오면 다시 묻는다.
                if (started || !approved.auto || shellOpen) {
                    started = true
                    report(e)
                }
                null
            } catch (e: IOException) {
                started = true
                report(e)
                null
            } finally {
                sshSessionId = null
                chats.persist(sessionId)
                if (approved.auto && !started && isActive) autoRun(sessionId)
            }
            if (finished == null && approved.auto && settings.notifyDone && started && !visible) AnswerNotice.show(getApplication(), failed = true)
            // 그사이 다른 대화로 옮겼으면 보내지 않는다. 결과는 대화에 남아 있어 나중에 보낼 수 있고, 자동 실행이면 돌아왔을 때 이어서 보낸다.
            // 자동 실행을 껐을 때도 묻지 않고 보내지 않는다.
            if (finished == null || !approved.ask || approved.auto && !lock.rules.autoRun) return@begin
            if (current.id == sessionId) sendSshResult(finished)
            else if (approved.auto) held = Held(sessionId) { sendSshResult(finished) }
        }
    }

    /** 실행 결과를 사용자 메시지로 바꿔 AI에게 보낸다. 막히면 결과는 그대로 남는다. */
    fun sendSshResult(messageId: String) {
        fun result() = current.messages.lastOrNull()?.takeIf { it.id == messageId && it.role == Role.NOTICE }
        val shown = result() ?: return
        if (busy) return
        secrets.check(shown.copy(role = Role.USER)) { message ->
            val session = current
            if (message == null || busy || result() == null) return@check
            val before = session.messages.dropLast(1)
            val route = routeFor(before + message)
            val plan = check.plan(before + message, route, models.searchSettings(settings, before + message, route)) ?: return@check
            chats.moveToFront(session.copy(messages = before))
            chats.append(session.id, message)
            secrets.onSent()
            generate(session.id, route, plan)
        }
    }

    // ---- GitHub ----

    fun saveGitHub(token: String, repo: String, branch: String) {
        updateSettings { it.copy(githubToken = token, githubRepo = repo, githubBranch = branch) }
        github.reset()
        if (github.configured) github.refresh()
    }

    fun openRepoFile(file: RepoFile) {
        shelf.openFile(file)
        github.closeSheet()
    }

    fun replaceWithLatest(file: RepoFile) = shelf.replaceWithLatest(file)

    fun askAboutRepoFile(file: RepoFile) = composer.attachText(file.link.path, file.text, file.link, github::closeSheet)

    fun pushArtifact() {
        val state = artifact ?: return
        if (!github.configured) {
            alert = Alert(tr("GitHub 토큰과 저장소를 먼저 설정하세요.", "Set your GitHub token and repository first."), AlertAction.SETTINGS)
            return
        }
        // AI가 고친 코드라면 이 대화에 마지막으로 첨부한 같은 종류의 저장소 파일이 대상일 가능성이 높다.
        val fallback = artifactFileName(state.language, LocalDateTime.now())
        val based = current.attachments.lastOrNull { it.repoPath.isNotEmpty() && sameLanguage(it.repoPath, fallback) }
        github.startPush(state, fallback, based)
    }
}
