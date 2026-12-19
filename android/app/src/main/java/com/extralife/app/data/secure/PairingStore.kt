package com.extralife.app.data.secure

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
data class Endpoint(val type: String, val url: String, val pinned: Boolean)

/** Datos de vinculación con el PC. El token se guarda cifrado con una clave del Android Keystore. */
@Serializable
data class Pairing(
    val serverId: String,
    val serverName: String,
    val fingerprint: String,
    val endpoints: List<Endpoint>,
    val deviceId: String,
    val token: String,
    val folderName: String = "",
)

class PairingStore(context: Context) {

    private val prefs = context.getSharedPreferences("pairing", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): Pairing? {
        val enc = prefs.getString(KEY, null) ?: return null.also { android.util.Log.i("ExtraLife", "Sin vinculación guardada") }
        return runCatching { json.decodeFromString(Pairing.serializer(), decrypt(enc)) }
            .onFailure { android.util.Log.e("ExtraLife", "No se pudo leer la vinculación guardada", it) }
            .getOrNull()
    }

    fun save(p: Pairing) {
        // commit(): la vinculación debe quedar en disco antes de seguir (no se puede perder si el proceso muere)
        prefs.edit().putString(KEY, encrypt(json.encodeToString(Pairing.serializer(), p))).commit()
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.iv + c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(enc: String): String {
        val all = Base64.decode(enc, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))
        return String(c.doFinal(all, 12, all.size - 12), Charsets.UTF_8)
    }

    private companion object {
        const val KEY = "pairing"
        const val ALIAS = "extralife-pairing"
    }
}
