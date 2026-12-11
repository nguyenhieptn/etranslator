@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.etranslator.ios

import app.etranslator.audio.SileroNet
import app.etranslator.audio.SileroVad
import app.etranslator.lang.EcapaFbank
import app.etranslator.lang.LangScorer
import app.etranslator.lang.WhisperFbank
import app.etranslator.lang.pcm16ToFloat
import app.etranslator.platform.Lock
import app.etranslator.platform.Log
import app.etranslator.platform.locked
import kotlin.concurrent.Volatile

/*
 * Ba mô hình trên máy của bản iPhone, cùng file và cùng cách gọi với Android (app/.../lang/WhisperLid.kt, EcapaLid.kt,
 * audio/SpeechDetector.kt); file mô hình lấy từ app/src/main/assets (project.yml chép vào bundle: lid/, vad/).
 * Đặc trưng âm thanh và logic quyết định dùng chung trong module shared.
 */

/** Đường dẫn tương đối của các mô hình (như assets của Android). */
object ModelFiles {
    const val WHISPER_ENCODER = "lid/tiny-encoder.int8.onnx"
    const val WHISPER_DECODER = "lid/tiny-decoder.int8.onnx"
    const val ECAPA = "lid/ecapa.fp16.onnx"
}

/**
 * Whisper tiny (int8): encoder rồi decoder chạy một bước với token SOT, đọc logit ở các token ngôn ngữ
 * (mã/token lấy từ metadata của encoder). Đệm [pad] khung 0 sau âm thanh (như Android: 300).
 */
class WhisperLidIos(encoderPath: String, decoderPath: String, threads: Int = 2, private val pad: Int = 300) : LangScorer {
    private val lock = Lock()
    private val enc = OnnxModel(encoderPath, threads)
    private val dec = OnnxModel(decoderPath, threads)
    private val codes: List<String>
    private val tokens: IntArray
    private val sot: Long
    private val cacheShape: LongArray

    init {
        fun meta(k: String) = enc.meta(k) ?: throw OnnxError("thiếu metadata $k")
        codes = meta("all_language_codes").split(",")
        tokens = meta("all_language_tokens").split(",").map { it.trim().toInt() }.toIntArray()
        check(codes.size == tokens.size) { "metadata ngôn ngữ không khớp" }
        sot = meta("sot").toLong()
        cacheShape = longArrayOf(meta("n_text_layer").toLong(), 1, meta("n_text_ctx").toLong(), meta("n_text_state").toLong())
    }

    override fun scores(pcm: List<ByteArray>): Map<String, Float> = lock.locked {
        val (mel, t) = WhisperFbank.encoderInput(pcm16ToFloat(pcm), pad)
        val cross = enc.runRaw(
            mapOf("mel" to Tensor.F32(mel, longArrayOf(1, WhisperFbank.N_MELS.toLong(), t.toLong()))),
            listOf("n_layer_cross_k", "n_layer_cross_v"),
        )
        // Bộ nhớ đệm self-attention rỗng: chỉ chạy bước đầu nên luôn là 0.
        val selfK = OnnxModel.tensor(Tensor.F32(null, cacheShape))
        val selfV = OnnxModel.tensor(Tensor.F32(null, cacheShape))
        try {
            val logits = dec.run(
                mapOf(
                    "tokens" to Tensor.I64(longArrayOf(sot), longArrayOf(1, 1)),
                    "offset" to Tensor.I64(longArrayOf(0), longArrayOf(1)),
                ),
                listOf("logits"),
                extra = mapOf(
                    "in_n_layer_self_k_cache" to selfK,
                    "in_n_layer_self_v_cache" to selfV,
                    "n_layer_cross_k" to cross[0],
                    "n_layer_cross_v" to cross[1],
                ),
            )[0]
            HashMap<String, Float>(codes.size * 2).apply { for (i in codes.indices) put(codes[i], logits[tokens[i]]) }
        } finally {
            OnnxModel.release(selfK)
            OnnxModel.release(selfV)
            cross.forEach(OnnxModel::release)
        }
    }

    companion object {
        fun fromDir(dir: String, pad: Int = 300) =
            WhisperLidIos("$dir/${ModelFiles.WHISPER_ENCODER}", "$dir/${ModelFiles.WHISPER_DECODER}", pad = pad)
    }
}

/** VoxLingua107 ECAPA (SpeechBrain, fp16 lưu trữ): log-xác suất của từng mã ngôn ngữ (metadata `language_codes`). */
class EcapaLidIos(path: String, threads: Int = 2) : LangScorer {
    private val lock = Lock()
    private val model = OnnxModel(path, threads)
    private val codes = (model.meta("language_codes") ?: throw OnnxError("thiếu metadata language_codes")).split(",")
    private val output = model.outputName(0)

    override fun scores(pcm: List<ByteArray>): Map<String, Float> = lock.locked {
        val (feats, t) = EcapaFbank.features(pcm16ToFloat(pcm))
        val lp = model.run(
            mapOf("feats" to Tensor.F32(feats, longArrayOf(1, t.toLong(), EcapaFbank.N_MELS.toLong()))),
            listOf(output),
        )[0]
        check(lp.size == codes.size) { "số ngôn ngữ không khớp metadata" }
        HashMap<String, Float>(codes.size * 2).apply { for (i in codes.indices) put(codes[i], lp[i]) }
    }

    companion object {
        fun fromDir(dir: String) = EcapaLidIos("$dir/${ModelFiles.ECAPA}")
    }
}

/** Mạng Silero VAD v4 (một luồng). Mỗi lần thu micro tạo một [SileroVad] mới quanh nó (trạng thái riêng). */
class SileroNetIos(path: String) : SileroNet {
    private val model = OnnxModel(path, threads = 1)
    private val shape = longArrayOf(2, 1, 64)

    override fun prob(window: FloatArray, h: FloatArray, c: FloatArray): Float {
        val out = model.run(
            mapOf(
                "x" to Tensor.F32(window, longArrayOf(1, SileroVad.WINDOW.toLong())),
                "h" to Tensor.F32(h, shape),
                "c" to Tensor.F32(c, shape),
            ),
            listOf("prob", "new_h", "new_c"),
        )
        out[1].copyInto(h)
        out[2].copyInto(c)
        return out[0][0]
    }

    companion object {
        fun fromDir(dir: String) = SileroNetIos("$dir/${SileroVad.MODEL}")
    }
}

/** Nạp các mô hình trong bundle (lần đầu ~1 s), dùng chung cho cả lần chạy sau. Lỗi thì null, lý do ở [error]. */
object Models {
    private val lock = Lock()
    @Volatile private var lid: Pair<WhisperLidIos, EcapaLidIos>? = null
    @Volatile private var vad: SileroNetIos? = null
    @Volatile var error: String? = null
        private set

    fun lid(): Pair<WhisperLidIos, EcapaLidIos>? = lock.locked {
        lid ?: load("lid") {
            val enc = path(ModelFiles.WHISPER_ENCODER)
            val dec = path(ModelFiles.WHISPER_DECODER)
            val ecapa = path(ModelFiles.ECAPA)
            WhisperLidIos(enc, dec) to EcapaLidIos(ecapa)
        }?.also { lid = it }
    }

    fun vad(): SileroNetIos? = lock.locked {
        vad ?: load("vad") { SileroNetIos(path(SileroVad.MODEL)) }?.also { vad = it }
    }

    private fun path(rel: String) = OnnxModel.bundled(rel) ?: throw OnnxError("không có $rel trong app")

    private inline fun <T> load(what: String, block: () -> T): T? {
        val t0 = monoMs()
        return try {
            block().also { Log.log("models", "$what loaded in ${monoMs() - t0} ms") }
        } catch (e: Throwable) {
            error = e.message ?: e::class.simpleName
            Log.log("models", "$what load failed: $error")
            null
        }
    }
}
