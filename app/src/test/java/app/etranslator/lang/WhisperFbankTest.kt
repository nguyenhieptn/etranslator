package app.etranslator.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Đối chiếu đặc trưng log-mel với kaldi-native-fbank + chuẩn hóa của sherpa-onnx (whisper_fbank_expected.txt). */
class WhisperFbankTest {
    private val expected: Pair<Int, Map<Int, FloatArray>> by lazy {
        val lines = javaClass.classLoader!!.getResource("whisper_fbank_expected.txt")!!.readText().lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
        val frames = lines.first().removePrefix("frames ").trim().toInt()
        frames to lines.drop(1).associate { l ->
            val p = l.trim().split(" ")
            p[0].toInt() to FloatArray(p.size - 1) { p[it + 1].toFloat() }
        }
    }

    @Test fun matchesKaldiNativeFbank() {
        val (frames, rows) = expected
        val x = testSignal(24_000)
        assertEquals(frames, WhisperFbank.frameCount(x.size))
        val (mel, t) = WhisperFbank.encoderInput(x, pad = 0)
        assertEquals(frames, t)
        var worst = 0f
        for ((i, want) in rows) {
            for (m in 0 until WhisperFbank.N_MELS) worst = maxOf(worst, abs(mel[m * t + i] - want[m]))
        }
        // Khung giữa và cả các khung ở hai mép (đối xứng kiểu Kaldi) phải khớp tới sai số float.
        assertTrue("sai lệch lớn nhất $worst", worst < 1e-3f)
    }

    @Test fun paddingIsZeroAndCapped() {
        val x = testSignal(16_000)
        val (mel, t) = WhisperFbank.encoderInput(x, pad = 300)
        assertEquals(100 + 300, t)
        for (m in 0 until WhisperFbank.N_MELS) for (i in 100 until t) assertEquals(0f, mel[m * t + i])
        val (_, t2) = WhisperFbank.encoderInput(testSignal(16_000 * 29), pad = 300)
        assertEquals(WhisperFbank.MAX_FRAMES, t2)
    }
}

/** Tín hiệu thử tái tạo được ở Python (script sinh số liệu): hai sóng sin + nhiễu LCG 31 bit, mẫu 16 kHz trong [-1, 1]. */
internal fun testSignal(n: Int): FloatArray {
    var st = 12345L
    return FloatArray(n) { i ->
        st = (st * 1103515245L + 12345L) % (1L shl 31)
        val noise = st / (1L shl 31).toDouble() - 0.5
        val t = i / 16000.0
        (0.3 * sin(2 * PI * 440 * t) + 0.2 * sin(2 * PI * (300 + 1500 * t) * t + 0.5) + 0.05 * noise).toFloat()
    }
}
