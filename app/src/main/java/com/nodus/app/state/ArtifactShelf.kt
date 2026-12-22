package com.nodus.app.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.data.ChatSession
import com.nodus.app.data.SavedArtifact
import com.nodus.app.logic.RepoFile
import com.nodus.app.logic.Segment
import com.nodus.app.logic.languageOf

private const val MAX_DRAFTS = 30

/** 열려 있는 코드와, 닫았지만 고친 내용이 남아 있는 코드. */
class ArtifactShelf {
    var open by mutableStateOf<ArtifactState?>(null)
        private set

    /** 고친 코드는 창을 닫아도 앱이 켜져 있는 동안 남는다. */
    private val edited = mutableMapOf<Segment.Code, ArtifactState>()

    /** 임시 대화에서 고친 코드. 파일에 저장하지 않고 대화를 벗어나면 버린다. */
    private val temporary = mutableMapOf<Segment.Code, ArtifactState>()

    /** 저장소에서 열어 고친 파일 */
    private val fromRepo = mutableMapOf<String, ArtifactState>()

    fun openCode(code: Segment.Code, session: ChatSession) {
        close() // 넓은 화면에서는 다른 코드를 편집하던 중에도 열 수 있다.
        open = if (session.temporary) {
            temporary[code] ?: ArtifactState(code, temporaryId = session.id)
        } else {
            edited[code] ?: ArtifactState(code)
        }
    }

    /** 아직 푸시하지 않은 수정본이 있으면 그것을 이어서 연다. 원격이 바뀌었다면 푸시할 때 충돌로 알려 준다. */
    fun openFile(file: RepoFile) {
        close()
        open = fromRepo[file.link.key] ?: newState(file)
    }

    fun replaceWithLatest(file: RepoFile) {
        fromRepo.remove(file.link.key)
        open = newState(file)
    }

    private fun newState(file: RepoFile) =
        ArtifactState(Segment.Code(languageOf(file.link.path), file.text, closed = true), file.link)

    fun close() {
        val state = open ?: return
        val link = state.link
        if (state.fromRepo && link != null) {
            if (state.shouldKeep) fromRepo[link.key] = state else fromRepo.remove(link.key)
        } else {
            val shelf = if (state.temporaryId != null) temporary else edited
            if (state.shouldKeep) shelf[state.source] = state else shelf.remove(state.source)
        }
        open = null
    }

    fun dropTemporary() {
        temporary.clear()
        if (open?.temporaryId != null) open = null
    }

    /** 앱이 종료돼도 남길 코드. 임시 대화의 코드는 빠진다. */
    fun saved(): List<SavedArtifact> =
        (edited.values + fromRepo.values + listOfNotNull(open)).distinct()
            .filter { it.shouldKeep && it.temporaryId == null }.takeLast(MAX_DRAFTS).map { it.saved() }

    fun restore(artifacts: List<SavedArtifact>) = artifacts.map(ArtifactState::restore).forEach { state ->
        val link = state.link
        if (state.fromRepo && link != null) fromRepo.putIfAbsent(link.key, state) else edited.putIfAbsent(state.source, state)
    }
}
