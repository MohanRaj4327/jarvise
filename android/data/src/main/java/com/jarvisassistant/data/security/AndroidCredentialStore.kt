package com.jarvisassistant.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.jarvisassistant.domain.companion.CompanionCredentials
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts paired Windows companion credentials at rest using Android Keystore AES-256-GCM.
 */
class AndroidCredentialStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = "android-${UUID.randomUUID().toString().take(12)}"
        prefs.edit().putString(KEY_DEVICE_ID, created).apply()
        return created
    }

    fun saveCredentials(credentials: CompanionCredentials) {
        val encryptedSecret = encrypt(credentials.sharedSecret)
        prefs.edit()
            .putString(KEY_DEVICE_ID, credentials.deviceId)
            .putString(KEY_DEVICE_NAME, credentials.deviceName)
            .putString(KEY_BASE_URL, credentials.baseUrl)
            .putString(KEY_PINNED_CERT, credentials.pinnedCertSha256)
            .putString(KEY_ENCRYPTED_SECRET, encryptedSecret)
            .apply()
    }

    fun loadCredentials(): CompanionCredentials? {
        val deviceId = prefs.getString(KEY_DEVICE_ID, null) ?: return null
        val deviceName = prefs.getString(KEY_DEVICE_NAME, null) ?: return null
        val baseUrl = prefs.getString(KEY_BASE_URL, null) ?: return null
        val enc = prefs.getString(KEY_ENCRYPTED_SECRET, null) ?: return null
        val secret = runCatching { decrypt(enc) }.getOrNull() ?: return null
        return CompanionCredentials(
            deviceId = deviceId,
            deviceName = deviceName,
            sharedSecret = secret,
            baseUrl = baseUrl,
            pinnedCertSha256 = prefs.getString(KEY_PINNED_CERT, null),
        )
    }

    fun clearCredentials() {
        prefs.edit()
            .remove(KEY_DEVICE_NAME)
            .remove(KEY_BASE_URL)
            .remove(KEY_PINNED_CERT)
            .remove(KEY_ENCRYPTED_SECRET)
            .apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        val iv = combined.copyOfRange(0, GCM_IV_BYTES)
        val ciphertext = combined.copyOfRange(GCM_IV_BYTES, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    companion object {
        private const val PREFS_NAME = "jarvis_companion_creds"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "jarvis_companion_hmac_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128

        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_PINNED_CERT = "pinned_cert_sha256"
        private const val KEY_ENCRYPTED_SECRET = "encrypted_shared_secret"
    }
}
