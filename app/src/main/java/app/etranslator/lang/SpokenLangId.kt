package app.etranslator.lang

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.SpokenLanguageIdentification
import com.k2fsa.sherpa.onnx.SpokenLanguageIdentificationConfig
import com.k2fsa.sherpa.onnx.SpokenLanguageIdentificationWhisperConfig

fun interface LangClassifier {
    /** [pcm] các khối PCM16 mono 16 kHz. Trả về mã ngôn ngữ kiểu Whisper ("zh", "vi", "en", ...). */
    fun detect(pcm: List<ByteArray>): String
}

/**
 * Nhận diện ngôn ngữ nói ngay trên máy: Whisper tiny (int8) chạy bằng sherpa-onnx, không cần mạng.
 * Mô hình nằm trong assets/lid/ (xem tools/shrink_whisper_decoder.py). Nạp một lần, dùng chung.
 */
class SpokenLangId private constructor(private val slid: SpokenLanguageIdentification) : LangClassifier {

    @Synchronized
    override fun detect(pcm: List<ByteArray>): String {
        val total = pcm.sumOf { it.size } / 2
        val samples = FloatArray(total)
        var k = 0
        for (b in pcm) {
            var i = 0
            while (i < b.size) {
                val s = (b[i].toInt() and 0xff) or (b[i + 1].toInt() shl 8)
                samples[k++] = s.toShort() / 32768f
                i += 2
            }
        }
        val stream = slid.createStream()
        try {
            stream.acceptWaveform(samples, RATE)
            return slid.compute(stream)
        } finally {
            stream.release()
        }
    }

    companion object {
        private const val RATE = 16_000
        @Volatile private var instance: SpokenLangId? = null
        @Volatile private var failed: String? = null

        /** Nạp mô hình (mất ~1 s lần đầu). Trả về null nếu không nạp được; lý do ở [error]. */
        fun get(context: Context): SpokenLangId? {
            instance?.let { return it }
            synchronized(this) {
                instance?.let { return it }
                if (failed != null) return null
                return try {
                    val config = SpokenLanguageIdentificationConfig(
                        whisper = SpokenLanguageIdentificationWhisperConfig(
                            encoder = "lid/tiny-encoder.int8.onnx",
                            decoder = "lid/tiny-decoder.int8.onnx",
                        ),
                        numThreads = 2,
                    )
                    SpokenLangId(SpokenLanguageIdentification(context.applicationContext.assets, config))
                        .also { instance = it }
                } catch (t: Throwable) {
                    Log.e("SpokenLangId", "load failed", t)
                    failed = t.message ?: t.javaClass.simpleName
                    null
                }
            }
        }

        val error: String? get() = failed
    }
}
