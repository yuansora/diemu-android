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

/** 插件播放器：沿用红果的 ExoPlayer 构建（createVideoPlayer：解码器回退、音频属性、耳机拔出暂停）。 */
internal fun createPluginPlayer(context: Context): ExoPlayer = createVideoPlayer(context, DefaultLoadControl())

/** 按地址起播；带规则 / M3U 的 UA 与 Referer，HLS 显式标 m3u8（Media3 HLS 模块）。 */
@OptIn(UnstableApi::class)
internal fun ExoPlayer.playUrl(context: Context, url: String, userAgent: String, referer: String, startMs: Long = 0L) {
    val http = DefaultHttpDataSource.Factory()
        .setUserAgent(userAgent.ifBlank { KazumiRuleEngine.DEFAULT_USER_AGENT })
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(20_000)
        .setDefaultRequestProperties(if (referer.isNotBlank()) mapOf("Referer" to referer) else emptyMap())
    val item = MediaItem.Builder().setUri(url).apply {
        val path = url.substringBefore('?').lowercase()
        if (path.endsWith(".m3u8") || path.endsWith(".m3u") || path.contains(".m3u8/")) setMimeType(MimeTypes.APPLICATION_M3U8)
    }.build()
    setMediaSource(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)).createMediaSource(item), startMs)
    prepare()
    playWhenReady = true
}

/** 只有视频画面的 PlayerView（控件全是 COUI，在 Compose 里画），同红果 VideoSurface 的接法。 */
@OptIn(UnstableApi::class)
@Composable
internal fun PluginVideoSurface(player: ExoPlayer?, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                setKeepContentOnPlayerReset(true)
                keepScreenOn = true
                this.player = player
            }
        },
        update = { view -> if (view.player !== player) view.player = player },
        onRelease = { it.player = null },
        modifier = modifier,
    )
}

/** 播放器的播放状态（逐帧不读，只在事件里更新）。 */
internal class PluginPlaybackState {
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var ended by mutableStateOf(false)
}

@Composable
internal fun rememberPluginPlayer(): Pair<ExoPlayer, PluginPlaybackState> {
    val context = LocalContext.current
    val player = remember { createPluginPlayer(context) }
    val state = remember { PluginPlaybackState() }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { state.playing = isPlaying }
            override fun onPlaybackStateChanged(playbackState: Int) {
                state.buffering = playbackState == Player.STATE_BUFFERING
                state.ended = playbackState == Player.STATE_ENDED
                if (playbackState == Player.STATE_READY) state.error = null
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
        onDispose {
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
) {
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

