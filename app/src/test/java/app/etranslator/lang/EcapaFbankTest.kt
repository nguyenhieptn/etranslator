package app.etranslator.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Đối chiếu đặc trưng log-mel 60 kênh với SpeechBrain `Fbank(n_mels=60)` (ecapa_fbank_expected.txt, tools/export_ecapa.py). */
class EcapaFbankTest {
    @Test fun matchesSpeechBrain() {
        val lines = javaClass.classLoader!!.getResource("ecapa_fbank_expected.txt")!!.readText().lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
        val frames = lines.first().removePrefix("frames ").trim().toInt()
        val x = testSignal(24_000)
        val (feats, t) = EcapaFbank.features(x)
        assertEquals(frames, t)
        var worst = 0f
        for (l in lines.drop(1)) {
            val p = l.trim().split(" ")
            val i = p[0].toInt()
            for (m in 0 until EcapaFbank.N_MELS) worst = maxOf(worst, abs(feats[i * EcapaFbank.N_MELS + m] - p[m + 1].toFloat()))
        }
        // Đơn vị dB; gồm cả các khung ở hai mép (đệm 0 của STFT căn giữa). Đo 12/2026: 5e-4 dB.
        assertTrue("sai lệch lớn nhất $worst dB", worst < 0.01f)
    }

    @Test fun silenceIsClampedNotInfinite() {
        val (feats, t) = EcapaFbank.features(FloatArray(8000))
        assertEquals(51, t)
        assertTrue(feats.all { it == -100f })
    }
}
