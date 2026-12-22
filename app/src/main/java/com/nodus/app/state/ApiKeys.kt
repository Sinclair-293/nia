package com.nodus.app.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.Alert
import com.nodus.app.net.ApiException
import com.nodus.app.net.DirectClient
import com.nodus.app.net.OpenRouterClient
import com.nodus.app.net.Provider
import com.nodus.app.tr
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** API 키를 서버에 물어 확인한 뒤 등록한다. */
class ApiKeys(
    private val scope: CoroutineScope,
    private val config: SettingsState,
    private val spending: Spending,
    private val client: OpenRouterClient,
    private val alert: (Alert) -> Unit,
) {
    private val directClient = DirectClient()

    var checking by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** 키를 확인하고 있는 제공사 */
    var checkingProvider by mutableStateOf<Provider?>(null)
        private set
    var providerError by mutableStateOf<Pair<Provider, String>?>(null)
        private set

    fun clearError() {
        error = null
    }

    fun clearProviderError() {
        providerError = null
    }

    /** @param onSaved 확인과 저장을 마쳤을 때 부른다. 이미 등록된 키를 다시 입력했을 때도 마찬가지다. */
    fun save(input: String, onSaved: () -> Unit) {
        val key = input.trim()
        if (key.isEmpty() || checking) return
        checking = true
        error = null
        scope.launch {
            try {
                client.checkKey(key)
                config.update { it.copy(apiKey = key) }
                spending.switchAccount()
                onSaved()
            } catch (e: IOException) {
                error = failure(e, null)
            } finally {
                checking = false
            }
        }
    }

    fun remove() {
        config.update { it.copy(apiKey = "") }
        spending.refreshBalance()
    }

    /** 제공사에 모델 목록을 물어 키를 확인한 뒤 저장한다. */
    fun saveProvider(provider: Provider, input: String, onSaved: () -> Unit) {
        val key = input.trim()
        if (key.isEmpty() || checkingProvider != null) return
        checkingProvider = provider
        providerError = null
        scope.launch {
            try {
                // 모델 목록을 볼 권한만 없는 키(403)일 수 있어, 그때는 저장하고 확인하지 못했다고 알린다.
                val models = try {
                    directClient.models(provider, key)
                } catch (e: ApiException) {
                    if (e.code == 403) null else throw e
                }
                config.update { provider.withKey(it, key) }
                val limited = models?.filter(provider::isLimited)
                val note = when {
                    limited == null -> tr(
                        "이 키로는 모델 목록을 볼 수 없어 승인된 모델을 확인하지 못했습니다.",
                        "This key cannot list models, so approved models could not be checked.",
                    )
                    limited.isEmpty() -> tr(
                        "이 키의 모델 목록에 승인이 필요한 모델이 없습니다. 제공사의 승인 여부를 확인하세요.",
                        "This key's model list has no models that require approval. Check with the provider whether you have been approved.",
                    )
                    else -> tr("사용할 수 있는 모델: ${limited.joinToString(", ")}", "Available models: ${limited.joinToString(", ")}")
                }
                alert(Alert(tr("${provider.label} API 키를 등록했습니다.\n\n$note", "${provider.label} API key registered.\n\n$note"), isError = false))
                onSaved()
            } catch (e: IOException) {
                providerError = provider to failure(e, provider)
            } finally {
                checkingProvider = null
            }
        }
    }

    fun removeProvider(provider: Provider) = config.update { provider.withKey(it, "") }

    private fun failure(e: IOException, provider: Provider?) =
        if (e is ApiException && e.code == 401) tr("유효하지 않은 키입니다.", "The key is not valid.") else tr(
            "키를 확인하지 못했습니다. ${describeError(e, provider)}",
            "Could not check the key. ${describeError(e, provider)}",
        )
}
