@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.etranslator.ios

import app.etranslator.audio.SileroVad
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.stringWithContentsOfFile
import platform.posix.getenv
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.toKString

/**
 * Ba mô hình trên máy của iPhone (ONNX Runtime 1.28.0 qua API C) phải cho cùng kết quả với Android/Python, trên CÙNG số
 * liệu tham chiếu của test Android (app/src/test/resources). Chạy trên Simulator: `./gradlew :ios:iosSimulatorArm64Test`
 * (Simulator dùng bản arm64 của ONNX Runtime như iPhone, nên số học giống máy thật hơn là chạy trên Mac).
 */
class ModelsTest {
    private val repo = getenv("EXPANDA_REPO")?.toKString() ?: error("thiếu EXPANDA_REPO (chạy bằng Gradle)")
    private val assets = "$repo/app/src/main/assets"

    private fun text(name: String): String =
        NSString.stringWithContentsOfFile("$repo/app/src/test/resources/$name", NSUTF8StringEncoding, null)!!

    private fun bytes(name: String): ByteArray {
        val d = NSData.dataWithContentsOfFile("$repo/app/src/test/resources/$name")!!
        return d.bytes!!.readBytes(d.length.toInt())
    }

    private fun lines(name: String) = text(name).lines().filter { it.isNotBlank() && !it.startsWith("#") }

    /** Như WhisperFbankTest.testSignal của Android. */
    private fun testSignal(n: Int): FloatArray {
        var st = 12345L
        return FloatArray(n) { i ->
            st = (st * 1103515245L + 12345L) % (1L shl 31)
            val noise = st / (1L shl 31).toDouble() - 0.5
            val t = i / 16000.0
            (0.3 * sin(2 * PI * 440 * t) + 0.2 * sin(2 * PI * (300 + 1500 * t) * t + 0.5) + 0.05 * noise).toFloat()
        }
    }

    private fun pcm(x: FloatArray): List<ByteArray> = x.toList().chunked(1600).map { part ->
        ByteArray(part.size * 2).also { b ->
            part.forEachIndexed { i, v ->
                val s = (v * 32767f).roundToInt().coerceIn(-32768, 32767)
                b[2 * i] = s.toByte()
                b[2 * i + 1] = (s shr 8).toByte()
            }
        }
    }

    @Test fun whisperLogitsMatchPython() {
        val want = lines("whisper_lid_expected.txt").associate { l -> l.split(" ").let { it[0] to it[1].toFloat() } }
        val lid = WhisperLidIos.fromDir(assets)
        val got = lid.scores(pcm(testSignal(48_000)))
        assertEquals(want.keys, got.keys)
        // Như WhisperLidTest: int8 rất nhạy, ngưỡng của cổng (1–3) lớn hơn nhiều.
        val worst = want.maxOf { (k, v) -> abs(got.getValue(k) - v) }
        println("whisper: sai lệch logit lớn nhất $worst")
        assertTrue(worst < 0.5f, "sai lệch logit lớn nhất $worst")
        assertEquals(want.keys.take(3), got.entries.sortedByDescending { it.value }.take(3).map { it.key })
    }

    @Test fun ecapaLogProbsMatchPython() {
        val pcm = bytes("vad_test.wav").let { it.copyOfRange(44, it.size) }
        val windows = LinkedHashMap<Pair<Int, Int>, MutableList<Pair<String, Float>>>()
        var cur: MutableList<Pair<String, Float>>? = null
        for (l in lines("ecapa_lid_expected.txt")) {
            val p = l.split(" ")
            if (p[0] == "window") cur = ArrayList<Pair<String, Float>>().also { windows[p[1].toInt() to p[2].toInt()] = it }
            else cur!! += p[0] to p[1].toFloat()
        }
        val lid = EcapaLidIos.fromDir(assets)
        assertEquals(4, windows.size)
        for ((w, want) in windows) {
            val (start, ms) = w
            val b = pcm.copyOfRange(start * 32, (start + ms) * 32)
            val chunks = (0 until b.size / 3200).map { b.copyOfRange(it * 3200, (it + 1) * 3200) }
            val got = lid.scores(chunks)
            assertEquals(want.map { it.first }.toSet(), got.keys)
            val worst = want.maxOf { (k, v) -> abs(got.getValue(k) - v) }
            println("ecapa $w: sai lệch lớn nhất $worst")
            assertTrue(worst < 0.01f, "cửa sổ $w: sai lệch log-xác suất lớn nhất $worst")
            assertEquals(want.take(3).map { it.first }, got.entries.sortedByDescending { it.value }.take(3).map { it.key })
        }
    }

    private fun vadDecisions(audio: ByteArray): String {
        val vad = SileroVad(SileroNetIos.fromDir(assets))
        return (0 until audio.size / 3200).joinToString("") { i ->
            if (vad.isSpeech(audio.copyOfRange(i * 3200, (i + 1) * 3200))) "1" else "0"
        }
    }

    /** Như SpeechDetectorTest: từng khối 100 ms phải quyết định giống sherpa-onnx 2.0.3. */
    @Test fun sileroMatchesSherpa() {
        val expected = lines("vad_expected.txt").associate { l -> l.split(" ").let { it[0] to it.drop(1) } }
        val pcm = bytes("vad_test.wav").let { it.copyOfRange(44, it.size) }
        assertEquals(expected.getValue("clip")[0], vadDecisions(pcm))
        val (s0, s1, rep, want) = expected.getValue("long")
        val part = pcm.copyOfRange(s0.toInt() * 2, s1.toInt() * 2)
        val audio = ByteArray(part.size * rep.toInt()).also { a -> repeat(rep.toInt()) { part.copyInto(a, it * part.size) } }
        assertEquals(want, vadDecisions(audio))
    }
}
