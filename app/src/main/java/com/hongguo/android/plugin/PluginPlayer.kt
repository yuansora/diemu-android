package com.hongguo.android.plugin

import androidx.compose.foundation.layout.fillMaxHeight
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.hongguo.android.createVideoPlayer
import com.hongguo.tv.findActivity
import com.hongguo.android.ui.coui.CouiBackButton
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Pause
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.RotateLeft
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * 播放器重做包（Phase 1）· 起播预缓冲 + 平稳抢缓存：
 *  - [BufferForPlaybackMs] 800ms：起缓冲只要 0.8 秒就出画（d19 是 1 秒），起播更快；
 *  - [BufferForPlaybackAfterRebufferMs] 1500ms：卡顿后恢复只等 1.5 秒；
 *  - [MinBufferMs] 12s / [MaxBufferMs] 60s：出画后积极往后缓到 60 秒（多数插件源一集 5–10 分钟，基本一次缓完），
 *    低于 12 秒才回头补，网络抖一下不至于马上卡住；
 *  - prioritizeTimeOverSizeThresholds：宁可丢旧缓冲也守住时长目标，低内存机不 OOM。
 * 数值关系必须满足 ExoPlayer 的约束：bufferForPlayback ≤ bufferForPlaybackAfterRebuffer ≤ minBuffer ≤ maxBuffer。
 */
internal object PluginBufferConfig {
    const val MinBufferMs = 12_000
    const val MaxBufferMs = 60_000
    const val BufferForPlaybackMs = 800
    const val BufferForPlaybackAfterRebufferMs = 1_500

    /** [DefaultLoadControl.Builder.setBufferDurationsMs] 的四个参数，单独抽出来方便单测校验。 */
    fun durations(): IntArray = intArrayOf(MinBufferMs, MaxBufferMs, BufferForPlaybackMs, BufferForPlaybackAfterRebufferMs)

    fun loadControl(): DefaultLoadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(MinBufferMs, MaxBufferMs, BufferForPlaybackMs, BufferForPlaybackAfterRebufferMs)
        .setPrioritizeTimeOverSizeThresholds(true)
        .build()
}

/** 插件播放器：沿用红果的 ExoPlayer 构建（createVideoPlayer：解码器回退、音频属性、耳机拔出暂停）。 */
@OptIn(UnstableApi::class)
internal fun createPluginPlayer(context: Context): ExoPlayer = createVideoPlayer(context, PluginBufferConfig.loadControl())

/** 第 3 波：设置里的「优先软解」——Media3 PREFER_SOFTWARE。 */
@OptIn(UnstableApi::class)
internal fun createPluginPlayerSoftware(context: Context): ExoPlayer =
    createVideoPlayer(context, PluginBufferConfig.loadControl(), preferSoftwareDecode = true)

/** 按地址起播；带规则 / M3U 的 UA 与 Referer，HLS 显式标 m3u8（Media3 HLS 模块）；可带外挂字幕。 */
@OptIn(UnstableApi::class)
internal fun ExoPlayer.playUrl(context: Context, url: String, userAgent: String, referer: String, startMs: Long = 0L,
                               headers: Map<String, String> = emptyMap(), subtitles: List<PluginSubtitle> = emptyList(),
                               startPlaying: Boolean = true) {
    // d17：jar 爬虫给的播放请求头（User-Agent / Referer / Cookie 等）原样带上。
    val ua = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: userAgent
    val extra = LinkedHashMap<String, String>()
    if (referer.isNotBlank()) extra["Referer"] = referer
    headers.forEach { (k, v) -> if (!k.equals("User-Agent", true)) extra[k] = v }
    val http = DefaultHttpDataSource.Factory()
        .setUserAgent(ua.ifBlank { KazumiRuleEngine.DEFAULT_USER_AGENT })
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(8_000)
        .setReadTimeoutMs(15_000)
        .setDefaultRequestProperties(extra)
    val item = MediaItem.Builder().setUri(url).apply {
        val path = url.substringBefore('?').lowercase()
        if (path.endsWith(".m3u8") || path.endsWith(".m3u") || path.contains(".m3u8/")) setMimeType(MimeTypes.APPLICATION_M3U8)
        if (subtitles.isNotEmpty()) setSubtitleConfigurations(subtitles.map { it.toConfiguration() })
    }.build()
    setMediaSource(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)).createMediaSource(item), startMs)
    prepare()
    playWhenReady = startPlaying
}

/** 只有视频画面的 PlayerView（控件全是 COUI，在 Compose 里画），同红果 VideoSurface 的接法。 */
@OptIn(UnstableApi::class)
@Composable
internal fun PluginVideoSurface(
    player: ExoPlayer?,
    modifier: Modifier = Modifier,
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT,
    subtitleStyle: PluginSubtitleStyle? = null,
    subtitleBottomInsetPx: Int = 0,
) {
    val inset by rememberUpdatedState(subtitleBottomInsetPx)
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                useController = false
                this.resizeMode = resizeMode
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                setKeepContentOnPlayerReset(true)
                keepScreenOn = true
                this.player = player
                subtitleView?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    positionCaptions(inset)
                }
                EpisodeCovers.surface = java.lang.ref.WeakReference(this)
            }
        },
        update = { view ->
            if (view.player !== player) view.player = player
            if (view.resizeMode != resizeMode) view.resizeMode = resizeMode
            subtitleStyle?.let { style ->
                view.applySubtitleStyle(style)
                view.positionCaptions(inset)
            }
            EpisodeCovers.surface = java.lang.ref.WeakReference(view)
        },
        onRelease = { it.player = null },
        modifier = modifier,
    )
}

/** 只抬高与控制栏相交的字幕区域；视频适应屏幕时，下方黑边可能已经足够。 */
@OptIn(UnstableApi::class)
private fun PlayerView.positionCaptions(inset: Int) {
    val captions = subtitleView ?: return
    if (captions.height <= 0) return
    val bounds = android.graphics.Rect(0, 0, captions.width, captions.height)
    offsetDescendantRectToMyCoords(captions, bounds)
    val overlap = (inset - (height - bounds.bottom)).coerceAtLeast(0)
    val fraction = (overlap.toFloat() / captions.height).coerceAtMost(.5f)
    captions.setBottomPaddingFraction(androidx.media3.ui.SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION + fraction)
}

/** 播放器的播放状态（逐帧不读，只在事件里更新）。 */
internal class PluginPlaybackState {
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var ended by mutableStateOf(false)
    /** 画面尺寸（画中画比例用；首帧前为 0，沿用最后一次已知尺寸避免小窗跳成 9:16）。 */
    var videoWidth by mutableStateOf(0)
    var videoHeight by mutableStateOf(0)
    /** 第 4 波：是否已渲染出首帧（未出首帧前跳过片头按钮一律隐藏且禁用）。 */
    var hasFirstFrame by mutableStateOf(false)
}

/** 播放器 Phase 2：只在开关打开时给 ExoPlayer 挂上轻量锐化后期；关闭时一行都不碰（零开销）。 */
@OptIn(UnstableApi::class)
@Composable
internal fun rememberPluginPlayer(sharpen: Boolean = false): Pair<ExoPlayer, PluginPlaybackState> {
    val context = LocalContext.current
    val preferSoftware = remember(context) { PluginPlayerPrefs.readPreferSoftwareDecode(context) }
    val player = remember { if (preferSoftware) createPluginPlayerSoftware(context) else createPluginPlayer(context) }
    val state = remember { PluginPlaybackState() }
    LaunchedEffect(player, sharpen) {
        runCatching { player.setVideoEffects(if (sharpen) listOf(AnimeSharpenEffect()) else emptyList()) }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { state.playing = isPlaying }
            override fun onPlaybackStateChanged(playbackState: Int) {
                state.buffering = playbackState == Player.STATE_BUFFERING
                state.ended = playbackState == Player.STATE_ENDED
                if (playbackState == Player.STATE_IDLE) state.hasFirstFrame = false
                if (playbackState == Player.STATE_READY) state.error = null
            }
            override fun onRenderedFirstFrame() { state.hasFirstFrame = true }
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                state.hasFirstFrame = false
            }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    state.videoWidth = videoSize.width
                    state.videoHeight = videoSize.height
                }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                state.error = error.errorCodeName.let { "播放失败（$it）" }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    return player to state
}

/**
 * 横屏全屏：照红果播放页（requestPlayerFullScreen 的 SENSOR_LANDSCAPE），横屏时隐藏系统栏，
 * 返回键先退出全屏；离开页面恢复进入前的方向与系统栏。
 */
@Composable
internal fun rememberFullScreenController(forceLandscape: Boolean = false): FullScreenController {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findActivity() }
    val controller = remember(activity) { FullScreenController(activity) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    controller.landscape = landscape
    DisposableEffect(activity) {
        val original = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        // d10：画面画进刘海 / 挖孔一侧（同红果横屏），离开时还原。
        val window = activity?.window
        val originalCutout = if (android.os.Build.VERSION.SDK_INT >= 28) window?.attributes?.layoutInDisplayCutoutMode else null
        if (forceLandscape && android.os.Build.VERSION.SDK_INT >= 28 && window != null) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        onDispose {
            if (originalCutout != null && window != null && android.os.Build.VERSION.SDK_INT >= 28) {
                window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = originalCutout }
            }
            activity?.requestedOrientation = original
            activity?.window?.let { WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.systemBars()) }
        }
    }
    // d9：动漫 / 影视点播放直接进横屏全屏（照 CapyPlayer），没有中间的竖屏播放页。
    LaunchedEffect(forceLandscape) { if (forceLandscape) controller.set(true) }
    LaunchedEffect(landscape) {
        val window = activity?.window ?: return@LaunchedEffect
        val insets = WindowCompat.getInsetsController(window, view)
        if (landscape) {
            insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insets.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            insets.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    BackHandler(enabled = landscape && !forceLandscape) { controller.set(false) }
    return controller
}

internal class FullScreenController(private val activity: Activity?) {
    var landscape by mutableStateOf(false)
    private var exiting = false

    /**
     * d10：先锁竖屏，等配置真的转成竖屏（或 600ms 兜底）再执行 [then]（关播放页）。
     * 期间播放页还在最上面（黑底），下面的详情页转好竖屏后才露出来。
     */
    fun exitToPortraitThen(then: () -> Unit) {
        val act = activity as? androidx.activity.ComponentActivity
        if (act == null || act.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            then(); return
        }
        if (exiting) return
        exiting = true
        act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
        var done = false
        lateinit var listener: androidx.core.util.Consumer<Configuration>
        val finish = {
            if (!done) {
                done = true; exiting = false
                act.removeOnConfigurationChangedListener(listener)
                // 等转完后的那一帧画好再关，避免竖屏的第一帧还是旧布局。
                act.window?.decorView?.post { then() }
            }
        }
        listener = androidx.core.util.Consumer { config -> if (config.orientation == Configuration.ORIENTATION_PORTRAIT) finish() }
        act.addOnConfigurationChangedListener(listener)
        act.window?.decorView?.postDelayed({ finish() }, 600L)
    }
    fun set(fullScreen: Boolean) {
        activity?.requestedOrientation = if (fullScreen) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
    }
    fun toggle() = set(!landscape)
}

/**
 * 插件播放页的画面区：竖屏 16:9 置顶（下面放 [below]），横屏铺满。点画面显示 / 隐藏控件（淡入淡出，可打断），
 * 播放中 4 秒后自动收起。控件：COUI 返回按钮、标题、播放 / 暂停、全屏切换，[bottomBar] 放进度条或频道切换。
 */
@Composable
internal fun PluginPlayerFrame(
    title: String,
    subtitle: String,
    player: ExoPlayer,
    playback: PluginPlaybackState,
    fullScreen: FullScreenController,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    centerOverlay: @Composable BoxScope.() -> Unit = {},
    gestures: Modifier = Modifier,
    topActions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable ColumnScope.() -> Unit = {},
    hidden: @Composable () -> Unit = {},
    below: @Composable ColumnScope.() -> Unit = {},
    /** d9：只横屏（动漫 / 影视）：始终铺满、返回键直接离开、不显示全屏切换；[panel] 是右侧滑出的选集面板。 */
    landscapeOnly: Boolean = false,
    panelVisible: Boolean = false,
    onDismissPanel: () -> Unit = {},
    panel: @Composable ColumnScope.() -> Unit = {},
    /** d10：解析 / 换集中（只横屏模式用：统一的 COUI 转圈，不再叠播放三角）。 */
    loading: Boolean = false,
    loadingText: String? = null,
    /** d19：顶部轻提示（如「已自动切换至线路3」），为空时淡出。 */
    hint: String? = null,
    /** 播放器重做包：底栏「选集」打开右侧面板（同 topActions 里的选集钮）。 */
    onOpenPanel: () -> Unit = {},
    /** 播放器重做包：底栏「下一集」；null = 没有下一集（不显示按钮）。 */
    onNext: (() -> Unit)? = null,
    /** 播放器重做包：顶栏「线路切换」的线路列表与当前线路（>1 条时才显示切换钮）。 */
    roads: List<String> = emptyList(),
    selectedRoad: Int = 0,
    onSelectRoad: (Int) -> Unit = {},
    /** 播放器重做包：脚本 / 界面共享的倍速状态（长按 2× 不改写保存的默认倍速）。 */
    speedState: PluginSpeedState? = null,
    /** 播放器重做包：左亮度 / 右音量 / 横滑进度的用户手势设置（原样取红果播放器的同一份设置）。 */
    gestureSettings: com.hongguo.android.PlayerGestureSettings = com.hongguo.android.PlayerGestureSettings(),
    /** 第 4 波：底部无边框选集剧照带的集名 / 当前集 / 选集回调（取代旧右侧抽屉）。 */
    episodes: List<String> = emptyList(),
    currentEpisode: Int? = null,
    onSelectEpisode: (Int) -> Unit = {},
    episodeImage: (Int) -> String? = { null },
    /** 播放器 Phase 2：画中画（PiP）入口。 */
    pipSupported: Boolean = false,
    onEnterPiP: (() -> Unit)? = null,
    /** 第 3 波：每部作品记住的画面比例状态。 */
    aspectState: PluginAspectState? = null,
    /** 第 3 波：外挂字幕样式 / 当前文件 / 选择与清除入口。 */
    subtitleStyle: PluginSubtitleStyle = PluginSubtitleStyle(),
    subtitleLabel: String? = null,
    onPickSubtitle: (() -> Unit)? = null,
    onClearSubtitle: (() -> Unit)? = null,
    /** 第 3 波：睡眠定时状态。 */
    sleepState: PluginSleepTimerState? = null,
    /** 第 3 波：自动连播前的 5 秒倒计时（null = 不显示）。 */
    nextCountdown: Int? = null,
    onCancelAutoNext: () -> Unit = {},
    onNextNow: (() -> Unit)? = null,
) {
    if (landscapeOnly) {
        // d10：退出时先把屏幕转回竖屏、转好了再关页面，详情页不会以横屏布局闪一帧。
        val exit = { fullScreen.exitToPortraitThen(onBack) }
        PluginLandscapePlayer(title, subtitle, player, playback, onBack = exit, loading = loading, loadingText = loadingText, hint = hint,
            modifier = modifier, centerOverlay = centerOverlay, hidden = hidden,
            panelVisible = panelVisible, onDismissPanel = onDismissPanel,
            onOpenPanel = onOpenPanel, onNext = onNext, roads = roads, selectedRoad = selectedRoad, onSelectRoad = onSelectRoad,
            speedState = speedState, gestureSettings = gestureSettings,
            episodes = episodes, currentEpisode = currentEpisode, onSelectEpisode = onSelectEpisode, episodeImage = episodeImage,
            pipSupported = pipSupported, onEnterPiP = onEnterPiP,
            aspectState = aspectState, subtitleStyle = subtitleStyle, subtitleLabel = subtitleLabel,
            onPickSubtitle = onPickSubtitle, onClearSubtitle = onClearSubtitle,
            sleepState = sleepState, nextCountdown = nextCountdown,
            onCancelAutoNext = onCancelAutoNext, onNextNow = onNextNow)
        return
    }
    val landscape = fullScreen.landscape || landscapeOnly
    var controlsVisible by remember { mutableStateOf(true) }
    var lastTouch by remember { mutableLongStateOf(0L) }
    LaunchedEffect(controlsVisible, playback.playing, lastTouch) {
        if (controlsVisible && playback.playing) {
            delay(4_000)
            controlsVisible = false
        }
    }
    val white = Color.White
    val videoBox: @Composable (Modifier) -> Unit = { boxModifier ->
        Box(boxModifier.background(Color.Black)
            .pointerInput(Unit) { detectTapGestures(onTap = { controlsVisible = !controlsVisible; lastTouch = System.nanoTime() }) }
            .then(gestures)) {
            PluginVideoSurface(player, Modifier.fillMaxSize())
            hidden()
            centerOverlay()
            AnimatedVisibility(visible = controlsVisible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .28f))) {
                    Row(
                        Modifier.fillMaxWidth().align(Alignment.TopStart)
                            .then(if (landscape) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier)
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CouiBackButton(onClick = { if (landscape && !landscapeOnly) fullScreen.set(false) else onBack() }, tint = white, material = false)
                        Column(Modifier.weight(1f).padding(start = 4.dp)) {
                            Text(title, color = white, style = COUITheme.textStyles.bodyL, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (subtitle.isNotEmpty()) Text(subtitle, color = white.copy(alpha = .75f), style = COUITheme.textStyles.bodyXS,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        topActions()
                    }
                    IconButton(
                        onClick = { if (player.isPlaying) player.pause() else player.play(); lastTouch = System.nanoTime() },
                        modifier = Modifier.align(Alignment.Center),
                        material = false,
                    ) {
                        Icon(if (playback.playing) COUIIcons.Pause else COUIIcons.Play, if (playback.playing) "暂停" else "播放",
                            tint = white, modifier = Modifier.size(36.dp))
                    }
                    Column(
                        Modifier.fillMaxWidth().align(Alignment.BottomStart)
                            .then(if (landscape) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { bottomBar() }
                            if (!landscapeOnly) IconButton(onClick = { fullScreen.toggle() }, material = false) {
                                Icon(COUIIcons.RotateLeft, if (landscape) "退出全屏" else "全屏", tint = white)
                            }
                        }
                    }
                }
            }
        }
    }
    if (landscapeOnly) {
        Box(modifier.fillMaxSize().background(Color.Black)) {
            videoBox(Modifier.fillMaxSize())
            // 选集面板：右侧滑入的 COUI 卡片底色面板，点面板外收起。
            AnimatedVisibility(visible = panelVisible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .35f))
                    .pointerInput(Unit) { detectTapGestures(onTap = { onDismissPanel() }) })
            }
            AnimatedVisibility(
                visible = panelVisible,
                enter = androidx.compose.animation.slideInHorizontally(com.hongguo.android.ui.AppMotion.offsetSpring()) { it } + fadeIn(),
                exit = androidx.compose.animation.slideOutHorizontally(com.hongguo.android.ui.AppMotion.offsetSpring()) { it } + fadeOut(),
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                Column(
                    Modifier.fillMaxHeight().width(340.dp).background(COUITheme.colorScheme.backgroundWithCard)
                        .windowInsetsPadding(WindowInsets.displayCutout).padding(vertical = 12.dp)
                        .pointerInput(Unit) { detectTapGestures { } },
                ) { panel() }
            }
        }
        androidx.activity.compose.BackHandler(enabled = panelVisible) { onDismissPanel() }
    } else if (landscape) {
        videoBox(modifier.fillMaxSize())
    } else {
        Column(modifier.fillMaxSize().background(COUITheme.colorScheme.backgroundWithCard)) {
            Spacer(Modifier.fillMaxWidth().background(Color.Black).windowInsetsPadding(WindowInsets.statusBars))
            videoBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            below()
        }
    }
}

/** 画面中央的状态文字（加载中 / 失败），失败时带操作。 */
@Composable
internal fun BoxScope.PlayerCenterMessage(text: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Column(modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text, color = Color.White, style = COUITheme.textStyles.bodyM)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
    }
}

/** 播放器重做包：只订阅「横屏手势设置」这一项（模型状态里其他字段变化不带着播放页重组）。 */
@Composable
internal fun rememberPluginGestureSettings(model: com.hongguo.android.HongguoViewModel): com.hongguo.android.PlayerGestureSettings {
    val flow = remember(model) { model.state.map { it.playerGestures }.distinctUntilChanged() }
    return flow.collectAsStateWithLifecycle(initialValue = model.state.value.playerGestures).value
}

/** 播放器重做包：只订阅「下一集预加载」开关（设置 → 播放 → 连播与预加载；关闭可节省流量）。第 3 波：省流量模式也跳过预加载。 */
@Composable
internal fun rememberPluginPreloadNext(model: com.hongguo.android.HongguoViewModel): Boolean {
    val flow = remember(model) { model.state.map { it.preloadNext }.distinctUntilChanged() }
    val enabled = flow.collectAsStateWithLifecycle(initialValue = model.state.value.preloadNext).value
    return enabled && !com.hongguo.android.DiemuPrefs.dataSaver
}

/** 第 3 波：只订阅「自动连播下一集」开关（插件播放器同样遵守，倒计时前判断）。 */
@Composable
internal fun rememberPluginAutoPlayNext(model: com.hongguo.android.HongguoViewModel): Boolean {
    val flow = remember(model) { model.state.map { it.autoPlayNext }.distinctUntilChanged() }
    return flow.collectAsStateWithLifecycle(initialValue = model.state.value.autoPlayNext).value
}

/** 第 3 波：只订阅「后台播放」开关（默认关；开启后插件播放器也接 MediaSession / 通知栏）。 */
@Composable
internal fun rememberPluginBackgroundPlayback(model: com.hongguo.android.HongguoViewModel): Boolean {
    val flow = remember(model) { model.state.map { it.backgroundPlayback }.distinctUntilChanged() }
    return flow.collectAsStateWithLifecycle(initialValue = model.state.value.backgroundPlayback).value
}

/** 播放器 Phase 2：只订阅「自动进入画中画」相关开关（自动画中画开且后台播放关），其他状态变化不带着播放页重组。 */
@Composable
internal fun rememberPluginAutoPip(model: com.hongguo.android.HongguoViewModel): Boolean {
    val pick = { s: com.hongguo.android.HongguoUiState -> s.autoPictureInPicture && !s.backgroundPlayback }
    val flow = remember(model) { model.state.map(pick).distinctUntilChanged() }
    return flow.collectAsStateWithLifecycle(initialValue = pick(model.state.value)).value
}
