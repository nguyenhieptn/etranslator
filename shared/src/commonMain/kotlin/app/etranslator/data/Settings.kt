package app.etranslator.data

import app.etranslator.text.S
import app.etranslator.text.text

const val DEFAULT_MODEL = "qwen3.8-livetranslate-flash-realtime"
const val DEFAULT_AUDIO_MODEL = "qwen-audio-3.0-realtime-plus"
const val TOKEN_PLAN_URL = "wss://token-plan.maas.qwencloudapi.com/api-ws/v1/realtime"

/**
 * LIVE_TRANSLATE: model dịch chuyên dụng (key Model Studio trả theo lượng dùng).
 * AUDIO_REALTIME: model hội thoại giọng nói của gói Token Plan, được ra lệnh làm phiên dịch, dịch theo từng câu.
 */
enum class Engine(val label: S) { LIVE_TRANSLATE(S.engine_live), AUDIO_REALTIME(S.engine_audio) }

/** Ngôn ngữ có speech output mà app hỗ trợ: mã -> tên hiển thị. */
val LANGUAGES = listOf("vi" to S.lang_vi, "zh" to S.lang_zh, "en" to S.lang_en)

/** Tên ngôn ngữ theo ngôn ngữ giao diện [lang]; mã lạ (vd. "th" từ bộ nhận diện) hiện nguyên mã. */
fun langName(lang: String, code: String): String =
    LANGUAGES.firstOrNull { it.first == code }?.second?.text(lang) ?: code

enum class Region(val label: S, val maasHost: String, val legacyHost: String) {
    SINGAPORE(S.region_sg, "ap-southeast-1.maas.aliyuncs.com", "dashscope-intl.aliyuncs.com"),
    BEIJING(S.region_bj, "cn-beijing.maas.aliyuncs.com", "dashscope.aliyuncs.com"),
}

enum class MicSource(val label: S) { PHONE(S.mic_phone), HEADSET(S.mic_headset) }

enum class Output(val label: S) { HEADPHONE(S.out_headphone), SPEAKER(S.out_speaker) }

/** Cỡ chữ phần bản dịch trên màn chính. */
enum class TextSize(val label: S, val scale: Float) {
    SMALL(S.text_small, 0.85f), MEDIUM(S.text_medium, 1f), LARGE(S.text_large, 1.2f),
    XLARGE(S.text_xlarge, 1.45f),
}

/** Văn phong (chỉ Audio Realtime dùng được: LiveTranslate không nhận chỉ dẫn văn bản). */
enum class Style(val label: S) { FORMAL(S.style_formal), CASUAL(S.style_casual) }

/** Các lựa chọn của người dùng. Trên iPhone một số mục không dùng (key gõ tay, micro tai nghe, khử ồn của Android). */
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
    /** Nút "Nói": micro thu tiếng tôi và nơi phát bản dịch cho người đối diện. */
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

/** Nơi lưu các lựa chọn nhỏ: SharedPreferences trên Android, NSUserDefaults trên iOS. Giá trị null = xóa khóa. */
interface KeyValue {
    fun string(key: String): String?
    fun bool(key: String): Boolean?
    fun put(key: String, value: String?)
    fun put(key: String, value: Boolean)
}

/** Mã hóa chuỗi bí mật trước khi ghi vào [KeyValue] (Android Keystore). */
interface Cipherer {
    fun encrypt(plain: String): String
    fun decrypt(stored: String): String?
}

/** [vault] null (iOS): không có ô nhập API key, key lấy từ tài khoản expanda. */
class SettingsStore(private val kv: KeyValue, private val vault: Cipherer? = null) {
    private inline fun <reified E : Enum<E>> enum(key: String, default: E): E =
        kv.string(key)?.let { v -> enumValues<E>().firstOrNull { it.name == v } } ?: default

    fun load(): AppSettings {
        val d = AppSettings()
        // Bản cũ chỉ có 1 key (api_key_enc): chuyển sang đúng ô theo dạng key.
        val legacy = kv.string("api_key_enc")?.let { vault?.decrypt(it) }.orEmpty()
        val legacyAudio = legacy.startsWith("sk-sp-")
        return AppSettings(
            liveKey = kv.string("live_key_enc")?.let { vault?.decrypt(it) } ?: legacy.takeIf { !legacyAudio }.orEmpty(),
            audioKey = kv.string("audio_key_enc")?.let { vault?.decrypt(it) } ?: legacy.takeIf { legacyAudio }.orEmpty(),
            region = enum("region", d.region),
            workspaceId = kv.string("workspace_id") ?: d.workspaceId,
            customUrl = kv.string("custom_url") ?: d.customUrl,
            model = kv.string("model") ?: d.model,
            myLang = kv.string("my_lang") ?: d.myLang,
            theirLang = kv.string("their_lang") ?: d.theirLang,
            voice = kv.string("voice") ?: d.voice,
            voiceClone = kv.bool("voice_clone") ?: d.voiceClone,
            showSource = kv.bool("show_source") ?: d.showSource,
            showPinyin = kv.bool("show_pinyin") ?: d.showPinyin,
            clientVad = kv.bool("client_vad") ?: d.clientVad,
            neuralVad = kv.bool("neural_vad") ?: d.neuralVad,
            noiseSuppressor = kv.bool("noise_suppressor") ?: d.noiseSuppressor,
            edgeLangId = kv.bool("edge_lang_id") ?: d.edgeLangId,
            hideSameLang = kv.bool("hide_same_lang") ?: d.hideSameLang,
            micSource = enum("mic_source", d.micSource),
            output = enum("output", d.output),
            speakMic = enum("speak_mic", d.speakMic),
            speakOutput = enum("speak_output", d.speakOutput),
            engine = enum("engine", d.engine),
            audioModel = kv.string("audio_model") ?: d.audioModel,
            audioVoice = kv.string("audio_voice") ?: d.audioVoice,
            style = enum("style", d.style),
            domain = kv.string("domain") ?: d.domain,
            textSize = enum("text_size", d.textSize),
            debugRecord = kv.bool("debug_record") ?: d.debugRecord,
        )
    }

    fun save(s: AppSettings) {
        if (vault != null) {
            kv.put("api_key_enc", null)
            kv.put("live_key_enc", s.liveKey.trim().ifEmpty { null }?.let(vault::encrypt))
            kv.put("audio_key_enc", s.audioKey.trim().ifEmpty { null }?.let(vault::encrypt))
        }
        kv.put("region", s.region.name)
        kv.put("workspace_id", s.workspaceId.trim())
        kv.put("custom_url", s.customUrl.trim())
        kv.put("model", s.model.trim().ifEmpty { DEFAULT_MODEL })
        kv.put("my_lang", s.myLang)
        kv.put("their_lang", s.theirLang)
        kv.put("voice", s.voice.trim().ifEmpty { "Tina" })
        kv.put("voice_clone", s.voiceClone)
        kv.put("show_source", s.showSource)
        kv.put("show_pinyin", s.showPinyin)
        kv.put("client_vad", s.clientVad)
        kv.put("neural_vad", s.neuralVad)
        kv.put("noise_suppressor", s.noiseSuppressor)
        kv.put("edge_lang_id", s.edgeLangId)
        kv.put("hide_same_lang", s.hideSameLang)
        kv.put("mic_source", s.micSource.name)
        kv.put("output", s.output.name)
        kv.put("speak_mic", s.speakMic.name)
        kv.put("speak_output", s.speakOutput.name)
        kv.put("engine", s.engine.name)
        kv.put("audio_model", s.audioModel.trim().ifEmpty { DEFAULT_AUDIO_MODEL })
        kv.put("audio_voice", s.audioVoice.trim())
        kv.put("style", s.style.name)
        kv.put("domain", s.domain)
        kv.put("text_size", s.textSize.name)
        kv.put("debug_record", s.debugRecord)
    }
}
