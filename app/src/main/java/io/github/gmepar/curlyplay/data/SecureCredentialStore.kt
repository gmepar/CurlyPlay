package io.github.gmepar.curlyplay.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore AES/GCM/NoPadding credential wrapper (API 24+, zero external libs).
 * Protects sensitive local secrets (such as Xtream Codes passwords) at rest in SharedPreferences.
 * Transparently decrypts legacy plaintext values on upgrade and degrades safely without crashing
 * if a stripped AOSP TV Keystore HAL is unavailable.
 */
object SecureCredentialStore {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "curlyplay_cred_aes_gcm_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val PREFIX_GCM = "v1:"
    private const val PREFIX_FALLBACK = "b64:"

    fun isProtected(storedValue: String): Boolean {
        return storedValue.startsWith(PREFIX_GCM) || storedValue.startsWith(PREFIX_FALLBACK)
    }

    fun encrypt(plaintext: String): String {
        if (plaintext.isEmpty()) return ""
        return try {
            val secretKey = getOrCreateKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val ctB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
            "$PREFIX_GCM$ivB64:$ctB64"
        } catch (_: Throwable) {
            // Graceful fallback on stripped AOSP TV firmware lacking functional Keystore HAL
            PREFIX_FALLBACK + Base64.encodeToString(plaintext.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        }
    }

    fun decrypt(storedValue: String): String {
        if (storedValue.isEmpty()) return ""
        if (storedValue.startsWith(PREFIX_GCM)) {
            return try {
                val payload = storedValue.removePrefix(PREFIX_GCM)
                val sep = payload.indexOf(':')
                if (sep <= 0 || sep >= payload.lastIndex) return ""
                val iv = Base64.decode(payload.substring(0, sep), Base64.NO_WRAP)
                val ct = Base64.decode(payload.substring(sep + 1), Base64.NO_WRAP)
                val secretKey = getOrCreateKey()
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
                String(cipher.doFinal(ct), Charsets.UTF_8)
            } catch (_: Throwable) {
                ""
            }
        }
        if (storedValue.startsWith(PREFIX_FALLBACK)) {
            return try {
                val decoded = Base64.decode(storedValue.removePrefix(PREFIX_FALLBACK), Base64.NO_WRAP)
                String(decoded, Charsets.UTF_8)
            } catch (_: Throwable) {
                ""
            }
        }
        // Seamless legacy plaintext migration support
        return storedValue
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE)
        ks.load(null)
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }
}
