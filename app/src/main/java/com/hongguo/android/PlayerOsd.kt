package com.hongguo.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.ListPopupDefaults
import io.github.suqi8.coui.kmp.effect.LocalPopupMaterialBlur
import io.github.suqi8.coui.kmp.theme.COUITheme

/*
 * sync17（对比报告第 6 条）：播放器提示胶囊统一成一个组件——长按倍速 / 锁定提示、短提示、拖动时间、
 * 双击跳转、亮度音量 HUD 共用同一形状（COUI Squircle 20dp，和播放器浮层同一个 PlayerPopoverShape）、
 * 同一底、同一内边距、同一套 COUI 字体档（标题 headlineXS 半粗 / 说明 bodyXS，数字等宽）。
 *
 * COUI 没有播放器 OSD 组件（明确标注，不是照搬某个 COUI 控件）。材质：有 COUI 弹窗材质模糊提供者
 * （LocalPopupMaterialBlur）时用 COUI 17 弹窗材质 ListPopupDefaults.materialBlurSpec(深色)；播放器画面是
 * SurfaceView，Compose 录不到视频帧，所以播放器里实际没有提供者，走 COUI 的不模糊兜底——深色 surface 半透明底，
 * 这和 COUI 弹窗在无模糊时的做法一致。
 */
internal const val PlayerOsdAlpha = .88f

@Composable
internal fun Modifier.playerOsdSurface(): Modifier {
    val blur = LocalPopupMaterialBlur.current?.materialBlur(ListPopupDefaults.materialBlurSpec(true), PlayerPopoverShape)
    val clipped = clip(PlayerPopoverShape)
    return if (blur != null) clipped.then(blur) else clipped.background(PlayerPanelColor.copy(alpha = PlayerOsdAlpha))
}

internal val PlayerOsdTitleStyle: TextStyle
    @Composable get() = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")

internal val PlayerOsdCaptionStyle: TextStyle
    @Composable get() = COUITheme.textStyles.bodyXS.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")

/** The one player hint surface: centred column, same padding everywhere. */
@Composable
internal fun PlayerOsdPill(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.playerOsdSurface().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}
