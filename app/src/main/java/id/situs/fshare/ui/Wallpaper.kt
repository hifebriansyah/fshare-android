package id.situs.fshare.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.LayoutDirection

// The doodles behind the history: the pattern "doodles" of ../fshare-web/index.html, 440 by 360 and repeated.
private const val WIDTH = 440f
private const val HEIGHT = 360f

private class Doodle(val path: String, val x: Float = 0f, val y: Float = 0f, val turn: Float = 0f, val scale: Float = 1f, val dashed: Boolean = false)

private fun circle(x: Float, y: Float, rx: Float, ry: Float = rx) = "M${x - rx} ${y}a$rx $ry 0 1 0 ${2 * rx} 0a$rx $ry 0 1 0 ${-2 * rx} 0"
private fun box(x: Float, y: Float, w: Float, h: Float, r: Float) =
    "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}h${2 * r - w}a$r $r 0 0 1 ${-r} ${-r}v${2 * r - h}a$r $r 0 0 1 $r ${-r}z"

private const val STAR = "M0-8Q1-1 7 0 1 1 0 8-1 1-7 0-1-1 0-8Z"
private val DOODLES = listOf(
    Doodle("M3 10 21 3l-5 18-5-7-8-4Z M11 14 21 3", 81f, 54f, 12f, 43 / 24f),
    Doodle("M89 83c-16 31-50 29-43 12 7-13 33 19-27 44", dashed = true),
    Doodle(box(3f, 4f, 18f, 16f, 3f) + circle(9f, 9f, 1.5f) + "M4 17l4-4 3 3 5-6 5 5", 314f, 42f, -13f, 36 / 24f),
    Doodle("M9 17V5l12-2v12M9 9l12-2" + circle(6f, 17.5f, 3f, 2.5f) + circle(18f, 15.5f, 3f, 2.5f), 157f, 286f, 12f, 27 / 24f),
    Doodle("m20 11-8.6 8.6a6 6 0 0 1-8.5-8.5L12 2a4 4 0 0 1 5.7 5.7l-9 9a2 2 0 0 1-2.9-2.8L14 5.8", 369f, 207f, -25f, 33 / 24f),
    Doodle("M13 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V9Zm0 0v7h7M8 13h8m-8 4h5", 58f, 238f, 14f, 32 / 24f),
    Doodle(box(2f, 5f, 14f, 14f, 3f) + "M16 10l6-4v12l-6-4", 242f, 158f, 14f, 30 / 24f),
    Doodle("M0 11C0 1 16-4 22 6c10-3 15 11 5 14H3C-5 20-6 13 0 11Z", 284f, 286f, -9f),
    Doodle(box(-15f, -12f, 30f, 23f, 10f) + "M-5 11l-7 6 1-8M-6-2v1m11-1v1M-3 3q3 3 6 0", 146f, 177f, -12f),
    Doodle("m224 68 4-20 8 26 5-13 5 5h9m-42 2h11"),
    Doodle(STAR, 390f, 111f), Doodle(STAR, 401.5f, 122f, scale = .5f), Doodle(STAR, 86f, 335f), Doodle(STAR, 206f, 222f), Doodle(STAR, 165f, 31f),
    Doodle("M16 29h9m-4-4v9m291 173h10m-5-5v10M109 233h9m-4-5v10m257 72h11m-5-5v11"),
    Doodle(circle(155f, 106f, 3f) + circle(404f, 44f, 3f) + circle(244f, 324f, 4f) + circle(335f, 135f, 3.5f) + circle(26f, 196f, 4f) + circle(228f, 120f, 3f)),
    Doodle("M25 302q6-12 12 0t12 0m340-37q6-12 12 0t12 0M182 247l4 4m-2-12 7 1m-18 6 1 7"),
)

@Composable
fun Wallpaper() = Spacer(
    Modifier.fillMaxSize().drawWithCache {
        val tile = ImageBitmap((WIDTH * density).toInt(), (HEIGHT * density).toInt())
        val unit = density
        val dash = PathEffect.dashPathEffect(floatArrayOf(4f, 6f))
        CanvasDrawScope().draw(this, LayoutDirection.Ltr, Canvas(tile), Size(tile.width.toFloat(), tile.height.toFloat())) {
            for (d in DOODLES) withTransform({
                scale(unit, unit, Offset.Zero)
                translate(d.x, d.y)
                rotate(d.turn, Offset.Zero)
                scale(d.scale, d.scale, Offset.Zero)
            }) { drawPath(PathParser().parsePathString(d.path).toPath(), Color(0xFFCFDFF3), style = Stroke(1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = if (d.dashed) dash else null)) }
        }
        val brush = ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated))
        onDrawBehind { drawRect(brush) }
    },
)
