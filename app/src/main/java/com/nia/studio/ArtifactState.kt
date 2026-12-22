package com.nia.studio

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.nia.studio.logic.EditHistory
import com.nia.studio.logic.EditSnapshot
import com.nia.studio.logic.RepoLink
import com.nia.studio.logic.Segment
import com.nia.studio.logic.insert

/** 열려 있는 코드 하나. 보기, 미리보기, 콘솔, 복사, 저장이 모두 여기의 code를 쓴다. */
class ArtifactState(val source: Segment.Code, link: RepoLink? = null) {
    /** 연결된 저장소 파일. 푸시하면 새 버전으로 바뀐다. */
    var link by mutableStateOf(link)
        private set
    val fromRepo = link != null
    private var baseline by mutableStateOf(source.code)

    val language get() = source.language
    val code get() = field.text
    val title get() = link?.name ?: source.language.ifEmpty { "text" }

    /** 처음 연 뒤 또는 마지막으로 푸시한 뒤 바뀌었는지. */
    val modified get() = code != baseline

    /** 창을 닫을 때 버리면 안 되는 상태인지. */
    val worthKeeping get() = code != source.code || link != null && !fromRepo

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

    fun markPushed(code: String, link: RepoLink) {
        baseline = code
        this.link = link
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
