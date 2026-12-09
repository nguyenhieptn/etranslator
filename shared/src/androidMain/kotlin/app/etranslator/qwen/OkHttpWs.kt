package app.etranslator.qwen

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** [WsConnector] trên Android: OkHttp (ping định kỳ do [http] cấu hình). */
class OkHttpWs(private val http: OkHttpClient) : WsConnector {
    override fun open(url: String, headers: Map<String, String>, listener: WsListener): Ws {
        val req = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        lateinit var wrap: Ws
        val socket = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = listener.onOpen()
            override fun onMessage(webSocket: WebSocket, text: String) = listener.onMessage(wrap, text)
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = listener.onClosing(wrap, code, reason)
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = listener.onClosed(code, reason)
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                listener.onFailure("${t.javaClass.simpleName}: ${t.message.orEmpty()}", response?.code)
        })
        wrap = object : Ws {
            override fun send(text: String) = socket.send(text)
            override fun queueSize() = socket.queueSize()
            override fun close(code: Int, reason: String?) { socket.close(code, reason) }
            override fun cancel() = socket.cancel()
        }
        return wrap
    }
}
