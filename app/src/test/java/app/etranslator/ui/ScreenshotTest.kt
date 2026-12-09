package app.etranslator.ui

import android.app.Application
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.etranslator.Direction
import app.etranslator.Entry
import app.etranslator.UiState
import app.etranslator.data.AppSettings
import app.etranslator.data.Glossary
import app.etranslator.data.TextSize
import app.etranslator.qwen.Link
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import app.etranslator.account.Billing
import app.etranslator.account.LedgerItem
import app.etranslator.account.Order
import app.etranslator.account.Pack
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Chụp ảnh các màn hình ở giao diện sáng và tối, trên JVM (Robolectric), để soát thiết kế mà không cần điện thoại.
 * Kích thước theo Galaxy S25 Ultra ở cài đặt mặc định (411 × 891 dp). Chạy:
 *   ./gradlew testDebugUnitTest -Pscreenshots     -> app/build/screenshots/
 * Phông chữ là của Robolectric, không phải của One UI: chỉ dùng để xem bố cục và màu.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "vi-w411dp-h891dp-420dpi", application = Application::class)
class ScreenshotTest {
    private val settings = AppSettings(liveKey = "sk-xxxx", domain = "trade")
    private val domains = Glossary.defaults.domains.map { it.id to it.name }

    private val meeting = listOf(
        Entry(1, Direction.THEM, source = "我们先看一下报价单。", translation = "Chúng ta xem bảng báo giá trước đã."),
        Entry(2, Direction.THEM, source = "这批货的交期可以提前到下个月十五号吗？", translation = "Thời gian giao lô hàng này có thể sớm lên ngày 15 tháng sau không?"),
        Entry(3, Direction.ME, source = "Được, nhưng giá sẽ tăng khoảng ba phần trăm.", translation = "可以，但是价格会上涨百分之三左右。"),
        Entry(4, Direction.THEM, source = "Anh ơi lấy giúp em ly nước", skipped = true),
        Entry(5, Direction.THEM, source = "百分之三可以接受，我们今天就签合同。", translation = "Ba phần trăm thì chấp nhận được, hôm nay chúng ta ký hợp đồng luôn."),
    )

    /** Tắt hiệu ứng động của hệ thống: hoạt ảnh lặp vô hạn (dấu trạng thái) đứng yên, ảnh chụp ổn định và test không treo. */
    @Before
    fun stillFrames() {
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun both(name: String, content: @Composable () -> Unit) {
        for (night in listOf(false, true)) {
            RuntimeEnvironment.setQualifiers(if (night) "+night" else "+notnight")
            captureRoboImage("build/screenshots/$name-${if (night) "dark" else "light"}.png") { ExpandaTheme { content() } }
        }
    }

    @Composable
    private fun Translate(state: UiState, s: AppSettings = settings, mic: Float = 0f, out: Float = 0f, notifOff: Boolean = false) {
        TranslateScreen(state, s, domains, MutableStateFlow(mic), MutableStateFlow(out), notifOff, DisplayChoice(), TranslateActions())
    }

    @Test
    fun login() = both("10-dang-nhap") { Auth(AuthStep.LOGIN, AuthFields(login = "hiep")) }

    @Test
    fun register() = both("11-dang-ky") {
        Auth(AuthStep.REGISTER, AuthFields(username = "hiep", email = "hiep@example.com", password = "matkhau123"),
            error = "Tên đăng nhập này đã có người dùng.")
    }

    @Test
    fun verify() = both("12-xac-minh") { Auth(AuthStep.VERIFY, AuthFields(email = "hiep@example.com", code = "1234"), resendIn = 42) }

    @Test
    fun billing() = both("13-goi-phut") {
        ExpandaTheme {
            androidx.compose.foundation.layout.Column(
                androidx.compose.ui.Modifier.padding(16.dp),
            ) {
                BillingContent(
                    billing = Billing(
                        balanceUsd = 0.4807, balanceSeconds = 437.0, pricePerMin = 0.066, trialUsd = 0.66,
                        packs = listOf(Pack("p30", 30, 1.99, 1.99), Pack("p120", 120, 6.49, 7.92), Pack("p300", 300, 14.99, 19.8)),
                        orders = listOf(Order("XP3F9A21", 6.49, 7.92, "pending", 1765200000)),
                        ledger = listOf(LedgerItem("usage", 1765200000, -163.0, -0.1793, "2025-12-08", 3),
                            LedgerItem("trial", 1765100000, 600.0, 0.66, null, 1)),
                        transferEnabled = true, transferAuto = true, playEnabled = true,
                    ),
                    playPrices = mapOf("p30" to "52.000 ₫", "p120" to "169.000 ₫", "p300" to "389.000 ₫"),
                    busy = false, error = null, onRefresh = {}, onBuy = {},
                )
            }
        }
    }

    @Composable
    private fun Auth(step: AuthStep, fields: AuthFields, error: String? = null, resendIn: Int = 0) = AuthContent(
        step = step, fields = fields, onFields = {}, busy = false, error = error, resendIn = resendIn, onGo = {},
        onLogin = {}, onRegister = {}, onVerify = {}, onSendCode = {}, onReset = {}, onGoogle = {},
    )

    @Test
    fun translateIdle() = both("1-dich-dang-dung") { Translate(UiState()) }

    @Test
    fun translateListening() = both("2-dich-dang-nghe") {
        Translate(
            UiState(
                running = true, active = Direction.THEM, entries = meeting, hearing = true,
                links = mapOf(Direction.THEM to Link.READY, Direction.ME to Link.READY),
                heardLang = "zh", costUsd = 0.42, droppedSec = 95,
            ),
            mic = 0.55f,
        )
    }

    /** Bản tiếng Anh và tiếng Trung của màn Dịch: kiểm tra bố cục với chuỗi dài/ngắn hơn tiếng Việt. */
    @Test
    @Config(qualifiers = "en-w411dp-h891dp-420dpi")
    fun translateEnglish() = both("7-dich-tieng-anh") { Translate(UiState()) }

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h891dp-420dpi")
    fun translateChinese() = both("8-dich-tieng-trung") {
        Translate(
            UiState(
                running = true, active = Direction.ME, entries = meeting.take(3),
                links = mapOf(Direction.THEM to Link.READY, Direction.ME to Link.READY), heardLang = "vi",
            ),
        )
    }

    @Test
    fun translateLost() = both("3-dich-mat-ket-noi") {
        Translate(
            UiState(
                running = true, active = Direction.THEM, entries = meeting.take(2),
                links = mapOf(Direction.THEM to Link.RETRYING, Direction.ME to Link.READY),
                linkNotes = mapOf(Direction.THEM to "SocketTimeoutException: timeout"),
                error = "Không bật được micro tai nghe, đang dùng micro điện thoại.",
            ),
            notifOff = true,
        )
    }

    @Test
    fun conversation() = both("4-hoi-thoai") {
        Translate(
            UiState(
                running = true, active = Direction.ME, entries = meeting.take(3), hearing = true,
                links = mapOf(Direction.THEM to Link.READY, Direction.ME to Link.CONNECTING),
            ),
            s = settings.copy(textSize = TextSize.LARGE),
            mic = 0.8f, out = 0.5f,
        )
    }

    /** Danh sách của nút Giao diện và ngôn ngữ (vẽ phần nội dung trong khung giống danh sách thả xuống). */
    @Test
    @Config(qualifiers = "vi-w300dp-h520dp-420dpi")
    fun displayMenu() = both("9-menu-giao-dien") {
        val colors = MaterialTheme.colorScheme
        Box(Modifier.fillMaxSize().background(colors.background).padding(24.dp)) {
            Surface(
                shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerLow,
                border = BorderStroke(1.dp, colors.outline), modifier = Modifier.width(220.dp),
            ) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    DisplayMenuItems(
                        DisplayChoice(ThemeMode.DARK, "vi", listOf("" to "Theo hệ thống") + UiLanguage.OPTIONS),
                        onTheme = {}, onLanguage = {},
                    )
                }
            }
        }
    }

    @Test
    @Config(qualifiers = "vi-w411dp-h3300dp-420dpi")
    fun settings() = both("5-cai-dat") {
        SettingsContent(
            s = settings, onChange = {}, domains = domains,
            uiLanguages = listOf("" to "Theo hệ thống") + UiLanguage.OPTIONS, uiLang = "vi", onUiLang = {},
            theme = ThemeMode.SYSTEM, onTheme = {},
            onOpenGlossary = {}, onClose = {}, initialPage = SettingsPage.AUDIO,
        )
    }

    @Test
    fun settingsHome() = both("5a-cai-dat-muc") {
        SettingsContent(
            s = settings, onChange = {}, domains = domains,
            uiLanguages = listOf("" to "Theo hệ thống") + UiLanguage.OPTIONS, uiLang = "vi", onUiLang = {},
            theme = ThemeMode.SYSTEM, onTheme = {}, onOpenGlossary = {}, onClose = {}, signedIn = true,
            accountSummary = "hiep · hiep@example.com", billingSummary = "Còn 7,3 phút",
            accountPage = {}, billingPage = {},
        )
    }

    @Test
    @Config(qualifiers = "vi-w411dp-h1500dp-420dpi")
    fun glossary() = both("6-thuat-ngu") {
        val g = Glossary.defaults
        val d = g.domain("trade")
        GlossaryContent(
            g = g.withDomain(d.copy(terms = d.terms.mapValues { (_, v) -> v.entries.take(6).associate { it.toPair() } })),
            selected = "trade", myLang = "vi", theirLang = "zh", onUpdate = {}, onSelect = {}, onClose = {},
        )
    }
}
