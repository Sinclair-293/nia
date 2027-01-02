package com.nodus.app.state

import com.nodus.app.net.ApiException
import com.nodus.app.net.Direct
import com.nodus.app.net.Provider
import com.nodus.app.net.Registered
import com.nodus.app.tr
import java.io.IOException

/**
 * 통신 오류를 사용자가 할 일이 드러나는 말로 바꾼다.
 * @param direct OpenRouter를 거치지 않고 직접 연결한 곳
 */
internal fun describeError(e: IOException, direct: Direct? = null): String {
    if (e !is ApiException && direct is Registered) return unreached(e, direct)
    if (e !is ApiException) return tr("네트워크 오류: ${e.message ?: e.javaClass.simpleName}", "Network error: ${e.message ?: e.javaClass.simpleName}")
    val tooLong = e.code in setOf(400, 413) && Regex("context|too long|too large", RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty())
    if (tooLong) return tr(
        "모델의 컨텍스트 한도를 초과했습니다. 새 대화를 시작하거나 컨텍스트가 더 큰 모델을 선택하세요. (${e.message})",
        "The model's context limit was exceeded. Start a new chat or choose a model with a larger context. (${e.message})",
    )
    // 데이터 보호 조건에 맞는 제공사가 없어도, 지금 제공하는 곳이 없어도 같은 404가 온다.
    if (e.code == 404 && direct == null && Regex("no endpoints|data policy|guardrail", RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty())) {
        return tr(
            "이 모델을 지금 제공하는 곳이 없거나, '대화 데이터 보호' 조건에 맞는 곳이 없습니다. 다른 모델을 고르거나 ",
            "No provider is offering this model right now, or none meets your Chat data protection setting. Choose another model, or ",
        ) +
            tr(
                "앱 설정과 OpenRouter 계정의 개인정보 설정을 확인하세요. 대화는 모델 제공사에 전달되지 않았습니다. (${e.message})",
                "check the privacy settings in this app and in your OpenRouter account. Your chat was not passed to a model provider. (${e.message})",
            )
    }
    val hint = when (e.code) {
        401 -> if (direct == null) tr(
            "API 키를 확인하세요.",
            "Check your API key.",
        ) else tr("설정의 ${direct.label} API 키를 확인하세요.", "Check your ${direct.label} API key in Settings.")
        402 -> if (direct != null) tr("${direct.label} 계정의 크레딧을 확인하세요.", "Check the credit in your ${direct.label} account.")
        else if (e.limit == "openrouter_in_flight_budget") tr(
            "방금 보낸 요청들의 요금이 아직 정산되지 않아 거절됐습니다. 잠시 후 다시 시도하세요.",
            "Turned down because recent requests have not been billed yet. Try again in a moment.",
        )
        else if (e.limit == "openrouter_key_limit") tr(
            "API 키에 설정된 한도를 넘었습니다. OpenRouter 키 설정에서 한도를 늘리세요.",
            "Your API key's limit was exceeded. Raise it in the OpenRouter key settings.",
        )
        else tr(
            "크레딧이 부족합니다. 충전하거나 최대 응답 토큰을 줄이거나 더 저렴한 모델을 선택하세요. 무료 모델도 웹 검색은 유료이고, 잔액이 마이너스면 무료 모델도 막힐 수 있습니다.",
            "Not enough credit. Top up, lower the maximum response tokens, or choose a cheaper model. Web search costs money even with free models, and a negative balance can block free models too.",
        )
        403 -> if (direct is Registered) checkServer(direct) else (direct as? Provider)?.let(::askApproval) ?: tr("API 키의 권한과 한도를 확인하세요.", "Check your API key's permissions and limits.")
        404 -> if (direct is Registered) checkServer(direct) else (direct as? Provider)?.let(::askApproval) ?: tr("모델 이름을 확인하세요.", "Check the model name.")
        429 -> rateLimitHint(e.message.orEmpty(), direct)
        else -> ""
    }
    val code = if (e.code > 0) " ${e.code}" else ""
    return tr("오류$code: ${e.message} $hint", "Error$code: ${e.message} $hint").trim()
}

/** 429는 본인의 한도를 넘었을 때도, 모델을 제공하는 쪽이 혼잡할 때도 온다. */
private fun rateLimitHint(message: String, direct: Direct?): String = when {
    direct == null && Regex("upstream|provider returned", RegexOption.IGNORE_CASE).containsMatchIn(message) -> tr(
        "이 모델을 제공하는 쪽이 혼잡해 거절했습니다. OpenRouter 계정의 한도나 크레딧 문제가 아닙니다. 잠시 후 다시 시도하거나 다른 모델을 선택하세요.",
        "The model's provider is busy and turned this down. It is not your OpenRouter account's limit or credit. Try again in a moment or choose another model.",
    )
    direct == null && "per-day" in message -> tr(
        "무료 모델의 하루 요청 한도를 모두 썼습니다. 내일 다시 시도하거나 유료 모델을 선택하세요.",
        "You have used up the daily request limit for free models. Try again tomorrow or choose a paid model.",
    )
    else -> tr("요청 한도를 초과했습니다. 잠시 후 다시 시도하세요.", "Rate limit exceeded. Try again in a moment.")
}

private fun askApproval(provider: Provider) = tr(
    "이 키의 조직이 ${provider.label}에서 이 모델의 사용을 승인받았는지 확인하세요.",
    "Check that this key's organization has been approved by ${provider.label} to use this model.",
)

private fun checkServer(server: Registered) = tr(
    "설정의 'AI 서버'에서 ${server.label}의 주소와 키, 모델 이름을 확인하세요.",
    "Check the address, key, and model name of ${server.label} under AI servers in Settings.",
)

/** 내 PC에 연결하지 못하는 까닭은 대개 PC 쪽 설정이나 휴대폰의 네트워크다. */
private fun unreached(e: IOException, server: Registered): String {
    val reason = e.message ?: e.javaClass.simpleName
    if (server.endpoint.url.startsWith("https://")) return tr("${server.label} 연결 오류: $reason", "Could not connect to ${server.label}: $reason")
    return tr(
        "${server.label} 연결 오류: $reason\n서버가 켜져 있는지, 휴대폰이 같은 Wi-Fi나 Tailscale에 있는지, 서버가 다른 기기의 접속도 받게(0.0.0.0) 설정됐는지 확인하세요.",
        "Could not connect to ${server.label}: $reason\nCheck that the server is running, that your phone is on the same Wi-Fi or Tailscale, and that the server accepts other devices (0.0.0.0).",
    )
}
