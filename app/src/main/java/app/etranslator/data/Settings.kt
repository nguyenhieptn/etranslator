package app.etranslator.data

import android.content.Context
import androidx.annotation.StringRes
import app.etranslator.R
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
enum class Engine(@StringRes val label: Int) { LIVE_TRANSLATE(R.string.engine_live), AUDIO_REALTIME(R.string.engine_audio) }

/** Ngôn ngữ có speech output mà app hỗ trợ: mã -> tên hiển thị. */
val LANGUAGES = listOf("vi" to R.string.lang_vi, "zh" to R.string.lang_zh, "en" to R.string.lang_en)

/** Tên ngôn ngữ theo giao diện hiện tại; mã lạ (vd. "th" từ bộ nhận diện) hiện nguyên mã. */
fun langName(context: Context, code: String): String =
    LANGUAGES.firstOrNull { it.first == code }?.second?.let(context::getString) ?: code

enum class Region(@StringRes val label: Int, val maasHost: String, val legacyHost: String) {
    SINGAPORE(R.string.region_sg, "ap-southeast-1.maas.aliyuncs.com", "dashscope-intl.aliyuncs.com"),
    BEIJING(R.string.region_bj, "cn-beijing.maas.aliyuncs.com", "dashscope.aliyuncs.com"),
}

enum class MicSource(@StringRes val label: Int) { PHONE(R.string.mic_phone), HEADSET(R.string.mic_headset) }

enum class Output(@StringRes val label: Int) { HEADPHONE(R.string.out_headphone), SPEAKER(R.string.out_speaker) }

/** Cỡ chữ phần bản dịch trên màn chính. */
enum class TextSize(@StringRes val label: Int, val scale: Float) {
    SMALL(R.string.text_small, 0.85f), MEDIUM(R.string.text_medium, 1f), LARGE(R.string.text_large, 1.2f),
    XLARGE(R.string.text_xlarge, 1.45f),
}

/** Văn phong (chỉ Audio Realtime dùng được: LiveTranslate không nhận chỉ dẫn văn bản). */
enum class Style(@StringRes val label: Int) { FORMAL(R.string.style_formal), CASUAL(R.string.style_casual) }

data class AppSettings(
    /** Key Model Studio trả theo lượng dùng (sk-...) cho LiveTranslate. */
    val liveKey: String = "",
    /** Key gói Token Plan (sk-sp-...) cho Audio Realtime. */
    val audioKey: String = "",
    val region: Region = Region.SINGAPORE,
    val workspaceId: String = "",
    val customUrl: String = "",
    val model: String = DEFAULT_MODEL,
    val myLang: String = "vi",
    val theirLang: String = "zh",
    val voice: String = "Tina",
    val voiceClone: Boolean = false,
    val showSource: Boolean = true,
    /** Hiện pinyin dưới chữ Hán trong bản ghi (để học). */
    val showPinyin: Boolean = true,
    val clientVad: Boolean = true,
    /** VAD bằng mô hình Silero (nhận ra giọng người) thay vì theo âm lượng. */
    val neuralVad: Boolean = true,
    /** Bộ khử ồn có sẵn của Android trên luồng thu. Có thể làm nhỏ giọng người ở xa. */
    val noiseSuppressor: Boolean = false,
    /** Lớp 2: nhận diện ngôn ngữ nói trên máy, không gửi câu đã ở ngôn ngữ đích (tiết kiệm token). */
    val edgeLangId: Boolean = true,
    /** Lớp 1: ẩn và tắt tiếng bản dịch của câu gốc đã ở ngôn ngữ đích (theo chữ phiên âm). */
    val hideSameLang: Boolean = true,
    val micSource: MicSource = MicSource.PHONE,
    val output: Output = Output.HEADPHONE,
    val meToSpeaker: Boolean = true,
    /** Nút "Nói" ở tab Nghe: micro thu tiếng tôi và nơi phát bản dịch cho người đối diện. */
    val speakMic: MicSource = MicSource.HEADSET,
    val speakOutput: Output = Output.SPEAKER,
    val engine: Engine = Engine.LIVE_TRANSLATE,
    val audioModel: String = DEFAULT_AUDIO_MODEL,
    val audioVoice: String = "",
    val style: Style = Style.FORMAL,
    /** Lĩnh vực dịch đang chọn (id trong [Glossary]). */
    val domain: String = Glossary.DEFAULT_DOMAIN,
    val textSize: TextSize = TextSize.MEDIUM,
    /** Gỡ lỗi: ghi âm thanh vào cổng ngôn ngữ + chữ câu gốc/bản dịch vào files/debug (xem diag/DebugRecorder). */
    val debugRecord: Boolean = false,
) {
    /** Key của engine đang dùng. */
    val apiKey: String get() = if (engine == Engine.AUDIO_REALTIME) audioKey else liveKey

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
        // Bản cũ chỉ có 1 key (api_key_enc): chuyển sang đúng ô theo dạng key.
        val legacy = prefs.getString("api_key_enc", null)?.let(KeyVault::decrypt).orEmpty()
        val legacyAudio = legacy.startsWith("sk-sp-")
        return AppSettings(
            liveKey = prefs.getString("live_key_enc", null)?.let(KeyVault::decrypt)
                ?: legacy.takeIf { !legacyAudio }.orEmpty(),
            audioKey = prefs.getString("audio_key_enc", null)?.let(KeyVault::decrypt)
                ?: legacy.takeIf { legacyAudio }.orEmpty(),
            region = runCatching { Region.valueOf(prefs.getString("region", null)!!) }.getOrDefault(d.region),
            workspaceId = prefs.getString("workspace_id", d.workspaceId)!!,
            customUrl = prefs.getString("custom_url", d.customUrl)!!,
            model = prefs.getString("model", d.model)!!,
            myLang = prefs.getString("my_lang", d.myLang)!!,
            theirLang = prefs.getString("their_lang", d.theirLang)!!,
            voice = prefs.getString("voice", d.voice)!!,
            voiceClone = prefs.getBoolean("voice_clone", d.voiceClone),
            showSource = prefs.getBoolean("show_source", d.showSource),
            showPinyin = prefs.getBoolean("show_pinyin", d.showPinyin),
            clientVad = prefs.getBoolean("client_vad", d.clientVad),
            neuralVad = prefs.getBoolean("neural_vad", d.neuralVad),
            noiseSuppressor = prefs.getBoolean("noise_suppressor", d.noiseSuppressor),
            edgeLangId = prefs.getBoolean("edge_lang_id", d.edgeLangId),
            hideSameLang = prefs.getBoolean("hide_same_lang", d.hideSameLang),
            micSource = runCatching { MicSource.valueOf(prefs.getString("mic_source", null)!!) }.getOrDefault(d.micSource),
            output = runCatching { Output.valueOf(prefs.getString("output", null)!!) }.getOrDefault(d.output),
            meToSpeaker = prefs.getBoolean("me_to_speaker", d.meToSpeaker),
            speakMic = runCatching { MicSource.valueOf(prefs.getString("speak_mic", null)!!) }.getOrDefault(d.speakMic),
            speakOutput = runCatching { Output.valueOf(prefs.getString("speak_output", null)!!) }.getOrDefault(d.speakOutput),
            engine = runCatching { Engine.valueOf(prefs.getString("engine", null)!!) }.getOrDefault(d.engine),
            audioModel = prefs.getString("audio_model", d.audioModel)!!,
            audioVoice = prefs.getString("audio_voice", d.audioVoice)!!,
            style = runCatching { Style.valueOf(prefs.getString("style", null)!!) }.getOrDefault(d.style),
            domain = prefs.getString("domain", d.domain)!!,
            textSize = runCatching { TextSize.valueOf(prefs.getString("text_size", null)!!) }.getOrDefault(d.textSize),
            debugRecord = prefs.getBoolean("debug_record", d.debugRecord),
        )
    }

    fun save(s: AppSettings) {
        prefs.edit()
            .remove("api_key_enc")
            .putString("live_key_enc", if (s.liveKey.isBlank()) null else KeyVault.encrypt(s.liveKey.trim()))
            .putString("audio_key_enc", if (s.audioKey.isBlank()) null else KeyVault.encrypt(s.audioKey.trim()))
            .putString("region", s.region.name)
            .putString("workspace_id", s.workspaceId.trim())
            .putString("custom_url", s.customUrl.trim())
            .putString("model", s.model.trim().ifEmpty { DEFAULT_MODEL })
            .putString("my_lang", s.myLang)
            .putString("their_lang", s.theirLang)
            .putString("voice", s.voice.trim().ifEmpty { "Tina" })
            .putBoolean("voice_clone", s.voiceClone)
            .putBoolean("show_source", s.showSource)
            .putBoolean("show_pinyin", s.showPinyin)
            .putBoolean("client_vad", s.clientVad)
            .putBoolean("neural_vad", s.neuralVad)
            .putBoolean("noise_suppressor", s.noiseSuppressor)
            .putBoolean("edge_lang_id", s.edgeLangId)
            .putBoolean("hide_same_lang", s.hideSameLang)
            .putString("mic_source", s.micSource.name)
            .putString("output", s.output.name)
            .putBoolean("me_to_speaker", s.meToSpeaker)
            .putString("speak_mic", s.speakMic.name)
            .putString("speak_output", s.speakOutput.name)
            .putString("engine", s.engine.name)
            .putString("audio_model", s.audioModel.trim().ifEmpty { DEFAULT_AUDIO_MODEL })
            .putString("audio_voice", s.audioVoice.trim())
            .putString("style", s.style.name)
            .putString("domain", s.domain)
            .putString("text_size", s.textSize.name)
            .putBoolean("debug_record", s.debugRecord)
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
