package app.etranslator.qwen

import android.content.Context
import android.os.SystemClock
import app.etranslator.R
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.atomic.AtomicInteger

enum class Link { CONNECTING, READY, RETRYING }

/** [chat]=true: model hội thoại (qwen-audio realtime) được ra lệnh làm phiên dịch, app tự chốt từng câu. */
data class SessionConfig(
    val targetLang: String,
    val voice: String,
    val voiceClone: Boolean,
    val chat: Boolean = false,
    /** Thuật ngữ nguồn -> đích của lĩnh vực đang chọn (LiveTranslate: corpus.phrases; chat: trong instructions). */
    val phrases: Map<String, String> = emptyMap(),
    /** Mô tả lĩnh vực (chỉ chat dùng). */
    val domain: String = "",
    /** Văn phong trang trọng (chỉ chat dùng). */
    val formal: Boolean = true,
)

/** Token cộng dồn của một kết nối (server báo giá trị cộng dồn trong mỗi response.done). */
data class Usage(val audioIn: Long = 0, val audioOut: Long = 0, val textOut: Long = 0) {
    operator fun plus(o: Usage) = Usage(audioIn + o.audioIn, audioOut + o.audioOut, textOut + o.textOut)

    /** Giá Singapore: audio in 7.5, audio out 30, text out 20 USD / 1M token. */
    val usd: Double get() = (audioIn * 7.5 + audioOut * 30.0 + textOut * 20.0) / 1_000_000
}

/**
 * Một session dịch một chiều tới qwen3.8-livetranslate-flash-realtime, tự kết nối lại khi rớt.
 * Giao thức 3.8 (KHÔNG dùng field/event của 3.5):
 *   session.created -> gửi session.update -> chờ session.updated -> input_audio_buffer.append ...
 *   -> session.finish -> chờ session.finished -> đóng.
 */
class QwenSession(
    /** Chỉ để lấy chuỗi thông báo lỗi theo ngôn ngữ giao diện. */
    private val context: Context,
    private val http: OkHttpClient,
    private val url: String,
    private val apiKey: String,
    private val config: SessionConfig,
    private val scope: CoroutineScope,
    private val listener: Listener,
) {
    interface Listener {
        fun onLink(link: Link)
        /** final=false: [text] là đoạn nối thêm; final=true: [text] là toàn văn. */
        fun onSourceText(itemId: String, text: String, final: Boolean)
        fun onTranslationText(itemId: String, text: String, final: Boolean)
        fun onPair(translationItemId: String, sourceItemId: String)
        /** [itemId]: item bản dịch chứa audio này (nếu server gửi kèm). */
        fun onAudio(itemId: String?, pcm24k: ByteArray)
        fun onUsage(total: Usage)
        fun onError(message: String, fatal: Boolean)
    }

    private val json = Json { ignoreUnknownKeys = true }
    private var job: Job? = null
    @Volatile private var socket: WebSocket? = null
    @Volatile private var ready = false
    @Volatile private var finished: CompletableDeferred<Unit>? = null
    private var banked = Usage()
    private val pending = AtomicInteger() // số khối 100 ms đã gửi mà chưa chốt (chỉ dùng khi chat)
    @Volatile private var responseActive = false
    /** Đã có câu chốt trong lúc model còn đang dịch câu trước: sẽ chốt và yêu cầu dịch khi câu trước xong. */
    @Volatile private var deferred = false
    @Volatile private var responseSince = 0L
    private var turns = 0
    private var current = Usage()

    fun start() {
        if (job != null) return
        job = scope.launch {
            var backoff = 1_000L
            while (isActive) {
                listener.onLink(Link.CONNECTING)
                val closed = CompletableDeferred<Boolean>() // true = lỗi không nên thử lại
                var readyAt = 0L
                val request = Request.Builder().url(url).header("Authorization", "Bearer $apiKey").build()
                val ws = http.newWebSocket(request, object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        runCatching { handle(webSocket, text) { readyAt = SystemClock.elapsedRealtime() } }
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(1000, null)
                        if (code != 1000 && reason.isNotBlank()) listener.onError(context.getString(R.string.err_server_closed, code, reason), false)
                        closed.complete(false)
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        closed.complete(false)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        val code = response?.code
                        val fatal = code == 401 || code == 403
                        if (fatal) {
                            listener.onError(context.getString(R.string.err_key_rejected, code), true)
                        } else if (code != null) {
                            listener.onError(context.getString(R.string.err_connect, code), false)
                        }
                        closed.complete(fatal)
                    }
                })
                socket = ws
                val fatal = try {
                    closed.await()
                } catch (e: CancellationException) {
                    ws.cancel()
                    throw e
                } finally {
                    ready = false
                    socket = null
                    pending.set(0)
                    responseActive = false
                    deferred = false
                    banked += current
                    current = Usage()
                }
                finished?.complete(Unit)
                if (fatal) return@launch
                if (readyAt != 0L && SystemClock.elapsedRealtime() - readyAt > 30_000) backoff = 1_000L
                listener.onLink(Link.RETRYING)
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(30_000L)
            }
        }
    }

    /** Gửi một khối PCM16 mono 16 kHz. Bỏ qua nếu session chưa sẵn sàng hoặc mạng đang nghẽn. */
    fun sendAudio(pcm: ByteArray) {
        if (!ready) return
        val ws = socket ?: return
        if (ws.queueSize() > 512_000) return
        val b64 = Base64.encodeToString(pcm, Base64.NO_WRAP)
        ws.send("""{"type":"input_audio_buffer.append","audio":"$b64"}""")
        // Nói liền quá 20 s không nghỉ: tự chốt để bản dịch không bị dồn quá lâu.
        if (config.chat && pending.incrementAndGet() >= 200) endUtterance(true)
    }

    /**
     * Chỉ dùng khi chat: chốt đoạn vừa nói và yêu cầu dịch ([valid]=true), hoặc bỏ đoạn đó nếu chỉ là tiếng ồn.
     * Trả về true nếu đã gửi yêu cầu dịch.
     */
    @Synchronized
    fun endUtterance(valid: Boolean): Boolean {
        if (!config.chat || !ready) return false
        val ws = socket ?: return false
        if (deferred) return true // đã hẹn chốt: âm thanh mới cứ gộp vào câu đang chờ
        if (pending.get() == 0) return false
        if (!valid) {
            pending.set(0)
            ws.send("""{"type":"input_audio_buffer.clear"}""")
            return false
        }
        // Chỉ một lượt dịch tại một thời điểm: gửi response.create khi model còn đang trả lời sẽ làm các lượt
        // xếp hàng, dịch trễ rồi đọc dồn/đọc lặp. Câu mới được giữ trong buffer và chốt khi lượt trước xong.
        // Phòng hờ mất response.done (mạng chập chờn): quá 30 s thì coi như lượt trước đã xong.
        if (responseActive && SystemClock.elapsedRealtime() - responseSince > 30_000) responseActive = false
        if (responseActive) {
            deferred = true
            return true
        }
        commitAndRespond(ws)
        return true
    }

    private fun commitAndRespond(ws: WebSocket) {
        pending.set(0)
        responseSince = SystemClock.elapsedRealtime()
        responseActive = true // đặt ngay, không chờ response.created, để câu kế tiếp không chen vào
        ws.send("""{"type":"input_audio_buffer.commit"}""")
        ws.send("""{"type":"response.create"}""")
    }

    /** Kết thúc êm: session.finish, chờ session.finished (tối đa vài giây) rồi đóng hẳn. */
    suspend fun finish() {
        val ws = socket
        if (ws != null && ready) {
            val done = CompletableDeferred<Unit>()
            finished = done
            if (config.chat) {
                val waiting = endUtterance(true) || responseActive
                ready = false
                if (waiting) withTimeoutOrNull(6_000) { done.await() }
            } else {
                ready = false
                ws.send("""{"type":"session.finish"}""")
                withTimeoutOrNull(4_000) { done.await() }
            }
        }
        job?.cancel()
        job = null
        ws?.close(1000, null)
    }

    private fun handle(ws: WebSocket, text: String, markReady: () -> Unit) {
        val ev = json.parseToJsonElement(text) as? JsonObject ?: return
        when (ev.str("type")) {
            "session.created" -> ws.send(sessionUpdate())
            "session.updated" -> {
                ready = true
                markReady()
                listener.onLink(Link.READY)
            }
            "conversation.item.input_audio_transcription.delta" ->
                emitText(ev, "delta", final = false, source = true)
            "conversation.item.input_audio_transcription.completed" ->
                emitText(ev, "transcript", final = true, source = true)
            "conversation.item.created" -> {
                val item = ev["item"] as? JsonObject
                val id = item?.str("id")
                val prev = ev.str("previous_item_id")
                if (id != null && prev != null && item.str("role") == "assistant") listener.onPair(id, prev)
            }
            "response.audio_transcript.delta", "response.text.delta" ->
                emitText(ev, "delta", final = false, source = false)
            "response.audio_transcript.done" -> emitText(ev, "transcript", final = true, source = false)
            "response.text.done" -> emitText(ev, "text", final = true, source = false)
            "response.audio.delta" -> ev.str("delta")?.let { listener.onAudio(ev.str("item_id"), Base64.decode(it, Base64.DEFAULT)) }
            "response.created" -> responseActive = true
            "response.done" -> {
                if (config.chat) {
                    synchronized(this) {
                        responseActive = false
                        if (deferred) {
                            deferred = false
                            commitAndRespond(ws)
                            return
                        }
                    }
                    finished?.complete(Unit)
                    // Model hội thoại giữ lịch sử và hay đọc lại bản dịch cũ khi lịch sử dài:
                    // định kỳ mở phiên mới (mỗi lần mở tính 1 lượt vào giới hạn kết nối/phút).
                    if (++turns >= MAX_CHAT_TURNS && pending.get() == 0) {
                        turns = 0
                        ws.close(1000, null)
                    }
                    return
                }
                responseActive = false
                val usage = (ev["response"] as? JsonObject)?.get("usage") as? JsonObject ?: return
                val inD = usage["input_tokens_details"] as? JsonObject
                val outD = usage["output_tokens_details"] as? JsonObject
                current = Usage(inD.long("audio_tokens"), outD.long("audio_tokens"), outD.long("text_tokens"))
                listener.onUsage(banked + current)
            }
            "session.finished" -> finished?.complete(Unit)
            "error" -> {
                // Yêu cầu dịch bị từ chối thì sẽ không có response.done: mở khóa để câu sau còn được dịch.
                if (config.chat) synchronized(this) {
                    responseActive = false
                    deferred = false // phần âm thanh đang chờ vẫn nằm trong buffer, câu sau sẽ chốt luôn
                }
                val err = ev["error"] as? JsonObject
                val msg = err?.str("message") ?: ev.str("message") ?: text.take(200)
                val code = err?.str("code") ?: ev.str("code")
                listener.onError(if (code != null) "$code: $msg" else msg, false)
            }
        }
    }

    private fun emitText(ev: JsonObject, field: String, final: Boolean, source: Boolean) {
        val id = ev.str("item_id") ?: return
        val t = ev.str(field) ?: return
        if (source) listener.onSourceText(id, t, final) else listener.onTranslationText(id, t, final)
    }

    private fun chatInstructions(lang: String): String = buildString {
        append("You are a professional interpreter. Translate ONLY the user's latest audio into $lang. ")
        append("Speak ONLY the $lang translation of that latest audio. Never repeat or re-translate earlier turns. ")
        append("Never answer questions, never add comments or explanations. If the latest audio contains no clear ")
        append("speech (silence, noise, music), output nothing.")
        if (config.domain.isNotBlank()) {
            append(" Subject field: ${config.domain.trim()}. Use the standard, precise terminology of this field.")
        }
        append(
            if (config.formal) " Use a formal, polite register (in Vietnamese address people as quý vị/ông/bà; " +
                "in Chinese use 您)."
            else " Use a natural, friendly conversational register (in Vietnamese use anh/chị/bạn; in Chinese use 你)."
        )
        if (config.phrases.isNotEmpty()) {
            append(" Glossary - always translate these terms exactly as given: ")
            append(config.phrases.entries.take(MAX_PROMPT_TERMS).joinToString("; ") { "${it.key} => ${it.value}" })
            append(".")
        }
    }

    private fun sessionUpdate(): String = if (config.chat) chatSessionUpdate() else liveSessionUpdate()

    private fun chatSessionUpdate(): String = buildJsonObject {
        val lang = when (config.targetLang) {
            "vi" -> "Vietnamese"
            "zh" -> "Mandarin Chinese"
            "en" -> "English"
            else -> config.targetLang
        }
        put("type", "session.update")
        putJsonObject("session") {
            putJsonArray("modalities") { add("text"); add("audio") }
            put("instructions", chatInstructions(lang))
            put("input_audio_format", "pcm16")
            put("output_audio_format", "pcm16")
            if (config.voice.isNotBlank()) put("voice", config.voice)
            put("turn_detection", JsonNull) // app tự chốt câu: server VAD sẽ cắt ngang tiếng bản dịch trước
        }
    }.toString()

    private fun liveSessionUpdate(): String = buildJsonObject {
        put("type", "session.update")
        putJsonObject("session") {
            putJsonArray("output_modalities") { add("text"); add("audio") }
            putJsonObject("audio") {
                putJsonObject("input") {
                    putJsonObject("format") { put("type", "pcm"); put("sample_rate", 16000) }
                }
                // Khi clone giọng với frequency "once", voice bắt buộc là "default".
                putJsonObject("output") { put("voice", if (config.voiceClone) "default" else config.voice) }
            }
            if (config.voiceClone) {
                put("enable_voice_clone", true)
                putJsonObject("voice_clone_options") { put("frequency", "once") }
            }
            putJsonObject("translation") {
                put("language", config.targetLang)
                // Bảng thuật ngữ của lĩnh vực: cách duy nhất 3.8 nhận ngữ cảnh chuyên ngành (không có instructions).
                if (config.phrases.isNotEmpty()) putJsonObject("corpus") {
                    putJsonObject("phrases") { config.phrases.forEach { (k, v) -> put(k, v) } }
                }
            }
        }
    }.toString()

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject?.long(key: String) = (this?.get(key) as? JsonPrimitive)?.longOrNull ?: 0L
}

/** Số lượt dịch tối đa trên một kết nối của model hội thoại trước khi mở phiên mới (xóa lịch sử). */
private const val MAX_CHAT_TURNS = 10

/** Số thuật ngữ tối đa đưa vào instructions của model hội thoại (lệnh quá dài làm tốn token và chậm). */
private const val MAX_PROMPT_TERMS = 150
