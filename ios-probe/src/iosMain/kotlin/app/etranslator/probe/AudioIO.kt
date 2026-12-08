@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package app.etranslator.probe

import kotlin.concurrent.AtomicInt
import kotlin.concurrent.AtomicLong
import kotlin.math.sqrt
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.value
import platform.AVFAudio.AVAudioConverter
import platform.AVFAudio.AVAudioConverterInputStatus_HaveData
import platform.AVFAudio.AVAudioConverterInputStatus_NoDataNow
import platform.AVFAudio.AVAudioConverterOutputStatus_Error
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioEngineConfigurationChangeNotification
import platform.AVFAudio.AVAudioFormat
import platform.AVFAudio.AVAudioPCMBuffer
import platform.AVFAudio.AVAudioPCMFormatFloat32
import platform.AVFAudio.AVAudioPCMFormatInt16
import platform.AVFAudio.AVAudioPlayerNode
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionAllowBluetooth
import platform.AVFAudio.AVAudioSessionCategoryOptionAllowBluetoothA2DP
import platform.AVFAudio.AVAudioSessionCategoryOptionDefaultToSpeaker
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionTypeEnded
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionModeDefault
import platform.AVFAudio.AVAudioSessionPortBluetoothHFP
import platform.AVFAudio.AVAudioSessionPortDescription
import platform.AVFAudio.AVAudioSessionPortOverrideNone
import platform.AVFAudio.AVAudioSessionPortOverrideSpeaker
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.AVFAudio.AVAudioSessionRouteChangeReasonKey
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.availableInputs
import platform.AVFAudio.currentRoute
import platform.AVFAudio.setActive
import platform.Foundation.NSError
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue

/** Chiều thử. [target]: ngôn ngữ đích gửi cho Qwen (null = chỉ thử âm thanh, không nối Qwen). */
enum class Route(val label: String, val target: String?) {
    LISTEN("Nghe: họ nói Trung → Việt, ra tai nghe", "vi"),
    SPEAK("Nói: tôi nói Việt → Trung, ra loa ngoài", "zh"),
    BOSE_TEST("Thử micro Bose + loa ngoài (không dịch)", null),
}

/**
 * Âm thanh của app thử: thu micro (đổi về PCM16 mono 16 kHz, khối 100 ms như bản Android) và phát PCM16 24 kHz của
 * bản dịch.
 * - Nghe: micro iPhone + tai nghe Bluetooth A2DP (chất lượng cao, như Android giữ A2DP).
 * - Nói: micro iPhone + loa ngoài (ép loa dù tai nghe đang nối).
 * - Thử micro Bose: chọn micro Bluetooth (HFP) rồi ép ra loa ngoài, để xem iOS có cho micro tai nghe đi cùng loa
 *   ngoài không (nút "Nói" của Android cần điều này).
 */
class AudioIO(private val log: (String) -> Unit) {
    private val session = AVAudioSession.sharedInstance()
    private val micFormat = AVAudioFormat(
        commonFormat = AVAudioPCMFormatInt16, sampleRate = 16000.0, channels = 1u, interleaved = true,
    )
    private val outFormat = AVAudioFormat(
        commonFormat = AVAudioPCMFormatFloat32, sampleRate = 24000.0, channels = 1u, interleaved = false,
    )
    private var engine: AVAudioEngine? = null
    private var player: AVAudioPlayerNode? = null
    private var route: Route? = null
    private var pending = ByteArray(0) // chỉ dùng trên luồng âm thanh của tap
    private val queued = AtomicInt(0)
    private val lastPlayEnd = AtomicLong(0L)

    /** Khối 100 ms PCM16 16 kHz và độ lớn RMS (0..1). Gọi trên luồng âm thanh. */
    var onMic: ((ByteArray, Float) -> Unit)? = null

    /** Độ lớn RMS của mỗi khối bản dịch đem phát. */
    var onOutLevel: ((Float) -> Unit)? = null

    /** Đang phát bản dịch (hoặc vừa phát xong < 300 ms): chiều Nói bỏ micro lúc này để khỏi thu lại tiếng loa. */
    val isPlaying get() = queued.value > 0 || nowMs() - lastPlayEnd.value < 300

    val active get() = route

    init {
        val center = NSNotificationCenter.defaultCenter
        center.addObserverForName(AVAudioSessionRouteChangeNotification, null, NSOperationQueue.mainQueue) { n ->
            val reason = (n?.userInfo?.get(AVAudioSessionRouteChangeReasonKey) as? NSNumber)?.unsignedIntegerValue
            log("route change (reason $reason): ${routeInfo(names = false)}")
        }
        center.addObserverForName(AVAudioSessionInterruptionNotification, null, NSOperationQueue.mainQueue) { n ->
            val type = (n?.userInfo?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber)?.unsignedIntegerValue
            val ended = type == AVAudioSessionInterruptionTypeEnded
            log("interruption ${if (ended) "ended" else "began"}")
            if (ended && route != null) restart()
        }
        center.addObserverForName(AVAudioEngineConfigurationChangeNotification, null, NSOperationQueue.mainQueue) { n ->
            val e = engine
            if (e != null && n?.`object` == e) {
                log("engine configuration changed -> restart")
                restart()
            }
        }
    }

    /** Tai nghe Bluetooth đang là đầu ra hoặc micro hiện tại (loại cổng), null nếu không có. */
    fun bluetooth(): String? {
        val r = session.currentRoute
        return (r.outputs + r.inputs).map { (it as AVAudioSessionPortDescription).portType }
            .firstOrNull { it?.startsWith("Bluetooth") == true }
    }

    /** Micro và đầu ra hiện tại. [names]: tên thiết bị (chỉ hiện trên màn hình, không ghi vào nhật ký). */
    fun routeInfo(names: Boolean): String {
        val r = session.currentRoute
        fun describe(list: List<*>) = list.joinToString("+") {
            val p = it as AVAudioSessionPortDescription
            (if (names) p.portName else p.portType) ?: "?"
        }
        return "in ${describe(r.inputs)} · out ${describe(r.outputs)}"
    }

    fun start(r: Route): Boolean {
        stop()
        route = r
        if (!setup(r) || !startEngine()) {
            stop()
            return false
        }
        return true
    }

    fun stop() {
        engine?.let { e ->
            e.inputNode.removeTapOnBus(0u)
            player?.stop()
            e.stop()
        }
        engine = null
        player = null
        route = null
        queued.value = 0
        session.setActive(false, withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, error = null)
    }

    /** Engine dừng khi đổi đường âm thanh hoặc bị ngắt (cuộc gọi...): dựng lại với cùng chiều. */
    private fun restart() {
        val r = route ?: return
        engine?.let { e ->
            e.inputNode.removeTapOnBus(0u)
            player?.stop()
            e.stop()
        }
        engine = null
        player = null
        if (!setup(r) || !startEngine()) log("restart failed")
    }

    private fun setup(r: Route): Boolean = memScoped {
        val err = alloc<ObjCObjectVar<NSError?>>()
        fun failed(what: String): Boolean {
            log("$what failed: ${err.value?.localizedDescription}")
            return false
        }
        val options = when (r) {
            // Nghe: không có tai nghe thì ra loa ngoài (mặc định của playAndRecord là loa thoại, áp tai mới nghe được).
            Route.LISTEN -> AVAudioSessionCategoryOptionAllowBluetoothA2DP or AVAudioSessionCategoryOptionDefaultToSpeaker
            Route.SPEAK -> AVAudioSessionCategoryOptionAllowBluetoothA2DP
            Route.BOSE_TEST -> AVAudioSessionCategoryOptionAllowBluetooth
        }
        if (!session.setCategory(
                AVAudioSessionCategoryPlayAndRecord, mode = AVAudioSessionModeDefault, options = options, error = err.ptr,
            )
        ) return failed("setCategory")
        if (!session.setActive(true, error = err.ptr)) return failed("setActive")
        when (r) {
            Route.LISTEN -> session.overrideOutputAudioPort(AVAudioSessionPortOverrideNone, error = err.ptr)
            Route.SPEAK -> session.overrideOutputAudioPort(AVAudioSessionPortOverrideSpeaker, error = err.ptr)
            Route.BOSE_TEST -> {
                val hfp = session.availableInputs.orEmpty()
                    .map { it as AVAudioSessionPortDescription }
                    .firstOrNull { it.portType == AVAudioSessionPortBluetoothHFP }
                if (hfp == null) {
                    log("bose test: no Bluetooth HFP microphone available")
                } else {
                    session.setPreferredInput(hfp, error = err.ptr)
                    log("bose test: preferred input HFP -> ${routeInfo(names = false)}")
                }
                session.overrideOutputAudioPort(AVAudioSessionPortOverrideSpeaker, error = err.ptr)
                log("bose test: override speaker -> ${routeInfo(names = false)}")
            }
        }
        true
    }

    private fun startEngine(): Boolean = memScoped {
        val e = AVAudioEngine()
        val input = e.inputNode
        val hw = input.outputFormatForBus(0u)
        if (hw.sampleRate <= 0.0 || hw.channelCount == 0u) {
            log("microphone not ready (${hw.sampleRate} Hz, ${hw.channelCount} ch)")
            return false
        }
        val conv = AVAudioConverter(fromFormat = hw, toFormat = micFormat)
        pending = ByteArray(0)
        input.installTapOnBus(0u, bufferSize = (hw.sampleRate / 10).toUInt(), format = hw) { buf, _ ->
            if (buf != null) onInput(buf, conv)
        }
        val p = AVAudioPlayerNode()
        e.attachNode(p)
        e.connect(p, to = e.mainMixerNode, format = outFormat)
        e.prepare()
        val err = alloc<ObjCObjectVar<NSError?>>()
        if (!e.startAndReturnError(err.ptr)) {
            log("engine start failed: ${err.value?.localizedDescription}")
            input.removeTapOnBus(0u)
            return false
        }
        p.play()
        engine = e
        player = p
        log("audio ${route?.name}: ${routeInfo(names = false)} · mic ${hw.sampleRate.toInt()} Hz ${hw.channelCount} ch")
        true
    }

    private fun onInput(buf: AVAudioPCMBuffer, conv: AVAudioConverter) {
        val cap = (buf.frameLength.toDouble() * 16000.0 / buf.format.sampleRate).toUInt() + 64u
        val out = AVAudioPCMBuffer(pCMFormat = micFormat, frameCapacity = cap)
        var given = false
        val status = conv.convertToBuffer(out, error = null) { _, st ->
            if (given) {
                st?.pointed?.value = AVAudioConverterInputStatus_NoDataNow
                null
            } else {
                given = true
                st?.pointed?.value = AVAudioConverterInputStatus_HaveData
                buf
            }
        }
        if (status == AVAudioConverterOutputStatus_Error) return
        val n = out.frameLength.toInt()
        val ch = out.int16ChannelData?.get(0) ?: return
        if (n == 0) return
        val bytes = ByteArray(n * 2)
        for (i in 0 until n) {
            val s = ch[i].toInt()
            bytes[2 * i] = s.toByte()
            bytes[2 * i + 1] = (s shr 8).toByte()
        }
        pending += bytes
        while (pending.size >= CHUNK_BYTES) {
            val chunk = pending.copyOfRange(0, CHUNK_BYTES)
            pending = pending.copyOfRange(CHUNK_BYTES, pending.size)
            onMic?.invoke(chunk, rms(chunk))
        }
    }

    /** Phát một khối PCM16 mono 24 kHz (little-endian) của bản dịch. */
    fun play(pcm: ByteArray) {
        val p = player ?: return
        val n = pcm.size / 2
        if (n == 0) return
        val buf = AVAudioPCMBuffer(pCMFormat = outFormat, frameCapacity = n.toUInt())
        buf.frameLength = n.toUInt()
        val ch = buf.floatChannelData?.get(0) ?: return
        for (i in 0 until n) ch[i] = sample(pcm, i) / 32768f
        onOutLevel?.invoke(rms(pcm))
        queued.incrementAndGet()
        p.scheduleBuffer(buf) {
            queued.decrementAndGet()
            lastPlayEnd.value = nowMs()
        }
        if (!p.playing) p.play()
    }

    private companion object {
        const val CHUNK_BYTES = 3200 // 100 ms PCM16 16 kHz

        fun sample(b: ByteArray, i: Int): Short = ((b[2 * i].toInt() and 0xff) or (b[2 * i + 1].toInt() shl 8)).toShort()

        fun rms(b: ByteArray): Float {
            val n = b.size / 2
            if (n == 0) return 0f
            var sum = 0.0
            for (i in 0 until n) {
                val s = sample(b, i) / 32768.0
                sum += s * s
            }
            return sqrt(sum / n).toFloat()
        }
    }
}
