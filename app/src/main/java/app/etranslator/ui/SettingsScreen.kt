package app.etranslator.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.collectAsState
import app.etranslator.account.Account
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.etranslator.text.S
import app.etranslator.data.AppSettings
import app.etranslator.data.GlossaryStore
import app.etranslator.data.SettingsStore
import app.etranslator.data.domainLabel
import app.etranslator.diag.DebugRecorder

/**
 * Cài đặt kiểu Android: trang đầu là danh sách mục (biểu tượng + tên + một dòng tóm tắt), chạm vào mở trang con.
 * Thay đổi được lưu ngay (không có nút Lưu); engine đọc cài đặt khi bấm chạy.
 */
@Composable
fun SettingsScreen(store: SettingsStore, account: Account, onClose: () -> Unit) {
    val context = LocalContext.current
    var s by remember { mutableStateOf(store.load()) }
    var glossaryOpen by rememberSaveable { mutableStateOf(false) }
    val uiLanguage = remember { UiLanguage(context) }
    var uiLang by rememberSaveable { mutableStateOf(uiLanguage.current()) }
    val uiTheme = remember { UiTheme(context) }
    var theme by rememberSaveable { mutableStateOf(uiTheme.current()) }
    var debugStats by remember { mutableStateOf(DebugRecorder.stats(context)) }
    val update: (AppSettings) -> Unit = { s = it; store.save(it) }

    val pages = rememberSaveableStateHolder() // giữ trang con đang mở khi sang Thuật ngữ rồi quay lại
    if (glossaryOpen) {
        BackHandler { glossaryOpen = false }
        GlossaryScreen(
            store = remember { GlossaryStore(context) },
            selected = s.domain,
            myLang = s.myLang,
            theirLang = s.theirLang,
            onSelect = { update(s.copy(domain = it)) },
            onClose = { glossaryOpen = false },
        )
        return
    }

    val session by account.session.collectAsState()
    val balance by account.balance.collectAsState()
    val lang = LocalUiLang.current
    val domains = remember(lang) { GlossaryStore(context).load().domains.map { it.id to domainLabel(lang, it) } }
    pages.SaveableStateProvider("settings") { SettingsContent(
        s = s,
        onChange = update,
        signedIn = session != null,
        accountSummary = session?.let { it.username?.let { u -> "$u · ${it.email}" } ?: it.email },
        billingSummary = balance?.let { str(S.bill_balance, formatMinutes(it, lang)) },
        accountPage = { AccountSection(account) },
        billingPage = if (session != null) ({ BillingSection(account) }) else null,
        domains = domains,
        uiLanguages = if (uiLanguage.supported) listOf("" to str(S.ui_lang_system)) + UiLanguage.OPTIONS else emptyList(),
        uiLang = uiLang,
        // Đổi giao diện / ngôn ngữ áp dụng ngay (Activity dựng lại, trang đang mở được giữ).
        onUiLang = { uiLang = it; uiLanguage.apply(it) },
        theme = theme,
        onTheme = { theme = it; uiTheme.apply(it) },
        onOpenGlossary = { glossaryOpen = true },
        debugStats = debugStats,
        onClearDebug = {
            DebugRecorder.clear(context)
            debugStats = 0 to 0L
        },
        onClose = onClose,
    ) }
}
