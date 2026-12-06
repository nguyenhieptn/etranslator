package app.etranslator

import android.app.Application
import app.etranslator.diag.EventLog
import app.etranslator.ui.UiLanguage

class App : Application() {
    val engine by lazy { TranslatorEngine(this) }

    override fun onCreate() {
        super.onCreate()
        EventLog.init(this)
        UiLanguage.initDefault(this)
    }
}
