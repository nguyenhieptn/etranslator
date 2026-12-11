package app.etranslator.ios

import app.etranslator.account.ApiError

/**
 * Chữ trên màn hình của bản iPhone đầu tiên: tạm chỉ tiếng Việt, viết ở đây.
 * TODO(bước 3): dùng chung bảng chuỗi 3 ngôn ngữ của Android (tools/gen_strings.py) qua Compose resources.
 */
object Texts {
    const val NOT_SIGNED_IN = "Bạn chưa đăng nhập."
    const val NO_MIC = "Chưa cho phép micro: Cài đặt > expanda > Micro."
    const val AUDIO_FAILED = "Không mở được âm thanh. Thử lại."
    const val GOOGLE_FAILED = "Không đăng nhập được bằng Google. Ở Trung Quốc cần bật VPN để dùng Google; hoặc dùng tên đăng nhập + mật khẩu."
    const val NO_BALANCE = "Đã hết phút dịch. Liên hệ quản trị để mua thêm."
    const val VAD_FALLBACK = "Không nạp được bộ nhận giọng nói (Silero), đang dùng cách đo âm lượng."
    const val LID_FAILED = "Không nạp được bộ nhận diện ngôn ngữ trên máy: câu đã ở ngôn ngữ đích vẫn bị gửi đi dịch."

    /** Ghi chú cổng ngôn ngữ trên dòng trạng thái, vd. "nghe: tiếng Việt (bỏ qua)". */
    fun heard(lang: String, dropped: Boolean) = when (lang) {
        "nn" -> "tiếng ồn (bỏ qua)"
        else -> "nghe: tiếng ${langName(lang)}" + if (dropped) " (bỏ qua)" else ""
    }

    fun blockedSeconds(sec: Int) = "đã chặn ${sec} giây"

    fun error(e: ApiError): String = when (e.code) {
        "network" -> "Không kết nối được máy chủ expanda. Kiểm tra mạng rồi thử lại."
        "invalid_credentials" -> "Sai tên đăng nhập, email hoặc mật khẩu."
        "account_locked" -> "Sai mật khẩu quá nhiều lần. Thử lại sau ${((e.retryAfter ?: 900) + 59) / 60} phút."
        "email_not_allowed" -> "Email này chưa được mời dùng thử."
        "email_taken" -> "Email này đã có tài khoản. Hãy đăng nhập."
        "username_taken" -> "Tên đăng nhập này đã có người dùng."
        "invalid_username" -> "Tên đăng nhập 3–20 ký tự: chữ thường không dấu, số, dấu _ hoặc ."
        "invalid_email" -> "Email không hợp lệ."
        "password_too_short" -> "Mật khẩu cần ít nhất 8 ký tự."
        "code_invalid" -> "Mã không đúng."
        "code_expired" -> "Mã đã hết hạn. Bấm Gửi lại mã."
        "wait_before_resend" -> "Vừa gửi mã. Chờ ${e.retryAfter ?: 60} giây rồi gửi lại."
        "mail_failed" -> "Không gửi được email. Thử lại sau."
        "account_blocked" -> "Tài khoản đã bị khóa. Liên hệ expanda."
        "too_many_requests" -> "Thao tác quá nhiều lần. Thử lại sau."
        "no_balance" -> NO_BALANCE
        "account_pending" -> "Tài khoản đang chờ duyệt. Bạn sẽ dùng được ngay khi expanda duyệt."
        "invalid_google_token", "google_unreachable" -> GOOGLE_FAILED
        "email_not_verified_google" -> "Email Google này chưa được xác minh."
        "user_key_limit" -> "Đã dùng hết lượt kết nối trong giờ này. Thử lại sau."
        "global_key_limit", "upstream_error", "upstream_unreachable" -> "Dịch vụ dịch tạm thời không sẵn sàng. Thử lại sau."
        else -> "Lỗi máy chủ (${e.code})."
    }

    fun langName(code: String) = when (code) {
        "vi" -> "Việt"
        "zh" -> "Trung"
        "en" -> "Anh"
        else -> code
    }
}
