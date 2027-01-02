package com.nodus.app.data

import com.google.gson.annotations.SerializedName

/** SSH로 접속할 본인 서버. 호스트 키는 처음에 사용자가 확인한 것이고, 달라지면 접속하지 않는다. */
data class SshServer(
    val host: String = "",
    val port: Int = 22,
    val user: String = "",
    val hostKeyType: String = "",
    /** Base64로 적은 호스트 키 */
    val hostKey: String = "",
    /** 이 서버에 등록한 키의 Keystore 이름 */
    val keySlot: String = SshKeys.SLOTS.first(),
) {
    /** 같은 서버인지. 키는 잠금 설정에 따라 바뀌므로 비교하지 않는다. */
    fun sameAs(other: SshServer?): Boolean = this == other?.copy(keySlot = keySlot)
}

/** 잠금과 화면 보호 설정. 백업과 다른 설정에 섞여 바뀌지 않도록 [AppSettings]와 따로 저장한다. */
data class LockRules(
    /** 앱을 벗어나고 이만큼 지나면 잠근다. */
    val leaveSeconds: Int = 120,
    /** 이만큼 만지지 않으면 잠근다. */
    val idleSeconds: Int = 300,
    /** 위험에 동의하고 SSH를 잠그지 않기로 했는지 */
    val sshNever: Boolean = false,
    /** SSH뿐 아니라 앱 전체를 잠글지 */
    val wholeApp: Boolean = false,
    /** 키 입력 화면과 SSH 화면의 캡처를 막을지 */
    val blockCapture: Boolean = true,
    /**
     * AI가 낸 명령을 위험해 보이는 것까지 묻지 않고 실행할지. 위험에 동의하고 인증한 경우에만 켜진다.
     * 1.21.0에서는 위험한 명령을 계속 묻는다는 뜻이었고, 1.22까지는 채팅을 보는 동안 60초씩만 실행한다는 뜻이었다.
     * 그때의 동의를 넓혀 쓰지 않도록 뜻이 바뀔 때마다 다른 이름으로 저장한다.
     */
    @SerializedName("autoRunFree")
    val autoRun: Boolean = false,
) {
    /** 지금 설정대로면 잠글 것이 있는지 */
    val active: Boolean get() = wholeApp || !sshNever

    /** [new]로 바꾸면 잠금이 지금보다 느슨해지는지. 하나라도 그러면 인증을 받아야 한다. */
    fun loosenedBy(new: LockRules): Boolean =
        new.leaveSeconds > leaveSeconds || new.idleSeconds > idleSeconds || new.sshNever && !sshNever || wholeApp && !new.wholeApp ||
            new.autoRun && !autoRun

    /** 고를 수 있는 값이 아니면 기본값으로 되돌린다. */
    fun valid() = copy(
        leaveSeconds = leaveSeconds.takeIf { it in LEAVE } ?: LockRules().leaveSeconds,
        idleSeconds = idleSeconds.takeIf { it in IDLE } ?: LockRules().idleSeconds,
    )

    companion object {
        val LEAVE = listOf(0, 60, 120, 300)
        val IDLE = listOf(60, 300, 900)
    }
}
