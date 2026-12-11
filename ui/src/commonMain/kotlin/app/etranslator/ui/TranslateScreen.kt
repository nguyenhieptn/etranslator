@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.etranslator.ui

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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.etranslator.Direction
import app.etranslator.Entry
import app.etranslator.UiState
import app.etranslator.data.AppSettings
import app.etranslator.data.langName
import app.etranslator.qwen.Link
import app.etranslator.text.S
import kotlinx.coroutines.flow.StateFlow

/** Các thao tác của màn Dịch, tách khỏi phần vẽ để màn hình dựng được mà không cần engine (xem ScreenshotTest). */
class TranslateActions(
    val press: (Direction) -> Unit = {},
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
                        Icon(Icons.Default.Delete, contentDescription = str(S.clear_transcript))
                    }
                    DisplayMenu(display, onTheme = actions.setTheme, onLanguage = actions.setUiLanguage)
                    IconButton(onClick = actions.openSettings, enabled = !state.running) {
                        Icon(Icons.Default.Settings, contentDescription = str(S.settings))
                    }
                },
            )
        },
    ) { padding ->
        val side = Modifier.padding(horizontal = 16.dp)
        Column(Modifier.fillMaxSize().padding(padding)) {
            AnimatedVisibility(visible = !state.running, modifier = side) {
                Column(Modifier.padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LanguagePairPicker(settings.myLang, settings.theirLang, actions.setLanguages)
                        DomainPicker(domains, settings.domain, actions.setDomain)
                    }
                }
            }

            Column(side.padding(top = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusLine(state)
                if (notifOff) {
                    Notice(
                        str(S.notif_off),
                        action = str(S.action_turn_on),
                        onAction = actions.openNotificationSettings,
                    )
                }
                state.error?.let {
                    Notice(it, action = str(S.action_close), isError = true, onAction = actions.dismissError)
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
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Nghe (dùng nhiều nhất) bên phải, gần ngón cái.
                    DirectionButton(
                        title = str(S.btn_speak_title),
                        subtitle = str(S.dir_short, my, their),
                        icon = Vectors.Mic,
                        dir = Direction.ME, state = state, micLevel = micLevel, outLevel = outLevel, compact = true,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) { actions.press(Direction.ME) }
                    DirectionButton(
                        title = str(S.btn_listen_title),
                        // Chữ "Nghe" đã là tên nút: dòng phụ chỉ ghi ngôn ngữ đang nghe.
                        subtitle = str(S.listen_lang, their),
                        icon = Vectors.Hearing,
                        dir = Direction.THEM, state = state, micLevel = micLevel, outLevel = outLevel, compact = true,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) { actions.press(Direction.THEM) }
                }
                if (state.running) Hint(str(S.hint_switch), Modifier.fillMaxWidth(), center = true)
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
    icon: ImageVector,
    dir: Direction,
    state: UiState,
    micLevel: StateFlow<Float>,
    outLevel: StateFlow<Float>,
    /** Nửa bề ngang (tab Nghe): xếp dọc biểu tượng, tên, dòng phụ; thanh âm lượng ở dưới. */
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val active = state.running && state.active == dir
    val colors = MaterialTheme.colorScheme
    val container = if (active) colors.inverseSurface else colors.surfaceContainerLow
    val content = if (active) colors.inverseOnSurface else colors.onSurface
    Surface(
        onClick = onClick,
        shape = if (compact) CircleShape else RoundedCornerShape(28.dp),
        color = container,
        contentColor = content,
        border = if (active) null else BorderStroke(1.dp, colors.outline),
        modifier = modifier.heightIn(min = if (compact) 64.dp else 80.dp).semantics { selected = active },
    ) {
        if (compact) {
            // Nửa bề ngang: một hàng gọn như nút viên thuốc. Đang chạy thì dòng phụ thành sóng micro + loa.
            Row(Modifier.padding(start = 10.dp, end = 14.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).background(content, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, Modifier.size(22.dp), tint = container)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        if (active) {
                            Spacer(Modifier.width(8.dp))
                            StatusMark(linkStatus(state), on = container, breathing = true)
                        }
                    }
                    if (active) {
                        Row(Modifier.height(20.dp), verticalAlignment = Alignment.CenterVertically) {
                            LevelBars(micLevel, lit = state.hearing, color = content, height = 16.dp)
                            Spacer(Modifier.width(8.dp))
                            SpeakerGlow(outLevel, color = content, size = 18.dp)
                        }
                    } else {
                        Text(
                            subtitle, style = MaterialTheme.typography.bodySmall, color = content.copy(alpha = 0.7f),
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            return@Surface
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).background(content, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, Modifier.size(26.dp), tint = container)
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
    val out by outLevel.collectAsState()
    return str(
        when {
            out > 0.02f -> S.state_playing
            state.hearing -> S.state_capturing
            else -> S.state_waiting
        }
    )
}

/** 5 cột sóng theo mức âm micro; mờ khi đang chờ (không gửi), sáng khi đang thu và gửi đi. */
@Composable
private fun LevelBars(level: StateFlow<Float>, lit: Boolean, color: Color, height: Dp = 32.dp) {
    val v by level.collectAsState()
    Row(Modifier.height(height), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(0.55f, 0.85f, 1f, 0.8f, 0.5f).forEach { w ->
            val h by animateFloatAsState((0.18f + v * w * 1.3f).coerceAtMost(1f), tween(90), label = "bar")
            Box(
                Modifier.width(if (height < 24.dp) 3.dp else 5.dp).height(height * h)
                    .background(color.copy(alpha = if (lit) 1f else 0.4f), RoundedCornerShape(3.dp))
            )
        }
    }
}

/** Biểu tượng loa sáng theo mức âm bản dịch đang phát. */
@Composable
private fun SpeakerGlow(level: StateFlow<Float>, color: Color, size: Dp = 26.dp) {
    val v by level.collectAsState()
    val a by animateFloatAsState(if (v > 0.02f) 0.5f + v / 2 else 0.3f, tween(120), label = "spk")
    Icon(Vectors.Volume, contentDescription = null, Modifier.size(size).alpha(a), tint = color)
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

/**
 * Dòng trạng thái DUY NHẤT: dấu (hình + màu chức năng), trạng thái kết nối, rồi các ghi chú ngắn cách nhau bằng " · "
 * (ngôn ngữ vừa nghe thấy, lý do rớt khi đang nối lại, chi phí ước tính, số giây đã chặn). Quá dài thì cắt bằng "…".
 * Trình đọc màn hình đọc lên khi thay đổi.
 */
@Composable
private fun StatusLine(state: UiState) {
    val colors = MaterialTheme.colorScheme
    val status = if (state.running) linkStatus(state) else null
    val head = str(
        when (status) {
            null -> S.status_idle_listen
            Status.PAUSED -> S.state_paused
            Status.LOST -> S.link_retrying
            Status.CONNECTING -> S.link_connecting
            Status.READY -> S.link_ready
        }
    )
    val notes = buildList {
        state.heardLang?.takeIf { state.running }?.let {
            val name = if (it == "nn") str(S.lang_noise) else lang(it)
            add(str(if (state.heardDropped) S.status_heard_skipped else S.status_heard, name))
        }
        // Lý do kỹ thuật của lần rớt gần nhất (nguyên văn từ server/hệ thống), hiện trong lúc đang nối lại.
        if (state.running) state.active?.let { state.linkNotes[it] }?.let { add(it.take(60)) }
        if (state.costUsd > 0) add(str(S.status_cost, state.costUsd))
        if (state.droppedSec > 0) add(str(S.status_dropped, state.droppedSec))
        if (state.running && state.recording) add(str(S.status_debug_rec))
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 24.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (status != null) {
            StatusMark(status, on = colors.background)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = if (status != null) FontWeight.SemiBold else null,
                    color = if (status != null) colors.onBackground else colors.onSurfaceVariant)) {
                    append(head.replaceFirstChar { it.uppercase() }.removeSuffix("."))
                }
                if (notes.isNotEmpty()) withStyle(SpanStyle(color = colors.onSurfaceVariant, fontFeatureSettings = "tnum")) {
                    append("  ·  " + notes.joinToString("  ·  "))
                }
            },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Chọn cặp ngôn ngữ ngay trên màn Dịch (chỉ khi đang dừng: ngôn ngữ gửi lên lúc mở kết nối).
 * Chọn trùng với ngôn ngữ phía bên kia thì hai phía đổi chỗ cho nhau.
 */
@Composable
private fun LanguagePairPicker(my: String, their: String, onChange: (my: String, their: String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val pair = str(S.lang_pair, lang(my), lang(their))
    SelectChip(pair, description = str(S.lang_pair_title) + ": " + pair) { open = true }
    if (!open) return
    ModalBottomSheet(onDismissRequest = { open = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(str(S.lang_pair_title), style = MaterialTheme.typography.titleLarge)
            Chips(str(S.my_lang), languages(), my) { if (it == their) onChange(it, my) else onChange(it, their) }
            Chips(str(S.their_lang), languages(), their) { if (it == my) onChange(their, it) else onChange(my, it) }
        }
    }
}

/** Chọn nhanh lĩnh vực dịch; chỉ đổi khi đang dừng (lĩnh vực gửi lên lúc mở kết nối). */
@Composable
private fun DomainPicker(domains: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val name = domains.firstOrNull { it.first == selected }?.second ?: selected
    Box {
        // Trên ô chỉ hiện tên ngắn (phần trước " – "), menu vẫn hiện tên đầy đủ: để vừa một hàng cùng ô ngôn ngữ.
        SelectChip(name.substringBefore(" – ").take(18), description = str(S.domain_chip, name)) { open = true }
        BrandMenu(expanded = open, onDismiss = { open = false }) {
            domains.forEach { (id, label) ->
                CheckItem(label, selected = id == selected) { open = false; onSelect(id) }
            }
        }
    }
}


@Composable
private fun lang(code: String) = langName(LocalUiLang.current, code)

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
            Text(str(S.transcript_empty), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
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
