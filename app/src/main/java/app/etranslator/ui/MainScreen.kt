@file:OptIn(ExperimentalMaterial3Api::class)

package app.etranslator.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.etranslator.Direction
import app.etranslator.Entry
import app.etranslator.Mode
import app.etranslator.TranslatorEngine
import app.etranslator.TranslatorService
import app.etranslator.UiState
import app.etranslator.data.SettingsStore
import app.etranslator.data.langName
import app.etranslator.qwen.Link
import java.util.Locale

@Composable
fun MainScreen(engine: TranslatorEngine, store: SettingsStore, onOpenSettings: () -> Unit) {
    val state by engine.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val settings = remember { store.load() }

    // Giữ màn hình sáng khi đang dịch.
    val view = LocalView.current
    DisposableEffect(state.running) {
        view.keepScreenOn = state.running
        onDispose { view.keepScreenOn = false }
    }

    var pending by remember { mutableStateOf<Direction?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.RECORD_AUDIO] == true) TranslatorService.start(context, pending)
    }

    fun start(initial: Direction?) {
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            TranslatorService.start(context, initial)
        } else {
            pending = initial
            val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
            permissionLauncher.launch(wanted.toTypedArray())
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Qwen Dịch") },
                actions = {
                    IconButton(onClick = engine::clearTranscript) {
                        Icon(Icons.Default.Delete, contentDescription = "Xóa nội dung")
                    }
                    IconButton(onClick = onOpenSettings, enabled = !state.running) {
                        Icon(Icons.Default.Settings, contentDescription = "Cài đặt")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(Mode.LISTEN to "Nghe", Mode.CONVERSATION to "Hội thoại").forEachIndexed { i, (mode, label) ->
                    SegmentedButton(
                        selected = state.mode == mode,
                        onClick = { engine.setMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                        enabled = !state.running,
                    ) { Text(label) }
                }
            }

            Text(statusLine(state), style = MaterialTheme.typography.bodySmall)

            state.error?.let { message ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer)
                        TextButton(onClick = engine::dismissError) { Text("Đóng") }
                    }
                }
            }

            Transcript(state.entries, settings.showSource, Modifier.weight(1f).fillMaxWidth())

            Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.mode == Mode.LISTEN) {
                    Button(
                        onClick = { if (state.running) engine.stop() else start(null) },
                        modifier = Modifier.fillMaxWidth().height(64.dp),
                        colors = if (state.running) {
                            ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        } else ButtonDefaults.buttonColors(),
                    ) {
                        Text(
                            if (state.running) "Dừng" else "Bắt đầu nghe → ${langName(settings.myLang)}",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TurnButton(
                            title = "Họ nói",
                            subtitle = "→ ${langName(settings.myLang)} · ${outName(settings.toSpeaker(false))}",
                            selected = state.active == Direction.THEM,
                            modifier = Modifier.weight(1f),
                        ) { toggle(engine, state, Direction.THEM, ::start) }
                        TurnButton(
                            title = "Tôi nói",
                            subtitle = "→ ${langName(settings.theirLang)} · ${outName(settings.toSpeaker(true))}",
                            selected = state.active == Direction.ME,
                            modifier = Modifier.weight(1f),
                        ) { toggle(engine, state, Direction.ME, ::start) }
                    }
                    if (state.running) {
                        OutlinedButton(onClick = engine::stop, modifier = Modifier.fillMaxWidth()) { Text("Kết thúc") }
                    }
                }
            }
        }
    }
}

private fun outName(speaker: Boolean) = if (speaker) "loa ngoài" else "tai nghe"

private fun toggle(engine: TranslatorEngine, state: UiState, dir: Direction, start: (Direction?) -> Unit) {
    if (!state.running) start(dir) else engine.setActive(if (state.active == dir) null else dir)
}

@Composable
private fun TurnButton(title: String, subtitle: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val content: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (selected) "● $title" else title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
    }
    val sized = modifier.height(88.dp)
    val pad = PaddingValues(8.dp)
    if (selected) {
        Button(onClick, sized, contentPadding = pad) { content() }
    } else {
        FilledTonalButton(onClick, sized, contentPadding = pad) { content() }
    }
}

@Composable
private fun Transcript(entries: List<Entry>, showSource: Boolean, modifier: Modifier) {
    val listState = rememberLazyListState()
    val last = entries.lastOrNull()
    LaunchedEffect(entries.size, last?.translation?.length, last?.source?.length) {
        if (entries.isNotEmpty()) listState.scrollToItem(entries.lastIndex, Int.MAX_VALUE / 2)
    }
    if (entries.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(
                "Bản dịch sẽ hiện ở đây.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    LazyColumn(modifier, state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(entries, key = { it.key }) { e ->
            val mine = e.direction == Direction.ME
            Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
                Surface(
                    color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.widthIn(max = 340.dp),
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        if (showSource && e.source.isNotBlank()) {
                            Text(
                                e.source,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(e.translation.ifBlank { "…" }, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

private fun statusLine(state: UiState): String {
    if (!state.running) {
        val hint = if (state.mode == Mode.LISTEN) "Chưa chạy." else "Bấm \"Họ nói\" hoặc \"Tôi nói\" để bắt đầu."
        return if (state.costUsd > 0) "$hint ${cost(state)}" else hint
    }
    val links = state.links.entries.sortedBy { it.key }.joinToString(" · ") { (dir, link) ->
        val name = if (state.mode == Mode.LISTEN) "Kết nối" else if (dir == Direction.ME) "Tôi" else "Họ"
        val status = when (link) {
            Link.CONNECTING -> "đang kết nối…"
            Link.READY -> "sẵn sàng"
            Link.RETRYING -> "mất kết nối, đang thử lại…"
        }
        "$name: $status"
    }
    val paused = if (state.mode == Mode.CONVERSATION && state.active == null) " · đang tạm ngưng thu" else ""
    return if (state.costUsd > 0) "$links$paused · ${cost(state)}" else "$links$paused"
}

private fun cost(state: UiState) = String.format(Locale.US, "Ước tính: $%.3f", state.costUsd)
