package app.etranslator.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * Chạy ECAPA thật (assets/lid/ecapa.fp16.onnx) bằng ONNX Runtime trên JVM với đặc trưng của [EcapaFbank], so với Python
 * (đặc trưng SpeechBrain + onnxruntime 1.28.0; ecapa_lid_expected.txt) trên các cửa sổ của vad_test.wav (giọng đọc máy).
 */
class EcapaLidTest {
    @Test fun logProbsMatchPython() {
        val wav = javaClass.classLoader!!.getResource("vad_test.wav")!!.readBytes()
        val pcm = wav.copyOfRange(44, wav.size)
        val windows = LinkedHashMap<Pair<Int, Int>, MutableList<Pair<String, Float>>>()
        var cur: MutableList<Pair<String, Float>>? = null
        for (l in javaClass.classLoader!!.getResource("ecapa_lid_expected.txt")!!.readText().lines()) {
            if (l.isBlank() || l.startsWith("#")) continue
            val p = l.split(" ")
            if (p[0] == "window") cur = ArrayList<Pair<String, Float>>().also { windows[p[1].toInt() to p[2].toInt()] = it }
            else cur!! += p[0] to p[1].toFloat()
        }
        val lid = EcapaLid.fromDir(File("src/main/assets/lid"))
        assertEquals(4, windows.size)
        for ((w, want) in windows) {
            val (start, ms) = w
            val bytes = pcm.copyOfRange(start * 32, (start + ms) * 32)
            val chunks = (0 until bytes.size / 3200).map { bytes.copyOfRange(it * 3200, (it + 1) * 3200) }
            val got = lid.scores(chunks)
            assertEquals(want.map { it.first }.toSet(), got.keys)
            val worst = want.maxOf { (k, v) -> abs(got.getValue(k) - v) }
            // Đo 12/2026: ≤3e-5 (mô hình fp32 không nhạy như Whisper int8).
            assertTrue("cửa sổ $w: sai lệch log-xác suất lớn nhất $worst", worst < 0.01f)
            assertEquals("cửa sổ $w", want.take(3).map { it.first }, got.entries.sortedByDescending { it.value }.take(3).map { it.key })
        }
    }
}
