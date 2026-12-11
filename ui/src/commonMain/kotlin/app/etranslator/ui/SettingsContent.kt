@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)

package app.etranslator.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.etranslator.account.Account
import app.etranslator.account.ApiError
import app.etranslator.account.text
import app.etranslator.data.AppSettings
import app.etranslator.data.Engine
import app.etranslator.data.MicSource
import app.etranslator.data.Output
import app.etranslator.data.Region
import app.etranslator.data.Style
import app.etranslator.data.TextSize
import app.etranslator.data.langName
import app.etranslator.text.S
import kotlinx.coroutines.launch

/** Các trang con của Cài đặt, theo thứ tự trên trang đầu. */
enum class SettingsPage { ACCOUNT, BILLING, LANG, AUDIO, FILTER, DISPLAY, ENGINE, DEBUG }

/** Những gì nền tảng có. iPhone: chỉ LiveTranslate qua tài khoản, luôn thu bằng micro của máy, không có bộ khử ồn chọn được. */
class SettingsFeatures(
    /** Chọn engine, gõ API key, region... false: trang đó chỉ còn chọn giọng đọc. */
    val engines: Boolean = true,
    /** Chọn micro tai nghe cho từng chiều. */
    val headsetMic: Boolean = true,
    val noiseSuppressor: Boolean = true,
    val debug: Boolean = true,
)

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
    features: SettingsFeatures = SettingsFeatures(),
) {
    var page by rememberSaveable { mutableStateOf(initialPage) }
    if (page != null) BackHandler { page = null }
    val title = page?.let { str(it.title(features)) } ?: str(S.settings)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = { if (page != null) page = null else onClose() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = str(S.action_back))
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
                val langSum = "${langName(LocalUiLang.current, s.myLang)} ⇄ ${langName(LocalUiLang.current, s.theirLang)} · " +
                    (domains.firstOrNull { it.first == s.domain }?.second ?: s.domain)
                if (accountPage != null) {
                    PageRow(Icons.Outlined.AccountCircle, SettingsPage.ACCOUNT,
                        accountSummary ?: str(S.account_not_signed_in), features) { page = it }
                }
                if (billingPage != null) {
                    PageRow(Icons.Outlined.ShoppingCart, SettingsPage.BILLING, billingSummary ?: str(S.sum_billing), features) { page = it }
                }
                PageRow(Icons.Outlined.Translate, SettingsPage.LANG, langSum, features) { page = it }
                PageRow(Icons.Outlined.Mic, SettingsPage.AUDIO, str(S.sum_audio), features) { page = it }
                PageRow(Icons.Outlined.FilterAlt, SettingsPage.FILTER, str(S.sum_filter), features) { page = it }
                PageRow(Icons.Outlined.Palette, SettingsPage.DISPLAY, str(S.sum_display), features) { page = it }
                Text(
                    str(S.set_group_advanced),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 64.dp, top = 20.dp, bottom = 4.dp).semantics { heading() },
                )
                PageRow(
                    Icons.Outlined.Memory, SettingsPage.ENGINE,
                    if (!features.engines) s.voice
                    else (if (s.engine == Engine.AUDIO_REALTIME) "Audio Realtime" else "LiveTranslate") + " · " + str(S.sum_engine),
                    features,
                ) { page = it }
                if (features.debug) PageRow(Icons.Outlined.BugReport, SettingsPage.DEBUG, str(S.sum_debug), features) { page = it }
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
                        SettingsPage.LANG -> LanguageSection(s, domains, onChange, onOpenGlossary, features)
                        SettingsPage.AUDIO -> AudioSection(s, onChange, features)
                        SettingsPage.FILTER -> FilterSection(s, onChange, features)
                        SettingsPage.DISPLAY -> DisplaySection(s, onChange, theme, onTheme, uiLanguages, uiLang, onUiLang)
                        SettingsPage.ENGINE -> if (features.engines) EngineSection(s, signedIn, onChange) else VoiceSection(s, onChange)
                        SettingsPage.DEBUG -> DebugSection(s, onChange, debugStats, onClearDebug)
                    }
                }
            }
        }
    }
}

private fun SettingsPage.title(f: SettingsFeatures) = when (this) {
    SettingsPage.ACCOUNT -> S.set_account
    SettingsPage.BILLING -> S.set_billing
    SettingsPage.LANG -> S.set_lang
    SettingsPage.AUDIO -> S.set_audio
    SettingsPage.FILTER -> S.set_filter
    SettingsPage.DISPLAY -> S.set_display
    SettingsPage.ENGINE -> if (f.engines) S.set_engine else S.voice
    SettingsPage.DEBUG -> S.set_debug
}

/** Một dòng của trang đầu: biểu tượng, tên mục, tóm tắt, mũi tên. */
@Composable
private fun PageRow(icon: ImageVector, page: SettingsPage, summary: String, f: SettingsFeatures, onOpen: (SettingsPage) -> Unit) {
    ListItem(
        headlineContent = { Text(str(page.title(f))) },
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
    SectionCard(str(S.set_display)) {
        Toggle(str(S.show_source), str(S.show_source_hint), s.showSource) { onChange(s.copy(showSource = it)) }
        Toggle(str(S.show_pinyin), str(S.show_pinyin_hint), s.showPinyin) { onChange(s.copy(showPinyin = it)) }
        Chips(str(S.text_size), TextSize.entries.map { it to str(it.label) }, s.textSize) {
            onChange(s.copy(textSize = it))
        }
        Chips(str(S.theme), ThemeMode.entries.map { it to str(it.label) }, theme, onTheme)
        if (uiLanguages.isNotEmpty()) Chips(str(S.ui_language), uiLanguages, uiLang, onUiLang)
    }
}

/** Trang của máy không chọn được engine (iPhone): chỉ giọng đọc. */
@Composable
private fun VoiceSection(s: AppSettings, onChange: (AppSettings) -> Unit) {
    SectionCard(str(S.voice)) {
        Field(str(S.voice), s.voice, str(S.voice_live_hint).substringBefore(". ") + ".") { onChange(s.copy(voice = it)) }
    }
}

@Composable
private fun EngineSection(s: AppSettings, signedIn: Boolean, onChange: (AppSettings) -> Unit) {
    SectionCard(str(S.set_engine)) {
        Chips(str(S.set_engine_active), Engine.entries.map { it to str(it.label) }, s.engine) {
            onChange(s.copy(engine = it))
        }
        if (s.apiKey.isBlank() && !(signedIn && s.engine == Engine.LIVE_TRANSLATE)) Hint(str(S.set_no_key))
        HorizontalDivider()
        // Phần dưới chỉ để cấu hình; engine chạy là engine được chọn ở trên. Mặc định mở cấu hình của engine đang dùng.
        var tab by rememberSaveable { mutableStateOf(s.engine) }
        GroupTitle(str(S.set_engine_config))
        Segmented(Engine.entries.map { it to it.shortLabel() }, tab, Modifier.fillMaxWidth()) { tab = it }
        if (tab == Engine.LIVE_TRANSLATE) LiveTab(s, signedIn, onChange) else AudioTab(s, onChange)
    }
}

private fun Engine.shortLabel() = if (this == Engine.AUDIO_REALTIME) "Audio Realtime" else "LiveTranslate"

@Composable
private fun LiveTab(s: AppSettings, signedIn: Boolean, onChange: (AppSettings) -> Unit) {
    Hint(str(S.live_desc))
    if (signedIn) Hint(str(S.live_key_account))
    KeyField(str(S.key_live), s.liveKey) { onChange(s.copy(liveKey = it)) }
    Chips(str(S.region), Region.entries.map { it to str(it.label) }, s.region) { onChange(s.copy(region = it)) }
    Field(str(S.workspace), s.workspaceId, str(S.workspace_hint)) {
        onChange(s.copy(workspaceId = it))
    }
    Field(str(S.voice), s.voice, str(S.voice_live_hint)) { onChange(s.copy(voice = it)) }
    Toggle(str(S.voice_clone), str(S.voice_clone_hint), s.voiceClone) {
        onChange(s.copy(voiceClone = it))
    }
    Hint(str(S.live_domain_hint))
    Advanced {
        Field(str(S.model), s.model, null) { onChange(s.copy(model = it)) }
        Field(str(S.custom_url), s.customUrl, str(S.custom_url_hint)) { onChange(s.copy(customUrl = it)) }
    }
}

@Composable
private fun AudioTab(s: AppSettings, onChange: (AppSettings) -> Unit) {
    Hint(str(S.audio_desc))
    KeyField(str(S.key_audio), s.audioKey) { onChange(s.copy(audioKey = it)) }
    Field(str(S.voice), s.audioVoice, str(S.voice_audio_hint)) { onChange(s.copy(audioVoice = it)) }
    Chips(str(S.style), Style.entries.map { it to str(it.label) }, s.style) { onChange(s.copy(style = it)) }
    Hint(str(S.audio_style_hint))
    Advanced {
        Field(str(S.model), s.audioModel, null) { onChange(s.copy(audioModel = it)) }
        Field(str(S.custom_url), s.customUrl, str(S.custom_url_hint)) { onChange(s.copy(customUrl = it)) }
    }
}

@Composable
private fun LanguageSection(
    s: AppSettings,
    domains: List<Pair<String, String>>,
    onChange: (AppSettings) -> Unit,
    onOpenGlossary: () -> Unit,
    f: SettingsFeatures,
) {
    SectionCard(str(S.set_lang)) {
        Chips(str(S.my_lang), languages(), s.myLang) { onChange(s.copy(myLang = it)) }
        Chips(str(S.their_lang), languages(), s.theirLang) { onChange(s.copy(theirLang = it)) }
        Chips(str(S.domain), domains, s.domain) { onChange(s.copy(domain = it)) }
        OutlinedButton(onClick = onOpenGlossary, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(str(if (f.engines) S.open_glossary else S.ios_open_glossary))
        }
    }
}

@Composable
private fun AudioSection(s: AppSettings, onChange: (AppSettings) -> Unit, f: SettingsFeatures) {
    val mics = MicSource.entries.map { it to str(it.label) }
    val outs = Output.entries.map { it to str(it.label) }
    SectionCard(str(S.set_audio)) {
        GroupTitle(str(S.audio_listen, langName(LocalUiLang.current, s.myLang)))
        if (f.headsetMic) Chips(str(S.mic), mics, s.micSource) { onChange(s.copy(micSource = it)) }
        Chips(str(S.play_to), outs, s.output) { onChange(s.copy(output = it)) }
        HorizontalDivider()
        GroupTitle(str(S.audio_speak, langName(LocalUiLang.current, s.theirLang)))
        if (f.headsetMic) Chips(str(S.mic), mics, s.speakMic) { onChange(s.copy(speakMic = it)) }
        Chips(str(S.play_to), outs, s.speakOutput) { onChange(s.copy(speakOutput = it)) }
        HorizontalDivider()
        // Không mang tai nghe (vd. hai người cầm chung điện thoại): cả hai chiều dùng micro điện thoại, phát ra loa.
        OutlinedButton(
            onClick = {
                onChange(s.copy(micSource = MicSource.PHONE, output = Output.SPEAKER, speakMic = MicSource.PHONE, speakOutput = Output.SPEAKER))
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(str(S.audio_no_headset)) }
        Hint(str(S.audio_no_headset_hint))
        if (f.headsetMic) Hint(str(S.bt_mic_hint)) else {
            Hint(str(S.ios_mic_note))
            Hint(str(S.ios_headphone_note))
        }
    }
}

@Composable
private fun FilterSection(s: AppSettings, onChange: (AppSettings) -> Unit, f: SettingsFeatures) {
    SectionCard(str(S.set_filter)) {
        Toggle(
            str(S.neural_vad),
            str(S.neural_vad_hint),
            s.neuralVad,
        ) { onChange(s.copy(neuralVad = it)) }
        Toggle(
            str(S.edge_lid),
            str(S.edge_lid_hint),
            s.edgeLangId,
        ) { onChange(s.copy(edgeLangId = it)) }
        Toggle(
            str(S.hide_same),
            str(S.hide_same_hint),
            s.hideSameLang,
        ) { onChange(s.copy(hideSameLang = it)) }
        if (f.noiseSuppressor) Toggle(
            str(S.ns),
            str(S.ns_hint),
            s.noiseSuppressor,
        ) { onChange(s.copy(noiseSuppressor = it)) }
        Advanced {
            Toggle(
                str(S.vad),
                str(S.vad_hint),
                s.clientVad,
            ) { onChange(s.copy(clientVad = it)) }
        }
    }
}

@Composable
private fun DebugSection(s: AppSettings, onChange: (AppSettings) -> Unit, stats: Pair<Int, Long>, onClear: () -> Unit) {
    SectionCard(str(S.set_debug)) {
        Toggle(
            str(S.debug_record),
            str(S.debug_record_hint),
            s.debugRecord,
        ) { onChange(s.copy(debugRecord = it)) }
        val (count, bytes) = stats
        if (count > 0 || bytes > 0) {
            Hint(str(S.debug_stats, count, bytes / 1_048_576.0))
            OutlinedButton(onClick = onClear, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(str(S.debug_clear))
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
        supportingText = { Text(str(if (value.isBlank()) S.key_empty else S.key_saved)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun Advanced(content: @Composable () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Disclosure(str(S.advanced), open) { open = !open }
    if (open) Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
}

/** Tài khoản expanda: ai đang đăng nhập, Đăng xuất, Xóa tài khoản (bắt buộc với Google Play và App Store). */
@Composable
fun AccountSection(account: Account) {
    val lang = LocalUiLang.current
    val scope = rememberCoroutineScope()
    val session by account.session.collectAsState()
    var deleting by rememberSaveable { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    SectionCard(str(S.set_account)) {
        val who = session?.let { s -> s.username?.let { "$it · ${s.email}" } ?: s.email }
        Text(
            if (who != null) str(S.account_signed_in, who) else str(S.account_not_signed_in),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (session != null) {
            OutlinedButton(onClick = { scope.launch { account.logout() } }, modifier = Modifier.fillMaxWidth()) {
                Text(str(S.account_logout))
            }
            TextButton(onClick = { deleting = true; error = null; password = "" }, modifier = Modifier.fillMaxWidth()) {
                Text(str(S.account_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { if (!busy) deleting = false },
            title = { Text(str(S.account_delete)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(str(S.account_delete_text))
                    OutlinedTextField(
                        value = password, onValueChange = { password = it },
                        label = { Text(str(S.auth_password)) },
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
                            error = e.text(lang)
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(str(S.account_delete_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { deleting = false }) { Text(str(S.action_cancel)) }
            },
        )
    }
}
