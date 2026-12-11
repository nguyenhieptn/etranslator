@file:OptIn(ExperimentalForeignApi::class)

package app.etranslator.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.etranslator.text.UiText
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateMutable
import platform.CoreFoundation.CFStringAppend
import platform.CoreFoundation.CFStringTransform
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.kCFStringTransformMandarinLatin
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.dateWithTimeIntervalSince1970

/** App iPhone tự chọn ngôn ngữ và truyền vào ExpandaTheme; mặc định này lấy lựa chọn hiện tại. */
@Composable
actual fun platformUiLang(): String = UiText.lang()

/** CFStringTransform dùng cùng bộ ICU Han-Latin như Android. */
internal actual fun hanLatin(): ((String) -> String)? = { text ->
    @Suppress("UNCHECKED_CAST")
    val source = CFBridgingRetain(text) as CFStringRef?
    val m = CFStringCreateMutable(null, 0)
    CFStringAppend(m, source)
    CFRelease(source)
    CFStringTransform(m, null, kCFStringTransformMandarinLatin, false)
    CFBridgingRelease(m) as? String ?: text
}

internal actual fun decodeImage(bytes: ByteArray): ImageBitmap? =
    runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

internal actual fun shortDate(epochSec: Long, time: Boolean): String = NSDateFormatter().run {
    dateStyle = NSDateFormatterShortStyle
    timeStyle = if (time) NSDateFormatterShortStyle else NSDateFormatterNoStyle
    stringFromDate(NSDate.dateWithTimeIntervalSince1970(epochSec.toDouble()))
}
