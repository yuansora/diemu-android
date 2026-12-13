package com.hongguo.android.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.RoundedCorner
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

/**
 * COUI 第二十三轮：页面推入 / 返回补上 COUI 官方页面切换的另外两项——被盖页压暗与移动页圆角。
 *
 * 依据（coui-src v2.1.0）：
 * - `coui-nav/.../nav/core/NavDisplayEffects.kt:71` `dimAmount = 0.5f`：被盖页上方一层黑色 scrim，
 *   最大 0.5；`NavDisplay.kt:645–675` 画法是 `graphicsLayer { alpha = dimAmount * scrimFraction }
 *   .background(Color.Black)`，scrimFraction 默认 = 被盖深度（`NavTransition.kt:109`，线性于深度），
 *   深度本身走页面切换 tween（350ms、COUIPageEasing，`NavTransitions.kt:37/60/70–74`）。
 *   官方注释：对应 `coui_open_slide_exit` / `oplus_close_slide_exit` 被盖页在黑底上淡到 0.5。
 * - `NavDisplayEffects.kt:68–70` `enableCornerClip = true`、半径跟随屏幕圆角
 *   （`NavSystemCornerRadius.android.kt`，读 `RoundedCorner.POSITION_BOTTOM_LEFT`），只在移动中的
 *   顶层页上裁（`shouldClipCornersAt`：-1 < d < 0）。官方注释：ColorOS 对 open-enter / close-exit
 *   动画 `setHasRoundedCorners`。官方用 squircle 只裁前缘两角；这里四角同半径圆角矩形——
 *   后缘两角在移动全程都在屏幕外，看不到差别，而统一半径的圆角矩形是 RenderNode 的硬件轮廓裁剪，
 *   比路径裁剪便宜。
 *
 * 性能：动画值只在 graphicsLayer / drawWithContent 里读（延迟读取），每帧不重组；
 * 不开离屏缓冲，scrim 是一次 drawRect。页面静止时两者都不生效。
 */
internal enum class PageSwitchRole { None, Top, Covered }

/** 当前这一次切换里，[key] 这一页扮演的角色。tab 互换（深度相同）没有压暗也没有圆角。 */
internal fun pageSwitchRole(key: String, from: String, to: String, depthOf: (String) -> Int): PageSwitchRole {
    if (from == to) return PageSwitchRole.None
    val change = depthOf(to) - depthOf(from)
    return when {
        change > 0 -> when (key) { from -> PageSwitchRole.Covered; to -> PageSwitchRole.Top; else -> PageSwitchRole.None }
        change < 0 -> when (key) { to -> PageSwitchRole.Covered; from -> PageSwitchRole.Top; else -> PageSwitchRole.None }
        else -> PageSwitchRole.None
    }
}

@Composable
internal fun AnimatedVisibilityScope.couiPageSwitchDecor(
    key: String,
    host: Transition<String>,
    depthOf: (String) -> Int,
): Modifier {
    // 0 = 在顶上 / 完全露出，1 = 完全被盖 / 完全滑出。进入页 1→0，退出页 0→1，与页面位移同一条 tween。
    val cover = transition.animateFloat(
        transitionSpec = { tween(durationMillis = AppMotion.PageSwitchMillis, easing = AppMotion.PageEasing) },
        label = "coui_page_cover",
    ) { state -> if (state == EnterExitState.Visible) 0f else 1f }
    val cornerPx = rememberScreenCornerRadiusPx()
    val shape = remember(cornerPx) { if (cornerPx > 0f) RoundedCornerShape(cornerPx) else RectangleShape }
    return Modifier
        .graphicsLayer {
            val c = cover.value
            val moving = cornerPx > 0f && c > 0f && c < 1f &&
                pageSwitchRole(key, host.currentState, host.targetState, depthOf) == PageSwitchRole.Top
            this.shape = if (moving) shape else RectangleShape
            clip = moving
        }
        .drawWithContent {
            drawContent()
            val c = cover.value
            if (c > 0f && pageSwitchRole(key, host.currentState, host.targetState, depthOf) == PageSwitchRole.Covered) {
                drawRect(Color.Black, alpha = CoveredDimAmount * c)
            }
        }
}

/** COUI `NavDisplayEffects.dimAmount` 默认值。 */
internal const val CoveredDimAmount = 0.5f

/** 照 coui-nav `NavSystemCornerRadius.android.kt`：屏幕左下圆角；分屏/小窗为 0；无圆角屏为 0。 */
@Composable
private fun rememberScreenCornerRadiusPx(): Float {
    val context = LocalContext.current
    val view = LocalView.current
    val insets = view.rootWindowInsets
    val inMultiWindow = context.findActivity()?.isInMultiWindowMode == true
    return remember(context, view, insets, inMultiWindow) {
        if (inMultiWindow) 0f else {
            val fromInsets = insets?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius?.takeIf { it > 0 }
            (fromInsets ?: bottomCornerRadiusFromResources(context)).toFloat()
        }
    }
}

@SuppressLint("DiscouragedApi")
private fun bottomCornerRadiusFromResources(context: Context): Int {
    val id = context.resources.getIdentifier("rounded_corner_radius_bottom", "dimen", "android")
    return if (id > 0) context.resources.getDimensionPixelSize(id) else 0
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
