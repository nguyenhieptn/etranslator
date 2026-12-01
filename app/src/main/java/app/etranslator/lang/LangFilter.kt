package app.etranslator.lang

/**
 * Lớp 1: đoán ngôn ngữ từ CHỮ của câu gốc (server trả về phiên âm) để ẩn/tắt tiếng bản dịch
 * của câu vốn đã ở ngôn ngữ đích (ví dụ người Việt nói chen khi đang dịch Trung -> Việt).
 * Không tiết kiệm token (câu đã gửi lên rồi) nhưng chính xác, dùng để chặn nốt những gì lớp 2 bỏ lọt.
 */
object ScriptLang {
    private const val VI_CHARS =
        "àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ"

    /** "zh", "vi", "en" hoặc null nếu chưa đủ chữ để chắc chắn. */
    fun detect(text: String): String? {
        var han = 0
        var viet = 0
        var latin = 0
        for (c in text) {
            when {
                c in '一'..'鿿' || c in '㐀'..'䶿' -> han++
                c.lowercaseChar() in VI_CHARS -> { viet++; latin++ }
                c in 'a'..'z' || c in 'A'..'Z' -> latin++
            }
        }
        val words = text.split(' ', '\t', '\n').count { w -> w.any { it.isLetter() } }
        return when {
            han >= 2 && han * 2 >= latin -> "zh"
            viet >= 2 || (viet == 1 && words >= 2) -> "vi"
            viet == 0 && han == 0 && latin >= 12 && words >= 3 -> "en"
            else -> null
        }
    }
}

/**
 * Mã ngôn ngữ (theo nhận diện giọng nói Whisper) coi là "đã ở ngôn ngữ [target]".
 * Whisper tiny hay nhầm tiếng Việt thành Thái/Lào/Khmer/Tagalog/Mã Lai/Indonesia trên đoạn ngắn
 * (log thật trên S25, 12/2026) nên gộp chung; chưa thấy tiếng Trung bị nhận thành nhóm này.
 */
fun spokenCodesOf(target: String): Set<String> = when (target) {
    "vi" -> setOf("vi", "th", "lo", "km", "tl", "ms", "id")
    "zh" -> setOf("zh", "yue")
    else -> setOf(target)
}

/**
 * Theo dõi câu gốc của một chiều dịch, cho biết bản dịch nào phải bỏ vì câu gốc đã ở ngôn ngữ đích.
 * Không thread-safe: gọi trong synchronized của người dùng.
 */
class SameLangFilter(private val target: String) {
    private val text = LinkedHashMap<String, StringBuilder>()
    private val lang = HashMap<String, String>()
    private val pairs = LinkedHashMap<String, String>() // bản dịch -> câu gốc
    /** Kết luận đã chốt cho từng bản dịch, để câu gốc MỚI (nói chen) không cắt ngang bản dịch đang phát. */
    private val decided = LinkedHashMap<String, Boolean>()
    private var lastSource: String? = null

    /** Cập nhật câu gốc; trả về true nếu câu này (đã xác định được) ở ngôn ngữ đích. */
    fun source(itemId: String, chunk: String, final: Boolean): Boolean {
        val sb = text.getOrPut(itemId) { StringBuilder() }
        if (final) sb.setLength(0)
        sb.append(chunk)
        lastSource = itemId
        ScriptLang.detect(sb.toString())?.let { lang[itemId] = it }
        trim()
        return lang[itemId] == target
    }

    fun pair(translationId: String, sourceId: String) {
        pairs[translationId] = sourceId
        trim()
    }

    /** true: bỏ; false: giữ; null: chưa biết (chưa đủ chữ câu gốc). */
    fun blocked(translationId: String?): Boolean? {
        translationId?.let { id -> decided[id]?.let { return it } }
        val src = translationId?.let { pairs[it] } ?: lastSource ?: return null
        val verdict = lang[src]?.let { it == target } ?: return null
        if (translationId != null) decided[translationId] = verdict
        return verdict
    }

    private fun trim() {
        while (pairs.size > 64) pairs.remove(pairs.keys.first())
        while (decided.size > 64) decided.remove(decided.keys.first())
        if (text.size <= 64) return
        while (text.size > 48) text.remove(text.keys.first())
        lang.keys.retainAll(text.keys)
    }
}
