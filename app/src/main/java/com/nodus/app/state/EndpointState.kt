package com.nodus.app.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.data.Endpoint
import com.nodus.app.data.EndpointModel
import com.nodus.app.logic.EndpointRules
import com.nodus.app.net.ApiException
import com.nodus.app.net.EndpointClient
import com.nodus.app.net.NoModelList
import com.nodus.app.net.Registered
import com.nodus.app.plural
import com.nodus.app.tr
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

/** OpenRouter 말고 직접 등록한 AI 서버들. 연결해 모델 목록을 받아 본 뒤에 저장한다. */
class EndpointState(
    private val scope: CoroutineScope,
    private val config: SettingsState,
    private val toast: (String) -> Unit,
) {
    private val client = EndpointClient()

    var checking by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun clearError() {
        error = null
    }

    /**
     * @param editing 고치는 서버의 이름. 새로 등록하면 null이다.
     * @param key 고칠 때 비워 두면 저장된 키를 그대로 쓴다. 다른 서버의 주소로 바꿨으면 그 키를 보내지 않는다.
     * @param typed 쉼표나 줄바꿈으로 나눈 모델 이름
     */
    fun save(editing: String?, name: String, address: String, key: String, free: Boolean, typed: String, onSaved: () -> Unit) {
        if (checking) return
        val old = config.settings.endpoints.firstOrNull { it.name == editing }
        val id = editing ?: name.trim()
        error = if (editing == null) EndpointRules.nameProblem(id, config.settings.endpoints.map { it.name }) else null
        if (error != null) return
        val url = EndpointRules.normalize(address)
        if (url == null) {
            error = tr("주소를 읽을 수 없습니다. 예: https://example.com/v1, 192.168.0.2:11434", "The address could not be read. Examples: https://example.com/v1, 192.168.0.2:11434")
            return
        }
        val kept = old?.key?.takeIf { place(old.url) == place(url) }.orEmpty()
        val names = typed.split(',', '\n').map { it.trim().removePrefix("@$id/") }.filter { it.isNotEmpty() }.distinct()
        val draft = Endpoint(id, url, key.trim().ifEmpty { kept }, free, typed = names)
        checking = true
        scope.launch {
            try {
                val models = try {
                    client.models(draft)
                } catch (e: IOException) {
                    // 목록을 주지 않는 서버도 있다. 이름을 직접 적었으면 그것만으로 쓴다.
                    if (names.isEmpty() || !listMissing(e)) throw e
                    emptyList()
                }
                if (models.isEmpty() && names.isEmpty()) {
                    error = tr(
                        "연결됐지만 채팅에 쓸 모델이 목록에 없습니다. 서버에 모델을 받아 두거나, 모델 이름을 직접 적으세요.",
                        "Connected, but the list has no chat models. Download a model on the server, or type a model name.",
                    )
                    return@launch
                }
                val saved = draft.copy(models = models)
                config.update { s ->
                    val others = s.endpoints
                    s.copy(endpoints = if (others.any { it.name == id }) others.map { if (it.name == id) saved else it } else others + saved)
                }
                toast(if (models.isEmpty()) tr("@$id 저장 · 목록은 받지 못함", "@$id saved · no model list") else tr("@$id 저장 · 모델 ${models.size}개", "@$id saved · ${plural(models.size, "model")}"))
                onSaved()
            } catch (e: IOException) {
                error = failure(e, draft, names.isEmpty())
            } finally {
                checking = false
            }
        }
    }

    /** 서버에 새로 받은 모델이 보이게 목록을 다시 받는다. 받지 못한 서버는 전의 목록을 그대로 둔다. */
    fun refresh(only: String? = null, quiet: Boolean = false) {
        val targets = config.settings.endpoints.filter { only == null || it.name == only }
        if (checking || targets.isEmpty()) return
        checking = true
        scope.launch {
            try {
                val results = targets.map { target ->
                    async {
                        target to try {
                            client.models(target)
                        } catch (_: IOException) {
                            null
                        }
                    }
                }.awaitAll()
                val received: Map<String, List<EndpointModel>> = results.mapNotNull { (target, models) -> models?.let { target.name to it } }.toMap()
                config.update { s -> s.copy(endpoints = s.endpoints.map { e -> received[e.name]?.let { e.copy(models = it) } ?: e }) }
                val failed = results.filter { it.second == null }.joinToString { "@${it.first.name}" }
                if (failed.isNotEmpty()) toast(tr("모델 목록을 받지 못함: $failed", "Could not get the model list: $failed"))
                else if (!quiet) toast(tr("모델 ${received.values.sumOf { it.size }}개", plural(received.values.sumOf { it.size }, "model")))
            } finally {
                checking = false
            }
        }
    }

    fun setFree(name: String, free: Boolean) = config.update { s ->
        s.copy(endpoints = s.endpoints.map { if (it.name == name) it.copy(free = free) else it })
    }

    /** 연결과 키에는 문제가 없고 모델 목록만 주지 않는지 */
    private fun listMissing(e: IOException) = e is NoModelList || e is ApiException && e.code in setOf(400, 404, 405, 501) && !badKey(e)

    /** Google은 틀린 키를 401이 아닌 400으로 알린다. */
    private fun badKey(e: ApiException) = e.code == 401 || e.code == 400 && Regex("api.?key", RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty())

    private fun failure(e: IOException, draft: Endpoint, canType: Boolean): String = when {
        e is ApiException && badKey(e) -> if (draft.key.isEmpty()) tr("이 서버는 키가 필요합니다.", "This server needs a key.")
        else tr("유효하지 않은 키입니다. (${e.message})", "The key is not valid. (${e.message})")
        listMissing(e) && canType -> tr(
            "이 주소에서 모델 목록을 받지 못했습니다. 주소가 맞으면 쓸 모델 이름을 직접 적어 저장하세요. (${e.message})",
            "No model list at this address. If the address is right, type the model names you want and save. (${e.message})",
        )
        else -> describeError(e, Registered(draft))
    }

    /** 같은 서버인지 비교할 값. 키는 이곳에만 보낸다. */
    private fun place(url: String) = url.substringBefore("://") + "://" + url.substringAfter("://").substringBefore('/')

    fun remove(name: String) = config.update { s -> s.copy(endpoints = s.endpoints.filterNot { it.name == name }) }
}
