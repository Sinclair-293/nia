package com.nodus.app

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import com.nodus.app.data.MemoryItem
import com.nodus.app.data.ModelInfo
import com.nodus.app.data.Personalization
import com.nodus.app.data.PrefsStore
import com.nodus.app.data.Role
import com.nodus.app.data.SessionStore
import com.nodus.app.data.TextScanner
import com.nodus.app.data.UsageRecord
import com.nodus.app.logic.ErrorAnalysis
import com.nodus.app.logic.FollowUp
import com.nodus.app.logic.NcCommand
import com.nodus.app.logic.Netcat
import com.nodus.app.logic.ReasoningChoice
import com.nodus.app.logic.ReasoningEffort
import com.nodus.app.logic.RepoFile
import com.nodus.app.logic.Segment
import com.nodus.app.logic.SpendPlanner
import com.nodus.app.logic.Ssh
import com.nodus.app.logic.artifactFileName
import com.nodus.app.logic.fencedAs
import com.nodus.app.logic.find
import com.nodus.app.logic.parseMemoryCommand
import com.nodus.app.logic.rate
import com.nodus.app.logic.reasoningFor
import com.nodus.app.logic.runLocalCommand
import com.nodus.app.logic.sameLanguage
import com.nodus.app.net.Balance
import com.nodus.app.net.OpenRouterClient
import com.nodus.app.net.Provider
import com.nodus.app.state.AnswerGenerator
import com.nodus.app.state.ApiKeys
import com.nodus.app.state.ArtifactShelf
import com.nodus.app.state.ArtifactState
import com.nodus.app.state.BackupTool
import com.nodus.app.state.ComposerState
import com.nodus.app.state.Conversations
import com.nodus.app.state.GitHubState
import com.nodus.app.state.ModelCatalog
import com.nodus.app.state.NetcatRunner
import com.nodus.app.state.PromptCompressor
import com.nodus.app.state.SandboxCleaner
import com.nodus.app.state.SendCheck
import com.nodus.app.state.SettingsState
import com.nodus.app.state.Spending
import com.nodus.app.state.SshState
import com.nodus.app.state.StealthMode
import com.nodus.app.state.TokenMeter
import com.nodus.app.state.Turn
import com.nodus.app.tr
import java.time.LocalDateTime
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val MAX_RECENT_MODELS = 5
private const val MAX_INLINE_CODE = 20_000

/**
 * 화면이 쓰는 창구. 상태와 규칙은 state 패키지의 클래스가 나눠 맡고,
 * 여기서는 여러 상태를 함께 바꾸는 흐름(보내기, 대화 전환, 되돌리기)만 조율한다.
 */
class ChatViewModel(app: Application) : AndroidViewModel(app) {
    var alert by mutableStateOf<Alert?>(null)
    var screen by mutableStateOf(Screen.CHAT)

    /** 화면에 보이는지. 보이지 않을 때 답변이 끝나면 알린다. */
    var visible = true

    // 아래 init에서 바로 읽으므로 그보다 먼저 선언해야 한다.
    private var job: Job? = null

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
    val busy: Boolean get() = streamingSessionId != null || compressing || ncSessionId != null || sshSessionId != null

    private val startedAt = System.currentTimeMillis()
    private val show: (Alert) -> Unit = { alert = it }

    private val prefs = PrefsStore(app)
    private val files = AttachmentStore(app)
    private val draftStore = DraftStore(app)
    private var draftsLoaded = false
    private val client = OpenRouterClient()

    private val config = SettingsState(prefs, show)
    private val stealthMode = StealthMode(app)
    private val chats = Conversations(SessionStore(app)) { settings.primaryModel }
    private val composer = ComposerState(viewModelScope, files, TextScanner(app), chats, show, ::toast)
    private val shelf = ArtifactShelf()
    private val sandbox = SandboxCleaner(app, viewModelScope)
    private val models = ModelCatalog(viewModelScope, CatalogStore(app), client, config, ::toast)
    private val spending = Spending(viewModelScope, prefs, client, config)
    private val keys = ApiKeys(viewModelScope, config, spending, client, show)
    private val tokens = TokenMeter(viewModelScope, prefs, config, chats, composer)
    private val check = SendCheck(config, models, spending, tokens, show)
    private val generator = AnswerGenerator(client, config, models, chats, files, tokens, spending, check, show)
    private val compressor = PromptCompressor(client, config, models, spending)
    private val netcat = NetcatRunner(chats)
    private val backup = BackupTool(viewModelScope, app.contentResolver, config, chats, composer, show)
    val ssh = SshState(viewModelScope, config, chats, show)
    val github = GitHubState(viewModelScope, { settings }, ::toast)

    init {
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
        viewModelScope.launch { snapshotFlow { busy }.collect { GenerationService.setActive(app, it) } }
        viewModelScope.launch {
            while (true) {
                spending.rollover()
                delay(30_000)
            }
        }
    }

    override fun onCleared() {
        GenerationService.setActive(getApplication(), false)
    }

    /** 충전하고 돌아왔을 때 잔액이 바로 바뀌게 한다. */
    fun onResume() {
        spending.refreshBalance()
        models.refreshIfStale()
    }

    /** 위장 화면 위에는 알림도 띄우지 않는다. */
    private fun toast(message: String) {
        if (!stealth) Toast.makeText(getApplication(), message, Toast.LENGTH_LONG).show()
    }

    // ---- 설정 ----

    val settings: AppSettings get() = config.settings
    val personalization: Personalization get() = config.personalization

    fun applyLanguage() = config.applyLanguage()
    fun updateSettings(change: (AppSettings) -> AppSettings) = config.update(change)
    fun updatePersonalization(change: (Personalization) -> Personalization) = config.updatePersonalization(change)

    var stealth: Boolean by stealthMode::on
    val stealthRestored: Boolean get() = stealthMode.restored

    // ---- 비용 ----

    val usage: UsageRecord get() = spending.usage
    val balance: Balance? get() = spending.balance
    val balanceError: String? get() = spending.balanceError

    fun resetTodayUsage() = spending.resetToday()
    fun resetTotalUsage() = spending.resetTotal()
    fun refreshBalance() = spending.refreshBalance()

    /** 지금 보낼 요청의 추정 입력 토큰. PDF는 빠져 있다. */
    val requestTokens: Int get() = tokens.requestTokens

    /** 대화나 첨부에 PDF가 있어 토큰 수에서 빠진 부분이 있는지. */
    val hasPdf by derivedStateOf { (pending + current.attachments).any { it.isPdf } }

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

    val catalog: List<ModelInfo> get() = models.listed

    fun modelInfo(slug: String): ModelInfo? = models.find(slug)
    val loadingModels: Boolean get() = models.loading
    val modelsError: String? get() = models.error
    val modelsUpdatedAt: Long get() = models.updatedAt
    var newestFirst by mutableStateOf(false)

    /** 자동 전환할 때 차례로 쓸 예비 모델 */
    val fallbacks: List<String> get() = models.route().drop(1)

    /** 웹 검색이 자동일 때 정말 모델이 검색할지를 정하는지. 아니면 질문마다 검색한다. */
    val searchesByTool: Boolean get() = models.canSearchByTool(models.route())
    val primaryInfo by derivedStateOf { models.find(settings.primaryModel) }
    val keyMissing: Boolean get() = models.keyMissing

    fun refreshModels(manual: Boolean = false) = models.refresh(manual)
    fun usable(model: ModelInfo): Boolean = models.usable(model)
    fun againstPolicy(model: String): Boolean = models.againstPolicy(model)
    fun directProvider(model: String): Provider? = models.directProvider(model)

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

    /** 이 모델에 검토를 맡길 수 없는 이유. 목록을 아직 받지 못했으면 막지 않는다. */
    fun escalationProblem(model: String): String? {
        if (catalog.isEmpty() || directProvider(model) != null) return null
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
    val preparing: Boolean get() = composer.preparing

    fun attach(uris: List<Uri>) = composer.attach(uris)
    fun detach(attachment: Attachment) = composer.detach(attachment)
    suspend fun thumbnail(attachment: Attachment): Bitmap? = files.thumbnail(attachment)
    fun cameraTarget(): Uri = composer.cameraTarget()
    fun cancelPhoto() = composer.cancelPhoto()
    fun scanText(uri: Uri, captured: Boolean) = composer.scanText(uri, captured)

    /** 다른 앱에서 공유한 글과 파일을 입력창에 넣는다. 자동으로 보내지는 않으며, 위장 화면은 켜진 채로 둔다. */
    fun receiveShared(text: String, uris: List<Uri>) {
        screen = Screen.CHAT
        if (text.isNotBlank()) composer.addText(text)
        if (attaching && uris.isNotEmpty()) alert = Alert(tr(
            "다른 파일을 읽는 중입니다. 잠시 후 다시 공유하세요.",
            "Another file is still being read. Share again in a moment.",
        )) else attach(uris)
    }

    /** 화면을 벗어난 앱은 언제든 종료될 수 있으므로 그때마다 저장한다. 임시 대화에서 쓴 내용은 남기지 않는다. */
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
    fun importBackup(uri: Uri) = backup.import(uri) { setOfNotNull(streamingSessionId, ncSessionId, sshSessionId) }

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
        job?.cancel()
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
                    // 실행하지 못한 명령은 고쳐 쓸 수 있게 입력창에 남긴다.
                    if (runSsh(typed, ask = false)) input = ""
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
        return tr("메모리에 저장됨: $memory", "Saved to memory: $memory")
    }

    private fun addNotice(text: String) = chats.append(current.id, ChatMessage(role = Role.NOTICE, content = text))

    private fun connect(command: String, request: NcCommand.Request) {
        val sessionId = current.id
        val message = netcat.placeholder(command)
        chats.append(sessionId, message)
        ncSessionId = sessionId
        job = viewModelScope.launch {
            try {
                netcat.run(sessionId, message.id, command, request)
            } finally {
                ncSessionId = null
                chats.persist(sessionId)
            }
        }
    }

    private fun sendInput(content: String) {
        if (submit(content, pending)) {
            composer.clearSent()
            saveDrafts()
        }
    }

    /** 입력창에 붙여 넣은 에러 로그를 분석 지침과 함께 보낸다. */
    fun analyzeInput() {
        if (input.isBlank() || busy || preparing) return
        sendInput(ErrorAnalysis.fromLog(input))
    }

    /** 이 대화를 보낼 모델들 */
    private fun routeFor(history: List<ChatMessage>) = models.route(images = history.any { m -> m.attachments.any { it.isImage } })

    /** 보냈으면 true. 막혔으면 이유를 경고로 띄우고 false를 돌려준다. */
    private fun submit(content: String, attachments: List<Attachment>, original: String = "", notice: String? = null): Boolean {
        val message = ChatMessage(role = Role.USER, content = content, original = original, attachments = attachments)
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
        val sessionId = current.id
        // 어차피 보낼 수 없는 요청이면 압축에 돈을 쓰지 않는다.
        val question = current.messages + ChatMessage(content = text, attachments = pending)
        check.plan(question, routeFor(question)) ?: return
        compressing = true
        job = viewModelScope.launch {
            val result = try {
                compressor.compress(text)
            } finally {
                compressing = false
            }
            ensureActive() // 중단했다면 여기서 끝나고 보내지 않는다.
            if (current.id != sessionId) {
                val kept = if (input.trim().startsWith(text)) tr(" 입력한 내용은 그대로 유지됩니다.", " Your text is still in the input box.") else ""
                alert = Alert(tr("압축 중 다른 대화로 이동해 전송을 취소했습니다.$kept", "Sending was canceled because you switched chats during compression.$kept"))
                return@launch
            }
            val original = if (result.text == text) "" else text
            if (submit(result.text, pending, original, result.notice)) {
                composer.clearSent(input.trim().removePrefix(text).trim()) // 압축하는 사이 다른 앱에서 공유한 글은 남긴다.
                saveDrafts()
            }
        }
    }

    private fun generate(sessionId: String, route: List<String>, plan: SpendPlanner.Plan.Send, turn: Turn = Turn()) {
        val notify = settings.notifyDone
        streamingSessionId = sessionId
        chats.update(sessionId) { it.copy(model = route.first()) }
        job = viewModelScope.launch {
            try {
                val received = generator.answer(sessionId, route, plan, turn)
                if (notify && !visible && !stealth) AnswerNotice.show(getApplication(), failed = !received)
            } finally {
                streamingSessionId = null
                chats.persist(sessionId)
                spending.refreshBalance()
            }
        }
    }

    // ---- 다시 답하기 ----

    /** 같은 질문에 다시 답하게 한다. 이전 답변은 버전으로 남는다. */
    fun regenerate() {
        val messages = current.messages
        val lastUser = messages.indexOfLast { it.role == Role.USER }
        if (busy || lastUser < 0) return
        val answer = messages.drop(lastUser + 1).lastOrNull { it.role == Role.ASSISTANT }
        val kept = messages.take(lastUser + 1)
        answerAgain(kept, answer, routeFor(kept))
    }

    /** 마지막 답변의 검토를 [model]에 맡긴다. 질문과 이전 답변을 함께 보내고, 새 답변은 같은 자리의 다음 버전이 된다. */
    fun escalate(model: String) {
        val answer = current.messages.lastOrNull()?.takeIf { it.role == Role.ASSISTANT } ?: return
        if (busy) return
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
        val plan = check.plan(kept + extra, route, if (isReview) FollowUp.reviewSettings(settings) else settings) ?: return
        // 아직 목록에 없는 새 갈래에서도 다시 생성할 수 있다.
        chats.moveToFront(session.copy(messages = kept))
        // 내용 없이 오류로 끝난 답변은 남겨 둘 이유가 없다.
        val previous = old?.pages.orEmpty().filter { it.content.isNotBlank() }
        generate(session.id, route, plan, Turn(previous, extra, shown = old?.id, review = isReview))
    }

    /** 길이 제한이나 중단, 연결 끊김으로 잘린 답변을 이어서 받는다. */
    fun continueAnswer() {
        val session = current
        val cut = session.messages.lastOrNull()?.takeIf { it.role == Role.ASSISTANT && it.error != null && it.content.isNotBlank() } ?: return
        if (busy) return
        val route = listOf(models.slugOf(cut.model))
        val extra = listOf(ChatMessage(role = Role.USER, content = FollowUp.CONTINUE))
        val plan = check.plan(session.messages + extra, route) ?: return
        generate(session.id, route, plan, Turn(extra = extra, base = cut))
    }

    // ---- Artifacts ----

    val artifact: ArtifactState? get() = shelf.open

    fun openArtifact(code: Segment.Code) = shelf.openCode(code, current)
    fun closeArtifact() = shelf.close()

    /** 미리보기나 콘솔을 열었을 때 부른다. */
    fun onSandboxUsed() {
        if (artifact?.temporaryId != null) sandbox.onUsed()
    }

    /** 쓰던 글은 지우지 않고 그 뒤에 코드 블록을 붙인다. 긴 코드는 입력창이 느려지므로 파일로 첨부한다. */
    fun attachArtifactToChat() {
        val state = artifact ?: return
        if (state.code.length > MAX_INLINE_CODE) {
            val name = state.link?.path ?: artifactFileName(state.language, LocalDateTime.now())
            return composer.attachText(name, state.code, state.link, ::closeArtifact)
        }
        composer.addText(fencedAs(state.code, state.language) + "\n")
        closeArtifact()
    }

    fun analyzeArtifactError(log: String) {
        val state = artifact ?: return
        if (busy) {
            alert = Alert(tr("다른 답변을 생성 중입니다. 완료 후 다시 시도하세요.", "Another answer is being generated. Try again when it finishes."))
            return
        }
        if (submit(ErrorAnalysis.fromCode(state.language, state.code, log), emptyList())) closeArtifact()
    }

    // ---- SSH ----

    /** 끄면 실행 중인 명령도 멈춘다. 등록한 서버는 남는다. */
    fun setSshEnabled(on: Boolean) {
        if (!on) {
            if (sshSessionId != null) stop()
            ssh.stop()
        }
        updateSettings { it.copy(sshEnabled = on) }
    }

    /**
     * 사용자가 허락한 명령을 서버에서 실행한다. 버튼을 누르거나 /ssh를 직접 입력했을 때만 부른다.
     * @param ask 끝나면 결과를 AI에게 보낼지
     * @return 실행을 시작했는지
     */
    fun runSsh(command: String, ask: Boolean): Boolean {
        if (busy) return false
        val server = settings.activeSsh
        val problem = if (server == null) tr("설정에서 SSH를 켜고 서버를 등록하세요.", "Turn on SSH and register a server in Settings.") else Ssh.problem(command)
        if (server == null || problem != null) {
            alert = Alert(problem.orEmpty(), if (server == null) AlertAction.SETTINGS else AlertAction.NONE)
            return false
        }
        val sessionId = current.id
        val message = ssh.placeholder(command)
        chats.append(sessionId, message)
        sshSessionId = sessionId
        job = viewModelScope.launch {
            val done = try {
                ssh.run(sessionId, message.id, server, command)
            } finally {
                sshSessionId = null
                chats.persist(sessionId)
            }
            // 그사이 다른 대화로 옮겼으면 보내지 않는다. 결과는 대화에 남아 있어 나중에 보낼 수 있다.
            if (done && ask && current.id == sessionId) sendSshResult(message.id)
        }
        return true
    }

    /** 실행 결과를 사용자 메시지로 바꿔 AI에게 보낸다. 막히면 결과는 그대로 남는다. */
    fun sendSshResult(messageId: String) {
        val session = current
        val result = session.messages.lastOrNull()?.takeIf { it.id == messageId && it.role == Role.NOTICE } ?: return
        if (busy) return
        val messages = session.messages.dropLast(1) + result.copy(role = Role.USER)
        val route = routeFor(messages)
        val plan = check.plan(messages, route) ?: return
        chats.moveToFront(session.copy(messages = session.messages.dropLast(1)))
        chats.append(session.id, messages.last())
        generate(session.id, route, plan)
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
