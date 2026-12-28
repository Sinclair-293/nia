package com.nodus.app.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.data.Attachment
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.Goal
import com.nodus.app.data.Parallel
import com.nodus.app.data.Piece
import com.nodus.app.data.SshServer

/**
 * 실행하기 전에 사용자에게 보여 주는 계획. 확인하기 전에는 조각을 하나도 보내지 않는다.
 * @property question 아직 보내지 않은 질문. 실패한 조각을 다시 실행하는 것이면 null이다.
 * @property messageId 다시 실행할 답변의 ID
 * @property indexes 실행할 조각이 그 답변에서 몇 번째인지(0부터)
 * @property typed 판단하기 전에 입력창에 있던 글과 첨부
 * @param merger 결과를 합칠 모델
 * @property judged 판단에 든 비용과 시간
 * @property server 조각이 명령을 스스로 실행할 서버. 자동 실행이 꺼져 있으면 null이다.
 * @property goals Planner가 이끄는 작업이면 그 목표
 */
class ParallelDraft(
    val sessionId: String,
    val reason: String,
    pieces: List<Piece>,
    val indexes: List<Int> = pieces.indices.toList(),
    val question: ChatMessage? = null,
    val messageId: String? = null,
    val typed: Pair<String, List<Attachment>> = "" to emptyList(),
    val judged: Parallel = Parallel(),
    val server: SshServer? = null,
    val goals: List<Goal> = emptyList(),
    merger: String,
) {
    /** 결과를 보며 이어서 계획하는 작업인지. 다시 시작할 조각이 없어도 다음 계획부터 이어 갈 수 있다. */
    val planned: Boolean get() = goals.isNotEmpty()

    /** 결과를 합칠 모델. 미리보기에서 바꿀 수 있다. */
    var merger by mutableStateOf(merger)

    /** 미리보기에서 조각마다 모델을 바꿀 수 있다. */
    val pieces = mutableStateListOf<Piece>().apply { addAll(pieces) }

    /** 나갈 수 있는 호출의 최대 개수. 합치기와, 합친 글이 원본과 다를 때 한 번 고치는 호출까지 센다. 조각이 명령을 실행하면 그만큼 더 나간다. */
    val calls: Int get() = pieces.size + 2
}
