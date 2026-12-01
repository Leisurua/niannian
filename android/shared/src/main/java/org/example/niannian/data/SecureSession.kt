package org.example.niannian.data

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

interface SessionStore {
    fun load(): JSONObject
    fun save(value: JSONObject)
    fun clear()
    fun developerOrigin(): String? = null
    fun setDeveloperOrigin(value: String) = Unit
}

class SecureSession(context: Context, storageName: String = "niannian-session", private val onClear: () -> Unit = {}) : SessionStore {
    private val preferences = context.getSharedPreferences(storageName, Context.MODE_PRIVATE)

    private val connection = context.getSharedPreferences("niannian-debug-connection", Context.MODE_PRIVATE)

    override fun developerOrigin(): String? = connection.getString("origin", null)
    override fun setDeveloperOrigin(value: String) {
        check(connection.edit().putString("origin", value).commit()) { "无法保存连接设置。" }
    }

    private val associatedData = context.packageName.toByteArray(Charsets.UTF_8)
    private val alias = "$storageName-key"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }

    @Synchronized override fun load(): JSONObject {
        val encrypted = preferences.getString("encrypted", null) ?: return JSONObject()
        return try {
            val parts = encrypted.split('.')
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
            cipher.updateAAD(associatedData)
            JSONObject(String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8))
        } catch (_: Exception) {
            clear()
            JSONObject()
        }
    }

    @Synchronized override fun save(value: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(associatedData)
        val encrypted = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + "." +
            Base64.encodeToString(cipher.doFinal(value.toString().toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        check(preferences.edit().putString("encrypted", encrypted).commit()) { "无法安全保存登录状态，请重试。" }
    }

    @Synchronized override fun clear() {
        try { onClear() }
        finally { check(preferences.edit().clear().commit()) { "无法清除本机登录状态，请重试。" } }
    }
}
