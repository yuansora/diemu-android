package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 横屏进度条时间（用户 19:48，照 CapyPlayer）：固定 H:MM:SS、位数和总时长一致、同一行居中。 */
class Sync17PlayerClockTest {
    @Test
    fun clockIsAlwaysHmmss() {
        assertEquals("0:00:04", playerClock(4_999))
        assertEquals("0:00:00", playerClock(-5))
        assertEquals("0:01:05", playerClock(65_000, 42 * 60_000L))
        assertEquals("1:34:17", playerClock((1 * 3600 + 34 * 60 + 17) * 1000L))
        // 总时长 ≥10 小时：当前时间也补成两位小时。
        assertEquals("00:00:13", playerClock(13_000, 10 * 3_600_000L))
    }

    @Test
    fun currentAndTotalHaveSameDigitCountThroughout() {
        for (duration in listOf(42_000L, 47 * 60_000L, 59 * 60_000L + 59_000, 2 * 3_600_000L + 5_000, 11 * 3_600_000L)) {
            val total = playerClock(duration)
            var p = 0L
            while (p <= duration) {
                val cur = playerClock(p, duration)
                assertEquals("$cur vs $total", total.length, cur.length)
                p += 997L * 61
            }
        }
    }

    @Test
    fun landscapeRowIsTimeSliderTimeCentered() {
        val code = listOf(File("src/main/java/com/hongguo/android/EpisodePlayerScreen.kt"),
            File("app/src/main/java/com/hongguo/android/EpisodePlayerScreen.kt")).first { it.exists() }.readText()
        val row = code.substring(code.indexOf("if (landscape) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically)"))
        val time = row.indexOf("PlayerRollingClock(positionProvider, duration,")
        val bar = row.indexOf("seekBar(Modifier.weight(1f)")
        val total = row.indexOf("if (duration > 0) PlayerRollingClock({ duration }, duration,")
        assertTrue(time in 0 until bar && bar < total)
        assertTrue(code.contains("COUITheme.textStyles.bodyXS.tabular().copy(fontWeight = FontWeight.Bold)"))
        assertTrue(code.contains("private fun playerTime(positionMs: Long, durationMs: Long = positionMs): String = playerClock(positionMs, durationMs)"))
        // 竖屏同组件同格式。
        assertTrue(code.contains("PlayerRollingClock(positionProvider, duration, style = portraitTime"))
    }

    @Test
    fun rollingClockUsesCouiRollingNumberPerFieldNoHandRolledAnimation() {
        val code = listOf(File("src/main/java/com/hongguo/android/EpisodePlayerScreen.kt"),
            File("app/src/main/java/com/hongguo/android/EpisodePlayerScreen.kt")).first { it.exists() }.readText()
        val a = code.indexOf("private fun PlayerRollingClock(")
        val body = code.substring(a, code.indexOf("\n}\n", a))
        assertEquals(3, Regex("RollingNumber\\(").findAll(body).count())
        assertTrue(body.contains("RollingNumber(parts.minutes, rollOnesDigit = true, minDigits = 2"))
        assertTrue(body.contains("RollingNumber(parts.seconds, rollOnesDigit = true, minDigits = 2"))
        assertTrue(body.contains("minDigits = parts.hourDigits"))
        assertEquals(2, Regex("Text\\(\":\"").findAll(body).count())
        // 只按整秒让叶子重组；没有自写动画。
        assertTrue(body.contains("derivedStateOf { (latest() / 1000).coerceAtLeast(0) }"))
        listOf("Animatable", "animateFloatAsState", "AnimatedContent", "tween(").forEach { assertTrue(it, !body.contains(it)) }
        assertTrue(!code.contains("private fun PlayerTimeText("))
    }

    @Test
    fun clockPartsMatchClockString() {
        for (ms in listOf(0L, 59_000L, 60_000L, 3_599_000L, 3_600_000L, 5_657_000L)) {
            val p = playerClockParts(ms, 2 * 3_600_000L)
            assertEquals(playerClock(ms, 2 * 3_600_000L),
                "${p.hours.toString().padStart(p.hourDigits, '0')}:${p.minutes.toString().padStart(2, '0')}:${p.seconds.toString().padStart(2, '0')}")
        }
        assertEquals(2, playerClockParts(5_000, 10 * 3_600_000L).hourDigits)
    }
}
