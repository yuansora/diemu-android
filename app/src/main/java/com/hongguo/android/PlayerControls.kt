package com.hongguo.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.IntentSlider
import io.github.suqi8.coui.kmp.basic.IntentSliderDefaults
import io.github.suqi8.coui.kmp.basic.IntentSliderPlaybackState
import io.github.suqi8.coui.kmp.basic.IntentSliderSize
import io.github.suqi8.coui.kmp.basic.Slider
import io.github.suqi8.coui.kmp.basic.SliderDefaults
import io.github.suqi8.coui.kmp.theme.COUITheme

internal val PlaybackSpeeds = listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f)

internal fun playbackSpeedLabel(speed: Float): String = "${speed.toString().removeSuffix(".0")}×"

internal val PlaybackQualities = listOf("", "480p", "720p", "1080p")

internal fun playbackQualityLabel(quality: String): String = quality.ifEmpty { "自动" }

/** Notice when a manually chosen quality had to fall back to a nearby available track. */
internal fun qualityFallbackNotice(requested: String, actualDefinition: String): String? {
    if (requested.isEmpty() || actualDefinition.isBlank()) return null
    val wantedPx = com.hongguo.api.service.AppSource.pixelsOf(requested)
    val actualPx = com.hongguo.api.service.AppSource.pixelsOf(actualDefinition)
    if (wantedPx <= 0 || actualPx <= 0 || kotlin.math.abs(actualPx - wantedPx) <= 48) return null
    val display = if (actualDefinition.matches(Regex("\\d+"))) "${actualDefinition}p" else actualDefinition
    return "本集无 $requested，已自动切换为 $display"
}

/**
 * 播放进度条：横竖屏共用 COUI 媒体进度条 [IntentSlider]（COUI 17 `COUIIntentSeekBar`）。
 *
 * sync17：横屏原来的「普通 Slider + 自绘 4dp 缓冲条」删掉，和竖屏一样走示例 MediaIntentSlider 的写法
 * （视频上白色配色、缓冲走 secondaryValue）。[value] / [bufferedFraction] 传的是读取函数：进度补间值只在
 * 本组件里读，逐帧变化只让进度条自己重组，不带着整行控制条。
 */
@Composable
internal fun PlayerSeekBar(
    value: () -> Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    bufferedFraction: () -> Float = { 0f },
    mediaPlaybackState: IntentSliderPlaybackState = IntentSliderPlaybackState.Playing,
    /** IntentSlider 拖动时整条跟手的橡皮筋位移（像素），时间文字可随之移动（示例 MediaIntentSlider）。 */
    onDragHorizontalOffsetChange: ((Float) -> Unit)? = null,
) {
    PlayerMediaSeekBar(value(), onValueChange, onValueChangeFinished, enabled, modifier, bufferedFraction(),
        mediaPlaybackState, onDragHorizontalOffsetChange)
}

/** Fixed-value form (instrumented tests and static previews). */
@Composable
internal fun PlayerSeekBar(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    bufferedFraction: Float = 0f,
    mediaPlaybackState: IntentSliderPlaybackState? = null,
    onDragHorizontalOffsetChange: ((Float) -> Unit)? = null,
) = PlayerSeekBar({ value }, onValueChange, onValueChangeFinished, enabled, modifier, { bufferedFraction },
    mediaPlaybackState ?: IntentSliderPlaybackState.Paused, onDragHorizontalOffsetChange)

/**
 * 竖屏播放进度条：COUI [IntentSlider]，写法照示例 app `IntentSliderDemo.kt` 的 MediaIntentSlider（:340–396）
 * 与 PausableIntentSlider（:296–315）：showThumb（暂停 / 触摸时冒出圆点）、followSystemTheme = false（视频上的
 * 固定白色配色 `fixedColors`）、size = Large（静止 6dp、按下 10dp）、playbackState、secondaryValue = 缓冲。
 * 没用 conicLight（锥光会把进度染成粉色并每帧画光，蓝 / 彩色只表状态的约定和流畅度红线都不允许），也没给
 * LocalMaterialBackdrop（把视频录进背景层要每帧多一次全屏绘制），所以背景是 COUI 的半透明白填充。
 *
 * IntentSlider 的轨道两端各内缩 [IntentSliderDefaults.HorizontalPadding]（14dp，圆点和橡皮筋会伸进去）；
 * 这里把整条向两边各撑出 14dp，让轨道起止与上方剧名、下方时间文字对齐。
 */
@Composable
private fun PlayerMediaSeekBar(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    enabled: Boolean,
    modifier: Modifier,
    bufferedFraction: Float,
    playbackState: IntentSliderPlaybackState,
    onDragHorizontalOffsetChange: ((Float) -> Unit)?,
) {
    val inset = IntentSliderDefaults.HorizontalPadding
    IntentSlider(
        value = value.coerceIn(0f, 1f),
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        enabled = enabled,
        showThumb = true,
        followSystemTheme = false,
        playbackState = playbackState,
        secondaryValue = bufferedFraction.coerceIn(0f, 1f),
        onDragHorizontalOffsetChange = onDragHorizontalOffsetChange,
        size = IntentSliderSize.Large,
        modifier = modifier.fillMaxWidth()
            .layout { measurable, constraints ->
                val extra = (inset * 2).roundToPx()
                val width = if (constraints.hasBoundedWidth) constraints.maxWidth + extra else constraints.maxWidth
                val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                val outer = if (constraints.hasBoundedWidth) constraints.maxWidth else placeable.width
                layout(outer, placeable.height) { placeable.place(-(inset.roundToPx()), 0) }
            }
            .heightIn(min = 40.dp)
            .semantics {
                if (!enabled) disabled()
                // COUI 的无障碍 setProgress 只改值；播放器 seek 还要提交（同下方 Slider 版）。
                setProgress { target ->
                    if (!enabled) false
                    else {
                        onValueChange(target.coerceIn(0f, 1f))
                        onValueChangeFinished()
                        true
                    }
                }
            },
    )
}
