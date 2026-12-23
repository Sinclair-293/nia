package com.nodus.app.logic

import com.nodus.app.data.AppSettings
import com.nodus.app.data.ModelInfo
import com.nodus.app.tr

/** OpenRouter가 대화를 넘겨도 되는 제공사의 범위. 지키는지는 요청마다 OpenRouter가 확인한다. */
enum class DataPolicy(private val ko: String, private val en: String) {
    ANY("제한 없음", "No restriction"),
    NO_TRAINING("학습 차단", "No training"),
    NO_RETENTION("보관 안 함", "No retention");

    val label: String get() = tr(ko, en)

    companion object {
        fun of(name: String): DataPolicy = entries.firstOrNull { it.name == name } ?: NO_TRAINING
    }
}

val AppSettings.policy: DataPolicy get() = DataPolicy.of(dataPolicy)

/** 대화를 보관하지 않는 모델들. 악용 방지용으로만 보관하는 제공사뿐이면 값이 true다. */
typealias NoRetentionModels = Map<String, Boolean>

/** 별칭과 자동 선택은 실제로 어느 모델이 답할지 몰라 보관 여부도 모르는 것으로 둔다. */
fun List<ModelInfo>.withRetention(models: NoRetentionModels): List<ModelInfo> = map {
    if (it.id.startsWith("~") || it.id.startsWith("openrouter/")) it
    else it.copy(noRetention = it.id in models, safetyRetention = models[it.id] == true)
}
