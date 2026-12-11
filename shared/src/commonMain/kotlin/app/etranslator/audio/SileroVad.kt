package app.etranslator.audio

/**
 * Một lần chạy mô hình Silero VAD v4 trên [SileroVad.WINDOW] mẫu: trả về xác suất có giọng người và GHI ĐÈ trạng thái
 * LSTM [h], [c] (mỗi mảng [SileroVad.STATE] = [2, 1, 64]) bằng trạng thái mới. Android: ONNX Runtime Java; iOS: API C.
 */
fun interface SileroNet {
    fun prob(window: FloatArray, h: FloatArray, c: FloatArray): Float
}

/**
 * Phát hiện GIỌNG NGƯỜI bằng Silero VAD v4 (silero_vad.onnx, ~0,6 MB) thay cho đo âm lượng:
 * tiếng quạt, xe, gõ, ồn nền không bị coi là có người nói -> không gửi, không tốn token.
 * Mỗi phiên thu một instance (có trạng thái), dùng trên một luồng. Dùng chung Android + iOS; chỉ phần chạy mô hình
 * ([SileroNet]) là riêng từng nền tảng.
 *
 * Chép NGUYÊN logic `VoiceActivityDetector` + `SileroVadModel::IsSpeech` của sherpa-onnx 2.0.3 (bản app Android dùng
 * trước đây). Đối chiếu từng khối 100 ms với sherpa-onnx bằng SpeechDetectorTest (Android) và SileroTest (iOS).
 */
class SileroVad(private val net: SileroNet) {
    // Trạng thái LSTM của mô hình v4: h, c [2, 1, 64].
    private val h = FloatArray(STATE)
    private val c = FloatArray(STATE)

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
    private val window = FloatArray(WINDOW)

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
        for (i in 0 until k) {
            tail += WINDOW
            last.copyInto(window, 0, i * WINDOW, (i + 1) * WINDOW)
            speech = isSpeechWindow(window) || speech
        }
        val used = k * WINDOW
        last.copyInto(last, 0, used, lastSize)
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
        val prob = net.prob(samples, h, c)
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

    companion object {
        /** Đường dẫn mô hình trong assets (Android) / bundle (iOS). */
        const val MODEL = "vad/silero_vad.onnx"
        const val RATE = 16_000
        const val WINDOW = 512
        const val STATE = 2 * 64
        /** 0,4 thay vì 0,5: giữ được giọng người nói ở xa (chế độ Nghe); ồn vẫn bị loại khi thử. */
        private const val THRESHOLD = 0.4f
        private const val MIN_SILENCE_S = 0.3f
        private const val MIN_SPEECH_S = 0.25f
        /** Nói liền quá 30 s: sherpa nâng ngưỡng lên 0,9 và hạ im lặng tối thiểu xuống 0,1 s để buộc cắt đoạn. */
        private const val MAX_UTTERANCE_SAMPLES = RATE * 30L
        private const val LONG_THRESHOLD = 0.9f
        private const val LONG_MIN_SILENCE_S = 0.1f
    }
}
