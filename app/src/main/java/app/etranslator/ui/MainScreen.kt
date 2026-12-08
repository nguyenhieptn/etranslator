@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.etranslator.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.etranslator.Direction
import app.etranslator.Entry
import app.etranslator.Mode
import app.etranslator.R
import app.etranslator.TranslatorEngine
import app.etranslator.TranslatorService
import app.etranslator.UiState
import app.etranslator.data.AppSettings
import app.etranslator.data.GlossaryStore
import app.etranslator.data.Output
import app.etranslator.data.SettingsStore
import app.etranslator.data.domainLabel
import app.etranslator.data.langName
import app.etranslator.qwen.Link
import kotlinx.coroutines.flow.StateFlow

/** Các thao tác của màn Dịch, tách khỏi phần vẽ để màn hình dựng được mà không cần engine (xem ScreenshotTest). */
class TranslateActions(
    val press: (Direction) -> Unit = {},
    val setMode: (Mode) -> Unit = {},
    val end: () -> Unit = {},
    val clear: () -> Unit = {},
    val dismissError: () -> Unit = {},
    val openSettings: () -> Unit = {},
    val openNotificationSettings: () -> Unit = {},
    val setDomain: (String) -> Unit = {},
    val setLanguages: (my: String, their: String) -> Unit = { _, _ -> },
    val setTheme: (ThemeMode) -> Unit = {},
    val setUiLanguage: (String) -> Unit = {},
)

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
            state.mode == Mode.LISTEN -> engine.stop()
            else -> engine.setActive(null)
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
    val uiLanguages = if (uiLanguage.supported) listOf("" to stringResource(R.string.ui_lang_system)) + UiLanguage.OPTIONS else emptyList()

    TranslateScreen(
        state = state,
        settings = settings,
        domains = domains.map { it.id to domainLabel(context, it) },
        micLevel = engine.micLevel,
        outLevel = engine.outLevel,
        notifOff = notifOff,
        display = DisplayChoice(theme, uiLang, uiLanguages),
        actions = TranslateActions(
            press = ::press,
            setMode = engine::setMode,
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

/**
 * Màn Dịch (docs/ux/ux-spec.md, mục 5.1). Từ trên xuống: logo; phần chuẩn bị (chế độ, cặp ngôn ngữ, lĩnh vực);
 * trạng thái; bản ghi; hai nút chiều dịch trong tầm ngón cái. Khi đang dịch, phần chuẩn bị thu lại
 * (không đổi được lúc đang chạy) để màn hình chỉ còn trạng thái, bản ghi và hai nút.
 */
@Composable
fun TranslateScreen(
    state: UiState,
    settings: AppSettings,
    domains: List<Pair<String, String>>,
    micLevel: StateFlow<Float>,
    outLevel: StateFlow<Float>,
    notifOff: Boolean,
    display: DisplayChoice,
    actions: TranslateActions,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Lockup() },
                actions = {
                    IconButton(onClick = actions.clear, enabled = state.entries.isNotEmpty()) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.clear_transcript))
                    }
                    DisplayMenu(display, onTheme = actions.setTheme, onLanguage = actions.setUiLanguage)
                    IconButton(onClick = actions.openSettings, enabled = !state.running) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings))
                    }
                },
            )
        },
    ) { padding ->
        val side = Modifier.padding(horizontal = 16.dp)
        Column(Modifier.fillMaxSize().padding(padding)) {
            AnimatedVisibility(visible = !state.running, modifier = side) {
                Column(Modifier.padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Segmented(
                        options = listOf(
                            Mode.LISTEN to stringResource(R.string.mode_listen),
                            Mode.CONVERSATION to stringResource(R.string.mode_conversation),
                        ),
                        selected = state.mode,
                        modifier = Modifier.fillMaxWidth(),
                        onSelect = actions.setMode,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LanguagePairPicker(settings.myLang, settings.theirLang, actions.setLanguages)
                        DomainPicker(domains, settings.domain, actions.setDomain)
                    }
                }
            }

            Column(side.padding(top = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusLine(state)
                StatusNotes(state)
                if (notifOff) {
                    Notice(
                        stringResource(R.string.notif_off),
                        action = stringResource(R.string.action_turn_on),
                        onAction = actions.openNotificationSettings,
                    )
                }
                state.error?.let {
                    Notice(it, action = stringResource(R.string.action_close), isError = true, onAction = actions.dismissError)
                }
            }

            // Bản ghi nằm giữa hai đường kẻ: phía trên là trạng thái, phía dưới là hai nút bấm.
            HorizontalDivider()
            Transcript(
                state.entries, settings.showSource, settings.showPinyin, settings.textSize.scale,
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
            )
            HorizontalDivider()

            Column(side.padding(top = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val my = lang(settings.myLang)
                val their = lang(settings.theirLang)
                val listen = state.mode == Mode.LISTEN
                val them = @Composable {
                    DirectionButton(
                        title = stringResource(if (listen) R.string.btn_listen_title else R.string.turn_them),
                        subtitle = stringResource(R.string.dir_subtitle, their, my, outName(settings.toSpeaker(false))),
                        icon = R.drawable.ic_hearing,
                        dir = Direction.THEM, state = state, micLevel = micLevel, outLevel = outLevel,
                    ) { actions.press(Direction.THEM) }
                }
                val me = @Composable {
                    val speaker = if (listen) settings.speakOutput == Output.SPEAKER else settings.toSpeaker(true)
                    DirectionButton(
                        title = stringResource(if (listen) R.string.btn_speak_title else R.string.turn_me),
                        subtitle = stringResource(R.string.dir_subtitle, my, their, outName(speaker)),
                        icon = R.drawable.ic_mic,
                        dir = Direction.ME, state = state, micLevel = micLevel, outLevel = outLevel,
                    ) { actions.press(Direction.ME) }
                }
                // Tab Nghe: nút Nghe (dùng nhiều nhất) nằm dưới cùng, gần ngón cái. Hội thoại: lượt của họ trước, lượt của tôi sau.
                if (listen) {
                    me()
                    them()
                    if (state.running) Hint(stringResource(R.string.hint_switch), Modifier.fillMaxWidth(), center = true)
                } else {
                    them()
                    me()
                    if (state.running) {
                        Hint(stringResource(R.string.hint_conv), Modifier.fillMaxWidth(), center = true)
                        OutlinedButton(onClick = actions.end, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.action_end))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Nút lớn của một chiều dịch. Lúc nghỉ: thẻ sáng có viền, đĩa biểu tượng tròn đặc như tai gấu.
 * Đang hoạt động: nền đảo màu, kèm dấu trạng thái kết nối, thanh âm lượng micro và biểu tượng loa.
 */
@Composable
private fun DirectionButton(
    title: String,
    subtitle: String,
    @DrawableRes icon: Int,
    dir: Direction,
    state: UiState,
    micLevel: StateFlow<Float>,
    outLevel: StateFlow<Float>,
    onClick: () -> Unit,
) {
    val active = state.running && state.active == dir
    val colors = MaterialTheme.colorScheme
    val container = if (active) colors.inverseSurface else colors.surfaceContainerLow
    val content = if (active) colors.inverseOnSurface else colors.onSurface
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(28.dp),
        color = container,
        contentColor = content,
        border = if (active) null else BorderStroke(1.dp, colors.outline),
        modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp).semantics { selected = active },
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).background(content, CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), contentDescription = null, Modifier.size(26.dp), tint = container)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
                    if (active) {
                        Spacer(Modifier.width(10.dp))
                        StatusMark(linkStatus(state), on = container, breathing = true)
                    }
                }
                Text(
                    if (active) activityText(state, outLevel) else subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = content.copy(alpha = if (active) 0.8f else 0.7f),
                )
            }
            if (active) {
                Spacer(Modifier.width(8.dp))
                LevelBars(micLevel, lit = state.hearing, color = content)
                Spacer(Modifier.width(10.dp))
                SpeakerGlow(outLevel, color = content)
            }
        }
    }
}

@Composable
private fun activityText(state: UiState, outLevel: StateFlow<Float>): String {
    val out by outLevel.collectAsStateWithLifecycle()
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
    val a by animateFloatAsState(if (v > 0.02f) 0.5f + v / 2 else 0.3f, tween(120), label = "spk")
    Icon(painterResource(R.drawable.ic_volume), contentDescription = null, Modifier.size(26.dp).alpha(a), tint = color)
}

/**
 * Trạng thái kết nối theo CHIỀU ĐANG DÙNG: chiều còn lại (mở sẵn để đổi chiều nhanh) có rớt cũng không
 * ảnh hưởng việc đang dịch. Sẵn sàng / đang nối / nối lại chưa được, đang chờ thử tiếp.
 */
private fun linkStatus(state: UiState): Status {
    val links: Collection<Link> = state.active?.let { state.links[it] }?.let { listOf(it) } ?: state.links.values
    return when {
        links.any { it == Link.RETRYING } -> Status.LOST
        links.isEmpty() || links.any { it == Link.CONNECTING } -> Status.CONNECTING
        else -> Status.READY
    }
}

/** Dòng trạng thái: dấu (hình + màu chức năng) và chữ; trình đọc màn hình đọc lên khi thay đổi. */
@Composable
private fun StatusLine(state: UiState) {
    val colors = MaterialTheme.colorScheme
    val status = when {
        !state.running -> null
        state.mode == Mode.CONVERSATION && state.active == null -> Status.PAUSED
        else -> linkStatus(state)
    }
    val text = stringResource(
        when (status) {
            null -> if (state.mode == Mode.LISTEN) R.string.status_idle_listen else R.string.status_idle_conv
            Status.PAUSED -> R.string.state_paused
            Status.LOST -> R.string.link_retrying
            Status.CONNECTING -> R.string.link_connecting
            Status.READY -> R.string.link_ready
        }
    )
    val locale = LocalConfiguration.current.locales[0]
    Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
        if (status != null) {
            StatusMark(status, on = colors.background)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text.replaceFirstChar { it.titlecase(locale) },
            style = if (status != null) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            color = if (status != null) colors.onBackground else colors.onSurfaceVariant,
        )
    }
}

/** Các ghi chú ngắn dưới dòng trạng thái: ngôn ngữ vừa nghe thấy, lý do rớt kết nối, chi phí ước tính, số giây đã chặn. */
@Composable
private fun StatusNotes(state: UiState) {
    val notes = buildList {
        state.heardLang?.takeIf { state.running }?.let {
            val name = if (it == "nn") stringResource(R.string.lang_noise) else lang(it)
            add(stringResource(if (state.heardDropped) R.string.status_heard_skipped else R.string.status_heard, name))
        }
        // Lý do kỹ thuật của lần rớt gần nhất (nguyên văn từ server/hệ thống), hiện trong lúc đang nối lại.
        if (state.running) {
            (state.active?.let { state.linkNotes[it] } ?: state.linkNotes.values.firstOrNull().takeIf { state.active == null })
                ?.let { add(it.take(90)) }
        }
        if (state.costUsd > 0) add(stringResource(R.string.status_cost, state.costUsd))
        dropped(state)?.let(::add)
        if (state.running && state.recording) add(stringResource(R.string.status_debug_rec))
    }
    if (notes.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        notes.forEach {
            Surface(shape = CircleShape, color = Color.Transparent, border = BorderStroke(1.dp, colors.outlineVariant)) {
                Text(
                    it,
                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Chọn cặp ngôn ngữ ngay trên màn Dịch (chỉ khi đang dừng: ngôn ngữ gửi lên lúc mở kết nối).
 * Chọn trùng với ngôn ngữ phía bên kia thì hai phía đổi chỗ cho nhau.
 */
@Composable
private fun LanguagePairPicker(my: String, their: String, onChange: (my: String, their: String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val pair = stringResource(R.string.lang_pair, lang(my), lang(their))
    SelectChip(pair, description = stringResource(R.string.lang_pair_title) + ": " + pair) { open = true }
    if (!open) return
    ModalBottomSheet(onDismissRequest = { open = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.lang_pair_title), style = MaterialTheme.typography.titleLarge)
            Chips(stringResource(R.string.my_lang), languages(), my) { if (it == their) onChange(it, my) else onChange(it, their) }
            Chips(stringResource(R.string.their_lang), languages(), their) { if (it == my) onChange(their, it) else onChange(my, it) }
        }
    }
}

/** Chọn nhanh lĩnh vực dịch; chỉ đổi khi đang dừng (lĩnh vực gửi lên lúc mở kết nối). */
@Composable
private fun DomainPicker(domains: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val name = domains.firstOrNull { it.first == selected }?.second ?: selected
    Box {
        SelectChip(name, description = stringResource(R.string.domain_chip, name)) { open = true }
        BrandMenu(expanded = open, onDismiss = { open = false }) {
            domains.forEach { (id, label) ->
                CheckItem(label, selected = id == selected) { open = false; onSelect(id) }
            }
        }
    }
}

@Composable
private fun outName(speaker: Boolean) = stringResource(if (speaker) R.string.out_speaker_lc else R.string.out_headphone_lc)

@Composable
private fun lang(code: String) = langName(LocalContext.current, code)

/**
 * Bản ghi. Hai màu của thương hiệu là hai người đang nói: lời của họ là bong bóng sáng bên trái,
 * lời của tôi là bong bóng đảo màu bên phải. Bản dịch chữ to, đậm vừa, tương phản tối đa; câu gốc nhỏ và nhạt hơn.
 * Câu mới nhất có viền đậm, các câu cũ nhạt đi một bậc (vẫn đủ tương phản để đọc lại).
 */
@Composable
private fun Transcript(entries: List<Entry>, showSource: Boolean, showPinyin: Boolean, scale: Float, modifier: Modifier) {
    val listState = rememberLazyListState()
    val last = entries.lastOrNull()
    LaunchedEffect(entries.size, last?.translation?.length, last?.source?.length) {
        if (entries.isNotEmpty()) listState.scrollToItem(entries.lastIndex, Int.MAX_VALUE / 2)
    }
    val colors = MaterialTheme.colorScheme
    if (entries.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.transcript_empty), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
        }
        return
    }
    val translationStyle = TextStyle(fontSize = 21.sp * scale, lineHeight = 30.sp * scale, fontWeight = FontWeight.Medium)
    val sourceStyle = TextStyle(fontSize = 14.sp * scale, lineHeight = 20.sp * scale)
    LazyColumn(
        modifier, state = listState,
        verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp),
    ) {
        itemsIndexed(entries, key = { _, e -> e.key }) { i, e ->
            val mine = e.direction == Direction.ME
            val latest = i == entries.lastIndex
            Box(
                Modifier.fillMaxWidth().padding(start = if (mine) 28.dp else 0.dp, end = if (mine) 0.dp else 28.dp),
                contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                if (e.skipped) {
                    // Câu gốc đã ở ngôn ngữ đích: không dịch, chỉ hiện một dòng nhạt để biết app đã nghe thấy.
                    Text(
                        "↷ " + e.source.ifBlank { "…" },
                        Modifier.padding(horizontal = 16.dp),
                        style = sourceStyle.copy(fontStyle = FontStyle.Italic),
                        color = colors.onSurfaceVariant,
                    )
                    return@Box
                }
                // Câu cũ: chỉ chữ nhạt đi một bậc, nền bong bóng vẫn đúng đen/trắng (không thành xám).
                val ink = (if (mine) colors.inverseOnSurface else colors.onSurface).copy(alpha = if (latest) 1f else 0.84f)
                Surface(
                    color = if (mine) colors.inverseSurface else colors.surfaceContainerLow,
                    contentColor = ink,
                    shape = BubbleShape(22.dp, BUBBLE_TAIL, tailAtEnd = mine),
                    border = when {
                        mine -> null
                        latest -> BorderStroke(2.dp, colors.onSurface)
                        else -> BorderStroke(1.dp, colors.outlineVariant)
                    },
                ) {
                    Column(
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp + BUBBLE_TAIL),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val quiet = ink.copy(alpha = ink.alpha * 0.68f)
                        if (showSource && e.source.isNotBlank()) {
                            Text(e.source, style = sourceStyle, color = quiet)
                            if (showPinyin) PinyinLine(e.source, sourceStyle, quiet)
                        }
                        Text(e.translation.ifBlank { "…" }, style = translationStyle)
                        if (showPinyin) PinyinLine(e.translation, translationStyle, quiet)
                    }
                }
            }
        }
    }
}

/** Đoạn đuôi thò xuống dưới mỗi bong bóng của bản ghi. */
private val BUBBLE_TAIL = 7.dp

/** Dòng pinyin dưới câu có chữ Hán: nhỏ hơn câu đó, nhạt hơn (thương hiệu không có màu nhấn). */
@Composable
private fun PinyinLine(text: String, base: TextStyle, color: Color) {
    val pinyin = remember(text) { Pinyin.of(text) } ?: return
    Text(
        pinyin,
        style = base.copy(fontSize = base.fontSize * 0.78f, lineHeight = base.lineHeight * 0.8f, fontWeight = FontWeight.Normal),
        color = color,
    )
}

/** Âm thanh bị chặn trên máy: không tốn ~7 token/s audio vào và ~12,5 token/s audio ra. */
@Composable
private fun dropped(state: UiState): String? {
    if (state.droppedSec <= 0) return null
    val saved = state.droppedSec * (7 * 7.5 + 12.5 * 30.0) / 1_000_000
    return stringResource(R.string.status_dropped, state.droppedSec, saved)
}
