package com.nodus.app.data

import android.os.SystemClock
import com.nodus.app.Outside
import java.security.InvalidKeyException
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Provider
import java.security.PublicKey
import java.security.Security
import java.security.Signature
import java.security.SignatureException
import java.security.SignatureSpi
import java.security.UnrecoverableKeyException
import java.security.spec.ECGenParameterSpec
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred

/** 새로 만드는 저장소가 쓸 암호화. 다음 화면부터 적용된다. */
var testBox: SecretBox
    get() = Outside.secretBox
    set(value) { Outside.secretBox = value }

val testSshKeys: SshKeys get() = Outside.sshKeys

@Volatile var testAuth = FakeAuth()

/** 자동 잠금이 보는 시계 */
@Volatile var testClock: () -> Long = SystemClock::elapsedRealtime

/** 지문 인증을 흉내 낸다. 통과할지와 화면 잠금이 있는지를 테스트가 정한다. */
class FakeAuth : DeviceAuth {
    @Volatile override var available = true
    @Volatile var pass = true

    /** 있으면 여기에 답이 올 때까지 인증 창이 떠 있는 것으로 친다. */
    @Volatile var gate: CompletableDeferred<Boolean>? = null

    /** 인증을 청한 기록. 서명을 함께 맡겼으면 true */
    val asked: MutableList<Boolean> = Collections.synchronizedList(mutableListOf())

    override suspend fun ask(title: String, signature: Signature?) {
        asked += signature != null
        val spi = GuardedSpi.last
        if (!(gate?.await() ?: pass)) throw AuthException("인증을 취소했습니다.", canceled = true)
        if (signature != null) spi!!.ok = true
    }
}

/** 메모리에만 두는 SSH 키. Robolectric에는 AndroidKeyStore가 없다. */
class SoftKeys : SshKeys {
    init { GuardedSpi.install() }

    val map = ConcurrentHashMap<String, SshKey>()

    /** 기기의 잠금 방식이 바뀌어 키를 쓸 수 없게 된 상태 */
    @Volatile var dead = false

    fun make(slot: String, guarded: Boolean): SshKey {
        val pair = KeyPairGenerator.getInstance("EC").run {
            initialize(ECGenParameterSpec("secp256r1"))
            generateKeyPair()
        }
        return SshKey(if (guarded) KeyPair(pair.public, GuardedPrivate(pair.private)) else pair, slot, guarded)
    }

    override fun load(slot: String): SshKey? {
        if (dead) throw UnrecoverableKeyException("dead")
        return map[slot]
    }

    override fun create(slot: String, guarded: Boolean) = make(slot, guarded).also { map[slot] = it }

    override fun delete(slot: String) { map.remove(slot) }
}

/** 실제 Keystore의 '쓸 때마다 인증' 키처럼, 인증받은 서명 하나로 한 번만 서명한다. */
class GuardedPrivate(val real: PrivateKey) : PrivateKey {
    override fun getAlgorithm() = "EC"
    override fun getFormat(): String? = null
    override fun getEncoded(): ByteArray? = null
}

class GuardedSpi : SignatureSpi() {
    val real: Signature = Signature.getInstance("SHA256withECDSA", "SunEC")
    @Volatile var ok = false

    override fun engineInitSign(key: PrivateKey) {
        real.initSign((key as GuardedPrivate).real)
        ok = false
        last = this
    }

    override fun engineInitVerify(key: PublicKey) = throw InvalidKeyException()
    override fun engineUpdate(b: Byte) = real.update(b)
    override fun engineUpdate(b: ByteArray, off: Int, len: Int) = real.update(b, off, len)

    override fun engineSign(): ByteArray {
        tries++
        if (!ok) {
            refused++
            throw SignatureException("Key user not authenticated")
        }
        ok = false
        signed++
        return real.sign()
    }

    override fun engineVerify(sigBytes: ByteArray) = false
    @Deprecated("") override fun engineSetParameter(param: String?, value: Any?) = Unit
    @Deprecated("") override fun engineGetParameter(param: String?): Any? = null

    companion object {
        @Volatile var last: GuardedSpi? = null
        @Volatile var tries = 0
        @Volatile var refused = 0
        @Volatile var signed = 0

        fun install() {
            if (Security.getProvider("Guarded") != null) return
            Security.insertProviderAt(object : Provider("Guarded", 1.0, "") {
                init {
                    val keys = mapOf("SupportedKeyClasses" to GuardedPrivate::class.java.name)
                    putService(object : Service(this, "Signature", "SHA256withECDSA", "x", null, keys) {
                        override fun newInstance(parameter: Any?) = GuardedSpi()
                        override fun supportsParameter(parameter: Any?) = parameter is GuardedPrivate
                    })
                }
            }, 1)
        }
    }
}
