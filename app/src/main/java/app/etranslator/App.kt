package app.etranslator

import android.app.Application
import app.etranslator.account.Account
import app.etranslator.diag.EventLog
import app.etranslator.text.UiText
import app.etranslator.text.uiLang
import app.etranslator.ui.UiLanguage

class App : Application() {
    val account by lazy { Account(this) }
    val engine by lazy { TranslatorEngine(this, account) }

    override fun onCreate() {
        super.onCreate()
        EventLog.init(this)
        // Mã dùng chung (module shared) ghi nhật ký qua đây.
        app.etranslator.platform.Log.sink = EventLog::log
        UiLanguage.initDefault(this)
        UiText.lang = { uiLang(resources.configuration.locales[0].toLanguageTag()) }
    }
}
