package app.etranslator.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.unit.dp

/** Logo và icon của expanda. Sinh bởi tools/gen_icons.py từ res/drawable của app Android; không sửa tay. */
object Vectors {
    private fun nodes(d: String) = PathParser().parsePathString(d).toNodes()

    val Symbol: ImageVector by lazy {
        ImageVector.Builder("Symbol", 96f.dp, 96f.dp, 96f, 96f).apply {
            addPath(nodes("M9.5,21.5 a12,12 0 1,0 24,0 a12,12 0 1,0 -24,0 Z"), fill = SolidColor(Color(0xFF0E0E10)))
            addPath(nodes("M62.5,21.5 a12,12 0 1,0 24,0 a12,12 0 1,0 -24,0 Z"), fill = SolidColor(Color(0xFF0E0E10)))
            addPath(nodes("M16.39 72.25 A36.5 36.5 0 1 1 33.15 87.34 L18.38 89.06 Q13.61 89.61 14.37 84.87 Z M18.5 54 a29.5 29.5 0 1 0 59 0 a29.5 29.5 0 1 0 -59 0 Z M41.15 42.16 A8.6 11.6 32 1 0 28.85 61.84 A8.6 11.6 32 1 0 41.15 42.16 Z M34.6 48.8 a2.6 2.6 0 1 0 5.2 0 a2.6 2.6 0 1 0 -5.2 0 Z M54.85 42.16 A8.6 11.6 -32 1 0 67.15 61.84 A8.6 11.6 -32 1 0 54.85 42.16 Z M56.2 48.8 a2.6 2.6 0 1 0 5.2 0 a2.6 2.6 0 1 0 -5.2 0 Z M42.6 66.4 Q48 64.6 53.4 66.4 Q55.6 67.4 53.8 69.8 L50.2 73.2 Q48 75 45.8 73.2 L42.2 69.8 Q40.4 67.4 42.6 66.4 Z"), pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color(0xFF0E0E10)))
        }.build()
    }

    val Wordmark: ImageVector by lazy {
        ImageVector.Builder("Wordmark", 115f.dp, 26f.dp, 230f, 52f).apply {
            addPath(nodes("M3.5 26 H24.5 A10.5 10.5 0 1 0 22.27 32.46"), stroke = SolidColor(Color(0xFF0E0E10)), strokeLineWidth = 7f, strokeLineJoin = StrokeJoin.Miter, strokeLineMiter = 4f)
            group(clipPathData = nodes("M30,12 h34 v28 h-34 Z")) {
                addPath(nodes("M35.8 9 L58.2 43 M58.2 9 L35.8 43"), stroke = SolidColor(Color(0xFF0E0E10)), strokeLineWidth = 7f, strokeLineJoin = StrokeJoin.Miter, strokeLineMiter = 4f)
            }
            addPath(nodes("M69.5,26 a10.5,10.5 0 1,0 21,0 a10.5,10.5 0 1,0 -21,0 Z"), stroke = SolidColor(Color(0xFF0E0E10)), strokeLineWidth = 7f, strokeLineJoin = StrokeJoin.Miter, strokeLineMiter = 4f)
            addPath(nodes("M69.5 12 V52"), stroke = SolidColor(Color(0xFF0E0E10)), strokeLineWidth = 7f, strokeLineJoin = StrokeJoin.Miter, strokeLineMiter = 4f)
            addPath(nodes("M103.5,26 a10.5,10.5 0 1,0 21,0 a10.5,10.5 0 1,0 -21,0 Z"), stroke = SolidColor(Color(0xFF0E0E10)), strokeLineWidth = 7f, strokeLineJoin = StrokeJoin.Miter, strokeLineMiter = 4f)
            addPath(nodes("M124.5 12 V40"), stroke = SolidColor(Color(0xFF0E0E10)), strokeLineWidth = 7f, strokeLineJoin = StrokeJoin.Miter, strokeLineMiter = 4f)
            addPath(nodes("M137.5 12 V40 M137.5 26 A10.5 10.5 0 0 1 158.5 26 V40"), stroke = SolidColor(Color(0xFF0E0E10)), strokeLineWidth = 7f, strokeLineJoin = StrokeJoin.Miter, strokeLineMiter = 4f)
            addPath(nodes("M171.5,26 a10.5,10.5 0 1,0 21,0 a10.5,10.5 0 1,0 -21,0 Z"), stroke = SolidColor(Color(0xFF0E0E10)), strokeLineWidth = 7f, strokeLineJoin = StrokeJoin.Miter, strokeLineMiter = 4f)
            addPath(nodes("M192.5 0 V40"), stroke = SolidColor(Color(0xFF0E0E10)), strokeLineWidth = 7f, strokeLineJoin = StrokeJoin.Miter, strokeLineMiter = 4f)
            addPath(nodes("M205.5,26 a10.5,10.5 0 1,0 21,0 a10.5,10.5 0 1,0 -21,0 Z"), stroke = SolidColor(Color(0xFF0E0E10)), strokeLineWidth = 7f, strokeLineJoin = StrokeJoin.Miter, strokeLineMiter = 4f)
            addPath(nodes("M226.5 12 V40"), stroke = SolidColor(Color(0xFF0E0E10)), strokeLineWidth = 7f, strokeLineJoin = StrokeJoin.Miter, strokeLineMiter = 4f)
        }.build()
    }

    val Mic: ImageVector by lazy {
        ImageVector.Builder("Mic", 24f.dp, 24f.dp, 24f, 24f).apply {
            addPath(nodes("M12,14c1.66,0 3,-1.34 3,-3V5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3zM17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11H5c0,3.41 2.72,6.23 6,6.72V21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z"), fill = SolidColor(Color(0xFFFFFFFF)))
        }.build()
    }

    val Hearing: ImageVector by lazy {
        ImageVector.Builder("Hearing", 24f.dp, 24f.dp, 24f, 24f).apply {
            addPath(nodes("M17,20c-0.29,0 -0.56,-0.06 -0.76,-0.15 -0.71,-0.37 -1.21,-0.88 -1.71,-2.38 -0.51,-1.56 -1.47,-2.29 -2.39,-3 -0.79,-0.61 -1.61,-1.24 -2.32,-2.53C9.29,10.98 9,9.93 9,9c0,-2.8 2.2,-5 5,-5s5,2.2 5,5h2c0,-3.93 -3.07,-7 -7,-7S7,5.07 7,9c0,1.26 0.38,2.65 1.07,3.9 0.91,1.65 1.98,2.48 2.85,3.15 0.81,0.62 1.39,1.07 1.71,2.05 0.6,1.82 1.37,2.84 2.73,3.55 0.51,0.23 1.07,0.35 1.64,0.35 2.21,0 4,-1.79 4,-4h-2c0,1.1 -0.9,2 -2,2zM7.64,2.64L6.22,1.22C4.23,3.21 3,5.96 3,9s1.23,5.79 3.22,7.78l1.41,-1.41C6.01,13.74 5,11.49 5,9s1.01,-4.74 2.64,-6.36zM11.5,9c0,1.38 1.12,2.5 2.5,2.5s2.5,-1.12 2.5,-2.5 -1.12,-2.5 -2.5,-2.5 -2.5,1.12 -2.5,2.5z"), fill = SolidColor(Color(0xFF000000)))
        }.build()
    }

    val Volume: ImageVector by lazy {
        ImageVector.Builder("Volume", 24f.dp, 24f.dp, 24f, 24f).apply {
            addPath(nodes("M3,9v6h4l5,5V4L7,9H3zM16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02zM14,3.23v2.06c2.89,0.86 5,3.54 5,6.71s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77s-2.99,-7.86 -7,-8.77z"), fill = SolidColor(Color(0xFF000000)))
        }.build()
    }

    val GoogleG: ImageVector by lazy {
        ImageVector.Builder("GoogleG", 20f.dp, 20f.dp, 48f, 48f).apply {
            addPath(nodes("M24,9.5c3.54,0 6.71,1.22 9.21,3.6l6.85,-6.85C35.9,2.38 30.47,0 24,0 14.62,0 6.51,5.38 2.56,13.22l7.98,6.19C12.43,13.72 17.74,9.5 24,9.5z"), fill = SolidColor(Color(0xFFEA4335)))
            addPath(nodes("M46.98,24.55c0,-1.57 -0.15,-3.09 -0.38,-4.55H24v9.02h12.94c-0.58,2.96 -2.26,5.48 -4.78,7.18l7.73,6c4.51,-4.18 7.09,-10.36 7.09,-17.65z"), fill = SolidColor(Color(0xFF4285F4)))
            addPath(nodes("M10.53,28.59c-0.48,-1.45 -0.76,-2.99 -0.76,-4.59s0.27,-3.14 0.76,-4.59l-7.98,-6.19C0.92,16.46 0,20.12 0,24c0,3.88 0.92,7.54 2.56,10.78l7.97,-6.19z"), fill = SolidColor(Color(0xFFFBBC05)))
            addPath(nodes("M24,48c6.48,0 11.93,-2.13 15.89,-5.81l-7.73,-6c-2.15,1.45 -4.92,2.3 -8.16,2.3 -6.26,0 -11.57,-4.22 -13.47,-9.91l-7.98,6.19C6.51,42.62 14.62,48 24,48z"), fill = SolidColor(Color(0xFF34A853)))
        }.build()
    }

    val Display: ImageVector by lazy {
        ImageVector.Builder("Display", 24f.dp, 24f.dp, 24f, 24f).apply {
            addPath(nodes("M12,2 A10,10 0 1,0 12,22 A10,10 0 1,0 12,2 Z M12,4 A8,8 0 1,1 12,20 A8,8 0 1,1 12,4 Z"), pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color(0xFF000000)))
            addPath(nodes("M12,4 A8,8 0 0,0 12,20 Z"), fill = SolidColor(Color(0xFF000000)))
        }.build()
    }
}
