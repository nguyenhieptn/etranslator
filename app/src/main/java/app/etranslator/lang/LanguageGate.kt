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
 * Giữ tối đa 3 s đầu mỗi đoạn nói, nhận diện ngôn ngữ trên máy; nếu đoạn đó đã ở ngôn ngữ đích
 * (ví dụ tiếng Việt khi đang dịch sang tiếng Việt) thì KHÔNG gửi -> không tốn token.
 *
 * Cách quyết định (chọn tham số trên ~35 phút dùng thật, kiểm tra trên ~20 phút khác; xem lang/CLAUDE.md):
 * - Mỗi 1 s, hai mô hình ([voters]: Whisper tiny + ECAPA, khác họ nên sai ở chỗ khác) chấm 3 s âm thanh gần nhất
 *   (1 s, 2 s ở đầu đoạn). Mỗi mô hình so ngôn ngữ đích với ngôn ngữ nguồn:
 *   x_m = điểm(đích) − max(điểm(nguồn), điểm(ngôn ngữ app còn lại) − biên của mô hình), rồi x = Σ trọng số·x_m − [blockBias].
 *   Không dùng nhãn cao nhất trong 99 ngôn ngữ (đổi liên tục, gây lọt). Ngôn ngữ thứ ba (vd. tiếng Anh khi dịch
 *   Trung→Việt) chỉ tính khi vượt hẳn: không có biên thì giọng tiếng Anh rõ ràng bị chặn ~50%.
 * - Cộng dồn có quên: e = 0,7·e + x, kẹp trong [−3, 3]. Cửa sổ mà Whisper xếp "nn" (không phải tiếng người) cao nhất bỏ qua.
 * - Đầu đoạn: e < −1,5 (rõ là ngôn ngữ nguồn) thì cho qua ngay; không thì đến 3 s: e > 0 hoặc chỉ toàn ồn -> chặn,
 *   ngược lại cho qua. Đoạn kết thúc sớm hơn thì quyết định lúc ngắt; ngắn hơn 0,6 s thì cho qua.
 * - Đang gửi: e > 1 -> chặn. Đang chặn: e < −1 -> mở lại và gửi bù ≤2 s vừa chặn (chặn nhầm chủ yếu chỉ gây trễ).
 *
 * Không có mô hình ([lid] trả null), một mô hình lỗi khi chấm, hoặc chiều dịch không rõ thì cho qua.
 */
class LanguageGate(
    /** Các mô hình nhận diện ngôn ngữ (thường là [voters]); gọi một lần trên luồng của cổng, null/rỗng = cho qua hết. */
    private val lid: () -> List<LidVoter>?,
    /** Ngôn ngữ cần chặn = ngôn ngữ đích của chiều đang hoạt động ("vi", "zh", "en"; null = không chặn). */
    private val blocked: () -> String?,
    /** Ngôn ngữ nguồn của chiều đang hoạt động. */
    private val source: () -> String?,
    private val out: (ByteArray) -> Unit,
    private val outPause: (speechMs: Int) -> Unit,
    private val onVerdict: (lang: String, dropped: Boolean) -> Unit,
    private val onDropped: (ms: Int) -> Unit,
    /** Gỡ lỗi: nhận âm thanh, điểm và quyết định của từng đoạn (null = không ghi). */
    private val trace: GateTrace? = null,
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
    private var passedInSegment = false
    /** Bằng chứng cộng dồn: dương = ngôn ngữ đích (chặn), âm = ngôn ngữ nguồn. */
    private var evidence = 0f
    /** Đã có ít nhất một cửa sổ là tiếng người (Whisper không xếp "nn" cao nhất). */
    private var heardSpeech = false
    /** Số khối 100 ms đã vào / đã gửi (kể cả gửi bù) trong đoạn hiện tại. */
    private var segChunks = 0
    private var segSent = 0
    /** Âm thanh đang bị chặn gần nhất (tối đa 2 s): gửi bù nếu hóa ra chặn nhầm. */
    private val withheld = ArrayDeque<ByteArray>()
    private var model: List<LidVoter>? = null

    fun start() {
        worker = thread(name = "lang-gate") {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
            model = lid()?.takeIf { it.isNotEmpty() }
            while (true) {
                when (val ev = queue.take()) {
                    is Chunk -> onChunk(ev.pcm)
                    is Pause -> onPause(ev.speechMs)
                    Reset -> {
                        endSegment("reset", 0)
                        resetSegment()
                    }
                    Quit -> {
                        endSegment("stop", 0)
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

    private fun onChunk(pcm: ByteArray) {
        val blk = blocked()
        val src = source()
        trace?.let {
            if (segChunks == 0) it.begin(blk, src)
            it.chunk(pcm)
        }
        segChunks++
        val m = model
        if (m == null || blk == null || src == null || blk == src) {
            send(pcm)
            return
        }
        window.addLast(pcm)
        if (window.size > WINDOW_CHUNKS) window.removeFirst()
        val due = segChunks % CHECK_CHUNKS == 0
        when (state) {
            State.UNDECIDED -> {
                pending += pcm
                if (!due) return
                if (!measure(m, window, blk, src)) return pass(null)
                if (heardSpeech && evidence < -EARLY_PASS) pass(src) // rõ là ngôn ngữ nguồn: đỡ trễ
                else if (segChunks >= DECIDE_CHUNKS) decide(blk, src)
            }
            State.PASS -> {
                send(pcm)
                if (due && measure(m, window, blk, src) && evidence > BLOCK_AT) {
                    setState(State.BLOCK, blk)
                    onVerdict(blk, true)
                }
            }
            State.BLOCK -> {
                withhold(pcm)
                if (due && (!measure(m, window, blk, src) || evidence < -UNBLOCK_AT)) unblock(src)
            }
        }
    }

    private fun onPause(speechMs: Int) {
        if (state == State.UNDECIDED && pending.isNotEmpty()) {
            // Đoạn kết thúc trước khi kịp quyết định: đủ dài thì chấm nốt phần cuối, quá ngắn ("ừ", "对") thì cho qua.
            val m = model
            val blk = blocked()
            val src = source()
            when {
                m == null || blk == null || src == null || blk == src || pending.size < MIN_CLASSIFY_CHUNKS -> pass(null)
                pending.size % CHECK_CHUNKS != 0 && !measure(m, window, blk, src) -> pass(null)
                else -> decide(blk, src)
            }
        }
        val sent = passedInSegment
        endSegment("pause", speechMs)
        resetSegment()
        outPause(if (sent) speechMs else 0)
    }

    /**
     * Cho mọi mô hình chấm [chunks] (lần lượt, trên luồng này) và cộng vào [evidence]. Trả về false nếu một mô hình lỗi
     * (người gọi cho qua: thà gửi nhầm còn hơn bỏ nhầm). Cửa sổ mà Whisper xếp tiếng ồn ("nn") cao nhất không thêm bằng chứng.
     */
    private fun measure(voters: List<LidVoter>, chunks: Collection<ByteArray>, blk: String, src: String): Boolean {
        val ms = chunks.size * CHUNK_MS
        val t = SystemClock.elapsedRealtime()
        val pcm = chunks.toList()
        val parts = LinkedHashMap<String, Float>()
        var top: String? = null
        var noise = false
        var sum = 0f
        for (v in voters) {
            val lg = try {
                v.scorer.scores(pcm)
            } catch (e: Exception) {
                log { "${v.name} failed: $e" }
                trace?.check(ms, top, null, evidence, SystemClock.elapsedRealtime() - t, parts)
                return false
            }
            val vTop = lg.maxByOrNull { it.value }?.key
            if (top == null) top = vTop
            if (v.detectsNoise && vTop == NOISE) noise = true
            val b = lg[blk]
            val s = lg[src]
            if (b == null || s == null) {
                trace?.check(ms, top, null, evidence, SystemClock.elapsedRealtime() - t, parts)
                return false
            }
            var rival: Float = s
            for (o in SPOKEN) {
                val other = lg[o]
                if (o != blk && o != src && other != null) rival = maxOf(rival, other - v.otherMargin)
            }
            parts[v.name] = b - rival
            sum += v.weight * (b - rival)
        }
        val took = SystemClock.elapsedRealtime() - t
        val x = sum - blockBias(blk, src)
        if (!noise) {
            evidence = (evidence * DECAY + x).coerceIn(-UNBLOCK_AT * CAP, BLOCK_AT * CAP)
            heardSpeech = true
        }
        log {
            "lid top=$top $blk-$src=${"%.2f".format(x)} " +
                parts.entries.joinToString(" ") { "${it.key}=${"%.2f".format(it.value)}" } +
                " ev=${"%.2f".format(evidence)} ${ms}ms in ${took}ms"
        }
        trace?.check(ms, top, x, evidence, took, parts)
        return true
    }

    /** Quyết định ở 3 s (hoặc lúc đoạn kết thúc sớm): nghiêng về ngôn ngữ đích, hoặc chỉ toàn tiếng ồn -> chặn. */
    private fun decide(blk: String, src: String) {
        if (!heardSpeech || evidence > 0f) drop(if (heardSpeech) blk else NOISE) else pass(src)
    }

    private fun pass(lang: String?) {
        setState(State.PASS, lang)
        lang?.let { onVerdict(it, false) }
        pending.forEach(::send)
        pending.clear()
    }

    private fun drop(lang: String) {
        setState(State.BLOCK, lang)
        onVerdict(lang, true)
        pending.forEach(::withhold)
        pending.clear()
    }

    /** Người nói đổi sang ngôn ngữ nguồn (hoặc vừa chặn nhầm): gửi bù phần vừa chặn. */
    private fun unblock(lang: String) {
        setState(State.PASS, lang)
        onVerdict(lang, false)
        onDropped(-withheld.size * CHUNK_MS)
        withheld.forEach(::send)
        withheld.clear()
    }

    private fun withhold(pcm: ByteArray) {
        onDropped(CHUNK_MS)
        withheld.addLast(pcm)
        if (withheld.size > REPLAY_CHUNKS) withheld.removeFirst()
    }

    private fun send(pcm: ByteArray) {
        passedInSegment = true
        segSent++
        out(pcm)
    }

    private fun setState(next: State, lang: String?) {
        state = next
        log { "-> $next ($lang) at ${segChunks * CHUNK_MS}ms" }
        trace?.verdict(next == State.PASS, lang)
    }

    private fun endSegment(reason: String, speechMs: Int) {
        if (segChunks > 0) trace?.end(reason, speechMs, segSent * CHUNK_MS)
    }

    private fun resetSegment() {
        pending.clear()
        window.clear()
        withheld.clear()
        state = State.UNDECIDED
        evidence = 0f
        heardSpeech = false
        passedInSegment = false
        segChunks = 0
        segSent = 0
    }

    private inline fun log(msg: () -> String) {
        runCatching { Log.d("LanguageGate", msg()) }
    }

    internal companion object {
        const val CHUNK_MS = 100
        const val CHECK_CHUNKS = 10      // chấm mỗi 1 s
        const val WINDOW_CHUNKS = 30     // trên 3 s âm thanh gần nhất
        const val DECIDE_CHUNKS = 30     // quyết định đầu đoạn muộn nhất ở 3 s
        const val REPLAY_CHUNKS = 20     // mở lại thì gửi bù ≤2 s (3 s: lọt Việt 31% -> 35%, chặn nhầm Trung chỉ 4% -> 3%)
        const val MIN_CLASSIFY_CHUNKS = 6
        const val DECAY = 0.7f
        const val BLOCK_AT = 1f
        const val UNBLOCK_AT = 1f
        /** Phải < CAP·UNBLOCK_AT (= 3), nếu không thì không bao giờ cho qua sớm và câu nào cũng chờ đủ 3 s. */
        const val EARLY_PASS = 1.5f
        /** Kẹp bằng chứng trong [−CAP·UNBLOCK_AT, CAP·BLOCK_AT] để người nói đổi ngôn ngữ thì cổng đổi theo kịp. */
        const val CAP = 3f
        /** Các ngôn ngữ app hỗ trợ (data.LANGUAGES). */
        val SPOKEN = listOf("vi", "zh", "en")
        /**
         * Biên cho ngôn ngữ thứ ba của Whisper tiny (logit). Chỉ dùng Whisper: giọng đọc tiếng Anh ở phiên Trung→Việt
         * được gửi 47% -> 100% khi có biên.
         */
        const val WHISPER_MARGIN = 4f
        /** Trọng số và biên của ECAPA (log-xác suất), cộng với Whisper trọng số 1. Chỉnh cùng [blockBias]. */
        const val ECAPA_WEIGHT = 1f
        const val ECAPA_MARGIN = 2f
        /** Nhãn Whisper cho đoạn không có tiếng người (ECAPA thì "nn" là tiếng Na Uy Nynorsk thật). */
        const val NOISE = "nn"

        /** Các mô hình của cổng trong app. */
        fun voters(whisper: LangScorer, ecapa: LangScorer) = listOf(
            LidVoter("whisper", whisper, weight = 1f, otherMargin = WHISPER_MARGIN, detectsNoise = true),
            LidVoter("ecapa", ecapa, weight = ECAPA_WEIGHT, otherMargin = ECAPA_MARGIN),
        )

        /**
         * Trừ vào x: chặn [blocked] cần bằng chứng mạnh hơn bao nhiêu. Chỉnh 07/12/2026 trên điểm thật của hai buổi Nghe
         * Trung→Việt (~45 phút; Whisper: điểm máy ghi / ONNX Runtime 1.28; ECAPA: chấm lại), chọn trên một buổi rồi kiểm
         * tra trên buổi kia. Tổng điểm lệch hẳn về tiếng Việt (ECAPA nhận tiếng Việt rất chắc, tiếng Trung thì không):
         * - chặn tiếng Việt, nguồn tiếng Trung (Nghe): 3 -> lọt Việt 28% / 26%, chặn nhầm Trung 3,1% / 4,7%, gửi tiếng Anh
         *   93% / 63% (hai buổi). Chỉ Whisper (bộ C trước đó): lọt 43% / 42%, chặn nhầm 3,3% / 4,5%, tiếng Anh 92% / 56%;
         * - chặn tiếng Trung, nguồn tiếng Việt (Nói; đảo vai trên cùng bản ghi): 2 -> chặn nhầm 1,3% / 0,5% lời tiếng Việt,
         *   tiếng Trung vẫn gửi 46% / 53% (chỉ Whisper, lệch 3: 2,6% / 0,5% và 47% / 52%). Ở chiều này mất lời của chính
         *   người dùng là tệ nhất nên chọn thận trọng;
         * - các cặp có tiếng Anh chưa có số đo: dùng mức thận trọng của chiều Nói.
         */
        fun blockBias(blocked: String, source: String): Float =
            if (blocked == "vi" && source == "zh") 3f else 2f
    }
}

/**
 * Theo dõi cổng để gỡ lỗi (xem diag/DebugRecorder). Gọi trên luồng của cổng, theo thứ tự:
 * [begin] ở khối đầu của mỗi đoạn, rồi [chunk]/[check]/[verdict], và [end] khi đoạn kết thúc
 * ("pause": VAD ngắt, "reset": đổi chiều, "stop": dừng).
 */
interface GateTrace {
    fun begin(blocked: String?, source: String?)
    fun chunk(pcm: ByteArray)
    /**
     * Một lần chấm trên [windowMs] âm thanh gần nhất: [top] = nhãn cao nhất của Whisper trong 99 ngôn ngữ (null = lỗi),
     * [score] = điểm tổng x đã trừ độ lệch (null = lỗi), [evidence] = bằng chứng cộng dồn sau lần chấm,
     * [parts] = điểm riêng x_m của từng mô hình (chưa nhân trọng số, chưa trừ độ lệch), để chỉnh lại tham số từ bản ghi.
     */
    fun check(windowMs: Int, top: String?, score: Float?, evidence: Float, tookMs: Long, parts: Map<String, Float>)
    fun verdict(pass: Boolean, lang: String?)
    /** [sentMs]: lượng âm thanh của đoạn đã gửi lên server (kể cả gửi bù). */
    fun end(reason: String, speechMs: Int, sentMs: Int)
}
