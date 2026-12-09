package app.etranslator.platform

/** Khóa vào lại được (reentrant): ReentrantLock trên Android, NSRecursiveLock trên iOS. */
expect class Lock() {
    fun lock()
    fun unlock()
}

inline fun <T> Lock.locked(block: () -> T): T {
    lock()
    try {
        return block()
    } finally {
        unlock()
    }
}

/**
 * Nhật ký sự kiện kỹ thuật của mã dùng chung. Mỗi nền tảng gắn [sink] vào nhật ký của mình
 * (Android: EventLog -> files/logs/events.log). KHÔNG ghi nội dung câu nói/bản dịch hay API key.
 */
object Log {
    var sink: (source: String, message: String) -> Unit = { s, m -> println("$s: $m") }
    fun log(source: String, message: String) = sink(source, message)
}
