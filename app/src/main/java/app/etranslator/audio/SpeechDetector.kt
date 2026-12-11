package app.etranslator.audio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import java.io.File
import java.nio.FloatBuffer

/**
 * Silero VAD v4 trên Android: logic quyết định nằm ở [SileroVad] (module shared, dùng chung với iOS), lớp này chỉ chạy
 * mô hình (assets/vad/silero_vad.onnx) bằng ONNX Runtime Java. Mỗi phiên thu một instance (có trạng thái), dùng trên một
 * luồng. Đối chiếu từng khối 100 ms với sherpa-onnx 2.0.3 bằng SpeechDetectorTest.
 */
class SpeechDetector internal constructor(model: ByteArray) {
    private val env = OrtEnvironment.getEnvironment()
    private val session = env.createSession(model, OrtSession.SessionOptions().apply { setIntraOpNumThreads(1) })
    private val vad = SileroVad(::run)

    /** [pcm] khối PCM16 mono 16 kHz. true nếu đang trong một đoạn có người nói. */
    fun isSpeech(pcm: ByteArray): Boolean = vad.isSpeech(pcm)

    fun release() = session.close()

    private fun run(samples: FloatArray, h: FloatArray, c: FloatArray): Float {
        val shape = longArrayOf(2, 1, 64)
        OnnxTensor.createTensor(env, FloatBuffer.wrap(samples), longArrayOf(1, SileroVad.WINDOW.toLong())).use { x ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(h), shape).use { hIn ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(c), shape).use { cIn ->
                    session.run(mapOf("x" to x, "h" to hIn, "c" to cIn)).use { out ->
                        val prob = (out.get("prob").get() as OnnxTensor).floatBuffer.get(0)
                        (out.get("new_h").get() as OnnxTensor).floatBuffer.get(h)
                        (out.get("new_c").get() as OnnxTensor).floatBuffer.get(c)
                        return prob
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "SpeechDetector"

        /** null nếu không nạp được mô hình (khi đó dùng VAD theo âm lượng). */
        fun create(context: Context): SpeechDetector? = try {
            SpeechDetector(context.applicationContext.assets.open(SileroVad.MODEL).use { it.readBytes() })
        } catch (t: Throwable) {
            Log.e(TAG, "load failed", t)
            null
        }

        /** Cho test trên JVM: nạp từ thư mục assets của mã nguồn. */
        internal fun fromAssets(dir: File) = SpeechDetector(File(dir, SileroVad.MODEL).readBytes())
    }
}
