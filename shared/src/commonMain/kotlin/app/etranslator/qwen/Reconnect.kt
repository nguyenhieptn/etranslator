package app.etranslator.qwen

/**
 * Thời gian chờ trước mỗi lần nối lại. Kết nối đang chạy ổn mà rớt thì nối lại NGAY (đa số là mạng chập chờn
 * hoặc server chủ động đóng phiên); nối lại vẫn hỏng thì chờ 1 → 2 → 4 … tối đa 30 s.
 * Mỗi lần mở kết nối tính 1 lượt vào giới hạn 10 kết nối/phút, nên bị giới hạn thì chờ ít nhất 10 s. Server đóng
 * bằng close 1007 cho mọi lý do; chỉ lý do lạ (không thuộc `isRoutineClose`) mới được coi là bị giới hạn.
 */
class Backoff {
    private var next = FIRST_MS

    fun delayAfter(healthy: Boolean, rateLimited: Boolean): Long {
        if (healthy) next = 0L
        if (rateLimited) next = next.coerceAtLeast(RATE_LIMIT_MIN_MS)
        val wait = next
        next = if (wait == 0L) FIRST_MS else (wait * 2).coerceAtMost(MAX_MS)
        return wait
    }

    private companion object {
        const val FIRST_MS = 1_000L
        const val MAX_MS = 30_000L
        const val RATE_LIMIT_MIN_MS = 10_000L
    }
}

/**
 * Âm thanh thu được trong lúc đang (kết) nối lại: giữ [maxChunks] khối gần nhất để gửi bù khi nối xong,
 * nhờ đó câu đang nói dở không bị mất. Khối cũ hơn [maxAgeMs] thì bỏ (dịch ra cũng đã lỗi thời).
 * Không tự đồng bộ: nơi gọi phải giữ khóa.
 */
class AudioBacklog(
    private val maxChunks: Int,
    private val maxAgeMs: Long,
    private val clock: () -> Long,
) {
    private val items = ArrayDeque<Pair<Long, ByteArray>>()

    fun add(pcm: ByteArray) {
        items.addLast(clock() to pcm)
        if (items.size > maxChunks) items.removeFirst()
    }

    /** Lấy các khối còn đủ mới theo đúng thứ tự thu, rồi xóa sạch. */
    fun drain(): List<ByteArray> {
        val cutoff = clock() - maxAgeMs
        val fresh = items.filter { it.first >= cutoff }.map { it.second }
        items.clear()
        return fresh
    }

    fun clear() = items.clear()
}
