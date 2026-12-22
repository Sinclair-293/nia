package com.nodus.app.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.google.gson.Gson
import com.nodus.app.tr

/** 암호화해서 저장하는 값 */
private data class Secrets(
    val apiKey: String = "",
    val githubToken: String = "",
    val anthropicKey: String = "",
    val openAiKey: String = "",
)

/** 설정, 메모리, 사용량을 앱 전용 SharedPreferences에 JSON으로 저장한다. API 키와 토큰은 암호화해 다른 파일에 둔다. */
class PrefsStore(context: Context, private val box: SecretBox = SecretBox.device()) {
    private val prefs = context.getSharedPreferences("nodus", Context.MODE_PRIVATE)
    private val vault = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)
    private val gson = Gson()

    /** 지금 저장돼 있는 값. 설정을 바꿀 때마다 다시 암호화하지 않으려고 기억한다. */
    private var stored = Secrets()
    private var problem: (() -> String)? = null

    /** 키를 저장하거나 열지 못했으면 사용자에게 보여 줄 말. 한 번만 돌려준다. */
    fun takeProblem(): String? = problem?.invoke().also { problem = null }

    var settings: AppSettings
        get() {
            val saved = read("settings", AppSettings())
            val secrets = saved.secrets()
            if (secrets != Secrets()) {
                // 1.11.2까지는 키를 평문으로 저장했다. 암호화한 값이 저장된 뒤에만 평문을 지운다.
                // 실패하면 stored를 빈 채로 두어, 다음에 설정을 저장할 때 다시 시도하고 그래도 안 되면 알린다.
                if (seal(secrets)) {
                    stored = secrets
                    prefs.edit(commit = true) { putString("settings", gson.toJson(saved.with(Secrets()))) }
                }
                return saved
            }
            stored = unseal()
            return saved.with(stored)
        }
        set(value) {
            val secrets = value.secrets()
            if (secrets != stored) {
                stored = secrets
                // 평문으로 대신 저장하지 않는다. 지금 값은 앱이 켜져 있는 동안만 쓴다.
                if (!seal(secrets)) {
                    vault.edit(commit = true) { clear() }
                    problem = {
                        tr(
                            "기기의 보안 저장소를 쓸 수 없어 키를 저장하지 못했습니다. 앱을 다시 열면 키를 다시 입력해야 합니다.",
                            "The device's secure storage is not available, so your keys were not saved. You will need to enter them again the next time you open the app.",
                        )
                    }
                }
            }
            write("settings", value.with(Secrets()))
        }

    private fun AppSettings.secrets() = Secrets(apiKey, githubToken, anthropicKey, openAiKey)

    private fun AppSettings.with(secrets: Secrets) = copy(
        apiKey = secrets.apiKey,
        githubToken = secrets.githubToken,
        anthropicKey = secrets.anthropicKey,
        openAiKey = secrets.openAiKey,
    )

    /** 다시 열어 확인한 뒤에만 저장한다. */
    private fun seal(secrets: Secrets): Boolean {
        if (secrets == Secrets()) return vault.edit().clear().commit()
        val text = gson.toJson(secrets)
        return try {
            val sealed = box.seal(text)
            check(box.open(sealed) == text)
            vault.edit().putString("secrets", sealed).commit()
        } catch (e: Exception) {
            Log.e("PrefsStore", "키를 암호화하지 못함", e)
            false
        }
    }

    private fun unseal(): Secrets {
        val sealed = vault.getString("secrets", null) ?: return Secrets()
        return try {
            gson.fromJson(box.open(sealed), Secrets::class.java)
        } catch (e: Exception) {
            // 일시적인 오류일 수 있으므로 저장된 값은 새 키를 입력할 때까지 지우지 않는다.
            Log.e("PrefsStore", "저장된 키를 열지 못함", e)
            problem = {
                tr(
                    "저장된 키를 열 수 없습니다. 앱을 다시 열어도 같으면 설정에서 API 키와 GitHub 토큰을 다시 입력하세요.",
                    "The saved keys could not be opened. If this still happens after reopening the app, enter your API keys and GitHub token again in Settings.",
                )
            }
            Secrets()
        }
    }

    var personalization: Personalization
        get() = read("personalization", Personalization())
        set(value) = write("personalization", value)

    var usage: UsageRecord
        get() = read("usage", UsageRecord())
        set(value) = write("usage", value)

    var unsettled: UnsettledCosts
        get() = read("unsettled", UnsettledCosts())
        set(value) = write("unsettled", value)

    var calibration: TokenCalibration
        get() = read("calibration", TokenCalibration())
        set(value) = write("calibration", value)

    private inline fun <reified T : Any> read(key: String, default: T): T {
        val json = prefs.getString(key, null) ?: return default
        return runCatching { gson.fromJson(json, T::class.java) }.getOrNull() ?: default
    }

    private fun write(key: String, value: Any) = prefs.edit { putString(key, gson.toJson(value)) }
}
