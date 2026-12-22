package com.nia.studio

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.nia.studio.logic.EditHistory
import com.nia.studio.logic.EditSnapshot
import com.nia.studio.logic.Segment
import com.nia.studio.logic.insert

/** 열려 있는 코드 하나. 보기, 미리보기, 콘솔, 복사, 저장이 모두 여기의 code를 쓴다. */
class ArtifactState(val source: Segment.Code) {
    val language get() = source.language
    val code get() = field.text
    val modified get() = code != source.code

    var field by mutableStateOf(TextFieldValue(source.code))
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    private val history = EditHistory(field.snapshot())

    fun onInput(value: TextFieldValue) {
        field = value
        history.record(value.snapshot(), SystemClock.uptimeMillis())
        refresh()
    }

    fun insert(text: String) {
        val next = field.snapshot().insert(text)
        history.record(next, SystemClock.uptimeMillis(), typing = false)
        show(next)
    }

    fun undo() {
        history.undo()?.let(::show)
    }

    fun redo() {
        history.redo()?.let(::show)
    }

    private fun show(snapshot: EditSnapshot) {
        field = TextFieldValue(snapshot.text, TextRange(snapshot.start, snapshot.end))
        refresh()
    }

    private fun refresh() {
        canUndo = history.canUndo
        canRedo = history.canRedo
    }

    private fun TextFieldValue.snapshot() = EditSnapshot(text, selection.start, selection.end)
}
