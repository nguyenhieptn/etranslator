@file:OptIn(ExperimentalAtomicApi::class)

package app.etranslator.ios

import app.etranslator.platform.Lock
import app.etranslator.platform.Log
import app.etranslator.platform.locked
import app.etranslator.qwen.KtorWs
import app.etranslator.qwen.Link
import app.etranslator.qwen.QwenSession
import app.etranslator.qwen.SessionConfig
import app.etranslator.qwen.Usage
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import platform.AVFAudio.AVAudioApplication
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSUUID

/** ME = Nói (tôi nói tiếng mình, dịch sang tiếng họ, ra loa); THEM = Nghe (họ nói, dịch sang tiếng tôi, vào tai nghe). */
enum class Dir { ME, THEM }

data class Line(val dir: Dir, val sourceId: String?, val transId: String?, val source: String = "", val translation: String = "")

data class EngineState(
    val active: Dir? = null,
    val links: Map<Dir, Link> = emptyMap(),
    val linkNote: String? = null,
    val error: String? = null,
    val lines: List<Line> = emptyList(),
    val hearing: Boolean = false,
    val mic: Float = 0f,
    val out: Float = 0f,
    val costUsd: Double = 0.0,
    val myLang: String = "vi",
    val theirLang: String = "zh",
) {
    val running get() = active != null
}

/** Đồng hồ đơn điệu (ms). */
fun monoMs(): Long = (NSProcessInfo.processInfo.systemUptime * 1000).toLong()

/**
 * Bộ máy dịch của bản iPhone, cùng cách làm với TranslatorEngine của Android:
 * - mở sẵn 2 phiên Qwen (THEM -> tiếng tôi, ME -> tiếng họ), đổi chiều chỉ đổi luồng micro + đường âm thanh;
 * - phát hiện tiếng nói bằng năng lượng (chưa có Silero trên iOS) để không gửi khoảng lặng (tính phí theo giây gửi);
 * - chống vọng: bản dịch đang ra loa thì bỏ micro; chiều Nói giữ bản dịch tới khi tôi ngừng nói 0,8 s (tối đa 12 s);
 * - báo mức dùng về máy chủ mỗi 30 s, hết phút thì dừng.
 */
class Engine(private val account: IosAccount) {
    private val scope = MainScope()
    private val _state = MutableStateFlow(EngineState())
    val state: StateFlow<EngineState> = _state
    private val audio = AudioIO { Log.log("audio", it) }
    private val sockets = KtorWs()

    @Volatile private var legs: Map<Dir, Leg> = emptyMap()
    @Volatile private var active: Dir? = null
    private var reportJob: Job? = null

    // Phát hiện tiếng nói (năng lượng), chỉ chạy trên luồng âm thanh.
    private var noise = 300.0
    private var lastLoudAt = 0L
    private var sending = false
    private val preRoll = ArrayDeque<ByteArray>()
    private val lastSpeech = AtomicLong(0L)

    init {
        audio.onMic = { chunk, _ -> onMic(chunk) }
        audio.onOutLevel = { lvl -> _state.update { it.copy(out = lvl) } }
        scope.launch {
            account.balance.collect { bal ->
                if (bal != null && bal <= 0 && active != null) {
                    Log.log("engine", "balance exhausted")
                    stop()
                    _state.update { it.copy(error = Texts.NO_BALANCE) }
                }
            }
        }
    }

    fun setTheirLang(code: String) {
        if (active != null) return
        _state.update { it.copy(theirLang = code) }
    }

    /** Chạm nút: đang dừng thì chạy chiều đó; đang chạy chiều khác thì chuyển; chạm nút đang sáng thì dừng. */
    fun tap(dir: Dir) {
        scope.launch {
            when (active) {
                null -> start(dir)
                dir -> stop()
                else -> switchTo(dir)
            }
        }
    }

    private suspend fun start(dir: Dir) {
        if (!micPermission()) {
            _state.update { it.copy(error = Texts.NO_MIC) }
            return
        }
        if (!audio.start(route(dir))) {
            _state.update { it.copy(error = Texts.AUDIO_FAILED) }
            return
        }
        val st = _state.value
        Log.log("engine", "start dir=$dir ${st.myLang}<>${st.theirLang}")
        legs = mapOf(
            Dir.THEM to Leg(Dir.THEM, target = st.myLang),
            Dir.ME to Leg(Dir.ME, target = st.theirLang),
        )
        legs.values.forEach { it.session.start() }
        active = dir
        _state.update { it.copy(active = dir, error = null, linkNote = null, costUsd = 0.0) }
        reportJob = scope.launch {
            while (true) {
                delay(30_000)
                legs.values.forEach { it.report() }
            }
        }
    }

    private fun switchTo(dir: Dir) {
        if (!audio.start(route(dir))) {
            _state.update { it.copy(error = Texts.AUDIO_FAILED) }
            return
        }
        sending = false
        preRoll.clear()
        active = dir
        Log.log("engine", "active -> $dir")
        _state.update { it.copy(active = dir, hearing = false) }
    }

    suspend fun stop() {
        val old = legs
        active = null
        legs = emptyMap()
        reportJob?.cancel()
        audio.stop()
        old.values.forEach {
            it.session.finish()
            it.report()
        }
        Log.log("engine", "stop")
        _state.update { it.copy(active = null, hearing = false, mic = 0f, out = 0f, links = emptyMap()) }
    }

    private fun route(dir: Dir) = if (dir == Dir.ME) Route.SPEAK else Route.LISTEN

    /** Khối 100 ms PCM16 16 kHz từ micro (luồng âm thanh). */
    private fun onMic(chunk: ByteArray) {
        val dir = active ?: return
        val level = rms16(chunk)
        _state.update { it.copy(mic = (level / 6000.0).coerceIn(0.0, 1.0).toFloat()) }
        // Chống vọng: bản dịch đang ra loa thì micro iPhone thu lại chính nó.
        if (audio.isPlaying && audio.toSpeaker) return
        val loud = level > max(noise * 2.5, 120.0)
        if (level < noise) noise = noise * 0.9 + level * 0.1 else if (!loud) noise = noise * 0.98 + level * 0.02
        val now = monoMs()
        if (loud) {
            lastLoudAt = now
            lastSpeech.store(now)
        }
        val leg = legs[dir] ?: return
        if (now - lastLoudAt <= HANGOVER_MS) {
            if (!sending) _state.update { it.copy(hearing = true) }
            sending = true
            while (preRoll.isNotEmpty()) leg.session.sendAudio(preRoll.removeFirst())
            leg.session.sendAudio(chunk)
        } else {
            if (sending) {
                sending = false
                _state.update { it.copy(hearing = false) }
            }
            preRoll.addLast(chunk)
            if (preRoll.size > PRE_ROLL_CHUNKS) preRoll.removeFirst()
        }
    }

    private fun meSpeaking() = active == Dir.ME && monoMs() - lastSpeech.load() < TURN_GAP_MS

    private suspend fun micPermission(): Boolean = suspendCoroutine { c ->
        AVAudioApplication.requestRecordPermissionWithCompletionHandler { ok -> c.resume(ok) }
    }

    private inner class Leg(val dir: Dir, target: String) : QwenSession.Listener {
        val reportId = NSUUID().UUIDString
        private val startedAt = monoMs()
        @Volatile var usage = Usage()
        val session = QwenSession(
            "$dir >$target", ::text, sockets, account::qwenAuth,
            SessionConfig(targetLang = target, voice = "Tina", voiceClone = false),
            scope, this, clock = ::monoMs,
        )
        private val turnLock = Lock()
        private val turnQueue = ArrayList<ByteArray>()
        private var turnSince = 0L
        private var turnTimer: Job? = null

        private val current get() = legs[dir] === this

        fun report() {
            if (usage.audioIn <= 0) return
            account.reportUsage(buildJsonObject {
                put("session_id", reportId)
                put("direction", dir.name)
                put("seconds_open", (monoMs() - startedAt) / 1000.0)
                put("audio_seconds_sent", usage.audioIn / 7.0)
                put("input_audio_tokens", usage.audioIn)
                put("output_audio_tokens", usage.audioOut)
                put("output_text_tokens", usage.textOut)
            })
        }

        override fun onLink(link: Link, detail: String?) {
            if (!current) return
            _state.update {
                it.copy(
                    links = it.links + (dir to link),
                    linkNote = if (dir == active) detail?.take(60) else it.linkNote,
                )
            }
        }

        override fun onSourceText(itemId: String, text: String, final: Boolean) =
            upsert(sourceId = itemId) { l -> l.copy(source = if (final) text else l.source + text) }

        override fun onTranslationText(itemId: String, text: String, final: Boolean) =
            upsert(transId = itemId) { l -> l.copy(translation = if (final) text else l.translation + text) }

        override fun onPair(translationItemId: String, sourceItemId: String) {
            _state.update { st ->
                val src = st.lines.indexOfLast { it.dir == dir && it.sourceId == sourceItemId }
                val tr = st.lines.indexOfLast { it.dir == dir && it.transId == translationItemId }
                val lines = st.lines.toMutableList()
                when {
                    src >= 0 && tr >= 0 && src != tr -> {
                        lines[src] = lines[src].copy(transId = translationItemId, translation = lines[tr].translation)
                        lines.removeAt(tr)
                    }
                    src >= 0 -> lines[src] = lines[src].copy(transId = translationItemId)
                    tr >= 0 -> lines[tr] = lines[tr].copy(sourceId = sourceItemId)
                    else -> lines += Line(dir, sourceItemId, translationItemId)
                }
                st.copy(lines = lines.takeLast(MAX_LINES))
            }
        }

        private fun upsert(sourceId: String? = null, transId: String? = null, change: (Line) -> Line) {
            if (!current) return
            _state.update { st ->
                val i = st.lines.indexOfLast {
                    it.dir == dir && ((sourceId != null && it.sourceId == sourceId) || (transId != null && it.transId == transId))
                }
                val lines = st.lines.toMutableList()
                if (i >= 0) lines[i] = change(lines[i]) else lines += change(Line(dir, sourceId, transId))
                st.copy(lines = lines.takeLast(MAX_LINES))
            }
        }

        override fun onAudio(itemId: String?, pcm24k: ByteArray) {
            if (!current || active != dir) return
            // Chiều Nói ra loa: chờ tôi nói xong mới đọc (loa đọc chen thì micro bị tắt giữa câu).
            if (dir != Dir.ME) return audio.play(pcm24k)
            turnLock.locked {
                if (turnQueue.isEmpty() && !meSpeaking()) return audio.play(pcm24k)
                if (turnQueue.isEmpty()) turnSince = monoMs()
                turnQueue += pcm24k
                if (turnTimer?.isActive != true) turnTimer = scope.launch {
                    while (meSpeaking() && monoMs() - turnSince < TURN_MAX_HOLD_MS && current) delay(100)
                    turnLock.locked {
                        turnQueue.forEach(audio::play)
                        turnQueue.clear()
                    }
                }
            }
        }

        override fun onUsage(total: Usage) {
            usage = total
            _state.update { it.copy(costUsd = legs.values.sumOf { l -> l.usage.usd }) }
        }

        override fun onError(message: String, fatal: Boolean) {
            if (!current) return
            Log.log("$dir", "error${if (fatal) " (fatal)" else ""}: $message")
            if (!fatal && dir != active) return
            _state.update { it.copy(error = message) }
            if (fatal) scope.launch { stop() }
        }
    }

    private fun text(msg: QwenSession.Msg, vararg args: Any): String = when (msg) {
        QwenSession.Msg.SERVER_CLOSED -> "Máy chủ dịch đóng kết nối (${args.joinToString(", ")})."
        QwenSession.Msg.KEY_REJECTED -> "Máy chủ dịch từ chối key (HTTP ${args.firstOrNull()})."
        QwenSession.Msg.CONNECT -> "Không kết nối được máy chủ dịch (HTTP ${args.firstOrNull()})."
    }

    private companion object {
        const val HANGOVER_MS = 2_000L
        const val PRE_ROLL_CHUNKS = 6
        const val TURN_GAP_MS = 800L
        const val TURN_MAX_HOLD_MS = 12_000L
        const val MAX_LINES = 60

        fun rms16(b: ByteArray): Double {
            val n = b.size / 2
            if (n == 0) return 0.0
            var sum = 0.0
            for (i in 0 until n) {
                val s = ((b[2 * i].toInt() and 0xff) or (b[2 * i + 1].toInt() shl 8)).toShort().toDouble()
                sum += s * s
            }
            return sqrt(sum / n)
        }
    }
}
