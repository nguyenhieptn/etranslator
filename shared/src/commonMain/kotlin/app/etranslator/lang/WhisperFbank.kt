package app.etranslator.lang

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Đầu vào log-mel cho encoder Whisper, tính GIỐNG sherpa-onnx (kaldi-native-fbank `WhisperFeature` + chuẩn hóa của
 * `OfflineWhisperModel`), để điểm số trên máy khớp với số đo trên máy tính (xem lang/CLAUDE.md):
 * - khung 25 ms, bước 10 ms, đặt kiểu Kaldi `snip_edges=false`: có (N + 80) / 160 khung, khung i bắt đầu ở
 *   mẫu i·160 − 120, ngoài mép lấy đối xứng (−i−1, 2N−1−i);
 * - cửa sổ Hann tuần hoàn, phổ công suất của DFT 400 điểm (201 bin), 80 bộ lọc mel Slaney (như librosa/Whisper);
 * - log10(max(x, 1e-10)), kẹp dưới ở (max − 8), rồi (x + 4) / 4; phần đệm phía sau = 0.
 * Đối chiếu bằng WhisperFbankTest (số liệu sinh từ kaldi-native-fbank).
 */
object WhisperFbank {
    const val RATE = 16_000
    const val N_MELS = 80
    /** Số khung tối đa encoder nhận (30 s). */
    const val MAX_FRAMES = 3_000
    private const val N_FFT = 400
    private const val HOP = 160
    private const val BINS = N_FFT / 2 + 1

    private val window = FloatArray(N_FFT) { (0.5 - 0.5 * cos(2 * PI * it / N_FFT)).toFloat() }
    private val melBank = MelBank()

    fun frameCount(samples: Int) = (samples + HOP / 2) / HOP

    /**
     * Đầu vào encoder [1, 80, T] (theo hàng: mel × T) cho [x] (mẫu 16 kHz trong [-1, 1]),
     * T = số khung + [pad] khung 0 ở cuối (≤ [MAX_FRAMES]). sherpa-onnx đệm 1000 khung; 300 cho kết quả như nhau mà nhanh gấp ~2.
     */
    fun encoderInput(x: FloatArray, pad: Int): Pair<FloatArray, Int> {
        val n = min(frameCount(x.size), MAX_FRAMES)
        val t = min(n + pad, MAX_FRAMES)
        val out = FloatArray(N_MELS * t)
        val frame = FloatArray(N_FFT)
        val power = FloatArray(BINS)
        val fft = PowerSpectrum()
        var top = Float.NEGATIVE_INFINITY
        for (i in 0 until n) {
            val start = i * HOP + HOP / 2 - N_FFT / 2 // = i·160 − 120 (Kaldi, snip_edges=false)
            for (j in 0 until N_FFT) {
                var s = start + j
                if (s < 0) s = -s - 1
                if (s >= x.size) s = 2 * x.size - 1 - s
                frame[j] = x[s.coerceIn(0, x.size - 1)] * window[j]
            }
            fft.compute(frame, power)
            for (m in 0 until N_MELS) {
                val v = log10(max(melBank.apply(m, power), 1e-10f))
                out[m * t + i] = v
                if (v > top) top = v
            }
        }
        val floor = top - 8f
        for (m in 0 until N_MELS) {
            for (i in 0 until n) {
                val k = m * t + i
                out[k] = (max(out[k], floor) + 4f) / 4f
            }
        }
        return out to t
    }

    /** 80 bộ lọc mel Slaney trên 201 bin (librosa.filters.mel(sr=16000, n_fft=400, n_mels=80), mặc định của Whisper). */
    private class MelBank {
        private val first = IntArray(N_MELS)
        private val weights = arrayOfNulls<FloatArray>(N_MELS)

        init {
            fun hzToMel(f: Double) = if (f >= 1000) 15 + ln(f / 1000) / (ln(6.4) / 27) else f / (200.0 / 3)
            fun melToHz(m: Double) = if (m >= 15) 1000 * exp((ln(6.4) / 27) * (m - 15)) else m * (200.0 / 3)
            val fft = DoubleArray(BINS) { it * (RATE / 2.0) / (BINS - 1) }
            val lo = hzToMel(0.0)
            val hi = hzToMel(RATE / 2.0)
            val pts = DoubleArray(N_MELS + 2) { melToHz(lo + (hi - lo) * it / (N_MELS + 1)) }
            for (m in 0 until N_MELS) {
                val w = DoubleArray(BINS) { k ->
                    val down = (fft[k] - pts[m]) / (pts[m + 1] - pts[m])
                    val up = (pts[m + 2] - fft[k]) / (pts[m + 2] - pts[m + 1])
                    max(0.0, min(down, up)) * 2.0 / (pts[m + 2] - pts[m])
                }
                val a = w.indexOfFirst { it > 0 }.coerceAtLeast(0)
                val b = w.indexOfLast { it > 0 }.coerceAtLeast(a)
                first[m] = a
                weights[m] = FloatArray(b - a + 1) { w[a + it].toFloat() }
            }
        }

        fun apply(m: Int, power: FloatArray): Float {
            val w = weights[m]!!
            val a = first[m]
            var s = 0f
            for (k in w.indices) s += w[k] * power[a + k]
            return s
        }
    }

    /**
     * Phổ công suất |X[k]|², k = 0..200, của DFT 400 điểm: Cooley–Tukey 400 = 16 × 25
     * (n = 25·n1 + n2, k = k1 + 16·k2), nhanh hơn DFT trực tiếp ~4 lần. [x]: 400 mẫu đã nhân cửa sổ (EcapaFbank cũng dùng).
     * Không thread-safe (dùng bộ đệm riêng).
     */
    internal class PowerSpectrum {
        private val aRe = FloatArray(N2 * N1)
        private val aIm = FloatArray(N2 * N1)

        fun compute(x: FloatArray, out: FloatArray) {
            // Bước 1: DFT 16 điểm theo n1 cho từng n2, nhân hệ số xoay W400^(n2·k1).
            for (n2 in 0 until N2) {
                for (k1 in 0 until N1) {
                    var re = 0f
                    var im = 0f
                    for (n1 in 0 until N1) {
                        val v = x[N2 * n1 + n2]
                        val t = (n1 * k1) % N1
                        re += v * C16[t]
                        im -= v * S16[t]
                    }
                    val tw = n2 * k1 // < 400
                    val c = C400[tw]
                    val s = S400[tw]
                    aRe[n2 * N1 + k1] = re * c + im * s
                    aIm[n2 * N1 + k1] = im * c - re * s
                }
            }
            // Bước 2: DFT 25 điểm theo n2, chỉ lấy các k ≤ 200.
            for (k in 0 until BINS) {
                val k1 = k % N1
                val k2 = k / N1
                var re = 0f
                var im = 0f
                for (n2 in 0 until N2) {
                    val t = (n2 * k2) % N2
                    val c = C25[t]
                    val s = S25[t]
                    val ar = aRe[n2 * N1 + k1]
                    val ai = aIm[n2 * N1 + k1]
                    re += ar * c + ai * s
                    im += ai * c - ar * s
                }
                out[k] = re * re + im * im
            }
        }

        companion object {
            const val N1 = 16
            const val N2 = 25
            val C16 = FloatArray(N1) { cos(2 * PI * it / N1).toFloat() }
            val S16 = FloatArray(N1) { sin(2 * PI * it / N1).toFloat() }
            val C25 = FloatArray(N2) { cos(2 * PI * it / N2).toFloat() }
            val S25 = FloatArray(N2) { sin(2 * PI * it / N2).toFloat() }
            val C400 = FloatArray(N_FFT) { cos(2 * PI * it / N_FFT).toFloat() }
            val S400 = FloatArray(N_FFT) { sin(2 * PI * it / N_FFT).toFloat() }
        }
    }
}
