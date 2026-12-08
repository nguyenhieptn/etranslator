package app.etranslator.audio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import java.io.File
import java.nio.FloatBuffer

/**
 * Phát hiện GIỌNG NGƯỜI bằng Silero VAD v4 (assets/vad/silero_vad.onnx, ~0,6 MB) thay cho đo âm lượng:
 * tiếng quạt, xe, gõ, ồn nền không bị coi là có người nói -> không gửi, không tốn token.
 * Mỗi phiên thu một instance (có trạng thái), dùng trên một luồng.
 *
 * Chạy bằng ONNX Runtime Java, chép NGUYÊN logic `VoiceActivityDetector` + `SileroVadModel::IsSpeech` của
 * sherpa-onnx 2.0.3 (bản app dùng trước đây; bỏ sherpa vì libonnxruntime.so của nó xung đột với ONNX Runtime Java,
 * xem lang/CLAUDE.md). Đối chiếu từng khối 100 ms với sherpa-onnx bằng SpeechDetectorTest.
 */
class SpeechDetector internal constructor(model: ByteArray) {
    private val env = OrtEnvironment.getEnvironment()
    private val session = env.createSession(model, OrtSession.SessionOptions().apply { setIntraOpNumThreads(1) })

    // Trạng thái LSTM của mô hình v4: h, c [2, 1, 64].
    private var h = FloatArray(STATE)
    private var c = FloatArray(STATE)

    // SileroVadModel (sherpa): ngưỡng và độ dài im lặng có thể đổi khi nói liền quá lâu.
    private var threshold = THRESHOLD
    private var minSilenceSamples = (RATE * MIN_SILENCE_S).toInt()
    private val minSpeechSamples = (RATE * MIN_SPEECH_S).toInt()
    private var triggered = false
    private var currentSample = 0L
    private var tempStart = 0L
    private var tempEnd = 0L

    // VoiceActivityDetector (sherpa): chỉ cần vị trí đầu/cuối của bộ đệm vòng, không cần giữ mẫu.
    private var head = 0L
    private var tail = 0L
    private var start = -1L
    private var last = FloatArray(WINDOW * 4)
    private var lastSize = 0

    /** [pcm] khối PCM16 mono 16 kHz. true nếu đang trong một đoạn có người nói. */
    fun isSpeech(pcm: ByteArray): Boolean {
        val n = pcm.size / 2
        if (lastSize + n > last.size) last = last.copyOf(maxOf(last.size * 2, lastSize + n))
        for (i in 0 until n) {
            val s = (pcm[2 * i].toInt() and 0xff) or (pcm[2 * i + 1].toInt() shl 8)
            last[lastSize + i] = s.toShort() / 32768f
        }
        lastSize += n
        acceptWaveform()
        return start != -1L
    }

    fun release() = session.close()

    /** = VoiceActivityDetector::Impl::AcceptWaveform với các mẫu đã nằm trong [last]. */
    private fun acceptWaveform() {
        if (tail - head > MAX_UTTERANCE_SAMPLES) {
            minSilenceSamples = (RATE * LONG_MIN_SILENCE_S).toInt()
            threshold = LONG_THRESHOLD
        } else {
            minSilenceSamples = (RATE * MIN_SILENCE_S).toInt()
            threshold = THRESHOLD
        }
        if (lastSize < WINDOW) return
        val k = (lastSize - WINDOW) / WINDOW + 1
        var speech = false
        val window = FloatArray(WINDOW)
        for (i in 0 until k) {
            tail += WINDOW
            System.arraycopy(last, i * WINDOW, window, 0, WINDOW)
            speech = isSpeechWindow(window) || speech
        }
        val used = k * WINDOW
        System.arraycopy(last, used, last, 0, lastSize - used)
        lastSize -= used

        if (speech) {
            if (start == -1L) start = maxOf(tail - 2 * WINDOW - minSpeechSamples, head)
        } else {
            if (start != -1L && tail - head > 0) pop(tail - minSilenceSamples - head)
            if (start == -1L) {
                val end = tail - 2 * WINDOW - minSpeechSamples
                val m = maxOf(0L, end - head)
                if (m > 0) pop(m)
            }
            start = -1L
        }
    }

    /** CircularBuffer::Pop: bỏ qua nếu n âm hoặc lớn hơn số mẫu đang giữ. */
    private fun pop(n: Long) {
        if (n < 0 || n > tail - head) return
        head += n
    }

    /** = SileroVadModel::IsSpeech (sherpa-onnx 2.0.3), neg_threshold mặc định = max(threshold − 0,15, 0,01). */
    private fun isSpeechWindow(samples: FloatArray): Boolean {
        val prob = run(samples)
        currentSample += WINDOW
        if (prob > threshold && tempEnd != 0L) tempEnd = 0
        if (prob > threshold && tempStart == 0L) {
            tempStart = currentSample
            return false
        }
        if (prob > threshold && tempStart != 0L && !triggered) {
            if (currentSample - tempStart < minSpeechSamples) return false
            triggered = true
            return true
        }
        if (prob < threshold && !triggered) {
            tempStart = 0
            tempEnd = 0
            return false
        }
        val neg = maxOf(threshold - 0.15f, 0.01f)
        if (prob > neg && triggered) return true
        if (prob > threshold && !triggered) {
            triggered = true
            return true
        }
        if (prob < threshold && triggered) {
            if (tempEnd == 0L) tempEnd = currentSample
            if (currentSample - tempEnd < minSilenceSamples) return true
            tempStart = 0
            tempEnd = 0
            triggered = false
            return false
        }
        return false
    }

    private fun run(samples: FloatArray): Float {
        val shape = longArrayOf(2, 1, 64)
        OnnxTensor.createTensor(env, FloatBuffer.wrap(samples), longArrayOf(1, WINDOW.toLong())).use { x ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(h), shape).use { hIn ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(c), shape).use { cIn ->
                    session.run(mapOf("x" to x, "h" to hIn, "c" to cIn)).use { out ->
                        val prob = (out.get("prob").get() as OnnxTensor).floatBuffer.get(0)
                        h = FloatArray(STATE).also { (out.get("new_h").get() as OnnxTensor).floatBuffer.get(it) }
                        c = FloatArray(STATE).also { (out.get("new_c").get() as OnnxTensor).floatBuffer.get(it) }
                        return prob
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "SpeechDetector"
        private const val MODEL = "vad/silero_vad.onnx"
        private const val RATE = 16_000
        private const val WINDOW = 512
        private const val STATE = 2 * 64
        /** 0,4 thay vì 0,5: giữ được giọng người nói ở xa (chế độ Nghe); ồn vẫn bị loại khi thử. */
        private const val THRESHOLD = 0.4f
        private const val MIN_SILENCE_S = 0.3f
        private const val MIN_SPEECH_S = 0.25f
        /** Nói liền quá 30 s: sherpa nâng ngưỡng lên 0,9 và hạ im lặng tối thiểu xuống 0,1 s để buộc cắt đoạn. */
        private const val MAX_UTTERANCE_SAMPLES = RATE * 30L
        private const val LONG_THRESHOLD = 0.9f
        private const val LONG_MIN_SILENCE_S = 0.1f

        /** null nếu không nạp được mô hình (khi đó dùng VAD theo âm lượng). */
        fun create(context: Context): SpeechDetector? = try {
            SpeechDetector(context.applicationContext.assets.open(MODEL).use { it.readBytes() })
        } catch (t: Throwable) {
            Log.e(TAG, "load failed", t)
            null
        }

        /** Cho test trên JVM: nạp từ thư mục assets của mã nguồn. */
        internal fun fromAssets(dir: File) = SpeechDetector(File(dir, MODEL).readBytes())
    }
}
