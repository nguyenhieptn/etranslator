package app.etranslator.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import app.etranslator.text.S
import app.etranslator.text.decimal
import app.etranslator.text.text

/** Ngôn ngữ giao diện đang dùng: "vi", "en" hoặc "zh". */
val LocalUiLang = compositionLocalOf { "vi" }

/** Chuỗi giao diện (tools/gen_strings.py) theo [LocalUiLang]. */
@Composable
fun str(s: S, vararg args: Any?): String = s.text(LocalUiLang.current, *args)

/** Ngôn ngữ giao diện theo cấu hình của nền tảng. */
@Composable
expect fun platformUiLang(): String

/** Đổi chữ Hán sang pinyin có dấu bằng ICU của máy (Han-Latin); null nếu máy không có. */
internal expect fun hanLatin(): ((String) -> String)?

internal expect fun decodeImage(bytes: ByteArray): ImageBitmap?

/** Ngày (và giờ) ngắn theo cách viết của máy; [epochSec] giây Unix. */
internal expect fun shortDate(epochSec: Long, time: Boolean): String

/** Phút còn lại, một chữ số thập phân khi dưới 10 phút. */
fun formatMinutes(seconds: Double, lang: String): String {
    val m = seconds / 60
    return if (kotlin.math.abs(m) < 10) decimal(m, 1, lang) else decimal(kotlin.math.floor(m), 0, lang, grouping = true)
}

/** Tiền của hệ thống: USD, luôn 2 chữ số thập phân ($6.49). */
fun usd(v: Double): String = "$" + decimal(v, 2, "en", grouping = true)

/** Số tiền nhỏ (số dư, đơn giá, mỗi ngày dịch): tới 4 chữ số thập phân (6 nếu dưới $0,01), bỏ số 0 thừa, tối thiểu 2. */
fun fineUsd(v: Double): String {
    val a = kotlin.math.abs(v)
    val t = decimal(a, if (a > 0 && a < 0.01) 6 else 4, "en", grouping = true)
    val dot = t.indexOf('.')
    return (if (v < 0) "−$" else "$") + t.substring(0, dot + 3) + t.substring(dot + 3).trimEnd('0')
}

/** Số VND phải chuyển khoản. */
fun vnd(v: Long): String = decimal(v.toDouble(), 0, "vi", grouping = true) + " đ"
