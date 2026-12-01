package app.etranslator.lang

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/**
 * Kiểm tra máy trạng thái của cổng ngôn ngữ với bộ phân loại giả:
 * byte đầu của mỗi khối 100 ms mã hóa ngôn ngữ thật của khối đó, bộ phân loại trả ngôn ngữ chiếm đa số.
 */
class LanguageGateTest {
    private val sent = Collections.synchronizedList(ArrayList<ByteArray>())
    private val pauses = Collections.synchronizedList(ArrayList<Int>())
    private var droppedMs = 0
    private val calls = Collections.synchronizedList(ArrayList<Int>())
    /** Ghi đè kết quả phân loại (vd. mô hình nhầm "vi" thành "th"). */
    private var rename: (String) -> String = { it }

    private val classifier = LangClassifier { pcm ->
        calls += pcm.size
        rename(pcm.groupingBy { LANGS[it[0].toInt()] }.eachCount().maxBy { it.value }.key)
    }

    private val gate = LanguageGate(
        lid = { classifier },
        blocked = { spokenCodesOf("vi") }, // chế độ Nghe: dịch sang tiếng Việt
        expected = { spokenCodesOf("zh") }, // người đối diện nói tiếng Trung
        out = { sent += it },
        outPause = { pauses += it },
        onVerdict = { _, _ -> },
        onDropped = { droppedMs += it },
    ).also { it.start() }

    @After fun tearDown() = gate.stop()

    private fun speak(lang: String, ms: Int) = repeat(ms / 100) { gate.chunk(byteArrayOf(LANGS.indexOf(lang).toByte(), 0)) }

    private fun sentOf(lang: String) = sent.count { LANGS[it[0].toInt()] == lang }

    private fun idle() = assertTrue(gate.awaitIdle())

    @Test fun chineseSegmentPassesCompletely() {
        speak("zh", 3000); gate.pause(3000); idle()
        assertEquals(30, sentOf("zh"))
        assertEquals(listOf(3000), pauses)
        assertEquals(10, calls.first()) // đã cho qua sau 1 s, không chờ đủ 2 s
    }

    @Test fun vietnameseSegmentIsNeverSent() {
        speak("vi", 3000); gate.pause(3000); idle()
        assertEquals(0, sent.size)
        assertEquals(listOf(0), pauses) // không có gì gửi -> không chốt câu
        assertEquals(3000, droppedMs)
    }

    @Test fun veryShortSegmentPassesEvenIfVietnamese() {
        speak("vi", 400); gate.pause(400); idle()
        assertEquals(4, sent.size)
        assertTrue(calls.isEmpty())
    }

    @Test fun shortVietnameseSegmentIsClassifiedAtPause() {
        speak("vi", 800); gate.pause(800); idle()
        assertEquals(0, sent.size)
        assertEquals(800, droppedMs)
    }

    @Test fun misdetectedAsThaiStillBlocked() {
        rename = { if (it == "vi") "th" else it }
        speak("vi", 2500); gate.pause(2500); idle()
        assertEquals(0, sent.size)
    }

    @Test fun ambiguousFirstSecondWaitsForTwoSeconds() {
        // 1 s đầu tiếng Việt (vd. "anh ơi"), sau đó tiếng Trung: lúc 2 s đa số chưa rõ -> chờ, rồi quyết định.
        speak("vi", 900); speak("zh", 1100); speak("zh", 1000); gate.pause(3000); idle()
        assertEquals(listOf(10, 20), calls.take(2))
        assertEquals(21, sentOf("zh"))
    }

    @Test fun continuousStreamSwitchesBothWays() {
        // Không có khoảng lặng giữa các người nói (tắt VAD hoặc đông người).
        speak("zh", 3000); speak("vi", 4000); speak("zh", 3000); idle()
        // Đang gửi thì kiểm tra lại mỗi 1 s trên cửa sổ 2 s: tiếng Việt lọt tối đa ~2 s.
        assertTrue("lọt ${sentOf("vi")} khối tiếng Việt", sentOf("vi") <= 20)
        assertTrue("chặn $droppedMs ms", droppedMs >= 2000)
        // Quay lại tiếng Trung: mở lại và gửi bù phần vừa chặn -> không mất khối tiếng Trung nào.
        assertEquals(60, sentOf("zh"))
        assertEquals("không gửi trùng", sent.size, sent.map { System.identityHashCode(it) }.toSet().size)
    }

    @Test fun falseBlockInChineseLosesNothing() {
        // Mô hình nhầm 1 lần tiếng Trung thành tiếng Việt (lần kiểm tra thứ 2): chỉ trễ, không mất.
        var n = 0
        rename = { if (it == "zh" && ++n == 2) "vi" else it }
        speak("zh", 5000); gate.pause(5000); idle()
        assertEquals(50, sentOf("zh"))
        assertEquals(0, droppedMs)
    }

    @Test fun unexpectedLanguageWaitsFullWindowBeforePassing() {
        // Whisper hay đoán "en" cho tiếng ồn: không cho qua sớm ở 1 s, chờ đủ 2 s.
        speak("en", 3000); gate.pause(3000); idle()
        assertEquals(listOf(10, 20), calls.take(2))
        assertEquals(30, sent.size)
    }

    @Test fun resetDropsUndecidedAudio() {
        speak("zh", 500); gate.reset(); speak("zh", 1000); idle()
        assertEquals(10, sent.size)
    }

    private companion object {
        val LANGS = listOf("zh", "vi", "en")
    }
}
