package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 双击跳转提示：顶部居中、目标时间 + 累计增量（照 CapyPlayer 播放器录屏）。 */
class Sync17TapSeekBadgeTest {
    @Test
    fun textShowsTargetAndSignedStreak() {
        assertEquals("0:00:13 / +8 秒", tapSeekBadgeText("0:00:13", 8_000))
        assertEquals("0:00:03 / \u22122 秒", tapSeekBadgeText("0:00:03", -2_400))
        // 同侧连点三次累加成 +30 秒。
        val acc = DoubleTapSeekAccumulator()
        acc.next(true, 5_000, 600_000, 0); acc.next(true, 5_000, 600_000, 300); acc.next(true, 5_000, 600_000, 600)
        assertEquals("x / +30 秒", tapSeekBadgeText("x", acc.streakDeltaMs))
    }

    @Test
    fun badgeSitsTopCenterNotOverPictureCenter() {
        val code = listOf(File("src/main/java/com/hongguo/android/EpisodePlayerScreen.kt"),
            File("app/src/main/java/com/hongguo/android/EpisodePlayerScreen.kt")).first { it.exists() }.readText()
        assertTrue(code.contains("TapSeekBadge(tapBadge.first, tapBadge.second,\n                Modifier.align(Alignment.TopCenter)"))
        assertTrue(code.contains("PlayerOsdPill(modifier.testTag(\"player_tap_seek\"))"))
        assertTrue(code.contains("noticeText != null && tapSeekBadge == null"))
    }
}
