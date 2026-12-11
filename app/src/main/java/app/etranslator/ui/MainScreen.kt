package app.etranslator.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.etranslator.Direction
import app.etranslator.text.S
import app.etranslator.TranslatorEngine
import app.etranslator.TranslatorService
import app.etranslator.data.AppSettings
import app.etranslator.data.GlossaryStore
import app.etranslator.data.SettingsStore
import app.etranslator.data.domainLabel

@Composable
fun MainScreen(engine: TranslatorEngine, store: SettingsStore, onOpenSettings: () -> Unit) {
    val state by engine.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var settings by remember { mutableStateOf(store.load()) }
    val domains = remember { GlossaryStore(context).load().domains }

    // Giữ màn hình sáng khi đang dịch.
    val view = LocalView.current
    DisposableEffect(state.running) {
        view.keepScreenOn = state.running
        onDispose { view.keepScreenOn = false }
    }

    // Thông báo bị tắt thì thanh "đang dịch" không hiện: app chạy ngầm mà không ai biết. Kiểm tra lại mỗi lần quay về app.
    val notifications = remember { context.getSystemService(NotificationManager::class.java) }
    var notifOff by remember { mutableStateOf(!notifications.areNotificationsEnabled()) }
    LifecycleResumeEffect(Unit) {
        notifOff = !notifications.areNotificationsEnabled()
        onPauseOrDispose {}
    }

    fun missing(permission: String) = context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED

    var pending by remember { mutableStateOf<Direction?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        notifOff = !notifications.areNotificationsEnabled()
        // Chỉ quyền micro là bắt buộc; từ chối thông báo vẫn chạy được (màn chính sẽ nhắc bật).
        if (!missing(Manifest.permission.RECORD_AUDIO)) TranslatorService.start(context, pending)
    }

    fun start(initial: Direction?) {
        // Xin cả quyền thông báo mỗi khi còn thiếu, kể cả lúc đã có quyền micro
        // (trước đây chỉ xin kèm quyền micro nên máy đã cấp micro từ trước không bao giờ được hỏi).
        val wanted = buildList {
            if (missing(Manifest.permission.RECORD_AUDIO)) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33 && missing(Manifest.permission.POST_NOTIFICATIONS)) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (wanted.isEmpty()) {
            TranslatorService.start(context, initial)
        } else {
            pending = initial
            permissionLauncher.launch(wanted.toTypedArray())
        }
    }

    /** Chưa chạy: bắt đầu chiều [dir]. Đang chạy: chạm chiều khác để chuyển, chạm chiều đang sáng để dừng/tạm ngưng. */
    fun press(dir: Direction) {
        when {
            !state.running -> start(dir)
            state.active != dir -> engine.setActive(dir)
            else -> engine.stop()
        }
    }

    fun save(changed: AppSettings) {
        settings = changed
        store.save(changed)
    }

    // Sáng/tối và ngôn ngữ giao diện: đổi ngay từ thanh đầu. Đổi thật sự thì Activity dựng lại và đọc lại các giá trị này.
    val uiTheme = remember { UiTheme(context) }
    val uiLanguage = remember { UiLanguage(context) }
    var theme by remember { mutableStateOf(uiTheme.current()) }
    var uiLang by remember { mutableStateOf(uiLanguage.current()) }
    val uiLanguages = if (uiLanguage.supported) listOf("" to str(S.ui_lang_system)) + UiLanguage.OPTIONS else emptyList()

    TranslateScreen(
        state = state,
        settings = settings,
        domains = domains.map { it.id to domainLabel(LocalUiLang.current, it) },
        micLevel = engine.micLevel,
        outLevel = engine.outLevel,
        notifOff = notifOff,
        display = DisplayChoice(theme, uiLang, uiLanguages),
        actions = TranslateActions(
            press = ::press,
            end = engine::stop,
            clear = engine::clearTranscript,
            dismissError = engine::dismissError,
            openSettings = onOpenSettings,
            openNotificationSettings = {
                runCatching {
                    context.startActivity(
                        Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                    )
                }
            },
            setDomain = { save(settings.copy(domain = it)) },
            setLanguages = { my, their -> save(settings.copy(myLang = my, theirLang = their)) },
            setTheme = { theme = it; uiTheme.apply(it) },
            setUiLanguage = { uiLang = it; uiLanguage.apply(it) },
        ),
    )
}
