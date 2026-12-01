@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.etranslator.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.etranslator.data.AppSettings
import app.etranslator.data.Engine
import app.etranslator.data.GlossaryStore
import app.etranslator.data.LANGUAGES
import app.etranslator.data.MicSource
import app.etranslator.data.Output
import app.etranslator.data.Region
import app.etranslator.data.SettingsStore
import app.etranslator.data.Style
import app.etranslator.data.TextSize
import app.etranslator.data.langName
import app.etranslator.data.domainLabel
import app.etranslator.R
import androidx.compose.ui.res.stringResource

/**
 * Cài đặt, chia nhóm:
 *  ① Engine dịch: chọn engine đang dùng + mỗi engine một thẻ cấu hình riêng (key, giọng, tùy chọn riêng).
 *  ② Ngôn ngữ & lĩnh vực  ③ Micro & loa theo chế độ  ④ Lọc & tiết kiệm  ⑤ Hiển thị.
 */
@Composable
fun SettingsScreen(store: SettingsStore, onClose: () -> Unit) {
    val context = LocalContext.current
    var s by remember { mutableStateOf(store.load()) }
    var glossaryOpen by rememberSaveable { mutableStateOf(false) }
    val uiLanguage = remember { UiLanguage(context) }
    var uiLang by rememberSaveable { mutableStateOf(uiLanguage.current()) }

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
                    TextButton(onClick = {
                        store.save(s)
                        onClose()
                        uiLanguage.apply(uiLang) // đổi ngôn ngữ làm Activity dựng lại: lưu cài đặt trước
                    }) { Text(stringResource(R.string.action_save)) }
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            EngineSection(s) { s = it }
            LanguageSection(s, onChange = { s = it }, onOpenGlossary = { glossaryOpen = true })
            AudioSection(s) { s = it }
            FilterSection(s) { s = it }

            Section(stringResource(R.string.set_display))
            Toggle(stringResource(R.string.show_source), stringResource(R.string.show_source_hint), s.showSource) { s = s.copy(showSource = it) }
            Toggle(stringResource(R.string.show_pinyin), stringResource(R.string.show_pinyin_hint), s.showPinyin) { s = s.copy(showPinyin = it) }
            Chips(stringResource(R.string.text_size), TextSize.entries.map { it to stringResource(it.label) }, s.textSize) {
                s = s.copy(textSize = it)
            }
            if (uiLanguage.supported) {
                Chips(
                    stringResource(R.string.ui_language),
                    listOf("" to stringResource(R.string.ui_lang_system)) + UiLanguage.OPTIONS,
                    uiLang,
                ) { uiLang = it }
                Hint(stringResource(R.string.ui_lang_hint))
            }
        }
    }
}

@Composable
private fun EngineSection(s: AppSettings, onChange: (AppSettings) -> Unit) {
    Section(stringResource(R.string.set_engine))
    Text(stringResource(R.string.set_engine_active), style = MaterialTheme.typography.bodyMedium)
    Engine.entries.forEach { e ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = s.engine == e, onClick = { onChange(s.copy(engine = e)) })
            Text(stringResource(e.label))
            val key = if (e == Engine.AUDIO_REALTIME) s.audioKey else s.liveKey
            if (key.isBlank()) Hint(stringResource(R.string.set_no_key))
        }
    }
    // Thẻ chỉ để cấu hình; engine chạy là engine được chọn ở trên. Mặc định mở thẻ của engine đang dùng.
    var tab by rememberSaveable { mutableStateOf(s.engine) }
    OutlinedCard(shape = RoundedCornerShape(12.dp)) {
        PrimaryTabRow(selectedTabIndex = tab.ordinal) {
            Engine.entries.forEach { e ->
                Tab(selected = tab == e, onClick = { tab = e }, text = { Text(e.shortLabel()) })
            }
        }
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (tab == Engine.LIVE_TRANSLATE) LiveTab(s, onChange) else AudioTab(s, onChange)
        }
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
private fun LanguageSection(s: AppSettings, onChange: (AppSettings) -> Unit, onOpenGlossary: () -> Unit) {
    val context = LocalContext.current
    val glossary = remember { GlossaryStore(context).load() }
    Section(stringResource(R.string.set_lang))
    Chips(stringResource(R.string.my_lang), languages(), s.myLang) { onChange(s.copy(myLang = it)) }
    Chips(stringResource(R.string.their_lang), languages(), s.theirLang) { onChange(s.copy(theirLang = it)) }
    Chips(stringResource(R.string.domain), glossary.domains.map { it.id to domainLabel(context, it) }, s.domain) { onChange(s.copy(domain = it)) }
    TextButton(onClick = onOpenGlossary) { Text(stringResource(R.string.open_glossary)) }
}

@Composable
private fun AudioSection(s: AppSettings, onChange: (AppSettings) -> Unit) {
    val context = LocalContext.current
    val mics = MicSource.entries.map { it to stringResource(it.label) }
    val outs = Output.entries.map { it to stringResource(it.label) }
    Section(stringResource(R.string.set_audio))
    Text(stringResource(R.string.audio_listen, langName(context, s.myLang)), style = MaterialTheme.typography.titleSmall)
    Chips(stringResource(R.string.mic), mics, s.micSource) { onChange(s.copy(micSource = it)) }
    Chips(stringResource(R.string.play_to), outs, s.output) { onChange(s.copy(output = it)) }
    Text(stringResource(R.string.audio_speak, langName(context, s.theirLang)), style = MaterialTheme.typography.titleSmall)
    Chips(stringResource(R.string.mic), mics, s.speakMic) { onChange(s.copy(speakMic = it)) }
    Chips(stringResource(R.string.play_to), outs, s.speakOutput) { onChange(s.copy(speakOutput = it)) }
    Text(stringResource(R.string.audio_conv), style = MaterialTheme.typography.titleSmall)
    Toggle(
        stringResource(R.string.me_to_speaker),
        stringResource(R.string.me_to_speaker_hint),
        s.meToSpeaker,
    ) { onChange(s.copy(meToSpeaker = it)) }
    Hint(stringResource(R.string.bt_mic_hint))
}

@Composable
private fun FilterSection(s: AppSettings, onChange: (AppSettings) -> Unit) {
    Section(stringResource(R.string.set_filter))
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
    TextButton(onClick = { open = !open }) { Text(stringResource(if (open) R.string.advanced_open else R.string.advanced_closed)) }
    if (open) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
}

@Composable
internal fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp),
    )
}

@Composable
internal fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun Field(label: String, value: String, hint: String?, singleLine: Boolean = true, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        supportingText = hint?.let { { Text(it) } },
        singleLine = singleLine,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun <T> Chips(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, name) ->
                FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(name) })
            }
        }
    }
}

@Composable
internal fun Toggle(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
internal fun languages(): List<Pair<String, String>> = LANGUAGES.map { (code, res) -> code to stringResource(res) }
