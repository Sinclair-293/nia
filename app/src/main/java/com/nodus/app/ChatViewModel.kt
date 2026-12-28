package com.nodus.app

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.net.Uri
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
import com.nodus.app.data.CatalogStore
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.ChatSession
import com.nodus.app.data.DraftStore
import com.nodus.app.data.Drafts
import com.nodus.app.data.LockRules
import com.nodus.app.data.ModelInfo
import com.nodus.app.data.Personalization
import com.nodus.app.data.PrefsStore
import com.nodus.app.data.ServerMap
import com.nodus.app.data.SessionStore
import com.nodus.app.data.SshLog
import com.nodus.app.data.SystemAuth
import com.nodus.app.data.TextScanner
import com.nodus.app.data.UsageRecord
import com.nodus.app.logic.FollowUp
import com.nodus.app.logic.ReasoningChoice
import com.nodus.app.logic.ReasoningEffort
import com.nodus.app.logic.RepoFile
import com.nodus.app.logic.Segment
import com.nodus.app.logic.artifactFileName
import com.nodus.app.logic.fencedAs
import com.nodus.app.logic.find
import com.nodus.app.logic.rate
import com.nodus.app.logic.reasoningFor
import com.nodus.app.logic.sameLanguage
import com.nodus.app.net.Balance
import com.nodus.app.net.Direct
import com.nodus.app.net.OpenRouterClient
import com.nodus.app.net.Provider
import com.nodus.app.state.ActiveWork
import com.nodus.app.state.AnswerGenerator
import com.nodus.app.state.ApiKeys
import com.nodus.app.state.AppLock
import com.nodus.app.state.ArtifactShelf
import com.nodus.app.state.ArtifactState
import com.nodus.app.state.BackupTool
import com.nodus.app.state.ChatSender
import com.nodus.app.state.ComposerState
import com.nodus.app.state.Conversations
import com.nodus.app.state.CveState
import com.nodus.app.state.EndpointState
import com.nodus.app.state.GitHubState
import com.nodus.app.state.ModelCall
import com.nodus.app.state.ModelCatalog
import com.nodus.app.state.NetcatRunner
import com.nodus.app.state.ParallelDraft
import com.nodus.app.state.ParallelFlow
import com.nodus.app.state.ParallelTools
import com.nodus.app.state.ParallelWork
import com.nodus.app.state.PromptCompressor
import com.nodus.app.state.SandboxCleaner
import com.nodus.app.state.ScreenState
import com.nodus.app.state.SecretGuard
import com.nodus.app.state.SendCheck
import com.nodus.app.state.SettingsState
import com.nodus.app.state.Spending
import com.nodus.app.state.SshApproval
import com.nodus.app.state.SshFlow
import com.nodus.app.state.SshState
import com.nodus.app.state.TokenMeter
import java.io.IOException
import java.time.LocalDateTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private const val MAX_RECENT_MODELS = 5
private const val MAX_INLINE_CODE = 20_000

/**
 * 화면이 쓰는 창구. 상태와 규칙은 state 패키지의 클래스가 나눠 맡고,
 * 여기서는 여러 상태를 함께 바꾸는 흐름(보내기, 대화 전환, 되돌리기)만 조율한다.
 */
class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val view = ScreenState(app) { covered }
    var alert: Alert? by view::alert
    var screen: Screen by view::shown
    var visible: Boolean by view::visible

    private val startedAt = System.currentTimeMillis()
    private val show: (Alert) -> Unit = { alert = it }
    private val toast: (String) -> Unit = view::toast

    private val prefs = PrefsStore(app)
    private val files = AttachmentStore(app)
    private val draftStore = DraftStore(app)
    private var draftsLoaded = false
    private val client = OpenRouterClient()

    private val config = SettingsState(prefs, show)
    private val chats = Conversations(SessionStore(app)) { settings.primaryModel }
    private val composer = ComposerState(viewModelScope, files, TextScanner(app), chats, show, toast)
    private val shelf = ArtifactShelf()
    private val sandbox = SandboxCleaner(app, viewModelScope)
    private val models = ModelCatalog(viewModelScope, CatalogStore(app), client, config, toast)
    private val spending = Spending(viewModelScope, prefs, client, config, toast)
    private val keys = ApiKeys(viewModelScope, config, spending, client, show)
    val endpoints = EndpointState(viewModelScope, config, toast)
    private val tokens = TokenMeter(viewModelScope, prefs, config, chats, composer)
    private val check = SendCheck(config, models, spending, tokens, show)
    private val generator = AnswerGenerator(client, config, models, chats, files, tokens, spending, check, show)
    private val compressor = PromptCompressor(client, config, models, spending)
    private val netcat = NetcatRunner(chats)
    private val backup = BackupTool(viewModelScope, app.contentResolver, config, chats, composer, show)
    private val secrets = SecretGuard(viewModelScope, files, chats, composer, show)
    val serverMap = ServerMap(app, viewModelScope)
    private val parallel = ParallelWork(ParallelTools(config, chats, files, composer, check, secrets, models, ModelCall(client, config, models, files, tokens, spending), serverMap))
    val auth = SystemAuth(app)
    val lock = AppLock(viewModelScope, prefs, Outside.auth ?: auth)
    val sshLog = SshLog(app, viewModelScope)
    val ssh = SshState(viewModelScope, config, lock, sshLog, show)
    val github = GitHubState(viewModelScope, { settings }, toast)

    private val work = ActiveWork(viewModelScope)
    private val sender = ChatSender(view, work, config, models, chats, composer, secrets, check, generator, compressor, spending, netcat, ::saveDrafts)
    private val sshFlow = SshFlow(view, work, config, models, chats, composer, secrets, check, lock, ssh, sender)
    private val parallelFlow = ParallelFlow(viewModelScope, view, work, config, models, chats, composer, secrets, check, spending, ssh, parallel, sender, sshFlow)

    /** OSV로 폰에서 직접 CVE를 조회하는 상태 */
    val cve = CveState(viewModelScope)

    /** 화면이 꺼지면 항상 잠근다. 이 신호는 앱이 실행 중일 때 등록한 수신기에만 온다. */
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = lock.screenOff()
    }

    init {
        sender.onCommand = { sshFlow.requestSsh(it, ask = false, typed = true) }
        sender.onReceived = sshFlow::autoRun
        lock.onLock = {
            sshFlow.decline()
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
        viewModelScope.launch { sshFlow.resumeHeld() }
        viewModelScope.launch {
            // 창이 떠 있으면 자동 실행이 이어지지 않으므로 하던 일이 모두 끝난 뒤에 알린다.
            combine(chats.unsaved, snapshotFlow { !busy && work.held == null }) { unsaved, idle -> unsaved && idle }.distinctUntilChanged().collectLatest {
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
                return@launch view.report(e)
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
                return@launch view.report(e)
            }
            when {
                before.sshNever == lock.rules.sshNever -> Unit
                lock.rules.sshNever -> ssh.close()
                else -> ssh.renewKey()
            }
        }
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
    fun hasKey(model: String): Boolean = models.hasKey(model)

    /** 병렬 작업에 이 모델을 쓸 수 없는 이유 */
    fun parallelProblem(model: String): String? = models.partProblem(model)

    /** 이 모델에 검토를 맡길 수 없는 이유 */
    fun escalationProblem(model: String): String? = models.reviewProblem(model)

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
        work.stopIfIn(id)
        val attachments = chats.find(id)?.attachments.orEmpty()
        if (current.id == id) newChat() // 임시 대화였다면 목록에서 빼기 전에 정리해야 쓰던 글까지 지워진다.
        chats.delete(id)
        composer.deleteUnused(attachments)
    }

    fun renameSession(id: String, title: String) = chats.rename(id, title)
    fun togglePin(id: String) = chats.togglePin(id)
    fun exportBackup(uri: Uri, markdown: Boolean) = backup.export(uri, markdown)
    fun importBackup(uri: Uri) = backup.import(uri) { setOfNotNull(work.streamingSessionId, work.ncSessionId, work.sshSessionId, current.id.takeIf { sending }) }

    /** 임시 대화는 벗어나는 순간 쓰던 글, 첨부 파일, 고친 코드까지 함께 없앤다. */
    private fun dropTemporary() {
        val session = current
        if (!session.temporary) return
        work.stopIfIn(session.id)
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

    // ---- 하고 있는 일 ----

    val busy: Boolean get() = work.busy

    /** 답변을 받고 있는 대화 */
    val streamingSessionId: String? get() = work.streamingSessionId

    /** /nc로 연결하고 있는 대화 */
    val ncSessionId: String? get() = work.ncSessionId

    /** SSH로 명령을 실행하고 있는 대화 */
    val sshSessionId: String? get() = work.sshSessionId
    val compressing: Boolean get() = work.compressing
    val judging: Boolean get() = work.judging
    val judgingSince: Long get() = work.judgingSince

    fun stop() = work.stop()

    // ---- 보내기 (ChatSender) ----

    /** 보내기 전에 답을 기다리는 비밀 검사 */
    val secretQuestion: SecretGuard.Question? get() = secrets.question

    fun answerSecrets(question: SecretGuard.Question, mask: Boolean) = secrets.answer(question, mask)
    fun cancelSecrets() = secrets.cancel()

    fun send() = sender.send()
    fun analyzeInput() = sender.analyzeInput()
    fun compressAndSend() = sender.compressAndSend()
    fun regenerate() = sender.regenerate()
    fun escalate(model: String) = sender.escalate(model)
    fun continueAnswer() = sender.continueAnswer()

    // ---- 병렬 작업 (ParallelFlow) ----

    /** 사용자의 확인을 기다리는 병렬 작업 계획 */
    val parallelDraft: ParallelDraft? get() = parallelFlow.proposal

    /** 병렬 작업의 연결이 끊겨 다시 연결하고 있는지 */
    val reconnecting: Boolean get() = parallel.reconnecting

    fun splitAndSend() = parallelFlow.splitAndSend()
    fun cancelParallel() = parallelFlow.cancel()
    fun runAsOne(draft: ParallelDraft) = parallelFlow.runAsOne(draft)
    fun runParallel(draft: ParallelDraft) = parallelFlow.run(draft)
    fun retryParallel(message: ChatMessage) = parallelFlow.retry(message)
    fun canHint(message: ChatMessage): Boolean = parallelFlow.canHint(message)
    fun hintParallel(message: ChatMessage, text: String): Boolean = parallelFlow.addHint(message, text)
    fun mergeParallel(message: ChatMessage, model: String) = parallelFlow.merge(message, model)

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

    // ---- SSH (SshFlow) ----

    /** 사용자의 허락을 기다리는 명령 */
    val approval: SshApproval? get() = sshFlow.approval

    fun requestSsh(command: String, ask: Boolean, typed: Boolean = false) = sshFlow.requestSsh(command, ask, typed)
    fun approve(shown: SshApproval) = sshFlow.approve(shown)
    fun decline() = sshFlow.decline()
    fun sendSshResult(messageId: String) = sshFlow.sendSshResult(messageId)

    /** 끄면 실행 중인 명령도 멈춘다. 등록한 서버는 남는다. */
    fun setSshEnabled(on: Boolean) {
        if (!on) {
            if (sshSessionId != null || parallelFlow.shell != null) stop()
            ssh.stop()
        }
        config.update { it.copy(sshEnabled = on) }
        if (!on && lock.rules.autoRun) changeLock { it.copy(autoRun = false) }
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
