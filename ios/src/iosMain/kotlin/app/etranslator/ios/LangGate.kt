package app.etranslator.ios

import app.etranslator.lang.GateLogic
import app.etranslator.lang.GateTrace
import app.etranslator.lang.LidVoter
import app.etranslator.platform.Log
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CloseableCoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext

/**
 * Lớp 2 trên iOS: chạy [GateLogic] (dùng chung với Android) trên một luồng riêng "lang-gate", vì mỗi lần chấm hai mô hình
 * mất vài trăm ms. Như `LanguageGate` của Android: nạp mô hình ([lid]) trên luồng của cổng rồi xử lý lần lượt các sự kiện.
 * Ghi vào nhật ký mỗi quyết định, và lúc dừng ghi thống kê thời gian chấm (để đo trên iPhone thật).
 */
@OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)
class LangGate(
    private val lid: () -> List<LidVoter>?,
    blocked: () -> String?,
    source: () -> String?,
    out: (ByteArray) -> Unit,
    outPause: (speechMs: Int) -> Unit,
    onVerdict: (lang: String, dropped: Boolean) -> Unit,
    onDropped: (ms: Int) -> Unit,
) {
    private sealed interface Ev
    private class Chunk(val pcm: ByteArray) : Ev
    private class Pause(val speechMs: Int) : Ev
    private data object Reset : Ev

    private val thread: CloseableCoroutineDispatcher = newSingleThreadContext("lang-gate")
    private val events = Channel<Ev>(Channel.UNLIMITED)
    @Volatile private var stopped = false
    /** Thời gian mỗi lần chấm (ms) theo độ dài cửa sổ, chỉ dùng trên luồng của cổng. */
    private val took = HashMap<Int, MutableList<Long>>()

    private val stats = object : GateTrace {
        override fun begin(blocked: String?, source: String?) {}
        override fun chunk(pcm: ByteArray) {}
        override fun check(windowMs: Int, top: String?, score: Float?, evidence: Float, tookMs: Long, parts: Map<String, Float>) {
            if (score != null) took.getOrPut(windowMs) { ArrayList() } += tookMs
        }
        override fun verdict(pass: Boolean, lang: String?) {}
        override fun end(reason: String, speechMs: Int, sentMs: Int) {}
    }

    private val logic = GateLogic(
        blocked, source, out, outPause, onVerdict, onDropped, stats, clock = ::monoMs,
        // Chỉ ghi quyết định; điểm từng lần chấm (mỗi giây) sẽ làm nhật ký 1 MB đầy quá nhanh.
        log = { msg -> if (msg.startsWith("->") || msg.contains("failed")) Log.log("gate", msg) },
    )

    fun start() {
        CoroutineScope(thread).launch {
            val t0 = monoMs()
            logic.model = lid()
            Log.log("gate", "models ${if (logic.model != null) "ready" else "missing (pass all)"} after ${monoMs() - t0} ms")
            for (ev in events) {
                if (stopped) break
                when (ev) {
                    is Chunk -> logic.chunk(ev.pcm)
                    is Pause -> logic.pause(ev.speechMs)
                    Reset -> logic.reset()
                }
            }
            logic.stop()
            logStats()
            thread.close()
        }
    }

    /** Dừng: bỏ các sự kiện còn chờ (như Android), luồng của cổng tự kết thúc. */
    fun stop() {
        stopped = true
        events.close()
    }

    fun chunk(pcm: ByteArray) {
        events.trySend(Chunk(pcm))
    }

    fun pause(speechMs: Int) {
        events.trySend(Pause(speechMs))
    }

    /** Đổi chiều dịch: bỏ phần đang giữ và quyết định lại từ đầu. */
    fun reset() {
        events.trySend(Reset)
    }

    private fun logStats() {
        if (took.isEmpty()) return
        Log.log(
            "gate",
            "lid timing " + took.entries.sortedBy { it.key }.joinToString("; ") { (ms, list) ->
                val s = list.sorted()
                "${ms}ms window: n=${s.size} median=${s[s.size / 2]} p99=${s[(s.size * 99 / 100).coerceAtMost(s.lastIndex)]} max=${s.last()} ms"
            },
        )
    }
}
