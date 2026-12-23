package com.nodus.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** 화면의 언어. 한국어면 답변도 한국어로 받는다. label은 다른 언어를 쓰는 동안에도 알아볼 수 있게 그 언어로 적는다. */
enum class AppLanguage(private val ownName: String?) {
    AUTO(null),
    KO("한국어"),
    EN("English");

    val label: String get() = ownName ?: tr("시스템 설정", "System default")

    companion object {
        fun of(name: String): AppLanguage = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

/** 지금 쓰는 언어. 바꾸면 화면이 바로 다시 그려진다. */
object Language {
    var english by mutableStateOf(false)
        private set

    /** 시스템 설정을 따를 때는 기기가 한국어면 한국어, 그 외에는 영어를 쓴다. */
    fun use(choice: AppLanguage, device: Locale = Locale.getDefault()) {
        english = when (choice) {
            AppLanguage.AUTO -> device.language != Locale.KOREAN.language
            AppLanguage.KO -> false
            AppLanguage.EN -> true
        }
    }
}

/**
 * 지금 언어에 맞는 글. 부를 때마다 언어를 확인하므로 결과를 상수나 저장 파일의 비교 기준으로 쓰면 안 된다.
 * 두 언어를 나란히 적어 한쪽만 고치는 실수를 막는다.
 */
fun tr(korean: String, english: String): String = if (Language.english) english else korean

/** 영어의 단수와 복수. 1이면 "1 line", 그 외에는 "2 lines" */
fun plural(count: Int, word: String): String = if (count == 1) "1 $word" else "$count ${word}s"
