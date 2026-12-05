package com.lungan.noteapp.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps the Gemini API key on this device only, encrypted with an Android Keystore key
 * (AES-GCM; the key material never leaves the secure hardware).
 */
class ApiKeyStore(context: Context) {
    private val prefs = context.getSharedPreferences("gemini_secure", Context.MODE_PRIVATE)
    private val _key = MutableStateFlow(load())
    val key: StateFlow<String?> = _key

    val hasKey get() = !_key.value.isNullOrBlank()

    fun save(value: String?) {
        val v = value?.trim()?.takeIf { it.isNotEmpty() }
        if (v == null) {
            prefs.edit().remove(DATA).apply()
        } else {
            val c = Cipher.getInstance(TRANSFORM)
            c.init(Cipher.ENCRYPT_MODE, secret())
            val enc = c.doFinal(v.toByteArray(Charsets.UTF_8))
            prefs.edit().putString(DATA, Base64.encodeToString(c.iv + enc, Base64.NO_WRAP)).apply()
        }
        _key.value = v
    }

    private fun load(): String? = runCatching {
        val raw = prefs.getString(DATA, null) ?: return null
        val bytes = Base64.decode(raw, Base64.NO_WRAP)
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        String(c.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
    }.getOrNull()

    private fun secret(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build())
        return gen.generateKey()
    }

    private companion object {
        const val ALIAS = "noteapp_gemini_key"
        const val DATA = "key"
        const val TRANSFORM = "AES/GCM/NoPadding"
    }
}
