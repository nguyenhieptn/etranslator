package app.etranslator.lang

import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Lớp 2 trên Android: chạy [GateLogic] (logic dùng chung với iOS, trong module shared) trên luồng riêng "lang-gate",
 * vì mỗi lần chấm hai mô hình mất ~0,3 s. Cách quyết định và các con số: xem [GateLogic] và lang/CLAUDE.md.
 */
class LanguageGate(
    /** Các mô hình nhận diện ngôn ngữ (thường là [voters]); gọi một lần trên luồng của cổng, null/rỗng = cho qua hết. */
    private val lid: () -> List<LidVoter>?,
    /** Ngôn ngữ cần chặn = ngôn ngữ đích của chiều đang hoạt động ("vi", "zh", "en"; null = không chặn). */
    blocked: () -> String?,
    /** Ngôn ngữ nguồn của chiều đang hoạt động. */
    source: () -> String?,
    out: (ByteArray) -> Unit,
    outPause: (speechMs: Int) -> Unit,
    onVerdict: (lang: String, dropped: Boolean) -> Unit,
    onDropped: (ms: Int) -> Unit,
    /** Gỡ lỗi: nhận âm thanh, điểm và quyết định của từng đoạn (null = không ghi). */
    trace: GateTrace? = null,
) {
    private sealed interface Ev
    private class Chunk(val pcm: ByteArray) : Ev
    private class Pause(val speechMs: Int) : Ev
    private data object Reset : Ev
    private data object Quit : Ev
    private class Barrier(val latch: CountDownLatch) : Ev

    private val queue = LinkedBlockingQueue<Ev>()
    private var worker: Thread? = null
    private val logic = GateLogic(
        blocked, source, out, outPause, onVerdict, onDropped, trace,
        clock = SystemClock::elapsedRealtime,
        log = { msg -> runCatching { Log.d("LanguageGate", msg) } },
    )

    fun start() {
        worker = thread(name = "lang-gate") {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
            logic.model = lid()
            while (true) {
                when (val ev = queue.take()) {
                    is Chunk -> logic.chunk(ev.pcm)
                    is Pause -> logic.pause(ev.speechMs)
                    Reset -> logic.reset()
                    Quit -> {
                        logic.stop()
                        return@thread
                    }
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

    companion object {
        /** Các mô hình của cổng trong app. */
        fun voters(whisper: LangScorer, ecapa: LangScorer) = GateLogic.voters(whisper, ecapa)
    }
}
