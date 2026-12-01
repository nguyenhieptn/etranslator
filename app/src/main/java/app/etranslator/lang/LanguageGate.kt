package app.etranslator.lang

import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Lớp 2: cổng ngôn ngữ đặt giữa micro và WebSocket, chạy trên luồng riêng.
 * Giữ ~1–2 s đầu mỗi đoạn nói, nhận diện ngôn ngữ trên máy; nếu đoạn đó đã ở ngôn ngữ đích
 * (ví dụ tiếng Việt khi đang dịch sang tiếng Việt) thì KHÔNG gửi -> không tốn token.
 *
 * Nguyên tắc: thà gửi nhầm còn hơn bỏ nhầm. Chỉ chặn khi mô hình nói rõ là ngôn ngữ đích
 * (bản dịch lọt qua vẫn bị lớp 1 ẩn đi). Đang chặn mà thấy ngôn ngữ khác thì mở lại ngay.
 *
 * Không có mô hình ([lid] trả null) thì cho qua toàn bộ.
 */
class LanguageGate(
    private val lid: () -> LangClassifier?,
    /** Mã ngôn ngữ nói cần chặn cho chiều đang hoạt động (rỗng = không chặn). */
    private val blocked: () -> Set<String>,
    /** Mã ngôn ngữ nguồn đang chờ đợi: nhận ra ngay sau 1 s thì cho qua sớm; kết quả khác phải đợi đủ 2 s. */
    private val expected: () -> Set<String>,
    private val out: (ByteArray) -> Unit,
    private val outPause: (speechMs: Int) -> Unit,
    private val onVerdict: (lang: String, dropped: Boolean) -> Unit,
    private val onDropped: (ms: Int) -> Unit,
) {
    private sealed interface Ev
    private class Chunk(val pcm: ByteArray) : Ev
    private class Pause(val speechMs: Int) : Ev
    private data object Reset : Ev
    private data object Quit : Ev
    private class Barrier(val latch: CountDownLatch) : Ev

    private enum class State { UNDECIDED, PASS, BLOCK }

    private val queue = LinkedBlockingQueue<Ev>()
    private var worker: Thread? = null

    // Chỉ truy cập trên luồng của cổng.
    private var state = State.UNDECIDED
    private val pending = ArrayList<ByteArray>()
    private val window = ArrayDeque<ByteArray>()
    private var sinceCheck = 0
    private var passedInSegment = false
    /** Âm thanh đang bị chặn gần nhất (tối đa 2 s): gửi bù nếu hóa ra chặn nhầm, nên chặn nhầm chỉ gây trễ, không mất tiếng. */
    private val withheld = ArrayDeque<ByteArray>()
    private var model: LangClassifier? = null

    fun start() {
        worker = thread(name = "lang-gate") {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
            model = lid()
            while (true) {
                when (val ev = queue.take()) {
                    is Chunk -> onChunk(ev.pcm)
                    is Pause -> onPause(ev.speechMs)
                    Reset -> resetSegment()
                    Quit -> return@thread
                    is Barrier -> ev.latch.countDown()
                }
            }
        }
    }

    fun stop() {
        queue.clear()
        queue.put(Quit)
        worker = null
    }

    fun chunk(pcm: ByteArray) = queue.put(Chunk(pcm))

    fun pause(speechMs: Int) = queue.put(Pause(speechMs))

    /** Chờ cổng xử lý hết các sự kiện đã đưa vào (dùng cho test). */
    internal fun awaitIdle(timeoutMs: Long = 5_000): Boolean {
        val latch = CountDownLatch(1)
        queue.put(Barrier(latch))
        return latch.await(timeoutMs, TimeUnit.MILLISECONDS)
    }

    /** Đổi chiều dịch (ngôn ngữ cần chặn đổi theo): bỏ phần đang giữ và quyết định lại từ đầu. */
    fun reset() = queue.put(Reset)

    private fun onChunk(pcm: ByteArray) {
        val m = model
        val block = blocked().let { if (it.isEmpty()) it else it + NOISE }
        if (m == null || block.isEmpty()) {
            send(pcm)
            return
        }
        window.addLast(pcm)
        if (window.size > WINDOW_CHUNKS) window.removeFirst()
        when (state) {
            State.UNDECIDED -> {
                pending += pcm
                when (pending.size) {
                    FIRST_CHUNKS -> {
                        // Sau 1 s: chắc chắn là ngôn ngữ khác thì cho qua luôn để đỡ trễ.
                        val lang = classify(m, pending) ?: return pass()
                        // Whisper hay đoán "en" cho tiếng ồn/câu không rõ -> chỉ tin ngôn ngữ nguồn đang chờ.
                        if (lang !in block && lang in expected()) pass(lang)
                    }
                    WINDOW_CHUNKS -> {
                        val lang = classify(m, pending) ?: return pass()
                        if (lang in block) drop(lang) else pass(lang)
                    }
                }
            }
            State.PASS -> {
                send(pcm)
                if (++sinceCheck >= RECHECK_CHUNKS) {
                    sinceCheck = 0
                    val lang = classify(m, window) ?: return
                    if (lang in block) {
                        state = State.BLOCK
                        onVerdict(lang, true)
                    }
                }
            }
            State.BLOCK -> {
                withhold(pcm)
                if (++sinceCheck >= RECHECK_CHUNKS) {
                    sinceCheck = 0
                    val lang = classify(m, window) ?: return
                    if (lang !in block) {
                        // Người nói đổi sang ngôn ngữ khác (hoặc vừa chặn nhầm): gửi bù phần vừa chặn.
                        state = State.PASS
                        onVerdict(lang, false)
                        onDropped(-withheld.size * CHUNK_MS)
                        withheld.forEach(::send)
                        withheld.clear()
                    }
                }
            }
        }
    }

    private fun onPause(speechMs: Int) {
        val m = model
        if (state == State.UNDECIDED && pending.isNotEmpty() && m != null) {
            // Đoạn ngắn chưa kịp quyết định: đủ dài thì nhận diện, quá ngắn ("ừ", "对") thì cho qua.
            val lang = if (pending.size >= MIN_CLASSIFY_CHUNKS) classify(m, pending) else null
            if (lang != null && (lang in blocked() || lang in NOISE)) drop(lang) else pass(lang)
        }
        val sent = passedInSegment
        resetSegment()
        outPause(if (sent) speechMs else 0)
    }

    private fun pass(lang: String? = null) {
        state = State.PASS
        sinceCheck = 0
        lang?.let { onVerdict(it, false) }
        pending.forEach(::send)
        pending.clear()
    }

    private fun drop(lang: String) {
        state = State.BLOCK
        sinceCheck = 0
        onVerdict(lang, true)
        pending.forEach(::withhold)
        pending.clear()
    }

    private fun withhold(pcm: ByteArray) {
        onDropped(CHUNK_MS)
        withheld.addLast(pcm)
        if (withheld.size > WINDOW_CHUNKS) withheld.removeFirst()
    }

    private fun send(pcm: ByteArray) {
        passedInSegment = true
        out(pcm)
    }

    private fun resetSegment() {
        pending.clear()
        window.clear()
        withheld.clear()
        state = State.UNDECIDED
        sinceCheck = 0
        passedInSegment = false
    }

    private fun classify(m: LangClassifier, pcm: Collection<ByteArray>): String? = try {
        val t = SystemClock.elapsedRealtime()
        m.detect(pcm.toList()).also {
            log { "lid=$it ${pcm.size * CHUNK_MS}ms in ${SystemClock.elapsedRealtime() - t}ms" }
        }
    } catch (e: Exception) {
        log { "classify failed: $e" }
        null
    }

    private inline fun log(msg: () -> String) {
        runCatching { Log.d("LanguageGate", msg()) }
    }

    private companion object {
        const val CHUNK_MS = 100
        const val FIRST_CHUNKS = 10      // 1 s: quyết định sớm nếu rõ ràng
        const val WINDOW_CHUNKS = 20     // 2 s: quyết định chắc chắn
        const val RECHECK_CHUNKS = 10    // kiểm tra lại mỗi 1 s trên cửa sổ 2 s gần nhất
        const val MIN_CLASSIFY_CHUNKS = 6
        /** Nhãn Whisper hay gán cho đoạn không có tiếng người (log thật trên S25): coi là ồn, không gửi. */
        val NOISE = setOf("nn")
    }
}
