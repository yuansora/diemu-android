package com.hongguo.android

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.runtime.State
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import io.github.suqi8.coui.kmp.theme.Colors

/** 插画颜色：只取 COUI 主题里的角色色（背景、标签色、主题色），深浅色自动跟随。 */
internal data class GuidePalette(
    val bg: Color, val card: Color, val ink: Color, val accent: Color, val isDark: Boolean,
) {
    fun color(ink: GuideInk): Color = when (ink) {
        GuideInk.Bg -> bg
        GuideInk.Card -> card
        GuideInk.Ink -> this.ink
        GuideInk.Muted -> this.ink.copy(alpha = .32f)
        GuideInk.Faint -> this.ink.copy(alpha = if (isDark) .16f else .1f)
        GuideInk.Accent -> accent
        GuideInk.AccentSoft -> accent.copy(alpha = if (isDark) .28f else .16f)
        GuideInk.OnAccent -> Color.White
        GuideInk.Video -> if (isDark) Color(0xFF1E1E21) else Color(0xFF17171A)
        GuideInk.OnVideo -> Color.White
        GuideInk.Scrim -> Color.Black
        GuideInk.Thumb -> if (isDark) Color(0xFFE6E6E6) else Color.White
    }

    companion object {
        fun from(colors: Colors) = GuidePalette(
            bg = colors.backgroundWithCard,
            card = if (colors.isDark) Color(0xFF2A2A2C) else Color.White,
            ink = colors.labelPrimary,
            accent = colors.primary,
            isDark = colors.isDark,
        )
    }
}

/**
 * 引导页的自绘动态插画。帧时间 [clock] 只在 [onDraw] 里读：时钟每帧前进只让这块图位重画，不触发任何重组。
 * 没有固有尺寸，Image 的 Crop 不再缩放，场景按 300×328 等比放进图位居中，背景色铺满整块。
 */
internal class GuideIllustrationPainter(
    val page: Int,
    private val palette: GuidePalette,
    private val clock: State<Long>,
) : Painter() {
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val boldFace = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)

    override val intrinsicSize: Size get() = Size.Unspecified

    override fun DrawScope.onDraw() {
        val prims = GuideScenes.frame(page, clock.value)
        drawRect(palette.bg)
        val s = minOf(size.width / GuideScenes.W, size.height / GuideScenes.H)
        val dx = (size.width - GuideScenes.W * s) / 2f
        val dy = (size.height - GuideScenes.H * s) / 2f
        clipRect {
            translate(dx, dy) {
                scale(s, s, pivot = Offset.Zero) {
                    prims.forEach { drawPrim(it) }
                }
            }
        }
    }

    private fun DrawScope.drawPrim(p: GuidePrim) {
        if (p.alpha <= 0f) return
        val base = palette.color(p.ink)
        val c = base.copy(alpha = (base.alpha * p.alpha).coerceIn(0f, 1f))
        when (p) {
            is GuidePrim.Rect -> if (p.ink != GuideInk.Bg) drawRoundRect(
                c, Offset(p.x, p.y), Size(p.w, p.h), CornerRadius(p.r, p.r),
            )
            is GuidePrim.Circle -> drawCircle(c, p.r, Offset(p.cx, p.cy))
            is GuidePrim.Line -> drawLine(c, Offset(p.x1, p.y1), Offset(p.x2, p.y2), p.width, StrokeCap.Round)
            is GuidePrim.Arc -> drawArc(
                c, p.start, p.sweep, useCenter = false,
                topLeft = Offset(p.cx - p.r, p.cy - p.r), size = Size(p.r * 2, p.r * 2),
                style = Stroke(p.width, cap = StrokeCap.Round),
            )
            is GuidePrim.Label -> drawIntoCanvas { canvas ->
                textPaint.color = c.toArgb()
                textPaint.textSize = p.size
                textPaint.typeface = if (p.bold) boldFace else Typeface.DEFAULT
                textPaint.textAlign = when {
                    p.end -> Paint.Align.RIGHT
                    p.center -> Paint.Align.CENTER
                    else -> Paint.Align.LEFT
                }
                canvas.nativeCanvas.drawText(p.text, p.x, p.baseline, textPaint)
            }
        }
    }
}
