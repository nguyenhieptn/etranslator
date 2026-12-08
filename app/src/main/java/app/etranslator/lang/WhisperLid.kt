package app.etranslator.lang

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Nhận diện ngôn ngữ nói trên máy: Whisper tiny (int8) trong assets/lid/, chạy thẳng bằng ONNX Runtime
 * (sherpa-onnx chỉ trả nhãn cao nhất trong 99 ngôn ngữ, quá nhiễu trên đoạn 1–3 s; xem lang/CLAUDE.md).
 * Giống sherpa-onnx: đặc trưng [WhisperFbank], decoder chạy một bước với token SOT, đọc logit ở các token ngôn ngữ
 * (mã/token lấy từ metadata của encoder). Khác: đệm [PAD] khung thay vì 1000 (kết quả như nhau, nhanh gấp ~2).
 */
class WhisperLid(
    encoder: ByteArray,
    decoder: ByteArray,
    threads: Int = 2,
    private val pad: Int = PAD,
) : LangScorer {
    private val env = OrtEnvironment.getEnvironment()
    private val enc: OrtSession
    private val dec: OrtSession
    private val codes: List<String>
    private val tokens: IntArray
    private val sot: Long
    /** Bộ nhớ đệm self-attention rỗng [n_text_layer, 1, n_text_ctx, n_text_state]: chỉ chạy bước đầu nên luôn là 0. */
    private val emptyCache: OnnxTensor

    init {
        val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) }
        enc = env.createSession(encoder, opts)
        dec = env.createSession(decoder, opts)
        val meta = enc.metadata.customMetadata
        codes = meta.getValue("all_language_codes").split(",")
        tokens = meta.getValue("all_language_tokens").split(",").map { it.trim().toInt() }.toIntArray()
        check(codes.size == tokens.size) { "metadata ngôn ngữ không khớp" }
        sot = meta.getValue("sot").toLong()
        val shape = longArrayOf(
            meta.getValue("n_text_layer").toLong(), 1,
            meta.getValue("n_text_ctx").toLong(), meta.getValue("n_text_state").toLong(),
        )
        val n = shape.fold(1L) { a, b -> a * b }.toInt()
        val zeros = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        emptyCache = OnnxTensor.createTensor(env, zeros, shape)
    }

    @Synchronized
    override fun scores(pcm: List<ByteArray>): Map<String, Float> {
        val (mel, t) = WhisperFbank.encoderInput(pcm16ToFloat(pcm), pad)
        OnnxTensor.createTensor(env, FloatBuffer.wrap(mel), longArrayOf(1, WhisperFbank.N_MELS.toLong(), t.toLong()))
            .use { melIn ->
                enc.run(mapOf("mel" to melIn)).use { e ->
                    val crossK = e.get("n_layer_cross_k").get() as OnnxTensor
                    val crossV = e.get("n_layer_cross_v").get() as OnnxTensor
                    OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(sot)), longArrayOf(1, 1)).use { tok ->
                        OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(0)), longArrayOf(1)).use { offset ->
                            val inputs = mapOf(
                                "tokens" to tok,
                                "in_n_layer_self_k_cache" to emptyCache,
                                "in_n_layer_self_v_cache" to emptyCache,
                                "n_layer_cross_k" to crossK,
                                "n_layer_cross_v" to crossV,
                                "offset" to offset,
                            )
                            dec.run(inputs, setOf("logits")).use { d ->
                                // logits [1, 1, vocab]: chỉ đọc các token ngôn ngữ.
                                val logits = (d.get("logits").get() as OnnxTensor).floatBuffer
                                return HashMap<String, Float>(codes.size * 2).apply {
                                    for (i in codes.indices) put(codes[i], logits.get(tokens[i]))
                                }
                            }
                        }
                    }
                }
            }
    }

    companion object {
        private const val TAG = "WhisperLid"
        /** Khung 0 đệm sau âm thanh (sherpa-onnx: 1000). Đo trên bản ghi thật: 300 cho cùng độ chính xác. */
        const val PAD = 300
        private const val ENCODER = "lid/tiny-encoder.int8.onnx"
        private const val DECODER = "lid/tiny-decoder.int8.onnx"
        @Volatile private var instance: WhisperLid? = null
        @Volatile private var failed: String? = null

        /** Nạp mô hình từ assets (lần đầu ~1 s), dùng chung. Trả về null nếu không nạp được; lý do ở [error]. */
        fun get(context: Context): WhisperLid? {
            instance?.let { return it }
            synchronized(this) {
                instance?.let { return it }
                if (failed != null) return null
                return try {
                    val assets = context.applicationContext.assets
                    WhisperLid(
                        assets.open(ENCODER).use { it.readBytes() },
                        assets.open(DECODER).use { it.readBytes() },
                    ).also { instance = it }
                } catch (t: Throwable) {
                    Log.e(TAG, "load failed", t)
                    failed = t.message ?: t.javaClass.simpleName
                    null
                }
            }
        }

        /** Cho test trên JVM: nạp từ thư mục assets/lid của mã nguồn. */
        fun fromDir(dir: File, pad: Int = PAD) = WhisperLid(
            File(dir, ENCODER.substringAfter('/')).readBytes(),
            File(dir, DECODER.substringAfter('/')).readBytes(),
            pad = pad,
        )

        val error: String? get() = failed
    }
}
