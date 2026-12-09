@file:OptIn(ExperimentalMaterial3Api::class)

package app.etranslator.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.ListItem
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import app.etranslator.account.Account
import app.etranslator.account.ApiError
import app.etranslator.account.text
import kotlinx.coroutines.launch
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.etranslator.R
import app.etranslator.data.AppSettings
import app.etranslator.data.Engine
import app.etranslator.data.GlossaryStore
import app.etranslator.data.MicSource
import app.etranslator.data.Output
import app.etranslator.data.Region
import app.etranslator.data.SettingsStore
import app.etranslator.data.Style
import app.etranslator.data.TextSize
import app.etranslator.data.domainLabel
import app.etranslator.data.langName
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
    val domains = remember { GlossaryStore(context).load().domains.map { it.id to domainLabel(context, it) } }
    SettingsContent(
        s = s,
        onChange = update,
        signedIn = session != null,
        accountSummary = session?.let { it.username?.let { u -> "$u · ${it.email}" } ?: it.email },
        billingSummary = balance?.let { stringResource(R.string.bill_balance, formatMinutes(it)) },
        accountPage = { AccountSection(account) },
        billingPage = if (session != null) ({ BillingSection(account) }) else null,
        domains = domains,
        uiLanguages = if (uiLanguage.supported) listOf("" to stringResource(R.string.ui_lang_system)) + UiLanguage.OPTIONS else emptyList(),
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
    )
}

/** Các trang con của Cài đặt, theo thứ tự trên trang đầu. */
enum class SettingsPage { ACCOUNT, BILLING, LANG, AUDIO, FILTER, DISPLAY, ENGINE, DEBUG }

/** Phần vẽ của màn Cài đặt, không đụng tới nơi lưu (dựng được trong ScreenshotTest). [initialPage]: trang mở sẵn (ảnh chụp). */
@Composable
fun SettingsContent(
    s: AppSettings,
    onChange: (AppSettings) -> Unit,
    domains: List<Pair<String, String>>,
    uiLanguages: List<Pair<String, String>>,
    uiLang: String,
    onUiLang: (String) -> Unit,
    theme: ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    onOpenGlossary: () -> Unit,
    onClose: () -> Unit,
    /** Bản ghi gỡ lỗi đang có: số đoạn âm thanh và tổng dung lượng (byte). */
    debugStats: Pair<Int, Long> = 0 to 0L,
    onClearDebug: () -> Unit = {},
    /** Đã đăng nhập tài khoản expanda: LiveTranslate lấy key từ máy chủ, không dùng key gõ tay. */
    signedIn: Boolean = false,
    accountSummary: String? = null,
    billingSummary: String? = null,
    /** Trang Tài khoản / Gói phút (cần [Account] nên do SettingsScreen dựng); null = không có mục đó. */
    accountPage: (@Composable () -> Unit)? = null,
    billingPage: (@Composable () -> Unit)? = null,
    initialPage: SettingsPage? = null,
) {
    var page by rememberSaveable { mutableStateOf(initialPage) }
    if (page != null) BackHandler { page = null }
    val title = page?.let { stringResource(it.title()) } ?: stringResource(R.string.settings)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = { if (page != null) page = null else onClose() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        val p = page
        if (p == null) {
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            ) {
                val ctx = LocalContext.current
                val langSum = "${langName(ctx, s.myLang)} ⇄ ${langName(ctx, s.theirLang)} · " +
                    (domains.firstOrNull { it.first == s.domain }?.second ?: s.domain)
                if (accountPage != null) {
                    PageRow(Icons.Outlined.AccountCircle, SettingsPage.ACCOUNT,
                        accountSummary ?: stringResource(R.string.account_not_signed_in)) { page = it }
                }
                if (billingPage != null) {
                    PageRow(Icons.Outlined.ShoppingCart, SettingsPage.BILLING, billingSummary ?: stringResource(R.string.sum_billing)) { page = it }
                }
                PageRow(Icons.Outlined.Translate, SettingsPage.LANG, langSum) { page = it }
                PageRow(Icons.Outlined.Mic, SettingsPage.AUDIO, stringResource(R.string.sum_audio)) { page = it }
                PageRow(Icons.Outlined.FilterAlt, SettingsPage.FILTER, stringResource(R.string.sum_filter)) { page = it }
                PageRow(Icons.Outlined.Palette, SettingsPage.DISPLAY, stringResource(R.string.sum_display)) { page = it }
                Text(
                    stringResource(R.string.set_group_advanced),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 64.dp, top = 20.dp, bottom = 4.dp).semantics { heading() },
                )
                PageRow(Icons.Outlined.Memory, SettingsPage.ENGINE,
                    (if (s.engine == Engine.AUDIO_REALTIME) "Audio Realtime" else "LiveTranslate") + " · " + stringResource(R.string.sum_engine)) { page = it }
                PageRow(Icons.Outlined.BugReport, SettingsPage.DEBUG, stringResource(R.string.sum_debug)) { page = it }
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CompositionLocalProvider(LocalShowSectionTitle provides false) {
                    when (p) {
                        SettingsPage.ACCOUNT -> accountPage?.invoke()
                        SettingsPage.BILLING -> billingPage?.invoke()
                        SettingsPage.LANG -> LanguageSection(s, domains, onChange, onOpenGlossary)
                        SettingsPage.AUDIO -> AudioSection(s, onChange)
                        SettingsPage.FILTER -> FilterSection(s, onChange)
                        SettingsPage.DISPLAY -> DisplaySection(s, onChange, theme, onTheme, uiLanguages, uiLang, onUiLang)
                        SettingsPage.ENGINE -> EngineSection(s, signedIn, onChange)
                        SettingsPage.DEBUG -> DebugSection(s, onChange, debugStats, onClearDebug)
                    }
                }
            }
        }
    }
}

private fun SettingsPage.title() = when (this) {
    SettingsPage.ACCOUNT -> R.string.set_account
    SettingsPage.BILLING -> R.string.set_billing
    SettingsPage.LANG -> R.string.set_lang
    SettingsPage.AUDIO -> R.string.set_audio
    SettingsPage.FILTER -> R.string.set_filter
    SettingsPage.DISPLAY -> R.string.set_display
    SettingsPage.ENGINE -> R.string.set_engine
    SettingsPage.DEBUG -> R.string.set_debug
}

/** Một dòng của trang đầu: biểu tượng, tên mục, tóm tắt, mũi tên. */
@Composable
private fun PageRow(icon: ImageVector, page: SettingsPage, summary: String, onOpen: (SettingsPage) -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(page.title())) },
        supportingContent = { Text(summary, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        leadingContent = { Icon(icon, contentDescription = null, modifier = Modifier.padding(start = 8.dp)) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        modifier = Modifier.clickable { onOpen(page) },
    )
}

@Composable
private fun DisplaySection(
    s: AppSettings, onChange: (AppSettings) -> Unit, theme: ThemeMode, onTheme: (ThemeMode) -> Unit,
    uiLanguages: List<Pair<String, String>>, uiLang: String, onUiLang: (String) -> Unit,
) {
    SectionCard(stringResource(R.string.set_display)) {
        Toggle(stringResource(R.string.show_source), stringResource(R.string.show_source_hint), s.showSource) { onChange(s.copy(showSource = it)) }
        Toggle(stringResource(R.string.show_pinyin), stringResource(R.string.show_pinyin_hint), s.showPinyin) { onChange(s.copy(showPinyin = it)) }
        Chips(stringResource(R.string.text_size), TextSize.entries.map { it to stringResource(it.label) }, s.textSize) {
            onChange(s.copy(textSize = it))
        }
        Chips(stringResource(R.string.theme), ThemeMode.entries.map { it to stringResource(it.label) }, theme, onTheme)
        if (uiLanguages.isNotEmpty()) Chips(stringResource(R.string.ui_language), uiLanguages, uiLang, onUiLang)
    }
}

@Composable
private fun EngineSection(s: AppSettings, signedIn: Boolean, onChange: (AppSettings) -> Unit) {
    SectionCard(stringResource(R.string.set_engine)) {
        Chips(stringResource(R.string.set_engine_active), Engine.entries.map { it to stringResource(it.label) }, s.engine) {
            onChange(s.copy(engine = it))
        }
        if (s.apiKey.isBlank() && !(signedIn && s.engine == Engine.LIVE_TRANSLATE)) Hint(stringResource(R.string.set_no_key))
        HorizontalDivider()
        // Phần dưới chỉ để cấu hình; engine chạy là engine được chọn ở trên. Mặc định mở cấu hình của engine đang dùng.
        var tab by rememberSaveable { mutableStateOf(s.engine) }
        GroupTitle(stringResource(R.string.set_engine_config))
        Segmented(Engine.entries.map { it to it.shortLabel() }, tab, Modifier.fillMaxWidth()) { tab = it }
        if (tab == Engine.LIVE_TRANSLATE) LiveTab(s, signedIn, onChange) else AudioTab(s, onChange)
    }
}

private fun Engine.shortLabel() = if (this == Engine.AUDIO_REALTIME) "Audio Realtime" else "LiveTranslate"

@Composable
private fun LiveTab(s: AppSettings, signedIn: Boolean, onChange: (AppSettings) -> Unit) {
    Hint(stringResource(R.string.live_desc))
    if (signedIn) Hint(stringResource(R.string.live_key_account))
    KeyField(stringResource(R.string.key_live), s.liveKey) { onChange(s.copy(liveKey = it)) }
    Chips(stringResource(R.string.region), Region.entries.map { it to stringResource(it.label) }, s.region) { onChange(s.copy(region = it)) }
    Field(stringResource(R.string.workspace), s.workspaceId, stringResource(R.string.workspace_hint)) {
        onChange(s.copy(workspaceId = it))
    }
    Field(stringResource(R.string.voice), s.voice, stringResource(R.string.voice_live_hint)) { onChange(s.copy(voice = it)) }
    Toggle(stringResource(R.string.voice_clone), stringResource(R.string.voice_clone_hint), s.voiceClone) {
        onChange(s.copy(voiceClone = it))
    }
    Hint(stringResource(R.string.live_domain_hint))
    Advanced {
        Field(stringResource(R.string.model), s.model, null) { onChange(s.copy(model = it)) }
        Field(stringResource(R.string.custom_url), s.customUrl, stringResource(R.string.custom_url_hint)) { onChange(s.copy(customUrl = it)) }
    }
}

@Composable
private fun AudioTab(s: AppSettings, onChange: (AppSettings) -> Unit) {
    Hint(stringResource(R.string.audio_desc))
    KeyField(stringResource(R.string.key_audio), s.audioKey) { onChange(s.copy(audioKey = it)) }
    Field(stringResource(R.string.voice), s.audioVoice, stringResource(R.string.voice_audio_hint)) { onChange(s.copy(audioVoice = it)) }
    Chips(stringResource(R.string.style), Style.entries.map { it to stringResource(it.label) }, s.style) { onChange(s.copy(style = it)) }
    Hint(stringResource(R.string.audio_style_hint))
    Advanced {
        Field(stringResource(R.string.model), s.audioModel, null) { onChange(s.copy(audioModel = it)) }
        Field(stringResource(R.string.custom_url), s.customUrl, stringResource(R.string.custom_url_hint)) { onChange(s.copy(customUrl = it)) }
    }
}

@Composable
private fun LanguageSection(
    s: AppSettings,
    domains: List<Pair<String, String>>,
    onChange: (AppSettings) -> Unit,
    onOpenGlossary: () -> Unit,
) {
    SectionCard(stringResource(R.string.set_lang)) {
        Chips(stringResource(R.string.my_lang), languages(), s.myLang) { onChange(s.copy(myLang = it)) }
        Chips(stringResource(R.string.their_lang), languages(), s.theirLang) { onChange(s.copy(theirLang = it)) }
        Chips(stringResource(R.string.domain), domains, s.domain) { onChange(s.copy(domain = it)) }
        OutlinedButton(onClick = onOpenGlossary, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.open_glossary))
        }
    }
}

@Composable
private fun AudioSection(s: AppSettings, onChange: (AppSettings) -> Unit) {
    val context = LocalContext.current
    val mics = MicSource.entries.map { it to stringResource(it.label) }
    val outs = Output.entries.map { it to stringResource(it.label) }
    SectionCard(stringResource(R.string.set_audio)) {
        GroupTitle(stringResource(R.string.audio_listen, langName(context, s.myLang)))
        Chips(stringResource(R.string.mic), mics, s.micSource) { onChange(s.copy(micSource = it)) }
        Chips(stringResource(R.string.play_to), outs, s.output) { onChange(s.copy(output = it)) }
        HorizontalDivider()
        GroupTitle(stringResource(R.string.audio_speak, langName(context, s.theirLang)))
        Chips(stringResource(R.string.mic), mics, s.speakMic) { onChange(s.copy(speakMic = it)) }
        Chips(stringResource(R.string.play_to), outs, s.speakOutput) { onChange(s.copy(speakOutput = it)) }
        HorizontalDivider()
        // Không mang tai nghe (vd. hai người cầm chung điện thoại): cả hai chiều dùng micro điện thoại, phát ra loa.
        OutlinedButton(
            onClick = {
                onChange(s.copy(micSource = MicSource.PHONE, output = Output.SPEAKER, speakMic = MicSource.PHONE, speakOutput = Output.SPEAKER))
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.audio_no_headset)) }
        Hint(stringResource(R.string.audio_no_headset_hint))
        Hint(stringResource(R.string.bt_mic_hint))
    }
}

@Composable
private fun FilterSection(s: AppSettings, onChange: (AppSettings) -> Unit) {
    SectionCard(stringResource(R.string.set_filter)) {
        Toggle(
            stringResource(R.string.neural_vad),
            stringResource(R.string.neural_vad_hint),
            s.neuralVad,
        ) { onChange(s.copy(neuralVad = it)) }
        Toggle(
            stringResource(R.string.edge_lid),
            stringResource(R.string.edge_lid_hint),
            s.edgeLangId,
        ) { onChange(s.copy(edgeLangId = it)) }
        Toggle(
            stringResource(R.string.hide_same),
            stringResource(R.string.hide_same_hint),
            s.hideSameLang,
        ) { onChange(s.copy(hideSameLang = it)) }
        Toggle(
            stringResource(R.string.ns),
            stringResource(R.string.ns_hint),
            s.noiseSuppressor,
        ) { onChange(s.copy(noiseSuppressor = it)) }
        Advanced {
            Toggle(
                stringResource(R.string.vad),
                stringResource(R.string.vad_hint),
                s.clientVad,
            ) { onChange(s.copy(clientVad = it)) }
        }
    }
}

@Composable
private fun DebugSection(s: AppSettings, onChange: (AppSettings) -> Unit, stats: Pair<Int, Long>, onClear: () -> Unit) {
    SectionCard(stringResource(R.string.set_debug)) {
        Toggle(
            stringResource(R.string.debug_record),
            stringResource(R.string.debug_record_hint),
            s.debugRecord,
        ) { onChange(s.copy(debugRecord = it)) }
        val (count, bytes) = stats
        if (count > 0 || bytes > 0) {
            Hint(stringResource(R.string.debug_stats, count, bytes / 1_048_576.0))
            OutlinedButton(onClick = onClear, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.debug_clear))
            }
        }
    }
}

@Composable
private fun KeyField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        supportingText = { Text(stringResource(if (value.isBlank()) R.string.key_empty else R.string.key_saved)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun Advanced(content: @Composable () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Disclosure(stringResource(R.string.advanced), open) { open = !open }
    if (open) Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
}

/** Tài khoản expanda: ai đang đăng nhập, Đăng xuất, Xóa tài khoản (bắt buộc với Google Play và App Store). */
@Composable
private fun AccountSection(account: Account) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session by account.session.collectAsState()
    var deleting by rememberSaveable { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    SectionCard(stringResource(R.string.set_account)) {
        val who = session?.let { s -> s.username?.let { "$it · ${s.email}" } ?: s.email }
        Text(
            if (who != null) stringResource(R.string.account_signed_in, who) else stringResource(R.string.account_not_signed_in),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (session != null) {
            OutlinedButton(onClick = { scope.launch { account.logout() } }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.account_logout))
            }
            TextButton(onClick = { deleting = true; error = null; password = "" }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.account_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { if (!busy) deleting = false },
            title = { Text(stringResource(R.string.account_delete)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.account_delete_text))
                    OutlinedTextField(
                        value = password, onValueChange = { password = it },
                        label = { Text(stringResource(R.string.auth_password)) },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            account.deleteAccount(password)
                            deleting = false
                        } catch (e: ApiError) {
                            error = e.text(context)
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(stringResource(R.string.account_delete_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { deleting = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}
