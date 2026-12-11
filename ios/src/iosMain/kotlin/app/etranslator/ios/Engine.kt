@file:OptIn(ExperimentalAtomicApi::class)

package app.etranslator.ios

import app.etranslator.audio.SileroVad
import app.etranslator.audio.SpeechSegmenter
import app.etranslator.lang.GateLogic
import app.etranslator.lang.SameLangFilter
import app.etranslator.platform.Lock
import app.etranslator.platform.Log
import app.etranslator.platform.locked
import app.etranslator.qwen.KtorWs
import app.etranslator.qwen.Link
import app.etranslator.qwen.QwenSession
import app.etranslator.qwen.SessionConfig
import app.etranslator.qwen.Usage
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import platform.AVFAudio.AVAudioApplication
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSUUID

/** ME = Nói (tôi nói tiếng mình, dịch sang tiếng họ, ra loa); THEM = Nghe (họ nói, dịch sang tiếng tôi, vào tai nghe). */
enum class Dir { ME, THEM }

data class Line(
    val dir: Dir,
    val sourceId: String?,
    val transId: String?,
    val source: String = "",
    val translation: String = "",
    /** Câu gốc đã ở ngôn ngữ đích (lớp 1): không phát bản dịch, chỉ hiện mờ câu gốc. */
    val skipped: Boolean = false,
)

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
    /** Ngôn ngữ nói gần nhất mà cổng ngôn ngữ trên máy nghe được, và có bị chặn không. */
    val heardLang: String? = null,
    val heardDropped: Boolean = false,
    /** Tổng số giây âm thanh bị chặn trên máy (không gửi, không tốn token). */
    val droppedSec: Int = 0,
) {
    val running get() = active != null
}

/** Đồng hồ đơn điệu (ms). */
fun monoMs(): Long = (NSProcessInfo.processInfo.systemUptime * 1000).toLong()

/**
 * Bộ máy dịch của bản iPhone, cùng cách làm với TranslatorEngine của Android:
 * - mở sẵn 2 phiên Qwen (THEM -> tiếng tôi, ME -> tiếng họ), đổi chiều chỉ đổi luồng micro + đường âm thanh;
 * - micro -> chống vọng (bản dịch đang ra loa thì bỏ micro) -> Silero VAD ([SpeechSegmenter], không gửi khoảng lặng)
 *   -> cổng ngôn ngữ trên máy ([LangGate]: Whisper tiny + ECAPA, chặn câu đã ở ngôn ngữ đích) -> WebSocket.
 *   Mô hình nào không nạp được thì lùi về như cũ: VAD theo âm lượng / không chặn;
 * - lớp 1 theo chữ ([SameLangFilter]): ẩn và không phát bản dịch của câu gốc đã ở ngôn ngữ đích;
 * - chiều Nói giữ bản dịch tới khi tôi ngừng nói 0,8 s (tối đa 12 s) rồi mới đọc ra loa;
 * - bấm dừng: thôi thu micro nhưng vẫn nhận và đọc nốt bản dịch của câu cuối;
 * - có mạng lại thì nối lại ngay ([NetWatch]); báo mức dùng về máy chủ mỗi 30 s, hết tiền thì dừng.
 */
class Engine(private val account: IosAccount) {
    private val scope = MainScope()
    private val _state = MutableStateFlow(EngineState())
    val state: StateFlow<EngineState> = _state
    private val audio = AudioIO { Log.log("audio", it) }
    private val sockets = KtorWs()
    private val net = NetWatch { legs.values.forEach { it.session.kick() } }

    @Volatile private var legs: Map<Dir, Leg> = emptyMap()
    @Volatile private var active: Dir? = null
    private var reportJob: Job? = null
    /** Tăng mỗi lần bắt đầu: việc dọn dẹp của lần dừng trước không đụng tới lần chạy mới. */
    private var generation = 0

    /** VAD của lần thu hiện tại (luồng âm thanh của micro). */
    @Volatile private var segmenter: SpeechSegmenter? = null
    @Volatile private var gate: LangGate? = null
    private val droppedMs = AtomicInt(0)
    /** Số đo cho nhật ký: ms micro bị bỏ vì loa đang phát, và số lần giữ bản dịch chờ tôi nói xong. */
    private val echoMutedMs = AtomicLong(0L)
    private val turnHolds = AtomicInt(0)
    /** Thông báo không chặn (vd. không nạp được mô hình) hiện ở dòng trạng thái. */
    @Volatile private var notice: String? = null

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
        generation++
        notice = null
        // Nạp Silero trước khi mở micro (lần đầu vài chục ms); Whisper + ECAPA nạp trên luồng của cổng.
        val vadNet = withContext(Dispatchers.Default) { Models.vad() }
        if (vadNet == null) notice = Texts.VAD_FALLBACK
        segmenter = newSegmenter(vadNet)
        if (!audio.start(route(dir))) {
            segmenter = null
            _state.update { it.copy(error = Texts.AUDIO_FAILED) }
            return
        }
        val st = _state.value
        Log.log("engine", "start dir=$dir ${st.myLang}<>${st.theirLang} vad=${if (vadNet != null) "silero" else "energy"}")
        legs = mapOf(
            Dir.THEM to Leg(Dir.THEM, source = st.theirLang, target = st.myLang),
            Dir.ME to Leg(Dir.ME, source = st.myLang, target = st.theirLang),
        )
        active = dir
        droppedMs.store(0)
        echoMutedMs.store(0L)
        turnHolds.store(0)
        gate = LangGate(
            lid = {
                Models.lid()?.let { (whisper, ecapa) -> GateLogic.voters(whisper, ecapa) }
                    ?: null.also { notice = Texts.LID_FAILED; _state.update { it.copy(error = it.error ?: notice) } }
            },
            blocked = { active?.let { legs[it] }?.target },
            source = { active?.let { legs[it] }?.source },
            out = ::send,
            outPause = ::endUtterance,
            onVerdict = { lang, dropped -> _state.update { it.copy(heardLang = lang, heardDropped = dropped) } },
            onDropped = { ms ->
                val total = droppedMs.addAndFetch(ms)
                if ((total - ms) / 1000 != total / 1000) _state.update { it.copy(droppedSec = total / 1000) }
            },
        ).also { it.start() }
        legs.values.forEach { it.session.start() }
        net.start()
        _state.update {
            it.copy(
                active = dir, error = notice, linkNote = null, costUsd = 0.0, heardLang = null, heardDropped = false,
                droppedSec = 0, hearing = false,
            )
        }
        reportJob = scope.launch {
            while (true) {
                delay(30_000)
                legs.values.forEach { it.report() }
            }
        }
    }

    private fun newSegmenter(vadNet: SileroNetIos?) = SpeechSegmenter(
        hangoverMs = HANGOVER_MS,
        detector = vadNet?.let { SileroVad(it)::isSpeech },
        clock = ::monoMs,
        onChunk = { pcm -> gate?.chunk(pcm) ?: send(pcm) },
        onPause = { ms -> gate?.pause(ms) ?: endUtterance(ms) },
        onActivity = { on -> _state.update { it.copy(hearing = on) } },
    )

    private suspend fun switchTo(dir: Dir) {
        val previous = active
        previous?.let { legs[it] }?.session?.endUtterance(true)
        // VAD mới (trạng thái Silero riêng) cho micro mới; cổng quyết định lại từ đầu vì ngôn ngữ cần chặn đổi.
        val vadNet = withContext(Dispatchers.Default) { Models.vad() }
        segmenter = newSegmenter(vadNet)
        gate?.reset()
        if (!audio.start(route(dir))) {
            _state.update { it.copy(error = Texts.AUDIO_FAILED) }
            return
        }
        active = dir
        Log.log("engine", "active -> $dir")
        _state.update { it.copy(active = dir, hearing = false, heardLang = null) }
    }

    suspend fun stop() {
        val old = legs
        if (active == null && old.isEmpty()) return
        val gen = generation
        active = null
        legs = emptyMap()
        reportJob?.cancel()
        net.stop()
        gate?.stop()
        gate = null
        segmenter = null
        // Thôi thu micro nhưng vẫn phát nốt: bản dịch của câu cuối tới sau khi bấm dừng.
        audio.stopInput()
        Log.log(
            "engine",
            "stop " + old.values.joinToString("; ") {
                "${it.dir} tokens in=${it.usage.audioIn} out=${it.usage.audioOut} text=${it.usage.textOut}"
            } + "; cost=" + ((old.values.sumOf { it.usage.usd } * 10000).toLong() / 10000.0) + " USD" +
                "; blocked=${droppedMs.load() / 1000} s; echo-muted=${echoMutedMs.load() / 1000} s; turn-holds=${turnHolds.load()}",
        )
        _state.update { it.copy(active = null, hearing = false, mic = 0f, links = emptyMap()) }
        old.values.map { leg ->
            scope.launch {
                leg.session.finish() // lấy nốt bản dịch của câu cuối
                leg.flushHeld()
                leg.report()
                leg.alive = false
            }
        }.joinAll()
        // Chờ đọc xong bản dịch cuối (tối đa 15 s) rồi mới tắt âm thanh, trừ khi đã bắt đầu lần chạy mới.
        val t0 = monoMs()
        while (generation == gen && !audio.drained && monoMs() - t0 < 15_000) delay(100)
        if (generation == gen) {
            audio.stop()
            _state.update { it.copy(out = 0f) }
        }
    }

    private fun route(dir: Dir) = if (dir == Dir.ME) Route.SPEAK else Route.LISTEN

    /** Khối 100 ms PCM16 16 kHz từ micro (luồng âm thanh). */
    private fun onMic(chunk: ByteArray) {
        if (active == null) return
        val level = SpeechSegmenter.rms16(chunk)
        _state.update { it.copy(mic = (level / 6000.0).coerceIn(0.0, 1.0).toFloat()) }
        // Chống vọng: bản dịch đang ra loa thì micro iPhone thu lại chính nó.
        if (audio.isPlaying && audio.toSpeaker) {
            echoMutedMs.addAndFetch(100L)
            return
        }
        segmenter?.feed(chunk)
    }

    /** Âm thanh đã qua VAD và cổng ngôn ngữ: gửi cho phiên của chiều đang dùng. */
    private fun send(pcm: ByteArray) {
        legs[active ?: return]?.session?.sendAudio(pcm)
    }

    private fun endUtterance(speechMs: Int) {
        active?.let { legs[it] }?.session?.endUtterance(speechMs >= 300)
    }

    private fun meSpeaking() = active == Dir.ME && monoMs() - (segmenter?.lastSpeech ?: 0L) < TURN_GAP_MS

    private suspend fun micPermission(): Boolean = suspendCoroutine { c ->
        AVAudioApplication.requestRecordPermissionWithCompletionHandler { ok -> c.resume(ok) }
    }

    /** [source]: ngôn ngữ người nói ở chiều này (dự kiến), [target]: ngôn ngữ dịch ra. */
    private inner class Leg(val dir: Dir, val source: String, val target: String) : QwenSession.Listener {
        val reportId = NSUUID().UUIDString
        private val startedAt = monoMs()
        @Volatile var usage = Usage()
        /** Còn nhận chữ/tiếng của phiên này (tới khi lấy xong câu cuối sau khi dừng). */
        @Volatile var alive = true
        val session = QwenSession(
            "$dir $source>$target", ::text, sockets, account::qwenAuth,
            SessionConfig(targetLang = target, voice = "Tina", voiceClone = false),
            scope, this, clock = ::monoMs,
        )
        private val turnLock = Lock()
        private val turnQueue = ArrayList<ByteArray>()
        private var turnSince = 0L
        private var turnTimer: Job? = null

        // Lớp 1: bỏ bản dịch của câu gốc đã ở ngôn ngữ đích. Audio của bản dịch chưa rõ câu gốc được giữ tối đa
        // HOLD_MS chờ phiên âm câu gốc, quá hạn thì phát (thà phát nhầm còn hơn mất).
        private val filterLock = Lock()
        private val filter = SameLangFilter(target)
        private val held = ArrayList<ByteArray>()
        private var heldId: String? = null
        private var heldSince = 0L
        private var lastTransId: String? = null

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

        override fun onSourceText(itemId: String, text: String, final: Boolean) {
            if (!alive) return
            upsert(sourceId = itemId) { l -> l.copy(source = if (final) text else l.source + text) }
            if (filterLock.locked { filter.source(itemId, text, final) }) markSkipped(itemId, null)
            releaseHeld(force = false)
        }

        override fun onTranslationText(itemId: String, text: String, final: Boolean) {
            if (!alive) return
            upsert(transId = itemId) { l -> l.copy(translation = if (final) text else l.translation + text) }
            if (filterLock.locked { lastTransId = itemId; filter.blocked(itemId) } == true) markSkipped(null, itemId)
        }

        override fun onPair(translationItemId: String, sourceItemId: String) {
            if (!alive) return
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
            val skip = filterLock.locked {
                filter.pair(translationItemId, sourceItemId)
                filter.blocked(translationItemId)
            }
            if (skip == true) markSkipped(sourceItemId, translationItemId)
            releaseHeld(force = false)
        }

        private fun upsert(sourceId: String? = null, transId: String? = null, change: (Line) -> Line) {
            _state.update { st ->
                val i = st.lines.indexOfLast {
                    it.dir == dir && ((sourceId != null && it.sourceId == sourceId) || (transId != null && it.transId == transId))
                }
                val lines = st.lines.toMutableList()
                if (i >= 0) lines[i] = change(lines[i]) else lines += change(Line(dir, sourceId, transId))
                st.copy(lines = lines.takeLast(MAX_LINES))
            }
        }

        private fun markSkipped(sourceId: String?, transId: String?) {
            Log.log("$dir", "skip same-language sentence") // không ghi nội dung
            _state.update { st ->
                st.copy(lines = st.lines.map {
                    if (it.dir == dir && ((sourceId != null && it.sourceId == sourceId) || (transId != null && it.transId == transId))) {
                        it.copy(skipped = true)
                    } else it
                })
            }
        }

        override fun onAudio(itemId: String?, pcm24k: ByteArray) {
            if (!alive) return
            var startTimer = false
            filterLock.locked {
                val id = itemId ?: lastTransId
                if (held.isNotEmpty() && id != heldId) releaseHeld(force = true) // bản dịch mới: xử lý nốt cái cũ
                when (filter.blocked(id)) {
                    true -> held.clear()
                    false -> {
                        held.forEach(::out)
                        held.clear()
                        out(pcm24k)
                    }
                    null -> {
                        if (held.isEmpty()) {
                            heldId = id
                            heldSince = monoMs()
                            startTimer = true
                        }
                        held += pcm24k
                    }
                }
            }
            if (startTimer) scope.launch { delay(HOLD_MS); releaseHeld(force = false) } else releaseHeld(force = false)
        }

        private fun releaseHeld(force: Boolean) = filterLock.locked {
            if (held.isEmpty()) return@locked
            when (filter.blocked(heldId)) {
                true -> held.clear()
                false -> {
                    held.forEach(::out)
                    held.clear()
                }
                null -> if (force || monoMs() - heldSince >= HOLD_MS) {
                    held.forEach(::out)
                    held.clear()
                }
            }
        }

        /** Sau khi dừng: phát nốt phần đang giữ chờ câu gốc. */
        fun flushHeld() = releaseHeld(force = true)

        /** Phát một khối bản dịch. Chiều Nói ra loa: chờ tôi nói xong mới đọc (loa đọc chen thì micro bị tắt giữa câu). */
        private fun out(pcm: ByteArray) {
            if (dir != Dir.ME) return audio.play(pcm)
            turnLock.locked {
                if (turnQueue.isEmpty() && !meSpeaking()) return audio.play(pcm)
                if (turnQueue.isEmpty()) {
                    turnSince = monoMs()
                    turnHolds.addAndFetch(1)
                }
                turnQueue += pcm
                if (turnTimer?.isActive != true) turnTimer = scope.launch {
                    while (meSpeaking() && monoMs() - turnSince < TURN_MAX_HOLD_MS) delay(100)
                    turnLock.locked {
                        turnQueue.forEach(audio::play)
                        turnQueue.clear()
                    }
                }
            }
        }

        override fun onUsage(total: Usage) {
            usage = total
            if (current) _state.update { it.copy(costUsd = legs.values.sumOf { l -> l.usage.usd }) }
        }

        override fun onError(message: String, fatal: Boolean) {
            if (!current) return
            // Chiều mở sẵn đang không dùng: chỉ ghi nhật ký. Lỗi chặn hẳn (key bị từ chối) thì vẫn báo.
            if (!fatal && dir != active) {
                Log.log("$dir", "error not shown (direction not in use): $message")
                return
            }
            Log.log("$dir", "error shown${if (fatal) " (fatal)" else ""}: $message")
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
        const val TURN_GAP_MS = 800L
        const val TURN_MAX_HOLD_MS = 12_000L
        /** Lớp 1: giữ bản dịch chưa rõ câu gốc tối đa bấy nhiêu ms. */
        const val HOLD_MS = 900L
        const val MAX_LINES = 60
    }
}
