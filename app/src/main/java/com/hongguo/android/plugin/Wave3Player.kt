// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import android.content.Context
import android.net.TrafficStats
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import android.util.TypedValue
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.hongguo.android.BackgroundPlaybackBridge
import com.hongguo.android.BackgroundPlaybackService
import kotlinx.coroutines.delay

/**
 * 第 3 波 · 插件播放器（影视 / 动漫）进阶能力，规则纯逻辑放这里便于单测：
 *  - 每部作品记住画面比例（适应 / 铺满 / 拉伸）；
 *  - 睡眠定时（关闭 / 15 / 30 / 45 / 60 分钟 / 播完本集）；
 *  - 自动连播前 5 秒倒计时；
 *  - 外挂字幕（.srt / .vtt / .ass）与字幕样式（字号 / 描边 / 底色）；
 *  - 夜间音量（温和降低输出音量，默认关）；
 *  - 后台 / 锁屏音频（复用 BackgroundPlaybackService 的 MediaSession 与通知栏控制，默认关）。
 */

/** 每部作品记住的画面比例（Media3 PlayerView resizeMode）。 */
internal enum class PluginAspectMode(val key: String, val label: String, val resizeMode: Int) {
    FIT("fit", "适应", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    ZOOM("zoom", "铺满", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    STRETCH("stretch", "拉伸", AspectRatioFrameLayout.RESIZE_MODE_FILL);

    companion object {
        val Default = FIT
        fun fromKey(key: String?): PluginAspectMode = entries.firstOrNull { it.key == key } ?: Default
    }
}

/** 画面比例状态：菜单里切了就记住本剧，进入该剧自动还原。 */
@Stable
internal class PluginAspectState(
    initial: PluginAspectMode = PluginAspectMode.Default,
    private val persist: (PluginAspectMode) -> Unit = {},
) {
    var mode by mutableStateOf(initial)
        private set

    fun choose(next: PluginAspectMode) {
        if (next == mode) return
        mode = next
        persist(next)
    }
}

/** 睡眠定时规则（纯函数）。 */
internal object PluginSleepTimer {
    const val Off = 0
    const val EndOfEpisode = -1
    val Options: List<Int> = listOf(Off, 15, 30, 45, 60, EndOfEpisode)

    fun normalize(option: Int): Int = if (option in Options) option else Off

    fun label(option: Int): String = when (val o = normalize(option)) {
        Off -> "关闭"
        EndOfEpisode -> "播完本集"
        else -> "$o 分钟"
    }

    fun remainingSeconds(deadlineElapsedMs: Long, nowElapsedMs: Long): Int =
        ((deadlineElapsedMs - nowElapsedMs + 999L) / 1000L).coerceAtLeast(0L).toInt()

    fun formatRemaining(seconds: Int): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = s % 3600 / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }
}

/** 睡眠定时状态：到点暂停，并交给调用方提示。 */
@Stable
internal class PluginSleepTimerState {
    var option by mutableIntStateOf(PluginSleepTimer.Off)
        private set
    var deadlineElapsedMs by mutableLongStateOf(0L)
        private set
    var remainingSeconds by mutableIntStateOf(0)
        private set

    val isActive: Boolean get() = option != PluginSleepTimer.Off
    /** 「播完本集」：本集播完后不自动连播，直接暂停。 */
    val blocksAutoAdvance: Boolean get() = option == PluginSleepTimer.EndOfEpisode
    val badgeText: String?
        get() = when {
            option == PluginSleepTimer.EndOfEpisode -> "本集结束"
            option > 0 -> PluginSleepTimer.formatRemaining(remainingSeconds)
            else -> null
        }

    fun select(choice: Int, nowElapsedMs: Long = SystemClock.elapsedRealtime()) {
        val next = PluginSleepTimer.normalize(choice)
        option = next
        if (next > 0) {
            deadlineElapsedMs = nowElapsedMs + next * 60_000L
            remainingSeconds = next * 60
        } else {
            deadlineElapsedMs = 0L
            remainingSeconds = 0
        }
    }

    fun tick(left: Int) { remainingSeconds = left.coerceAtLeast(0) }

    fun clear() {
        option = PluginSleepTimer.Off
        deadlineElapsedMs = 0L
        remainingSeconds = 0
    }
}

/** 定时倒计时：到点暂停并提示。 */
@Composable
internal fun rememberPluginSleepTimer(player: ExoPlayer, onNotice: (String) -> Unit): PluginSleepTimerState {
    val state = remember { PluginSleepTimerState() }
    val notice by rememberUpdatedState(onNotice)
    LaunchedEffect(state.option, state.deadlineElapsedMs) {
        if (state.option <= 0) return@LaunchedEffect
        while (state.option > 0) {
            val left = PluginSleepTimer.remainingSeconds(state.deadlineElapsedMs, SystemClock.elapsedRealtime())
            state.tick(left)
            if (left <= 0) {
                player.pause()
                state.clear()
                notice("定时结束，已暂停")
                break
            }
            delay(500)
        }
    }
    return state
}

/** 自动连播 + 片尾 5 秒倒计时规则（纯函数）。 */
internal object PluginAutoNext {
    const val Seconds = 5

    fun shouldCountdown(
        ended: Boolean,
        hasNext: Boolean,
        autoPlayNext: Boolean,
        cancelled: Boolean,
        sleepBlocksAutoAdvance: Boolean,
    ): Boolean = ended && hasNext && autoPlayNext && !cancelled && !sleepBlocksAutoAdvance

    fun label(seconds: Int): String = "${seconds.coerceAtLeast(0)} 秒后播放下一集"
}

/** 外挂字幕文件格式。 */
internal enum class PluginSubtitleFormat(val mimeType: String, val label: String) {
    SRT(MimeTypes.APPLICATION_SUBRIP, "SRT"),
    VTT(MimeTypes.TEXT_VTT, "VTT"),
    ASS(MimeTypes.TEXT_SSA, "ASS");

    companion object {
        fun fromFileName(name: String): PluginSubtitleFormat? = when (name.substringAfterLast('.', "").lowercase()) {
            "srt" -> SRT
            "vtt" -> VTT
            "ass", "ssa" -> ASS
            else -> null
        }
    }
}

internal object PluginSubtitles {
    /** 从 SAF 的 uri 读文件名（拿不到时退回路径最后一段）。 */
    fun displayName(context: Context, uri: Uri): String {
        val queried = runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return queried?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "subtitle"
    }

    /** 持久化 SAF 读权限（重启后仍能加载这本字幕）。 */
    fun takePermission(context: Context, uri: Uri) {
        runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }
}

/** 当前起播用到的地址与请求头（选 / 清字幕时按当前进度重开这条媒体）。 */
internal data class PluginCurrentMedia(
    val url: String,
    val userAgent: String,
    val referer: String,
    val headers: Map<String, String> = emptyMap(),
)

internal data class PluginSubtitle(val uri: String, val format: PluginSubtitleFormat, val name: String) {
    fun toConfiguration(): MediaItem.SubtitleConfiguration = MediaItem.SubtitleConfiguration.Builder(Uri.parse(uri))
        .setMimeType(format.mimeType)
        .setLanguage("zh")
        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
        .setLabel(name.take(40))
        .build()
}

/** 字幕样式：字号小 / 标准 / 大，描边开 / 关，底色无 / 半透明 / 黑。 */
internal enum class PluginSubtitleSize(val key: String, val label: String, val scale: Float) {
    SMALL("small", "小", 0.82f), STANDARD("standard", "标准", 1f), LARGE("large", "大", 1.24f);

    companion object { fun fromKey(key: String?): PluginSubtitleSize = entries.firstOrNull { it.key == key } ?: STANDARD }
}

internal enum class PluginSubtitleBackground(val key: String, val label: String) {
    NONE("none", "无"), SOFT("soft", "半透明"), BLACK("black", "黑色");

    companion object { fun fromKey(key: String?): PluginSubtitleBackground = entries.firstOrNull { it.key == key } ?: SOFT }
}

internal data class PluginSubtitleStyle(
    val size: PluginSubtitleSize = PluginSubtitleSize.STANDARD,
    val outline: Boolean = true,
    val background: PluginSubtitleBackground = PluginSubtitleBackground.SOFT,
) {
    /** 字号换算成 sp（基准 18sp，随大字号系统适当放大）。 */
    fun fontSizeSp(baseSp: Float = 18f): Float = baseSp * size.scale

    fun captionStyle(): CaptionStyleCompat {
        val bg = when (background) {
            PluginSubtitleBackground.NONE -> android.graphics.Color.TRANSPARENT
            PluginSubtitleBackground.SOFT -> android.graphics.Color.argb(0x99, 0, 0, 0)
            PluginSubtitleBackground.BLACK -> android.graphics.Color.BLACK
        }
        return CaptionStyleCompat(
            android.graphics.Color.WHITE,
            bg,
            android.graphics.Color.TRANSPARENT,
            if (outline) CaptionStyleCompat.EDGE_TYPE_OUTLINE else CaptionStyleCompat.EDGE_TYPE_NONE,
            android.graphics.Color.BLACK,
            null,
        )
    }
}

/** 字幕加载 / 样式应用到 PlayerView。 */
@OptIn(UnstableApi::class)
internal fun PlayerView.applySubtitleStyle(style: PluginSubtitleStyle) {
    subtitleView?.let { view ->
        view.setStyle(style.captionStyle())
        view.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, style.fontSizeSp())
        view.setApplyEmbeddedStyles(false)
        view.setApplyEmbeddedFontSizes(false)
        view.setFractionalTextSize(0.12f * style.size.scale)
    }
}

/** 去掉旧字幕配置、按当前外挂字幕重建 MediaItem（保留原地址）。 */
internal fun MediaItem.withSubtitles(subtitles: List<PluginSubtitle>): MediaItem = buildUpon()
    .setSubtitleConfigurations(subtitles.map { it.toConfiguration() })
    .build()

/** 夜间音量：开启时把输出音量温和降到约 82%，限制尖峰；关闭时原样 100%。 */
internal object PluginNightVolume {
    const val Gain = 0.82f
    fun effectiveVolume(enabled: Boolean): Float = if (enabled) Gain else 1f
}

/** 第 3 波（Capy 真机右下角实时网速）：按 UID 的接收字节差每 1 秒算一次 KB/s（设备不支持时返回 0）。 */
@Composable
internal fun rememberNetworkSpeedKbps(active: Boolean): Long {
    var kbps by remember { mutableLongStateOf(0L) }
    LaunchedEffect(active) {
        if (!active) { kbps = 0L; return@LaunchedEffect }
        var lastBytes = runCatching { TrafficStats.getUidRxBytes(Process.myUid()) }.getOrDefault(-1L)
        var lastAt = SystemClock.elapsedRealtime()
        while (true) {
            delay(1_000)
            val bytes = runCatching { TrafficStats.getUidRxBytes(Process.myUid()) }.getOrDefault(-1L)
            val now = SystemClock.elapsedRealtime()
            if (lastBytes >= 0L && bytes >= lastBytes) {
                val dt = (now - lastAt).coerceAtLeast(1L)
                kbps = ((bytes - lastBytes) * 1_000L / dt) / 1024L
            }
            lastBytes = bytes; lastAt = now
        }
    }
    return kbps
}

/** 后台 / 锁屏音频：复用短剧同一套 MediaSession + 通知栏控制（默认关）。 */
@Composable
internal fun PluginBackgroundAudioEffect(
    enabled: Boolean,
    title: String,
    subtitle: String,
    playing: Boolean,
    hasPrev: Boolean,
    hasNext: Boolean,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onStop: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val currentToggle by rememberUpdatedState(onTogglePlay)
    val currentPrev by rememberUpdatedState(onPrev)
    val currentNext by rememberUpdatedState(onNext)
    val currentStop by rememberUpdatedState(onStop)
    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose { }
        val listener = object : BackgroundPlaybackBridge.Listener {
            override fun onTogglePlay() = currentToggle()
            override fun onNextEpisode() = currentNext()
            override fun onPreviousEpisode() = currentPrev()
            override fun onStopBackground() = currentStop()
        }
        BackgroundPlaybackBridge.attach(listener)
        onDispose {
            BackgroundPlaybackBridge.attach(null)
            BackgroundPlaybackService.stop()
        }
    }
    LaunchedEffect(enabled, title, subtitle, playing, hasPrev, hasNext) {
        if (!enabled) return@LaunchedEffect
        BackgroundPlaybackService.sync(context, title, subtitle, playing, hasPrev, hasNext, canStart = true)
    }
}
