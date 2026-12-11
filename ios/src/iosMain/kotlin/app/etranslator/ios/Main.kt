package app.etranslator.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.window.ComposeUIViewController
import app.etranslator.account.ApiError
import app.etranslator.platform.Log
import app.etranslator.qwen.Link
import kotlinx.coroutines.launch
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIViewController

fun nowMs(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

private val account by lazy { IosAccount() }
private val engine by lazy { Engine(account) }

fun MainViewController(): UIViewController {
    Log.sink = { source, message -> LogFile.append("${LogFile.stamp()} $source: ${message.replace('\n', ' ')}") }
    return ComposeUIViewController { ExpandaApp() }
}

// Màu thương hiệu: chỉ đen, trắng, xám (docs/brand/brand-identity.md); 3 màu chức năng chỉ cho trạng thái.
private val Bamboo = Color(0xFF2E7D4F)
private val Amber = Color(0xFFB7791F)
private val Red = Color(0xFFC0392B)

@Composable
fun ExpandaApp() {
    val dark = isSystemInDarkTheme()
    val colors = if (dark) {
        darkColorScheme(
            primary = Color.White, onPrimary = Color.Black, background = Color(0xFF111111), surface = Color(0xFF111111),
            onBackground = Color.White, onSurface = Color.White, surfaceVariant = Color(0xFF2A2A2A),
            onSurfaceVariant = Color(0xFFB0B0B0), outline = Color(0xFF5A5A5A),
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF111111), onPrimary = Color.White, background = Color(0xFFF5F4F1),
            surface = Color(0xFFF5F4F1), onBackground = Color(0xFF111111), onSurface = Color(0xFF111111),
            surfaceVariant = Color.White, onSurfaceVariant = Color(0xFF5F5F5F), outline = Color(0xFF8A8A8A),
        )
    }
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val session by account.session.collectAsState()
            if (session == null) AuthScreen() else TranslateScreen()
        }
    }
}

// ---------------------------------------------------------------- đăng nhập / đăng ký
private enum class AuthStep { LOGIN, REGISTER, VERIFY }

@Composable
private fun AuthScreen() {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(AuthStep.LOGIN) }
    var login by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }

    fun run(block: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (e: ApiError) {
                if (e.code == "email_not_verified" && e.email != null) {
                    email = e.email!!
                    step = AuthStep.VERIFY
                    runCatching { account.sendCode(email) }
                    info = "Đã gửi mã xác minh tới $email."
                } else {
                    error = Texts.error(e)
                }
            } catch (e: Exception) {
                error = e.message ?: "Lỗi"
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        Text("expanda", fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Text("Phiên dịch giọng nói Việt ⇄ Trung", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        when (step) {
            AuthStep.LOGIN -> {
                Field(login, { login = it }, "Tên đăng nhập hoặc email", KeyboardType.Email)
                Field(password, { password = it }, "Mật khẩu", KeyboardType.Password, secret = true)
                Button(
                    onClick = { run { account.login(login.trim(), password) } },
                    enabled = !busy && login.isNotBlank() && password.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text(if (busy) "Đang đăng nhập…" else "Đăng nhập") }
                GoogleButton(busy) {
                    run {
                        val token = try {
                            GoogleSignIn.idToken()
                        } catch (e: Exception) {
                            Log.log("account", "google sign-in error: ${e.message}")
                            error = Texts.GOOGLE_FAILED
                            null
                        }
                        if (token != null) account.google(token) else if (GoogleSignIn.failed) error = Texts.GOOGLE_FAILED
                    }
                }
                TextButton(onClick = { step = AuthStep.REGISTER; error = null }) { Text("Chưa có tài khoản? Đăng ký") }
            }
            AuthStep.REGISTER -> {
                Field(username, { username = it.lowercase() }, "Tên đăng nhập", KeyboardType.Ascii)
                Field(email, { email = it }, "Email", KeyboardType.Email)
                Field(password, { password = it }, "Mật khẩu (ít nhất 8 ký tự)", KeyboardType.Password, secret = true)
                Text("Tài khoản mới được dùng thử 10 phút.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                Button(
                    onClick = {
                        run {
                            account.register(username.trim(), email.trim(), password)
                            step = AuthStep.VERIFY
                            info = "Đã gửi mã 6 số tới ${email.trim()}."
                        }
                    },
                    enabled = !busy && username.isNotBlank() && email.isNotBlank() && password.length >= 8,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text(if (busy) "Đang tạo…" else "Tạo tài khoản") }
                TextButton(onClick = { step = AuthStep.LOGIN; error = null }) { Text("Đã có tài khoản? Đăng nhập") }
            }
            AuthStep.VERIFY -> {
                Field(code, { code = it.filter(Char::isDigit).take(6) }, "Mã 6 số trong email", KeyboardType.Number)
                Button(
                    onClick = { run { account.verify(email.trim(), code) } },
                    enabled = !busy && code.length == 6,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("Xác minh") }
                TextButton(onClick = { run { account.sendCode(email.trim()); info = "Đã gửi lại mã." } }, enabled = !busy) {
                    Text("Gửi lại mã")
                }
                TextButton(onClick = { step = AuthStep.LOGIN; error = null }) { Text("Quay lại đăng nhập") }
            }
        }
        info?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp) }
        error?.let { Text(it, color = Red, fontSize = 14.sp) }
    }
}

@Composable
private fun GoogleButton(busy: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        Text("hoặc", Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    }
    // Theo quy định thương hiệu của Google: logo G bốn màu, nền trắng viền #747775 (sáng) / #131314 viền #8E918F (tối).
    val dark = isSystemInDarkTheme()
    androidx.compose.material3.OutlinedButton(
        onClick = onClick, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            containerColor = if (dark) Color(0xFF131314) else Color.White,
            contentColor = if (dark) Color(0xFFE3E3E3) else Color(0xFF1F1F1F),
        ),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (dark) Color(0xFF8E918F) else Color(0xFF747775)),
    ) {
        GoogleG(Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text("Tiếp tục với Google", fontWeight = FontWeight.Medium, fontSize = 15.sp)
    }
}

/** Logo "G" chính thức của Google (khung 48 × 48), giữ nguyên màu. */
private val GOOGLE_G = listOf(
    0xFFEA4335 to "M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z",
    0xFF4285F4 to "M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z",
    0xFFFBBC05 to "M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z",
    0xFF34A853 to "M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z",
).map { (c, d) -> Color(c) to androidx.compose.ui.graphics.vector.PathParser().parsePathString(d).toPath() }

@Composable
private fun GoogleG(modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val k = size.minDimension / 48f
        scale(k, k, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            GOOGLE_G.forEach { (c, p) -> drawPath(p, c) }
        }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, type: KeyboardType, secret: Boolean = false) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
}

// ---------------------------------------------------------------- màn Dịch
@Composable
private fun TranslateScreen() {
    val st by engine.state.collectAsState()
    val balance by account.balance.collectAsState()
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { account.billing() } }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("expanda", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { menu = !menu }) { Text(if (menu) "Đóng" else "Tài khoản") }
        }
        if (menu) {
            val s = account.session.collectAsState().value
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(s?.username ?: s?.email.orEmpty(), fontWeight = FontWeight.Bold)
                Text(s?.email.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                balance?.let { Text("Còn ${minutes(it)}", fontSize = 14.sp) }
                TextButton(onClick = { scope.launch { engine.stop(); account.logout() } }) { Text("Đăng xuất", color = Red) }
            }
        }
        if (!st.running) {
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("${Texts.langName(st.myLang)} ⇄ ${Texts.langName(st.theirLang)}") {
                    engine.setTheirLang(if (st.theirLang == "zh") "en" else "zh")
                }
            }
        }
        StatusLine(st, balance)
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
        Transcript(st, Modifier.weight(1f))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DirButton(
                "Nói", "${Texts.langName(st.myLang)} → ${Texts.langName(st.theirLang)}", "🎙",
                st, Dir.ME, Modifier.weight(1f).fillMaxHeight(),
            )
            DirButton(
                "Nghe", "Tiếng ${Texts.langName(st.theirLang)}", "👂",
                st, Dir.THEM, Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

private fun minutes(seconds: Double): String {
    val m = (seconds / 60).toInt()
    return if (m >= 1) "$m phút" else "${seconds.toInt().coerceAtLeast(0)} giây"
}

@Composable
private fun Chip(text: String, onClick: () -> Unit) {
    Box(
        Modifier.border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(50)).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) { Text("$text  ⌄", fontSize = 16.sp, fontWeight = FontWeight.Medium) }
}

@Composable
private fun StatusLine(st: EngineState, balance: Double?) {
    val link = st.active?.let { st.links[it] }
    val (color, head) = when {
        st.error != null -> Red to st.error
        !st.running -> MaterialTheme.colorScheme.onSurfaceVariant to "Chạm Nghe hoặc Nói để bắt đầu"
        link == Link.READY -> Bamboo to (if (st.hearing) "Đang nghe…" else "Sẵn sàng")
        link == Link.RETRYING -> Red to "Mất kết nối, đang thử lại…"
        else -> Amber to "Đang kết nối…"
    }
    val notes = buildList {
        if (st.running && link != Link.READY) st.linkNote?.let { add(it) }
        if (st.running) st.heardLang?.let { add(Texts.heard(it, st.heardDropped)) }
        if (st.droppedSec > 0) add(Texts.blockedSeconds(st.droppedSec))
        if (st.costUsd > 0) add("$" + ((st.costUsd * 100).toInt() / 100.0).toString())
        balance?.let { add("còn ${minutes(it)}") }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (st.running || st.error != null) {
            Box(Modifier.size(10.dp).background(color, CircleShape))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            (listOf(head) + notes).joinToString("  ·  "),
            color = if (st.error != null) Red else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Transcript(st: EngineState, modifier: Modifier) {
    val list = rememberLazyListState()
    LaunchedEffect(st.lines.size, st.lines.lastOrNull()?.translation?.length) {
        if (st.lines.isNotEmpty()) list.animateScrollToItem(st.lines.lastIndex)
    }
    if (st.lines.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("Bản dịch sẽ hiện ở đây.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 18.sp)
        }
        return
    }
    LazyColumn(
        modifier.fillMaxWidth(), state = list,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(st.lines) { line ->
            val mine = line.dir == Dir.ME
            val bg = if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
            val fg = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
            Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
                Column(
                    Modifier.widthIn(max = 320.dp).background(bg, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    if (line.skipped) {
                        // Câu đã ở ngôn ngữ đích (lớp 1): không đọc bản dịch, chỉ hiện mờ câu gốc.
                        Text(line.source, color = fg.copy(alpha = 0.5f), fontSize = 15.sp)
                    } else {
                        if (line.source.isNotBlank()) Text(line.source, color = fg.copy(alpha = 0.7f), fontSize = 14.sp)
                        if (line.translation.isNotBlank()) Text(line.translation, color = fg, fontSize = 19.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun DirButton(title: String, subtitle: String, glyph: String, st: EngineState, dir: Dir, modifier: Modifier) {
    val on = st.active == dir
    val bg = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(
        modifier.background(bg, RoundedCornerShape(50)).border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(50))
            .clickable { engine.tap(dir) }.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).background(fg, CircleShape), contentAlignment = Alignment.Center) {
            Text(glyph, fontSize = 18.sp)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, color = fg, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            if (on) {
                Box(Modifier.width(80.dp).height(6.dp).background(fg.copy(alpha = 0.25f), RoundedCornerShape(3.dp))) {
                    Box(
                        Modifier.fillMaxHeight().fillMaxWidth(max(st.mic, st.out).coerceIn(0.04f, 1f))
                            .background(fg, RoundedCornerShape(3.dp)),
                    )
                }
            } else {
                Text(subtitle, color = fg.copy(alpha = 0.7f), fontSize = 14.sp, maxLines = 1)
            }
        }
    }
}

private fun max(a: Float, b: Float) = if (a > b) a else b
