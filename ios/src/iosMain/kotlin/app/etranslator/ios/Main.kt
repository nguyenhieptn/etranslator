package app.etranslator.ios

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.window.ComposeUIViewController
import app.etranslator.account.ApiError
import app.etranslator.account.Billing
import app.etranslator.account.Transfer
import app.etranslator.account.text
import app.etranslator.data.AppSettings
import app.etranslator.data.domainLabel
import app.etranslator.platform.Log
import app.etranslator.text.S
import app.etranslator.text.UiText
import app.etranslator.text.uiLang
import app.etranslator.ui.AccountSection
import app.etranslator.ui.AuthScreen
import app.etranslator.ui.BillingContent
import app.etranslator.ui.DisplayChoice
import app.etranslator.ui.ExpandaTheme
import app.etranslator.ui.GlossaryScreen
import app.etranslator.ui.LocalUiLang
import app.etranslator.ui.SettingsContent
import app.etranslator.ui.SettingsFeatures
import app.etranslator.ui.ThemeMode
import app.etranslator.ui.TransferDialog
import app.etranslator.ui.TranslateActions
import app.etranslator.ui.TranslateScreen
import app.etranslator.ui.UI_LANGUAGES
import app.etranslator.ui.formatMinutes
import app.etranslator.ui.str
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import platform.Foundation.NSBundle
import platform.Foundation.NSDate
import platform.Foundation.NSLocale
import platform.Foundation.preferredLanguages
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIApplication
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow

fun nowMs(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

private val prefs = DefaultsKeyValue()
private val account by lazy { iosAccount() }
private val settingsStore by lazy { iosSettings() }
private val glossaryStore by lazy { iosGlossary() }
private val engine by lazy { Engine(account, settingsStore, glossaryStore).also { LiveBridge.follow(it, settingsStore) } }

/** Lựa chọn giao diện của app: "" = theo iPhone. Lần đầu đặt sẵn tiếng Việt, như bản Android. */
private val uiLanguage = MutableStateFlow(prefs.string("ui_lang") ?: "vi")
private val themeMode = MutableStateFlow(ThemeMode.entries.firstOrNull { it.name == prefs.string("theme_mode") } ?: ThemeMode.SYSTEM)

private fun resolvedLang(choice: String) = uiLang(choice.ifEmpty { NSLocale.preferredLanguages.firstOrNull() as? String ?: "en" })

private fun setUiLanguage(code: String) {
    prefs.put("ui_lang", code)
    uiLanguage.value = code
}

private fun setTheme(mode: ThemeMode) {
    prefs.put("theme_mode", mode.name)
    themeMode.value = mode
}

fun MainViewController(): UIViewController {
    Log.sink = { source, message -> LogFile.append("${LogFile.stamp()} $source: ${message.replace('\n', ' ')}") }
    UiText.lang = { resolvedLang(uiLanguage.value) }
    return ComposeUIViewController { ExpandaApp() }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ExpandaApp() {
    val mode by themeMode.collectAsState()
    val langChoice by uiLanguage.collectAsState()
    // Đổi cả kiểu của cửa sổ để thanh trạng thái, bàn phím và hộp thoại hệ thống đi theo.
    LaunchedEffect(mode) {
        val style = when (mode) {
            ThemeMode.SYSTEM -> UIUserInterfaceStyle.UIUserInterfaceStyleUnspecified
            ThemeMode.LIGHT -> UIUserInterfaceStyle.UIUserInterfaceStyleLight
            ThemeMode.DARK -> UIUserInterfaceStyle.UIUserInterfaceStyleDark
        }
        UIApplication.sharedApplication.windows.forEach { (it as UIWindow).overrideUserInterfaceStyle = style }
    }
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    ExpandaTheme(dark = dark, lang = resolvedLang(langChoice)) {
        val session by account.session.collectAsState()
        var showSettings by remember { mutableStateOf(false) }
        // Đăng xuất (hoặc máy chủ thu hồi token) giữa chừng: dừng dịch.
        LaunchedEffect(session == null) {
            if (session == null) {
                showSettings = false
                engine.end()
            } else {
                runCatching { account.billing() } // số dư hiện ở Cài đặt
            }
        }
        when {
            session == null -> AuthScreen(account, googleIdToken = ::googleToken)
            showSettings -> {
                BackHandler { showSettings = false }
                SettingsScreen(mode, langChoice, onClose = { showSettings = false })
            }
            else -> MainScreen(mode, langChoice, onOpenSettings = { showSettings = true })
        }
    }
}

private suspend fun googleToken(): String? {
    val token = try {
        GoogleSignIn.idToken()
    } catch (e: Exception) {
        Log.log("account", "google sign-in error: ${e.message}")
        throw ApiError("invalid_google_token", 0)
    }
    if (token == null && GoogleSignIn.failed) throw ApiError("invalid_google_token", 0)
    return token // null = người dùng đóng bảng
}

@Composable
private fun uiLanguages() = listOf("" to str(S.ui_lang_system)) + UI_LANGUAGES

@Composable
private fun MainScreen(mode: ThemeMode, langChoice: String, onOpenSettings: () -> Unit) {
    val state by engine.state.collectAsState()
    var settings by remember { mutableStateOf(settingsStore.load()) }
    val lang = LocalUiLang.current
    val domains = remember(lang) { glossaryStore.load().domains.map { it.id to domainLabel(lang, it) } }
    fun save(s: AppSettings) {
        settings = s
        settingsStore.save(s)
    }
    // Giữ màn hình sáng khi đang dịch.
    DisposableEffect(state.running) {
        UIApplication.sharedApplication.idleTimerDisabled = state.running
        onDispose { UIApplication.sharedApplication.idleTimerDisabled = false }
    }
    TranslateScreen(
        state = state, settings = settings, domains = domains,
        micLevel = engine.micLevel, outLevel = engine.outLevel, notifOff = false,
        display = DisplayChoice(mode, langChoice, uiLanguages()),
        actions = TranslateActions(
            press = engine::tap,
            end = engine::end,
            clear = engine::clearTranscript,
            dismissError = engine::dismissError,
            openSettings = onOpenSettings,
            setDomain = { save(settings.copy(domain = it)) },
            setLanguages = { my, their -> save(settings.copy(myLang = my, theirLang = their)) },
            setTheme = ::setTheme,
            setUiLanguage = ::setUiLanguage,
        ),
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SettingsScreen(mode: ThemeMode, langChoice: String, onClose: () -> Unit) {
    var s by remember { mutableStateOf(settingsStore.load()) }
    var glossaryOpen by remember { mutableStateOf(false) }
    val update: (AppSettings) -> Unit = { s = it; settingsStore.save(it) }
    val pages = rememberSaveableStateHolder() // giữ trang con đang mở khi sang Thuật ngữ rồi quay lại
    if (glossaryOpen) {
        BackHandler { glossaryOpen = false }
        GlossaryScreen(
            store = glossaryStore, selected = s.domain, myLang = s.myLang, theirLang = s.theirLang,
            onSelect = { update(s.copy(domain = it)) }, onClose = { glossaryOpen = false }, showDescription = false,
        )
        return
    }
    val session by account.session.collectAsState()
    val balance by account.balance.collectAsState()
    val lang = LocalUiLang.current
    val domains = remember(lang) { glossaryStore.load().domains.map { it.id to domainLabel(lang, it) } }
    pages.SaveableStateProvider("settings") { SettingsContent(
        s = s, onChange = update, domains = domains,
        uiLanguages = uiLanguages(), uiLang = langChoice, onUiLang = ::setUiLanguage,
        theme = mode, onTheme = ::setTheme,
        onOpenGlossary = { glossaryOpen = true }, onClose = onClose,
        signedIn = true,
        accountSummary = session?.let { it.username?.let { u -> "$u · ${it.email}" } ?: it.email },
        billingSummary = balance?.let { str(S.bill_balance, formatMinutes(it, lang)) },
        accountPage = { AccountSection(account) },
        billingPage = { BillingSection() },
        features = SettingsFeatures(engines = false, headsetMic = false, noiseSuppressor = false, debug = false),
    ) }
}

/**
 * Ví: số dư, chuyển khoản, lịch sử. App Store không cho bán hàng số bằng cách khác trong app, nên chuyển khoản chỉ có ở
 * bản thử (mã gói .dev); bản chính thức chờ StoreKit 2.
 */
private val transferAllowed = NSBundle.mainBundle.bundleIdentifier?.endsWith(".dev") == true

@Composable
private fun BillingSection() {
    val scope = rememberCoroutineScope()
    var billing by remember { mutableStateOf<Billing?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var transfer by remember { mutableStateOf<Transfer?>(null) }

    fun run(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            try { block(); error = null } catch (e: ApiError) { error = e.text() } finally { busy = false }
        }
    }
    fun load() = run { billing = account.billing() }
    LaunchedEffect(Unit) { load() }

    BillingContent(
        billing = billing, busy = busy, error = error, transferAllowed = transferAllowed,
        onRefresh = ::load, onBuy = { p -> run { transfer = account.createOrder(p.id) } },
    )
    transfer?.let { t ->
        TransferDialog(
            t, loadQr = { account.qrImage(t.qrUrl) },
            waitPaid = if (billing?.transferAuto == true) ({
                var paid = false
                while (!paid) {
                    delay(4_000)
                    paid = runCatching { account.billing() }.getOrNull()?.orders?.any { it.code == t.code && it.status == "paid" } == true
                }
            }) else null,
            onDone = { transfer = null; load() },
        )
    }
}
