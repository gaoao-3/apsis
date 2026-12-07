package dev.keycode.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 基于 Android Keystore（硬件级 AES-256-GCM）的凭据加密器：
 * - 密文格式为 `enc:v1:<iv_base64>:<cipher_base64>`；
 * - 读取时向后兼容旧版明文凭据（非 `enc:v1:` 前缀原样返回），用户升级不断连；
 * - 写入时透明落盘密文，避免 `accessToken` 与 `tsnetAuthKey` 以明文驻留 DataStore。
 */
internal object SecureTokenCipher {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "apsis_cred_aes_gcm_v1"
    private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    internal const val PREFIX = "enc:v1:"

    fun encrypt(plaintext: String): String {
        val clean = plaintext.trim()
        if (clean.isEmpty() || clean.startsWith(PREFIX)) return clean
        return runCatching {
            val key = getOrCreateAndroidKey() ?: return clean
            encryptWithKey(clean, key)
        }.getOrDefault(clean)
    }

    fun decrypt(stored: String): String {
        val clean = stored.trim()
        if (clean.isEmpty() || !clean.startsWith(PREFIX)) return clean
        return runCatching {
            val key = getOrCreateAndroidKey() ?: return ""
            decryptWithKey(clean, key)
        }.getOrDefault("")
    }

    internal fun encryptWithKey(plaintext: String, key: SecretKey): String {
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.getEncoder().encodeToString(iv)
        val ctB64 = Base64.getEncoder().encodeToString(ciphertext)
        return "$PREFIX$ivB64:$ctB64"
    }

    internal fun decryptWithKey(encoded: String, key: SecretKey): String {
        if (!encoded.startsWith(PREFIX)) return encoded
        val body = encoded.removePrefix(PREFIX)
        val sep = body.indexOf(':')
        if (sep <= 0) throw IllegalArgumentException("Malformed encrypted token")
        val iv = Base64.getDecoder().decode(body.substring(0, sep))
        val ciphertext = Base64.getDecoder().decode(body.substring(sep + 1))
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val plain = cipher.doFinal(ciphertext)
        return String(plain, Charsets.UTF_8)
    }

    private fun getOrCreateAndroidKey(): SecretKey? {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }
}
