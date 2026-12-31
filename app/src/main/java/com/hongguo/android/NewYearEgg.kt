package com.hongguo.android

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.PI
import kotlin.math.sin

/**
 * 元旦彩蛋（d22，Hark 2026-12-31）。全部本机、无网络，用设备本地时间。
 *
 * - 元旦当天第一次冷启动：开屏胶片像放映机一样走一格（上一格「2026」变暗滑出，下一格带暖色漏光滑进「2027」），
 *   比平时只长约 1 秒，收起方式不变、无回弹。见 [LaunchSplashOverlay] 的 newYear 参数。
 * - 跨年那一刻 App 开着：23:59:50 起首页左上角源胶囊变成倒计时；0:00 轮播上升起一阵柔光粒子（取当前海报色），
 *   随后消失，不拦截触摸。
 * - 只在节日当天、每天一次；系统「移除动画」/ 动画时长缩放为 0 时跳过；关于软件里长按图标可重播（预览包同样适用，用于强制触发）。
 */
internal object NewYearEggLogic {
    fun isHoliday(date: LocalDate): Boolean = date.monthValue == 1 && date.dayOfMonth == 1

    /** 开屏走一格：元旦当天、今天还没播过、没关动画。 */
    fun shouldPlaySplash(today: LocalDate, lastPlayedEpochDay: Long, reduceMotion: Boolean): Boolean =
        !reduceMotion && isHoliday(today) && lastPlayedEpochDay != today.toEpochDay()

    /** 12-31 23:59:50 – 23:59:59 返回剩余秒数 10…1，其余时间 null。 */
    fun countdownSeconds(now: LocalDateTime): Int? {
        if (now.monthValue != 12 || now.dayOfMonth != 31 || now.hour != 23 || now.minute != 59 || now.second < 50) return null
        return 60 - now.second
    }

    /** 从 [prev] 到 [now] 之间跨过了元旦 0:00（两次时钟采样之间）。 */
    fun crossedMidnight(prev: LocalDateTime, now: LocalDateTime): Boolean =
        isHoliday(now.toLocalDate()) && prev.toLocalDate() == now.toLocalDate().minusDays(1)

    /** 旧年 → 新年。 */
    fun years(today: LocalDate): Pair<Int, Int> = (today.year - 1) to today.year
}

internal object NewYearEgg {
    private const val PREFS = "newyear_egg"
    private const val KEY_LAST = "last_played_day"

    /** 源胶囊倒计时（10…1），null = 显示源名。 */
    val countdown: MutableState<Int?> = mutableStateOf(null)
    /** 每次 0:00 粒子的令牌（自增），0 = 没有。 */
    val burst: MutableState<Int> = mutableStateOf(0)
    /** 关于软件里长按图标请求重播开屏那一格。 */
    val replay: MutableState<Boolean> = mutableStateOf(false)

    fun reduceMotion(context: Context): Boolean =
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)

    private fun lastPlayed(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST, Long.MIN_VALUE)

    fun markPlayed(context: Context, today: LocalDate = LocalDate.now()) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_LAST, today.toEpochDay()).apply()
    }

    /** 冷启动时调用：要播就返回 旧年→新年 并记为今天已播。 */
    fun consumeSplash(context: Context): Pair<Int, Int>? {
        val today = LocalDate.now()
        if (!NewYearEggLogic.shouldPlaySplash(today, lastPlayed(context), reduceMotion(context))) return null
        markPlayed(context, today)
        return NewYearEggLogic.years(today)
    }

    fun requestReplay(context: Context) {
        if (reduceMotion(context)) return
        replay.value = true
    }

    /** 只在 12-31 晚上跑的时钟：驱动倒计时，跨过 0:00 时放粒子（并算作当天已播）。 */
    @Composable
    fun Clock(context: Context) {
        LaunchedEffect(Unit) {
            var prev = LocalDateTime.now()
            while (true) {
                val now = LocalDateTime.now()
                val nearMidnight = now.monthValue == 12 && now.dayOfMonth == 31 && now.hour == 23 && now.minute >= 58
                countdown.value = NewYearEggLogic.countdownSeconds(now)
                if (NewYearEggLogic.crossedMidnight(prev, now)) {
                    countdown.value = null
                    if (!reduceMotion(context)) {
                        markPlayed(context, now.toLocalDate())
                        burst.value = burst.value + 1
                    }
                }
                prev = now
                // 平时每 30 秒看一眼（几乎零开销），快到 0 点时每 200ms。
                delay(if (nearMidnight || countdown.value != null) 200L else 30_000L)
            }
        }
    }
}

/** 0:00 柔光粒子：从轮播下沿缓缓升起、淡出，约 2.6 秒；只画不收触摸。 */
@Composable
internal fun NewYearParticles(modifier: Modifier = Modifier) {
    val token = NewYearEgg.burst.value
    if (token == 0) return
    val progress = remember(token) { mutableFloatStateOf(0f) }
    val done = remember(token) { mutableStateOf(false) }
    LaunchedEffect(token) {
        val start = withFrameNanos { it }
        while (true) {
            val t = (withFrameNanos { it } - start) / 1e9f / PARTICLE_SECONDS
            progress.floatValue = t.coerceAtMost(1f)
            if (t >= 1f) break
        }
        done.value = true
    }
    if (done.value) return
    val colors = COUITheme.colorScheme
    // 取当前海报色（全局取色那条补间）；没开取色时用主题色。往白色提亮，保持「柔光」。
    val seed = GlobalTint.pageNow ?: colors.primary
    val tint = lerp(seed, Color.White, if (colors.isDark) .55f else .35f)
    val warm = lerp(colors.orange, Color.White, .45f)
    val particles = remember(token) { NewYearParticleField.make(42, token.toLong()) }
    Canvas(modifier.fillMaxSize().testTag("newyear_particles")) {
        val p = progress.floatValue
        val unit = size.minDimension / 360f
        particles.forEach { q ->
            val local = ((p - q.delay) / (1f - q.delay)).coerceIn(0f, 1f)
            if (local <= 0f) return@forEach
            val y = size.height * (1.02f - local * q.rise)
            val x = size.width * q.x + sin(local * PI.toFloat() * 2f * q.wobble) * 10f * unit
            val a = sin(local * PI.toFloat()) * q.alpha
            val r = q.radius * unit * (0.7f + 0.3f * local)
            val c = if (q.warm) warm else tint
            drawCircle(
                Brush.radialGradient(listOf(c.copy(alpha = a), c.copy(alpha = a * .35f), Color.Transparent), Offset(x, y), r * 3f),
                radius = r * 3f, center = Offset(x, y),
            )
        }
    }
}

private const val PARTICLE_SECONDS = 2.6f

internal object NewYearParticleField {
    data class P(val x: Float, val delay: Float, val rise: Float, val wobble: Float, val alpha: Float, val radius: Float, val warm: Boolean)

    fun make(count: Int, seed: Long): List<P> {
        val r = java.util.Random(seed * 7919 + 2027)
        return List(count) {
            P(x = r.nextFloat(), delay = r.nextFloat() * .35f, rise = .55f + r.nextFloat() * .45f, wobble = .5f + r.nextFloat(),
                alpha = .45f + r.nextFloat() * .45f, radius = 1.6f + r.nextFloat() * 2.8f, warm = r.nextFloat() < .3f)
        }
    }
}
