package dev.keycode.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.KeyGenerator

class SecureTokenCipherTest {
    private fun makeTestKey() =
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun encryptsAndDecryptsTokenWithUniqueIv() {
        val key = makeTestKey()
        val raw = "kc_0123456789abcdef0123456789abcdef"
        val enc1 = SecureTokenCipher.encryptWithKey(raw, key)
        val enc2 = SecureTokenCipher.encryptWithKey(raw, key)

        assertTrue(enc1.startsWith(SecureTokenCipher.PREFIX))
        assertNotEquals(raw, enc1)
        assertNotEquals(enc1, enc2) // unique random IV every time
        assertEquals(raw, SecureTokenCipher.decryptWithKey(enc1, key))
        assertEquals(raw, SecureTokenCipher.decryptWithKey(enc2, key))
    }

    @Test
    fun passesThroughLegacyPlaintextTokensOnRead() {
        val key = makeTestKey()
        val legacy = "kc_legacy_plaintext_token"
        assertEquals(legacy, SecureTokenCipher.decryptWithKey(legacy, key))
    }

    @Test(expected = Exception::class)
    fun rejectsTamperedCiphertext() {
        val key = makeTestKey()
        val enc = SecureTokenCipher.encryptWithKey("kc_secret_token", key)
        val tampered = enc.dropLast(2) + "AA"
        SecureTokenCipher.decryptWithKey(tampered, key)
    }
}
