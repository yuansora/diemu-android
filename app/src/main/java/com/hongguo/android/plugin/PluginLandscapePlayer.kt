package com.hongguo.android.plugin

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.hongguo.android.AppThemeStyle
import com.hongguo.android.DoubleTapAction
import com.hongguo.android.DoubleTapPoint
import com.hongguo.android.DoubleTapSeekAccumulator
import com.hongguo.android.DoubleTapSideFraction
import com.hongguo.android.HongguoTheme
import com.hongguo.android.PlaybackSpeeds
import com.hongguo.android.PlayerInteractionLayer
import com.hongguo.android.PlayerLandscapeTimeStyle
import com.hongguo.android.PlayerOsdCaptionStyle
import com.hongguo.android.PlayerOsdPill
import com.hongguo.android.PlayerOsdTitleStyle
import com.hongguo.android.PlayerRollingClock
import com.hongguo.android.PlayerRoundControlColor
import com.hongguo.android.PlayerSeekBar
import com.hongguo.android.PlayerSidePanel
import com.hongguo.android.SeekDragPhase
import com.hongguo.android.doubleTapAction
import com.hongguo.android.dragSeekTarget
import com.hongguo.android.playerBottomScrim
import com.hongguo.android.playerClock
import com.hongguo.android.playerScrimStops
import com.hongguo.android.playerTopScrim
import com.hongguo.android.speedRailIndex
import com.hongguo.android.tapSeekBadgeText
import com.hongguo.android.ui.AnimatedIconSwap
import com.hongguo.android.ui.coui.CouiBackButton
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.IntentSliderPlaybackState
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Lock
import io.github.suqi8.coui.kmp.icon.extended.Pause
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Unlock
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.anim.COUIEaseEasing
import kotlinx.coroutines.delay

private val ChromeFade = tween<Float>(180, easing = COUIEaseEasing)

/**
 * d10（用户：插件源「播放器问题也非常大」）：动漫 / 影视的横屏播放器不再是单独的简陋控件，而是用红果短剧横屏播放器
 * （sync17 成果）的同一批零件拼成：
 *  - 手势：[PlayerInteractionLayer]（单击立即切清屏、左右三分之一双击 ±10 秒且连点累加 + 时间胶囊、中间双击播放 / 暂停、
 *    长按 2 倍速 + 长按横滑换档、横向拖动画面拖进度）；
 *  - 进度：[PlayerSeekBar]（COUI IntentSlider 媒体进度条）+ 两侧 [PlayerRollingClock]（COUI RollingNumber H:MM:SS）；
 *  - 遮罩：[playerTopScrim] / [playerBottomScrim] 同一组渐变；
 *  - 锁定：同红果的半透明黑圆钮（[PlayerRoundControlColor]），锁定后只剩解锁钮；
 *  - 加载：COUI [CircularProgressIndicator] 白色（解析 / 缓冲 / 换集同一个），加载时中间不再叠一个播放三角；
 *  - 选集 / 线路：红果的 [PlayerSidePanel]（深色播放器面板，右侧滑入），内容套深色 COUI 主题。
 * 数据源、选集、线路仍由调用方（动漫 / 影视页）接进来。
 */
@Composable
internal fun PluginLandscapePlayer(
    title: String,
    subtitle: String,
    player: ExoPlayer,
    playback: PluginPlaybackState,
    onBack: () -> Unit,
    loading: Boolean,
    loadingText: String?,
    modifier: Modifier = Modifier,
    centerOverlay: @Composable BoxScope.() -> Unit,
    topActions: @Composable RowScope.() -> Unit,
    hidden: @Composable () -> Unit,
    panelVisible: Boolean,
    onDismissPanel: () -> Unit,
    panel: @Composable ColumnScope.() -> Unit,
    hint: String? = null,
) {
    var cleanScreen by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(false) }
    var lockRevealed by remember { mutableIntStateOf(0) }
    var lastTouch by remember { mutableLongStateOf(0L) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableFloatStateOf(0f) }
    var seekFraction by remember { mutableStateOf<Float?>(null) }
    var dragFrom by remember { mutableStateOf<Long?>(null) }
    val tapSeek = remember { DoubleTapSeekAccumulator() }
    var tapBadge by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var holding by remember { mutableStateOf(false) }
    var holdSpeed by remember { mutableFloatStateOf(2f) }
    var railStart by remember { mutableIntStateOf(-1) }
    val railStepPx = with(LocalDensity.current) { 36.dp.toPx() }

    // 进度只在这里轮询（每 250ms），读进度的只有进度条和时钟两个叶子。
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition.coerceAtLeast(0)
            duration = player.duration.takeIf { it > 0 } ?: 0L
            buffered = if (duration > 0) (player.bufferedPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f
            delay(250)
        }
    }
    // 播放中 4 秒无操作自动清屏（同红果横屏 FullScreenControlsMillis）。
    LaunchedEffect(cleanScreen, playback.playing, lastTouch, panelVisible) {
        if (!cleanScreen && playback.playing && !panelVisible) { delay(4_000); cleanScreen = true }
    }
    LaunchedEffect(tapBadge) { if (tapBadge != null) { delay(900); tapBadge = null; tapSeek.reset() } }
    LaunchedEffect(lockRevealed) { if (lockRevealed > 0) { delay(2_500); lockRevealed = 0 } }
    // 暂停 / 加载 / 出错时控件回来。
    LaunchedEffect(playback.playing, loading, playback.error) { if (!playback.playing || loading) cleanScreen = false }
    LaunchedEffect(holding, holdSpeed) {
        player.playbackParameters = PlaybackParameters(if (holding) holdSpeed else 1f)
    }

    val canSeek = duration > 0 && !loading && playback.error == null
    val togglePlay = {
        if (player.playbackState == Player.STATE_ENDED) { player.seekTo(0); player.play() }
        else if (player.playWhenReady) player.pause() else player.play()
        lastTouch = System.nanoTime()
    }
    val step: (Boolean) -> Unit = { forward ->
        if (canSeek) {
            val target = tapSeek.next(forward, player.currentPosition, duration, android.os.SystemClock.uptimeMillis())
            player.seekTo(target); position = target
            tapBadge = target to tapSeek.streakDeltaMs
        }
    }
    BackHandler(enabled = !panelVisible) { if (locked) lockRevealed++ else onBack() }

    Box(modifier.fillMaxSize().background(Color.Black)) {
        PluginVideoSurface(player, Modifier.fillMaxSize())
        hidden()
        PlayerInteractionLayer(
            modifier = Modifier.fillMaxSize().testTag("plugin_player_gestures"),
            enabled = !panelVisible,
            onTap = {
                if (locked) lockRevealed++ else { cleanScreen = !cleanScreen; lastTouch = System.nanoTime() }
            },
            onDoubleTap = if (locked) null else ({ point: DoubleTapPoint ->
                cleanScreen = !cleanScreen
                when (doubleTapAction(point)) {
                    DoubleTapAction.REWIND -> step(false)
                    DoubleTapAction.FORWARD -> step(true)
                    DoubleTapAction.TOGGLE -> togglePlay()
                }
            }),
            onTapStreak = if (locked) null else ({ x: Float ->
                val now = android.os.SystemClock.uptimeMillis()
                when {
                    x < DoubleTapSideFraction && tapSeek.continuing(false, now) -> { step(false); true }
                    x > 1f - DoubleTapSideFraction && tapSeek.continuing(true, now) -> { step(true); true }
                    else -> false
                }
            }),
            onHoldSpeedChange = { h -> holding = h && !locked && player.isPlaying; if (!h) holdSpeed = 2f },
            onHoldSlide = { dx ->
                if (dx == null) railStart = -1
                else if (holding) {
                    if (railStart < 0) railStart = PlaybackSpeeds.indexOf(2f).coerceAtLeast(0)
                    holdSpeed = PlaybackSpeeds[speedRailIndex(railStart, dx, railStepPx, PlaybackSpeeds.size)]
                }
            },
            onSeekDrag = if (locked) null else ({ phase: SeekDragPhase, fraction: Float ->
                when (phase) {
                    SeekDragPhase.START -> if (!canSeek) false else { dragFrom = player.currentPosition; seekFraction = position.toFloat() / duration; true }
                    SeekDragPhase.MOVE -> { dragFrom?.let { from -> dragSeekTarget(from, duration, fraction)?.let { seekFraction = it.toFloat() / duration } }; true }
                    SeekDragPhase.END, SeekDragPhase.CANCEL -> {
                        val from = dragFrom
                        val target = if (phase == SeekDragPhase.END && from != null) dragSeekTarget(from, duration, fraction) else null
                        if (target != null) { player.seekTo(target); position = target }
                        dragFrom = null; seekFraction = null; true
                    }
                }
            }),
        )

        // 遮罩 + 控件（单击清屏、锁定时只剩解锁钮），淡入淡出 180ms COUIEase，可打断。
        val chromeShown = !cleanScreen && !locked && !panelVisible
        AnimatedVisibility(chromeShown, Modifier.fillMaxSize(), enter = fadeIn(ChromeFade), exit = fadeOut(ChromeFade)) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val top = playerTopScrim(true)
                val bottom = playerBottomScrim(true)
                Box(Modifier.fillMaxWidth().height(maxHeight * top.heightFraction).align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(*playerScrimStops(top.maxAlpha).asReversed()
                        .map { (at, alpha) -> (1f - at) to Color.Black.copy(alpha = alpha) }.toTypedArray())))
                Box(Modifier.fillMaxWidth().height(maxHeight * bottom.heightFraction).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(*playerScrimStops(bottom.maxAlpha)
                        .map { (at, alpha) -> at to Color.Black.copy(alpha = alpha) }.toTypedArray())))
                val white = COUITheme.colorScheme.labelOnColor
                Row(
                    Modifier.fillMaxWidth().align(Alignment.TopStart)
                        .windowInsetsPadding(WindowInsets.displayCutout).padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CouiBackButton(onClick = onBack, tint = white, material = false)
                    Column(Modifier.weight(1f).padding(start = 4.dp)) {
                        Text(title, color = white, style = COUITheme.textStyles.bodyL, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (subtitle.isNotEmpty()) Text(subtitle, color = white.copy(alpha = .75f), style = COUITheme.textStyles.bodyXS,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    topActions()
                }
                Column(
                    Modifier.fillMaxWidth().align(Alignment.BottomStart)
                        .windowInsetsPadding(WindowInsets.displayCutout).padding(horizontal = 12.dp).padding(bottom = 8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val shownPosition = { seekFraction?.let { (it * duration).toLong() } ?: position }
                        PlayerRollingClock(shownPosition, duration, style = PlayerLandscapeTimeStyle, color = white,
                            modifier = Modifier.testTag("plugin_player_time"))
                        PlayerSeekBar(
                            value = { seekFraction ?: if (duration > 0) position.toFloat() / duration else 0f },
                            onValueChange = { seekFraction = it; lastTouch = System.nanoTime() },
                            onValueChangeFinished = {
                                seekFraction?.let { val t = (it * duration).toLong(); player.seekTo(t); position = t }
                                seekFraction = null
                            },
                            enabled = canSeek,
                            bufferedFraction = { buffered },
                            mediaPlaybackState = when {
                                loading || playback.buffering -> IntentSliderPlaybackState.LoadingBuffering
                                playback.playing -> IntentSliderPlaybackState.Playing
                                else -> IntentSliderPlaybackState.Paused
                            },
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                        )
                        PlayerRollingClock({ duration }, duration, style = PlayerLandscapeTimeStyle, color = white,
                            modifier = Modifier.testTag("plugin_player_duration"))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = togglePlay, enabled = !loading, material = false,
                            modifier = Modifier.testTag("plugin_player_play_pause")) {
                            AnimatedIconSwap(playback.playing) { playing ->
                                Icon(if (playing) COUIIcons.Pause else COUIIcons.Play, if (playing) "暂停" else "播放",
                                    tint = white, modifier = Modifier.size(24.dp))
                            }
                        }
                        Spacer(Modifier.weight(1f))
                    }
                }
                LockButton(locked = false, Modifier.align(Alignment.CenterStart)) { locked = true; cleanScreen = true }
            }
        }
        // 锁定中：点画面只冒出解锁钮，2.5 秒后自己收起。
        AnimatedVisibility(locked && lockRevealed > 0, Modifier.align(Alignment.CenterStart), enter = fadeIn(ChromeFade), exit = fadeOut(ChromeFade)) {
            LockButton(locked = true, Modifier) { locked = false; lockRevealed = 0; cleanScreen = false }
        }

        // 加载：解析 / 缓冲 / 换集同一个 COUI 转圈（白色），延迟 300ms 出现，快的不闪。
        var showSpinner by remember { mutableStateOf(false) }
        LaunchedEffect(loading || playback.buffering) {
            if (loading || playback.buffering) { delay(300); showSpinner = true } else showSpinner = false
        }
        AnimatedVisibility(showSpinner && playback.error == null, Modifier.align(Alignment.Center), enter = fadeIn(ChromeFade), exit = fadeOut(ChromeFade)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(13.dp)) {
                CircularProgressIndicator(
                    colors = ProgressIndicatorDefaults.loadingViewColors(foregroundColor = COUITheme.colorScheme.labelOnColor, backgroundColor = Color.Transparent),
                    strokeWidth = 2.dp, size = 32.dp)
                var seconds by remember(loading) { mutableIntStateOf(0) }
                LaunchedEffect(loading) { while (loading) { delay(1_000); seconds++ } }
                val text = when {
                    !loading -> "正在缓冲"
                    seconds >= 6 && loadingText != null -> "$loadingText（${seconds}s）"
                    else -> loadingText ?: "正在加载"
                }
                Text(text, style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelOnColor.copy(alpha = .85f))
            }
        }
        // 错误等（由调用方给），不和转圈同时出现。
        if (!showSpinner) centerOverlay()

        // d19：自动换线路的轻提示（顶部居中，同倍速胶囊的 OSD 样式），约 2.6 秒后淡出。
        var lastHint by remember { mutableStateOf("") }
        if (hint != null) lastHint = hint
        AnimatedVisibility(hint != null && !holding, Modifier.align(Alignment.TopCenter).padding(top = 24.dp), enter = fadeIn(ChromeFade), exit = fadeOut(ChromeFade)) {
            PlayerOsdPill(Modifier.testTag("plugin_player_road_hint")) {
                Text(lastHint, style = PlayerOsdCaptionStyle, color = COUITheme.colorScheme.labelOnColor)
            }
        }

        // 长按倍速胶囊（顶部居中，同红果）。
        AnimatedVisibility(holding, Modifier.align(Alignment.TopCenter).padding(top = 24.dp), enter = fadeIn(ChromeFade), exit = fadeOut(ChromeFade)) {
            PlayerOsdPill(Modifier.testTag("plugin_player_hold_speed")) {
                Text("${holdSpeed.toString().removeSuffix(".0")}× 倍速", style = PlayerOsdTitleStyle, color = COUITheme.colorScheme.labelOnColor)
                Text("左右滑动调整", style = PlayerOsdCaptionStyle, color = COUITheme.colorScheme.labelOnColor.copy(alpha = .75f))
            }
        }
        // 双击跳转 / 拖动进度的时间胶囊（顶部居中）。
        val dragBadge = seekFraction?.takeIf { dragFrom != null }
        val badge = tapBadge
        AnimatedVisibility(badge != null || dragBadge != null, Modifier.align(Alignment.TopCenter).padding(top = 24.dp),
            enter = fadeIn(ChromeFade), exit = fadeOut(ChromeFade)) {
            PlayerOsdPill(Modifier.testTag("plugin_player_seek_pill")) {
                val text = when {
                    dragBadge != null -> "${playerClock((dragBadge * duration).toLong(), duration)} / ${playerClock(duration)}"
                    badge != null -> tapSeekBadgeText(playerClock(badge.first, duration), badge.second)
                    else -> ""
                }
                Text(text, style = PlayerOsdTitleStyle, color = COUITheme.colorScheme.labelOnColor)
            }
        }

        // 选集 / 线路：红果的深色侧滑面板；面板里的 COUI 组件套深色主题（不再是浅色面板压在黑画面上）。
        PlayerSidePanel(visible = panelVisible, onDismiss = onDismissPanel, tag = "plugin_player_panel") {
            HongguoTheme(AppThemeStyle.WARM, dark = true, applyToWindow = false) {
                Column(Modifier.fillMaxSize()) { panel() }
            }
        }
    }
}

@Composable
private fun LockButton(locked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(color = PlayerRoundControlColor, contentColor = COUITheme.colorScheme.labelOnColor),
        cornerRadius = 24.dp, minWidth = 48.dp, minHeight = 48.dp, insideMargin = PaddingValues(0.dp),
        modifier = modifier.windowInsetsPadding(WindowInsets.displayCutout).padding(start = 12.dp)
            .testTag(if (locked) "plugin_player_unlock" else "plugin_player_lock"),
    ) {
        Icon(if (locked) COUIIcons.Lock else COUIIcons.Unlock, if (locked) "解锁" else "锁屏", Modifier.size(24.dp))
    }
}
