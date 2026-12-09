package app.etranslator.qwen

import app.etranslator.platform.Lock
import app.etranslator.platform.Log
import app.etranslator.platform.locked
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
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.decrementAndFetch
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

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

/** Địa chỉ WebSocket (đã có ?model=) và key dùng cho MỘT lần nối. */
data class QwenAuth(val url: String, val key: String)

/** Không lấy được key cho lần nối này. [fatal]: thử lại cũng vô ích (vd. đã bị đăng xuất). */
class AuthFailure(message: String, val fatal: Boolean) : Exception(message)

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
@OptIn(ExperimentalAtomicApi::class, ExperimentalEncodingApi::class)
class QwenSession(
    /** Nhãn của session trong nhật ký, vd. "THEM zh>vi". */
    private val tag: String,
    /** Lấy chuỗi thông báo lỗi theo ngôn ngữ giao diện. */
    private val strings: Strings,
    /** Mở WebSocket (OkHttp trên Android, NSURLSession trên iOS). */
    private val sockets: WsConnector,
    /** Lấy địa chỉ + key trước MỖI lần nối (key tạm từ máy chủ expanda hết hạn sau vài phút). */
    private val auth: suspend () -> QwenAuth,
    private val config: SessionConfig,
    private val scope: CoroutineScope,
    private val listener: Listener,
    /** Đồng hồ đơn điệu (ms), vd. SystemClock.elapsedRealtime trên Android. */
    private val clock: () -> Long,
) {
    /** Thông báo lỗi hiện cho người dùng; mỗi nền tảng tự dịch theo ngôn ngữ giao diện. */
    enum class Msg { SERVER_CLOSED, KEY_REJECTED, CONNECT }

    fun interface Strings {
        fun get(msg: Msg, vararg args: Any): String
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
    @Volatile private var socket: Ws? = null
    @Volatile private var ready = false
    @Volatile private var finished: CompletableDeferred<Unit>? = null
    private var banked = Usage()
    private val pending = AtomicInt(0) // số khối 100 ms đã gửi mà chưa chốt (chỉ dùng khi chat)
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
    private val backlogLock = Lock()
    /** Khóa của lượt dịch (chat): endUtterance và response.done. */
    private val turnLock = Lock()
    private val backlog = AudioBacklog(BACKLOG_CHUNKS, BACKLOG_MAX_AGE_MS, clock)
    /** Số khối 100 ms đã gửi / phải bỏ vì nghẽn mạng trên kết nối hiện tại (để ghi nhật ký). */
    private val sent = AtomicInt(0)
    private val skipped = AtomicInt(0)
    /** App tự đóng để mở phiên mới (model hội thoại): không phải sự cố. */
    @Volatile private var refreshing = false
    /** Server vừa báo sẽ đóng phiên vì một lý do thường gặp ([isRoutineClose]): không phải sự cố. */
    @Volatile private var expectClose = false

    /** Vì sao một kết nối kết thúc. */
    private class Drop(
        val reason: String,
        /** Không nên thử lại (API key bị từ chối). */
        val fatal: Boolean = false,
        /** Đã lường trước: không báo lỗi; kết nối đã chạy ổn thì nối lại ngay. */
        val expected: Boolean = false,
        /** App tự làm mới phiên: không cần hiện lý do, nối lại ngay. */
        val refresh: Boolean = false,
        val rateLimited: Boolean = false,
    )

    /**
     * Server đóng (close frame). OkHttp có thể gọi onClosed (luồng ghi) trước khi onClosing (luồng đọc) chạy xong,
     * nên cả hai phải phân loại giống nhau: trước đây onClosed thắng thì close 1007 mất cờ giới hạn và cờ "đã lường trước".
     * Server dùng 1007 cho MỌI lý do, nên chỉ coi là bị giới hạn kết nối khi lý do không thuộc loại thường gặp.
     */
    private fun closeDrop(prefix: String, code: Int, reason: String): Drop {
        val routine = refreshing || expectClose || isRoutineClose(reason)
        return Drop(
            "$prefix $code $reason".trim(), expected = routine, refresh = refreshing,
            rateLimited = code == 1007 && !routine,
        )
    }

    private fun log(message: String) = Log.log(tag, message)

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
                sent.store(0)
                skipped.store(0)
                refreshing = false
                expectClose = false
                log("connect #$attempt")
                val creds = try {
                    auth()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val fatal = (e as? AuthFailure)?.fatal == true
                    val msg = e.message ?: e::class.simpleName ?: "error"
                    log("no key: $msg")
                    if (fatal || e is AuthFailure) listener.onError(msg, fatal)
                    closed.complete(Drop("no key: $msg", fatal = fatal))
                    null
                }
                val ws = creds?.let { c ->
                sockets.open(c.url, mapOf("Authorization" to "Bearer ${c.key}"), object : WsListener {
                    override fun onOpen() {
                        log("open after ${clock() - t0} ms")
                    }

                    override fun onMessage(ws: Ws, text: String) {
                        runCatching {
                            handle(ws, text) {
                                readyAt = clock()
                                log("ready after ${readyAt - t0} ms")
                            }
                        }.onFailure { log("event handling failed: $it") }
                    }

                    override fun onClosing(ws: Ws, code: Int, reason: String) {
                        val drop = closeDrop("close", code, reason)
                        closed.complete(drop)
                        ws.close(1000, null)
                        if (code != 1000 && reason.isNotBlank() && !drop.expected) {
                            listener.onError(strings.get(Msg.SERVER_CLOSED, code, reason), false)
                        }
                    }

                    override fun onClosed(code: Int, reason: String) {
                        closed.complete(closeDrop("closed", code, reason))
                    }

                    override fun onFailure(error: String, httpCode: Int?) {
                        val code = httpCode
                        val fatal = code == 401 || code == 403
                        if (fatal) {
                            listener.onError(strings.get(Msg.KEY_REJECTED, code!!), true)
                        } else if (code != null) {
                            listener.onError(strings.get(Msg.CONNECT, code), false)
                        }
                        // Không có mã HTTP = lỗi đường truyền (mất mạng, quá hạn ping, DNS...): tự nối lại, không báo lỗi.
                        val what = error.take(160)
                        closed.complete(Drop(if (code != null) "HTTP $code, $what" else what, fatal = fatal))
                    }
                })
                }
                socket = ws
                val drop = try {
                    closed.await()
                } catch (e: CancellationException) {
                    ws?.cancel()
                    throw e
                } finally {
                    backlogLock.locked { ready = false }
                    socket = null
                    pending.store(0)
                    responseActive = false
                    deferred = false
                    banked += current
                    current = Usage()
                }
                finished?.complete(Unit)
                val up = if (readyAt >= 0) clock() - readyAt else -1L
                log(
                    "dropped: ${drop.reason} | ready ${if (up < 0) "never" else "${up / 1000} s"} | " +
                        "sent ${sent.load() / 10} s of audio" +
                        skipped.load().let { if (it > 0) ", skipped ${it / 10} s (uplink congested)" else "" }
                )
                if (drop.fatal) return@launch
                note = drop.reason.takeUnless { drop.refresh }
                // Lý do thường gặp mà kết nối mới mở đã bị đóng thì vẫn lùi dần, để không mở liên tục (giới hạn 10/phút).
                val wait = backoff.delayAfter(healthy = drop.refresh || up > HEALTHY_MS, rateLimited = drop.rateLimited)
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
        val ws = backlogLock.locked {
            val s = socket
            if (!ready || s == null) {
                keep(pcm)
                return
            }
            s
        }
        if (ws.queueSize() > 512_000) {
            skipped.incrementAndFetch()
            return
        }
        if (!append(ws, pcm)) {
            backlogLock.locked { keep(pcm) } // socket vừa đóng: để dành cho kết nối kế tiếp
            return
        }
        // Nói liền quá 20 s không nghỉ: tự chốt để bản dịch không bị dồn quá lâu.
        if (config.chat && pending.incrementAndFetch() >= 200) endUtterance(true)
    }

    /** Model hội thoại không gửi bù: app tự chốt từng câu, âm thanh rời rạc từ trước sẽ làm hỏng lượt dịch. */
    private fun keep(pcm: ByteArray) {
        if (!config.chat) backlog.add(pcm)
    }

    private fun append(ws: Ws, pcm: ByteArray): Boolean {
        val b64 = Base64.encode(pcm)
        return ws.send("""{"type":"input_audio_buffer.append","audio":"$b64"}""").also { if (it) sent.incrementAndFetch() }
    }

    /**
     * Chỉ dùng khi chat: chốt đoạn vừa nói và yêu cầu dịch ([valid]=true), hoặc bỏ đoạn đó nếu chỉ là tiếng ồn.
     * Trả về true nếu đã gửi yêu cầu dịch.
     */
    fun endUtterance(valid: Boolean): Boolean = turnLock.locked { endUtteranceLocked(valid) }

    private fun endUtteranceLocked(valid: Boolean): Boolean {
        if (!config.chat || !ready) return false
        val ws = socket ?: return false
        if (deferred) return true // đã hẹn chốt: âm thanh mới cứ gộp vào câu đang chờ
        if (pending.load() == 0) return false
        if (!valid) {
            pending.store(0)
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

    private fun commitAndRespond(ws: Ws) {
        pending.store(0)
        responseSince = clock()
        responseActive = true // đặt ngay, không chờ response.created, để câu kế tiếp không chen vào
        ws.send("""{"type":"input_audio_buffer.commit"}""")
        ws.send("""{"type":"response.create"}""")
    }

    /** Kết thúc êm: session.finish, chờ session.finished (tối đa vài giây) rồi đóng hẳn. */
    suspend fun finish() {
        running = false
        backlogLock.locked { backlog.clear() }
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

    private fun handle(ws: Ws, text: String, markReady: () -> Unit) {
        val ev = json.parseToJsonElement(text) as? JsonObject ?: return
        when (ev.str("type")) {
            "session.created" -> ws.send(sessionUpdate())
            "session.updated" -> {
                // Gửi bù phần thu được trong lúc nối (lại) rồi mới mở cho âm thanh mới, để giữ đúng thứ tự.
                val late = backlogLock.locked {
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
            "response.audio.delta" -> ev.str("delta")?.let { listener.onAudio(ev.str("item_id"), Base64.decode(it)) }
            "response.created" -> responseActive = true
            "response.done" -> {
                if (config.chat) {
                    val resumed = turnLock.locked {
                        responseActive = false
                        if (deferred) {
                            deferred = false
                            commitAndRespond(ws)
                            true
                        } else false
                    }
                    if (resumed) return
                    finished?.complete(Unit)
                    // Model hội thoại giữ lịch sử và hay đọc lại bản dịch cũ khi lịch sử dài:
                    // định kỳ mở phiên mới (mỗi lần mở tính 1 lượt vào giới hạn kết nối/phút).
                    if (++turns >= MAX_CHAT_TURNS && pending.load() == 0) {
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
                if (config.chat) turnLock.locked {
                    responseActive = false
                    deferred = false // phần âm thanh đang chờ vẫn nằm trong buffer, câu sau sẽ chốt luôn
                }
                val err = ev["error"] as? JsonObject
                val msg = err?.str("message") ?: ev.str("message") ?: text.take(200)
                val code = err?.str("code") ?: ev.str("code")
                val full = if (code != null) "$code: $msg" else msg
                log("error event: $full")
                // Server sắp đóng phiên vì lý do thường gặp và app sẽ tự mở phiên mới: không phải lỗi cần báo.
                if (isRoutineClose(full)) expectClose = true else listener.onError(full, false)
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

/**
 * Lý do server đóng phiên mà app chỉ cần mở phiên mới, không báo lỗi. Server gửi `error` rồi đóng bằng close 1007 với
 * cùng lý do (thấy trong nhật ký S25, 06–08/12/2026):
 * - "no semantic result after merged audio exceeded 30s" (trước đây 60 s): âm thanh gộp lại không ra được câu nào;
 * - "response_idle_timeout": 900 s không có phản hồi (chiều mở sẵn không dùng bị đóng ~mỗi 15 phút);
 * - "model repeat output happened", "Response stream timeout (timeout_seconds=60, …)": model trục trặc giữa chừng.
 */
fun isRoutineClose(message: String) = ROUTINE_CLOSES.any { message.contains(it, ignoreCase = true) }

private val ROUTINE_CLOSES = listOf(
    "no semantic result",
    "response_idle_timeout",
    "no response was generated",
    "model repeat output",
    "response stream timeout",
)
