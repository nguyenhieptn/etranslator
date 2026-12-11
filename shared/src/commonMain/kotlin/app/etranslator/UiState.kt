package app.etranslator

import app.etranslator.qwen.Link

/** Ai đang nói. ME: tôi nói -> dịch sang tiếng của họ, phát loa ngoài. THEM: họ nói -> dịch sang tiếng tôi, phát tai nghe. */
enum class Direction { ME, THEM }

data class Entry(
    val key: Long,
    val direction: Direction,
    val sourceId: String? = null,
    val transId: String? = null,
    val source: String = "",
    val translation: String = "",
    /** Câu gốc đã ở ngôn ngữ đích: không phát bản dịch, chỉ hiện mờ câu gốc. */
    val skipped: Boolean = false,
)

data class UiState(
    val running: Boolean = false,
    val active: Direction? = null,
    val links: Map<Direction, Link> = emptyMap(),
    /** Lý do kỹ thuật của lần rớt kết nối gần nhất, theo chiều; chỉ có trong lúc đang nối lại. */
    val linkNotes: Map<Direction, String> = emptyMap(),
    val entries: List<Entry> = emptyList(),
    val error: String? = null,
    val costUsd: Double = 0.0,
    /** Ngôn ngữ nói gần nhất mà bộ nhận diện trên máy nghe được, và có bị chặn không. */
    val heardLang: String? = null,
    val heardDropped: Boolean = false,
    /** Tổng số giây âm thanh bị chặn trên máy (không gửi, không tốn token). */
    val droppedSec: Int = 0,
    /** Micro đang nghe thấy giọng người và đang gửi đi (false = đang chờ, không tốn token). */
    val hearing: Boolean = false,
    /** Đang ghi âm gỡ lỗi (Cài đặt > Gỡ lỗi). */
    val recording: Boolean = false,
)
