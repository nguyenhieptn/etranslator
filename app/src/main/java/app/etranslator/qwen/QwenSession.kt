package app.etranslator.qwen

import android.os.SystemClock
import android.util.Base64
import app.etranslator.R
import app.etranslator.diag.EventLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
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
 * Một session dịch một chiều tới qwen3.8-livetranslate-flash-realtime, tự kết nối lại khi rớt
 * (nối lại ngay nếu kết nối đang chạy ổn, sau đó chờ tăng dần; âm thanh trong lúc nối lại được gửi bù).
 * Giao thức 3.8 (KHÔNG dùng field/event của 3.5):
 *   session.created -> gửi session.update -> chờ session.updated -> input_audio_buffer.append ...
 *   -> session.finish -> chờ session.finished -> đóng.
 */
class QwenSession(
    /** Nhãn của session trong nhật ký, vd. "THEM zh>vi". */
    private val tag: String,
    /** Lấy chuỗi thông báo lỗi theo ngôn ngữ giao diện. */
    private val strings: Strings,
    private val http: OkHttpClient,
    private val url: String,
    private val apiKey: String,
    private val config: SessionConfig,
    private val scope: CoroutineScope,
    private val listener: Listener,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    fun interface Strings {
        fun get(id: Int, vararg args: Any): String
    }

    interface Listener {
        /** [detail]: lý do kỹ thuật của lần rớt gần nhất (khi đang nối lại), để hiện cho người dùng. */
        fun onLink(link: Link, detail: String?)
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

    /** Đang chạy (giữa start() và finish()), kể cả lúc đang nối lại. */
    @Volatile private var running = false
    /** Bỏ thời gian chờ nối lại đang dở (xem [kick]). */
    private val wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var kickedAt = Long.MIN_VALUE
    /** Âm thanh đến trong lúc chưa sẵn sàng, gửi bù khi nối xong. Khóa này cũng giữ thứ tự gửi bù trước, gửi mới sau. */
    private val backlogLock = Any()
    private val backlog = AudioBacklog(BACKLOG_CHUNKS, BACKLOG_MAX_AGE_MS, clock)
    /** Số khối 100 ms đã gửi / phải bỏ vì nghẽn mạng trên kết nối hiện tại (để ghi nhật ký). */
    private val sent = AtomicInteger()
    private val skipped = AtomicInteger()
    /** App tự đóng để mở phiên mới (model hội thoại): không phải sự cố. */
    @Volatile private var refreshing = false
    /** Server vừa báo sẽ đóng theo đúng quy ước (hết 60 s không có lời nói): không phải sự cố. */
    @Volatile private var expectClose = false

    /** Vì sao một kết nối kết thúc. */
    private class Drop(
        val reason: String,
        /** Không nên thử lại (API key bị từ chối). */
        val fatal: Boolean = false,
        /** Đã lường trước: nối lại ngay, không báo đỏ. */
        val expected: Boolean = false,
        /** App tự làm mới phiên: không cần hiện lý do. */
        val refresh: Boolean = false,
        val rateLimited: Boolean = false,
    )

    private fun log(message: String) = EventLog.log(tag, message)

    fun start() {
        if (job != null) return
        running = true
        job = scope.launch {
            val backoff = Backoff()
            var attempt = 0
            var note: String? = null
            while (isActive) {
                attempt++
                listener.onLink(Link.CONNECTING, note)
                val closed = CompletableDeferred<Drop>()
                val t0 = clock()
                var readyAt = -1L
                sent.set(0)
                skipped.set(0)
                refreshing = false
                expectClose = false
                log("connect #$attempt")
                val request = Request.Builder().url(url).header("Authorization", "Bearer $apiKey").build()
                val ws = http.newWebSocket(request, object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        log("open after ${clock() - t0} ms")
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        runCatching {
                            handle(webSocket, text) {
                                readyAt = clock()
                                log("ready after ${readyAt - t0} ms")
                            }
                        }.onFailure { log("event handling failed: $it") }
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(1000, null)
                        val expected = refreshing || expectClose || isNoSemantic(reason)
                        if (code != 1000 && reason.isNotBlank() && !expected) {
                            listener.onError(strings.get(R.string.err_server_closed, code, reason), false)
                        }
                        closed.complete(
                            Drop("close $code $reason".trim(), expected = expected, refresh = refreshing, rateLimited = code == 1007)
                        )
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        closed.complete(Drop("closed $code $reason".trim(), expected = refreshing, refresh = refreshing))
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        val code = response?.code
                        val fatal = code == 401 || code == 403
                        if (fatal) {
                            listener.onError(strings.get(R.string.err_key_rejected, code!!), true)
                        } else if (code != null) {
                            listener.onError(strings.get(R.string.err_connect, code), false)
                        }
                        // Không có mã HTTP = lỗi đường truyền (mất mạng, quá hạn ping, DNS...): tự nối lại, không báo lỗi.
                        val what = "${t.javaClass.simpleName}: ${t.message.orEmpty()}".take(160)
                        closed.complete(Drop(if (code != null) "HTTP $code, $what" else what, fatal = fatal))
                    }
                })
                socket = ws
                val drop = try {
                    closed.await()
                } catch (e: CancellationException) {
                    ws.cancel()
                    throw e
                } finally {
                    synchronized(backlogLock) { ready = false }
                    socket = null
                    pending.set(0)
                    responseActive = false
                    deferred = false
                    banked += current
                    current = Usage()
                }
                finished?.complete(Unit)
                val up = if (readyAt >= 0) clock() - readyAt else -1L
                log(
                    "dropped: ${drop.reason} | ready ${if (up < 0) "never" else "${up / 1000} s"} | " +
                        "sent ${sent.get() / 10} s of audio" +
                        skipped.get().let { if (it > 0) ", skipped ${it / 10} s (uplink congested)" else "" }
                )
                if (drop.fatal) return@launch
                note = drop.reason.takeUnless { drop.refresh }
                val wait = backoff.delayAfter(healthy = drop.expected || up > HEALTHY_MS, rateLimited = drop.rateLimited)
                if (wait > 0) {
                    listener.onLink(Link.RETRYING, note)
                    wake.tryReceive() // tín hiệu cũ đã được xét qua kickedAt
                    // Mạng có lại ngay trong lúc lần nối vừa rồi còn đang treo thì thử lại luôn, khỏi chờ.
                    if (kickedAt < t0) withTimeoutOrNull(wait) { wake.receive() }
                }
            }
        }
    }

    /** Mạng vừa có lại: bỏ thời gian chờ nối lại (đang chờ hoặc sắp chờ) và nối lại ngay. */
    fun kick() {
        kickedAt = clock()
        wake.trySend(Unit)
    }

    /**
     * Gửi một khối PCM16 mono 16 kHz. Session chưa sẵn sàng (đang nối/nối lại) thì giữ lại để gửi bù;
     * mạng đang nghẽn thì bỏ.
     */
    fun sendAudio(pcm: ByteArray) {
        if (!running) return
        val ws = synchronized(backlogLock) {
            val s = socket
            if (!ready || s == null) {
                keep(pcm)
                return
            }
            s
        }
        if (ws.queueSize() > 512_000) {
            skipped.incrementAndGet()
            return
        }
        if (!append(ws, pcm)) {
            synchronized(backlogLock) { keep(pcm) } // socket vừa đóng: để dành cho kết nối kế tiếp
            return
        }
        // Nói liền quá 20 s không nghỉ: tự chốt để bản dịch không bị dồn quá lâu.
        if (config.chat && pending.incrementAndGet() >= 200) endUtterance(true)
    }

    /** Model hội thoại không gửi bù: app tự chốt từng câu, âm thanh rời rạc từ trước sẽ làm hỏng lượt dịch. */
    private fun keep(pcm: ByteArray) {
        if (!config.chat) backlog.add(pcm)
    }

    private fun append(ws: WebSocket, pcm: ByteArray): Boolean {
        val b64 = java.util.Base64.getEncoder().encodeToString(pcm)
        return ws.send("""{"type":"input_audio_buffer.append","audio":"$b64"}""").also { if (it) sent.incrementAndGet() }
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
        if (responseActive && clock() - responseSince > 30_000) responseActive = false
        if (responseActive) {
            deferred = true
            return true
        }
        commitAndRespond(ws)
        return true
    }

    private fun commitAndRespond(ws: WebSocket) {
        pending.set(0)
        responseSince = clock()
        responseActive = true // đặt ngay, không chờ response.created, để câu kế tiếp không chen vào
        ws.send("""{"type":"input_audio_buffer.commit"}""")
        ws.send("""{"type":"response.create"}""")
    }

    /** Kết thúc êm: session.finish, chờ session.finished (tối đa vài giây) rồi đóng hẳn. */
    suspend fun finish() {
        running = false
        synchronized(backlogLock) { backlog.clear() }
        log("finish")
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
                // Gửi bù phần thu được trong lúc nối (lại) rồi mới mở cho âm thanh mới, để giữ đúng thứ tự.
                val late = synchronized(backlogLock) {
                    backlog.drain().onEach { append(ws, it) }.size.also { ready = true }
                }
                markReady()
                if (late > 0) log("replayed ${late / 10.0} s of audio captured while connecting")
                listener.onLink(Link.READY, null)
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
                        refreshing = true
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
                val full = if (code != null) "$code: $msg" else msg
                log("error event: $full")
                // Hết 60 s không nhận ra lời nói thì server đóng phiên và app mở phiên mới: không phải lỗi cần báo.
                if (isNoSemantic(msg)) expectClose = true else listener.onError(full, false)
            }
            "conversation.item.input_audio_transcription.failed" -> {
                val err = ev["error"] as? JsonObject
                log("transcription failed: ${err?.str("code")}: ${err?.str("message")}")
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

/** Kết nối đã sẵn sàng lâu hơn mức này thì coi là đang chạy ổn: rớt là nối lại ngay, không chờ. */
private const val HEALTHY_MS = 30_000L

/** Gửi bù tối đa 8 s (80 khối 100 ms, ~350 KB sau base64: dưới ngưỡng nghẽn 512 KB), không quá 15 s tuổi. */
private const val BACKLOG_CHUNKS = 80
private const val BACKLOG_MAX_AGE_MS = 15_000L

/** Thông báo của server khi 60 s âm thanh gộp lại không ra được câu nào; sau đó server đóng kết nối. */
private fun isNoSemantic(message: String) = message.contains("no semantic result", ignoreCase = true)
