package app.etranslator.lang

/** Một mô hình nhận diện ngôn ngữ nói trên máy. */
fun interface LangScorer {
    /**
     * [pcm]: các khối PCM16 mono 16 kHz. Trả về điểm log của mỗi mã ngôn ngữ ("zh", "vi", "en"...): logit của Whisper
     * hoặc log-xác suất của ECAPA. Hiệu điểm hai ngôn ngữ = log-odds giữa chúng.
     */
    fun scores(pcm: List<ByteArray>): Map<String, Float>
}

/**
 * Một mô hình trong cổng ngôn ngữ ([LanguageGate]). Mỗi lần chấm, mô hình cho điểm
 * x = điểm(đích) − max(điểm(nguồn), điểm(ngôn ngữ app còn lại) − [otherMargin]); điểm các mô hình cộng theo [weight].
 */
class LidVoter(
    /** Tên ghi vào bản ghi gỡ lỗi ("whisper", "ecapa"). */
    val name: String,
    val scorer: LangScorer,
    val weight: Float,
    /** Ngôn ngữ thứ ba (vd. tiếng Anh khi dịch Trung→Việt) phải hơn bao nhiêu, theo thang điểm của mô hình này. */
    val otherMargin: Float,
    /** Nhãn cao nhất của mô hình này là "nn" nghĩa là không có tiếng người (đúng với Whisper, không đúng với ECAPA). */
    val detectsNoise: Boolean = false,
)

/** PCM16 little-endian -> mẫu float trong [-1, 1). */
internal fun pcm16ToFloat(pcm: List<ByteArray>): FloatArray {
    val out = FloatArray(pcm.sumOf { it.size } / 2)
    var k = 0
    for (b in pcm) {
        var i = 0
        while (i + 1 < b.size) {
            val s = (b[i].toInt() and 0xff) or (b[i + 1].toInt() shl 8)
            out[k++] = s.toShort() / 32768f
            i += 2
        }
    }
    return out
}
