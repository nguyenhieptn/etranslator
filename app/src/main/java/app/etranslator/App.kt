package app.etranslator

import android.app.Application

class App : Application() {
    val engine by lazy { TranslatorEngine(this) }
}
