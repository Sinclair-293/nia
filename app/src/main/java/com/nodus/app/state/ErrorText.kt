package com.nodus.app.state

import com.nodus.app.net.ApiException
import com.nodus.app.net.Provider
import java.io.IOException

/**
 * 통신 오류를 사용자가 할 일이 드러나는 말로 바꾼다.
 * @param direct OpenRouter를 거치지 않고 직접 연결한 제공사
 */
internal fun describeError(e: IOException, direct: Provider? = null): String {
    if (e !is ApiException) return "네트워크 오류: ${e.message ?: e.javaClass.simpleName}"
    val tooLong = e.code in setOf(400, 413) && Regex("context|too long|too large", RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty())
    if (tooLong) return "모델의 컨텍스트 한도를 초과했습니다. 새 대화를 시작하거나 컨텍스트가 더 큰 모델을 선택하세요. (${e.message})"
    // 데이터 보호 조건에 맞는 제공사가 없어도, 지금 제공하는 곳이 없어도 같은 404가 온다.
    if (e.code == 404 && direct == null && Regex("no endpoints|data policy|guardrail", RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty())) {
        return "이 모델을 지금 제공하는 곳이 없거나, '대화 데이터 보호' 조건에 맞는 곳이 없습니다. 다른 모델을 고르거나 " +
            "앱 설정과 OpenRouter 계정의 개인정보 설정을 확인하세요. 대화는 모델 제공사에 전달되지 않았습니다. (${e.message})"
    }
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

private fun askApproval(provider: Provider) = "이 키의 조직이 ${provider.label}에서 이 모델의 사용을 승인받았는지 확인하세요."
