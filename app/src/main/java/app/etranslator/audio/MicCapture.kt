package app.etranslator.audio

import android.annotation.SuppressLint
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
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
 */
class MicCapture(
    private val source: Int,
    private val device: AudioDeviceInfo?,
    private val vad: Boolean,
    private val hangoverMs: Long,
    private val onPause: (speechMs: Int) -> Unit,
    private val onChunk: (ByteArray) -> Unit,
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
            throw IllegalStateException("Không mở được micro")
        }
        device?.let { rec.setPreferredDevice(it) }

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
                    if (!vad) {
                        onChunk(buf)
                        continue
                    }
                    val level = rms(buf)
                    val speech = level > maxOf(noise * 2.5, 120.0)
                    // Nền ồn: tụt nhanh, và chỉ tăng chậm khi KHÔNG có tiếng nói (để câu dài không bị cắt).
                    if (level < noise) noise = noise * 0.9 + level * 0.1
                    else if (!speech) noise = noise * 0.98 + level * 0.02
                    val now = SystemClock.elapsedRealtime()
                    if (speech) {
                        lastSpeechAt = now
                        speechChunks++
                    }
                    if (now - lastSpeechAt <= hangoverMs) {
                        sending = true
                        while (preRoll.isNotEmpty()) onChunk(preRoll.removeFirst())
                        onChunk(buf)
                    } else {
                        if (sending) {
                            sending = false
                            onPause(speechChunks * 100)
                            speechChunks = 0
                        }
                        preRoll.addLast(buf)
                        if (preRoll.size > PRE_ROLL_CHUNKS) preRoll.removeFirst()
                    }
                }
            } finally {
                runCatching { rec.stop() }
                rec.release()
            }
        }
    }

    fun stop() {
        running = false
        worker = null
    }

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
        const val PRE_ROLL_CHUNKS = 4
    }
}
