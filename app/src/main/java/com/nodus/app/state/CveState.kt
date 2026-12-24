package com.nodus.app.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.net.Osv
import com.nodus.app.net.OsvClient
import com.nodus.app.net.OsvEcosystem
import com.nodus.app.net.OsvFinding
import com.nodus.app.tr
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * OSV로 패키지 취약점을 폰에서 직접 조회하는 상태. 조회 자체는 osv.dev에만 가고,
 * 결과를 AI에 넘기는 것은 사용자가 항목별로 누를 때만이다.
 */
class CveState(private val scope: CoroutineScope, private val client: OsvClient = OsvClient()) {
    var ecosystem by mutableStateOf(OsvEcosystem.PYPI)
    var input by mutableStateOf("")

    var scanning by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** null이면 아직 조회하지 않음. 비어 있으면 조회했지만 취약점이 없음. */
    var findings by mutableStateOf<List<OsvFinding>?>(null)
        private set

    /** 마지막으로 조회한 패키지 수 */
    var scannedCount by mutableStateOf(0)
        private set

    /** 입력이 한도를 넘어 앞부분만 조회했는지 */
    var cappedInput by mutableStateOf(false)
        private set

    private var job: Job? = null

    fun scan() {
        if (scanning) return
        val lineCount = input.lineSequence().map { it.substringBefore('#').trim() }.count { it.isNotEmpty() }
        val packages = Osv.parse(input, ecosystem)
        if (packages.isEmpty()) {
            findings = null
            error = tr(
                "읽을 수 있는 패키지가 없습니다. 한 줄에 하나씩 이름과 버전을 적으세요(예: jinja2==3.1.2).",
                "No packages could be read. Put one per line with a name and version (e.g. jinja2==3.1.2).",
            )
            return
        }
        job?.cancel()
        job = scope.launch {
            scanning = true
            error = null
            findings = null
            try {
                findings = client.scan(packages)
                scannedCount = packages.size
                cappedInput = lineCount > Osv.MAX
            } catch (e: IOException) {
                error = e.message
            } finally {
                scanning = false
            }
        }
    }

    fun clear() {
        job?.cancel()
        input = ""
        findings = null
        error = null
    }
}
