package com.nodus.app.state

import android.content.Context
import android.util.Log
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.nodus.app.data.ChatMessage
import com.nodus.app.data.PrefsStore
import com.nodus.app.data.Role
import com.nodus.app.data.TokenCalibration
import com.nodus.app.logic.Bpe
import com.nodus.app.logic.FollowUp
import com.nodus.app.logic.MESSAGE_OVERHEAD
import com.nodus.app.logic.PromptBuilder
import com.nodus.app.logic.TokenCounter
import com.nodus.app.logic.calibrate
import com.nodus.app.logic.estimateTokens
import com.nodus.app.logic.isEndpointModel
import com.nodus.app.net.count
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 메시지 하나가 차지하는 입력 토큰의 추정값. 안내 버블은 보내지 않으므로 0이다. */
internal fun messageTokens(message: ChatMessage): Int =
    if (message.role == Role.NOTICE) 0 else MESSAGE_OVERHEAD + estimateTokens(message.content) + message.attachments.sumOf { it.tokens }

/** 보낼 요청의 입력 토큰을 세고, 서버가 알려 준 실제 값으로 추정을 보정한다. */
class TokenMeter(
    private val scope: CoroutineScope,
    private val prefs: PrefsStore,
    private val config: SettingsState,
    private val chats: Conversations,
    private val composer: ComposerState,
) {
    private var calibration by mutableStateOf(prefs.calibration)

    /** 토크나이저 사전을 읽으면 값이 바뀌어 아래 토큰 수를 다시 계산하게 한다. */
    private var tokenizerReady by mutableStateOf(false)

    /** 시스템 프롬프트와 이전 대화 */
    private var conversation by mutableIntStateOf(0)

    /** 입력창의 글 */
    private var typed by mutableIntStateOf(0)
    private val systemTokens by derivedStateOf {
        tokenizerReady
        MESSAGE_OVERHEAD + estimateTokens(PromptBuilder.build(config.settings, config.personalization, config.autoRun()))
    }

    /** 지금 보낼 요청 전체(시스템 프롬프트 + 이전 대화 + 입력)의 추정 입력 토큰 */
    val requestTokens by derivedStateOf {
        calibrated(config.settings.primaryModel, conversation + typed + composer.pending.sumOf { it.tokens })
    }

    /** 지금 대화의 마지막 답변을 [model]에 검토시킬 때의 추정 입력 토큰. 입력창의 글은 보내지 않으므로 뺀다. */
    fun reviewTokens(model: String): Int = calibrated(model, conversation + MESSAGE_OVERHEAD + estimateTokens(FollowUp.ESCALATE))

    fun loadTokenizer(context: Context) {
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { TokenCounter.install(Bpe(context.assets.open("o200k_base.bin").use { it.readBytes() })) }
                    .onFailure { Log.e("TokenMeter", "토크나이저를 읽지 못함", it) }
            }
            tokenizerReady = true
        }
    }

    /** 긴 글을 붙여 넣거나 긴 대화를 열어도 화면이 멈추지 않게 다른 스레드에서 센다. [busy]면 쉰다. */
    fun follow(busy: () -> Boolean) {
        scope.launch {
            snapshotFlow {
                tokenizerReady
                if (busy()) null else Triple(systemTokens, chats.current.messages, composer.input)
            }.filterNotNull().collectLatest { (system, messages, text) ->
                val (before, input) = withContext(Dispatchers.Default) {
                    system + messages.sumOf(::messageTokens) to MESSAGE_OVERHEAD + estimateTokens(text)
                }
                conversation = before
                typed = input
            }
        }
    }

    /** [history]를 [model]에 보낼 때의 추정 입력 토큰 */
    fun estimate(model: String, history: List<ChatMessage>): Int = calibrated(model, systemTokens + history.sumOf(::messageTokens))

    /** 모델마다 토크나이저가 다르므로 서버가 알려 준 실제 입력 토큰 수로 다음 추정을 보정한다. */
    fun learn(model: String, system: String, history: List<ChatMessage>, actual: Int) {
        scope.launch {
            val estimated = withContext(Dispatchers.Default) {
                MESSAGE_OVERHEAD + estimateTokens(system) + history.sumOf(::messageTokens)
            }
            val key = modelKey(model)
            val ratio = calibrate(calibration.ratios[key], estimated, actual) ?: return@launch
            calibration = TokenCalibration(calibration.ratios + (key to ratio))
            prefs.calibration = calibration
        }
    }

    private fun calibrated(model: String, count: Int): Int = (count * (calibration.ratios[modelKey(model)] ?: 1.0)).roundToInt()

    private fun modelKey(slug: String) = slug.trim().let { if (isEndpointModel(it)) it else it.substringBefore(':') }
}
