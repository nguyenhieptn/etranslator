package app.etranslator.audio

import android.annotation.SuppressLint
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import android.os.SystemClock
import kotlin.concurrent.thread
import kotlin.math.sqrt

/**
 * Thu mic ở 16 kHz PCM16 mono, phát ra từng khối 100 ms.
 * [device] != null: ép dùng micro đó (mic điện thoại hoặc tai nghe có dây).
 * [device] == null: theo thiết bị liên lạc hiện hành (mic tai nghe Bluetooth qua SCO).
 * Nếu bật [vad], chỉ phát khối khi có tiếng nói (kèm ~400 ms trước và [hangoverMs] sau).
 * Mỗi khi hết tiếng nói, gọi [onPause] với số ms có tiếng nói trong đoạn vừa gửi.
 * [detector] != null: nhận biết giọng người bằng Silero VAD; null: theo âm lượng so với ồn nền.
 * [noiseSuppressor]: bật bộ khử ồn có sẵn của Android trên luồng thu (nếu máy hỗ trợ).
 * [onActivity]: báo khi bắt đầu (true) / thôi (false) gửi tiếng nói.
 */
class MicCapture(
    private val source: Int,
    private val device: AudioDeviceInfo?,
    private val vad: Boolean,
    private val hangoverMs: Long,
    private val onPause: (speechMs: Int) -> Unit,
    private val onChunk: (ByteArray) -> Unit,
    private val detector: SpeechDetector? = null,
    private val noiseSuppressor: Boolean = false,
    private val onActivity: (Boolean) -> Unit = {},
    /** Mức âm 0..1 của mỗi khối 100 ms (để vẽ thanh âm lượng). */
    private val onLevel: (Float) -> Unit = {},
) {
    @Volatile private var running = false
    private var worker: Thread? = null

    @SuppressLint("MissingPermission")
    fun start() {
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            source,
            RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuf, CHUNK_BYTES * 4),
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            throw IllegalStateException("AudioRecord init failed")
        }
        device?.let { rec.setPreferredDevice(it) }
        val ns = if (noiseSuppressor && NoiseSuppressor.isAvailable()) {
            runCatching { NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull()
        } else null

        running = true
        worker = thread(name = "mic-capture") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val preRoll = ArrayDeque<ByteArray>()
            var noise = 200.0
            var lastSpeechAt = 0L
            var speechChunks = 0
            var sending = false
            try {
                rec.startRecording()
                while (running) {
                    val buf = ByteArray(CHUNK_BYTES)
                    var off = 0
                    while (off < buf.size && running) {
                        val n = rec.read(buf, off, buf.size - off)
                        if (n <= 0) break
                        off += n
                    }
                    if (off < buf.size) break
                    onLevel(levelOf(buf))
                    if (!vad) {
                        onChunk(buf)
                        continue
                    }
                    val level = rms(buf)
                    val loud = level > maxOf(noise * 2.5, 120.0)
                    val speech = detector?.isSpeech(buf) ?: loud
                    // Nền ồn: tụt nhanh, và chỉ tăng chậm khi KHÔNG có tiếng nói (để câu dài không bị cắt).
                    if (level < noise) noise = noise * 0.9 + level * 0.1
                    else if (!loud) noise = noise * 0.98 + level * 0.02
                    val now = SystemClock.elapsedRealtime()
                    if (speech) {
                        lastSpeechAt = now
                        lastSpeech = now
                        speechChunks++
                    }
                    if (now - lastSpeechAt <= hangoverMs) {
                        if (!sending) onActivity(true)
                        sending = true
                        while (preRoll.isNotEmpty()) onChunk(preRoll.removeFirst())
                        onChunk(buf)
                    } else {
                        if (sending) {
                            sending = false
                            onActivity(false)
                            onPause(speechChunks * 100)
                            speechChunks = 0
                        }
                        preRoll.addLast(buf)
                        if (preRoll.size > PRE_ROLL_CHUNKS) preRoll.removeFirst()
                    }
                }
            } finally {
                runCatching { rec.stop() }
                ns?.release()
                rec.release()
                detector?.release()
            }
        }
    }

    /** Lần cuối VAD nghe thấy tiếng nói (elapsedRealtime, ms); 0 = chưa. Không bật VAD thì luôn 0. */
    @Volatile var lastSpeech = 0L
        private set

    /** Dừng và chờ luồng thu nhả micro (tối đa ~0,5 s) để có thể mở micro khác ngay sau đó. */
    fun stop() {
        running = false
        worker?.join(500)
        worker = null
    }

    private fun levelOf(pcm: ByteArray) = levelFromRms(rms(pcm))

    private fun rms(pcm: ByteArray): Double {
        var sum = 0.0
        var i = 0
        while (i < pcm.size) {
            val s = (pcm[i].toInt() and 0xff) or (pcm[i + 1].toInt() shl 8)
            sum += s.toDouble() * s
            i += 2
        }
        return sqrt(sum / (pcm.size / 2))
    }

    private companion object {
        const val RATE = 16_000
        const val CHUNK_BYTES = 3_200 // 100 ms
        const val PRE_ROLL_CHUNKS = 6 // Silero cần ~0,3 s mới báo có tiếng nói
    }
}

/** RMS PCM16 -> 0..1 theo thang gần với cảm nhận (căn bậc hai), ~3000 RMS (nói to gần mic) là đầy. */
internal fun levelFromRms(rms: Double): Float = kotlin.math.sqrt((rms / 3000.0).coerceIn(0.0, 1.0)).toFloat()
