package app.etranslator.probe

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

// App thử dùng một lần cho người phát triển: chữ trên màn hình viết thẳng ở đây, không qua bộ chuỗi 3 ngôn ngữ của app.

fun MainViewController(): UIViewController {
    val probe = Probe()
    return ComposeUIViewController { ProbeScreen(probe) }
}

private val Ink = Color(0xFF111111)
private val Muted = Color(0xFF666666)

@Composable
fun ProbeScreen(p: Probe) {
    val s by p.state.collectAsState()
    MaterialTheme(colorScheme = lightColorScheme(primary = Ink, onPrimary = Color.White)) {
        Surface(Modifier.fillMaxSize(), color = Color.White) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("EXPanda · thử iOS (giai đoạn 0)", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                KeySection(s, p)
                Route.entries.forEach { r ->
                    val on = s.active == r
                    if (on) {
                        Button(onClick = { p.toggle(r) }, Modifier.fillMaxWidth()) { Text("Dừng · ${r.label}") }
                    } else {
                        OutlinedButton(onClick = { p.toggle(r) }, Modifier.fillMaxWidth(), enabled = s.hasKey || r.target == null) {
                            Text(r.label, color = Ink)
                        }
                    }
                }
                Text(
                    s.active?.let { "ĐANG CHẠY: ${it.label}" } ?: "Đang dừng",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
                Text(
                    "Tai nghe Bluetooth: " + when (val bt = s.bluetooth) {
                        null -> "CHƯA NỐI (âm thanh ở iPhone)"
                        else -> if ("HFP" in bt) "đã nối (micro tai nghe, chất lượng cuộc gọi)" else "đã nối"
                    },
                    fontSize = 14.sp,
                    color = if (s.bluetooth == null) Color(0xFFB3261E) else Ink,
                )
                Text("Kết nối: ${s.link}", fontSize = 14.sp)
                if (s.route.isNotEmpty()) Text("Âm thanh: ${s.route}", fontSize = 14.sp)
                Level("Micro", s.mic)
                Level("Bản dịch", s.out)
                s.error?.let { Text(it, color = Color(0xFFB3261E), fontSize = 14.sp) }
                if (s.cost.isNotEmpty()) Text(s.cost, fontSize = 12.sp, color = Muted)
                if (s.sources.isNotEmpty()) {
                    Text("Câu gốc", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    s.sources.forEach { Text(it.text, color = Muted, fontSize = 15.sp) }
                }
                if (s.translations.isNotEmpty()) {
                    Text("Bản dịch", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    s.translations.forEach { Text(it.text, fontSize = 17.sp) }
                }
                Text("Nhật ký (mới nhất ở trên)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                s.log.takeLast(25).asReversed().forEach {
                    Text(it.substringAfter(' '), fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = Muted)
                }
            }
        }
    }
}

@Composable
private fun KeySection(s: UiState, p: Probe) {
    if (s.hasKey) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("API key: đã lưu trong Keychain", Modifier.weight(1f), fontSize = 14.sp)
            TextButton(onClick = p::clearKey, enabled = s.active == null) { Text("Xóa key") }
        }
        return
    }
    var key by remember { mutableStateOf("") }
    var url by remember { mutableStateOf(s.url) }
    Text("Copy API key LiveTranslate (sk-…) rồi bấm nút dưới; hoặc gõ vào ô.", fontSize = 13.sp, color = Muted)
    Button(onClick = { p.pasteKey(url) }, Modifier.fillMaxWidth()) { Text("Dán key từ bộ nhớ tạm") }
    OutlinedTextField(
        value = key,
        onValueChange = { key = it },
        label = { Text("API key LiveTranslate (sk-…)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = url,
        onValueChange = { url = it },
        label = { Text("Địa chỉ WebSocket") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = { p.saveKey(key, url) }, enabled = key.isNotBlank(), colors = ButtonDefaults.buttonColors()) {
        Text("Lưu key")
    }
}

@Composable
private fun Level(label: String, level: Float) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(72.dp), fontSize = 13.sp, color = Muted)
        Box(Modifier.weight(1f).height(8.dp).background(Color(0xFFE6E6E6))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((level * 5f).coerceIn(0f, 1f)).background(Ink))
        }
    }
}
