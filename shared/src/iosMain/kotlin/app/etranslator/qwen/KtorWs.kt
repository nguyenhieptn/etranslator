package app.etranslator.qwen

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * [WsConnector] trên iOS: Ktor với engine Darwin (NSURLSession), như app thử ios-probe đã chạy trên iPhone 08/12/2026.
 * Ktor không có hàng đợi gửi kiểu OkHttp nên tự giữ một kênh gửi và đếm byte đang chờ ([Ws.queueSize]).
 */
@OptIn(ExperimentalAtomicApi::class)
class KtorWs(private val client: HttpClient = HttpClient(Darwin) { install(WebSockets) }) : WsConnector {

    override fun open(url: String, headers: Map<String, String>, listener: WsListener): Ws {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val outbox = Channel<String>(Channel.UNLIMITED)
        val queued = AtomicLong(0)
        val wrap = object : Ws {
            @Volatile var open = true
            @Volatile var closeAsked: Pair<Int, String?>? = null
            override fun send(text: String): Boolean {
                if (!open) return false
                queued.addAndFetch(text.length.toLong())
                return outbox.trySend(text).isSuccess
            }
            override fun queueSize() = queued.load()
            override fun close(code: Int, reason: String?) {
                closeAsked = code to reason
                open = false
                outbox.close()
            }
            override fun cancel() {
                open = false
                scope.cancel()
            }
        }
        scope.launch {
            var reported = false
            try {
                val ws = client.webSocketSession(urlString = url) { headers.forEach { (k, v) -> header(k, v) } }
                listener.onOpen()
                val sender: Job = launch {
                    for (m in outbox) {
                        ws.send(Frame.Text(m))
                        queued.addAndFetch(-m.length.toLong())
                    }
                    // App tự đóng (close() đóng kênh gửi): gửi close frame rồi thôi.
                    wrap.closeAsked?.let { (c, r) -> ws.close(CloseReason(c.toShort(), r.orEmpty())) }
                }
                for (frame in ws.incoming) {
                    if (frame is Frame.Text) listener.onMessage(wrap, frame.readText())
                }
                // Engine Darwin: closeReason có thể không bao giờ xong sau khi server đóng (gặp trên iPhone 08/12)
                // -> chỉ chờ 2 s.
                val cr = withTimeoutOrNull(2_000) { ws.closeReason.await() }
                sender.cancel()
                wrap.open = false
                reported = true
                if (cr != null) {
                    listener.onClosing(wrap, cr.code.toInt(), cr.message)
                    listener.onClosed(cr.code.toInt(), cr.message)
                } else {
                    listener.onFailure("closed without close frame", null)
                }
            } catch (e: CancellationException) {
                if (!reported) listener.onClosed(1000, "cancelled")
                throw e
            } catch (e: Throwable) {
                wrap.open = false
                // Ktor báo bắt tay hỏng dạng "Expected status code 101 but was 401".
                val code = Regex("but was (\\d{3})").find(e.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
                if (!reported) listener.onFailure("${e::class.simpleName}: ${e.message.orEmpty()}", code)
            } finally {
                wrap.open = false
                scope.cancel()
            }
        }
        return wrap
    }
}
