package app.etranslator

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import app.etranslator.audio.MicCapture
import app.etranslator.audio.PcmPlayer
import app.etranslator.audio.SpeechDetector
import app.etranslator.data.AppSettings
import app.etranslator.data.Engine
import app.etranslator.data.Glossary
import app.etranslator.data.GlossaryStore
import app.etranslator.data.Style
import app.etranslator.data.MicSource
import app.etranslator.data.Output
import app.etranslator.data.SettingsStore
import app.etranslator.diag.DebugRecorder
import app.etranslator.diag.EventLog
import app.etranslator.lang.EcapaLid
import app.etranslator.lang.LanguageGate
import app.etranslator.lang.SameLangFilter
import app.etranslator.lang.WhisperLid
import app.etranslator.account.Account
import app.etranslator.qwen.Link
import app.etranslator.qwen.QwenAuth
import app.etranslator.qwen.OkHttpWs
import app.etranslator.qwen.QwenSession
import app.etranslator.qwen.SessionConfig
import app.etranslator.qwen.Usage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.Inet6Address
import java.net.InetAddress
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong


/** Ai đang nói. ME: tôi nói -> dịch sang tiếng của họ, phát loa ngoài. THEM: họ nói -> dịch sang tiếng tôi, phát tai nghe. */
enum class Direction { ME, THEM }

data class Entry(
    val key: Long,
    val direction: Direction,
    val sourceId: String? = null,
    val transId: String? = null,
    val source: String = "",
    val translation: String = "",
    /** Câu gốc đã ở ngôn ngữ đích: không phát bản dịch, chỉ hiện mờ câu gốc. */
    val skipped: Boolean = false,
)

data class UiState(
    val running: Boolean = false,
    val active: Direction? = null,
    val links: Map<Direction, Link> = emptyMap(),
    /** Lý do kỹ thuật của lần rớt kết nối gần nhất, theo chiều; chỉ có trong lúc đang nối lại. */
    val linkNotes: Map<Direction, String> = emptyMap(),
    val entries: List<Entry> = emptyList(),
    val error: String? = null,
    val costUsd: Double = 0.0,
    /** Ngôn ngữ nói gần nhất mà bộ nhận diện trên máy nghe được, và có bị chặn không. */
    val heardLang: String? = null,
    val heardDropped: Boolean = false,
    /** Tổng số giây âm thanh bị chặn trên máy (không gửi, không tốn token). */
    val droppedSec: Int = 0,
    /** Micro đang nghe thấy giọng người và đang gửi đi (false = đang chờ, không tốn token). */
    val hearing: Boolean = false,
    /** Đang ghi âm gỡ lỗi (Cài đặt > Gỡ lỗi). */
    val recording: Boolean = false,
)

private const val HOLD_MS = 900L
/** Báo mức dùng cho máy chủ expanda mỗi 30 s khi đang dịch: hết phút thì bị dừng muộn nhất ~30 s. */
private const val USAGE_REPORT_MS = 30_000L
/** Chiều Nói: coi là tôi đã nói xong sau khoảng lặng này (ms) thì mới đọc bản dịch ra loa. */
private const val TURN_GAP_MS = 800L
/** Chiều Nói: giữ bản dịch tối đa bấy nhiêu ms dù tôi vẫn nói liền. */
private const val TURN_MAX_HOLD_MS = 12_000L

class TranslatorEngine(private val app: Context, private val account: Account) {
    private val store = SettingsStore(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var billingJob: Job? = null
    /** Micro đang mở là micro Bluetooth (SCO): khi đó không tắt micro lúc loa phát. */
    @Volatile private var btMicInUse = false
    /** Số đo cho nhật ký: ms âm thanh micro bị bỏ vì loa đang phát; trong đó ms đang có tiếng nói. */
    @Volatile private var echoMutedMs = 0L
    @Volatile private var echoMutedSpeechMs = 0L
    @Volatile private var turnHolds = 0

    /** Tôi còn đang nói (chiều Nói): VAD nghe thấy tiếng trong [TURN_GAP_MS] gần nhất. */
    private fun meSpeaking(): Boolean =
        active == Direction.ME && SystemClock.elapsedRealtime() - (mic?.lastSpeech ?: 0) < TURN_GAP_MS
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        // Ưu tiên IPv4: có mạng mà IPv6 tới Alibaba bị treo, làm chậm kết nối hàng chục giây.
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                Dns.SYSTEM.lookup(hostname).sortedBy { it is Inet6Address }
        })
        .build()

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    private val keys = AtomicLong()
    @Volatile private var legs: Map<Direction, Leg> = emptyMap()
    @Volatile private var active: Direction? = null
    private var mic: MicCapture? = null
    private val _micLevel = MutableStateFlow(0f)
    private val _outLevel = MutableStateFlow(0f)
    /** Mức âm micro (0..1, cập nhật mỗi 100 ms) và mức âm bản dịch đang phát: để vẽ thanh âm lượng. */
    val micLevel = _micLevel.asStateFlow()
    val outLevel = _outLevel.asStateFlow()
    @Volatile private var gate: LanguageGate? = null
    /** Bộ ghi gỡ lỗi của lần chạy hiện tại (null = không ghi). Mỗi Leg giữ bản riêng để ghi nốt câu cuối sau khi dừng. */
    @Volatile private var rec: DebugRecorder? = null
    private val droppedMs = AtomicInteger()
    private var costBase = 0.0
    private val audioManager = app.getSystemService(AudioManager::class.java)
    @Volatile private var scoActive = false
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private var netWatch: ConnectivityManager.NetworkCallback? = null

    fun clearTranscript() = _state.update { it.copy(entries = emptyList()) }

    fun dismissError() = _state.update { it.copy(error = null) }

    /** Cách lấy địa chỉ + key cho mỗi lần nối của lần chạy hiện tại. */
    private var auth: suspend () -> QwenAuth = { error("not started") }

    /** Cấu hình còn hiệu lực của phiên đang chạy (để mở lại micro khi đổi chiều). */
    private var current: AppSettings? = null
    private var micChoice: MicSource? = null
    private var notice: String? = null

    /** Micro dùng cho một chiều: Nghe (THEM) và Nói (ME) mỗi chiều một micro. */
    private fun micFor(s: AppSettings, dir: Direction) = if (dir == Direction.ME) s.speakMic else s.micSource

    /** Chiều này có thu qua micro Bluetooth (SCO) không: khi đó tai nghe chuyển sang đường thoại. */
    private fun usesBtMic(choice: MicSource) = choice == MicSource.HEADSET && inputs().none {
        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
    } && audioManager.availableCommunicationDevices.any {
        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
    }

    @Synchronized
    fun start(initial: Direction? = null) {
        if (_state.value.running) {
            if (initial != null) setActive(initial)
            return
        }
        val s = store.load()
        // LiveTranslate: key tạm do máy chủ expanda cấp theo tài khoản; chưa đăng nhập thì dùng key gõ tay (gỡ lỗi).
        // Audio Realtime (gói Token Plan, chỉ để thử): luôn dùng key gõ tay.
        val viaAccount = s.engine == Engine.LIVE_TRANSLATE && account.session.value != null
        if (!viaAccount && s.apiKey.isBlank()) {
            return fail(
                if (s.engine == Engine.LIVE_TRANSLATE) app.getString(R.string.err_not_signed_in)
                else app.getString(R.string.err_no_key, app.getString(s.engine.label))
            )
        }
        auth = if (viaAccount) account::qwenAuth else {
            val direct = QwenAuth(s.realtimeUrl(), s.apiKey.trim())
            suspend { direct }
        }
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return fail(app.getString(R.string.err_no_mic_perm))
        }
        notice = null
        rec = if (s.debugRecord) DebugRecorder.open(app) else null
        // Mở sẵn cả 2 chiều (Nghe + Nói): đổi chiều chỉ đổi luồng micro,
        // không phải kết nối lại (nhanh, không tốn quota 10 kết nối/phút).
        val glossary = GlossaryStore(app).load()
        val newLegs = try {
            buildMap<Direction, Leg> {
                put(
                    Direction.THEM,
                    Leg(glossary, Direction.THEM, s, s.theirLang, s.myLang, s.output == Output.SPEAKER,
                        usesBtMic(micFor(s, Direction.THEM))),
                )
                put(
                    Direction.ME,
                    Leg(glossary, Direction.ME, s, s.myLang, s.theirLang, s.speakOutput == Output.SPEAKER,
                        usesBtMic(micFor(s, Direction.ME))),
                )
            }
        } catch (e: Exception) {
            return fail(app.getString(R.string.err_audio_init, e.message.orEmpty()))
        }
        val startDir = initial ?: Direction.THEM
        current = s
        legs = newLegs
        active = startDir
        // Lớp 2: cổng ngôn ngữ trên máy, chặn câu đã ở ngôn ngữ đích trước khi gửi.
        gate = if (s.edgeLangId) LanguageGate(
            lid = {
                val whisper = WhisperLid.get(app)
                val ecapa = EcapaLid.get(app)
                if (whisper != null && ecapa != null) LanguageGate.voters(whisper, ecapa)
                else null.also {
                    fail(app.getString(R.string.err_lid_load, (WhisperLid.error ?: EcapaLid.error).orEmpty()))
                }
            },
            blocked = { active?.let { legs[it] }?.target },
            source = { active?.let { legs[it] }?.source },
            out = ::onMic,
            outPause = ::endUtterance,
            onVerdict = { lang, dropped -> _state.update { it.copy(heardLang = lang, heardDropped = dropped) } },
            onDropped = { ms ->
                val total = droppedMs.addAndGet(ms)
                if ((total - ms) / 1000 != total / 1000) _state.update { it.copy(droppedSec = total / 1000) }
            },
            trace = rec?.gateTrace { active?.let { legs[it] }?.name ?: "-" },
        ).also { it.start() } else null
        if (!openMic(micFor(s, startDir ?: Direction.THEM))) {
            gate?.stop()
            gate = null
            legs = emptyMap()
            current = null
            newLegs.values.forEach { it.player.closeWhenDrained() }
            return fail(app.getString(R.string.err_mic_open))
        }
        _state.update {
            it.copy(
                running = true, active = active, error = notice, links = emptyMap(), linkNotes = emptyMap(),
                heardLang = null, hearing = false, recording = rec != null,
            )
        }
        EventLog.log(
            "engine",
            "start dir=$startDir engine=${s.engine} ${s.theirLang}<>${s.myLang} domain=${s.domain} " +
                "vad=${s.clientVad}/${s.neuralVad} lid=${s.edgeLangId} net=${describeNetwork()}" +
                if (rec != null) " debug-record" else "",
        )
        rec?.event("engine", "start") {
            put("active", startDir?.name)
            put("engine", s.engine.name)
            put("pair", "${s.theirLang}<>${s.myLang}")
            put("domain", s.domain)
            put("vad", s.clientVad)
            put("neuralVad", s.neuralVad)
            put("edgeLangId", s.edgeLangId)
            put("hideSameLang", s.hideSameLang)
            put("mic", s.micSource.name)
            put("speakMic", s.speakMic.name)
        }
        watchNetwork()
        if (viaAccount) watchBalance()
        echoMutedMs = 0; echoMutedSpeechMs = 0; turnHolds = 0
        newLegs.values.forEach { it.session.start() }
    }

    private fun describeNetwork(): String = runCatching {
        describe(connectivity.getNetworkCapabilities(connectivity.activeNetwork))
    }.getOrDefault("?")

    private fun describe(caps: NetworkCapabilities?): String = when {
        caps == null -> "none"
        else -> buildString {
            append(
                when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                    else -> "other"
                }
            )
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) append("+vpn")
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) append(" (not validated)")
        }
    }

    /**
     * Theo dõi mạng mặc định trong lúc chạy: ghi nhật ký để đối chiếu với các lần rớt kết nối,
     * và có mạng lại thì cho các session nối lại ngay thay vì chờ hết thời gian lùi.
     */
    private fun watchNetwork() {
        if (netWatch != null) return
        val cb = object : ConnectivityManager.NetworkCallback() {
            private var last: String? = null
            private var initial = true

            override fun onAvailable(network: Network) {
                EventLog.log("net", "available $network")
                // Lần gọi đầu chỉ báo mạng hiện có lúc đăng ký, không phải "mạng vừa có lại".
                if (initial) initial = false else legs.values.forEach { it.session.kick() }
            }

            override fun onLost(network: Network) {
                last = null
                EventLog.log("net", "lost $network")
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val now = "$network ${describe(caps)}"
                if (now != last) {
                    last = now
                    EventLog.log("net", now)
                }
            }
        }
        runCatching {
            connectivity.registerDefaultNetworkCallback(cb)
            netWatch = cb
        }.onFailure { EventLog.log("net", "watch failed: $it") }
    }

    /** Tài khoản trả theo phút: báo mức dùng mỗi [USAGE_REPORT_MS] (số cộng dồn) và dừng khi máy chủ báo hết phút. */
    private fun watchBalance() {
        billingJob?.cancel()
        billingJob = scope.launch {
            launch {
                account.balance.drop(1).collect { bal ->
                    if (bal != null && bal <= 0 && _state.value.running) {
                        EventLog.log("engine", "balance exhausted")
                        stop()
                        fail(app.getString(R.string.aerr_no_balance))
                    }
                }
            }
            while (true) {
                delay(USAGE_REPORT_MS)
                legs.values.filter { it.usage.audioIn > 0 }.forEach { reportUsage(it) }
            }
        }
    }

    private fun unwatchNetwork() {
        netWatch?.let { cb -> runCatching { connectivity.unregisterNetworkCallback(cb) } }
        netWatch = null
    }

    private fun endUtterance(speechMs: Int) {
        active?.let { legs[it] }?.session?.endUtterance(speechMs >= 300)
    }

    /** Mở micro (và định tuyến SCO nếu là micro Bluetooth). false nếu không mở được. */
    private fun openMic(choice: MicSource): Boolean {
        val s = current ?: return false
        // Chọn micro: mặc định mic điện thoại; "Tai nghe" = mic có dây/USB, hoặc mic Bluetooth qua SCO.
        var micDevice = inputs().firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        var micSource = MediaRecorder.AudioSource.VOICE_RECOGNITION
        if (choice == MicSource.HEADSET) {
            val wired = inputs().firstOrNull {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
            val bt = audioManager.availableCommunicationDevices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
            if (wired != null) {
                micDevice = wired
            } else if (bt != null) {
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                if (audioManager.setCommunicationDevice(bt)) {
                    scoActive = true
                    micDevice = null
                    micSource = MediaRecorder.AudioSource.VOICE_COMMUNICATION
                } else {
                    audioManager.mode = AudioManager.MODE_NORMAL
                    notice = app.getString(R.string.notice_bt_mic_failed)
                }
            } else {
                notice = app.getString(R.string.notice_no_headset_mic)
            }
        }
        // Engine Audio Realtime: app phải tự phát hiện hết câu (VAD bắt buộc) rồi chốt câu để yêu cầu dịch.
        val chat = s.engine == Engine.AUDIO_REALTIME
        val newMic = MicCapture(
            micSource, micDevice,
            vad = s.clientVad || chat,
            hangoverMs = if (chat) 700 else 2_000,
            onPause = { speechMs -> gate?.pause(speechMs) ?: endUtterance(speechMs) },
            onChunk = ::onRawMic,
            detector = if (s.neuralVad && (s.clientVad || chat)) {
                SpeechDetector.create(app) ?: null.also { notice = notice ?: app.getString(R.string.notice_vad_fallback) }
            } else null,
            noiseSuppressor = s.noiseSuppressor,
            onActivity = { on -> _state.update { it.copy(hearing = on) } },
            onLevel = { _micLevel.value = it },
        )
        return try {
            newMic.start()
            mic = newMic
            micChoice = choice
            btMicInUse = usesBtMic(choice)
            true
        } catch (e: Exception) {
            releaseRouting()
            false
        }
    }

    private fun closeMic() {
        mic?.stop()
        mic = null
        micChoice = null
        _micLevel.value = 0f
        releaseRouting()
    }

    @Synchronized
    fun stop() {
        if (!_state.value.running) return
        closeMic()
        gate?.stop()
        gate = null
        current = null
        val old = legs
        legs = emptyMap()
        btMicInUse = false
        active = null
        costBase += old.values.sumOf { it.usage.usd }
        unwatchNetwork()
        billingJob?.cancel()
        billingJob = null
        EventLog.log(
            "engine",
            "stop " + old.values.joinToString("; ") {
                "${it.dir} tokens in=${it.usage.audioIn} out=${it.usage.audioOut} text=${it.usage.textOut}"
            } + "; cost=" + String.format(Locale.US, "%.4f", old.values.sumOf { it.usage.usd }) +
                " USD; blocked=${droppedMs.get() / 1000} s; echo-muted=${echoMutedMs / 1000} s " +
                "(speech ${echoMutedSpeechMs / 1000} s); turn-holds=$turnHolds",
        )
        rec?.event("engine", "stop")
        rec = null
        _state.update {
            it.copy(
                running = false, active = null, links = emptyMap(), linkNotes = emptyMap(), costUsd = costBase,
                hearing = false, recording = false,
            )
        }
        val signedIn = account.session.value != null
        old.values.forEach { leg ->
            scope.launch {
                leg.session.finish() // lấy nốt bản dịch của câu cuối
                leg.player.closeWhenDrained()
                if (signedIn && leg.usage.audioIn > 0) reportUsage(leg)
            }
        }
    }

    /**
     * Đổi chiều đang nói khi đang chạy: THEM = Nghe, ME = Nói (null bị bỏ qua).
     * Nếu chiều mới dùng micro khác thì mở lại micro.
     */
    @Synchronized
    fun setActive(direction: Direction?) {
        if (!_state.value.running) return
        if (direction == null) return
        val previous = active
        if (previous == direction) return
        previous?.let { legs[it] }?.session?.endUtterance(true)
        active = direction
        EventLog.log("engine", "active=$direction")
        rec?.event("engine", "active") { put("to", direction?.name) }
        gate?.reset()
        val s = current
        if (direction != null && s != null) {
            val want = micFor(s, direction)
            if (want != micChoice || mic == null) {
                closeMic()
                if (!openMic(want)) fail(app.getString(R.string.err_mic_open))
            }
        }
        _state.update { it.copy(active = direction, hearing = false, heardLang = null, error = notice ?: it.error) }
    }

    /** Khối mic thô: chống vọng trước, rồi qua cổng ngôn ngữ (nếu bật). */
    private fun onRawMic(chunk: ByteArray) {
        val current = legs
        if (active == null) return
        // Chống vọng: bản dịch đang phát ra loa ngoài thì không gửi mic (kẻo dịch lại chính nó).
        // Micro tai nghe Bluetooth gần như không thu tiếng loa điện thoại (và cổng ngôn ngữ vẫn chặn tiếng đích),
        // nên không tắt: trước đây nói dài qua micro Bose bị mất lời mỗi khi loa đọc bản dịch đoạn trước.
        if (!btMicInUse && current.values.any { it.player.isPlaying && it.player.audibleToMic }) {
            echoMutedMs += 100
            if (SystemClock.elapsedRealtime() - (mic?.lastSpeech ?: 0) < 300) echoMutedSpeechMs += 100
            return
        }
        gate?.chunk(chunk) ?: onMic(chunk)
    }

    private fun onMic(chunk: ByteArray) {
        val leg = legs[active ?: return] ?: return
        leg.session.sendAudio(chunk)
    }

    private fun sessionText(msg: QwenSession.Msg, vararg args: Any): String = app.getString(
        when (msg) {
            QwenSession.Msg.SERVER_CLOSED -> R.string.err_server_closed
            QwenSession.Msg.KEY_REJECTED -> R.string.err_key_rejected
            QwenSession.Msg.CONNECT -> R.string.err_connect
        },
        *args,
    )

    private fun inputs() = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)

    private fun releaseRouting() {
        if (!scoActive) return
        scoActive = false
        audioManager.clearCommunicationDevice()
        audioManager.mode = AudioManager.MODE_NORMAL
    }

    private fun fail(message: String) {
        EventLog.log("engine", "error: $message")
        _state.update { it.copy(error = message) }
    }

    private fun upsert(dir: Direction, itemId: String, isSource: Boolean, text: String, final: Boolean) {
        _state.update { st ->
            val list = st.entries.toMutableList()
            fun idOf(e: Entry) = if (isSource) e.sourceId else e.transId
            var i = list.indexOfLast { it.direction == dir && idOf(it) == itemId }
            if (i < 0) {
                // Chưa ghép cặp được qua conversation.item.created: gắn vào mục gần nhất còn trống vế này.
                i = list.indexOfLast { it.direction == dir && idOf(it) == null }
                if (i >= 0 && i >= list.size - 2) {
                    list[i] = if (isSource) list[i].copy(sourceId = itemId) else list[i].copy(transId = itemId)
                } else {
                    list += Entry(
                        key = keys.incrementAndGet(),
                        direction = dir,
                        sourceId = itemId.takeIf { isSource },
                        transId = itemId.takeIf { !isSource },
                    )
                    i = list.lastIndex
                }
            }
            val e = list[i]
            list[i] = if (isSource) e.copy(source = if (final) text else e.source + text)
            else e.copy(translation = if (final) text else e.translation + text)
            st.copy(entries = list.takeLast(200))
        }
    }

    private fun markSkipped(dir: Direction, sourceId: String?, transId: String?) {
        legs[dir]?.let { leg ->
            leg.rec?.event(leg.name, "skip") {
                put("src", sourceId)
                put("trans", transId)
            }
        }
        markSkippedState(dir, sourceId, transId)
    }

    private fun markSkippedState(dir: Direction, sourceId: String?, transId: String?) = _state.update { st ->
        if (st.entries.none { it.direction == dir && !it.skipped && matches(it, sourceId, transId) }) return@update st
        st.copy(entries = st.entries.map {
            if (it.direction == dir && matches(it, sourceId, transId)) it.copy(skipped = true) else it
        })
    }

    private fun matches(e: Entry, sourceId: String?, transId: String?) =
        (sourceId != null && e.sourceId == sourceId) || (transId != null && e.transId == transId)

    /** Báo mức dùng của một chiều về máy chủ expanda: chỉ số liệu, không có nội dung. Giây âm thanh ước từ token (7 token/s). */
    private fun reportUsage(leg: Leg) = account.reportUsage(buildJsonObject {
        put("session_id", leg.reportId)
        put("direction", leg.dir.name)
        put("seconds_open", (SystemClock.elapsedRealtime() - leg.startedAt) / 1000.0)
        put("audio_seconds_sent", leg.usage.audioIn / 7.0)
        put("input_audio_tokens", leg.usage.audioIn)
        put("output_audio_tokens", leg.usage.audioOut)
        put("output_text_tokens", leg.usage.textOut)
    })

    /** [source]: ngôn ngữ người nói ở chiều này (dự kiến), [target]: ngôn ngữ dịch ra. */
    private inner class Leg(
        glossary: Glossary, val dir: Direction, s: AppSettings, val source: String, val target: String,
        toSpeaker: Boolean, btMic: Boolean,
    ) : QwenSession.Listener {
        private val chat = s.engine == Engine.AUDIO_REALTIME
        val player = PcmPlayer(app, toSpeaker = toSpeaker, voiceCall = btMic, onLevel = { _outLevel.value = it })
        @Volatile var usage = Usage()
        /** Tên chiều trong nhật ký, vd. "THEM zh>vi". */
        val name = "$dir $source>$target"
        val startedAt = SystemClock.elapsedRealtime()
        /** Mã phiên gửi máy chủ: mọi lần báo mức dùng của chiều này cùng một mã (số cộng dồn). */
        val reportId = UUID.randomUUID().toString()

        /**
         * Chiều Nói phát ra loa: giữ bản dịch tới khi tôi ngừng nói [TURN_GAP_MS] rồi mới đọc (như phiên dịch viên),
         * để loa không đọc chen lúc tôi còn nói — micro điện thoại bị tắt khi loa phát nên phần nói chen sẽ mất.
         * Giữ tối đa [TURN_MAX_HOLD_MS] để người nói liền một mạch vẫn nghe được bản dịch.
         */
        private val waitTurn = dir == Direction.ME && toSpeaker
        private val turnQueue = ArrayList<ByteArray>()
        private var turnSince = 0L
        private var turnTimer: Job? = null

        private fun out(pcm: ByteArray) {
            if (!waitTurn) return player.play(pcm)
            synchronized(turnQueue) {
                if (turnQueue.isEmpty() && !meSpeaking()) return player.play(pcm)
                if (turnQueue.isEmpty()) {
                    turnSince = SystemClock.elapsedRealtime()
                    turnHolds++
                }
                turnQueue += pcm
                if (turnTimer?.isActive != true) turnTimer = scope.launch {
                    while (true) {
                        delay(100)
                        val waited = SystemClock.elapsedRealtime() - turnSince
                        if (!meSpeaking() || waited >= TURN_MAX_HOLD_MS || !isCurrentLeg()) break
                    }
                    synchronized(turnQueue) { turnQueue.forEach(player::play); turnQueue.clear() }
                }
            }
        }

        private fun isCurrentLeg() = legs[dir] === this
        val rec = this@TranslatorEngine.rec
        val session = QwenSession(
            name, ::sessionText, OkHttpWs(http), auth,
            SessionConfig(
                targetLang = target,
                voice = if (chat) s.audioVoice else s.voice,
                voiceClone = s.voiceClone,
                chat = chat,
                phrases = glossary.phrases(s.domain, source, target),
                domain = glossary.domain(s.domain).description,
                formal = s.style == Style.FORMAL,
            ),
            scope, this, clock = SystemClock::elapsedRealtime,
        )

        private val isCurrent get() = legs[dir] === this

        /** Lỗi không nghiêm trọng gần nhất của chiều này đang hiện trên băng lỗi: nối lại được thì tự gỡ. */
        @Volatile private var shownError: String? = null

        // Lớp 1: bỏ bản dịch của câu gốc đã ở ngôn ngữ đích. Audio của bản dịch chưa rõ câu gốc
        // được giữ tối đa HOLD_MS chờ phiên âm câu gốc, quá hạn thì phát (thà phát nhầm còn hơn mất).
        private val filter = if (s.hideSameLang) SameLangFilter(target) else null
        private val held = ArrayList<ByteArray>()
        private var heldId: String? = null
        private var heldSince = 0L
        private var lastTransId: String? = null

        private fun releaseHeld(force: Boolean) = synchronized(this) {
            if (held.isEmpty()) return@synchronized
            when (filter?.blocked(heldId)) {
                true -> held.clear()
                false -> { held.forEach(::out); held.clear() }
                null -> if (force || SystemClock.elapsedRealtime() - heldSince >= HOLD_MS) {
                    held.forEach(::out)
                    held.clear()
                }
            }
        }

        override fun onLink(link: Link, detail: String?) {
            if (!isCurrent) return
            _state.update { st ->
                st.copy(
                    links = st.links + (dir to link),
                    linkNotes = if (link == Link.READY || detail == null) st.linkNotes - dir else st.linkNotes + (dir to detail),
                    error = if (link == Link.READY && st.error != null && st.error == shownError) null else st.error,
                )
            }
        }

        override fun onSourceText(itemId: String, text: String, final: Boolean) {
            rec?.text(name, source = true, itemId, text, final)
            upsert(dir, itemId, isSource = true, text, final)
            val f = filter ?: return
            if (synchronized(this) { f.source(itemId, text, final) }) markSkipped(dir, itemId, null)
            releaseHeld(force = false)
        }

        override fun onTranslationText(itemId: String, text: String, final: Boolean) {
            rec?.text(name, source = false, itemId, text, final)
            upsert(dir, itemId, isSource = false, text, final)
            val f = filter ?: return
            if (synchronized(this) { lastTransId = itemId; f.blocked(itemId) } == true) markSkipped(dir, null, itemId)
        }

        override fun onPair(translationItemId: String, sourceItemId: String) {
            rec?.event(name, "pair") {
                put("trans", translationItemId)
                put("src", sourceItemId)
            }
            _state.update { st ->
                if (st.entries.any { it.transId == translationItemId }) return@update st
                st.copy(entries = st.entries.map {
                    if (it.direction == dir && it.sourceId == sourceItemId && it.transId == null) {
                        it.copy(transId = translationItemId)
                    } else it
                })
            }
            val f = filter ?: return
            if (synchronized(this) { f.pair(translationItemId, sourceItemId); f.blocked(translationItemId) } == true) {
                markSkipped(dir, sourceItemId, translationItemId)
            }
            releaseHeld(force = false)
        }

        override fun onAudio(itemId: String?, pcm24k: ByteArray) {
            rec?.audio(name, itemId ?: lastTransId)
            val f = filter ?: return out(pcm24k)
            var startTimer = false
            synchronized(this) {
                val id = itemId ?: lastTransId
                if (held.isNotEmpty() && id != heldId) releaseHeld(force = true) // bản dịch mới: xử lý nốt cái cũ
                when (f.blocked(id)) {
                    true -> held.clear()
                    false -> { held.forEach(::out); held.clear(); out(pcm24k) }
                    null -> {
                        if (held.isEmpty()) {
                            heldId = id
                            heldSince = SystemClock.elapsedRealtime()
                            startTimer = true
                        }
                        held += pcm24k
                    }
                }
            }
            if (startTimer) scope.launch { delay(HOLD_MS); releaseHeld(force = false) }
            else releaseHeld(force = false)
        }

        override fun onUsage(total: Usage) {
            usage = total
            if (isCurrent) _state.update { it.copy(costUsd = costBase + legs.values.sumOf { l -> l.usage.usd }) }
        }

        override fun onError(message: String, fatal: Boolean) {
            if (!isCurrent) return
            // Chiều mở sẵn đang không dùng: chỉ ghi nhật ký. Chuyển sang chiều đó thì chấm trạng thái của nó cho biết
            // có đang nối lại không. Lỗi chặn hẳn (key bị từ chối) thì vẫn báo.
            if (!fatal && active.let { it != null && it != dir }) {
                EventLog.log("$dir", "error not shown (direction not in use): $message")
                return
            }
            EventLog.log("$dir", "error shown: $message")
            shownError = message.takeUnless { fatal }
            _state.update { it.copy(error = message) }
            if (fatal) stop()
        }
    }
}
