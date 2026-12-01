package app.etranslator.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

const val DEFAULT_MODEL = "qwen3.8-livetranslate-flash-realtime"
const val DEFAULT_AUDIO_MODEL = "qwen-audio-3.0-realtime-plus"
const val TOKEN_PLAN_URL = "wss://token-plan.maas.qwencloudapi.com/api-ws/v1/realtime"

/**
 * LIVE_TRANSLATE: model dịch chuyên dụng (key Model Studio trả theo lượng dùng).
 * AUDIO_REALTIME: model hội thoại giọng nói của gói Token Plan, được ra lệnh làm phiên dịch, dịch theo từng câu.
 */
enum class Engine(val label: String) { LIVE_TRANSLATE("LiveTranslate"), AUDIO_REALTIME("Audio Realtime (Token Plan)") }

/** Ngôn ngữ có speech output mà app hỗ trợ: mã -> tên hiển thị. */
val LANGUAGES = listOf("vi" to "Việt", "zh" to "Trung", "en" to "Anh")

fun langName(code: String) = LANGUAGES.firstOrNull { it.first == code }?.second ?: code

enum class Region(val label: String, val maasHost: String, val legacyHost: String) {
    SINGAPORE("Singapore", "ap-southeast-1.maas.aliyuncs.com", "dashscope-intl.aliyuncs.com"),
    BEIJING("Bắc Kinh", "cn-beijing.maas.aliyuncs.com", "dashscope.aliyuncs.com"),
}

enum class MicSource(val label: String) { PHONE("Điện thoại"), HEADSET("Tai nghe") }

enum class Output(val label: String) { HEADPHONE("Tai nghe"), SPEAKER("Loa ngoài") }

data class AppSettings(
    val apiKey: String = "",
    val region: Region = Region.SINGAPORE,
    val workspaceId: String = "",
    val customUrl: String = "",
    val model: String = DEFAULT_MODEL,
    val myLang: String = "vi",
    val theirLang: String = "zh",
    val voice: String = "Tina",
    val voiceClone: Boolean = false,
    val showSource: Boolean = true,
    val clientVad: Boolean = true,
    val micSource: MicSource = MicSource.PHONE,
    val output: Output = Output.HEADPHONE,
    val meToSpeaker: Boolean = true,
    val engine: Engine = Engine.LIVE_TRANSLATE,
    val audioModel: String = DEFAULT_AUDIO_MODEL,
    val audioVoice: String = "",
) {
    /** URL tùy chỉnh > URL theo Workspace ID > host dashscope chung của region. */
    /** Chiều [me]=true (tôi nói) hay false (họ nói) có phát ra loa ngoài không. */
    fun toSpeaker(me: Boolean) = output == Output.SPEAKER || (me && meToSpeaker)

    fun realtimeUrl(): String {
        val audio = engine == Engine.AUDIO_REALTIME
        val base = customUrl.trim().ifEmpty {
            if (audio) TOKEN_PLAN_URL else {
                val ws = workspaceId.trim()
                val host = if (ws.isNotEmpty()) "$ws.${region.maasHost}" else region.legacyHost
                "wss://$host/api-ws/v1/realtime"
            }
        }
        if ("model=" in base) return base
        val sep = if ('?' in base) "&" else "?"
        val name = if (audio) audioModel.trim().ifEmpty { DEFAULT_AUDIO_MODEL } else model.trim().ifEmpty { DEFAULT_MODEL }
        return base + sep + "model=" + name
    }
}

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            apiKey = prefs.getString("api_key_enc", null)?.let(KeyVault::decrypt).orEmpty(),
            region = runCatching { Region.valueOf(prefs.getString("region", null)!!) }.getOrDefault(d.region),
            workspaceId = prefs.getString("workspace_id", d.workspaceId)!!,
            customUrl = prefs.getString("custom_url", d.customUrl)!!,
            model = prefs.getString("model", d.model)!!,
            myLang = prefs.getString("my_lang", d.myLang)!!,
            theirLang = prefs.getString("their_lang", d.theirLang)!!,
            voice = prefs.getString("voice", d.voice)!!,
            voiceClone = prefs.getBoolean("voice_clone", d.voiceClone),
            showSource = prefs.getBoolean("show_source", d.showSource),
            clientVad = prefs.getBoolean("client_vad", d.clientVad),
            micSource = runCatching { MicSource.valueOf(prefs.getString("mic_source", null)!!) }.getOrDefault(d.micSource),
            output = runCatching { Output.valueOf(prefs.getString("output", null)!!) }.getOrDefault(d.output),
            meToSpeaker = prefs.getBoolean("me_to_speaker", d.meToSpeaker),
            engine = runCatching { Engine.valueOf(prefs.getString("engine", null)!!) }.getOrDefault(d.engine),
            audioModel = prefs.getString("audio_model", d.audioModel)!!,
            audioVoice = prefs.getString("audio_voice", d.audioVoice)!!,
        )
    }

    fun save(s: AppSettings) {
        prefs.edit()
            .putString("api_key_enc", if (s.apiKey.isBlank()) null else KeyVault.encrypt(s.apiKey.trim()))
            .putString("region", s.region.name)
            .putString("workspace_id", s.workspaceId.trim())
            .putString("custom_url", s.customUrl.trim())
            .putString("model", s.model.trim().ifEmpty { DEFAULT_MODEL })
            .putString("my_lang", s.myLang)
            .putString("their_lang", s.theirLang)
            .putString("voice", s.voice.trim().ifEmpty { "Tina" })
            .putBoolean("voice_clone", s.voiceClone)
            .putBoolean("show_source", s.showSource)
            .putBoolean("client_vad", s.clientVad)
            .putString("mic_source", s.micSource.name)
            .putString("output", s.output.name)
            .putBoolean("me_to_speaker", s.meToSpeaker)
            .putString("engine", s.engine.name)
            .putString("audio_model", s.audioModel.trim().ifEmpty { DEFAULT_AUDIO_MODEL })
            .putString("audio_voice", s.audioVoice.trim())
            .apply()
    }
}

/** Mã hóa API key bằng khóa AES-GCM nằm trong Android Keystore (khóa không rời khỏi thiết bị). */
private object KeyVault {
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

    fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val ct = cipher.doFinal(plain.toByteArray())
        return Base64.encodeToString(cipher.iv + ct, Base64.NO_WRAP)
    }

    fun decrypt(stored: String): String? = runCatching {
        val raw = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
        String(cipher.doFinal(raw, 12, raw.size - 12))
    }.getOrNull()
}
