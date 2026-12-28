package com.nodus.app.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodus.app.data.PrefsStore
import com.nodus.app.data.UnsettledCosts
import com.nodus.app.data.UsageRecord
import com.nodus.app.logic.Budget
import com.nodus.app.logic.cost
import com.nodus.app.logic.formatUsd
import com.nodus.app.net.ApiException
import com.nodus.app.net.Balance
import com.nodus.app.net.OpenRouterClient
import com.nodus.app.tr
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** OpenRouter의 잔액은 사용 직후 잠시 이전 값을 돌려줄 수 있다. */
private const val BALANCE_LAG_MS = 60_000L

/** 응답에 요금이 없던 요청의 요금을 바로 이어서 조회하는 간격. 그래도 모르면 잔액을 새로 읽을 때마다 다시 조회한다. */
private val COST_DELAYS_MS = longArrayOf(1500, 3000, 6000, 12000)
private const val COST_RETRY_AFTER_MS = 25_000L
private const val COST_MAX_AGE_MS = 24 * 60 * 60 * 1000L

/** 동시에 돌던 병렬 작업의 조각을 모두 중단해도 하나도 빠지지 않는 수 */
private const val MAX_UNSETTLED = 500

/** 이 앱의 사용액과 한도, OpenRouter의 잔액. */
class Spending(
    private val scope: CoroutineScope,
    private val prefs: PrefsStore,
    private val client: OpenRouterClient,
    private val config: SettingsState,
    private val toast: (String) -> Unit,
) {
    var usage by mutableStateOf(Budget.rollover(prefs.usage, today()))
        private set
    var balance by mutableStateOf<Balance?>(null)
        private set
    var balanceError by mutableStateOf<String?>(null)
        private set

    private var balanceJob: Job? = null
    private var settleJob: Job? = null
    private var lastChargeAt = 0L

    /** 한도까지 남은 금액. 한도가 없으면 null이다. */
    val limitLeft: Double? get() = Budget.remaining(config.settings, usage, today())

    /** 지금 OpenRouter 요청에 쓸 수 있는 금액. 잔액과 한도를 모두 모르면 null이다. */
    val available: Double? get() = listOfNotNull(balance?.remaining, limitLeft).minOrNull()?.coerceAtLeast(0.0)

    /** 도달한 한도 금액. 아직이면 null이다. */
    val reachedLimit: Double? get() = Budget.reachedLimit(config.settings, usage, today())

    fun resetToday() = save(usage.copy(date = today(), today = 0.0))

    fun resetTotal() = save(usage.copy(total = 0.0))

    /** 날짜가 바뀌었으면 오늘 사용액을 0으로 되돌린다. */
    fun rollover() {
        val rolled = Budget.rollover(usage, today())
        if (rolled != usage) save(rolled)
    }

    /** @param manual 사용자가 눌렀는지. 잔액이 그대로여도 확인했다는 것을 알린다. */
    fun refreshBalance(manual: Boolean = false) {
        balanceJob?.cancel()
        val key = config.settings.apiKey.trim()
        if (key.isEmpty()) {
            balance = null
            balanceError = null
            if (manual) toast(tr("OpenRouter 키를 등록하면 잔액을 확인할 수 있습니다.", "Register an OpenRouter key to check the balance."))
            return
        }
        settleLate(key)
        var tell = manual
        balanceJob = scope.launch {
            try {
                while (true) {
                    val loaded = client.balance(key)
                    val shown = balance?.takeIf { it.isKeyLimit == loaded.isKeyLimit }
                    // 방금 쓴 금액이 서버 잔액에 아직 반영되지 않았으면 이미 뺀 값을 유지하고 나중에 다시 확인한다.
                    val lag = lastChargeAt + BALANCE_LAG_MS - System.currentTimeMillis()
                    balance = if (lag > 0 && shown != null && shown.remaining < loaded.remaining) shown else loaded
                    balanceError = null
                    if (tell) balance?.let { toast((if (it.isKeyLimit) tr("키 한도 잔여 ", "Key limit left ") else tr("잔액 ", "Balance ")) + formatUsd(it.remaining)) }
                    tell = false
                    if (lag <= 0) break
                    delay(lag + 1000)
                }
            } catch (e: IOException) {
                // 연결이 잠깐 끊겼다고 알던 잔액을 버리면 비용 검사를 건너뛰게 된다. 키가 거절됐을 때만 지운다.
                if (e is ApiException && (e.code == 401 || e.code == 403)) balance = null
                balanceError = describeError(e)
                if (tell) toast(tr("잔액 조회 실패: $balanceError", "Could not check the balance: $balanceError"))
            }
        }
    }

    /** 키를 바꿨을 때 부른다. 다른 계정의 잔액과 비교하지 않는다. */
    fun switchAccount() {
        balance = null
        lastChargeAt = 0
        refreshBalance()
    }

    /** 제공사에 직접 낸 요금. OpenRouter 잔액과는 무관하다. */
    fun addDirect(cost: Double) = save(Budget.add(usage, today(), cost))

    /**
     * OpenRouter 요청의 요금을 기록한다.
     * @param ownKeyCost [cost] 중 자체 키(BYOK)로 제공사가 청구하는 금액. OpenRouter 잔액에서는 빼지 않는다.
     * @param cost 응답에 요금이 없었으면 null. 그때는 [generationId]로 나중에 조회해 [onLate]로도 알린다.
     */
    fun record(apiKey: String, generationId: String?, cost: Double?, ownKeyCost: Double = 0.0, onLate: (Double) -> Unit = {}) {
        if (cost != null) {
            charge(cost, ownKeyCost)
        } else if (generationId != null) {
            // 조회를 마치기 전에 앱이 종료되거나 연결이 끊겨도 한도에서 빠지지 않게 적어 둔다.
            val waiting = prefs.unsettled.since + (generationId to System.currentTimeMillis())
            prefs.unsettled = UnsettledCosts(waiting.entries.sortedBy { it.value }.takeLast(MAX_UNSETTLED).associate { it.key to it.value })
            scope.launch {
                for (wait in COST_DELAYS_MS) {
                    delay(wait)
                    val late = client.generationCost(apiKey, generationId) ?: continue
                    if (settled(generationId)) {
                        charge(late.total, late.ownKey)
                        onLate(late.total)
                    }
                    break
                }
            }
        }
    }

    /** 요금을 알아낸 생성을 목록에서 뺀다. 이미 빠져 있으면 다른 조회가 기록한 것이므로 false다. */
    private fun settled(id: String): Boolean {
        val waiting = prefs.unsettled.since
        if (id !in waiting) return false
        prefs.unsettled = UnsettledCosts(waiting - id)
        return true
    }

    /** 전에 알아내지 못한 요금을 다시 조회한다. 서버의 잔액에는 이미 반영돼 있으므로 사용액에만 더한다. */
    private fun settleLate(key: String) {
        if (settleJob?.isActive == true) return
        settleJob = scope.launch {
            for ((id, since) in prefs.unsettled.since) {
                val age = System.currentTimeMillis() - since
                if (age in 0 until COST_RETRY_AFTER_MS) continue
                val cost = client.generationCost(key, id)
                if (cost != null) {
                    if (settled(id)) save(Budget.add(usage, today(), cost.total))
                } else if (age !in 0..COST_MAX_AGE_MS) {
                    settled(id)
                }
            }
        }
    }

    /** 서버의 잔액 갱신이 늦을 수 있어 화면의 잔액에서도 바로 뺀다. */
    private fun charge(cost: Double, ownKeyCost: Double) {
        val credits = cost - ownKeyCost
        if (credits > 0) lastChargeAt = System.currentTimeMillis()
        save(Budget.add(usage, today(), cost))
        balance = balance?.let { it.copy(remaining = it.remaining - credits) }
    }

    private fun save(value: UsageRecord) {
        usage = value
        prefs.usage = value
    }

    private fun today(): String = LocalDate.now().toString()
}
