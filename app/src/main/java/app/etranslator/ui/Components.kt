@file:OptIn(ExperimentalLayoutApi::class)

package app.etranslator.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.etranslator.data.LANGUAGES

/** false khi thẻ nằm trong trang con của Cài đặt: thanh trên cùng đã có tên mục, không lặp lại tiêu đề thẻ. */
internal val LocalShowSectionTitle = androidx.compose.runtime.compositionLocalOf { true }

/** Một nhóm cài đặt: tiêu đề phía trên, nội dung trong thẻ trắng (Than ở giao diện tối) có viền mảnh, không đổ bóng. */
@Composable
internal fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (LocalShowSectionTitle.current) Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 4.dp, top = 12.dp).semantics { heading() },
        )
        Surface(
            color = colors.surfaceContainerLow,
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, colors.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
        }
    }
}

/** Tiêu đề nhỏ của một cụm tùy chọn bên trong thẻ. */
@Composable
internal fun GroupTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall)
}

@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier, center: Boolean = false) {
    Text(
        text, modifier,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = if (center) TextAlign.Center else TextAlign.Start,
    )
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

/** Chọn một trong vài giá trị: các nhãn hình viên thuốc; nhãn đang chọn đảo màu (đen trên sáng, trắng trên tối). */
@Composable
internal fun <T> Chips(label: String?, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (label != null) Text(label, style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, name) -> Pill(name, selected = value == selected) { onSelect(value) } }
        }
    }
}

@Composable
private fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected,
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) colors.primary else Color.Transparent,
        contentColor = if (selected) colors.onPrimary else colors.onSurface,
        border = if (selected) null else BorderStroke(1.dp, colors.outline),
        modifier = Modifier.semantics { role = Role.RadioButton },
    ) {
        Box(Modifier.heightIn(min = 40.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Bật/tắt một tùy chọn; chạm cả dòng đều được. */
@Composable
internal fun Toggle(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Hint(subtitle)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Hai (hoặc vài) lựa chọn ngang hàng trong một rãnh bo tròn; lựa chọn hiện tại là viên đảo màu. */
@Composable
internal fun <T> Segmented(
    options: List<Pair<T, String>>,
    selected: T,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onSelect: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = modifier.alpha(if (enabled) 1f else 0.5f),
    ) {
        Row(Modifier.padding(4.dp).height(40.dp)) {
            options.forEach { (value, name) ->
                val on = value == selected
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                        .background(if (on) colors.primary else Color.Transparent)
                        .selectable(selected = on, enabled = enabled, role = Role.Tab) { onSelect(value) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        name,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (on) colors.onPrimary else colors.onSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Nhãn bấm để mở danh sách chọn (cặp ngôn ngữ, lĩnh vực). */
@Composable
internal fun SelectChip(text: String, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = Color.Transparent,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outline),
        modifier = Modifier.semantics { contentDescription = description }.alpha(if (enabled) 1f else 0.5f),
    ) {
        Row(Modifier.heightIn(min = 40.dp).padding(start = 16.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(2.dp))
            Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, Modifier.size(20.dp))
        }
    }
}

/** Danh sách thả xuống theo thương hiệu: nền thẻ, viền mảnh, không đổ bóng. */
@Composable
internal fun BrandMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(16.dp),
        containerColor = colors.surfaceContainerLow,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, colors.outline),
        content = content,
    )
}

/** Tiêu đề một nhóm trong danh sách thả xuống (không bấm được). */
@Composable
internal fun MenuLabel(text: String) {
    Text(
        text,
        Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Một mục chọn trong danh sách thả xuống: mục đang chọn có dấu tích ở đầu, không chỉ dựa vào độ đậm của chữ. */
@Composable
internal fun CheckItem(text: String, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
        onClick = onClick,
        leadingIcon = {
            if (selected) Icon(Icons.Default.Check, contentDescription = null) else Spacer(Modifier.size(24.dp))
        },
        modifier = Modifier.semantics { this.selected = selected },
    )
}

/** Dòng bấm để mở/đóng phần nội dung phụ (Nâng cao, Dán nhiều dòng). */
@Composable
internal fun Disclosure(label: String, open: Boolean, onToggle: () -> Unit) {
    val turn by animateFloatAsState(if (open) 0f else -90f, label = "disclosure")
    Row(
        Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onToggle).heightIn(min = 48.dp).padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, Modifier.size(20.dp).rotate(turn))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * Băng thông báo trên màn Dịch. Không tô nền màu: thẻ trắng viền mảnh; lỗi thì viền và dấu gạch chéo màu Đỏ
 * (màu chức năng chỉ dùng cho trạng thái, luôn kèm hình và chữ).
 */
@Composable
internal fun Notice(text: String, action: String, isError: Boolean = false, onAction: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, if (isError) colors.error else colors.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (isError) {
                StatusMark(Status.LOST, on = colors.surfaceContainerLow)
                Spacer(Modifier.width(10.dp))
            }
            Text(text, Modifier.weight(1f).padding(vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
internal fun languages(): List<Pair<String, String>> = LANGUAGES.map { (code, res) -> code to stringResource(res) }
