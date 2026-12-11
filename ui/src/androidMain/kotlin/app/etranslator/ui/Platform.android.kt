package app.etranslator.ui

import android.graphics.BitmapFactory
import android.icu.text.Transliterator
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import app.etranslator.text.uiLang
import java.text.DateFormat
import java.util.Date

@Composable
actual fun platformUiLang(): String = uiLang(LocalConfiguration.current.locales[0].toLanguageTag())

internal actual fun hanLatin(): ((String) -> String)? =
    runCatching { Transliterator.getInstance("Han-Latin") }.getOrNull()?.let { t -> { s -> synchronized(t) { t.transliterate(s) } } }

internal actual fun decodeImage(bytes: ByteArray): ImageBitmap? =
    runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()

internal actual fun shortDate(epochSec: Long, time: Boolean): String =
    (if (time) DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) else DateFormat.getDateInstance(DateFormat.SHORT))
        .format(Date(epochSec * 1000))
