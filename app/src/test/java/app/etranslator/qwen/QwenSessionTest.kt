package app.etranslator.qwen

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.Socket
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.net.SocketFactory
import kotlin.concurrent.thread

/** Chạy QwenSession thật với một server WebSocket giả để kiểm tra việc nối lại và gửi bù âm thanh. */
class QwenSessionTest {
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** Các socket TCP phía client, để test tự cắt đường truyền (giả lập mất mạng, không có khung close). */
    private val sockets = CopyOnWriteArrayList<Socket>()
    private val http = OkHttpClient.Builder().socketFactory(object : SocketFactory() {
        private val real = getDefault()
        override fun createSocket(): Socket = real.createSocket().also { sockets += it }
        override fun createSocket(host: String?, port: Int): Socket = real.createSocket(host, port).also { sockets += it }
        override fun createSocket(host: String?, port: Int, local: InetAddress?, localPort: Int): Socket =
            real.createSocket(host, port, local, localPort).also { sockets += it }
        override fun createSocket(host: InetAddress?, port: Int): Socket = real.createSocket(host, port).also { sockets += it }
        override fun createSocket(host: InetAddress?, port: Int, local: InetAddress?, localPort: Int): Socket =
            real.createSocket(host, port, local, localPort).also { sockets += it }
    }).build()
    private val now = AtomicLong()
    private val links = CopyOnWriteArrayList<Pair<Link, String?>>()
    private val errors = CopyOnWriteArrayList<String>()

    private val listener = object : QwenSession.Listener {
        override fun onLink(link: Link, detail: String?) {
            links += link to detail
        }
        override fun onSourceText(itemId: String, text: String, final: Boolean) = Unit
        override fun onTranslationText(itemId: String, text: String, final: Boolean) = Unit
        override fun onPair(translationItemId: String, sourceItemId: String) = Unit
        override fun onAudio(itemId: String?, pcm24k: ByteArray) = Unit
        override fun onUsage(total: Usage) = Unit
        override fun onError(message: String, fatal: Boolean) {
            errors += message
        }
    }

    /** Server giả: bắt tay theo giao thức 3.8 và ghi lại byte đầu của từng khối âm thanh nhận được. */
    private class FakeRealtime(private val holdUpdated: CountDownLatch? = null) : WebSocketListener() {
        val audio = CopyOnWriteArrayList<Int>()
        @Volatile var socket: WebSocket? = null

        override fun onOpen(webSocket: WebSocket, response: Response) {
            socket = webSocket
            webSocket.send("""{"type":"session.created"}""")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            when {
                "\"session.update\"" in text -> thread {
                    holdUpdated?.await(10, TimeUnit.SECONDS)
                    webSocket.send("""{"type":"session.updated"}""")
                }
                "\"session.finish\"" in text -> webSocket.send("""{"type":"session.finished"}""")
                "input_audio_buffer.append" in text -> {
                    val b64 = text.substringAfter("\"audio\":\"").substringBefore('"')
                    audio += Base64.getDecoder().decode(b64)[0].toInt()
                }
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }
    }

    private fun session() = QwenSession(
        "TEST", { id, args -> "error#$id ${args.joinToString(" ")}" }, OkHttpWs(http), { QwenAuth(server.url("/realtime").toString(), "sk-test") },
        SessionConfig(targetLang = "vi", voice = "Tina", voiceClone = false), scope, listener, clock = { now.get() },
    )

    private fun chunk(id: Int) = ByteArray(3_200).also { it[0] = id.toByte() }

    private fun awaitUntil(timeoutMs: Long = 5_000, what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + timeoutMs * 1_000_000
        while (!condition()) {
            if (System.nanoTime() > end) throw AssertionError("timed out waiting for: $what; links=$links errors=$errors")
            Thread.sleep(10)
        }
    }

    private fun ready() = links.lastOrNull()?.first == Link.READY
    private fun connects() = links.count { it.first == Link.CONNECTING }

    @After
    fun tearDown() {
        scope.cancel()
        runCatching { server.shutdown() }
    }

    @Test
    fun serverClosingWithoutSpeechReconnectsAtOnceAndReplaysAudio() {
        val first = FakeRealtime()
        val gate = CountDownLatch(1)
        val second = FakeRealtime(holdUpdated = gate)
        server.enqueue(MockResponse().withWebSocketUpgrade(first))
        server.enqueue(MockResponse().withWebSocketUpgrade(second))
        val s = session()
        s.start()
        awaitUntil(what = "first ready") { ready() }
        s.sendAudio(chunk(1))
        s.sendAudio(chunk(2))
        awaitUntil(what = "first server got audio") { first.audio.size == 2 }

        now.set(40_000) // server chỉ đóng kiểu này sau ≥30 s âm thanh
        val reason = "no semantic result after merged audio exceeded 30s"
        first.socket!!.send("""{"type":"error","error":{"code":"InternalError","message":"$reason"}}""")
        first.socket!!.close(1011, reason)
        awaitUntil(what = "second connect") { connects() == 2 }
        s.sendAudio(chunk(3)) // đang nối lại: phải được giữ lại chứ không mất
        s.sendAudio(chunk(4))
        gate.countDown()
        awaitUntil(what = "second ready") { ready() }
        s.sendAudio(chunk(5))
        awaitUntil(what = "second server got audio") { second.audio.size == 3 }

        assertEquals(listOf(1, 2), first.audio.toList())
        assertEquals(listOf(3, 4, 5), second.audio.toList())
        assertTrue("không được báo đỏ: $links", links.none { it.first == Link.RETRYING })
        assertEquals("không được hiện lỗi", emptyList<String>(), errors.toList())
        runBlocking { s.finish() }
    }

    @Test
    fun networkFailureOnHealthyConnectionReconnectsAtOnceWithReason() {
        val first = FakeRealtime()
        val second = FakeRealtime()
        server.enqueue(MockResponse().withWebSocketUpgrade(first))
        server.enqueue(MockResponse().withWebSocketUpgrade(second))
        val s = session()
        s.start()
        awaitUntil(what = "first ready") { ready() }
        now.set(60_000) // kết nối đã chạy ổn 60 s
        sockets.single().close() // đứt đường truyền, không có khung close
        awaitUntil(what = "second ready") { connects() == 2 && ready() }

        assertTrue("không được báo đỏ: $links", links.none { it.first == Link.RETRYING })
        assertNotNull("phải kèm lý do rớt", links.last { it.first == Link.CONNECTING }.second)
        assertEquals(emptyList<String>(), errors.toList())
        s.sendAudio(chunk(7))
        awaitUntil(what = "audio on new connection") { second.audio.toList() == listOf(7) }
        runBlocking { s.finish() }
    }

    @Test
    fun failedConnectShowsRetryingThenRecovers() {
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().withWebSocketUpgrade(FakeRealtime()))
        val s = session()
        val t = System.nanoTime()
        s.start()
        awaitUntil(what = "ready after retry") { ready() }

        assertEquals(listOf(Link.CONNECTING, Link.RETRYING, Link.CONNECTING, Link.READY), links.map { it.first })
        assertTrue("phải chờ khoảng 1 s trước khi thử lại", (System.nanoTime() - t) / 1_000_000 >= 900)
        assertEquals(1, errors.size)
        runBlocking { s.finish() }
    }

    /** Lý do thật trong nhật ký S25: server gửi `error` rồi đóng bằng 1007 cùng lý do. Không phải bị giới hạn kết nối. */
    @Test
    fun routine1007ClosesReconnectAtOnceWithoutError() {
        val closes = listOf(
            "response_idle_timeout" to "Your session was closed because no response was generated for 900 seconds.",
            "COMMON_ERROR" to "model repeat output happened",
            "COMMON_ERROR" to "Response stream timeout (timeout_seconds=60, elapsed_ms=63169)",
        )
        val fakes = List(closes.size + 1) { FakeRealtime() }
        fakes.forEach { server.enqueue(MockResponse().withWebSocketUpgrade(it)) }
        val s = session()
        val t = System.nanoTime()
        s.start()
        closes.forEachIndexed { i, (code, message) ->
            awaitUntil(what = "ready #${i + 1}") { connects() == i + 1 && ready() }
            now.addAndGet(60_000) // kết nối đã chạy ổn
            fakes[i].socket!!.send("""{"type":"error","error":{"code":"$code","message":"$message"}}""")
            fakes[i].socket!!.close(1007, message)
        }
        awaitUntil(what = "last ready") { connects() == closes.size + 1 && ready() }

        assertTrue("không được chờ 10 s như khi bị giới hạn", (System.nanoTime() - t) / 1_000_000 < 5_000)
        assertTrue("không được báo đỏ: $links", links.none { it.first == Link.RETRYING })
        assertEquals("không được hiện lỗi", emptyList<String>(), errors.toList())
        runBlocking { s.finish() }
    }

    /** Lý do thường gặp nhưng kết nối vừa mở đã bị đóng: vẫn lùi dần, không mở liên tục. */
    @Test
    fun routineCloseRightAfterConnectBacksOff() {
        val first = FakeRealtime()
        server.enqueue(MockResponse().withWebSocketUpgrade(first))
        server.enqueue(MockResponse().withWebSocketUpgrade(FakeRealtime()))
        val s = session()
        s.start()
        awaitUntil(what = "first ready") { ready() }
        val t = System.nanoTime()
        first.socket!!.close(1007, "model repeat output happened")
        awaitUntil(what = "second ready") { connects() == 2 && ready() }

        assertTrue("phải chờ khoảng 1 s", (System.nanoTime() - t) / 1_000_000 >= 900)
        assertEquals("không được hiện lỗi", emptyList<String>(), errors.toList())
        runBlocking { s.finish() }
    }

    @Test
    fun rateLimitCloseIsShownAndNetworkBackSkipsTheWait() {
        val limited = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.close(1007, "Requests rate limit exceeded, please try again later.")
            }
        }
        server.enqueue(MockResponse().withWebSocketUpgrade(limited))
        server.enqueue(MockResponse().withWebSocketUpgrade(FakeRealtime()))
        val s = session()
        val t = System.nanoTime()
        s.start()
        awaitUntil(what = "retrying after rate limit") { links.any { it.first == Link.RETRYING } }
        assertTrue(errors.single().contains("1007"))
        Thread.sleep(200)
        s.kick() // bình thường phải chờ 10 s; có mạng lại thì nối ngay
        awaitUntil(what = "ready after kick") { ready() }
        assertTrue("kick phải bỏ thời gian chờ", (System.nanoTime() - t) / 1_000_000 < 5_000)
        runBlocking { s.finish() }
    }
}
