package com.hongguo.android.ui.coui

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.graphicsLayer
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.blur.Backdrop
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.blur.MaterialBlendMode
import io.github.suqi8.coui.kmp.blur.MaterialBlurStyle
import io.github.suqi8.coui.kmp.blur.TopAppBarGlow
import io.github.suqi8.coui.kmp.blur.ViewBlurStyle
import io.github.suqi8.coui.kmp.blur.couiMaterialBlur
import io.github.suqi8.coui.kmp.blur.couiViewBlur
import io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
import io.github.suqi8.coui.kmp.effect.MaterialBackdropProvider
import io.github.suqi8.coui.kmp.effect.MaterialBackdropSpec
import io.github.suqi8.coui.kmp.effect.MaterialBlurBlendMode
import io.github.suqi8.coui.kmp.effect.MaterialBlurProvider
import io.github.suqi8.coui.kmp.effect.MaterialBlurSpec
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * 页面背景层与材质模糊桥接。主体照抄
 * `.claude/skills/coui-app/references/scaffold.md` 的 CouiBlur.kt 模板；
 * `PanelBlur` 在单独的 PanelBlur.kt 里（模板里它也在本文件，见该文件注释）。
 *
 * 规则：只有录进背景层的东西才能被模糊；不要让一个元素采样录有自己的背景层。
 * 关掉模糊时（`LocalCouiBlurEnabled provides false` 或设备不支持 runtime shader）
 * 各桥接返回 null，COUI 用不透明底色兜底。
 */

/** 是否使用 COUI 17 材质模糊（可接到用户设置上）。 */
val LocalCouiBlurEnabled = staticCompositionLocalOf { true }

/**
 * 录有当前页面的背景层，由 [CouiPageScaffold] / [CouiScreenHost] 提供，
 * 供从该页打开的对话框、底部弹窗和菜单模糊它。
 */
val LocalPageBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/** 返回一个录有页面（画在窗口背景色上）的背景层，模糊关掉时返回 null。 */
@Composable
fun rememberPageBackdrop(): LayerBackdrop? {
    if (!LocalCouiBlurEnabled.current || !isRuntimeShaderSupported()) return null
    val background = COUITheme.colorScheme.backgroundWithCard
    // COUI 2.3.0：底色交给 backgroundColor，内容每帧只录一次（屏幕与捕获共用），效果相同、开销更小。
    return rememberLayerBackdrop(rememberGraphicsLayer(), backgroundColor = background)
}

/**
 * 把背景层桥接到 coui-ui 的 `LocalMaterialBackdrop`（按钮、悬浮栏、FAB、工具栏）。
 * 背景层必须录的是这些元素背后的东西，绝不能是元素自己。
 */
@Composable
fun rememberMaterialBackdropProvider(backdrop: Backdrop?): MaterialBackdropProvider? {
    val active = LocalCouiBlurEnabled.current && backdrop != null && isRuntimeShaderSupported()
    return remember(backdrop, active) {
        if (active && backdrop != null) {
            MaterialBackdropProvider { spec, shape ->
                Modifier.couiViewBlur(backdrop = backdrop, style = spec.toViewBlurStyle(), shape = shape)
            }
        } else {
            null
        }
    }
}

/** 把背景层桥接到 coui-ui 的 `LocalPopupMaterialBlur`（下拉菜单、列表弹窗、上下文菜单）。 */
@Composable
fun rememberPopupMaterialBlur(backdrop: Backdrop?): MaterialBlurProvider? {
    val active = LocalCouiBlurEnabled.current && backdrop != null && isRuntimeShaderSupported()
    return remember(backdrop, active) {
        if (active && backdrop != null) {
            MaterialBlurProvider { spec, shape ->
                Modifier.couiMaterialBlur(backdrop = backdrop, style = spec.toMaterialBlurStyle(), shape = shape)
            }
        } else {
            null
        }
    }
}

/**
 * 对话框 / 底部弹窗的 COUI 17 模糊面板：把返回的 [PanelBlur.backgroundModifier]
 * 与 [PanelBlur.backgroundColor] 传给组件的 `backgroundModifier` /
 * `backgroundColor`，并置 `materialStroke = blur != null`。
 *
 * @param style 如 `MaterialBlurDefaults::dialog` 或 `MaterialBlurDefaults::bottomSheet`。
 */
@Composable
fun panelBlur(style: (isDark: Boolean) -> MaterialBlurStyle): PanelBlur? {
    val backdrop = LocalPageBackdrop.current
    if (!LocalCouiBlurEnabled.current || backdrop == null || !isRuntimeShaderSupported()) return null
    return PanelBlur(
        backgroundModifier = Modifier.couiMaterialBlur(
            backdrop = backdrop,
            style = style(COUITheme.colorScheme.isDark),
        ),
        backgroundColor = Color.Transparent,
    )
}

/**
 * sync17-d：同 [topBarGlow]，但滚动量由调用方给（详情页：海报区在顶栏下面时不起凝光，见 DetailScreen）。
 * 凝光本身（模糊半径、渐变、30dp 淡入）是 COUI [TopAppBarGlow] 原样。
 */
@Composable
internal fun topBarGlowFor(
    scrollOffsetPx: () -> Float,
    backdrop: LayerBackdrop? = LocalPageBackdrop.current,
): (@Composable BoxScope.() -> Unit)? {
    if (backdrop == null) return null
    val colors = COUITheme.colorScheme
    return {
        TopAppBarGlow(
            backdrop = backdrop,
            scrollOffsetPx = scrollOffsetPx,
            isDark = colors.isDark,
            baseColor = colors.backgroundWithCard,
            enabled = true,
        )
    }
}

/**
 * The top bar's condensed-light glow, wired parameter-for-parameter after the COUI
 * example app (suqi8/coui, example/shared/src/commonMain/kotlin/ui/AppPage.kt,
 * AppPageTopBar): the offset is the scroll behavior's own [glowScrollOffsetPx]
 * report (no multiplier — a pinned bar reports the content distance, so the glow
 * fully reveals after 30dp of scroll), the blur radius is the library default
 * (TopAppBarGlowDefaults.BlurRadiusPx, COUI 17's 30 raw-pixel token — not a
 * dp-converted override), and the base is the page surface the backdrop itself is
 * cleared with, so the glow band and the page share one color in both themes.
 * [baseColor] / [dark] exist for bars floating over artwork (the update page's
 * expanded state), whose sheet is not the page surface.
 */
@Composable
internal fun topBarGlow(
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop? = LocalPageBackdrop.current,
    baseColor: Color? = null,
    dark: Boolean? = null,
): (@Composable BoxScope.() -> Unit)? {
    if (backdrop == null) return null
    val colors = COUITheme.colorScheme
    return {
        TopAppBarGlow(
            backdrop = backdrop,
            scrollOffsetPx = { scrollBehavior.state.glowScrollOffsetPx },
            isDark = dark ?: colors.isDark,
            baseColor = baseColor ?: colors.backgroundWithCard,
            enabled = true,
        )
    }
}

/**
 * sync16：更新页顶栏的模糊。两层 COUI [TopAppBarGlow]，参数分别是 COUI 示例页面（example/shared/.../ui/AppPage.kt
 * 332–341：isDark = colors.isDark、baseColor = colors.backgroundWithCard）与夜色展开页（isDark = true、
 * baseColor = 夜色，深色时 TopAppBarGlow 用它自己的 DarkGradientColor 渐变）；[night] 给出 0..1 的夜色比例，
 * 两层按它在图层阶段交叉淡变（只在绘制阶段读，不重组）。模糊半径、渐变曲线、随滚动淡入
 * 和 24dp 延伸带都是 TopAppBarGlow 原样。
 */
@Composable
internal fun updateBarGlow(
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
    pageBase: Color,
    pageDark: Boolean,
    nightBase: Color = Color(0xFF101023),
    night: () -> Float,
): (@Composable BoxScope.() -> Unit)? {
    if (backdrop == null) return null
    return {
        TopAppBarGlow(
            backdrop = backdrop,
            scrollOffsetPx = { scrollBehavior.state.glowScrollOffsetPx },
            isDark = pageDark,
            baseColor = pageBase,
            modifier = Modifier.graphicsLayer { alpha = 1f - night().coerceIn(0f, 1f) },
            enabled = true,
        )
        TopAppBarGlow(
            backdrop = backdrop,
            scrollOffsetPx = { scrollBehavior.state.glowScrollOffsetPx },
            isDark = true,
            baseColor = nightBase,
            modifier = Modifier.graphicsLayer { alpha = night().coerceIn(0f, 1f) },
            enabled = true,
        )
    }
}

@Composable
internal fun topBarColor(backdrop: LayerBackdrop? = LocalPageBackdrop.current): Color =
    if (backdrop == null) COUITheme.colorScheme.backgroundWithCard else Color.Transparent

private fun MaterialBackdropSpec.toViewBlurStyle(): ViewBlurStyle = ViewBlurStyle(
    blurRadiusPx = blurRadiusPx,
    layer1 = layer1,
    mode1 = mode1,
    layer2 = layer2,
    mode2 = mode2,
)

private fun MaterialBlurSpec.toMaterialBlurStyle(): MaterialBlurStyle = MaterialBlurStyle(
    blurRadiusPx = blurRadiusPx,
    mixColor = mixColor,
    blendColor = blendColor,
    blendMode = when (blendMode) {
        MaterialBlurBlendMode.Overlay -> MaterialBlendMode.Overlay
        MaterialBlurBlendMode.ColorDodge -> MaterialBlendMode.ColorDodge
        MaterialBlurBlendMode.GlowOverlay -> MaterialBlendMode.GlowOverlay
        MaterialBlurBlendMode.GlowColorDodge -> MaterialBlendMode.GlowColorDodge
    },
)
