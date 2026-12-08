package app.etranslator.audio

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * SpeechDetector (Silero v4 qua ONNX Runtime Java) phải quyết định GIỐNG VAD của sherpa-onnx 2.0.3 mà app dùng trước đây:
 * so isSpeech sau từng khối 100 ms với kết quả của sherpa-onnx (vad_expected.txt).
 */
class SpeechDetectorTest {
    private val expected: Map<String, List<String>> by lazy {
        javaClass.classLoader!!.getResource("vad_expected.txt")!!.readText().lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { l -> l.split(" ").let { it[0] to it.drop(1) } }
    }

    private val pcm: ByteArray by lazy {
        javaClass.classLoader!!.getResource("vad_test.wav")!!.readBytes().let { it.copyOfRange(44, it.size) }
    }

    private fun decisions(audio: ByteArray): String {
        val vad = SpeechDetector.fromAssets(File("src/main/assets"))
        try {
            return (0 until audio.size / CHUNK).joinToString("") { i ->
                if (vad.isSpeech(audio.copyOfRange(i * CHUNK, (i + 1) * CHUNK))) "1" else "0"
            }
        } finally {
            vad.release()
        }
    }

    @Test fun matchesSherpaOnSpeechAndSilence() {
        assertEquals(expected.getValue("clip")[0], decisions(pcm))
    }

    @Test fun matchesSherpaOnContinuousSpeechOverThirtySeconds() {
        val (s0, s1, rep, want) = expected.getValue("long")
        val part = pcm.copyOfRange(s0.toInt() * 2, s1.toInt() * 2)
        val audio = ByteArray(part.size * rep.toInt()).also { a -> repeat(rep.toInt()) { part.copyInto(a, it * part.size) } }
        assertEquals(want, decisions(audio))
    }

    private companion object {
        const val CHUNK = 3200 // 100 ms PCM16 16 kHz
    }
}
