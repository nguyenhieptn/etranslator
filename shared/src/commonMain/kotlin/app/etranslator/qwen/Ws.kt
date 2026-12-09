package app.etranslator.qwen

/** Một WebSocket đang mở. Các hàm gọi được từ mọi luồng. */
interface Ws {
    /** false nếu socket đã đóng/đang đóng (khối này không được gửi). */
    fun send(text: String): Boolean
    /** Số byte đang chờ gửi (để bỏ khối khi mạng nghẽn). */
    fun queueSize(): Long
    fun close(code: Int, reason: String?)
    fun cancel()
}

/**
 * Sự kiện của một WebSocket. Có thể gọi từ luồng bất kỳ; [onClosed] có thể đến trước khi [onClosing] chạy xong
 * (OkHttp), nên người nghe phải xử lý cả hai như nhau.
 */
interface WsListener {
    fun onOpen()
    fun onMessage(ws: Ws, text: String)
    /** Server gửi close frame. */
    fun onClosing(ws: Ws, code: Int, reason: String)
    fun onClosed(code: Int, reason: String)
    /** Lỗi mạng hoặc bắt tay hỏng; [httpCode] khi server trả mã HTTP (401/403 = key bị từ chối). */
    fun onFailure(error: String, httpCode: Int?)
}

/** Mở WebSocket với header tùy chỉnh (Authorization). */
fun interface WsConnector {
    fun open(url: String, headers: Map<String, String>, listener: WsListener): Ws
}
