package app.etranslator

/** Cập nhật bản ghi (danh sách câu) theo sự kiện của Qwen. Hàm thuần, dùng chung cho engine Android và iPhone. */
object Transcript {
    private const val MAX = 200

    /**
     * Thêm chữ vào câu gốc ([isSource]) hoặc bản dịch có mã [itemId]; chưa có thì gắn vào câu gần nhất còn trống vế này
     * (khi server chưa báo cặp), không thì tạo câu mới với khóa [newKey].
     * [final]: [text] là toàn văn, ngược lại là đoạn nối thêm.
     */
    fun upsert(
        entries: List<Entry>, dir: Direction, itemId: String, isSource: Boolean, text: String, final: Boolean, newKey: Long,
    ): List<Entry> {
        val list = entries.toMutableList()
        fun idOf(e: Entry) = if (isSource) e.sourceId else e.transId
        var i = list.indexOfLast { it.direction == dir && idOf(it) == itemId }
        if (i < 0) {
            i = list.indexOfLast { it.direction == dir && idOf(it) == null }
            if (i >= 0 && i >= list.size - 2) {
                list[i] = if (isSource) list[i].copy(sourceId = itemId) else list[i].copy(transId = itemId)
            } else {
                list += Entry(newKey, dir, sourceId = itemId.takeIf { isSource }, transId = itemId.takeIf { !isSource })
                i = list.lastIndex
            }
        }
        val e = list[i]
        list[i] = if (isSource) e.copy(source = if (final) text else e.source + text)
        else e.copy(translation = if (final) text else e.translation + text)
        return list.takeLast(MAX)
    }

    /** Server báo bản dịch [transId] là của câu gốc [sourceId]. */
    fun pair(entries: List<Entry>, dir: Direction, transId: String, sourceId: String): List<Entry> {
        if (entries.any { it.transId == transId }) return entries
        return entries.map { if (it.direction == dir && it.sourceId == sourceId && it.transId == null) it.copy(transId = transId) else it }
    }

    /** Câu đã ở ngôn ngữ đích: chỉ hiện mờ câu gốc. */
    fun skip(entries: List<Entry>, dir: Direction, sourceId: String?, transId: String?): List<Entry> {
        fun hit(e: Entry) = e.direction == dir && !e.skipped &&
            ((sourceId != null && e.sourceId == sourceId) || (transId != null && e.transId == transId))
        return if (entries.none(::hit)) entries else entries.map { if (hit(it)) it.copy(skipped = true) else it }
    }
}
