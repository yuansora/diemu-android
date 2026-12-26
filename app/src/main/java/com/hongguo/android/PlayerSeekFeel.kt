package com.hongguo.android

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.util.Consumer

/*
 * sync17 播放器手感（用户 2026-12-26 17:38/17:39，「播放器太拉了」）：
 * 双击两侧快退 / 快进并累加、防误触区、seek 后登记目标防进度回弹、横竖屏恢复顺序。
 * 这里只放与 Compose 无关的判定，方便单测；接线在 PlayerInteractionLayer / EpisodePlayerScreen。
 */

/** Where a double tap landed, as fractions of the picture plus whether it fell in a system back-gesture edge. */
internal data class DoubleTapPoint(val x: Float, val y: Float, val inSystemEdge: Boolean)

internal enum class DoubleTapAction { REWIND, TOGGLE, FORWARD }

/** 上下各 15% 与系统返回手势边缘内的双击不跳转，仍是原来的播放 / 暂停。 */
internal const val DoubleTapGuardFraction = 0.15f
/** 左右各三分之一跳转，中间三分之一保留原来的双击播放 / 暂停。 */
internal const val DoubleTapSideFraction = 1f / 3f

internal fun doubleTapAction(point: DoubleTapPoint): DoubleTapAction = when {
    point.inSystemEdge -> DoubleTapAction.TOGGLE
    point.y < DoubleTapGuardFraction || point.y > 1f - DoubleTapGuardFraction -> DoubleTapAction.TOGGLE
    point.x < DoubleTapSideFraction -> DoubleTapAction.REWIND
    point.x > 1f - DoubleTapSideFraction -> DoubleTapAction.FORWARD
    else -> DoubleTapAction.TOGGLE
}

/**
 * 同侧连点累加：窗口内再点同一侧，以上一次的目标为基准再加一步（不是以播放器回报的位置——
 * 那时 seek 可能还没落地）。换边或超时就从当前位置重新算。
 */
internal class DoubleTapSeekAccumulator(
    private val stepMs: Long = 10_000L,
    private val windowMs: Long = 900L,
) {
    private var lastDirection = 0
    private var lastTarget = 0L
    private var lastAt = Long.MIN_VALUE / 2
    /** Total jump of the current streak, for the on-screen badge. */
    var streakDeltaMs = 0L
        private set
    private var streakStart = 0L

    /** True while a further single tap on [forward]'s side should add another step. */
    fun continuing(forward: Boolean, nowMs: Long): Boolean =
        lastDirection == (if (forward) 1 else -1) && nowMs - lastAt <= windowMs

    fun next(forward: Boolean, currentMs: Long, durationMs: Long, nowMs: Long): Long {
        val direction = if (forward) 1 else -1
        val base = if (continuing(forward, nowMs)) lastTarget else currentMs.also { streakStart = it }
        val max = (durationMs - 1_000L).coerceAtLeast(0L)
        val target = (base + direction * stepMs).coerceIn(0L, max)
        lastDirection = direction
        lastTarget = target
        lastAt = nowMs
        streakDeltaMs = target - streakStart
        return target
    }

    fun reset() { lastDirection = 0; streakDeltaMs = 0L }
}

/**
 * seek 后先登记目标：播放器在 seek 落地前回报的旧进度会让进度条往回弹一下。登记后显示目标，
 * 直到回报的位置追到目标附近或超时，再交还给播放器。
 */
internal class SeekTargetLatch(
    private val toleranceMs: Long = 1_200L,
    private val timeoutMs: Long = 2_500L,
) {
    private var target: Long? = null
    private var setAt = 0L
    /** Bumped on every registration so the progress bar can snap to the new target instead of gliding. */
    var revision by mutableIntStateOf(0)
        private set

    fun register(targetMs: Long, nowMs: Long = SystemClock.uptimeMillis()) {
        target = targetMs
        setAt = nowMs
        revision++
    }

    fun pendingTarget(): Long? = target

    fun resolve(reportedMs: Long, nowMs: Long = SystemClock.uptimeMillis()): Long {
        val t = target ?: return reportedMs
        if (kotlin.math.abs(reportedMs - t) <= toleranceMs || nowMs - setAt > timeoutMs) {
            target = null
            return reportedMs
        }
        return t
    }
}

/**
 * 横竖屏归还：多个播放器实例交接（一镜到底进出时新旧页会短暂并存）时只记第一次的 App 原始方向；
 * 播放器自己设的横屏不算原始方向，免得退出后卡在横屏。全部释放时先回竖屏，转过来后再交还原始方向。
 */
internal object PlayerOrientationGuard {
    private var holders = 0
    private var baseline: Int? = null

    internal fun baselineOf(current: Int): Int =
        if (current == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else current

    /** Returns the orientation to hand back once the last player lets go, else null. */
    internal fun acquire(current: Int) {
        if (holders++ == 0) baseline = baselineOf(current)
    }

    internal fun release(): Int? {
        if (holders <= 0) return null
        holders--
        return if (holders == 0) baseline.also { baseline = null } else null
    }

    internal fun held(): Boolean = holders > 0

    internal fun resetForTest() { holders = 0; baseline = null }

    /** Portrait first, then — once the screen has turned (or after a short fallback) — the app's own orientation. */
    internal fun restore(activity: Activity, original: Int) {
        val needsTurn = activity.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE ||
            activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (!needsTurn || original == ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT) {
            activity.requestedOrientation = original
            return
        }
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
        val component = activity as? ComponentActivity
        var done = false
        lateinit var listener: Consumer<Configuration>
        val finish = {
            if (!done) {
                done = true
                component?.removeOnConfigurationChangedListener(listener)
                // A player opened again in between owns the orientation now.
                if (!held() && !activity.isFinishing) activity.requestedOrientation = original
            }
        }
        listener = Consumer { config -> if (config.orientation == Configuration.ORIENTATION_PORTRAIT) finish() }
        component?.addOnConfigurationChangedListener(listener)
        activity.window?.decorView?.postDelayed({ finish() }, 800L)
    }
}

/*
 * sync17（用户 17:44 拍板）：单击立即响应。按下抬起就切清屏；双击超时内、同一区域落下的第二下
 * 判定为双击——把第一下切的清屏切回去，再执行双击动作。不再用 detectTapGestures 那种
 * 「挂了 onDoubleTap 每次单击都等约 300ms」的判定。
 */
internal data class TapRecord(val x: Float, val y: Float, val timeMs: Long, val zone: DoubleTapAction)

/** Whether a tap at ([x], [y]) at [timeMs] completes a double tap with [previous]. */
internal fun completesDoubleTap(previous: TapRecord?, x: Float, y: Float, timeMs: Long, zone: DoubleTapAction,
                                timeoutMs: Long, minGapMs: Long, slopPx: Float): Boolean {
    if (previous == null) return false
    val gap = timeMs - previous.timeMs
    if (gap < minGapMs || gap > timeoutMs) return false
    if (zone != previous.zone) return false
    val dx = x - previous.x
    val dy = y - previous.y
    return dx * dx + dy * dy <= slopPx * slopPx
}

/*
 * 进度条补间（对比报告第 2 条）：只对「往前、小幅」的自然推进补间，时长等于轮询间隔，所以任何倍速下
 * 都是匀速连续走、不会一顿一顿；seek、换集、往回、大跳一律直接到位。
 */
internal const val ProgressPollMillis = 350L

/** Glide duration for the bar moving from [fromMs] to [toMs], or null to jump straight there. */
internal fun progressGlideMillis(fromMs: Float, toMs: Float, maxStepMs: Float = ProgressPollMillis * 3.5f): Int? {
    val delta = toMs - fromMs
    return if (delta > 0f && delta <= maxStepMs) ProgressPollMillis.toInt() else null
}

/*
 * 长按调倍速（用户 17:44 拍板，替代「长按后横滑拖进度」）：长按仍是 2×（或当前倍速以上的那一档）；
 * 按住左右滑，每滑过 [stepPx] 换一档，档位就是倍速菜单的 PlaybackSpeeds。
 */
internal fun speedRailIndex(startIndex: Int, dragPx: Float, stepPx: Float, count: Int): Int {
    if (count <= 0) return 0
    val steps = if (stepPx <= 0f) 0 else (dragPx / stepPx).toInt()
    return (startIndex + steps).coerceIn(0, count - 1)
}

/*
 * 遮罩（对比报告第 7 条）：按屏幕高度比例加高加深，亮画面上白字可读；中部不压暗——
 * 渐变在遮罩的前 40% 只到最深值的三成，真正变深在靠边那一段。COUI 无播放器遮罩组件，保留自绘。
 */
internal data class PlayerScrim(val heightFraction: Float, val maxAlpha: Float)

internal fun playerTopScrim(landscape: Boolean) = if (landscape) PlayerScrim(.24f, .58f) else PlayerScrim(.20f, .55f)
internal fun playerBottomScrim(landscape: Boolean) = if (landscape) PlayerScrim(.40f, .78f) else PlayerScrim(.36f, .80f)

/** Gradient stops from the clear edge (0) to the dark edge (1). */
internal fun playerScrimStops(maxAlpha: Float): List<Pair<Float, Float>> =
    listOf(0f to 0f, .4f to maxAlpha * .3f, .75f to maxAlpha * .75f, 1f to maxAlpha)

/** 双击跳转提示：「目标时间 / +8 秒」，后退用减号「−2 秒」（U+2212，和加号等宽）。 */
internal fun tapSeekBadgeText(targetLabel: String, deltaMs: Long): String {
    val seconds = kotlin.math.abs(deltaMs) / 1000
    return "$targetLabel / ${if (deltaMs < 0) "\u2212" else "+"}$seconds 秒"
}

/**
 * 播放时间：固定 H:MM:SS（不足一小时也是 0:MM:SS），小时位数按 [durationMs] 补齐（≥10 小时的片子当前时间也是两位小时），
 * 配合 tnum 等宽数字，播放中只变末位，宽度不变。
 */
internal fun playerClock(positionMs: Long, durationMs: Long = positionMs): String {
    val total = positionMs.coerceAtLeast(0) / 1000
    val hourDigits = (maxOf(durationMs, positionMs).coerceAtLeast(0) / 3_600_000).toString().length
    val h = (total / 3600).toString().padStart(hourDigits, '0')
    val m = (total / 60 % 60).toString().padStart(2, '0')
    val sec = (total % 60).toString().padStart(2, '0')
    return "$h:$m:$sec"
}

/** [playerClock] 拆成时 / 分 / 秒三个数，给三个 RollingNumber；[hourDigits] 跟总时长一致。 */
internal data class PlayerClockParts(val hours: Int, val minutes: Int, val seconds: Int, val hourDigits: Int)

internal fun playerClockParts(positionMs: Long, durationMs: Long = positionMs): PlayerClockParts {
    val total = positionMs.coerceAtLeast(0) / 1000
    val hourDigits = (maxOf(durationMs, positionMs).coerceAtLeast(0) / 3_600_000).toString().length
    return PlayerClockParts((total / 3600).toInt(), (total / 60 % 60).toInt(), (total % 60).toInt(), hourDigits)
}
