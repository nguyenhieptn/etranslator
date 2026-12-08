package app.etranslator.lang

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Đầu vào [1, T, 60] của ECAPA (assets/lid/ecapa.fp16.onnx), tính GIỐNG `speechbrain.lobes.features.Fbank(n_mels=60)`
 * mà mô hình được huấn luyện cùng (bước trừ trung bình theo câu nằm sẵn trong file ONNX, xem tools/export_ecapa.py):
 * - STFT `center=True`, đệm 0 (pad_mode "constant") 200 mẫu mỗi đầu: có 1 + N/160 khung, khung i phủ mẫu i·160 − 200
 *   đến i·160 + 199; cửa sổ Hamming tuần hoàn 400 mẫu (torch.hamming_window), phổ công suất |X|² của 201 bin;
 * - 60 bộ lọc tam giác trên thang mel HTK (2595·log10(1 + f/700)) từ 0 đến 8 kHz; mỗi bộ lọc dùng cùng một bề rộng
 *   (khoảng mel bên dưới) cho cả hai sườn, đúng như SpeechBrain `_triangular_filters`;
 * - 10·log10(max(x, 1e-10)), rồi kẹp dưới ở (giá trị lớn nhất của cả đoạn − 80 dB).
 * Đối chiếu bằng EcapaFbankTest (số liệu sinh từ SpeechBrain).
 */
object EcapaFbank {
    const val N_MELS = 60
    private const val N_FFT = 400
    private const val HOP = 160
    private const val BINS = N_FFT / 2 + 1
    private const val TOP_DB = 80f

    private val window = FloatArray(N_FFT) { (0.54 - 0.46 * cos(2 * PI * it / N_FFT)).toFloat() }
    private val bank: Array<FloatArray>
    private val first = IntArray(N_MELS)

    init {
        fun toMel(hz: Double) = 2595 * log10(1 + hz / 700)
        fun toHz(mel: Double) = 700 * (10.0.pow(mel / 2595) - 1)
        val hi = toMel(8000.0)
        val hz = DoubleArray(N_MELS + 2) { toHz(hi * it / (N_MELS + 1)) }
        bank = Array(N_MELS) { m ->
            val center = hz[m + 1]
            val band = hz[m + 1] - hz[m]
            val w = DoubleArray(BINS) { k ->
                val slope = (k * 8000.0 / (BINS - 1) - center) / band
                max(0.0, min(1 + slope, 1 - slope))
            }
            val a = w.indexOfFirst { it > 0 }.coerceAtLeast(0)
            val b = w.indexOfLast { it > 0 }.coerceAtLeast(a)
            first[m] = a
            FloatArray(b - a + 1) { w[a + it].toFloat() }
        }
    }

    fun frameCount(samples: Int) = 1 + samples / HOP

    /** Đặc trưng theo hàng thời gian × mel ([T × 60]) cho [x] (mẫu 16 kHz trong [-1, 1]); T = [frameCount]. */
    fun features(x: FloatArray): Pair<FloatArray, Int> {
        val t = frameCount(x.size)
        val out = FloatArray(t * N_MELS)
        val frame = FloatArray(N_FFT)
        val power = FloatArray(BINS)
        val fft = WhisperFbank.PowerSpectrum()
        var top = Float.NEGATIVE_INFINITY
        for (i in 0 until t) {
            val start = i * HOP - N_FFT / 2
            for (j in 0 until N_FFT) {
                val s = start + j
                frame[j] = if (s in x.indices) x[s] * window[j] else 0f
            }
            fft.compute(frame, power)
            for (m in 0 until N_MELS) {
                val w = bank[m]
                val a = first[m]
                var e = 0f
                for (k in w.indices) e += w[k] * power[a + k]
                val db = 10f * log10(max(e, 1e-10f))
                out[i * N_MELS + m] = db
                if (db > top) top = db
            }
        }
        val floor = top - TOP_DB
        for (k in out.indices) if (out[k] < floor) out[k] = floor
        return out to t
    }
}
