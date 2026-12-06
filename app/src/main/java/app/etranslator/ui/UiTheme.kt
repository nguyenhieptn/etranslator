package app.etranslator.ui

import android.app.UiModeManager
import android.content.Context
import androidx.annotation.StringRes
import app.etranslator.R

enum class ThemeMode(@StringRes val label: Int, val nightMode: Int) {
    SYSTEM(R.string.theme_system, UiModeManager.MODE_NIGHT_AUTO),
    LIGHT(R.string.theme_light, UiModeManager.MODE_NIGHT_NO),
    DARK(R.string.theme_dark, UiModeManager.MODE_NIGHT_YES),
}

/**
 * Sáng/tối riêng của app (Android 12+, UiModeManager.setApplicationNightMode): hệ thống tự lưu, đổi cấu hình của app
 * nên nền cửa sổ lúc khởi động (values-night), màu icon thanh trạng thái và isSystemInDarkTheme() đều đi theo;
 * Activity được dựng lại (việc dịch chạy trong service nên không bị ngắt).
 * Lựa chọn cũng được ghi vào SharedPreferences để biết mục nào đang chọn.
 */
class UiTheme(context: Context) {
    private val manager = context.getSystemService(UiModeManager::class.java)
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun current(): ThemeMode =
        runCatching { ThemeMode.valueOf(prefs.getString(KEY, null)!!) }.getOrDefault(ThemeMode.SYSTEM)

    fun apply(mode: ThemeMode) {
        prefs.edit().putString(KEY, mode.name).apply()
        // Gọi cả khi không đổi, để cấu hình hệ thống giữ cho app luôn khớp với lựa chọn đã lưu.
        manager.setApplicationNightMode(mode.nightMode)
    }

    private companion object {
        const val KEY = "theme_mode"
    }
}
