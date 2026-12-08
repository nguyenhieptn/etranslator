package app.etranslator.lang

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import java.io.File
import java.nio.FloatBuffer

/**
 * Nhận diện ngôn ngữ nói thứ hai trên máy: VoxLingua107 ECAPA của SpeechBrain (Apache-2.0; 107 ngôn ngữ),
 * xuất bằng tools/export_ecapa.py thành assets/lid/ecapa.fp16.onnx (trọng số lưu fp16, ONNX Runtime đổi về fp32 khi
 * nạp nên tính như bản fp32). Khác họ với Whisper nên sai ở chỗ khác: cộng điểm hai mô hình thì lọt ít hơn hẳn
 * (xem lang/CLAUDE.md). Trả về log-xác suất của từng mã ngôn ngữ (mã lấy từ metadata `language_codes`).
 * Đặc trưng: [EcapaFbank].
 */
class EcapaLid(model: ByteArray, threads: Int = 2) : LangScorer {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val codes: List<String>

    init {
        val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) }
        session = env.createSession(model, opts)
        codes = session.metadata.customMetadata.getValue("language_codes").split(",")
    }

    @Synchronized
    override fun scores(pcm: List<ByteArray>): Map<String, Float> {
        val (feats, t) = EcapaFbank.features(pcm16ToFloat(pcm))
        OnnxTensor.createTensor(env, FloatBuffer.wrap(feats), longArrayOf(1, t.toLong(), EcapaFbank.N_MELS.toLong()))
            .use { input ->
                session.run(mapOf("feats" to input)).use { r ->
                    val lp = (r.get(0) as OnnxTensor).floatBuffer
                    check(lp.remaining() == codes.size) { "số ngôn ngữ không khớp metadata" }
                    return HashMap<String, Float>(codes.size * 2).apply {
                        for (i in codes.indices) put(codes[i], lp.get(i))
                    }
                }
            }
    }

    companion object {
        private const val TAG = "EcapaLid"
        private const val MODEL = "lid/ecapa.fp16.onnx"
        @Volatile private var instance: EcapaLid? = null
        @Volatile private var failed: String? = null

        /** Nạp mô hình từ assets, dùng chung. Trả về null nếu không nạp được; lý do ở [error]. */
        fun get(context: Context): EcapaLid? {
            instance?.let { return it }
            synchronized(this) {
                instance?.let { return it }
                if (failed != null) return null
                return try {
                    EcapaLid(context.applicationContext.assets.open(MODEL).use { it.readBytes() })
                        .also { instance = it }
                } catch (t: Throwable) {
                    Log.e(TAG, "load failed", t)
                    failed = t.message ?: t.javaClass.simpleName
                    null
                }
            }
        }

        /** Cho test trên JVM: nạp từ thư mục assets/lid của mã nguồn. */
        fun fromDir(dir: File) = EcapaLid(File(dir, MODEL.substringAfter('/')).readBytes())

        val error: String? get() = failed
    }
}
