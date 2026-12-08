@file:OptIn(ExperimentalEncodingApi::class)

package app.etranslator.probe

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlin.concurrent.AtomicInt
import kotlin.concurrent.Volatile
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Một phiên Qwen LiveTranslate 3.8 qua WebSocket (Ktor, engine Darwin = NSURLSession), giao thức như bản Android
 * (`qwen/QwenSession.kt`): mở -> session.created -> session.update -> session.updated -> input_audio_buffer.append
 * ... -> session.finish -> session.finished. Rớt thì tự nối lại; giữ dưới giới hạn 10 kết nối/phút.
 * Nhật ký chỉ ghi thời gian, mã đóng và lỗi; KHÔNG ghi chữ câu nói/bản dịch hay key.
 */
class QwenLink(
    private val scope: CoroutineScope,
    private val log: (String) -> Unit,
    private val listener: Listener,
) {
    interface Listener {
        fun onLink(text: String)
        fun onText(itemId: String, source: Boolean, text: String, final: Boolean)
        fun onAudio(pcm: ByteArray)
        fun onUsage(inAudio: Long, outAudio: Long, outText: Long)
        fun onError(text: String)
    }

    private val client = HttpClient(Darwin) { install(WebSockets) }
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile private var outbox = newOutbox()
    @Volatile private var ready = false
    @Volatile private var finished: CompletableDeferred<Unit>? = null
    private var job: Job? = null

    /** Số khối 100 ms đã đưa vào hàng gửi / bị bỏ vì chưa sẵn sàng. */
    val sent = AtomicInt(0)
    val notReady = AtomicInt(0)

    // Token cộng dồn: response.done báo tổng của kết nối hiện tại; khi nối lại thì cộng vào phần đã chốt.
    private var bankIn = 0L
    private var bankOut = 0L
    private var bankText = 0L
    private var curIn = 0L
    private var curOut = 0L
    private var curText = 0L

    // Đo trễ: từ chữ gốc đầu tiên của một câu tới khối tiếng dịch đầu tiên sau đó.
    private var firstSourceAt = 0L
    private var sourceDoneAt = 0L

    fun start(url: String, key: String, target: String) {
        job = scope.launch { run(url, key, target) }
    }

    /** Kết thúc êm: session.finish, chờ session.finished tối đa 3 s rồi đóng. */
    suspend fun stop() {
        val wasReady = ready
        ready = false
        if (wasReady) {
            val done = CompletableDeferred<Unit>().also { finished = it }
            outbox.trySend(FINISH)
            if (withTimeoutOrNull(3000) { done.await() } == null) log("session.finished not received within 3 s")
        }
        job?.cancel()
        job = null
    }

    fun sendAudio(pcm: ByteArray) {
        if (!ready) {
            notReady.incrementAndGet()
            return
        }
        val msg = """{"type":"input_audio_buffer.append","audio":"${Base64.encode(pcm)}"}"""
        if (outbox.trySend(msg).isSuccess) sent.incrementAndGet()
    }

    private suspend fun run(url: String, key: String, target: String) {
        var attempt = 0
        val opens = ArrayDeque<Long>()
        while (currentCoroutineContext().isActive) {
            val now = nowMs()
            while (opens.isNotEmpty() && now - opens.first() > 60_000) opens.removeFirst()
            if (opens.size >= MAX_OPENS_PER_MIN) {
                val wait = 60_000 - (now - opens.first())
                listener.onLink("chờ ${wait / 1000} s (giới hạn 10 kết nối/phút)")
                log("rate guard: wait $wait ms")
                delay(wait)
            }
            opens.addLast(nowMs())
            attempt++
            val t0 = nowMs()
            var readyAt = -1L
            var reason = "?"
            listener.onLink("đang nối #$attempt")
            log("connect #$attempt")
            try {
                val ws = client.webSocketSession(urlString = url) { header(HttpHeaders.Authorization, "Bearer $key") }
                log("open after ${nowMs() - t0} ms")
                outbox = newOutbox()
                val sender = ws.launch { for (m in outbox) ws.send(Frame.Text(m)) }
                try {
                    for (frame in ws.incoming) {
                        if (frame !is Frame.Text) continue
                        ws.handle(frame.readText(), target) {
                            readyAt = nowMs()
                            log("ready after ${readyAt - t0} ms")
                        }
                    }
                    // Với engine Darwin, closeReason có thể không bao giờ xong sau khi server đóng (đã gặp trên iPhone
                    // 08/12: kẹt ở đây nên không nối lại) -> chỉ chờ 2 s rồi hủy phiên.
                    val cr = withTimeoutOrNull(2000) { ws.closeReason.await() }
                    reason = if (cr != null) "close ${cr.code} ${cr.message}".trim() else "closed (no close frame)"
                } finally {
                    ready = false
                    sender.cancel()
                    ws.cancel()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                reason = "${e::class.simpleName}: ${e.message.orEmpty().take(200)}"
            }
            ready = false
            finished?.complete(Unit)
            bankIn += curIn; bankOut += curOut; bankText += curText
            curIn = 0; curOut = 0; curText = 0
            val upS = if (readyAt > 0) (nowMs() - readyAt) / 1000 else -1
            log("dropped: $reason | ready $upS s")
            val http = Regex("but was (\\d{3})").find(reason)?.groupValues?.get(1)
            if (http == "401" || http == "403") {
                // Key sai hoặc không có quyền với model này: nối lại chỉ tốn lượt trong giới hạn 10 kết nối/phút.
                listener.onLink("dừng: key bị từ chối (HTTP $http)")
                listener.onError("Server từ chối key (HTTP $http): kiểm tra key LiveTranslate và địa chỉ WebSocket")
                return
            }
            listener.onLink("rớt: $reason")
            // Đang chạy ổn mà rớt (server đóng phiên) thì nối lại ngay; nối hỏng thì chờ 2 s.
            delay(if (upS > 30) 0 else 2000)
        }
    }

    private suspend fun DefaultClientWebSocketSession.handle(text: String, target: String, markReady: () -> Unit) {
        val ev = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return
        when (ev.str("type")) {
            "session.created" -> send(Frame.Text(sessionUpdate(target)))
            "session.updated" -> {
                ready = true
                markReady()
                listener.onLink("sẵn sàng")
            }
            "conversation.item.input_audio_transcription.delta" -> {
                if (firstSourceAt == 0L) firstSourceAt = nowMs()
                text(ev, "delta", source = true, final = false)
            }
            "conversation.item.input_audio_transcription.completed" -> {
                sourceDoneAt = nowMs()
                text(ev, "transcript", source = true, final = true)
            }
            "response.audio_transcript.delta", "response.text.delta" -> text(ev, "delta", source = false, final = false)
            "response.audio_transcript.done" -> text(ev, "transcript", source = false, final = true)
            "response.text.done" -> text(ev, "text", source = false, final = true)
            "response.audio.delta" -> ev.str("delta")?.let { b64 ->
                if (firstSourceAt > 0) {
                    val t = nowMs()
                    val afterDone = if (sourceDoneAt >= firstSourceAt) " (${t - sourceDoneAt} ms after source done)" else ""
                    log("latency: first source text -> first audio ${t - firstSourceAt} ms$afterDone")
                    firstSourceAt = 0
                }
                listener.onAudio(Base64.decode(b64))
            }
            "response.done" -> {
                val usage = (ev["response"] as? JsonObject)?.get("usage") as? JsonObject ?: return
                val inD = usage["input_tokens_details"] as? JsonObject
                val outD = usage["output_tokens_details"] as? JsonObject
                curIn = inD.long("audio_tokens")
                curOut = outD.long("audio_tokens")
                curText = outD.long("text_tokens")
                listener.onUsage(bankIn + curIn, bankOut + curOut, bankText + curText)
            }
            "session.finished" -> finished?.complete(Unit)
            "error" -> {
                val err = ev["error"] as? JsonObject
                val msg = err?.str("message") ?: ev.str("message") ?: text.take(200)
                val code = err?.str("code") ?: ev.str("code")
                val full = if (code != null) "$code: $msg" else msg
                log("error event: $full")
                listener.onError(full)
            }
        }
    }

    private fun text(ev: JsonObject, field: String, source: Boolean, final: Boolean) {
        val id = ev.str("item_id") ?: return
        val t = ev.str(field) ?: return
        listener.onText(id, source, t, final)
    }

    private fun sessionUpdate(target: String): String = buildJsonObject {
        put("type", "session.update")
        putJsonObject("session") {
            putJsonArray("output_modalities") { add("text"); add("audio") }
            putJsonObject("audio") {
                putJsonObject("input") {
                    putJsonObject("format") { put("type", "pcm"); put("sample_rate", 16000) }
                }
                putJsonObject("output") { put("voice", "Tina") }
            }
            putJsonObject("translation") { put("language", target) }
        }
    }.toString()

    private companion object {
        const val FINISH = """{"type":"session.finish"}"""
        const val MAX_OPENS_PER_MIN = 8

        fun newOutbox() = Channel<String>(capacity = 100, onBufferOverflow = BufferOverflow.DROP_OLDEST)

        fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
        fun JsonObject?.long(key: String) = (this?.get(key) as? JsonPrimitive)?.longOrNull ?: 0L
    }
}
