package com.nodus.app.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 지금 하고 있는 일. 답변, 압축, 판단, 명령을 통틀어 한 번에 하나만 하고, 중단 버튼은 그것을 멈춘다. */
class ActiveWork(private val scope: CoroutineScope) {
    private var job: Job? = null

    /** 잠겼거나 다른 대화로 옮겨서 미뤄 둔 자동 실행의 다음 단계 */
    class Held(val sessionId: String, val next: () -> Unit)

    var held by mutableStateOf<Held?>(null)

    /** 답변을 받고 있는 대화 */
    var streamingSessionId by mutableStateOf<String?>(null)
        internal set

    /** /nc로 연결하고 있는 대화 */
    var ncSessionId by mutableStateOf<String?>(null)
        internal set

    /** SSH로 명령을 실행하고 있는 대화 */
    var sshSessionId by mutableStateOf<String?>(null)
        internal set

    /** 보내기 전에 프롬프트를 압축하는 중인지 */
    var compressing by mutableStateOf(false)
        internal set

    /** 병렬로 나눌 수 있는지 판단하는 중인지 */
    var judging by mutableStateOf(false)
        internal set

    /** [judging]을 시작한 시각. 기기를 켠 뒤로 흐른 시간이다. */
    var judgingSince = 0L
        internal set

    val busy: Boolean get() = streamingSessionId != null || compressing || judging || ncSessionId != null || sshSessionId != null

    fun stop() {
        held = null
        job?.cancel()
    }

    /**
     * 중단 버튼으로 멈출 일을 시작한다. 시작하기 전에 [job]에 넣는다. [work]가 한 번도 멈추지 않고 다음 일까지 시작하면,
     * 나중에 넣을 때 이미 끝난 앞의 일이 돌고 있는 다음 일을 덮어써 중단할 수 없게 된다.
     */
    fun begin(work: suspend CoroutineScope.() -> Unit) {
        val next = scope.launch(start = CoroutineStart.LAZY, block = work)
        job = next
        next.start()
    }

    fun stopIfIn(sessionId: String) {
        if (sessionId in listOf(streamingSessionId, ncSessionId, sshSessionId)) stop()
    }
}
