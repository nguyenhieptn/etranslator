package app.etranslator.audio

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig

/**
 * Phát hiện GIỌNG NGƯỜI bằng Silero VAD (assets/vad/silero_vad.onnx, ~0,6 MB) thay cho đo âm lượng:
 * tiếng quạt, xe, gõ, ồn nền không bị coi là có người nói -> không gửi, không tốn token.
 * Mỗi phiên thu một instance (có trạng thái), dùng trên một luồng.
 */
class SpeechDetector private constructor(private val vad: Vad) {

    /** [pcm] khối PCM16 mono 16 kHz. true nếu đang trong một đoạn có người nói. */
    fun isSpeech(pcm: ByteArray): Boolean {
        val samples = FloatArray(pcm.size / 2)
        var i = 0
        while (i < samples.size) {
            val s = (pcm[2 * i].toInt() and 0xff) or (pcm[2 * i + 1].toInt() shl 8)
            samples[i++] = s.toShort() / 32768f
        }
        vad.acceptWaveform(samples)
        val speech = vad.isSpeechDetected()
        vad.clear() // không dùng các đoạn đã cắt, chỉ cần trạng thái -> bỏ để khỏi tốn bộ nhớ
        return speech
    }

    fun release() = vad.release()

    companion object {
        /** null nếu không nạp được mô hình (khi đó dùng VAD theo âm lượng). */
        fun create(context: Context): SpeechDetector? = try {
            val config = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = "vad/silero_vad.onnx",
                    // 0,4 thay vì 0,5: giữ được giọng người nói ở xa (chế độ Nghe); ồn vẫn bị loại khi thử.
                    threshold = 0.4f,
                    minSilenceDuration = 0.3f,
                    minSpeechDuration = 0.25f,
                    windowSize = 512,
                    maxSpeechDuration = 30f,
                ),
                sampleRate = 16_000,
                numThreads = 1,
            )
            SpeechDetector(Vad(context.applicationContext.assets, config))
        } catch (t: Throwable) {
            Log.e("SpeechDetector", "load failed", t)
            null
        }
    }
}
