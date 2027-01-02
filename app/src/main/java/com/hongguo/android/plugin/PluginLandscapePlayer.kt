package com.hongguo.android.plugin

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.media3.ui.PlayerView
import com.hongguo.android.ui.coui.LocalCouiBlurEnabled
import com.hongguo.android.ui.coui.LocalPageBackdrop
import com.hongguo.android.ui.coui.panelBlur
import com.hongguo.android.ui.coui.rememberMaterialBackdropProvider
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import kotlinx.coroutines.suspendCancellableCoroutine
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import com.hongguo.android.AppThemeStyle
import com.hongguo.android.AppIcons
import com.hongguo.android.DoubleTapAction
import com.hongguo.android.DoubleTapPoint
import com.hongguo.android.DoubleTapSeekAccumulator
import com.hongguo.android.DoubleTapSideFraction
import com.hongguo.android.HongguoTheme
import com.hongguo.android.LandscapeDragPhase
import com.hongguo.android.LandscapeEpisodeDrag
import com.hongguo.android.LandscapeGestureKind
import com.hongguo.android.PlaybackSpeeds
import com.hongguo.android.PlayerGestureHud
import com.hongguo.android.PlayerGestureSettings
import com.hongguo.android.PlayerInteractionLayer
import com.hongguo.android.PlayerLandscapeTimeStyle
import com.hongguo.android.PlayerOsdCaptionStyle
import com.hongguo.android.PlayerOsdPill
import com.hongguo.android.PlayerOsdTitleStyle
import com.hongguo.android.PlayerRollingClock
import com.hongguo.android.PlayerSeekBar
import com.hongguo.android.SeekDragPhase
import com.hongguo.android.adjustedVerticalGestureLevel
import com.hongguo.android.doubleTapAction
import com.hongguo.android.dragSeekTarget
import com.hongguo.android.playbackSpeedLabel
import com.hongguo.android.playerBottomScrim
import com.hongguo.android.playerClock
import com.hongguo.android.playerScrimStops
import com.hongguo.android.playerTopScrim
import com.hongguo.android.rememberCrossfadeRequest
import com.hongguo.android.rememberPlayerBrightnessController
import com.hongguo.android.rememberPlayerVolumeController
import com.hongguo.android.tapSeekBadgeText
import com.hongguo.android.ui.AnimatedIconSwap
import com.hongguo.android.ui.coui.CouiBackButton
import com.hongguo.android.ui.coui.couiVerticalScroll
import io.github.suqi8.coui.kmp.anim.COUIEaseEasing
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.Chip
import io.github.suqi8.coui.kmp.basic.FloatingToolbar
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.IntentSliderPlaybackState
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.SegmentButton
import io.github.suqi8.coui.kmp.basic.Slider
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Close
import io.github.suqi8.coui.kmp.icon.extended.Forward
import io.github.suqi8.coui.kmp.icon.extended.Layers
import io.github.suqi8.coui.kmp.icon.extended.Lock
import io.github.suqi8.coui.kmp.icon.extended.Pause
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Playlist
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.icon.extended.Unlock
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.utils.PressFeedbackType
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import kotlinx.coroutines.delay

private val ChromeFade = tween<Float>(180, easing = COUIEaseEasing)

/** 动漫和影视共用的横屏播放器。选集和线路从底部展开，画面与字幕工具靠右显示。 */
@OptIn(ExperimentalLayoutApi::class)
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
    hidden: @Composable () -> Unit,
    panelVisible: Boolean,
    onDismissPanel: () -> Unit,
    hint: String? = null,
    /** 底栏「选集」：打开选集剧照带。 */
    onOpenPanel: () -> Unit = {},
    /** 底栏「下一集」；null = 没有下一集。 */
    onNext: (() -> Unit)? = null,
    /** 顶栏「线路切换」：线路名 + 当前下标；只有一条线路时不显示切换钮。 */
    roads: List<String> = emptyList(),
    selectedRoad: Int = 0,
    onSelectRoad: (Int) -> Unit = {},
    /** 选集：有剧照时展示 16:9 封面，否则只展示集名。 */
    episodes: List<String> = emptyList(),
    currentEpisode: Int? = null,
    onSelectEpisode: (Int) -> Unit = {},
    episodeImage: (Int) -> String? = { null },
    /** 倍速状态：保存的默认倍速 + 长按临时 2.0×。 */
    speedState: PluginSpeedState? = null,
    /** 复用短剧播放器的分区手势与切集阈值。 */
    gestureSettings: PlayerGestureSettings = PlayerGestureSettings(),
    /** 播放器 Phase 2：系统画中画（PiP）顶栏按钮。 */
    pipSupported: Boolean = false,
    onEnterPiP: (() -> Unit)? = null,
    /** 第 3 波：每部作品记住的画面比例（菜单里切了就记本剧）。 */
    aspectState: PluginAspectState? = null,
    /** 第 3 波：外挂字幕样式 / 当前文件名 / 选择与清除入口。 */
    subtitleStyle: PluginSubtitleStyle = PluginSubtitleStyle(),
    subtitleLabel: String? = null,
    onPickSubtitle: (() -> Unit)? = null,
    onClearSubtitle: (() -> Unit)? = null,
    /** 第 3 波：睡眠定时状态（关闭 / 15 / 30 / 45 / 60 分钟 / 播完本集）。 */
    sleepState: PluginSleepTimerState? = null,
    /** 第 3 波：自动连播前 5 秒倒计时（null = 不显示）。 */
    nextCountdown: Int? = null,
    onCancelAutoNext: () -> Unit = {},
    onNextNow: (() -> Unit)? = null,
) {
    val ownSpeedState = remember { PluginSpeedState() }
    val speed = speedState ?: ownSpeedState
    val ownAspectState = remember { PluginAspectState() }
    val aspect = aspectState ?: ownAspectState
    val context = androidx.compose.ui.platform.LocalContext.current
    val playerPrefs = remember(context) { context.getSharedPreferences("plugin_sources", android.content.Context.MODE_PRIVATE) }
    var showNetworkSpeed by remember { mutableStateOf(playerPrefs.getBoolean("player_show_speed", true)) }
    var softwareDecode by remember { mutableStateOf(PluginPlayerPrefs.readPreferSoftwareDecode(context)) }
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
    // 长按快进中（唯一来源是倍速状态里的临时 holding，不另存一份）。
    val holding = speed.holding
    // 右侧工具卡和底部线路面板互斥。
    var openPanel by remember { mutableStateOf(PluginPlayerPanel.NONE) }
    var videoZoom by remember { mutableFloatStateOf(1f) }
    var transportHeight by remember { mutableIntStateOf(0) }
    var boxHeight by remember { mutableIntStateOf(0) }
    LaunchedEffect(panelVisible) { if (panelVisible) openPanel = PluginPlayerPanel.NONE }

    // 亮度 / 音量手势（同红果横屏）：离开播放器时 rememberPlayerBrightnessController 会还原窗口亮度。
    val brightness = rememberPlayerBrightnessController(active = true)
    val volume = rememberPlayerVolumeController()
    var verticalStart by remember { mutableFloatStateOf(0f) }
    var verticalActive by remember { mutableStateOf(false) }
    var gestureHud by remember { mutableStateOf<Pair<LandscapeGestureKind, Float>?>(null) }
    var renderedHud by remember { mutableStateOf<Pair<LandscapeGestureKind, Float>?>(null) }
    var hudToken by remember { mutableIntStateOf(0) }
    if (gestureHud != null) renderedHud = gestureHud
    val maxVerticalSpanPx = with(LocalDensity.current) { 360.dp.toPx() }

    // 进度只在这里轮询（每 250ms），读进度的只有进度条和时钟两个叶子。
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition.coerceAtLeast(0)
            duration = player.duration.takeIf { it > 0 } ?: 0L
            buffered = if (duration > 0) (player.bufferedPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f
            delay(250)
        }
    }
    // 播放中 4 秒无操作自动清屏（同红果横屏 FullScreenControlsMillis）；手势 / 浮窗 / 长按期间不收起。
    val seeking by remember { androidx.compose.runtime.derivedStateOf { seekFraction != null } }
    LaunchedEffect(cleanScreen, playback.playing, lastTouch, panelVisible, verticalActive, openPanel, holding, seeking) {
        if (!cleanScreen && playback.playing && !panelVisible && openPanel == PluginPlayerPanel.NONE && !verticalActive && !holding && !seeking) {
            delay(4_000)
            cleanScreen = true
        }
    }
    LaunchedEffect(tapBadge) { if (tapBadge != null) { delay(900); tapBadge = null; tapSeek.reset() } }
    LaunchedEffect(lockRevealed) { if (lockRevealed > 0) { delay(2_500); lockRevealed = 0 } }
    // 暂停 / 加载 / 出错时控件回来。
    LaunchedEffect(playback.playing, loading, playback.error) { if (!playback.playing || loading) cleanScreen = false }
    // 倍速：长按期间临时 2.0×，松手（或换默认倍速）立刻回到保存的默认倍速；只有倍速菜单会改保存值。
    LaunchedEffect(speed.holding, speed.saved) { player.playbackParameters = PlaybackParameters(speed.effective) }
    LaunchedEffect(locked) {
        if (locked) {
            cleanScreen = true
            openPanel = PluginPlayerPanel.NONE
            speed.hold(false)
            gestureHud = null
            verticalActive = false
        }
    }
    LaunchedEffect(verticalActive, hudToken) {
        if (!verticalActive && gestureHud != null) { delay(750); gestureHud = null }
    }

    val canSeek = duration > 0 && !loading && playback.error == null
    val gesturesOn = pluginGesturesEnabled(locked, panelVisible, openPanel)
    val canSwipeEpisodes = gesturesOn && episodes.size > 1 && currentEpisode != null &&
        currentEpisode in episodes.indices && nextCountdown == null
    var swipeFrom by remember(currentEpisode, selectedRoad, canSwipeEpisodes) { mutableStateOf<Int?>(null) }
    var swipeTarget by remember(currentEpisode, selectedRoad, canSwipeEpisodes) { mutableStateOf<Int?>(null) }
    val landscapeGestures = pluginGestureSettingsFor(gestureSettings, locked, panelVisible)
    val episodeDrag: (LandscapeEpisodeDrag) -> Boolean = drag@{ event ->
        when (event) {
            is LandscapeEpisodeDrag.Start, is LandscapeEpisodeDrag.Move -> {
                if (!canSwipeEpisodes || holding || seeking) return@drag false
                if (event is LandscapeEpisodeDrag.Start) {
                    swipeFrom = currentEpisode
                    tapBadge = null
                    gestureHud = null
                }
                val dy = if (event is LandscapeEpisodeDrag.Start) event.translation else (event as LandscapeEpisodeDrag.Move).translation
                swipeTarget = pluginDragTarget(swipeFrom, currentEpisode, -dy.compareTo(0f), episodes.size)
            }
            is LandscapeEpisodeDrag.Release, LandscapeEpisodeDrag.Cancel -> {
                val target = (event as? LandscapeEpisodeDrag.Release)?.let {
                    pluginDragTarget(swipeFrom, currentEpisode, it.direction, episodes.size)
                }
                swipeFrom = null
                swipeTarget = null
                if (target != null && canSwipeEpisodes) {
                    lastTouch = System.nanoTime()
                    onSelectEpisode(target)
                }
            }
        }
        true
    }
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
    // 左亮度 / 右音量竖滑：同红果横屏的手感和阈值（65% 屏高走完 0→100%，最多 360dp），带顶部 HUD。
    val verticalDrag: (LandscapeGestureKind, LandscapeDragPhase, Float) -> Boolean = vertical@{ kind, phase, totalDy ->
        if (!gesturesOn) return@vertical false
        when (phase) {
            LandscapeDragPhase.START -> {
                if (holding) return@vertical false
                val start = when (kind) {
                    LandscapeGestureKind.BRIGHTNESS -> brightness.readLevel()
                    LandscapeGestureKind.VOLUME -> volume.readLevel()
                    LandscapeGestureKind.HORIZONTAL_SEEK, LandscapeGestureKind.SWITCH_EPISODE -> return@vertical false
                }
                verticalStart = start
                verticalActive = true
                gestureHud = kind to start
                true
            }
            LandscapeDragPhase.MOVE -> {
                if (!verticalActive) return@vertical false
                val next = adjustedVerticalGestureLevel(
                    startLevel = verticalStart,
                    totalDy = totalDy,
                    containerHeight = boxHeight.coerceAtLeast(1).toFloat(),
                    maxSpanPx = maxVerticalSpanPx,
                )
                val applied = when (kind) {
                    LandscapeGestureKind.BRIGHTNESS -> brightness.applyLevel(next)
                    LandscapeGestureKind.VOLUME -> volume.applyLevel(next)
                    LandscapeGestureKind.HORIZONTAL_SEEK, LandscapeGestureKind.SWITCH_EPISODE -> return@vertical false
                }
                gestureHud = kind to applied
                true
            }
            LandscapeDragPhase.END, LandscapeDragPhase.CANCEL -> {
                verticalActive = false
                hudToken++
                true
            }
        }
    }
    BackHandler(enabled = panelVisible, onBack = onDismissPanel)
    BackHandler(enabled = !panelVisible && openPanel == PluginPlayerPanel.NONE) { if (locked) lockRevealed++ else onBack() }
    BackHandler(enabled = openPanel != PluginPlayerPanel.NONE) {
        openPanel = if (openPanel == PluginPlayerPanel.SLEEP) PluginPlayerPanel.GEAR else PluginPlayerPanel.NONE
    }

    val controlsAvailable = !cleanScreen && !locked && !panelVisible && !holding
    val chromeShown = controlsAvailable && openPanel == PluginPlayerPanel.NONE
    val showingFeedback = gestureHud != null || tapBadge != null || dragFrom != null
    val showTool: (PluginPlayerPanel) -> Unit = { requested ->
        openPanel = pluginPanelExclusive(openPanel, requested)
        lastTouch = System.nanoTime()
    }
    HongguoTheme(AppThemeStyle.WARM, dark = true, applyToWindow = false) {
    Box(modifier.fillMaxSize().background(Color.Black).onSizeChanged { boxHeight = it.height }) {
        PluginVideoSurface(player, Modifier.fillMaxSize().graphicsLayer { scaleX = videoZoom; scaleY = videoZoom },
            resizeMode = aspect.mode.resizeMode, subtitleStyle = subtitleStyle,
            subtitleBottomInsetPx = if (chromeShown) transportHeight else 0)
        hidden()
        PlayerInteractionLayer(
            modifier = Modifier.fillMaxSize().testTag("plugin_player_gestures"),
            enabled = !pluginPanelAnyOpen(openPanel, panelVisible),
            onTap = {
                if (locked) lockRevealed++
                else if (openPanel != PluginPlayerPanel.NONE) { openPanel = PluginPlayerPanel.NONE }
                else { cleanScreen = !cleanScreen; lastTouch = System.nanoTime() }
            },
            onDoubleTap = if (gesturesOn) ({ point: DoubleTapPoint ->
                cleanScreen = !cleanScreen
                when (doubleTapAction(point)) {
                    DoubleTapAction.REWIND -> step(false)
                    DoubleTapAction.FORWARD -> step(true)
                    DoubleTapAction.TOGGLE -> togglePlay()
                }
            }) else null,
            onTapStreak = if (gesturesOn) ({ x: Float ->
                val now = android.os.SystemClock.uptimeMillis()
                when {
                    x < DoubleTapSideFraction && tapSeek.continuing(false, now) -> { step(false); true }
                    x > 1f - DoubleTapSideFraction && tapSeek.continuing(true, now) -> { step(true); true }
                    else -> false
                }
            }) else null,
            // 长按 2.0×：只改临时倍速（speed.hold），绝不碰保存的默认倍速；锁屏 / 面板打开 / 暂停时不触发。
            onHoldSpeedChange = { h -> speed.hold(h && gesturesOn && player.isPlaying) },
            onSeekDrag = if (gesturesOn) ({ phase: SeekDragPhase, fraction: Float ->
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
            }) else null,
            landscapeGestures = if (canSwipeEpisodes) gestureSettings else landscapeGestures,
            onLandscapeEpisodeDrag = if (canSwipeEpisodes) episodeDrag else null,
            onLandscapeVerticalDrag = if (gesturesOn) verticalDrag else null,
        )

        PlayerMaterialLayer(player, playback.hasFirstFrame, playback.playing,
            chromeShown || panelVisible || openPanel != PluginPlayerPanel.NONE || nextCountdown != null, videoZoom) {
        AnimatedVisibility(chromeShown, Modifier.fillMaxSize(), enter = fadeIn(ChromeFade), exit = fadeOut(ChromeFade)) {
            Box(Modifier.fillMaxSize()) {
                val top = playerTopScrim(true)
                val bottom = playerBottomScrim(true)
                Box(Modifier.fillMaxWidth().fillMaxHeight(top.heightFraction).align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(*playerScrimStops(top.maxAlpha).asReversed()
                        .map { (at, alpha) -> (1f - at) to Color.Black.copy(alpha = alpha) }.toTypedArray())))
                Box(Modifier.fillMaxWidth().fillMaxHeight(bottom.heightFraction).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(*playerScrimStops(bottom.maxAlpha)
                        .map { (at, alpha) -> at to Color.Black.copy(alpha = alpha) }.toTypedArray())))
                AnimatedVisibility(!showingFeedback, Modifier.align(Alignment.TopStart),
                    enter = fadeIn(ChromeFade), exit = fadeOut(ChromeFade)) {
                    PlayerHeader(
                        hint ?: subtitle, showNetworkSpeed && (playback.playing || playback.buffering), aspect.mode.label,
                        hasRoads = roads.size > 1, onBack = onBack, onTool = showTool,
                        onPip = onEnterPiP?.takeIf { pipSupported },
                    )
                }
                PlayerTransportBar(
                    modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged { transportHeight = it.height },
                    title = title, videoWidth = playback.videoWidth, videoHeight = playback.videoHeight,
                    playing = playback.playing, loading = loading, onToggle = togglePlay,
                    onPrevious = currentEpisode?.takeIf { it > 0 && it in episodes.indices }?.let { current ->
                        { lastTouch = System.nanoTime(); onSelectEpisode(current - 1) }
                    },
                    onNext = onNext?.let { next -> { lastTouch = System.nanoTime(); next() } },
                    speedLabel = playbackSpeedLabel(speed.saved), onTool = showTool,
                    hasSubtitles = onPickSubtitle != null || subtitleLabel != null,
                    subtitleActive = subtitleLabel != null,
                    onEpisodes = if (episodes.isEmpty()) null else ({ lastTouch = System.nanoTime(); onOpenPanel() }),
                ) {
                    PlayerRollingClock({ seekFraction?.let { (it * duration).toLong() } ?: position }, duration,
                        style = PlayerLandscapeTimeStyle, color = PlayerFg, modifier = Modifier.testTag("plugin_player_time"))
                    PlayerSeekBar(
                        value = { seekFraction ?: if (duration > 0) position.toFloat() / duration else 0f },
                        onValueChange = { seekFraction = it },
                        onValueChangeFinished = {
                            if (canSeek) seekFraction?.let { val t = (it * duration).toLong(); player.seekTo(t); position = t }
                            seekFraction = null
                        },
                        enabled = canSeek, bufferedFraction = { buffered },
                        mediaPlaybackState = when {
                            loading || playback.buffering -> IntentSliderPlaybackState.LoadingBuffering
                            playback.playing -> IntentSliderPlaybackState.Playing
                            else -> IntentSliderPlaybackState.Paused
                        },
                        modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
                    )
                    PlayerRollingClock({ duration }, duration, style = PlayerLandscapeTimeStyle, color = PlayerFg,
                        modifier = Modifier.testTag("plugin_player_duration"))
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
                    colors = ProgressIndicatorDefaults.loadingViewColors(foregroundColor = PlayerFg, backgroundColor = Color.Transparent),
                    strokeWidth = 2.dp, size = 32.dp)
                var seconds by remember(loading) { mutableIntStateOf(0) }
                LaunchedEffect(loading) { while (loading) { delay(1_000); seconds++ } }
                val text = when {
                    !loading -> "正在缓冲"
                    seconds >= 6 && loadingText != null -> "$loadingText（${seconds}s）"
                    else -> loadingText ?: "正在加载"
                }
                Text(text, style = COUITheme.textStyles.bodyXS, color = PlayerFg.copy(alpha = .85f))
            }
        }
        // 错误等（由调用方给），不和转圈同时出现。
        if (!showSpinner) centerOverlay()

        // 第 5 波（收尾）：亮度 / 音量手势 HUD 不放画面正中挡脸——改成细长轻薄胶囊放在偏上的位置（顶部提示下方）。
        AnimatedVisibility(
            visible = gestureHud != null && gesturesOn,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 72.dp),
            enter = fadeIn(tween(120, easing = COUIEaseEasing)),
            exit = fadeOut(tween(180, easing = COUIEaseEasing)),
        ) {
            renderedHud?.let { (kind, level) -> PlayerGestureHud(kind, level, compact = true, modifier = Modifier.testTag("plugin_player_gesture_hud")) }
        }

        // 自动换线路的轻提示（顶部居中，同倍速胶囊的 OSD 样式）。
        var lastHint by remember { mutableStateOf("") }
        if (hint != null) lastHint = hint
        AnimatedVisibility(hint != null && swipeTarget == null && !chromeShown && !holding && gesturesOn && tapBadge == null && dragFrom == null && gestureHud == null, Modifier.align(Alignment.TopCenter).padding(top = 32.dp), enter = fadeIn(ChromeFade), exit = fadeOut(ChromeFade)) {
            PlayerOsdPill(Modifier.testTag("plugin_player_road_hint")) {
                Text(lastHint, style = PlayerOsdCaptionStyle, color = PlayerFg)
            }
        }

        // 第 3 波：自动连播前 5 秒倒计时条（取消 / 立即下一集）。
        val countdown = nextCountdown
        LaunchedEffect(countdown != null) {
            if (countdown != null) {
                openPanel = PluginPlayerPanel.NONE
                if (panelVisible) onDismissPanel()
            }
        }
        if (countdown != null) {
            PlayerToolbar(
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(bottom = if (chromeShown) with(LocalDensity.current) { transportHeight.toDp() } + 8.dp else 20.dp)
                    .testTag("plugin_auto_next_countdown"),
            ) {
                Text(PluginAutoNext.label(countdown), color = PlayerFg, style = COUITheme.textStyles.bodyS,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).padding(horizontal = 12.dp).testTag("plugin_auto_next_label"))
                ToolbarLabel("取消", "plugin_auto_next_cancel") { onCancelAutoNext(); lastTouch = System.nanoTime() }
                if (onNextNow != null) ToolbarLabel("立即下一集", "plugin_auto_next_now", active = true) {
                    lastTouch = System.nanoTime()
                    onNextNow()
                }
            }
        }

        // 长按 2.0× 快进胶囊（顶部居中）：「2.0× 快进中」，松手立刻恢复。
        AnimatedVisibility(holding, Modifier.align(Alignment.TopCenter).padding(top = 24.dp), enter = fadeIn(ChromeFade), exit = fadeOut(ChromeFade)) {
            PlayerOsdPill(Modifier.testTag("plugin_player_hold_speed")) {
                Text("${PluginHoldSpeed}× 快进中", style = PlayerOsdTitleStyle, color = PlayerFg)
                Text("松手恢复", style = PlayerOsdCaptionStyle, color = PlayerFg.copy(alpha = .75f))
            }
        }
        var lastSwipeLabel by remember { mutableStateOf("") }
        val targetLabel = swipeTarget?.let(episodes::getOrNull)
        if (targetLabel != null) lastSwipeLabel = targetLabel
        AnimatedVisibility(targetLabel != null, Modifier.align(Alignment.TopCenter).padding(top = 32.dp),
            enter = fadeIn(ChromeFade), exit = fadeOut(ChromeFade)) {
            PlayerOsdPill(Modifier.testTag("plugin_player_swipe_episode")) {
                Text(lastSwipeLabel, style = PlayerOsdTitleStyle, color = PlayerFg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // 双击跳转 / 拖动进度的时间胶囊（顶部居中）。
        val dragBadge = if (dragFrom != null) seekFraction else null
        val badge = tapBadge
        AnimatedVisibility((badge != null || dragBadge != null) && gesturesOn && !holding && gestureHud == null, Modifier.align(Alignment.TopCenter).padding(top = 32.dp),
            enter = fadeIn(ChromeFade), exit = fadeOut(ChromeFade)) {
            PlayerOsdPill(Modifier.testTag("plugin_player_seek_pill")) {
                val text = when {
                    dragBadge != null -> "${playerClock((dragBadge * duration).toLong(), duration)} / ${playerClock(duration)}"
                    badge != null -> tapSeekBadgeText(playerClock(badge.first, duration), badge.second)
                    else -> ""
                }
                Text(text, style = PlayerOsdTitleStyle, color = PlayerFg)
            }
        }

        val dismissTool = { openPanel = PluginPlayerPanel.NONE; lastTouch = System.nanoTime() }
        if (pluginPanelAnyOpen(openPanel, panelVisible)) {
            Box(Modifier.fillMaxSize().testTag("plugin_player_panel_scrim").pointerInput(panelVisible, openPanel) {
                detectTapGestures(onTap = {
                    if (panelVisible) onDismissPanel()
                    dismissTool()
                })
            })
        }
        PlayerToolCard(
            visible = controlsAvailable && openPanel == PluginPlayerPanel.SPEED,
            title = "播放速度", tag = "plugin_player_speed_picker", closeTag = "plugin_speed_close",
            onDismiss = dismissTool,
        ) {
            PlayerChoices(PlaybackSpeeds, speed.saved, "plugin_speed", ::playbackSpeedLabel) {
                speed.choose(it)
                dismissTool()
            }
        }
        PlayerToolCard(
            visible = controlsAvailable && openPanel == PluginPlayerPanel.ASPECT,
            title = "画面比例", tag = "plugin_player_aspect_picker", closeTag = "plugin_aspect_close",
            onDismiss = dismissTool,
        ) {
            SegmentButton(
                items = remember { PluginAspectMode.entries.map { it.label } },
                selectedIndex = aspect.mode.ordinal,
                onSelectedIndexChange = { aspect.choose(PluginAspectMode.entries[it]) },
                modifier = Modifier.fillMaxWidth().testTag("plugin_aspect_options"),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("画面缩放 ${String.format("%.2f", videoZoom)}×", color = COUITheme.colorScheme.labelSecondary,
                    style = COUITheme.textStyles.bodyS, modifier = Modifier.weight(1f).testTag("plugin_aspect_zoom_label"))
                TextButton("重置", onClick = { aspect.choose(PluginAspectMode.Default); videoZoom = 1f },
                    minWidth = 0.dp, minHeight = 40.dp, materialBackdrop = false,
                    colors = ButtonDefaults.textButtonColorsBorderless(), textStyle = COUITheme.textStyles.bodyS,
                    insideMargin = PaddingValues(horizontal = 8.dp), modifier = Modifier.testTag("plugin_aspect_reset"))
            }
            Slider(
                value = videoZoom, onValueChange = { videoZoom = it.coerceIn(1f, 2f) },
                valueRange = 1f..2f, showKeyPoints = false, material = false,
                modifier = Modifier.fillMaxWidth().height(40.dp).testTag("plugin_aspect_zoom"),
            )
        }
        PlayerToolCard(
            visible = controlsAvailable && openPanel == PluginPlayerPanel.SUBTITLE,
            title = "字幕", tag = "plugin_player_subtitle_window", closeTag = "plugin_subtitle_close",
            onDismiss = dismissTool,
        ) {
            if (!subtitleLabel.isNullOrBlank()) Text(
                subtitleLabel, color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyS,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(),
            )
            if (onPickSubtitle != null) Button(
                onClick = { dismissTool(); onPickSubtitle() },
                modifier = Modifier.fillMaxWidth().testTag("plugin_player_subtitle_pick"),
            ) { Text(if (subtitleLabel == null) "选择字幕文件" else "更换字幕文件") }
            if (subtitleLabel != null && onClearSubtitle != null) TextButton(
                "关闭字幕", onClick = { dismissTool(); onClearSubtitle() }, materialBackdrop = false,
                colors = ButtonDefaults.textButtonColorsBorderless(),
                modifier = Modifier.fillMaxWidth().testTag("plugin_player_subtitle_clear"),
            )
        }
        // 定时选择在同一张卡内展开，避免两个独立弹窗交接时同时占用触摸和返回事件。
        // 退出动画保留最后一页，避免点完定时后闪回设置首页。
        var lastSettingsPage by remember { mutableStateOf(PluginPlayerPanel.GEAR) }
        val settingsVisible = openPanel == PluginPlayerPanel.GEAR || openPanel == PluginPlayerPanel.SLEEP
        val settingsPage = if (settingsVisible) openPanel else lastSettingsPage
        LaunchedEffect(settingsPage) { lastSettingsPage = settingsPage }
        val choosingTimer = settingsPage == PluginPlayerPanel.SLEEP && sleepState != null
        PlayerToolCard(
            visible = controlsAvailable && settingsVisible,
            title = if (choosingTimer) "定时关闭" else "播放设置",
            tag = if (choosingTimer) "plugin_player_sleep_picker" else "plugin_player_gear_picker",
            closeTag = "plugin_gear_close", onDismiss = dismissTool,
        ) {
            if (choosingTimer) {
                PlayerChoices(PluginSleepTimer.Options, sleepState.option, "plugin_sleep", PluginSleepTimer::label) {
                    sleepState.select(it)
                    dismissTool()
                }
            } else {
                SwitchPreference(
                    title = "优先软解", summary = "下次打开播放器生效", checked = softwareDecode,
                    onCheckedChange = { softwareDecode = it; PluginPlayerPrefs.writePreferSoftwareDecode(context, it) },
                    insideMargin = PaddingValues(vertical = 6.dp), modifier = Modifier.testTag("plugin_prefer_software"),
                )
                SwitchPreference(
                    title = "显示网速", checked = showNetworkSpeed, onCheckedChange = {
                        showNetworkSpeed = it
                        playerPrefs.edit().putBoolean("player_show_speed", it).apply()
                    },
                    insideMargin = PaddingValues(vertical = 6.dp), modifier = Modifier.testTag("plugin_show_speed"),
                )
                if (sleepState != null) TextButton(
                    sleepState.badgeText?.let { "定时关闭 · $it" } ?: "定时关闭",
                    onClick = { showTool(PluginPlayerPanel.SLEEP) },
                    materialBackdrop = false, modifier = Modifier.fillMaxWidth().testTag("plugin_timer_open"),
                )
            }
        }

        PlayerShelf(
            visible = controlsAvailable && openPanel == PluginPlayerPanel.ROADS,
            title = "播放线路", tag = "plugin_player_roads_picker", onDismiss = dismissTool,
        ) {
            LazyRow(
                state = rememberLazyListState(selectedRoad.coerceIn(0, roads.lastIndex.coerceAtLeast(0))),
                flingBehavior = rememberCOUIFlingBehavior(), contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth(),
            ) {
                itemsIndexed(roads) { index, name ->
                    Chip(selected = index == selectedRoad, label = name,
                        onClick = { dismissTool(); if (index != selectedRoad) onSelectRoad(index) },
                        minHeight = 40.dp, cornerRadius = 20.dp, modifier = Modifier.testTag("plugin_player_road_$index"))
                }
            }
        }
        PlayerShelf(
            visible = panelVisible, title = "选集 · 共 ${episodes.size} 集",
            tag = "plugin_player_panel", onDismiss = onDismissPanel,
        ) {
            LazyRow(
                state = rememberLazyListState((currentEpisode ?: 0).coerceIn(0, episodes.lastIndex.coerceAtLeast(0))),
                flingBehavior = rememberCOUIFlingBehavior(), contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().testTag("plugin_player_episode_strip"),
            ) {
                itemsIndexed(episodes) { index, label ->
                    val selected = index == currentEpisode
                    val select = { if (selected) onDismissPanel() else onSelectEpisode(index) }
                    val poster = episodeImage(index)?.takeIf { it.isNotBlank() }
                    val item = Modifier.testTag("plugin_player_episode_$index")
                    val colors = COUITheme.colorScheme
                    val shape = SquircleShape(14.dp)
                    Card(
                        modifier = item.width(146.dp).then(if (selected) Modifier.border(1.5.dp, PlayerFg, shape) else Modifier),
                        cornerRadius = 14.dp, insideMargin = PaddingValues(0.dp),
                        colors = CardDefaults.defaultColors(color = colors.container8),
                        pressFeedbackType = PressFeedbackType.Sink, onClick = select,
                    ) {
                        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                            if (poster != null) AsyncImage(rememberCrossfadeRequest(poster), null,
                                Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                                0.28f to Color.Transparent, 1f to Color.Black.copy(alpha = .76f))))
                            Row(Modifier.align(Alignment.BottomStart).padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (selected) Icon(COUIIcons.Play, "正在播放", tint = PlayerFg, modifier = Modifier.size(15.dp))
                                Text(label, color = PlayerFg, style = COUITheme.textStyles.bodyS,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
    }
    }
}

/** SurfaceView 不在 Compose 的绘制层里。只在控件可见时采样低分辨率色彩，
 * 通过 COUI 的独立背景层供工具栏和面板共享；没有存盘或重绘整段视频。 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun BoxScope.PlayerMaterialLayer(
    player: ExoPlayer, ready: Boolean, playing: Boolean, visible: Boolean, zoom: Float,
    content: @Composable BoxScope.() -> Unit,
) {
    val enabled = LocalCouiBlurEnabled.current && isRuntimeShaderSupported()
    val sample = remember(player, ready, visible) { mutableStateOf<Bitmap?>(null) }
    val hasSample by remember(sample) { androidx.compose.runtime.derivedStateOf { sample.value != null } }
    LaunchedEffect(player, enabled, visible, ready, playing) {
        if (!enabled || !visible || !ready) return@LaunchedEffect
        val handler = Handler(Looper.getMainLooper())
        var failures = 0
        while (failures < 3) {
            val view = (EpisodeCovers.surface?.get() as? PlayerView)?.takeIf { it.player === player }
            val surface = view?.videoSurfaceView as? SurfaceView
            val valid = surface != null && surface.isShown && surface.holder.surface.isValid && surface.width > 0 && surface.height > 0
            if (valid) {
                val ratio = surface.height.toFloat() / surface.width
                val bitmap = Bitmap.createBitmap(160, (160 * ratio).toInt().coerceIn(1, 320), Bitmap.Config.ARGB_8888)
                val success = suspendCancellableCoroutine<Boolean> { cont ->
                    try {
                        PixelCopy.request(surface, bitmap, { result ->
                            if (cont.isActive) cont.resumeWith(Result.success(result == PixelCopy.SUCCESS))
                        }, handler)
                    } catch (_: IllegalArgumentException) { cont.resumeWith(Result.success(false)) }
                }
                if (success) {
                    sample.value = bitmap
                    if (!playing) break
                    failures = 0
                } else failures++
            } else failures++
            delay(320)
        }
        if (failures >= 3) sample.value = null
    }
    val usable = enabled && visible && hasSample
    val backdrop = if (usable) rememberLayerBackdrop(rememberGraphicsLayer()) {
        drawRect(Color.Black)
        sample.value?.let { bitmap ->
            val ratio = bitmap.width.toFloat() / bitmap.height
            val w = minOf(size.width, size.height * ratio) * zoom
            val h = w / ratio
            drawImage(bitmap.asImageBitmap(), dstOffset = IntOffset(((size.width - w) / 2).toInt(), ((size.height - h) / 2).toInt()),
                dstSize = IntSize(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1)))
        }
    } else null
    if (backdrop != null) Spacer(Modifier.matchParentSize().layerBackdrop(backdrop))
    val scope = this
    CompositionLocalProvider(LocalPageBackdrop provides backdrop,
        LocalMaterialBackdrop provides rememberMaterialBackdropProvider(backdrop)) { scope.content() }
}

/** 同一组内只应用一次底栏材质，按钮自身保持透明。 */
@Composable
private fun PlayerToolbar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    FloatingToolbar(
        modifier = modifier, materialEffect = LocalCouiBlurEnabled.current, color = Color.Black.copy(alpha = .54f),
        outSidePadding = PaddingValues(0.dp), shadowElevation = 0.dp,
    ) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@Composable
private fun ToolbarLabel(label: String, tag: String, active: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick, modifier = Modifier.testTag(tag),
        minWidth = 44.dp, minHeight = 40.dp, insideMargin = PaddingValues(horizontal = 8.dp),
        colors = ButtonDefaults.buttonColors(color = Color.Transparent, contentColor = PlayerFg),
    ) {
        Text(label, color = if (active) COUITheme.colorScheme.primary else PlayerFg,
            style = COUITheme.textStyles.bodyS, fontWeight = FontWeight.Medium, maxLines = 1,
            modifier = Modifier.testTag("${tag}_label"))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerHeader(
    subtitle: String, monitorNetwork: Boolean, aspectLabel: String, hasRoads: Boolean,
    onBack: () -> Unit, onTool: (PluginPlayerPanel) -> Unit, onPip: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.statusBarsIgnoringVisibility)
                .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CouiBackButton(onClick = onBack, tint = PlayerFg, material = LocalCouiBlurEnabled.current)
        Column(Modifier.weight(1f)) {
            val kbps = rememberNetworkSpeedKbps(monitorNetwork)
            val showRate = monitorNetwork && kbps > 0
            if (subtitle.isNotBlank() || showRate) Row(verticalAlignment = Alignment.CenterVertically) {
                if (subtitle.isNotBlank()) Text(subtitle, modifier = Modifier.weight(1f, fill = false),
                    color = PlayerFg, style = COUITheme.textStyles.bodyS,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (showRate) Text("$kbps KB/s", color = PlayerFg.copy(alpha = .75f), maxLines = 1,
                    style = COUITheme.textStyles.bodyXS,
                    modifier = Modifier.padding(start = if (subtitle.isBlank()) 0.dp else 10.dp).testTag("plugin_player_net_speed"))
            }
        }
        PlayerToolbar {
            if (hasRoads) IconButton(onClick = { onTool(PluginPlayerPanel.ROADS) }, material = false,
                modifier = Modifier.testTag("plugin_player_roads")) {
                Icon(COUIIcons.Layers, "线路切换", tint = PlayerFg, modifier = Modifier.size(21.dp))
            }
            ToolbarLabel(aspectLabel, "plugin_player_aspect") { onTool(PluginPlayerPanel.ASPECT) }
            if (onPip != null) IconButton(onClick = onPip, material = false, modifier = Modifier.testTag("plugin_player_pip")) {
                Icon(AppIcons.PictureInPicture, "画中画", tint = PlayerFg, modifier = Modifier.size(21.dp))
            }
            IconButton(onClick = { onTool(PluginPlayerPanel.GEAR) }, material = false, modifier = Modifier.testTag("plugin_player_gear")) {
                Icon(COUIIcons.Settings, "播放设置", tint = PlayerFg, modifier = Modifier.size(21.dp))
            }
        }
    }
}

@Composable
private fun PlayerTransportBar(
    modifier: Modifier, title: String, videoWidth: Int, videoHeight: Int,
    playing: Boolean, loading: Boolean, onToggle: () -> Unit, onPrevious: (() -> Unit)?, onNext: (() -> Unit)?,
    speedLabel: String, onTool: (PluginPlayerPanel) -> Unit, hasSubtitles: Boolean, subtitleActive: Boolean,
    onEpisodes: (() -> Unit)?, timeline: @Composable RowScope.() -> Unit,
) {
    Box(modifier.fillMaxWidth()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
        .padding(horizontal = 16.dp).padding(bottom = 10.dp)) {
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, color = PlayerFg, style = COUITheme.textStyles.bodyL, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (videoWidth > 0 && videoHeight > 0) Text("$videoWidth × $videoHeight", color = PlayerFg.copy(alpha = .74f),
                    style = COUITheme.textStyles.bodyXS, maxLines = 1)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = timeline)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onPrevious != null) IconButton(onClick = onPrevious, material = false,
                        modifier = Modifier.testTag("plugin_player_previous")) {
                        Icon(COUIIcons.Forward, "上一集", tint = PlayerFg, modifier = Modifier.size(21.dp).graphicsLayer { scaleX = -1f })
                    }
                    IconButton(onClick = onToggle, enabled = !loading, material = false,
                        modifier = Modifier.testTag("plugin_player_play_pause")) {
                        AnimatedIconSwap(playing) { active ->
                            Icon(if (active) COUIIcons.Pause else COUIIcons.Play, if (active) "暂停" else "播放",
                                tint = PlayerFg, modifier = Modifier.size(24.dp))
                        }
                    }
                    if (onNext != null) IconButton(onClick = onNext, material = false,
                        modifier = Modifier.testTag("plugin_player_next")) {
                        Icon(COUIIcons.Forward, "下一集", tint = PlayerFg, modifier = Modifier.size(21.dp))
                    }
                }
                Spacer(Modifier.weight(1f))
                PlayerToolbar {
                    ToolbarLabel(speedLabel, "plugin_player_speed") { onTool(PluginPlayerPanel.SPEED) }
                    if (hasSubtitles) ToolbarLabel("字幕", "plugin_player_subtitle", subtitleActive) { onTool(PluginPlayerPanel.SUBTITLE) }
                    if (onEpisodes != null) IconButton(onClick = onEpisodes, material = false,
                        modifier = Modifier.testTag("plugin_player_episodes")) {
                        Icon(COUIIcons.Playlist, "选集", tint = PlayerFg, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> PlayerChoices(options: List<T>, current: T, tag: String, label: (T) -> String, onSelect: (T) -> Unit) {
    options.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { option ->
                Chip(selected = option == current, onClick = { onSelect(option) }, label = label(option),
                    minHeight = 40.dp, cornerRadius = 20.dp, insideMargin = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.weight(1f).testTag("${tag}_$option"))
            }
        }
    }
}

@Composable
private fun BoxScope.PlayerShelf(
    visible: Boolean, title: String, tag: String, onDismiss: () -> Unit, content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        enter = slideInVertically(tween(240, easing = COUIEaseEasing)) { it } + fadeIn(ChromeFade),
        exit = slideOutVertically(tween(180, easing = COUIEaseEasing)) { it } + fadeOut(ChromeFade),
    ) {
        PlayerGlassPanel(Modifier.fillMaxWidth().testTag(tag), shelf = true) {
            Column(Modifier.couiVerticalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 16.dp)) {
                ToolHeading(title, "${tag}_close", onDismiss, Modifier.padding(start = 18.dp, end = 8.dp, bottom = 4.dp))
                content()
            }
        }
    }
}

@Composable
private fun PlayerGlassPanel(modifier: Modifier, shelf: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val material = if (shelf) panelBlur(MaterialBlurDefaults::bottomSheet) else panelBlur(MaterialBlurDefaults::dialog)
    val shape = SquircleShape(24.dp)
    Card(
        modifier = modifier.clip(shape).then(material?.backgroundModifier ?: Modifier)
            .border(.75.dp, PlayerFg.copy(alpha = .16f), shape),
        cornerRadius = 24.dp, insideMargin = PaddingValues(0.dp),
        colors = CardDefaults.defaultColors(color = material?.backgroundColor ?: Color.Black.copy(alpha = .78f)),
        content = content,
    )
}

@Composable
private fun ToolHeading(title: String, closeTag: String, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.bodyM,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        IconButton(onClick = onDismiss, material = false, modifier = Modifier.testTag(closeTag)) {
            Icon(COUIIcons.Close, "关闭", tint = COUITheme.colorScheme.labelSecondary, modifier = Modifier.size(18.dp))
        }
    }
}

/** 工具卡只占用右侧一小块；在分屏或大字体下，内容可以在安全区域内滚动。 */
@Composable
private fun BoxScope.PlayerToolCard(
    visible: Boolean,
    title: String,
    tag: String,
    closeTag: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.CenterEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp),
        enter = slideInHorizontally(tween(220, easing = COUIEaseEasing)) { it / 5 } + fadeIn(ChromeFade),
        exit = slideOutHorizontally(tween(160, easing = COUIEaseEasing)) { it / 5 } + fadeOut(ChromeFade),
    ) {
        PlayerGlassPanel(Modifier.width(264.dp).animateContentSize().testTag(tag)) {
            Column(
                Modifier.couiVerticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ToolHeading(title, closeTag, onDismiss)
                content()
            }
        }
    }
}

@Composable
private fun LockButton(locked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    IconButton(
        onClick = onClick, material = LocalCouiBlurEnabled.current, backgroundColor = Color.Transparent,
        modifier = modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(start = 16.dp)
            .testTag(if (locked) "plugin_player_unlock" else "plugin_player_lock"),
    ) {
        Icon(if (locked) COUIIcons.Lock else COUIIcons.Unlock, if (locked) "解锁" else "锁屏", Modifier.size(21.dp), tint = PlayerFg)
    }
}

/** d21（beta 8 录屏：标题、副标题、「正在选择最优线路…」被海报取色染成暗红、几乎看不清）：播放器永远压在黑底视频上，前景固定纯白。 */
private val PlayerFg = Color.White
