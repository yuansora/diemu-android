// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hongguo.android.LandscapeVerticalGesture
import com.hongguo.android.PlaybackSpeeds
import com.hongguo.android.PlayerGestureSettings
import com.hongguo.android.ThemePreferences
import kotlin.math.roundToInt

/*
 * 播放器重做包（Phase 1）· 不依赖 Compose 界面的几条规则，单独放这里方便单测：
 *  - 倍速：保存的默认倍速只由倍速菜单改；长按画面是临时 2.0× 快进，松手立刻回到保存的倍速，绝不写回默认值；
 *  - 锁定：锁屏 / 面板打开时屏蔽拖动、双击、长按和亮度 / 音量手势；
 *  - 播中失败自动换线的续播位置：严格 (当前位置 − 3 秒)，不小于 0。
 */

/** 长按画面的临时快进倍速（不是用户保存的默认倍速）。 */
internal const val PluginHoldSpeed = 2.0f

/** 实际生效的倍速：长按期间临时 2.0×，松手回到保存的默认倍速。纯函数。 */
internal fun pluginEffectiveSpeed(savedSpeed: Float, holding: Boolean): Float = if (holding) PluginHoldSpeed else savedSpeed

/** 保存的默认倍速做一次合法性归一（倍速菜单的档位之外一律当 1×）。 */
internal fun normalizePluginSavedSpeed(speed: Float): Float = if (speed in PlaybackSpeeds) speed else 1f

/**
 * 插件播放器的倍速状态。只有 [choose]（用户在倍速菜单里选）才会改 [saved] 并写盘；
 * [hold] 是长按快进，只影响 [effective]，松手后 [effective] 自动回到 [saved]。
 */
@Stable
internal class PluginSpeedState(
    saved: Float = 1f,
    private val persist: (Float) -> Unit = {},
) {
    var saved by mutableStateOf(normalizePluginSavedSpeed(saved))
        private set
    var holding by mutableStateOf(false)
        private set
    /** 播放器当前应设的倍速。 */
    val effective: Float get() = pluginEffectiveSpeed(saved, holding)

    fun hold(active: Boolean) { holding = active }

    /** 倍速菜单选择默认倍速；不在档位表里的值忽略。返回是否接受。 */
    fun choose(speed: Float): Boolean {
        if (speed !in PlaybackSpeeds) return false
        saved = speed
        persist(speed)
        return true
    }
}

/**
 * 第 4 波（Capy 精修）：跳过片头片尾三态模式。
 *  - OFF：关闭；
 *  - BUTTON：片头内显示「跳过片头」按钮 / 片尾前显示「跳过片尾」按钮（用户点了才跳）；
 *  - AUTO：片头内自动跳到片头结束 / 片尾自动切下一集。
 */
internal enum class PlaybackSkipMode(val key: String, val label: String) {
    OFF("off", "关闭"),
    BUTTON("button", "跳过按钮"),
    AUTO("auto", "自动跳过");
    companion object {
        fun fromKey(key: String?): PlaybackSkipMode = entries.firstOrNull { it.key == key?.trim()?.lowercase() } ?: OFF
    }
}

/**
 * 第 4 波：播放器毛玻璃浮窗（选集 / 切线 / 比例 / 倍速 / 跳过 / 字幕 / 设置）互斥状态。纯逻辑。
 * 同一时刻最多一个浮窗打开；再次点同一个 = 收起；点视频空白处 = 全部收起。
 */
internal enum class PluginPlayerPanel { NONE, EPISODES, ROADS, ASPECT, SPEED, SKIP, SUBTITLE, SLEEP, GEAR }

internal fun pluginPanelExclusive(current: PluginPlayerPanel, requested: PluginPlayerPanel): PluginPlayerPanel =
    if (requested == PluginPlayerPanel.NONE || requested == current) PluginPlayerPanel.NONE else requested

/** 当前是否有任何浮窗（含选集条）打开。 */
internal fun pluginPanelAnyOpen(panel: PluginPlayerPanel, episodesVisible: Boolean): Boolean =
    episodesVisible || panel != PluginPlayerPanel.NONE

/**
 * 播放器 Phase 2 / 第 4 波：片头 / 片尾跳过规则的纯函数（方便单测）。
 *  - 三态模式 OFF / BUTTON / AUTO；
 *  - 任意精确秒数（0..MaxSeconds，不再局限于 60/85/90/120 固定档）；
 *  - 严格状态机：未出首帧 / 缓冲中 / 总时长未知 / 视频过短 / 模式为 OFF 一律隐藏且禁用；
 *    仅在 0 < pos < introEndSec 显示，过了立刻消失；切集由调用方重置 triggered。
 */
internal object PlaybackSkipPolicy {
    /** 设置快捷档（秒）：关闭 / 60 / 85 / 90 / 120（全局设置页的快捷档位；精确秒数用 [normalizeExact]）。 */
    val Options: List<Int> = listOf(0, 60, 85, 90, 120)

    /** 第 4 波：常用快捷填充（仅作为快捷按钮，任意秒数都支持）。 */
    val Presets: List<Int> = listOf(85, 90)
    val OutroPresets: List<Int> = listOf(60, 90)
    const val MaxSeconds: Int = 1800

    /** 旧档位归一（全局设置页的快捷档位；非法值回落关闭，保持旧设置界面语义）。 */
    fun normalize(seconds: Int): Int = if (seconds in Options) seconds else 0

    /** 第 4 波：任意精确秒数归一（0..MaxSeconds，负数按 0）。 */
    fun normalizeExact(seconds: Int): Int = seconds.coerceIn(0, MaxSeconds)

    /** 旧设置界面的快捷档位标签（「关闭」/「85 秒」）。 */
    fun label(seconds: Int): String { val s = normalize(seconds); return if (s <= 0) "关闭" else "$s 秒" }

    /** 第 4 波：mm:ss 精确标签（0 = 未设置）。 */
    fun clockLabel(seconds: Int): String {
        val s = normalizeExact(seconds)
        return if (s <= 0) "未设置" else "%02d:%02d".format(s / 60, s % 60)
    }

    /** 按快捷档位循环到下一个值（旧调用方兼容）。 */
    fun next(seconds: Int): Int { val s = normalize(seconds); return Options[(Options.indexOf(s) + 1) % Options.size] }

    /** 解析手输 mm:ss / h:mm:ss / 纯秒数；非法或越界返回 null。纯函数。 */
    fun parseClock(text: String): Int? {
        val raw = text.trim().replace('：', ':').replace("。", ".").replace("，", ",")
        if (raw.isEmpty()) return null
        if (raw.all { it.isDigit() }) return raw.toIntOrNull()?.takeIf { it in 0..MaxSeconds }
        val parts = raw.split(':')
        if (parts.size !in 2..3) return null
        if (parts.any { it.isEmpty() || !it.all(Char::isDigit) }) return null
        val nums = parts.mapNotNull { it.toIntOrNull() } ?: return null
        val total = when (nums.size) {
            2 -> nums[0] * 60 + nums[1]
            else -> nums[0] * 3600 + nums[1] * 60 + nums[2]
        }
        return total.takeIf { it in 0..MaxSeconds }
    }

    /** −1s / +1s 微调（0..MaxSeconds）。 */
    fun step(seconds: Int, deltaSeconds: Int): Int = normalizeExact(seconds + deltaSeconds)

    /** 标记片头：按当前播放位置取精确秒数（四舍五入；未出画面 / 位置 0 返回 0 = 不可打点）。 */
    fun markIntro(positionMs: Long): Int {
        if (positionMs <= 0L) return 0
        return ((positionMs / 1000.0).roundToInt()).coerceIn(1, MaxSeconds)
    }

    /** 标记片尾：按剩余时长取精确秒数（当前播放位置到结尾；时长未知或剩余 <= 0 返回 0）。 */
    fun markOutro(positionMs: Long, durationMs: Long): Int {
        if (positionMs <= 0L || durationMs <= positionMs) return 0
        return ((durationMs - positionMs) / 1000.0).roundToInt().coerceIn(1, MaxSeconds)
    }

    fun introTargetMs(seconds: Int): Long = normalizeExact(seconds).toLong() * 1000L

    /** 旧逻辑：片头跳过按钮是否可显示（保持旧测试语义）。 */
    fun canSkipIntro(positionMs: Long, durationMs: Long, introSeconds: Int): Boolean {
        val target = introTargetMs(introSeconds)
        if (target <= 0L || positionMs < 0L) return false
        if (positionMs >= target - 1_000L) return false
        if (durationMs > 0L && target >= durationMs - 3_000L) return false
        return true
    }

    /** 第 4 波严格状态机：未出首帧 / 缓冲中 / 加载中 / 未在播放 / 总时长未知 / 视频过短 / 位置 0 一律不允许跳过片头。 */
    fun canSkipIntroStrict(hasFirstFrame: Boolean, positionMs: Long, durationMs: Long, introSeconds: Int,
                           playing: Boolean, loading: Boolean, buffering: Boolean): Boolean {
        if (!hasFirstFrame || !playing || loading || buffering) return false
        if (positionMs <= 0L || durationMs <= 0L) return false
        val target = introTargetMs(introSeconds)
        if (target <= 0L) return false
        if (target >= durationMs - 5_000L) return false
        return positionMs < target
    }

    /** 第 4 波：跳过片头按钮是否显示（BUTTON 模式 + 严格状态机 + 本集未触发过）。 */
    fun showSkipIntroButton(
        mode: PlaybackSkipMode,
        hasFirstFrame: Boolean,
        positionMs: Long,
        durationMs: Long,
        introSeconds: Int,
        playing: Boolean,
        loading: Boolean,
        buffering: Boolean,
        triggeredThisEpisode: Boolean = false,
    ): Boolean = mode == PlaybackSkipMode.BUTTON && !triggeredThisEpisode &&
        canSkipIntroStrict(hasFirstFrame, positionMs, durationMs, introSeconds, playing, loading, buffering)

    /** 第 3 波兼容签名（旧单测）：无首帧标记时以 position > 0 视为已出画。 */
    fun showSkipIntroButton(
        positionMs: Long,
        durationMs: Long,
        introSeconds: Int,
        playing: Boolean,
        loading: Boolean,
        buffering: Boolean,
    ): Boolean = playing && !loading && !buffering && durationMs > 0L && canSkipIntro(positionMs, durationMs, introSeconds)

    /** 第 4 波：AUTO 模式下片头内自动跳到片头结束。 */
    fun shouldAutoSkipIntro(
        mode: PlaybackSkipMode,
        hasFirstFrame: Boolean,
        positionMs: Long,
        durationMs: Long,
        introSeconds: Int,
        playing: Boolean,
        loading: Boolean,
        buffering: Boolean,
        triggeredThisEpisode: Boolean = false,
    ): Boolean = mode == PlaybackSkipMode.AUTO && !triggeredThisEpisode &&
        canSkipIntroStrict(hasFirstFrame, positionMs, durationMs, introSeconds, playing, loading, buffering)

    /** 片尾自动切下一集：有下一集、片尾已设置、进度到达（时长 − 片尾秒数），且视频不短于片尾 + 5 秒。 */
    fun shouldAutoNextAtOutro(positionMs: Long, durationMs: Long, outroSeconds: Int, hasNext: Boolean): Boolean {
        val outroMs = normalizeExact(outroSeconds).toLong() * 1000L
        if (!hasNext || outroMs <= 0L || durationMs <= 0L || positionMs <= 0L) return false
        if (durationMs <= outroMs + 5_000L) return false
        return positionMs >= durationMs - outroMs
    }

    /** 第 4 波严格状态机（片尾）：AUTO 模式 + 已出首帧 + 播放中不缓冲 + 本集未触发。 */
    fun shouldAutoNextAtOutroStrict(
        mode: PlaybackSkipMode,
        hasFirstFrame: Boolean,
        positionMs: Long,
        durationMs: Long,
        outroSeconds: Int,
        hasNext: Boolean,
        playing: Boolean,
        loading: Boolean,
        buffering: Boolean,
        triggeredThisEpisode: Boolean = false,
    ): Boolean {
        if (mode != PlaybackSkipMode.AUTO || triggeredThisEpisode) return false
        if (!hasFirstFrame || !playing || loading || buffering) return false
        return shouldAutoNextAtOutro(positionMs, durationMs, outroSeconds, hasNext)
    }

    /** 第 4 波：片尾「跳过片尾」按钮（BUTTON 模式 + 严格状态机）。 */
    fun showSkipOutroButton(
        mode: PlaybackSkipMode,
        hasFirstFrame: Boolean,
        positionMs: Long,
        durationMs: Long,
        outroSeconds: Int,
        hasNext: Boolean,
        playing: Boolean,
        loading: Boolean,
        buffering: Boolean,
        triggeredThisEpisode: Boolean = false,
    ): Boolean {
        if (mode != PlaybackSkipMode.BUTTON || triggeredThisEpisode) return false
        if (!hasFirstFrame || !playing || loading || buffering) return false
        return shouldAutoNextAtOutro(positionMs, durationMs, outroSeconds, hasNext)
    }

    /** 全局默认与单剧覆盖的合并：单剧设过（override >= 0）用单剧，否则用全局默认。任意精确秒数。 */
    fun effective(globalSeconds: Int, workOverride: Int): Int = normalizeExact(if (workOverride >= 0) workOverride else globalSeconds)
}

/** 单剧偏好单独保存，未设置过倍速的作品使用「设置 → 播放」的默认值。 */
internal object PluginPlayerPrefs {
    private const val FILE = "diemu_plugin_player"
    private const val KEY_SPEED = "playback_speed"
    private const val KEY_INTRO_SKIP = "intro_skip_seconds"
    private const val KEY_OUTRO_SKIP = "outro_skip_seconds"
    private const val KEY_SHARPEN = "anime_sharpen_enabled"
    private const val KEY_WORK_INTRO = "work_intro_skip:"
    private const val KEY_WORK_OUTRO = "work_outro_skip:"
    private const val KEY_SKIP_MODE = "skip_mode"
    private const val KEY_WORK_SKIP_MODE = "work_skip_mode:"
    private const val KEY_WORK_SPEED = "work_speed:"
    private const val KEY_WORK_ASPECT = "work_aspect:"
    private const val KEY_WORK_SUBTITLE = "work_subtitle:"
    private const val KEY_NIGHT_VOLUME = "night_volume_enabled"
    private const val KEY_SOFTWARE_DECODE = "prefer_software_decode"
    private const val KEY_SUBTITLE_SIZE = "subtitle_size"
    private const val KEY_SUBTITLE_OUTLINE = "subtitle_outline"
    private const val KEY_SUBTITLE_BACKGROUND = "subtitle_background"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun workKey(work: String): String = EpisodeProgress.workKey(work)

    fun readSpeed(context: Context): Float {
        val settings = context.applicationContext.getSharedPreferences(ThemePreferences.FILE, Context.MODE_PRIVATE)
        // 兼容旧安装的插件全局值，不能让旧值遮住用户后来设置的默认倍速。
        val source = if (settings.contains(KEY_SPEED)) settings else prefs(context)
        return normalizePluginSavedSpeed(runCatching { source.getFloat(KEY_SPEED, 1f) }.getOrDefault(1f))
    }

    fun writeSpeed(context: Context, speed: Float) {
        if (speed !in PlaybackSpeeds) return
        runCatching { prefs(context).edit().putFloat(KEY_SPEED, speed).apply() }
    }

    // ---- 第 3 波：每部作品记住倍速 / 画面比例 / 外挂字幕（按 workKey；没记过跟随全局默认） ----

    /** 本剧生效的倍速：单剧记过用单剧，否则跟随设置里的默认倍速。 */
    fun readSpeed(context: Context, work: String): Float {
        if (work.isBlank()) return readSpeed(context)
        val p = prefs(context)
        val key = KEY_WORK_SPEED + workKey(work)
        val saved = runCatching { if (p.contains(key)) p.getFloat(key, 1f) else null }.getOrNull()
        return normalizePluginSavedSpeed(saved ?: readSpeed(context))
    }

    fun writeSpeed(context: Context, work: String, speed: Float) {
        if (speed !in PlaybackSpeeds) return
        if (work.isBlank()) { writeSpeed(context, speed); return }
        runCatching { prefs(context).edit().putFloat(KEY_WORK_SPEED + workKey(work), speed).apply() }
    }

    fun readAspect(context: Context, work: String): PluginAspectMode {
        if (work.isBlank()) return PluginAspectMode.Default
        val key = KEY_WORK_ASPECT + workKey(work)
        val saved = runCatching { prefs(context).getString(key, null) }.getOrNull()
        return PluginAspectMode.fromKey(saved)
    }

    fun writeAspect(context: Context, work: String, mode: PluginAspectMode) {
        if (work.isBlank()) return
        runCatching { prefs(context).edit().putString(KEY_WORK_ASPECT + workKey(work), mode.key).apply() }
    }

    fun readSubtitle(context: Context, work: String): PluginSubtitle? {
        if (work.isBlank()) return null
        val raw = runCatching { prefs(context).getString(KEY_WORK_SUBTITLE + workKey(work), null) }.getOrNull() ?: return null
        val parts = raw.split('\n', limit = 2)
        val uri = parts.getOrNull(0).orEmpty().trim()
        val name = parts.getOrNull(1).orEmpty().trim().ifEmpty { uri.substringAfterLast('/') }
        if (uri.isEmpty()) return null
        val format = PluginSubtitleFormat.fromFileName(name) ?: return null
        return PluginSubtitle(uri, format, name)
    }

    fun writeSubtitle(context: Context, work: String, subtitle: PluginSubtitle?) {
        if (work.isBlank()) return
        val key = KEY_WORK_SUBTITLE + workKey(work)
        runCatching {
            prefs(context).edit().apply {
                if (subtitle == null) remove(key) else putString(key, subtitle.uri + "\n" + subtitle.name)
            }.apply()
        }
    }

    // ---- 第 3 波：夜间音量 / 硬解软解 / 字幕样式（全局设置） ----
    fun readNightVolume(context: Context): Boolean = runCatching { prefs(context).getBoolean(KEY_NIGHT_VOLUME, false) }.getOrDefault(false)
    fun writeNightVolume(context: Context, enabled: Boolean) { runCatching { prefs(context).edit().putBoolean(KEY_NIGHT_VOLUME, enabled).apply() } }

    fun readPreferSoftwareDecode(context: Context): Boolean = runCatching { prefs(context).getBoolean(KEY_SOFTWARE_DECODE, false) }.getOrDefault(false)
    fun writePreferSoftwareDecode(context: Context, enabled: Boolean) { runCatching { prefs(context).edit().putBoolean(KEY_SOFTWARE_DECODE, enabled).apply() } }

    fun readSubtitleStyle(context: Context): PluginSubtitleStyle {
        val p = prefs(context)
        return PluginSubtitleStyle(
            size = PluginSubtitleSize.fromKey(runCatching { p.getString(KEY_SUBTITLE_SIZE, null) }.getOrNull()),
            outline = runCatching { p.getBoolean(KEY_SUBTITLE_OUTLINE, true) }.getOrDefault(true),
            background = PluginSubtitleBackground.fromKey(runCatching { p.getString(KEY_SUBTITLE_BACKGROUND, null) }.getOrNull()),
        )
    }

    fun writeSubtitleStyle(context: Context, style: PluginSubtitleStyle) {
        runCatching {
            prefs(context).edit()
                .putString(KEY_SUBTITLE_SIZE, style.size.key)
                .putBoolean(KEY_SUBTITLE_OUTLINE, style.outline)
                .putString(KEY_SUBTITLE_BACKGROUND, style.background.key)
                .apply()
        }
    }

    // ---- 播放器 Phase 2 / 第 4 波：全局片头 / 片尾默认 + 单剧覆盖 + 三态模式（任意精确秒数） ----

    fun readGlobalIntroSkip(context: Context): Int = PlaybackSkipPolicy.normalizeExact(runCatching { prefs(context).getInt(KEY_INTRO_SKIP, 0) }.getOrDefault(0))
    fun readGlobalOutroSkip(context: Context): Int = PlaybackSkipPolicy.normalizeExact(runCatching { prefs(context).getInt(KEY_OUTRO_SKIP, 0) }.getOrDefault(0))
    fun writeGlobalIntroSkip(context: Context, seconds: Int) { runCatching { prefs(context).edit().putInt(KEY_INTRO_SKIP, PlaybackSkipPolicy.normalizeExact(seconds)).apply() } }
    fun writeGlobalOutroSkip(context: Context, seconds: Int) { runCatching { prefs(context).edit().putInt(KEY_OUTRO_SKIP, PlaybackSkipPolicy.normalizeExact(seconds)).apply() } }

    /** 全局三态模式：没显式存过时，全局有秒数按「跳过按钮」，否则关闭。 */
    fun readGlobalSkipMode(context: Context): PlaybackSkipMode {
        val raw = runCatching { prefs(context).getString(KEY_SKIP_MODE, null) }.getOrNull()
        if (raw != null) return PlaybackSkipMode.fromKey(raw)
        return if (readGlobalIntroSkip(context) > 0 || readGlobalOutroSkip(context) > 0) PlaybackSkipMode.BUTTON else PlaybackSkipMode.OFF
    }

    fun writeGlobalSkipMode(context: Context, mode: PlaybackSkipMode) {
        runCatching { prefs(context).edit().putString(KEY_SKIP_MODE, mode.key).apply() }
    }

    /** 本剧三态模式：本剧显式设过用本剧；本剧有秒数未设模式 → 跳过按钮；否则跟随全局。 */
    fun readSkipMode(context: Context, work: String): PlaybackSkipMode {
        if (work.isBlank()) return readGlobalSkipMode(context)
        val raw = runCatching { prefs(context).getString(KEY_WORK_SKIP_MODE + workKey(work), null) }.getOrNull()
        if (raw != null) return PlaybackSkipMode.fromKey(raw)
        return if (readIntroSkip(context, work) > 0 || readOutroSkip(context, work) > 0) PlaybackSkipMode.BUTTON else readGlobalSkipMode(context)
    }

    fun writeSkipMode(context: Context, work: String, mode: PlaybackSkipMode) {
        if (work.isBlank()) { writeGlobalSkipMode(context, mode); return }
        runCatching { prefs(context).edit().putString(KEY_WORK_SKIP_MODE + workKey(work), mode.key).apply() }
    }

    /** 当前作品生效的片头跳过秒数：单剧记过用单剧，否则跟随全局默认。 */
    fun readIntroSkip(context: Context, work: String): Int {
        val p = prefs(context); val key = KEY_WORK_INTRO + workKey(work)
        val override = runCatching { if (p.contains(key)) p.getInt(key, -1) else -1 }.getOrDefault(-1)
        return PlaybackSkipPolicy.effective(readGlobalIntroSkip(context), override)
    }
    fun readOutroSkip(context: Context, work: String): Int {
        val p = prefs(context); val key = KEY_WORK_OUTRO + workKey(work)
        val override = runCatching { if (p.contains(key)) p.getInt(key, -1) else -1 }.getOrDefault(-1)
        return PlaybackSkipPolicy.effective(readGlobalOutroSkip(context), override)
    }
    fun writeIntroSkip(context: Context, work: String, seconds: Int) {
        if (work.isBlank()) return
        runCatching { prefs(context).edit().putInt(KEY_WORK_INTRO + workKey(work), PlaybackSkipPolicy.normalizeExact(seconds)).apply() }
    }
    fun writeOutroSkip(context: Context, work: String, seconds: Int) {
        if (work.isBlank()) return
        runCatching { prefs(context).edit().putInt(KEY_WORK_OUTRO + workKey(work), PlaybackSkipPolicy.normalizeExact(seconds)).apply() }
    }

    /** 播放器面板里循环切换本剧片头跳过档位并记住；返回新值。 */
    fun cycleIntroSkip(context: Context, work: String, current: Int): Int {
        val next = PlaybackSkipPolicy.next(current); writeIntroSkip(context, work, next); return next
    }
    fun cycleOutroSkip(context: Context, work: String, current: Int): Int {
        val next = PlaybackSkipPolicy.next(current); writeOutroSkip(context, work, next); return next
    }

    // ---- 播放器 Phase 2：动漫超清锐化（轻量 Anime4K 风格 GLSL 锐化）----
    fun readSharpen(context: Context): Boolean = runCatching { prefs(context).getBoolean(KEY_SHARPEN, false) }.getOrDefault(false)
    fun writeSharpen(context: Context, enabled: Boolean) { runCatching { prefs(context).edit().putBoolean(KEY_SHARPEN, enabled).apply() } }
}

/** 锁定或弹出任一面板时，停止画面手势，避免拖动控件时调到进度或音量。 */
internal fun pluginGesturesEnabled(locked: Boolean, panelVisible: Boolean, panel: PluginPlayerPanel = PluginPlayerPanel.NONE): Boolean =
    !locked && !panelVisible && panel == PluginPlayerPanel.NONE

/** 单片或无法切集时，只禁用用户设为「切换剧集」的区域。 */
internal fun pluginGestureSettingsFor(
    settings: PlayerGestureSettings,
    locked: Boolean,
    panelVisible: Boolean,
): PlayerGestureSettings? {
    if (!pluginGesturesEnabled(locked, panelVisible)) return null
    fun available(gesture: LandscapeVerticalGesture) =
        if (gesture == LandscapeVerticalGesture.SWITCH_EPISODE) LandscapeVerticalGesture.NONE else gesture
    return settings.copy(
        leftVertical = available(settings.leftVertical),
        middleVertical = available(settings.middleVertical),
        rightVertical = available(settings.rightVertical),
    )
}

/** 只在同一集松手时接受相邻集，避免自动连播后又切一次。 */
internal fun pluginDragTarget(start: Int?, current: Int?, direction: Int, count: Int): Int? {
    if (start == null || start != current || start !in 0 until count || (direction != -1 && direction != 1)) return null
    return (start + direction).takeIf { it in 0 until count }
}

/** 播中失败自动换线后从哪接着播：严格 (当前位置 − 3 秒)，不小于 0。纯函数。 */
internal fun failoverResumeMs(positionMs: Long): Long = (positionMs - 3_000L).coerceAtLeast(0L)
