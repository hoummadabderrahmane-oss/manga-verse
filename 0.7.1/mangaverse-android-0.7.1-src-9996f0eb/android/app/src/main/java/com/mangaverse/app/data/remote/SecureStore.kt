package com.mangaverse.app.data.remote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class StoredTokens(val accessToken: String, val refreshToken: String)

/**
 * Where the access and refresh tokens live. Tokens are secrets: they never go into a plain
 * preference file and never into the database.
 */
interface SecureStore {
    fun readTokens(): StoredTokens?
    fun writeTokens(tokens: StoredTokens)
    fun clearTokens()
}

/** JVM-only stand-in used by tests and previews. Nothing is encrypted; never used by the app. */
class MemorySecureStore(initial: StoredTokens? = null) : SecureStore {
    private var tokens: StoredTokens? = initial
    override fun readTokens(): StoredTokens? = tokens
    override fun writeTokens(tokens: StoredTokens) { this.tokens = tokens }
    override fun clearTokens() { tokens = null }
}

/**
 * Real storage: an AES-256-GCM key that lives in the Android Keystore (hardware-backed where the
 * device has it) and a ciphertext blob in SharedPreferences. The key never leaves the Keystore, so
 * a copied preference file is useless without the device.
 *
 * Not exercised by the JVM unit tests: Robolectric has no AndroidKeyStore provider, so the tests
 * use MemorySecureStore. This class has only been compiled, not run.
 */
class KeystoreSecureStore(context: Context) : SecureStore {
    private val prefs = context.applicationContext.getSharedPreferences("mangaverse.secure", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    override fun readTokens(): StoredTokens? = runCatching {
        val blob = prefs.getString(KEY_BLOB, null) ?: return null
        val parts = blob.split(":")
        if (parts.size != 2) return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
        val json = JSONObject(String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8))
        StoredTokens(json.getString("access"), json.getString("refresh"))
    }.getOrNull()

    override fun writeTokens(tokens: StoredTokens) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val plain = JSONObject().put("access", tokens.accessToken).put("refresh", tokens.refreshToken)
            .toString().toByteArray(Charsets.UTF_8)
        val blob = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(cipher.doFinal(plain), Base64.NO_WRAP)
        prefs.edit().putString(KEY_BLOB, blob).apply()
    }

    override fun clearTokens() { prefs.edit().remove(KEY_BLOB).apply() }

    private companion object {
        const val ALIAS = "mangaverse.tokens"
        const val KEY_BLOB = "tokens"
    }
}
