package app.etranslator

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import app.etranslator.audio.MicCapture
import app.etranslator.audio.PcmPlayer
import app.etranslator.data.AppSettings
import app.etranslator.data.Engine
import app.etranslator.data.MicSource
import app.etranslator.data.SettingsStore
import app.etranslator.qwen.Link
import app.etranslator.qwen.QwenSession
import app.etranslator.qwen.SessionConfig
import app.etranslator.qwen.Usage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

enum class Mode { LISTEN, CONVERSATION }

/** Ai đang nói. ME: tôi nói -> dịch sang tiếng của họ, phát loa ngoài. THEM: họ nói -> dịch sang tiếng tôi, phát tai nghe. */
enum class Direction { ME, THEM }

data class Entry(
    val key: Long,
    val direction: Direction,
    val sourceId: String? = null,
    val transId: String? = null,
    val source: String = "",
    val translation: String = "",
)

data class UiState(
    val mode: Mode = Mode.LISTEN,
    val running: Boolean = false,
    val active: Direction? = null,
    val links: Map<Direction, Link> = emptyMap(),
    val entries: List<Entry> = emptyList(),
    val error: String? = null,
    val costUsd: Double = 0.0,
)

class TranslatorEngine(private val app: Context) {
    private val store = SettingsStore(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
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
    private var costBase = 0.0
    private val audioManager = app.getSystemService(AudioManager::class.java)
    @Volatile private var scoActive = false

    fun setMode(mode: Mode) = _state.update { if (it.running) it else it.copy(mode = mode) }

    fun clearTranscript() = _state.update { it.copy(entries = emptyList()) }

    fun dismissError() = _state.update { it.copy(error = null) }

    @Synchronized
    fun start(initial: Direction? = null) {
        if (_state.value.running) {
            if (initial != null) setActive(initial)
            return
        }
        val s = store.load()
        if (s.apiKey.isBlank()) return fail("Chưa có API key. Mở Cài đặt để nhập.")
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return fail("Chưa cấp quyền micro.")
        }
        // Chọn micro: mặc định mic điện thoại; "Tai nghe" = mic có dây/USB, hoặc mic Bluetooth qua SCO.
        var micDevice = inputs().firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        var micSource = MediaRecorder.AudioSource.VOICE_RECOGNITION
        var notice: String? = null
        if (s.micSource == MicSource.HEADSET) {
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
                    notice = "Không bật được micro tai nghe, đang dùng micro điện thoại."
                }
            } else {
                notice = "Không thấy micro tai nghe, đang dùng micro điện thoại."
            }
        }
        val mode = _state.value.mode
        val newLegs = try {
            buildMap<Direction, Leg> {
                put(Direction.THEM, Leg(Direction.THEM, s, s.myLang))
                if (mode == Mode.CONVERSATION) put(Direction.ME, Leg(Direction.ME, s, s.theirLang))
            }
        } catch (e: Exception) {
            releaseRouting()
            return fail("Không khởi tạo được âm thanh: ${e.message}")
        }
        // Engine Audio Realtime: app phải tự phát hiện hết câu (VAD bắt buộc) rồi chốt câu để yêu cầu dịch.
        val chat = s.engine == Engine.AUDIO_REALTIME
        val newMic = MicCapture(
            micSource, micDevice,
            vad = s.clientVad || chat,
            hangoverMs = if (chat) 700 else 2_000,
            onPause = { speechMs -> active?.let { legs[it] }?.session?.endUtterance(speechMs >= 300) },
            onChunk = ::onMic,
        )
        try {
            newMic.start()
        } catch (e: Exception) {
            newLegs.values.forEach { it.player.closeWhenDrained() }
            releaseRouting()
            return fail(e.message ?: "Không mở được micro")
        }
        mic = newMic
        legs = newLegs
        active = if (mode == Mode.LISTEN) Direction.THEM else initial
        _state.update { it.copy(running = true, active = active, error = notice, links = emptyMap()) }
        newLegs.values.forEach { it.session.start() }
    }

    @Synchronized
    fun stop() {
        if (!_state.value.running) return
        mic?.stop()
        mic = null
        releaseRouting()
        val old = legs
        legs = emptyMap()
        active = null
        costBase += old.values.sumOf { it.usage.usd }
        _state.update { it.copy(running = false, active = null, links = emptyMap(), costUsd = costBase) }
        old.values.forEach { leg ->
            scope.launch {
                leg.session.finish() // lấy nốt bản dịch của câu cuối
                leg.player.closeWhenDrained()
            }
        }
    }

    /** Chế độ hội thoại: chọn chiều đang nói; null = tạm ngưng thu. */
    fun setActive(direction: Direction?) {
        if (!_state.value.running || _state.value.mode != Mode.CONVERSATION) return
        val previous = active
        if (previous != direction) previous?.let { legs[it] }?.session?.endUtterance(true)
        active = direction
        _state.update { it.copy(active = direction) }
    }

    private fun onMic(chunk: ByteArray) {
        val current = legs
        val leg = current[active ?: return] ?: return
        // Chống vọng: bản dịch đang phát ra loa ngoài thì không gửi mic (kẻo dịch lại chính nó).
        if (current.values.any { it.player.isPlaying && it.player.audibleToMic }) return
        leg.session.sendAudio(chunk)
    }

    private fun inputs() = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)

    private fun releaseRouting() {
        if (!scoActive) return
        scoActive = false
        audioManager.clearCommunicationDevice()
        audioManager.mode = AudioManager.MODE_NORMAL
    }

    private fun fail(message: String) = _state.update { it.copy(error = message) }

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

    private inner class Leg(val dir: Direction, s: AppSettings, target: String) : QwenSession.Listener {
        private val chat = s.engine == Engine.AUDIO_REALTIME
        val player = PcmPlayer(app, toSpeaker = s.toSpeaker(me = dir == Direction.ME), voiceCall = scoActive)
        @Volatile var usage = Usage()
        val session = QwenSession(
            http, s.realtimeUrl(), s.apiKey, SessionConfig(target, if (chat) s.audioVoice else s.voice, s.voiceClone, chat), scope, this,
        )

        private val isCurrent get() = legs[dir] === this

        override fun onLink(link: Link) {
            if (isCurrent) _state.update { it.copy(links = it.links + (dir to link)) }
        }

        override fun onSourceText(itemId: String, text: String, final: Boolean) =
            upsert(dir, itemId, isSource = true, text, final)

        override fun onTranslationText(itemId: String, text: String, final: Boolean) =
            upsert(dir, itemId, isSource = false, text, final)

        override fun onPair(translationItemId: String, sourceItemId: String) = _state.update { st ->
            if (st.entries.any { it.transId == translationItemId }) return@update st
            st.copy(entries = st.entries.map {
                if (it.direction == dir && it.sourceId == sourceItemId && it.transId == null) {
                    it.copy(transId = translationItemId)
                } else it
            })
        }

        override fun onAudio(pcm24k: ByteArray) = player.play(pcm24k)

        override fun onUsage(total: Usage) {
            usage = total
            if (isCurrent) _state.update { it.copy(costUsd = costBase + legs.values.sumOf { l -> l.usage.usd }) }
        }

        override fun onError(message: String, fatal: Boolean) {
            if (!isCurrent) return
            _state.update { it.copy(error = message) }
            if (fatal) stop()
        }
    }
}
