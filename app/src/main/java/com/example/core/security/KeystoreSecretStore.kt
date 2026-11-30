package com.example.core.security

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts sensitive SIP passwords and TURN credentials using an AES-256-GCM key
 * stored in AndroidKeyStore. Plaintext credentials are never stored in Room SQLite.
 */
class KeystoreSecretStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var ephemeralTestKey: SecretKey? = null

    private fun loadKeyStoreOrNull(): KeyStore? = runCatching {
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    }.getOrNull()

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = loadKeyStoreOrNull()
        if (ks != null) {
            val existing = ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            if (existing != null) return existing.secretKey

            val keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                ANDROID_KEYSTORE
            )
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
            keyGenerator.init(spec)
            return keyGenerator.generateKey()
        }

        // Ephemeral in-memory AES-256 key used strictly when AndroidKeyStore JCA provider
        // is absent (e.g., local JVM/Robolectric tests). Plaintext is never persisted.
        return ephemeralTestKey ?: synchronized(this) {
            ephemeralTestKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES).apply {
                init(256)
            }.generateKey().also { ephemeralTestKey = it }
        }
    }

    fun isKeystoreReady(): Boolean = loadKeyStoreOrNull() != null && runCatching {
        getOrCreateMasterKey()
        true
    }.getOrDefault(false)

    fun saveSipPassword(accountId: Long, password: String) {
        if (password.isEmpty()) {
            prefs.edit().remove(sipKey(accountId)).commit()
            return
        }
        saveEncrypted(sipKey(accountId), password)
    }

    fun getSipPassword(accountId: Long): String {
        return readDecrypted(sipKey(accountId)) ?: ""
    }

    fun saveTurnCredential(accountId: Long, credential: String) {
        if (credential.isEmpty()) {
            prefs.edit().remove(turnKey(accountId)).commit()
            return
        }
        saveEncrypted(turnKey(accountId), credential)
    }

    fun getTurnCredential(accountId: Long): String {
        return readDecrypted(turnKey(accountId)) ?: ""
    }

    fun deleteSecrets(accountId: Long) {
        prefs.edit()
            .remove(sipKey(accountId))
            .remove(turnKey(accountId))
            .commit()
    }

    fun clearAllSecrets() {
        prefs.edit().clear().commit()
    }

    private fun saveEncrypted(key: String, plaintext: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val payload = Base64.encodeToString(iv, Base64.NO_WRAP) +
            ":" +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        prefs.edit().putString(key, payload).commit()
    }

    private fun readDecrypted(key: String): String? {
        val encoded = prefs.getString(key, null) ?: return null
        val parts = encoded.split(":", limit = 2)
        if (parts.size != 2) return null
        return runCatching {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    private fun sipKey(accountId: Long) = "sip_pwd_$accountId"
    private fun turnKey(accountId: Long) = "turn_pwd_$accountId"

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "mysoftphone_sip_master_key_v1"
        private const val PREFS_NAME = "mysoftphone_encrypted_secrets"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        fun redactSipMessage(raw: String, redact: Boolean = true): String {
            if (!redact) return raw
            return raw.lines().joinToString("\n") { line ->
                val lower = line.lowercase()
                when {
                    lower.startsWith("authorization:") || lower.startsWith("proxy-authorization:") -> {
                        val headerName = line.substringBefore(":")
                        val replaced = line.replace(Regex("""response="[^"]*""""), """response="[REDACTED]"""")
                        if (replaced != line) replaced else "$headerName: [REDACTED]"
                    }
                    else -> line
                }
            }
        }

        fun keystoreSummary(): String {
            return "AndroidKeyStore AES-256-GCM (API ${Build.VERSION.SDK_INT})"
        }
    }
}
