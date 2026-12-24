package com.nodus.app.state

import androidx.compose.runtime.snapshotFlow
import com.nodus.app.data.AuthException
import com.nodus.app.data.SshServer
import com.nodus.app.net.SshException
import com.nodus.app.tr
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * 병렬 작업의 조각들이 명령을 묻지 않고 실행하는 길. '명령 자동 실행'을 켠 동안에만 만든다.
 * @param record 실행 기록에 남길지
 * @param allowed 지금 실행해도 되는지. 인증을 받아야 하는데 사용자가 앱을 보고 있지 않아 기다려야 하면 null, 자동 실행을 껐으면 false다.
 */
class WorkerShell(
    val server: SshServer,
    private val ssh: SshState,
    private val record: Boolean,
    private val allowed: () -> Boolean?,
) {
    /**
     * 연결 하나에서 동시에 실행하는 명령의 수. sshd의 MaxSessions 기본값(10)을 넘으면 서버가 거절하므로, 넘는 명령은 거절당하지 않고 차례를 기다리게 한다.
     */
    private val slots = Semaphore(8)

    /** 인증 창은 한 번에 하나만 뜬다. */
    private val asking = Mutex()

    /** 사용자가 인증을 거절한 이유. 다른 조각이 같은 것을 또 묻지 않게 한다. */
    private var refusal: AuthException? = null

    /** 사용자가 자동 실행을 껐거나 인증을 거절해 더는 명령을 실행할 수 없으면 그 이유 */
    val closed: String? get() = refusal?.message ?: off().message.takeIf { allowed() == false }

    /**
     * 명령 하나를 실행한다. 앱을 벗어난 사이 잠겼으면 돌아올 때까지 기다린다.
     * @param part 이 조각만 쓰는 폴더의 이름. 명령은 거기서 시작한다.
     * @return 서버의 프로그램이 끝까지 돌았는지
     * @throws SshException 자동 실행을 껐으면. 실행하기 전이면 아무것도 실행하지 않고, 실행한 뒤면 출력을 AI에게 보내면 안 된다.
     */
    suspend fun run(command: String, part: String, onChange: (String) -> Unit): Boolean {
        asking.withLock {
            while (true) {
                refusal?.let { throw it }
                waitForUser()
                try {
                    ssh.prepare(server)
                    break
                } catch (e: AuthException) {
                    if (allowed() == null) continue // 거절한 것이 아니라 인증하기 전에 앱을 벗어났다.
                    refusal = e
                    throw e
                }
            }
        }
        val finished = slots.withPermit {
            waitForUser() // 인증하거나 차례를 기다리는 사이 설정을 껐거나 앱을 벗어나 잠겼을 수 있다.
            ssh.run(server, command, record, auto = true, part, onChange)
        }
        if (allowed() == false) throw off()
        return finished
    }

    private suspend fun waitForUser() {
        if (!snapshotFlow(allowed).filterNotNull().first()) throw off()
    }

    private fun off() = SshException(tr("명령 자동 실행이 꺼져 멈췄습니다.", "Stopped because running commands automatically was turned off."))
}
