package com.netrovert.pocket

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts small secrets (session token, wallet-adapter token, cached account data) with an AES-256-GCM key that lives in the
 * Android Keystore. The key never leaves the secure hardware/OS keystore, so a copied app-data folder is unreadable.
 * If the key is gone or unusable (rare: restored phone, changed lock-screen policy) open() returns null and the app just asks you to sign in again.
 */
object Vault {
    private const val ALIAS = "netro_pocket_aes_v1"
    private const val TAG = "v1:"

    private fun key(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }.getOrNull()

    fun seal(plain: String): String? = key()?.let { sealWith(it, plain) }
    fun open(sealed: String?): String? = key()?.let { openWith(it, sealed) }

    internal fun sealWith(k: SecretKey, plain: String): String? = runCatching {
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, k)
        TAG + java.util.Base64.getEncoder().encodeToString(c.iv + c.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }.getOrNull()

    internal fun openWith(k: SecretKey, sealed: String?): String? = runCatching {
        if (sealed == null || !sealed.startsWith(TAG)) return null
        val raw = java.util.Base64.getDecoder().decode(sealed.removePrefix(TAG))
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, raw, 0, 12))
        String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
    }.getOrNull()
}
