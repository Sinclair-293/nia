package com.nodus.app.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.Alert
import com.nodus.app.AlertAction
import com.nodus.app.data.AppSettings
import com.nodus.app.data.Personalization
import com.nodus.app.data.PrefsStore

/** 설정과 개인 맞춤. 바꾸는 즉시 저장한다. */
class SettingsState(private val prefs: PrefsStore, private val alert: (Alert) -> Unit) {
    var settings by mutableStateOf(prefs.settings)
        private set
    var personalization by mutableStateOf(prefs.personalization)
        private set

    /** 저장된 키를 열거나 저장하지 못했으면 알린다. */
    fun reportProblem(action: AlertAction = AlertAction.NONE) {
        prefs.takeProblem()?.let { alert(Alert(it, action)) }
    }

    fun update(change: (AppSettings) -> AppSettings) {
        settings = change(settings)
        prefs.settings = settings
        reportProblem()
    }

    fun updatePersonalization(change: (Personalization) -> Personalization) {
        personalization = change(personalization)
        prefs.personalization = personalization
    }

    /** 백업의 개인 맞춤을 더한다. 이미 있는 내용은 바꾸지 않는다. */
    fun merge(incoming: Personalization) = updatePersonalization { mine ->
        val known = mine.memories.map { it.text }.toSet()
        mine.copy(
            memories = mine.memories + incoming.memories.filter { it.text !in known },
            preferences = mine.preferences.ifBlank { incoming.preferences },
            formatChips = mine.formatChips.ifEmpty { incoming.formatChips },
            customFormat = mine.customFormat.ifBlank { incoming.customFormat },
        )
    }
}
