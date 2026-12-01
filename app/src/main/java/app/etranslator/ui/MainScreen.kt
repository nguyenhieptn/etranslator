@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.etranslator.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.etranslator.Direction
import app.etranslator.Entry
import app.etranslator.Mode
import app.etranslator.R
import app.etranslator.TranslatorEngine
import app.etranslator.TranslatorService
import app.etranslator.UiState
import app.etranslator.data.GlossaryStore
import app.etranslator.data.Output
import app.etranslator.data.SettingsStore
import app.etranslator.data.domainLabel
import app.etranslator.data.langName
import app.etranslator.qwen.Link
import kotlinx.coroutines.flow.StateFlow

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

    /** Chưa chạy: bắt đầu chiều [dir]. Đang chạy: chạm chiều khác để chuyển, chạm chiều đang sáng để dừng/tạm ngưng. */
    fun press(dir: Direction) {
        when {
            !state.running -> start(dir)
            state.active != dir -> engine.setActive(dir)
            state.mode == Mode.LISTEN -> engine.stop()
            else -> engine.setActive(null)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = engine::clearTranscript) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.clear_transcript))
                    }
                    IconButton(onClick = onOpenSettings, enabled = !state.running) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(Mode.LISTEN to R.string.mode_listen, Mode.CONVERSATION to R.string.mode_conversation)
                    .forEachIndexed { i, (mode, label) ->
                        SegmentedButton(
                            selected = state.mode == mode,
                            onClick = { engine.setMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                            enabled = !state.running,
                        ) { Text(stringResource(label)) }
                    }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                DomainPicker(
                    domains = domains.map { it.id to domainLabel(context, it) },
                    selected = settings.domain,
                    enabled = !state.running,
                ) {
                    settings = settings.copy(domain = it)
                    store.save(settings)
                }
                Spacer(Modifier.weight(1f))
                ConnectionBadge(state)
            }

            StatusPills(state)

            state.error?.let { message ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer)
                        TextButton(onClick = engine::dismissError) { Text(stringResource(R.string.action_close)) }
                    }
                }
            }

            Transcript(state.entries, settings.showSource, settings.showPinyin, settings.textSize.scale, Modifier.weight(1f).fillMaxWidth())

            Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val my = lang(settings.myLang)
                val their = lang(settings.theirLang)
                if (state.mode == Mode.LISTEN) {
                    ActionButton(
                        title = stringResource(R.string.btn_speak_title),
                        subtitle = stringResource(R.string.dir_subtitle, my, their, outName(settings.speakOutput == Output.SPEAKER)),
                        icon = R.drawable.ic_mic,
                        dir = Direction.ME, state = state, engine = engine,
                    ) { press(Direction.ME) }
                    ActionButton(
                        title = stringResource(R.string.btn_listen_title),
                        subtitle = stringResource(R.string.dir_subtitle, their, my, outName(settings.toSpeaker(false))),
                        icon = R.drawable.ic_hearing,
                        dir = Direction.THEM, state = state, engine = engine,
                    ) { press(Direction.THEM) }
                    if (state.running) Hint(stringResource(R.string.hint_switch))
                } else {
                    ActionButton(
                        title = stringResource(R.string.turn_them),
                        subtitle = stringResource(R.string.dir_subtitle, their, my, outName(settings.toSpeaker(false))),
                        icon = R.drawable.ic_hearing,
                        dir = Direction.THEM, state = state, engine = engine,
                    ) { press(Direction.THEM) }
                    ActionButton(
                        title = stringResource(R.string.turn_me),
                        subtitle = stringResource(R.string.dir_subtitle, my, their, outName(settings.toSpeaker(true))),
                        icon = R.drawable.ic_mic,
                        dir = Direction.ME, state = state, engine = engine,
                    ) { press(Direction.ME) }
                    if (state.running) {
                        Hint(stringResource(R.string.hint_conv))
                        OutlinedButton(onClick = engine::stop, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.action_end))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Nút lớn của một chiều dịch. Đang hoạt động: nền đậm, viền sáng nhịp nhàng, thanh âm lượng micro
 * và biểu tượng loa sáng lên khi đang phát bản dịch.
 */
@Composable
private fun ActionButton(
    title: String,
    subtitle: String,
    @DrawableRes icon: Int,
    dir: Direction,
    state: UiState,
    engine: TranslatorEngine,
    onClick: () -> Unit,
) {
    val active = state.running && state.active == dir
    val colors = MaterialTheme.colorScheme
    val container = if (active) colors.primary else colors.secondaryContainer
    val content = if (active) colors.onPrimary else colors.onSecondaryContainer
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = container,
        contentColor = content,
        border = if (active) BorderStroke(3.dp, colors.tertiary.copy(alpha = pulse())) else null,
        modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp),
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), contentDescription = null, Modifier.size(30.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    if (active) activityText(state, engine) else subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = content.copy(alpha = 0.85f),
                )
            }
            if (active) {
                LevelBars(engine.micLevel, lit = state.hearing, color = content)
                Spacer(Modifier.width(10.dp))
                SpeakerGlow(engine.outLevel, color = content)
            }
        }
    }
}

/** Độ sáng viền nhịp nhàng (chỉ gọi cho nút đang hoạt động để không vẽ lại nút khác liên tục). */
@Composable
private fun pulse(): Float {
    val v by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.35f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse",
    )
    return v
}

@Composable
private fun activityText(state: UiState, engine: TranslatorEngine): String {
    val out by engine.outLevel.collectAsStateWithLifecycle()
    return stringResource(
        when {
            out > 0.02f -> R.string.state_playing
            state.hearing -> R.string.state_capturing
            else -> R.string.state_waiting
        }
    )
}

/** 5 cột sóng theo mức âm micro; mờ khi đang chờ (không gửi), sáng khi đang thu và gửi đi. */
@Composable
private fun LevelBars(level: StateFlow<Float>, lit: Boolean, color: Color) {
    val v by level.collectAsStateWithLifecycle()
    Row(Modifier.height(32.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(0.55f, 0.85f, 1f, 0.8f, 0.5f).forEach { w ->
            val h by animateFloatAsState((0.18f + v * w * 1.3f).coerceAtMost(1f), tween(90), label = "bar")
            Box(
                Modifier.width(5.dp).height(32.dp * h)
                    .background(color.copy(alpha = if (lit) 1f else 0.4f), RoundedCornerShape(3.dp))
            )
        }
    }
}

/** Biểu tượng loa sáng theo mức âm bản dịch đang phát. */
@Composable
private fun SpeakerGlow(level: StateFlow<Float>, color: Color) {
    val v by level.collectAsStateWithLifecycle()
    val a by animateFloatAsState(if (v > 0.02f) 0.5f + v / 2 else 0.25f, tween(120), label = "spk")
    Icon(painterResource(R.drawable.ic_volume), contentDescription = null, Modifier.size(26.dp).alpha(a), tint = color)
}

/** Chấm trạng thái kết nối: xanh = sẵn sàng, vàng = đang kết nối, đỏ = mất kết nối. */
@Composable
private fun ConnectionBadge(state: UiState) {
    if (!state.running) return
    val links = state.links.values
    val (color, text) = when {
        links.any { it == Link.RETRYING } -> Color(0xFFE53935) to R.string.link_retrying
        links.isEmpty() || links.any { it == Link.CONNECTING } -> Color(0xFFFFB300) to R.string.link_connecting
        else -> Color(0xFF43A047) to R.string.link_ready
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(text), style = MaterialTheme.typography.labelLarge)
    }
}

/** Các nhãn ngắn: ngôn ngữ vừa nghe thấy, chi phí ước tính, số giây đã chặn. */
@Composable
private fun StatusPills(state: UiState) {
    val pills = buildList {
        if (!state.running) {
            add(stringResource(if (state.mode == Mode.LISTEN) R.string.status_idle_listen else R.string.status_idle_conv))
        }
        if (state.running && state.mode == Mode.CONVERSATION && state.active == null) add(stringResource(R.string.state_paused))
        state.heardLang?.takeIf { state.running }?.let {
            val name = if (it == "nn") stringResource(R.string.lang_noise) else lang(it)
            add(stringResource(if (state.heardDropped) R.string.status_heard_skipped else R.string.status_heard, name))
        }
        if (state.costUsd > 0) add(stringResource(R.string.status_cost, state.costUsd))
        dropped(state)?.let(::add)
    }
    if (pills.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        pills.forEach {
            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Text(
                    it,
                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Chọn nhanh lĩnh vực dịch; chỉ đổi khi đang dừng (lĩnh vực gửi lên lúc mở kết nối). */
@Composable
private fun DomainPicker(domains: List<Pair<String, String>>, selected: String, enabled: Boolean, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip(
            onClick = { open = true },
            enabled = enabled,
            label = { Text(stringResource(R.string.domain_chip, domains.firstOrNull { it.first == selected }?.second ?: selected)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            domains.forEach { (id, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { open = false; onSelect(id) })
            }
        }
    }
}

@Composable
private fun outName(speaker: Boolean) = stringResource(if (speaker) R.string.out_speaker_lc else R.string.out_headphone_lc)

@Composable
private fun lang(code: String) = langName(LocalContext.current, code)

/**
 * Bản dịch: chữ to, đậm vừa, giãn dòng rộng; câu gốc nhỏ và mờ hơn phía trên.
 * Câu mới nhất có viền nổi bật, các câu cũ nhạt dần để mắt tập trung vào câu đang dịch.
 */
@Composable
private fun Transcript(entries: List<Entry>, showSource: Boolean, showPinyin: Boolean, scale: Float, modifier: Modifier) {
    val listState = rememberLazyListState()
    val last = entries.lastOrNull()
    LaunchedEffect(entries.size, last?.translation?.length, last?.source?.length) {
        if (entries.isNotEmpty()) listState.scrollToItem(entries.lastIndex, Int.MAX_VALUE / 2)
    }
    if (entries.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.transcript_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val colors = MaterialTheme.colorScheme
    val translationStyle = TextStyle(fontSize = 21.sp * scale, lineHeight = 30.sp * scale, fontWeight = FontWeight.Medium)
    val sourceStyle = TextStyle(fontSize = 14.sp * scale, lineHeight = 20.sp * scale)
    LazyColumn(modifier, state = listState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(entries, key = { _, e -> e.key }) { i, e ->
            val mine = e.direction == Direction.ME
            val latest = i == entries.lastIndex
            Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
                Surface(
                    color = if (mine) colors.primaryContainer else colors.surfaceContainerHigh,
                    contentColor = if (mine) colors.onPrimaryContainer else colors.onSurface,
                    shape = RoundedCornerShape(18.dp),
                    border = if (latest && !e.skipped) BorderStroke(2.dp, colors.primary) else null,
                    modifier = Modifier.widthIn(max = 360.dp).alpha(if (latest || e.skipped) 1f else 0.82f),
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (e.skipped) {
                            // Câu gốc đã ở ngôn ngữ đích: không dịch, chỉ hiện mờ để biết app đã nghe thấy.
                            Text(
                                "↷ " + e.source.ifBlank { "…" },
                                style = sourceStyle.copy(fontStyle = FontStyle.Italic),
                                color = colors.onSurfaceVariant.copy(alpha = 0.6f),
                            )
                            return@Column
                        }
                        if (showSource && e.source.isNotBlank()) {
                            Text(e.source, style = sourceStyle, color = colors.onSurfaceVariant)
                            if (showPinyin) PinyinLine(e.source, sourceStyle)
                        }
                        Text(e.translation.ifBlank { "…" }, style = translationStyle)
                        if (showPinyin) PinyinLine(e.translation, translationStyle)
                    }
                }
            }
        }
    }
}

/** Dòng pinyin dưới câu có chữ Hán: nhỏ hơn câu đó, màu nhấn để phân biệt. */
@Composable
private fun PinyinLine(text: String, base: TextStyle) {
    val pinyin = remember(text) { Pinyin.of(text) } ?: return
    Text(
        pinyin,
        style = base.copy(fontSize = base.fontSize * 0.78f, lineHeight = base.lineHeight * 0.8f, fontWeight = FontWeight.Normal),
        color = MaterialTheme.colorScheme.tertiary,
    )
}

/** Âm thanh bị chặn trên máy: không tốn ~7 token/s audio vào và ~12,5 token/s audio ra. */
@Composable
private fun dropped(state: UiState): String? {
    if (state.droppedSec <= 0) return null
    val saved = state.droppedSec * (7 * 7.5 + 12.5 * 30.0) / 1_000_000
    return stringResource(R.string.status_dropped, state.droppedSec, saved)
}
