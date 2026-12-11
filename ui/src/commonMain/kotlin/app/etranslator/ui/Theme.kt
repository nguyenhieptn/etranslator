package app.etranslator.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Bảng màu expanda (docs/brand/brand-identity.md, mục 4 và 8). Thương hiệu chỉ có đen và trắng;
 * thang xám chỉ để phân cấp giao diện. Không dùng màu động theo hình nền của Android.
 */
object Brand {
    val Ink = Color(0xFF0E0E10)    // Đen Gấu: chữ chính, nút chính, nền giao diện tối
    val White = Color(0xFFFFFFFF)  // bề mặt thẻ ở giao diện sáng, chữ trên nền đen
    val Paper = Color(0xFFF6F5F2)  // Giấy: nền giao diện sáng
    val Coal = Color(0xFF1C1C1F)   // Than: bề mặt thẻ ở giao diện tối
    val Stone = Color(0xFF2E2E33)  // Đá: đường kẻ ở giao diện tối
    val Ash = Color(0xFF6B6B73)    // Tro: chữ phụ ở giao diện sáng
    val Mist = Color(0xFFA8A8B0)   // Sương: chữ phụ ở giao diện tối
    val Cloud = Color(0xFFD9D9DE)  // Mây: đường kẻ ở giao diện sáng
}

/**
 * Màu chức năng: CHỈ để báo trạng thái, luôn đi kèm hình dạng và chữ (xem [StatusMark]).
 * Mỗi màu có hai sắc độ để đạt tương phản 4,5:1 trên nền sáng lẫn nền tối.
 */
class StatusColors(val ready: Color, val connecting: Color, val lost: Color)

private val StatusOnLight = StatusColors(ready = Color(0xFF1B7F4D), connecting = Color(0xFF9A5B00), lost = Color(0xFFC5303A))
private val StatusOnDark = StatusColors(ready = Color(0xFF3CCB85), connecting = Color(0xFFF2B33D), lost = Color(0xFFFF6B6B))

/** Màu trạng thái hợp với nền [surface]: nút đang hoạt động đảo màu nên không thể chọn theo giao diện sáng/tối. */
fun statusColorsOn(surface: Color): StatusColors = if (surface.luminance() > 0.5f) StatusOnLight else StatusOnDark

private val LightColors = lightColorScheme(
    primary = Brand.Ink, onPrimary = Brand.White,
    primaryContainer = Brand.Ink, onPrimaryContainer = Brand.White,
    inversePrimary = Brand.White,
    secondary = Brand.Ink, onSecondary = Brand.White,
    secondaryContainer = Brand.Ink, onSecondaryContainer = Brand.White,
    tertiary = Brand.Ash, onTertiary = Brand.White,
    tertiaryContainer = Brand.White, onTertiaryContainer = Brand.Ink,
    background = Brand.Paper, onBackground = Brand.Ink,
    surface = Brand.Paper, onSurface = Brand.Ink,
    surfaceVariant = Color(0xFFECEBE7), onSurfaceVariant = Brand.Ash,
    surfaceTint = Brand.Paper,
    inverseSurface = Brand.Ink, inverseOnSurface = Brand.White,
    error = Color(0xFFC5303A), onError = Brand.White,
    errorContainer = Brand.White, onErrorContainer = Brand.Ink,
    // outline: viền của ô nhập và nút chọn (cần thấy rõ); outlineVariant: đường kẻ, viền thẻ.
    outline = Brand.Ash, outlineVariant = Brand.Cloud,
    scrim = Color.Black,
    surfaceBright = Brand.White, surfaceDim = Brand.Cloud,
    surfaceContainerLowest = Brand.White, surfaceContainerLow = Brand.White,
    surfaceContainer = Brand.White, surfaceContainerHigh = Brand.White,
    surfaceContainerHighest = Color(0xFFECEBE7),
)

private val DarkColors = darkColorScheme(
    primary = Brand.White, onPrimary = Brand.Ink,
    primaryContainer = Brand.White, onPrimaryContainer = Brand.Ink,
    inversePrimary = Brand.Ink,
    secondary = Brand.White, onSecondary = Brand.Ink,
    secondaryContainer = Brand.White, onSecondaryContainer = Brand.Ink,
    tertiary = Brand.Mist, onTertiary = Brand.Ink,
    tertiaryContainer = Brand.Coal, onTertiaryContainer = Brand.White,
    background = Brand.Ink, onBackground = Brand.White,
    surface = Brand.Ink, onSurface = Brand.White,
    surfaceVariant = Brand.Stone, onSurfaceVariant = Brand.Mist,
    surfaceTint = Brand.Ink,
    inverseSurface = Brand.White, inverseOnSurface = Brand.Ink,
    error = Color(0xFFFF6B6B), onError = Brand.Ink,
    errorContainer = Brand.Coal, onErrorContainer = Brand.White,
    outline = Brand.Mist, outlineVariant = Brand.Stone,
    scrim = Color.Black,
    surfaceBright = Brand.Stone, surfaceDim = Brand.Ink,
    surfaceContainerLowest = Brand.Coal, surfaceContainerLow = Brand.Coal,
    surfaceContainer = Brand.Coal, surfaceContainerHigh = Brand.Coal,
    surfaceContainerHighest = Brand.Stone,
)

/**
 * Phông hệ thống (app không đóng gói phông, để nhẹ và đủ chữ Hán). Tiêu đề đậm 600, viết hoa chữ đầu câu.
 * Cỡ chữ bản dịch nằm riêng ở màn Dịch vì đổi theo cài đặt cỡ chữ.
 */
private val ExpandaTypography = Typography().run {
    copy(
        titleLarge = titleLarge.copy(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
        bodySmall = bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Hình khối lấy từ logo: mọi góc đều bo; nút và nhãn chọn là hình viên thuốc (CircleShape, đặt ở từng thành phần). */
private val ExpandaShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** Giao diện sáng/tối và ngôn ngữ đi theo hệ thống, trừ khi truyền vào lựa chọn riêng của app. */
@Composable
fun ExpandaTheme(
    dark: Boolean = isSystemInDarkTheme(),
    lang: String = platformUiLang(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalUiLang provides lang) { MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = ExpandaTypography,
        shapes = ExpandaShapes,
        content = content,
    ) }
}
