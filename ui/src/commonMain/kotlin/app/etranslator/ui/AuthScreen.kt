package app.etranslator.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.etranslator.account.Account
import app.etranslator.account.ApiError
import app.etranslator.account.text
import app.etranslator.text.S
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Các bước của màn tài khoản. VERIFY: xác minh email sau đăng ký; RESET: nhập mã + mật khẩu mới. */
enum class AuthStep { LOGIN, REGISTER, VERIFY, FORGOT, RESET }

/** Nội dung các ô nhập (giữ qua các bước, để quay lại không phải gõ lại). */
data class AuthFields(
    val login: String = "",
    val username: String = "",
    val email: String = "",
    val password: String = "",
    val code: String = "",
)

/**
 * Màn đăng nhập / đăng ký, hiện khi chưa có tài khoản trên máy. Đăng nhập xong [Account.session] có giá trị
 * và app chuyển sang màn Dịch. [googleIdToken]: mở đăng nhập Google của nền tảng, null = người dùng đóng.
 */
@Composable
fun AuthScreen(account: Account, googleIdToken: suspend () -> String?) {
    val lang = LocalUiLang.current
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableStateOf(AuthStep.LOGIN) }
    var f by remember { mutableStateOf(AuthFields()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var resendIn by remember { mutableIntStateOf(0) }

    LaunchedEffect(resendIn > 0) {
        while (resendIn > 0) { delay(1000); resendIn-- }
    }

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (e: ApiError) {
                if (e.code == "wait_before_resend") resendIn = e.retryAfter ?: 60
                error = e.text(lang)
            } finally {
                busy = false
            }
        }
    }

    fun go(to: AuthStep) {
        step = to
        error = null
        f = f.copy(code = "")
    }

    AuthContent(
        step = step,
        fields = f,
        onFields = { f = it },
        busy = busy,
        error = error,
        resendIn = resendIn,
        onGo = ::go,
        onLogin = {
            run {
                try {
                    account.login(f.login.trim(), f.password)
                } catch (e: ApiError) {
                    if (e.code != "email_not_verified") throw e
                    // Đăng ký rồi mà chưa xác minh: gửi mã mới (nếu vừa gửi thì dùng mã cũ) rồi sang bước xác minh.
                    val email = e.email ?: f.login.trim()
                    f = f.copy(email = email)
                    runCatching { account.sendCode(email) }
                    resendIn = 60
                    go(AuthStep.VERIFY)
                }
            }
        },
        onRegister = {
            run {
                account.register(f.username.trim(), f.email.trim(), f.password)
                resendIn = 60
                go(AuthStep.VERIFY)
            }
        },
        onVerify = { run { account.verify(f.email.trim(), f.code.trim()) } },
        onSendCode = {
            run {
                account.sendCode(f.email.trim())
                resendIn = 60
                if (step == AuthStep.FORGOT) go(AuthStep.RESET)
            }
        },
        onReset = { run { account.reset(f.email.trim(), f.code.trim(), f.password) } },
        onGoogle = { run { googleIdToken()?.let { account.google(it) } } },
    )
}

/** Phần vẽ của màn tài khoản (không gọi máy chủ; dựng được trong ScreenshotTest). */
@Composable
fun AuthContent(
    step: AuthStep,
    fields: AuthFields,
    onFields: (AuthFields) -> Unit,
    busy: Boolean,
    error: String?,
    resendIn: Int,
    onGo: (AuthStep) -> Unit,
    onLogin: () -> Unit,
    onRegister: () -> Unit,
    onVerify: () -> Unit,
    onSendCode: () -> Unit,
    onReset: () -> Unit,
    /** Đăng nhập bằng Google (null = không hiện nút). */
    onGoogle: (() -> Unit)? = null,
) {
    val f = fields
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Lockup(symbolSize = 52.dp)
            Spacer(Modifier.height(8.dp))
            Hint(str(S.auth_tagline), center = true)
            Spacer(Modifier.height(36.dp))
            Column(
                Modifier.widthIn(max = 440.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val title = when (step) {
                    AuthStep.LOGIN -> S.auth_login_title
                    AuthStep.REGISTER -> S.auth_register_title
                    AuthStep.VERIFY -> S.auth_verify_title
                    AuthStep.FORGOT, AuthStep.RESET -> S.auth_forgot_title
                }
                Text(str(title), style = MaterialTheme.typography.headlineSmall)
                when (step) {
                    AuthStep.LOGIN -> {
                        Input(str(S.auth_login_field), f.login, KeyboardType.Email) { onFields(f.copy(login = it)) }
                        PasswordInput(str(S.auth_password), f.password, done = onLogin) { onFields(f.copy(password = it)) }
                        ErrorText(error)
                        Primary(str(S.auth_login_btn), busy, f.login.isNotBlank() && f.password.isNotEmpty(), onLogin)
                        Link(str(S.auth_forgot)) { onGo(AuthStep.FORGOT) }
                        GoogleButton(busy, onGoogle)
                        Link(str(S.auth_to_register)) { onGo(AuthStep.REGISTER) }
                    }
                    AuthStep.REGISTER -> {
                        Input(str(S.auth_username), f.username, KeyboardType.Ascii, str(S.auth_username_hint)) {
                            onFields(f.copy(username = it.lowercase()))
                        }
                        Input(str(S.auth_email), f.email, KeyboardType.Email, str(S.auth_email_hint)) {
                            onFields(f.copy(email = it))
                        }
                        PasswordInput(str(S.auth_password), f.password, str(S.auth_password_hint), onRegister) {
                            onFields(f.copy(password = it))
                        }
                        Hint(str(S.auth_china_hint))
                        ErrorText(error)
                        Primary(
                            str(S.auth_register_btn), busy,
                            f.username.isNotBlank() && f.email.isNotBlank() && f.password.length >= 8, onRegister,
                        )
                        Link(str(S.auth_to_login)) { onGo(AuthStep.LOGIN) }
                    }
                    AuthStep.VERIFY -> {
                        Text(str(S.auth_verify_text, f.email), style = MaterialTheme.typography.bodyMedium)
                        CodeInput(f.code, onVerify) { onFields(f.copy(code = it)) }
                        ErrorText(error)
                        Primary(str(S.auth_verify_btn), busy, f.code.length == 6, onVerify)
                        Resend(resendIn, busy, onSendCode)
                        Link(str(S.auth_to_login)) { onGo(AuthStep.LOGIN) }
                    }
                    AuthStep.FORGOT -> {
                        Text(str(S.auth_forgot_text), style = MaterialTheme.typography.bodyMedium)
                        Input(str(S.auth_email), f.email, KeyboardType.Email) { onFields(f.copy(email = it)) }
                        ErrorText(error)
                        Primary(str(S.auth_send_code), busy, f.email.isNotBlank(), onSendCode)
                        Link(str(S.auth_to_login)) { onGo(AuthStep.LOGIN) }
                    }
                    AuthStep.RESET -> {
                        Text(str(S.auth_verify_text, f.email), style = MaterialTheme.typography.bodyMedium)
                        CodeInput(f.code, null) { onFields(f.copy(code = it)) }
                        PasswordInput(str(S.auth_new_password), f.password, str(S.auth_password_hint), onReset) {
                            onFields(f.copy(password = it))
                        }
                        Hint(str(S.auth_reset_note))
                        ErrorText(error)
                        Primary(str(S.auth_reset_btn), busy, f.code.length == 6 && f.password.length >= 8, onReset)
                        Resend(resendIn, busy, onSendCode)
                        Link(str(S.auth_to_login)) { onGo(AuthStep.LOGIN) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Input(label: String, value: String, type: KeyboardType, hint: String? = null, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        supportingText = hint?.let { { Text(it) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Next, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PasswordInput(label: String, value: String, hint: String? = null, done: (() -> Unit)?, onChange: (String) -> Unit) {
    var visible by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        supportingText = hint?.let { { Text(it) } },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { done?.invoke() }),
        trailingIcon = {
            TextButton(onClick = { visible = !visible }) {
                Text(str(if (visible) S.auth_hide_password else S.auth_show_password))
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun CodeInput(value: String, done: (() -> Unit)?, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter(Char::isDigit).take(6)) },
        label = { Text(str(S.auth_code)) },
        singleLine = true,
        textStyle = MaterialTheme.typography.headlineSmall,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = if (done != null) ImeAction.Done else ImeAction.Next),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { done?.invoke() }),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ErrorText(error: String?) {
    if (error == null) return
    Text(
        error,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** "hoặc" + nút Tiếp tục với Google. */
@Composable
private fun GoogleButton(busy: Boolean, onClick: (() -> Unit)?) {
    if (onClick == null) return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
        Text(
            str(S.auth_or), Modifier.padding(horizontal = 12.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
    }
    // Nút theo quy định thương hiệu của Google: logo G bốn màu, nền trắng viền #747775 (sáng) / nền #131314 viền
    // #8E918F (tối), chữ #1F1F1F / #E3E3E3, chữ Medium. Không dùng màu expanda cho nút này.
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    OutlinedButton(
        onClick = onClick, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (dark) Color(0xFF131314) else Color.White,
            contentColor = if (dark) Color(0xFFE3E3E3) else Color(0xFF1F1F1F),
        ),
        border = BorderStroke(1.dp, if (dark) Color(0xFF8E918F) else Color(0xFF747775)),
    ) {
        Icon(Vectors.GoogleG, contentDescription = null, tint = Color.Unspecified, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(str(S.auth_google), fontWeight = FontWeight.Medium, fontSize = 15.sp)
    }
}

@Composable
private fun Primary(text: String, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled && !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) {
        if (busy) CircularProgressIndicator(Modifier.height(22.dp).widthIn(max = 22.dp), strokeWidth = 2.dp)
        else Text(text)
    }
}

@Composable
private fun Link(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(text) }
}

@Composable
private fun Resend(resendIn: Int, busy: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = resendIn <= 0 && !busy, modifier = Modifier.fillMaxWidth()) {
        Text(if (resendIn > 0) str(S.auth_resend_in, resendIn) else str(S.auth_resend))
    }
}
