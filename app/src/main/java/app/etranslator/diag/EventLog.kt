package app.etranslator.diag

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Nhật ký sự kiện kỹ thuật (kết nối, lỗi, mạng, số token) ghi ra file riêng của app để tra lại sau:
 * logcat của máy chỉ giữ được vài chục phút. KHÔNG ghi nội dung câu nói/bản dịch hay API key.
 * File: files/logs/events.log; đầy [MAX_BYTES] thì đổi thành events.1.log (giữ 1 file cũ). Đọc bằng:
 *   adb shell run-as app.etranslator cat files/logs/events.log
 */
object EventLog {
    private const val TAG = "eTranslator"
    private const val MAX_BYTES = 1024 * 1024L
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "event-log").apply { isDaemon = true } }
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US) // chỉ dùng trên luồng [io]
    @Volatile private var dir: File? = null

    fun init(context: Context) {
        dir = File(context.applicationContext.filesDir, "logs")
    }

    /** [source]: nơi phát sinh (vd. "THEM zh>vi", "engine", "net"). Không chặn luồng gọi. */
    fun log(source: String, message: String) {
        val line = "$source: ${message.replace('\n', ' ')}"
        runCatching { Log.i(TAG, line) }
        val d = dir ?: return
        val at = System.currentTimeMillis()
        io.execute {
            runCatching {
                d.mkdirs()
                val f = File(d, "events.log")
                if (f.length() > MAX_BYTES) {
                    val old = File(d, "events.1.log")
                    old.delete()
                    f.renameTo(old)
                }
                f.appendText("${stamp.format(Date(at))} $line\n")
            }
        }
    }
}
