package app.etranslator.ui

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList

/**
 * Ngôn ngữ giao diện riêng của app (Android 13+, LocaleManager): hệ thống tự lưu và dựng lại Activity khi đổi.
 * Cũng hiện trong Cài đặt hệ thống > Ứng dụng > eTranslator > Ngôn ngữ (nhờ res/xml/locales_config.xml).
 * Android 12 trở xuống: theo ngôn ngữ máy.
 */
class UiLanguage(context: Context) {
    private val manager: LocaleManager? =
        if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java) else null

    val supported get() = manager != null

    /** "" = theo hệ thống, hoặc một mã trong [OPTIONS]. */
    fun current(): String {
        val tag = manager?.applicationLocales?.toLanguageTags().orEmpty()
        return OPTIONS.firstOrNull { (code, _) -> tag.startsWith(code.substringBefore('-')) }?.first ?: ""
    }

    fun apply(code: String) {
        val m = manager ?: return
        if (code == current()) return
        m.applicationLocales = if (code.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(code)
    }

    companion object {
        /** Tên ngôn ngữ viết bằng chính ngôn ngữ đó, để ai cũng nhận ra. */
        val OPTIONS = listOf("vi" to "Tiếng Việt", "en" to "English", "zh-CN" to "简体中文")

        /** Lần đầu sau khi có đa ngôn ngữ: giữ giao diện tiếng Việt như trước (người dùng đổi được). */
        fun initDefault(context: Context) {
            val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            if (prefs.getBoolean("ui_lang_init", false)) return
            prefs.edit().putBoolean("ui_lang_init", true).apply()
            val ui = UiLanguage(context)
            if (ui.supported && ui.manager!!.applicationLocales.isEmpty) ui.apply("vi")
        }
    }
}
