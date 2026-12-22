package com.nodus.app

import com.nodus.app.data.SecretBox
import java.security.GeneralSecurityException
import java.util.Base64
import javax.crypto.KeyGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SecretBoxTest {
    private fun box() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().let { key -> SecretBox { key } }

    @Test
    fun opensOnlyWhatItSealed() {
        val box = box()
        val text = "sk-or-v1-비밀"
        val sealed = box.seal(text)
        assertEquals(text, box.open(sealed))
        assertNotEquals("같은 값도 매번 다르게 암호화한다", sealed, box.seal(text))
        assertFalse("sk-or" in Base64.getDecoder().decode(sealed).toString(Charsets.ISO_8859_1))

        val bytes = Base64.getDecoder().decode(sealed)
        for (at in bytes.indices) {
            val changed = bytes.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }
            assertThrows(GeneralSecurityException::class.java) { box.open(Base64.getEncoder().encodeToString(changed)) }
        }
        assertThrows(GeneralSecurityException::class.java) { box().open(sealed) }
        assertThrows(IllegalArgumentException::class.java) { box.open("AAAA") }
    }
}
