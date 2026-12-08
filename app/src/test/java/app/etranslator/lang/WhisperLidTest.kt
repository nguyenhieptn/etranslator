package app.etranslator.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Chạy Whisper tiny thật (assets/lid) bằng ONNX Runtime trên JVM và so logit với Python
 * (onnxruntime 1.28.0 + kaldi-native-fbank, whisper_lid_expected.txt, xếp theo logit giảm dần):
 * kiểm cách gọi encoder/decoder và token ngôn ngữ. Đặc trưng được kiểm chặt riêng ở WhisperFbankTest.
 */
class WhisperLidTest {
    private fun pcm(x: FloatArray): List<ByteArray> = x.toList().chunked(1600).map { part ->
        ByteArray(part.size * 2).also { b ->
            part.forEachIndexed { i, v ->
                val s = (v * 32767f).roundToInt().coerceIn(-32768, 32767)
                b[2 * i] = s.toByte()
                b[2 * i + 1] = (s shr 8).toByte()
            }
        }
    }

    @Test fun logitsMatchPython() {
        val want = javaClass.classLoader!!.getResource("whisper_lid_expected.txt")!!.readText().lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { l -> l.split(" ").let { it[0] to it[1].toFloat() } }
        val got = WhisperLid.fromDir(File("src/main/assets/lid")).scores(pcm(testSignal(48_000)))
        assertEquals(want.keys, got.keys)
        // Mô hình int8 lượng tử hóa động rất nhạy: nhiễu 1e-5 ở đầu vào mel làm logit đổi tới ~0,26, mà đặc trưng
        // float của WhisperFbank lệch kaldi-native-fbank ~1e-6 (tối đa 2e-4). Đo 12/2026: cùng một mel thì Kotlin và
        // Python (cùng onnxruntime 1.28.0) ra logit khớp tới 1e-6. Ngưỡng của cổng (1–3 sau cộng dồn) lớn hơn nhiều.
        val worst = want.maxOf { (k, v) -> abs(got.getValue(k) - v) }
        assertTrue("sai lệch logit lớn nhất $worst", worst < 0.5f)
        assertEquals(want.keys.take(3), got.entries.sortedByDescending { it.value }.take(3).map { it.key })
    }
}
