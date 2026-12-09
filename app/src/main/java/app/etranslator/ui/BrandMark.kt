package app.etranslator.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.etranslator.R
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Bong bóng thoại theo mặt-bong-bóng của logo (docs/brand/logo-guide.md, mục 2): khối bo tròn có một đuôi nhỏ
 * chĩa xuống và ra ngoài, về phía người đang nói. Đuôi bên trái = lời của họ; [tailAtEnd] = bên phải = lời của tôi.
 * Đuôi thò xuống dưới thân bong bóng một đoạn [tail]: nội dung bên trong phải chừa thêm chừng đó ở đáy.
 */
class BubbleShape(private val radius: Dp, private val tail: Dp, private val tailAtEnd: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val drop = with(density) { tail.toPx() }
        val h = size.height - drop // đáy của thân bong bóng
        val r = min(with(density) { radius.toPx() }, min(w, h) / 2f)
        val d = 2 * r
        val center = Offset(r, h - r)
        fun onArc(deg: Float, reach: Float = 1f): Offset {
            val t = Math.toRadians(deg.toDouble())
            return Offset(center.x + r * reach * cos(t).toFloat(), center.y + r * reach * sin(t).toFloat())
        }
        // Mũi đuôi nằm ở đáy khung, theo hướng TAIL_TIP tính từ tâm góc bo; không để lọt ra ngoài mép bên.
        val reach = (r + drop) / (r * sin(Math.toRadians(TAIL_TIP.toDouble())).toFloat())
        val tip = onArc(TAIL_TIP, reach).let { Offset(it.x.coerceAtLeast(r * TIP_ROUNDING), it.y) }
        val from = onArc(TAIL_FROM)
        val to = onArc(TAIL_TO)
        fun toward(p: Offset): Offset {
            val v = p - tip
            return tip + v / v.getDistance() * (r * TIP_ROUNDING)
        }
        val path = Path().apply {
            moveTo(r, 0f)
            lineTo(w - r, 0f)
            arcTo(Rect(w - d, 0f, w, d), -90f, 90f, false)
            lineTo(w, h - r)
            arcTo(Rect(w - d, h - d, w, h), 0f, 90f, false)
            lineTo(r, h)
            arcTo(Rect(0f, h - d, d, h), 90f, TAIL_FROM - 90f, false)
            toward(from).let { lineTo(it.x, it.y) }
            toward(to).let { quadraticTo(tip.x, tip.y, it.x, it.y) }
            lineTo(to.x, to.y)
            arcTo(Rect(0f, h - d, d, h), TAIL_TO, 180f - TAIL_TO, false)
            lineTo(0f, r)
            arcTo(Rect(0f, 0f, d, d), 180f, 90f, false)
            close()
        }
        // Dựng với đuôi bên trái rồi lật gương khi đuôi ở bên phải (có tính cả bố cục phải sang trái).
        if (tailAtEnd == (layoutDirection == LayoutDirection.Ltr)) {
            path.transform(Matrix().apply { this[0, 0] = -1f; this[3, 0] = w })
        }
        return Outline.Generic(path)
    }

    private companion object {
        // Góc tính từ tâm góc bo dưới, theo chiều kim đồng hồ từ trục ngang: chân đuôi trải từ FROM đến TO, mũi ở TIP.
        const val TAIL_FROM = 100f
        const val TAIL_TO = 150f
        const val TAIL_TIP = 122f
        const val TIP_ROUNDING = 0.09f
    }
}

/**
 * Logo ngang. Nền sáng: biểu tượng đen và chữ đen. Nền tối: biểu tượng nằm trong ô trắng, chữ trắng
 * (không đảo biểu tượng thành hình trắng, mặt gấu sẽ thành âm bản).
 * Tỉ lệ theo logo-guide.md mục 4: biểu tượng cao 1,8 lần nét lên của chữ (chữ d), khe bằng 0,19 lần biểu tượng.
 * Khung chữ cao 52 (nét lên 40 + nét xuống 12) và tâm vùng chữ thường trùng tâm khung, nên canh giữa theo dọc là đúng.
 */
@Composable
fun Lockup(modifier: Modifier = Modifier, symbolSize: Dp = 30.dp) {
    val colors = MaterialTheme.colorScheme
    val name = stringResource(R.string.app_name)
    val ascender = symbolSize / 1.8f
    val symbol = painterResource(R.drawable.ic_expanda_symbol)
    val wordmark = painterResource(R.drawable.ic_expanda_wordmark)
    Row(
        modifier.semantics(mergeDescendants = true) { contentDescription = name; heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (colors.background.luminance() < 0.5f) {
            Box(
                Modifier.size(symbolSize).background(Brand.White, RoundedCornerShape(symbolSize * 0.22f)),
                contentAlignment = Alignment.Center,
            ) { Image(symbol, contentDescription = null, Modifier.size(symbolSize * 0.72f)) }
        } else {
            Image(symbol, contentDescription = null, Modifier.size(symbolSize))
        }
        Spacer(Modifier.width(symbolSize * 0.19f))
        Image(
            wordmark, contentDescription = null,
            Modifier.height(ascender * 1.3f).aspectRatio(wordmark.intrinsicSize.width / wordmark.intrinsicSize.height),
            colorFilter = ColorFilter.tint(colors.onBackground),
        )
    }
}

enum class Status { READY, CONNECTING, LOST, PAUSED }

/**
 * Dấu trạng thái: phân biệt bằng HÌNH trước, màu sau (màu chỉ là tín hiệu phụ).
 * Sẵn sàng = chấm đặc; đang nối = vòng hở quay; mất kết nối = dấu gạch chéo; tạm ngưng = hai vạch.
 * [on] là màu nền bên dưới, để chọn sắc độ đạt tương phản. [breathing]: chấm sẵn sàng sáng tối nhịp nhàng
 * (báo micro đang mở). Máy bật "xóa hiệu ứng động" thì hoạt ảnh nhảy tới giá trị cuối và đứng yên,
 * nên giá trị cuối phải là trạng thái nhìn rõ nhất (chấm sáng hẳn).
 */
@Composable
fun StatusMark(status: Status, on: Color, modifier: Modifier = Modifier, size: Dp = 12.dp, breathing: Boolean = false) {
    val palette = statusColorsOn(on)
    val idle = if (on.luminance() > 0.5f) Brand.Ash else Brand.Mist
    val motion = rememberInfiniteTransition(label = "status")
    val turn by if (status == Status.CONNECTING) {
        motion.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "turn")
    } else {
        androidx.compose.runtime.rememberUpdatedState(0f)
    }
    val glow by if (status == Status.READY && breathing) {
        motion.animateFloat(0.4f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "glow")
    } else {
        androidx.compose.runtime.rememberUpdatedState(1f)
    }
    Canvas(modifier.size(size)) {
        val stroke = this.size.minDimension / 6f
        val inset = stroke / 2f
        when (status) {
            Status.READY -> drawCircle(palette.ready.copy(alpha = glow))
            Status.CONNECTING -> rotate(turn) {
                drawArc(
                    palette.connecting, startAngle = -60f, sweepAngle = 280f, useCenter = false,
                    topLeft = Offset(inset, inset), size = Size(this.size.width - stroke, this.size.height - stroke),
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
            Status.LOST -> {
                val a = inset
                val b = this.size.minDimension - inset
                drawLine(palette.lost, Offset(a, a), Offset(b, b), stroke * 1.2f, StrokeCap.Round)
                drawLine(palette.lost, Offset(b, a), Offset(a, b), stroke * 1.2f, StrokeCap.Round)
            }
            Status.PAUSED -> {
                val barW = this.size.width / 4f
                drawRoundRect(idle, Offset(barW * 0.5f, 0f), Size(barW, this.size.height), androidx.compose.ui.geometry.CornerRadius(barW / 2))
                drawRoundRect(idle, Offset(barW * 2.5f, 0f), Size(barW, this.size.height), androidx.compose.ui.geometry.CornerRadius(barW / 2))
            }
        }
    }
}
