package app.etranslator.lang

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.IdentityHashMap

/**
 * Chạy lại cổng ngôn ngữ (mã thật + Whisper tiny và ECAPA qua ONNX Runtime) trên bản ghi gỡ lỗi kéo từ điện thoại
 * (Cài đặt > Gỡ lỗi; `adb exec-out run-as app.etranslator tar c files/debug > debug.tar`). Chỉ chạy khi yêu cầu:
 *   ./gradlew testDebugUnitTest --tests '*GateReplayTest' -PlidReplay=/đường/dẫn/files/debug
 * Ghi `build/gate_replay.json`: với mỗi đoạn của chiều THEM, khối 100 ms nào đã được gửi (1) hay bị chặn (0).
 * Bản ghi có nội dung hội thoại: không đưa vào repo.
 */
class GateReplayTest {
    @Test fun replay() {
        val root = System.getProperty("lidReplay")?.let(::File)
        assumeTrue("cần -PlidReplay=<thư mục files/debug>", root != null && root.isDirectory)
        val dir = File("src/main/assets/lid")
        val lid = LanguageGate.voters(
            WhisperLid.fromDir(dir, System.getProperty("lidPad")?.toInt() ?: WhisperLid.PAD),
            EcapaLid.fromDir(dir),
        )
        val result = StringBuilder("{")
        val checks = StringBuilder("{")
        var segments = 0
        for (session in root!!.listFiles()!!.filter { File(it, "timeline.jsonl").exists() }.sortedBy { it.name }) {
            for (line in File(session, "timeline.jsonl").readLines()) {
                val ev = Json.parseToJsonElement(line) as JsonObject
                if (ev["ev"]?.jsonPrimitive?.content != "seg") continue
                val leg = ev["dir"]!!.jsonPrimitive.content
                if (!leg.startsWith("THEM")) continue
                // -DlidSwap: đảo vai (chặn ngôn ngữ nguồn) để đo chiều ngược lại, vd. chiều Nói từ bản ghi chiều Nghe.
                val (target, source) = leg.substringAfter(' ').split('>')
                    .let { if (System.getProperty("lidSwap") != null) it[0] to it[1] else it[1] to it[0] }
                val wav = File(session, ev["file"]!!.jsonPrimitive.content)
                val log = ArrayList<String>()
                val flags = run(lid, wav, target, source, log)
                if (segments++ > 0) {
                    result.append(',')
                    checks.append(',')
                }
                result.append("\"${session.name}/${wav.name}\":[${flags.joinToString(",")}]")
                checks.append("\"${session.name}/${wav.name}\":[${log.joinToString(",")}]")
            }
        }
        result.append('}')
        checks.append('}')
        val out = File(System.getProperty("lidOut") ?: "build/gate_replay.json")
        out.writeText(result.toString())
        File(out.path.removeSuffix(".json") + "_checks.json").writeText(checks.toString())
        println("gate replay: $segments đoạn -> $out")
        assertTrue(segments > 0)
    }

    /**
     * [log]: mỗi lần chấm `[giây, cửa sổ ms, "nhãn cao nhất", điểm, bằng chứng, {điểm riêng từng mô hình}]`
     * và mỗi quyết định `[giây, "PASS|BLOCK"]`.
     */
    private fun run(lid: List<LidVoter>, wav: File, target: String, source: String, log: MutableList<String>): IntArray {
        val bytes = wav.readBytes()
        val pcm = bytes.copyOfRange(44, bytes.size)
        val chunks = (0 until pcm.size / CHUNK_BYTES).map { pcm.copyOfRange(it * CHUNK_BYTES, (it + 1) * CHUNK_BYTES) }
        val index = IdentityHashMap<ByteArray, Int>().apply { chunks.forEachIndexed { i, c -> put(c, i) } }
        val flags = IntArray(chunks.size)
        val gate = LanguageGate(
            lid = { lid }, blocked = { target }, source = { source },
            out = { flags[index.getValue(it)] = 1 }, outPause = {}, onVerdict = { _, _ -> }, onDropped = {},
            trace = object : GateTrace {
                var n = 0
                override fun begin(blocked: String?, source: String?) {}
                override fun chunk(pcm: ByteArray) { n++ }
                override fun check(
                    windowMs: Int, top: String?, score: Float?, evidence: Float, tookMs: Long, parts: Map<String, Float>,
                ) {
                    val xs = parts.entries.joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" }
                    log += "[${n / 10.0},$windowMs,\"$top\",$score,$evidence,$xs]"
                }
                override fun verdict(pass: Boolean, lang: String?) { log += "[${n / 10.0},\"${if (pass) "PASS" else "BLOCK"}\"]" }
                override fun end(reason: String, speechMs: Int, sentMs: Int) {}
            },
        ).also { it.start() }
        try {
            chunks.forEach(gate::chunk)
            gate.pause(chunks.size * 100)
            assertTrue(gate.awaitIdle(600_000))
        } finally {
            gate.stop()
        }
        return flags
    }

    private companion object {
        const val CHUNK_BYTES = 3200 // 100 ms PCM16 16 kHz
    }
}
