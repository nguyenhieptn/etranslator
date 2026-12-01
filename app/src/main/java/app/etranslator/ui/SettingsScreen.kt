@file:OptIn(ExperimentalMaterial3Api::class)

package app.etranslator.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.etranslator.data.Engine
import app.etranslator.data.LANGUAGES
import app.etranslator.data.MicSource
import app.etranslator.data.Output
import app.etranslator.data.Region
import app.etranslator.data.SettingsStore

@Composable
fun SettingsScreen(store: SettingsStore, onClose: () -> Unit) {
    var s by remember { mutableStateOf(store.load()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Cài đặt") },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại (không lưu)")
                    }
                },
                actions = {
                    TextButton(onClick = { store.save(s); onClose() }) { Text("Lưu") }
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
            Section("Kết nối")
            val audio = s.engine == Engine.AUDIO_REALTIME
            Chips("Engine", Engine.entries.map { it to it.label }, s.engine) { s = s.copy(engine = it) }
            Text(
                if (audio) "Dùng key gói Token Plan (sk-sp-...). Dịch theo từng câu: chờ dứt câu rồi mới dịch."
                else "Dùng key Model Studio trả theo lượng dùng (sk-...). Dịch liên tục trong khi đang nói.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = s.apiKey,
                onValueChange = { s = s.copy(apiKey = it) },
                label = { Text("API key (Model Studio)") },
                supportingText = { Text("Lưu mã hóa trên máy bằng Android Keystore.") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            if (!audio) {
                Chips("Region", Region.entries.map { it to it.label }, s.region) { s = s.copy(region = it) }
                Field("Workspace ID (tùy chọn)", s.workspaceId, "Để trống thì dùng host dashscope chung của region.") {
                    s = s.copy(workspaceId = it)
                }
            }
            Field("URL WebSocket tùy chỉnh (tùy chọn)", s.customUrl, "Để trống thì dùng địa chỉ mặc định của engine đang chọn.") {
                s = s.copy(customUrl = it)
            }
            if (audio) {
                Field("Model", s.audioModel, null) { s = s.copy(audioModel = it) }
            } else {
                Field("Model", s.model, null) { s = s.copy(model = it) }
            }

            Section("Ngôn ngữ")
            Chips("Tôi nghe / nói tiếng", LANGUAGES, s.myLang) { s = s.copy(myLang = it) }
            Chips("Người đối diện nghe tiếng", LANGUAGES, s.theirLang) { s = s.copy(theirLang = it) }

            Section("Âm thanh")
            Chips("Micro", MicSource.entries.map { it to it.label }, s.micSource) { s = s.copy(micSource = it) }
            Text(
                "Micro tai nghe chỉ dùng khi có tai nghe đang kết nối, nếu không app tự dùng micro điện thoại. " +
                    "Micro Bluetooth làm giảm chất lượng âm thanh phát trong tai nghe.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Chips("Phát bản dịch ra", Output.entries.map { it to it.label }, s.output) { s = s.copy(output = it) }
            Toggle(
                "Lượt \"Tôi nói\" phát ra loa ngoài",
                "Để người đối diện nghe được bản dịch. Tắt thì phát theo lựa chọn ở trên.",
                s.meToSpeaker,
            ) { s = s.copy(meToSpeaker = it) }

            Section("Giọng đọc")
            if (audio) {
                Field("Voice", s.audioVoice, "Để trống thì dùng giọng mặc định của model.") { s = s.copy(audioVoice = it) }
            } else {
                Field("Voice", s.voice, "Mặc định: Tina. Bị bỏ qua khi bật clone giọng.") { s = s.copy(voice = it) }
                Toggle("Clone giọng người nói", "Bản dịch phát bằng giọng giống người đang nói (lấy mẫu 1 lần mỗi phiên).", s.voiceClone) {
                    s = s.copy(voiceClone = it)
                }
            }

            Section("Khác")
            Toggle("Hiện câu gốc", "Hiện cả lời gốc phía trên bản dịch.", s.showSource) { s = s.copy(showSource = it) }
            Toggle("Lọc khoảng lặng trên máy (VAD)", "Không gửi âm thanh khi không ai nói. Tắt nếu người nói ở xa bị mất chữ. Engine Audio Realtime luôn bật.", s.clientVad) {
                s = s.copy(clientVad = it)
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun Field(label: String, value: String, hint: String?, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        supportingText = hint?.let { { Text(it) } },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun <T> Chips(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, name) ->
                FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(name) })
            }
        }
    }
}

@Composable
private fun Toggle(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
