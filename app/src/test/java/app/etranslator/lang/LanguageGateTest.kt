package app.etranslator.lang

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/**
 * Kiểm tra máy trạng thái của cổng ngôn ngữ với hai bộ chấm giả thay cho Whisper và ECAPA (cùng biên, trọng số như app):
 * byte đầu của mỗi khối 100 ms mã hóa ngôn ngữ thật của khối đó, điểm mỗi ngôn ngữ = 6 × tỉ lệ khối của ngôn ngữ đó
 * trong cửa sổ. Chiều Nghe (chặn vi, nguồn zh, lệch 3): cửa sổ toàn tiếng Việt x = 6 + 6 − 3 = +9, toàn tiếng Trung
 * x = −6 − 6 − 3 = −15 (điểm thật, trung vị: +8 và −9).
 */
class LanguageGateTest {
    private val sent = Collections.synchronizedList(ArrayList<ByteArray>())
    private val pauses = Collections.synchronizedList(ArrayList<Int>())
    private var droppedMs = 0
    /** Số khối của mỗi lần chấm (ghi ở mô hình thứ nhất). */
    private val calls = Collections.synchronizedList(ArrayList<Int>())
    /** Ghi đè kết quả chấm: (lần chấm thứ mấy, tên mô hình, điểm) -> điểm (vd. mô hình nhầm một lần). */
    private var tamper: (Int, String, Map<String, Float>) -> Map<String, Float> = { _, _, lg -> lg }

    private fun fake(name: String) = LangScorer { pcm ->
        if (name == "whisper") calls += pcm.size
        val counts = pcm.groupingBy { LANGS[it[0].toInt()] }.eachCount()
        tamper(calls.size, name, LANGS.associateWith { 6f * (counts[it] ?: 0) / pcm.size })
    }

    private val voters = LanguageGate.voters(fake("whisper"), fake("ecapa"))

    /** Chế độ Nghe mặc định: người đối diện nói tiếng Trung, dịch sang tiếng Việt -> chặn tiếng Việt. */
    private var target = "vi"
    private var src = "zh"

    private val gate = LanguageGate(
        lid = { voters },
        blocked = { target },
        source = { src },
        out = { sent += it },
        outPause = { pauses += it },
        onVerdict = { _, _ -> },
        onDropped = { droppedMs += it },
    ).also { it.start() }

    @After fun tearDown() = gate.stop()

    private fun speak(lang: String, ms: Int, into: LanguageGate = gate) =
        repeat(ms / 100) { into.chunk(byteArrayOf(LANGS.indexOf(lang).toByte(), 0)) }

    private fun sentOf(lang: String) = sent.count { LANGS[it[0].toInt()] == lang }

    private fun idle() = assertTrue(gate.awaitIdle())

    @Test fun chineseSegmentPassesEarly() {
        speak("zh", 3000); gate.pause(3000); idle()
        assertEquals(30, sentOf("zh"))
        assertEquals(listOf(3000), pauses)
        assertEquals(10, calls.first()) // rõ là tiếng Trung sau 1 s -> cho qua, không chờ đủ 3 s
        assertEquals(1000, sentAfterFirstCheck())
    }

    @Test fun vietnameseSegmentIsNeverSent() {
        speak("vi", 3000); gate.pause(3000); idle()
        assertEquals(0, sent.size)
        assertEquals(listOf(0), pauses) // không có gì gửi -> không chốt câu
        assertEquals(3000, droppedMs)
        assertEquals(listOf(10, 20, 30), calls)
    }

    @Test fun veryShortSegmentPassesEvenIfVietnamese() {
        speak("vi", 400); gate.pause(400); idle()
        assertEquals(4, sent.size)
        assertTrue(calls.isEmpty())
    }

    @Test fun shortVietnameseSegmentIsScoredAtPause() {
        speak("vi", 800); gate.pause(800); idle()
        assertEquals(listOf(8), calls)
        assertEquals(0, sent.size)
        assertEquals(800, droppedMs)
    }

    @Test fun noiseOnlySegmentIsDropped() {
        // Whisper xếp "nn" (không phải tiếng người) cao nhất: không thêm bằng chứng; cả đoạn chỉ toàn ồn -> không gửi.
        speak("nn", 2500); gate.pause(2500); idle()
        assertEquals(0, sent.size)
    }

    @Test fun onlyWhisperDecidesNoise() {
        // Với ECAPA "nn" là tiếng Na Uy Nynorsk: ECAPA xếp "nn" cao nhất không làm cửa sổ bị coi là tiếng ồn
        // (nếu bị coi là ồn thì đoạn tiếng Trung này sẽ bị chặn vì "chỉ toàn ồn").
        tamper = { _, name, lg -> if (name == "ecapa") lg + ("nn" to 9f) else lg }
        speak("zh", 3000); gate.pause(3000); idle()
        assertEquals(30, sent.size)
    }

    @Test fun mixedStartPassesOnceSourceIsClear() {
        // 0,5 s tiếng Việt ("anh ơi") rồi tiếng Trung: lúc 1 s nửa nọ nửa kia, độ lệch của chiều Nghe nghiêng về cho qua
        // -> gửi cả đoạn ngay, không chờ đủ 3 s.
        speak("vi", 500); speak("zh", 2500); gate.pause(3000); idle()
        assertEquals(listOf(10, 20, 30), calls)
        assertEquals(25, sentOf("zh"))
        assertEquals(5, sentOf("vi"))
    }

    @Test fun thirdLanguagePasses() {
        // Tiếng Anh ở phiên Trung→Việt: vượt hẳn cả hai nên tính là "không phải tiếng Việt" -> cho qua ngay ở 1 s.
        speak("en", 3000); gate.pause(3000); idle()
        assertEquals(listOf(10, 20, 30), calls)
        assertEquals(30, sent.size)
    }

    @Test fun continuousStreamSwitchesBothWays() {
        // Không có khoảng lặng giữa các người nói (tắt VAD hoặc đông người).
        speak("zh", 3000); speak("vi", 4000); speak("zh", 3000); idle()
        // Bằng chứng tiếng Trung đã dồn tới mức kẹp −3: chặn khi cửa sổ 3 s toàn tiếng Việt -> 3 s tiếng Việt đã gửi.
        assertEquals(30, sentOf("vi"))
        // Quay lại tiếng Trung: 2 s sau mở lại và gửi bù 2 s -> không mất tiếng Trung; chỉ 1 s tiếng Việt cuối bị chặn.
        assertEquals(60, sentOf("zh"))
        assertEquals(1000, droppedMs)
        assertEquals("không gửi trùng", sent.size, sent.map { System.identityHashCode(it) }.toSet().size)
    }

    @Test fun falseBlockInChineseLosesNothing() {
        // Cả hai mô hình nhầm 1 lần tiếng Trung thành tiếng Việt (lần chấm thứ 2): chặn 1 s rồi mở lại, gửi bù -> chỉ trễ.
        tamper = { n, _, lg -> if (n == 2) lg + ("vi" to 6f) + ("zh" to 0f) else lg }
        speak("zh", 5000); gate.pause(5000); idle()
        assertEquals(50, sentOf("zh"))
        assertEquals(0, droppedMs)
    }

    @Test fun oneModelAloneCannotBlock() {
        // Chỉ ECAPA nhầm tiếng Trung thành tiếng Việt suốt đoạn: Whisper vẫn nói tiếng Trung -> tổng vẫn âm, gửi hết.
        tamper = { _, name, lg -> if (name == "ecapa") lg + ("vi" to 6f) + ("zh" to 0f) else lg }
        speak("zh", 3000); gate.pause(3000); idle()
        assertEquals(30, sent.size)
    }

    @Test fun eachDirectionHasItsOwnBias() {
        // Cùng mức nghiêng 60/40 về ngôn ngữ đích (x thô = +2,4): chiều Nghe (chặn vi, lệch 3) vẫn cho qua, vì tổng điểm
        // của giọng thật lệch hẳn về tiếng Việt (ECAPA nhận tiếng Việt rất chắc); chiều Nói (chặn zh, lệch 2) thì chặn.
        fun mixed(major: String, minor: String) =
            repeat(6) { speak(major, 300); speak(minor, 200) }
        mixed("vi", "zh"); gate.pause(3000); idle()
        assertEquals("Nghe: cho qua", 30, sent.size)

        sent.clear()
        target = "zh"; src = "vi"
        mixed("zh", "vi"); gate.pause(3000); idle()
        assertEquals("Nói: chặn", 0, sent.size)
    }

    @Test fun scoringFailurePasses() {
        tamper = { _, _, _ -> throw IllegalStateException("onnx") }
        speak("vi", 2000); gate.pause(2000); idle()
        assertEquals(20, sent.size) // thà gửi nhầm còn hơn bỏ nhầm
    }

    @Test fun eitherModelFailingPasses() {
        tamper = { _, name, lg -> if (name == "ecapa") throw IllegalStateException("onnx") else lg }
        speak("vi", 2000); gate.pause(2000); idle()
        assertEquals(20, sent.size)
    }

    @Test fun noModelsPassesEverything() {
        val bare = LanguageGate(
            lid = { emptyList() }, blocked = { "vi" }, source = { "zh" },
            out = { sent += it }, outPause = {}, onVerdict = { _, _ -> }, onDropped = {},
        ).also { it.start() }
        try {
            speak("vi", 2000, bare)
            assertTrue(bare.awaitIdle())
            assertEquals(20, sent.size)
        } finally {
            bare.stop()
        }
    }

    @Test fun resetDropsUndecidedAudio() {
        speak("zh", 500); gate.reset(); speak("zh", 1000); idle()
        assertEquals(10, sent.size)
    }

    @Test fun traceReportsEachSegment() {
        val events = Collections.synchronizedList(ArrayList<String>())
        val traced = LanguageGate(
            lid = { voters },
            blocked = { "vi" },
            source = { "zh" },
            out = {}, outPause = {}, onVerdict = { _, _ -> }, onDropped = {},
            trace = object : GateTrace {
                var chunks = 0
                override fun begin(blocked: String?, source: String?) { chunks = 0; events += "begin $blocked $source" }
                override fun chunk(pcm: ByteArray) { chunks++ }
                override fun check(
                    windowMs: Int, top: String?, score: Float?, evidence: Float, tookMs: Long, parts: Map<String, Float>,
                ) {
                    events += "check $windowMs $top $score $evidence $parts"
                }
                override fun verdict(pass: Boolean, lang: String?) { events += "verdict $pass $lang" }
                override fun end(reason: String, speechMs: Int, sentMs: Int) { events += "end $reason $chunks $sentMs" }
            },
        ).also { it.start() }
        try {
            speak("vi", 2500, traced)
            traced.pause(2500)
            speak("zh", 1500, traced)
            traced.reset()
            assertTrue(traced.awaitIdle())
            assertEquals(
                listOf(
                    "begin vi zh", "check 1000 vi 9.0 3.0 {whisper=6.0, ecapa=6.0}",
                    "check 2000 vi 9.0 3.0 {whisper=6.0, ecapa=6.0}", "check 2500 vi 9.0 3.0 {whisper=6.0, ecapa=6.0}",
                    "verdict false vi", "end pause 25 0",
                    "begin vi zh", "check 1000 zh -15.0 -3.0 {whisper=-6.0, ecapa=-6.0}", "verdict true zh",
                    "end reset 15 1500",
                ),
                events,
            )
        } finally {
            traced.stop()
        }
    }

    /** Lượng âm thanh đã gửi ngay sau lần chấm đầu (ms): đo độ trễ đầu đoạn. */
    private fun sentAfterFirstCheck(): Int {
        var sentMs = 0
        val probe = LanguageGate(
            lid = { voters }, blocked = { "vi" }, source = { "zh" },
            out = { sentMs += 100 }, outPause = {}, onVerdict = { _, _ -> }, onDropped = {},
        ).also { it.start() }
        try {
            speak("zh", 1000, probe)
            assertTrue(probe.awaitIdle())
            return sentMs
        } finally {
            probe.stop()
        }
    }

    private companion object {
        val LANGS = listOf("zh", "vi", "en", "nn")
    }
}
