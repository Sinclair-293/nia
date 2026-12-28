package com.nodus.app.state

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.data.AppSettings
import com.nodus.app.data.CatalogStore
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.ModelInfo
import com.nodus.app.logic.DataPolicy
import com.nodus.app.logic.MAX_FALLBACKS
import com.nodus.app.logic.NoRetentionModels
import com.nodus.app.logic.SearchMode
import com.nodus.app.logic.WebSearch
import com.nodus.app.logic.find
import com.nodus.app.logic.info
import com.nodus.app.logic.infos
import com.nodus.app.logic.isEndpointModel
import com.nodus.app.logic.of
import com.nodus.app.logic.freeFallbacks
import com.nodus.app.logic.isFree
import com.nodus.app.logic.policy
import com.nodus.app.logic.sameModel
import com.nodus.app.logic.searchMode
import com.nodus.app.logic.withRetention
import com.nodus.app.net.Direct
import com.nodus.app.net.OpenRouterClient
import com.nodus.app.net.Provider
import com.nodus.app.net.Registered
import com.nodus.app.plural
import com.nodus.app.tr
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

private const val MODELS_MAX_AGE_MS = 12 * 60 * 60 * 1000L

/** OpenRouter의 모델 목록과, 그 목록과 등록된 키로 어디에 요청할지 정하는 규칙. */
class ModelCatalog(
    private val scope: CoroutineScope,
    private val store: CatalogStore,
    private val client: OpenRouterClient,
    private val config: SettingsState,
    private val toast: (String) -> Unit,
) {
    /** 모든 OpenRouter 모델. 목록에서 뺀 모델도 있어야 골라 둔 모델이 무엇인지 알 수 있다. */
    var models by mutableStateOf<List<ModelInfo>>(emptyList())
        private set

    /** 화면에 보여 주고 무료 자동 전환이 고를 OpenRouter 모델 */
    val listed by derivedStateOf { models.filter(::conversational) }

    /** 화면에서 고를 수 있는 모든 모델. 직접 등록한 AI 서버의 모델이 먼저 온다. */
    val choices by derivedStateOf { config.settings.endpoints.flatMap { it.infos() } + listed }
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** 지금 목록을 서버에서 받은 시각(밀리초). 모르면 0이다. */
    var updatedAt by mutableLongStateOf(0L)
        private set

    /** 서버의 목록이 도착하기 전까지 마지막으로 저장한 목록을 쓴다. */
    fun loadSaved() {
        scope.launch {
            val cached = store.load()
            val savedAt = store.savedAt()
            if (models.isEmpty()) {
                models = cached
                updatedAt = savedAt
            }
        }
    }

    /** @param manual 사용자가 직접 눌렀으면 결과를 알려 준다. */
    fun refresh(manual: Boolean = false) {
        if (loading) return
        loading = true
        scope.launch {
            try {
                val retention = async { noRetentionModels() }
                // 보관 정책은 받을 때까지, 받지 못하면 그 뒤에도 전에 알던 값을 쓴다.
                val received = client.models()
                val known = models.associateBy { it.id }
                val loaded = received.map { model ->
                    known[model.id]?.let { model.copy(noRetention = it.noRetention, safetyRetention = it.safetyRetention) } ?: model
                }
                val shown = loaded.filter(::conversational)
                val added = shown.count { it.id !in known }
                models = loaded
                if (manual) toast(tr(
                    "모델 ${shown.size}개",
                    plural(shown.size, "model"),
                ) + if (known.isEmpty()) "" else tr(" · 새로 추가 ${added}개", " · $added new"))
                error = null
                updatedAt = System.currentTimeMillis()
                retention.await()?.let { models = loaded.withRetention(it) }
                store.save(models)
            } catch (e: IOException) {
                error = describeError(e)
            } finally {
                loading = false
            }
        }
    }

    /** 화면 표시에만 쓰므로 받지 못해도 오류로 다루지 않는다. */
    private suspend fun noRetentionModels(): NoRetentionModels? = try {
        client.noRetentionModels()
    } catch (_: IOException) {
        null
    }

    /** 오프라인이라 받지 못했거나 오래된 목록이면 다시 받는다. */
    fun refreshIfStale() {
        if (error != null || System.currentTimeMillis() - updatedAt > MODELS_MAX_AGE_MS) refresh()
    }

    private fun conversational(model: ModelInfo) = model.chat && !model.special

    /** 등록한 AI 서버의 모델이면 목록에 없어도 돌려준다. */
    fun find(slug: String): ModelInfo? = if (isEndpointModel(slug)) config.settings.endpoints.info(slug) else models.find(slug)

    /** 검색할지를 모델에게 맡길 수 있는 요청인지. 도구를 모르는 모델이 하나라도 섞이면 질문마다 검색하는 방식을 쓴다. */
    fun canSearchByTool(models: List<String>): Boolean = models.all { !it.trim().endsWith(":online") && find(it)?.tools == true }

    /** 질문이 아닌 것을 보낼 때 쓸 설정. 앱이 대신 검색하지 않고, 모델이 스스로 검색할 수 있으면 맡긴다. 질문이면 그대로다. */
    fun searchSettings(settings: AppSettings, messages: List<ChatMessage>, models: List<String>, more: Boolean = false): AppSettings {
        if (settings.searchMode == SearchMode.OFF || WebSearch.asked(messages, more)) return settings
        val byTool = directProvider(models.first(), settings) == null && canSearchByTool(models)
        return settings.copy(webSearch = (if (byTool) SearchMode.AUTO else SearchMode.OFF).name)
    }

    /** 병렬 작업의 조각을 맡았을 때 스스로 웹을 검색하고 문서를 읽을 수 있는 모델인지 */
    fun reachesWeb(model: String): Boolean = directProvider(model) == null && canSearchByTool(listOf(model))

    /** OpenRouter를 거치지 않고 직접 연결할 곳: 키를 등록한 제공사나 사용자가 등록한 AI 서버. 아니면 null이다. */
    fun directProvider(model: String, settings: AppSettings = config.settings): Direct? =
        if (isEndpointModel(model)) settings.endpoints.of(model)?.let(::Registered)
        else Provider.of(model, find(model)?.restricted == true)?.takeIf { it.key(settings).isNotEmpty() }

    /** 목록에서 고를 수 있는 모델인지. 승인이 필요한 모델은 그 제공사의 키가 있어야 한다. */
    fun usable(model: ModelInfo): Boolean = model.chat && (!model.restricted || directProvider(model.id) != null)

    /** 등록을 지운 AI 서버의 모델인지. 다른 곳으로 보내면 안 된다. */
    fun isGone(model: String): Boolean = isEndpointModel(model) && directProvider(model) == null

    /** 지금 모델을 쓰는 데 필요한 키가 없는지. */
    val keyMissing: Boolean get() = config.settings.let { it.apiKey.isBlank() && directProvider(it.primaryModel) == null }

    /** 설정이 '보관 안 함'인데 그런 제공사가 없는 모델인지. 직접 연결하는 모델에는 이 설정이 적용되지 않는다. */
    fun againstPolicy(model: String): Boolean = config.settings.policy == DataPolicy.NO_RETENTION &&
        find(model)?.noRetention == false && directProvider(model) == null

    /** 이 모델에 보낼 키가 있는지 */
    fun hasKey(model: String): Boolean = directProvider(model) != null || !isEndpointModel(model) && config.settings.apiKey.isNotBlank()

    /** 병렬 작업에 이 모델을 쓸 수 없는 이유 */
    fun partProblem(model: String): String? = when {
        model.isBlank() -> tr("모델을 선택하세요.", "Choose a model.")
        isGone(model) -> reviewProblem(model)
        !hasKey(model) -> tr("이 모델을 쓸 키가 없습니다 · 설정에서 등록", "No key for this model · register one in Settings")
        else -> reviewProblem(model)
    }

    /** 이 모델에 검토를 맡길 수 없는 이유. 목록을 아직 받지 못했으면 막지 않는다. */
    fun reviewProblem(model: String): String? {
        if (isGone(model)) return tr("등록을 지운 AI 서버의 모델 · 설정에서 변경", "Model of a removed AI server · change it in Settings")
        if (models.isEmpty() || directProvider(model) != null) return null
        val info = find(model) ?: return tr("목록에 없는 모델 · 설정에서 변경", "Model not in the list · change it in Settings")
        return when {
            !usable(info) -> tr("사용할 수 없는 모델 · 설정에서 변경", "Model not available · change it in Settings")
            againstPolicy(model) -> tr("대화를 보관하는 모델 · 설정에서 변경", "Model keeps chats · change it in Settings")
            else -> null
        }
    }

    fun readsImages(model: String): Boolean = find(model)?.vision ?: true

    /**
     * 주력 모델과, 자동 전환이 켜져 있고 실제로 존재하는 예비 모델.
     * 제공사에 직접 보내던 대화가 다른 회사로 넘어가지 않도록, 그때는 같은 제공사에 직접 연결하는 예비 모델만 쓴다.
     * 무료 모델을 골랐으면 요금이 나오지 않게 무료 예비 모델만 쓰고, 모자라면 목록에서 채운다.
     * @param images 대화에 이미지가 있는지
     */
    fun route(images: Boolean = false, settings: AppSettings = config.settings): List<String> {
        val primary = settings.primaryModel.trim()
        val direct = directProvider(primary, settings)
        val fallback = settings.fallbackModel.trim().takeIf {
            settings.autoFallback && it.isNotEmpty() && it != primary && !isGone(it) && (models.isEmpty() || find(it)?.chat == true) && !againstPolicy(it) &&
                (direct == null || directProvider(it, settings) == direct) &&
                // 제공사에 직접 연결하는 모델은 웹 검색을 할 수 없다.
                (if (directProvider(it, settings) != null) settings.searchMode == SearchMode.OFF else settings.apiKey.isNotBlank())
        }
        if (direct != null || !settings.autoFallback || find(primary)?.isFree != true) return listOfNotNull(primary, fallback)
        val chosen = fallback?.takeIf { find(it)?.isFree == true && (!images || readsImages(it)) }
        val others = freeFallbacks(listed, primary, images).map { it.id }.filterNot(::againstPolicy)
        return listOf(primary) + (listOfNotNull(chosen) + others).distinct().take(MAX_FALLBACKS)
    }

    /** 응답에 적힌 이름은 주소로 쓸 수 없는 별칭일 수 있어 목록에서 찾는다. 없으면 주력 모델이다. */
    fun slugOf(served: String): String {
        val primary = config.settings.primaryModel.trim()
        if (sameModel(served, primary)) return primary
        return find(served)?.id ?: models.firstOrNull { it.chat && sameModel(served, it.id) }?.id ?: primary
    }
}
