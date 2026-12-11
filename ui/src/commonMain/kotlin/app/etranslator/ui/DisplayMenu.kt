package app.etranslator.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.etranslator.text.S

enum class ThemeMode(val label: S) { SYSTEM(S.theme_system), LIGHT(S.theme_light), DARK(S.theme_dark) }

/** Tên ngôn ngữ giao diện viết bằng chính ngôn ngữ đó, để ai cũng nhận ra. */
val UI_LANGUAGES = listOf("vi" to "Tiếng Việt", "en" to "English", "zh-CN" to "简体中文")

/**
 * Giao diện sáng/tối và ngôn ngữ giao diện đang chọn. [language]: "" = theo hệ thống, hoặc mã trong UiLanguage.OPTIONS.
 * [languages] rỗng khi máy không cho app chọn ngôn ngữ riêng (Android 12 trở xuống).
 */
class DisplayChoice(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val language: String = "",
    val languages: List<Pair<String, String>> = emptyList(),
)

/**
 * Nút nhỏ trên thanh đầu (vòng tròn nửa đen nửa trắng) mở danh sách chọn Giao diện (theo hệ thống / sáng / tối)
 * và Ngôn ngữ giao diện. Áp dụng ngay khi chọn; dùng được cả lúc đang dịch.
 */
@Composable
fun DisplayMenu(choice: DisplayChoice, onTheme: (ThemeMode) -> Unit, onLanguage: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Vectors.Display, contentDescription = str(S.display_menu))
        }
        BrandMenu(expanded = open, onDismiss = { open = false }) {
            DisplayMenuItems(
                choice,
                onTheme = { open = false; onTheme(it) },
                onLanguage = { open = false; onLanguage(it) },
            )
        }
    }
}

/** Nội dung của danh sách; tách riêng để chụp ảnh được (ảnh chụp không bắt được cửa sổ thả xuống). */
@Composable
fun ColumnScope.DisplayMenuItems(choice: DisplayChoice, onTheme: (ThemeMode) -> Unit, onLanguage: (String) -> Unit) {
    MenuLabel(str(S.theme))
    ThemeMode.entries.forEach { mode ->
        CheckItem(str(mode.label), selected = mode == choice.theme) { onTheme(mode) }
    }
    if (choice.languages.isEmpty()) return
    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    MenuLabel(str(S.ui_language))
    choice.languages.forEach { (code, name) ->
        CheckItem(name, selected = code == choice.language) { onLanguage(code) }
    }
}
