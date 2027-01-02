package com.nodus.app.state

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.nodus.app.data.SavedArtifact
import com.nodus.app.logic.EditHistory
import com.nodus.app.logic.EditSnapshot
import com.nodus.app.logic.RepoLink
import com.nodus.app.logic.SSH_BLOCK
import com.nodus.app.logic.Segment
import com.nodus.app.logic.insert

/** 열려 있는 코드 하나. 보기, 미리보기, 복사, 저장이 모두 여기의 code를 쓴다. */
class ArtifactState(
    val source: Segment.Code,
    link: RepoLink? = null,
    /** 임시 대화에서 연 코드면 그 대화의 ID. 이런 코드는 파일에 저장하지 않는다. */
    val temporaryId: String? = null,
) {
    /** 연결된 저장소 파일. 푸시하면 새 버전으로 바뀐다. */
    var link by mutableStateOf(link)
        private set
    val fromRepo = link != null

    /** 고치거나 푸시해도 바뀌지 않는 이름. 미리보기가 저장한 데이터를 다른 코드의 것과 나누는 데 쓴다. */
    val storageKey: String = if (link != null) link.key else temporaryId.orEmpty() + source.code
    var baseline by mutableStateOf(source.code)
        private set

    val language get() = source.language

    /** SSH 명령인지. 병렬 작업의 답변에서 열 수 있으며, SSH가 잠기면 대화에서처럼 가려야 한다. */
    val isSsh get() = language == SSH_BLOCK
    val code get() = field.text
    val title get() = link?.name ?: source.language.ifEmpty { "text" }

    /** 처음 연 뒤 또는 마지막으로 푸시한 뒤 바뀌었는지. */
    val modified get() = code != baseline

    var field by mutableStateOf(TextFieldValue(source.code))
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    private var history = EditHistory(field.snapshot())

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

    /** 창을 닫을 때 버리면 안 되는 상태인지. */
    val shouldKeep get() = if (fromRepo) modified else code != source.code || link != null

    fun saved() = SavedArtifact(source.language, source.code, code, baseline, link, fromRepo)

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

    companion object {
        /** 앱이 종료되기 전에 저장한 상태로 되돌린다. 실행 취소 기록은 남지 않는다. */
        fun restore(saved: SavedArtifact): ArtifactState {
            val source = Segment.Code(saved.language, saved.source, closed = true)
            return ArtifactState(source, saved.link.takeIf { saved.fromRepo }).apply {
                link = saved.link
                baseline = saved.baseline
                field = TextFieldValue(saved.code)
                history = EditHistory(field.snapshot())
            }
        }
    }
}
