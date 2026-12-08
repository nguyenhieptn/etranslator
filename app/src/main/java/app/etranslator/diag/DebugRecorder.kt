package app.etranslator.diag

import android.content.Context
import android.util.Log
import app.etranslator.lang.GateTrace
import app.etranslator.lang.ScriptLang
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Ghi âm để gỡ lỗi bộ lọc ngôn ngữ (Cài đặt > Gỡ lỗi, mặc định TẮT).
 * KHÁC [EventLog]: bản ghi này CÓ NỘI DUNG (âm thanh đi vào cổng ngôn ngữ, chữ câu gốc/bản dịch). Chỉ nằm trong
 * bộ nhớ riêng của app, không gửi đi đâu; tự xóa sau [MAX_AGE_MS], giới hạn [MAX_BYTES]; xóa được trong Cài đặt.
 *
 * Mỗi lần bấm chạy = một thư mục files/debug/<yyyyMMdd-HHmmss>/ gồm:
 * - seg-0001.wav…: PCM16 mono 16 kHz của từng đoạn nói đi vào cổng (giữa hai lần VAD ngắt, đoạn dài cắt mỗi 2 phút);
 * - timeline.jsonl: mỗi dòng một sự kiện, `t` = epoch ms. `ev`: start/stop/active (engine), seg (một đoạn: nhãn Whisper
 *   và điểm từng mô hình theo từng lần kiểm tra, quyết định chặn/cho qua, số ms đã gửi), src/trans (chữ câu gốc/bản dịch, `final`),
 *   pair, audio (gói audio đầu tiên của một bản dịch), skip (lớp 1 ẩn câu).
 * Kéo về máy tính: adb exec-out run-as app.etranslator tar c files/debug > debug.tar
 */
class DebugRecorder private constructor(private val root: File) {
    private val session = File(root, SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()))
    private var segNo = 0 // chỉ dùng trên luồng [io]
    private val audioSeen: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Một sự kiện chung; [where] = nơi phát sinh ("engine", "THEM zh>vi"...). */
    fun event(where: String, ev: String, extra: JsonObjectBuilder.() -> Unit = {}) {
        val line = buildJsonObject {
            put("t", System.currentTimeMillis())
            put("dir", where)
            put("ev", ev)
            extra()
        }
        io.execute { append(line) }
    }

    /** Chữ câu gốc ([source]) hoặc bản dịch; [final] = bản chốt thay cho các phần đã nhận. */
    fun text(where: String, source: Boolean, itemId: String, text: String, final: Boolean) =
        event(where, if (source) "src" else "trans") {
            put("id", itemId)
            put("final", final)
            put("text", text)
            if (final) put("script", ScriptLang.detect(text))
        }

    /** Chỉ ghi gói audio ĐẦU TIÊN của mỗi bản dịch (để biết lúc bắt đầu phát). */
    fun audio(where: String, itemId: String?) {
        if (audioSeen.add("$where/$itemId")) event(where, "audio") { put("id", itemId) }
    }

    /** Bộ theo dõi cho cổng ngôn ngữ; [where] đọc chiều đang dùng lúc đầu mỗi đoạn. */
    fun gateTrace(where: () -> String): GateTrace = object : GateTrace {
        // Chỉ dùng trên luồng của cổng.
        private var pcm = ByteArrayOutputStream()
        private var label = ""
        private var start = 0L
        private var blocked: String? = null
        private var source: String? = null
        private var chunks = 0
        private val checks = ArrayList<JsonObject>()
        private val verdicts = ArrayList<JsonObject>()

        override fun begin(blocked: String?, source: String?) {
            label = where()
            this.blocked = blocked
            this.source = source
            reset()
        }

        private fun reset() {
            start = System.currentTimeMillis()
            pcm = ByteArrayOutputStream()
            chunks = 0
            checks.clear()
            verdicts.clear()
        }

        override fun chunk(pcm: ByteArray) {
            if (chunks >= MAX_SEG_CHUNKS) {
                // Đoạn rất dài (nói liên tục): cắt ra để không giữ quá nhiều trong bộ nhớ.
                flush("split", 0, -1)
                reset()
            }
            this.pcm.write(pcm)
            chunks++
        }

        override fun check(
            windowMs: Int, top: String?, score: Float?, evidence: Float, tookMs: Long, parts: Map<String, Float>,
        ) {
            checks += buildJsonObject {
                put("at", chunks * CHUNK_MS)
                put("win", windowMs)
                put("top", top)
                put("x", score?.let { Math.round(it * 100) / 100.0 })
                // Điểm riêng của từng mô hình (chưa trọng số, chưa độ lệch): chỉnh lại tham số từ bản ghi mà không chạy lại mô hình.
                if (parts.isNotEmpty()) put("xs", buildJsonObject { parts.forEach { (k, v) -> put(k, Math.round(v * 100) / 100.0) } })
                put("ev", Math.round(evidence * 100) / 100.0)
                put("took", tookMs)
            }
        }

        override fun verdict(pass: Boolean, lang: String?) {
            verdicts += buildJsonObject {
                put("at", chunks * CHUNK_MS)
                put("pass", pass)
                put("lang", lang)
            }
        }

        override fun end(reason: String, speechMs: Int, sentMs: Int) = flush(reason, speechMs, sentMs)

        private fun flush(reason: String, speechMs: Int, sentMs: Int) {
            if (chunks == 0) return
            val audio = pcm.toByteArray()
            val line = buildJsonObject {
                put("t", start)
                put("dir", label)
                put("ev", "seg")
                put("ms", chunks * CHUNK_MS)
                put("block", blocked)
                put("source", source)
                putJsonArray("checks") { checks.forEach { add(it) } }
                putJsonArray("verdicts") { verdicts.forEach { add(it) } }
                if (sentMs >= 0) put("sentMs", sentMs) // -1: đoạn bị cắt giữa chừng, số đã gửi tính ở phần cuối
                put("speechMs", speechMs)
                put("end", reason)
            }
            io.execute {
                val name = "seg-%04d.wav".format(++segNo)
                runCatching {
                    session.mkdirs()
                    writeWav(File(session, name), audio)
                }.onFailure { Log.w(TAG, "wav failed: $it") }
                append(JsonObject(line + ("file" to JsonPrimitive(name))))
                enforceCap(root)
            }
        }
    }

    private fun append(line: JsonObject) {
        runCatching {
            session.mkdirs()
            File(session, "timeline.jsonl").appendText(line.toString() + "\n")
        }.onFailure { Log.w(TAG, "timeline failed: $it") }
    }

    companion object {
        private const val TAG = "DebugRecorder"
        private const val RATE = 16_000
        private const val CHUNK_MS = 100
        private const val MAX_SEG_CHUNKS = 1_200 // 2 phút
        private const val MAX_BYTES = 250L * 1024 * 1024 // ~2 giờ âm thanh
        private const val MAX_AGE_MS = 7L * 24 * 3600 * 1000
        private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "debug-rec").apply { isDaemon = true } }

        private fun rootOf(context: Context) = File(context.applicationContext.filesDir, "debug")

        /** Bắt đầu một phiên ghi mới; xóa luôn các phiên quá hạn. */
        fun open(context: Context): DebugRecorder {
            val root = rootOf(context)
            io.execute {
                val cutoff = System.currentTimeMillis() - MAX_AGE_MS
                root.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
            }
            return DebugRecorder(root)
        }

        /** Số đoạn âm thanh đã ghi và tổng dung lượng (byte) của mọi phiên. */
        fun stats(context: Context): Pair<Int, Long> {
            val files = rootOf(context).walkTopDown().filter { it.isFile }.toList()
            return files.count { it.name.endsWith(".wav") } to files.sumOf { it.length() }
        }

        /** Xóa toàn bộ bản ghi (chạy nền, cùng hàng đợi với việc ghi). */
        fun clear(context: Context) {
            val root = rootOf(context)
            io.execute { root.deleteRecursively() }
        }

        /** Vượt [MAX_BYTES] thì xóa các đoạn âm thanh cũ nhất (giữ timeline). */
        private fun enforceCap(root: File) {
            val wavs = root.walkTopDown().filter { it.isFile && it.name.endsWith(".wav") }.toMutableList()
            var total = wavs.sumOf { it.length() }
            if (total <= MAX_BYTES) return
            wavs.sortBy { it.lastModified() }
            for (f in wavs) {
                if (total <= MAX_BYTES * 9 / 10) break
                total -= f.length()
                f.delete()
            }
        }

        private fun writeWav(file: File, pcm: ByteArray) {
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVE".toByteArray())
                put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
                putInt(RATE); putInt(RATE * 2); putShort(2); putShort(16)
                put("data".toByteArray()); putInt(pcm.size)
            }
            file.outputStream().use {
                it.write(header.array())
                it.write(pcm)
            }
        }
    }
}
