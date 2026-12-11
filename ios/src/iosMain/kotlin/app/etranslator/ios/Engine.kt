@file:OptIn(ExperimentalAtomicApi::class)

package app.etranslator.ios

import app.etranslator.Direction
import app.etranslator.Transcript
import app.etranslator.UiState
import app.etranslator.account.Account
import app.etranslator.audio.SileroVad
import app.etranslator.audio.SpeechSegmenter
import app.etranslator.data.AppSettings
import app.etranslator.data.Glossary
import app.etranslator.data.GlossaryStore
import app.etranslator.data.Output
import app.etranslator.data.SettingsStore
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
import app.etranslator.text.S
import app.etranslator.text.UiText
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
class Engine(
    private val account: Account,
    private val store: SettingsStore,
    private val glossaries: GlossaryStore,
) {
    private val scope = MainScope()
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state
    private val _micLevel = MutableStateFlow(0f)
    private val _outLevel = MutableStateFlow(0f)
    /** Mức âm micro và bản dịch đang phát (0..1), để vẽ thanh âm lượng. */
    val micLevel: StateFlow<Float> = _micLevel
    val outLevel: StateFlow<Float> = _outLevel
    /** Cài đặt của lần chạy hiện tại (đọc lúc bấm chạy). */
    @Volatile private var current = AppSettings()
    private var costBase = 0.0
    private val keys = AtomicLong(0L)
    private val audio = AudioIO { Log.log("audio", it) }
    private val sockets = KtorWs()
    private val net = NetWatch { legs.values.forEach { it.session.kick() } }

    @Volatile private var legs: Map<Direction, Leg> = emptyMap()
    @Volatile private var active: Direction? = null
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
        audio.onOutLevel = { _outLevel.value = it }
        scope.launch {
            account.balance.collect { bal ->
                if (bal != null && bal <= 0 && active != null) {
                    Log.log("engine", "balance exhausted")
                    stop()
                    _state.update { it.copy(error = UiText.get(S.aerr_no_balance)) }
                }
            }
        }
    }

    fun clearTranscript() = _state.update { it.copy(entries = emptyList()) }

    fun dismissError() = _state.update { it.copy(error = null) }

    fun end() {
        scope.launch { stop() }
    }

    /** Chạm nút: đang dừng thì chạy chiều đó; đang chạy chiều khác thì chuyển; chạm nút đang sáng thì dừng. */
    fun tap(dir: Direction) {
        scope.launch {
            when (active) {
                null -> start(dir)
                dir -> stop()
                else -> switchTo(dir)
            }
        }
    }

    private suspend fun start(dir: Direction) {
        if (!micPermission()) {
            _state.update { it.copy(error = UiText.get(S.ios_no_mic)) }
            return
        }
        generation++
        notice = null
        // Nạp Silero trước khi mở micro (lần đầu vài chục ms); Whisper + ECAPA nạp trên luồng của cổng.
        val s = store.load()
        current = s
        val vadNet = if (s.clientVad && s.neuralVad) withContext(Dispatchers.Default) { Models.vad() } else null
        if (vadNet == null && s.clientVad && s.neuralVad) notice = UiText.get(S.notice_vad_fallback)
        segmenter = if (s.clientVad) newSegmenter(vadNet) else null
        if (!audio.start(route(dir))) {
            segmenter = null
            _state.update { it.copy(error = UiText.get(S.ios_audio_failed)) }
            return
        }
        val vad = if (!s.clientVad) "off" else if (vadNet != null) "silero" else "energy"
        Log.log("engine", "start dir=$dir ${s.myLang}<>${s.theirLang} domain=${s.domain} vad=$vad lid=${s.edgeLangId}")
        val glossary = glossaries.load()
        legs = mapOf(
            Direction.THEM to Leg(glossary, Direction.THEM, s, source = s.theirLang, target = s.myLang),
            Direction.ME to Leg(glossary, Direction.ME, s, source = s.myLang, target = s.theirLang),
        )
        active = dir
        droppedMs.store(0)
        echoMutedMs.store(0L)
        turnHolds.store(0)
        gate = if (s.edgeLangId) LangGate(
            lid = {
                Models.lid()?.let { (whisper, ecapa) -> GateLogic.voters(whisper, ecapa) }
                    ?: null.also { notice = UiText.get(S.ios_lid_failed); _state.update { it.copy(error = it.error ?: notice) } }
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
        ).also { it.start() } else null
        legs.values.forEach { it.session.start() }
        net.start()
        _state.update {
            it.copy(
                running = true, active = dir, error = notice, links = emptyMap(), linkNotes = emptyMap(),
                heardLang = null, heardDropped = false, droppedSec = 0, hearing = !s.clientVad,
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

    private suspend fun switchTo(dir: Direction) {
        val previous = active
        previous?.let { legs[it] }?.session?.endUtterance(true)
        // VAD mới (trạng thái Silero riêng) cho micro mới; cổng quyết định lại từ đầu vì ngôn ngữ cần chặn đổi.
        val s = current
        val vadNet = if (s.clientVad && s.neuralVad) withContext(Dispatchers.Default) { Models.vad() } else null
        if (active == null) return // đã bấm dừng trong lúc nạp
        segmenter = if (s.clientVad) newSegmenter(vadNet) else null
        gate?.reset()
        if (audio.active != route(dir) && !audio.start(route(dir))) {
            _state.update { it.copy(error = UiText.get(S.ios_audio_failed)) }
            return
        }
        active = dir
        Log.log("engine", "active -> $dir")
        _state.update { it.copy(active = dir, hearing = !s.clientVad, heardLang = null) }
    }

    suspend fun stop() {
        val old = legs
        if (active == null && old.isEmpty()) return
        costBase += old.values.sumOf { it.usage.usd }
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
        _micLevel.value = 0f
        _state.update {
            it.copy(running = false, active = null, hearing = false, links = emptyMap(), linkNotes = emptyMap(), costUsd = costBase)
        }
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
            _outLevel.value = 0f
        }
    }

    private fun route(dir: Direction): Route {
        val out = if (dir == Direction.ME) current.speakOutput else current.output
        return if (out == Output.SPEAKER) Route.SPEAKER else Route.HEADPHONES
    }

    /** Khối 100 ms PCM16 16 kHz từ micro (luồng âm thanh). */
    private fun onMic(chunk: ByteArray) {
        if (active == null) return
        val level = SpeechSegmenter.rms16(chunk)
        _micLevel.value = (level / 6000.0).coerceIn(0.0, 1.0).toFloat()
        // Chống vọng: bản dịch đang ra loa thì micro iPhone thu lại chính nó.
        if (audio.isPlaying && audio.toSpeaker) {
            echoMutedMs.addAndFetch(100L)
            return
        }
        val seg = segmenter
        if (seg != null) seg.feed(chunk) else if (!current.clientVad) gate?.chunk(chunk) ?: send(chunk)
    }

    /** Âm thanh đã qua VAD và cổng ngôn ngữ: gửi cho phiên của chiều đang dùng. */
    private fun send(pcm: ByteArray) {
        legs[active ?: return]?.session?.sendAudio(pcm)
    }

    private fun endUtterance(speechMs: Int) {
        active?.let { legs[it] }?.session?.endUtterance(speechMs >= 300)
    }

    private fun meSpeaking() = active == Direction.ME && monoMs() - (segmenter?.lastSpeech ?: 0L) < TURN_GAP_MS

    private suspend fun micPermission(): Boolean = suspendCoroutine { c ->
        AVAudioApplication.requestRecordPermissionWithCompletionHandler { ok -> c.resume(ok) }
    }

    /** [source]: ngôn ngữ người nói ở chiều này (dự kiến), [target]: ngôn ngữ dịch ra. */
    private inner class Leg(
        glossary: Glossary, val dir: Direction, s: AppSettings, val source: String, val target: String,
    ) : QwenSession.Listener {
        val reportId = NSUUID().UUIDString
        private val startedAt = monoMs()
        @Volatile var usage = Usage()
        /** Còn nhận chữ/tiếng của phiên này (tới khi lấy xong câu cuối sau khi dừng). */
        @Volatile var alive = true
        val session = QwenSession(
            "$dir $source>$target", ::text, sockets, account::qwenAuth,
            SessionConfig(
                targetLang = target, voice = s.voice, voiceClone = false,
                phrases = glossary.phrases(s.domain, source, target),
            ),
            scope, this, clock = ::monoMs,
        )
        private val turnLock = Lock()
        private val turnQueue = ArrayList<ByteArray>()
        private var turnSince = 0L
        private var turnTimer: Job? = null

        // Lớp 1: bỏ bản dịch của câu gốc đã ở ngôn ngữ đích. Audio của bản dịch chưa rõ câu gốc được giữ tối đa
        // HOLD_MS chờ phiên âm câu gốc, quá hạn thì phát (thà phát nhầm còn hơn mất).
        private val filterLock = Lock()
        private val filter = if (s.hideSameLang) SameLangFilter(target) else null
        private val held = ArrayList<ByteArray>()
        private var heldId: String? = null
        private var heldSince = 0L
        private var lastTransId: String? = null

        private val isCurrent get() = legs[dir] === this

        /** Lỗi không chặn hẳn gần nhất của chiều này đang hiện trên băng lỗi: nối lại được thì tự gỡ. */
        @Volatile private var shownError: String? = null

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
            if (!isCurrent) return
            _state.update {
                it.copy(
                    links = it.links + (dir to link),
                    linkNotes = if (detail != null && link != Link.READY) it.linkNotes + (dir to detail) else it.linkNotes - dir,
                    // Nối lại được: lỗi tạm thời của chiều này hết giá trị, gỡ băng lỗi.
                    error = if (link == Link.READY && it.error != null && it.error == shownError) null else it.error,
                )
            }
            if (link == Link.READY) shownError = null
        }

        override fun onSourceText(itemId: String, text: String, final: Boolean) {
            if (!alive) return
            upsert(itemId, isSource = true, text, final)
            if (filterLock.locked { filter?.source(itemId, text, final) } == true) markSkipped(itemId, null)
            releaseHeld(force = false)
        }

        override fun onTranslationText(itemId: String, text: String, final: Boolean) {
            if (!alive) return
            upsert(itemId, isSource = false, text, final)
            if (filterLock.locked { lastTransId = itemId; filter?.blocked(itemId) } == true) markSkipped(null, itemId)
        }

        override fun onPair(translationItemId: String, sourceItemId: String) {
            if (!alive) return
            _state.update { it.copy(entries = Transcript.pair(it.entries, dir, translationItemId, sourceItemId)) }
            val skip = filterLock.locked {
                filter?.pair(translationItemId, sourceItemId)
                filter?.blocked(translationItemId)
            }
            if (skip == true) markSkipped(sourceItemId, translationItemId)
            releaseHeld(force = false)
        }

        private fun upsert(itemId: String, isSource: Boolean, text: String, final: Boolean) {
            val key = keys.addAndFetch(1L)
            _state.update { it.copy(entries = Transcript.upsert(it.entries, dir, itemId, isSource, text, final, key)) }
        }

        private fun markSkipped(sourceId: String?, transId: String?) {
            Log.log("$dir", "skip same-language sentence") // không ghi nội dung
            _state.update { it.copy(entries = Transcript.skip(it.entries, dir, sourceId, transId)) }
        }

        override fun onAudio(itemId: String?, pcm24k: ByteArray) {
            if (!alive) return
            var startTimer = false
            filterLock.locked {
                val id = itemId ?: lastTransId
                if (held.isNotEmpty() && id != heldId) releaseHeld(force = true) // bản dịch mới: xử lý nốt cái cũ
                when (if (filter == null) false else filter.blocked(id)) {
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
            when (filter?.blocked(heldId)) {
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
            if (dir != Direction.ME || !audio.toSpeaker) return audio.play(pcm)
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
            if (isCurrent) _state.update { it.copy(costUsd = costBase + legs.values.sumOf { l -> l.usage.usd }) }
        }

        override fun onError(message: String, fatal: Boolean) {
            if (!isCurrent) return
            // Chiều mở sẵn đang không dùng: chỉ ghi nhật ký. Lỗi chặn hẳn (key bị từ chối) thì vẫn báo.
            if (!fatal && dir != active) {
                Log.log("$dir", "error not shown (direction not in use): $message")
                return
            }
            Log.log("$dir", "error shown${if (fatal) " (fatal)" else ""}: $message")
            if (!fatal) shownError = message
            _state.update { it.copy(error = message) }
            if (fatal) scope.launch { stop() }
        }
    }

    private fun text(msg: QwenSession.Msg, vararg args: Any): String = UiText.get(
        when (msg) {
            QwenSession.Msg.SERVER_CLOSED -> S.err_server_closed
            QwenSession.Msg.KEY_REJECTED -> S.err_key_rejected
            QwenSession.Msg.CONNECT -> S.err_connect
        },
        *args,
    )

    private companion object {
        const val HANGOVER_MS = 2_000L
        const val TURN_GAP_MS = 800L
        const val TURN_MAX_HOLD_MS = 12_000L
        /** Lớp 1: giữ bản dịch chưa rõ câu gốc tối đa bấy nhiêu ms. */
        const val HOLD_MS = 900L
    }
}
