package app.etranslator.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.SystemClock
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/**
 * Phát PCM16 mono 24 kHz dạng stream.
 * [toSpeaker]=true: ép ra loa ngoài của điện thoại (cho người đối diện nghe) kể cả khi đang đeo tai nghe.
 * [toSpeaker]=false: theo định tuyến media mặc định -> tai nghe Bluetooth qua A2DP nếu đang kết nối.
 * [voiceCall]=true: đang dùng mic Bluetooth (SCO) -> phát theo đường thoại để ra đúng tai nghe.
 */
class PcmPlayer(
    context: Context,
    private val toSpeaker: Boolean,
    voiceCall: Boolean = false,
    /** Mức âm 0..1 của đoạn vừa phát, 0 khi hết (để vẽ biểu tượng loa). */
    private val onLevel: (Float) -> Unit = {},
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val queue = LinkedBlockingQueue<ByteArray>()
    @Volatile private var playEndAt = 0L

    private val track: AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(if (voiceCall && !toSpeaker) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setSampleRate(RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
        )
        .setTransferMode(AudioTrack.MODE_STREAM)
        .setBufferSizeInBytes(
            maxOf(
                AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT),
                RATE * 2 / 4, // 250 ms
            )
        )
        .build()

    init {
        if (toSpeaker) {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                ?.let { track.setPreferredDevice(it) }
        }
        track.play()
        thread(name = "pcm-player") {
            var written = 0L
            try {
                while (true) {
                    val chunk = queue.poll(300, java.util.concurrent.TimeUnit.MILLISECONDS)
                    if (chunk == null) { onLevel(0f); continue } // hết bản dịch: tắt thanh âm lượng
                    if (chunk === POISON) break
                    onLevel(levelFromRms(rms(chunk)))
                    val n = track.write(chunk, 0, chunk.size)
                    if (n < 0) break
                    written += n / 2
                }
                // Chờ phát hết phần đã ghi rồi mới giải phóng.
                track.stop()
                val deadline = SystemClock.elapsedRealtime() + 15_000
                while (track.playbackHeadPosition.toLong() < written && SystemClock.elapsedRealtime() < deadline) {
                    Thread.sleep(50)
                }
            } catch (_: Exception) {
            } finally {
                track.release()
                onLevel(0f)
            }
        }
    }

    fun play(pcm: ByteArray) {
        if (pcm.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        playEndAt = maxOf(playEndAt, now) + pcm.size / BYTES_PER_MS
        queue.put(pcm)
    }

    /** Đang phát (cộng 400 ms đuôi để tiếng vang trong phòng tắt hẳn). */
    val isPlaying: Boolean get() = SystemClock.elapsedRealtime() < playEndAt + 400

    /** Âm thanh có đang ra loa ngoài không (khi đó mic sẽ thu lại chính bản dịch -> phải tạm ngắt mic). */
    val audibleToMic: Boolean
        get() = toSpeaker || audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).none { it.type in HEADPHONE_TYPES }

    /** Phát nốt phần còn trong hàng đợi rồi tự giải phóng. */
    fun closeWhenDrained() {
        queue.put(POISON)
    }

    private fun rms(pcm: ByteArray): Double {
        var sum = 0.0
        var i = 0
        while (i + 1 < pcm.size) {
            val v = (pcm[i].toInt() and 0xff) or (pcm[i + 1].toInt() shl 8)
            sum += v.toShort().toDouble() * v.toShort()
            i += 2
        }
        return kotlin.math.sqrt(sum / maxOf(1, pcm.size / 2))
    }

    private companion object {
        const val RATE = 24_000
        const val BYTES_PER_MS = 48 // 24 kHz * 2 byte
        val POISON = ByteArray(0)
        val HEADPHONE_TYPES = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_HEARING_AID,
        )
    }
}
