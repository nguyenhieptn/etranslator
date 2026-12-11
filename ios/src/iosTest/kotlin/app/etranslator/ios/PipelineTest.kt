package app.etranslator.ios

import app.etranslator.audio.SileroVad
import app.etranslator.audio.SpeechSegmenter
import app.etranslator.lang.GateLogic
import app.etranslator.platform.Lock
import app.etranslator.platform.locked
import kotlin.concurrent.AtomicInt
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.toKString
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSData
import platform.Foundation.dataWithContentsOfFile
import platform.posix.getenv

/**
 * Cả chuỗi của Engine trên iPhone với mô hình thật: micro (vad_test.wav, giọng đọc tiếng Việt 1,3–4,4 s rồi tiếng Trung
 * 5,7–8,8 s) -> Silero ([SpeechSegmenter]) -> cổng ngôn ngữ trên luồng riêng ([LangGate], Whisper tiny + ECAPA) -> gửi.
 * Chế độ Nghe Trung→Việt: phần tiếng Việt phải bị chặn phần lớn, phần tiếng Trung phải được gửi phần lớn.
 */
@OptIn(ExperimentalForeignApi::class)
class PipelineTest {
    private val repo = getenv("EXPANDA_REPO")?.toKString() ?: error("thiếu EXPANDA_REPO (chạy bằng Gradle)")
    private val assets = "$repo/app/src/main/assets"

    @Test fun listenZhToViBlocksVietnameseAndSendsChinese() = runBlocking {
        val d = NSData.dataWithContentsOfFile("$repo/app/src/test/resources/vad_test.wav")!!
        val wav = d.bytes!!.readBytes(d.length.toInt())
        val pcm = wav.copyOfRange(44, wav.size)
        // Thêm 3 s im lặng để VAD kết thúc đoạn (hangover 2 s).
        val chunks = (0 until pcm.size / 3200).map { pcm.copyOfRange(it * 3200, (it + 1) * 3200) } + List(30) { ByteArray(3200) }
        val index = chunks.withIndex().associate { (i, c) -> c to i } // khối nào đã gửi (theo tham chiếu)
        val sent = ArrayList<Int>()
        val pauses = AtomicInt(0)
        val whisper = WhisperLidIos.fromDir(assets)
        val ecapa = EcapaLidIos.fromDir(assets)
        val gate = LangGate(
            lid = { GateLogic.voters(whisper, ecapa) },
            blocked = { "vi" }, source = { "zh" },
            out = { c -> lock.locked { sent += index.getValue(c) } }, // luồng của cổng
            outPause = { pauses.incrementAndGet() },
            onVerdict = { lang, dropped -> println("verdict $lang dropped=$dropped") },
            onDropped = {},
        )
        gate.start()
        val seg = SpeechSegmenter(
            2_000L, SileroVad(SileroNetIos.fromDir(assets))::isSpeech, clock = { fakeNow },
            onChunk = gate::chunk, onPause = gate::pause,
        )
        for (c in chunks) {
            fakeNow += 100
            seg.feed(c)
        }
        val t0 = monoMs()
        while (pauses.value == 0 && monoMs() - t0 < 30_000) delay(50)
        gate.stop()
        assertTrue(pauses.value > 0, "cổng không kết thúc đoạn")
        val got = lock.locked { sent.toSet() }
        val vi = (13 until 44).count { it in got } / 31.0
        val zh = (57 until 88).count { it in got } / 31.0
        println("gửi: tiếng Việt ${(vi * 100).toInt()}%, tiếng Trung ${(zh * 100).toInt()}%")
        assertTrue(vi < 0.5, "tiếng Việt bị gửi ${(vi * 100).toInt()}%")
        assertTrue(zh > 0.5, "tiếng Trung chỉ được gửi ${(zh * 100).toInt()}%")
    }

    /** Đồng hồ giả cho VAD: mỗi khối 100 ms, không phải chờ thời gian thật. */
    private var fakeNow = 1_000_000L
    private val lock = Lock()
}
