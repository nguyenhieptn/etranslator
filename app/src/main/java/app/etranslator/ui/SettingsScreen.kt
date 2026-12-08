@file:OptIn(ExperimentalMaterial3Api::class)

package app.etranslator.ui

import androidx.activity.compose.BackHandler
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
 * Cài đặt, mỗi nhóm một thẻ: Engine dịch (chọn engine đang dùng + cấu hình riêng của từng engine),
 * Ngôn ngữ & lĩnh vực, Micro & loa theo chế độ, Lọc & tiết kiệm, Hiển thị.
 * Thay đổi chỉ được lưu khi bấm Lưu (nút chính, ở góc trên bên phải).
 */
@Composable
fun SettingsScreen(store: SettingsStore, onClose: () -> Unit) {
    val context = LocalContext.current
    var s by remember { mutableStateOf(store.load()) }
    var glossaryOpen by rememberSaveable { mutableStateOf(false) }
    val uiLanguage = remember { UiLanguage(context) }
    var uiLang by rememberSaveable { mutableStateOf(uiLanguage.current()) }
    val uiTheme = remember { UiTheme(context) }
    var theme by rememberSaveable { mutableStateOf(uiTheme.current()) }
    var debugStats by remember { mutableStateOf(DebugRecorder.stats(context)) }

    if (glossaryOpen) {
        BackHandler { glossaryOpen = false }
        GlossaryScreen(
            store = remember { GlossaryStore(context) },
            selected = s.domain,
            myLang = s.myLang,
            theirLang = s.theirLang,
            onSelect = { s = s.copy(domain = it) },
            onClose = { glossaryOpen = false },
        )
        return
    }

    SettingsContent(
        s = s,
        onChange = { s = it },
        domains = remember { GlossaryStore(context).load().domains.map { it.id to domainLabel(context, it) } },
        uiLanguages = if (uiLanguage.supported) listOf("" to stringResource(R.string.ui_lang_system)) + UiLanguage.OPTIONS else emptyList(),
        uiLang = uiLang,
        onUiLang = { uiLang = it },
        theme = theme,
        onTheme = { theme = it },
        onOpenGlossary = { glossaryOpen = true },
        debugStats = debugStats,
        onClearDebug = {
            DebugRecorder.clear(context)
            debugStats = 0 to 0L
        },
        onClose = onClose,
        onSave = {
            store.save(s)
            onClose()
            // Đổi giao diện hay ngôn ngữ làm Activity dựng lại: lưu cài đặt trước.
            uiTheme.apply(theme)
            uiLanguage.apply(uiLang)
        },
    )
}

/** Phần vẽ của màn Cài đặt, không đụng tới nơi lưu (dựng được trong ScreenshotTest). */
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
    onSave: () -> Unit,
    /** Bản ghi gỡ lỗi đang có: số đoạn âm thanh và tổng dung lượng (byte). */
    debugStats: Pair<Int, Long> = 0 to 0L,
    onClearDebug: () -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back_nosave))
                    }
                },
                actions = {
                    Button(onClick = onSave, modifier = Modifier.padding(end = 12.dp)) { Text(stringResource(R.string.action_save)) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EngineSection(s, onChange)
            LanguageSection(s, domains, onChange, onOpenGlossary)
            AudioSection(s, onChange)
            FilterSection(s, onChange)

            SectionCard(stringResource(R.string.set_display)) {
                Toggle(stringResource(R.string.show_source), stringResource(R.string.show_source_hint), s.showSource) { onChange(s.copy(showSource = it)) }
                Toggle(stringResource(R.string.show_pinyin), stringResource(R.string.show_pinyin_hint), s.showPinyin) { onChange(s.copy(showPinyin = it)) }
                Chips(stringResource(R.string.text_size), TextSize.entries.map { it to stringResource(it.label) }, s.textSize) {
                    onChange(s.copy(textSize = it))
                }
                Chips(stringResource(R.string.theme), ThemeMode.entries.map { it to stringResource(it.label) }, theme, onTheme)
                if (uiLanguages.isNotEmpty()) Chips(stringResource(R.string.ui_language), uiLanguages, uiLang, onUiLang)
                Hint(stringResource(R.string.ui_lang_hint))
            }
            DebugSection(s, onChange, debugStats, onClearDebug)
        }
    }
}

@Composable
private fun EngineSection(s: AppSettings, onChange: (AppSettings) -> Unit) {
    SectionCard(stringResource(R.string.set_engine)) {
        Chips(stringResource(R.string.set_engine_active), Engine.entries.map { it to stringResource(it.label) }, s.engine) {
            onChange(s.copy(engine = it))
        }
        if (s.apiKey.isBlank()) Hint(stringResource(R.string.set_no_key))
        HorizontalDivider()
        // Phần dưới chỉ để cấu hình; engine chạy là engine được chọn ở trên. Mặc định mở cấu hình của engine đang dùng.
        var tab by rememberSaveable { mutableStateOf(s.engine) }
        GroupTitle(stringResource(R.string.set_engine_config))
        Segmented(Engine.entries.map { it to it.shortLabel() }, tab, Modifier.fillMaxWidth()) { tab = it }
        if (tab == Engine.LIVE_TRANSLATE) LiveTab(s, onChange) else AudioTab(s, onChange)
    }
}

private fun Engine.shortLabel() = if (this == Engine.AUDIO_REALTIME) "Audio Realtime" else "LiveTranslate"

@Composable
private fun LiveTab(s: AppSettings, onChange: (AppSettings) -> Unit) {
    Hint(stringResource(R.string.live_desc))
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
        GroupTitle(stringResource(R.string.audio_conv))
        Toggle(
            stringResource(R.string.me_to_speaker),
            stringResource(R.string.me_to_speaker_hint),
            s.meToSpeaker,
        ) { onChange(s.copy(meToSpeaker = it)) }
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
