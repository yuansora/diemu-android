package com.hongguo.android

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * COUI 第二十二轮起只剩 COUI 2.1.0 图标集里找不到对应的几枚自绘图标（24×24 视框、圆头圆角描边）：
 * 亮度（播放器亮度手势）、画中画（「更多」面板小窗播放）、Wi‑Fi（离线下载「仅 Wi‑Fi」）。
 * 其余图标全部改用 COUIIcons；新增图标先查 COUIIcons，确实没有再加到这里。
 */
internal object AppIcons {
    private const val VIEWPORT = 24f
    private const val STROKE = 1.72f
    private val InkBrush = SolidColor(Color.Black)

    val Brightness: ImageVector by lazy {
        icon("Brightness") {
            strokePath {
                circle(12f, 12f, 4.1f)
                for (i in 0 until 8) {
                    val rad = Math.toRadians(i * 45.0)
                    val dx = cos(rad).toFloat()
                    val dy = sin(rad).toFloat()
                    moveTo(12f + dx * 6.9f, 12f + dy * 6.9f)
                    lineTo(12f + dx * 9.0f, 12f + dy * 9.0f)
                }
            }
        }
    }

    val PictureInPicture: ImageVector by lazy {
        icon("PictureInPicture") {
            strokePath { roundRect(2.8f, 4.7f, 21.2f, 19.3f, 3.1f) }
            fillPath { roundRect(11.6f, 11.5f, 18.6f, 16.7f, 1.55f) }
        }
    }

    val Wifi: ImageVector by lazy {
        icon("Wifi") {
            strokePath {
                moveTo(3.4f, 9.6f)
                arcTo(12.2f, 12.2f, 0f, false, true, 20.6f, 9.6f)
                moveTo(6.6f, 13.0f)
                arcTo(7.8f, 7.8f, 0f, false, true, 17.4f, 13.0f)
                moveTo(9.8f, 16.3f)
                arcTo(3.2f, 3.2f, 0f, false, true, 14.2f, 16.3f)
            }
            fillPath { circle(12f, 19.1f, 1.35f) }
        }
    }

    private fun icon(name: String, autoMirror: Boolean = false, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = "AppIcons.$name",
            defaultWidth = VIEWPORT.dp,
            defaultHeight = VIEWPORT.dp,
            viewportWidth = VIEWPORT,
            viewportHeight = VIEWPORT,
            autoMirror = autoMirror,
        ).apply(block).build()

    private fun ImageVector.Builder.strokePath(width: Float = STROKE, block: PathBuilder.() -> Unit) {
        path(
            stroke = InkBrush,
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }

    private fun ImageVector.Builder.fillPath(evenOdd: Boolean = false, block: PathBuilder.() -> Unit) {
        path(
            fill = InkBrush,
            pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
            pathBuilder = block,
        )
    }

    private fun PathBuilder.roundRect(left: Float, top: Float, right: Float, bottom: Float, radius: Float) {
        val r = radius.coerceAtMost(minOf(right - left, bottom - top) / 2f)
        moveTo(left + r, top)
        lineTo(right - r, top)
        arcTo(r, r, 0f, false, true, right, top + r)
        lineTo(right, bottom - r)
        arcTo(r, r, 0f, false, true, right - r, bottom)
        lineTo(left + r, bottom)
        arcTo(r, r, 0f, false, true, left, bottom - r)
        lineTo(left, top + r)
        arcTo(r, r, 0f, false, true, left + r, top)
        close()
    }

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx + r, cy)
        arcTo(r, r, 0f, false, true, cx - r, cy)
        arcTo(r, r, 0f, false, true, cx + r, cy)
        close()
    }
}
