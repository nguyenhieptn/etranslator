package app.etranslator.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Nơi lưu của các lớp dùng chung (shared) trên Android. */
class PrefsKeyValue(private val prefs: SharedPreferences) : KeyValue {
    override fun string(key: String): String? = prefs.getString(key, null)
    override fun bool(key: String): Boolean? = if (prefs.contains(key)) prefs.getBoolean(key, false) else null
    override fun put(key: String, value: String?) = prefs.edit().putString(key, value).apply()
    override fun put(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()
}

fun SettingsStore(context: Context) = SettingsStore(
    PrefsKeyValue(context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)), KeyVault,
)

/** Bảng thuật ngữ đã sửa: files/glossary.json. */
fun GlossaryStore(context: Context): GlossaryStore {
    val file = File(context.applicationContext.filesDir, "glossary.json")
    return GlossaryStore(
        read = { runCatching { file.readText() }.getOrNull() },
        write = {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(it)
            tmp.renameTo(file)
        },
    )
}

/** Mã hóa API key bằng khóa AES-GCM nằm trong Android Keystore (khóa không rời khỏi thiết bị). */
internal object KeyVault : Cipherer {
    private const val ALIAS = "etranslator_api_key"
    private const val TRANSFORM = "AES/GCM/NoPadding"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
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

    override fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val ct = cipher.doFinal(plain.toByteArray())
        return Base64.encodeToString(cipher.iv + ct, Base64.NO_WRAP)
    }

    override fun decrypt(stored: String): String? = runCatching {
        val raw = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
        String(cipher.doFinal(raw, 12, raw.size - 12))
    }.getOrNull()
}
