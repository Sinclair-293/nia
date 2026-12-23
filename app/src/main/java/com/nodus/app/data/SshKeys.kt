package com.nodus.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * SSH 로그인에 쓰는 ECDSA P-256 키. 형식은 RFC 5656을 따른다.
 * @property slot Keystore에서의 이름
 * @property guarded 서명할 때마다 본인 인증이 필요한지. Keystore가 강제하므로 앱의 화면을 건너뛰어도 쓸 수 없다.
 */
class SshKey(private val pair: KeyPair, val slot: String, val guarded: Boolean) {
    /** SSH 형식의 공개키 */
    val blob: ByteArray = bytes {
        val point = (pair.public as ECPublicKey).w
        field(TYPE.toByteArray())
        field("nistp256".toByteArray())
        field(byteArrayOf(4) + fixed(point.affineX) + fixed(point.affineY))
    }

    /** authorized_keys에서 이 키를 찾을 때 쓰는 부분 */
    val encoded: String get() = Base64.getEncoder().encodeToString(blob)

    /** authorized_keys에 넣을 줄. restrict는 터미널과 포트 포워딩을 막아 명령 실행만 남긴다. */
    val line: String get() = "restrict $TYPE $encoded nodus"

    /** 서명 하나를 시작한다. [guarded]인 키는 인증을 통과한 뒤에야 끝낼 수 있다. */
    fun begin(): Signature = Signature.getInstance("SHA256withECDSA").apply { initSign(pair.private) }

    /** [begin]으로 시작한 서명을 끝내고 SSH 형식으로 바꾼다. */
    fun sign(data: ByteArray, signature: Signature = begin()): ByteArray {
        val der = signature.run {
            update(data)
            sign()
        }
        // DER: 30 길이 02 길이 r 02 길이 s. P-256에서는 길이가 모두 한 바이트다.
        val rLength = der[3].toInt()
        val r = der.copyOfRange(4, 4 + rLength)
        val s = der.copyOfRange(6 + rLength, 6 + rLength + der[5 + rLength])
        return bytes {
            field(TYPE.toByteArray())
            field(bytes {
                field(r)
                field(s)
            })
        }
    }

    private fun bytes(write: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { DataOutputStream(it).write() }.toByteArray()

    private fun DataOutputStream.field(value: ByteArray) {
        writeInt(value.size)
        write(value)
    }

    private fun fixed(value: BigInteger): ByteArray = value.toByteArray().let { if (it.size > 32) it.copyOfRange(it.size - 32, it.size) else ByteArray(32 - it.size) + it }

    companion object {
        const val TYPE = "ecdsa-sha2-nistp256"
    }
}

/** 서버 하나에 쓰는 키를 보관한다. 보호 방식은 만든 뒤에 바꿀 수 없어, 새 키로 갈아 끼우는 동안만 자리를 둘 다 쓴다. */
interface SshKeys {
    fun load(slot: String): SshKey?

    /** 그 자리에 있던 키를 새 키로 바꾼다. */
    fun create(slot: String, guarded: Boolean): SshKey
    fun delete(slot: String)

    companion object {
        val SLOTS = listOf("nodus-ssh", "nodus-ssh-2")
        private const val STORE = "AndroidKeyStore"

        /** 개인키는 Android Keystore 안에서 만들어지고 앱도 꺼낼 수 없다. 앱을 지우면 함께 사라진다. */
        fun device() = object : SshKeys {
            private fun store() = KeyStore.getInstance(STORE).apply { load(null) }

            override fun load(slot: String): SshKey? = store().run {
                val secret = getKey(slot, null) as PrivateKey? ?: return null
                // 앱이 저장한 설정이 아니라 Keystore의 답을 믿는다.
                val info = KeyFactory.getInstance(secret.algorithm, STORE).getKeySpec(secret, KeyInfo::class.java)
                SshKey(KeyPair(getCertificate(slot).publicKey, secret), slot, info.isUserAuthenticationRequired)
            }

            override fun create(slot: String, guarded: Boolean): SshKey = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, STORE).run {
                val spec = KeyGenParameterSpec.Builder(slot, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                if (guarded) {
                    // 0초: 인증 한 번으로 서명 한 번만 할 수 있다. 시간을 주면 그동안은 앱을 잠가도 키가 열려 있다.
                    spec.setUserAuthenticationRequired(true)
                        .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
                }
                initialize(spec.build())
                SshKey(generateKeyPair(), slot, guarded)
            }

            override fun delete(slot: String) = store().run { if (containsAlias(slot)) deleteEntry(slot) }
        }
    }
}
