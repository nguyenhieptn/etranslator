package app.etranslator.qwen

import android.os.SystemClock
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
data class SessionConfig(val targetLang: String, val voice: String, val voiceClone: Boolean, val chat: Boolean = false)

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
        fun onAudio(pcm24k: ByteArray)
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
                        if (code != 1000 && reason.isNotBlank()) listener.onError("Server đóng kết nối ($code): $reason", false)
                        closed.complete(false)
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        closed.complete(false)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        val code = response?.code
                        val fatal = code == 401 || code == 403
                        if (fatal) {
                            listener.onError("API key bị từ chối (HTTP $code). Kiểm tra key, region và quyền model.", true)
                        } else if (code != null) {
                            listener.onError("Kết nối thất bại (HTTP $code)", false)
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
    fun endUtterance(valid: Boolean): Boolean {
        if (!config.chat || !ready) return false
        val ws = socket ?: return false
        if (pending.getAndSet(0) == 0) return false
        if (!valid) {
            ws.send("""{"type":"input_audio_buffer.clear"}""")
            return false
        }
        ws.send("""{"type":"input_audio_buffer.commit"}""")
        ws.send("""{"type":"response.create"}""")
        return true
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
            "response.audio.delta" -> ev.str("delta")?.let { listener.onAudio(Base64.decode(it, Base64.DEFAULT)) }
            "response.created" -> responseActive = true
            "response.done" -> {
                responseActive = false
                if (config.chat) {
                    finished?.complete(Unit)
                    // Model hội thoại giữ toàn bộ lịch sử; định kỳ mở phiên mới để ngữ cảnh không phình mãi.
                    if (++turns >= 30 && pending.get() == 0) {
                        turns = 0
                        ws.close(1000, null)
                    }
                    return
                }
                val usage = (ev["response"] as? JsonObject)?.get("usage") as? JsonObject ?: return
                val inD = usage["input_tokens_details"] as? JsonObject
                val outD = usage["output_tokens_details"] as? JsonObject
                current = Usage(inD.long("audio_tokens"), outD.long("audio_tokens"), outD.long("text_tokens"))
                listener.onUsage(banked + current)
            }
            "session.finished" -> finished?.complete(Unit)
            "error" -> {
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
            put(
                "instructions",
                "You are a simultaneous interpreter. Translate everything the user says into $lang. " +
                    "Speak ONLY the $lang translation. Never answer questions, never add comments or explanations.",
            )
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
            putJsonObject("translation") { put("language", config.targetLang) }
        }
    }.toString()

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject?.long(key: String) = (this?.get(key) as? JsonPrimitive)?.longOrNull ?: 0L
}
