package com.hongguo.android

import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.geometry.Offset
import com.hongguo.android.ui.couiPressedTimeline
import io.github.suqi8.coui.kmp.utils.COUITouchInteraction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * sync15：按下即反馈（COUI couiTouchFeedback 口径）与动画值延后读取。
 */
class Sync15Test {

    @Test
    fun touchDownEntersPressBeforeDelayedClickablePress() {
        val enter = COUITouchInteraction.Enter()
        val press = PressInteraction.Press(Offset.Zero)
        // 列表里：手指落下（Enter）→ ~100ms 后 clickable 才发 Press → 抬起时两者都结束。
        val timeline = couiPressedTimeline(listOf(enter, press, PressInteraction.Release(press), COUITouchInteraction.Exit(enter)))
        assertEquals(listOf(true, true, true, false), timeline)
    }

    @Test
    fun quickTapStillShowsPressFromFirstFrame() {
        // 快点：clickable 来不及发 Press（tap timeout 内抬起），只有 Enter/Exit——旧写法整个点击期间都没有按压态。
        val enter = COUITouchInteraction.Enter()
        assertEquals(listOf(true, false), couiPressedTimeline(listOf(enter, COUITouchInteraction.Exit(enter))))
    }

    @Test
    fun scrollTakeoverClearsPress() {
        val enter = COUITouchInteraction.Enter()
        val press = PressInteraction.Press(Offset.Zero)
        val timeline = couiPressedTimeline(listOf(enter, press, COUITouchInteraction.Exit(enter), PressInteraction.Cancel(press)))
        assertEquals(listOf(true, true, true, false), timeline)
    }

    @Test
    fun overlappingTouchesStayPressedUntilLastLeaves() {
        val a = COUITouchInteraction.Enter()
        val b = COUITouchInteraction.Enter()
        val timeline = couiPressedTimeline(listOf(a, b, COUITouchInteraction.Exit(a), COUITouchInteraction.Exit(b)))
        assertEquals(listOf(true, true, true, false), timeline)
    }

    private fun source(name: String): String {
        val candidates = listOf("src/main/java/com/hongguo/android/$name", "app/src/main/java/com/hongguo/android/$name")
        return candidates.map(::File).first { it.exists() }.readText()
    }

    @Test
    fun phoneUiHasNoBareDefaultIndicationClickable() {
        val dir = listOf("src/main/java/com/hongguo/android", "app/src/main/java/com/hongguo/android").map(::File).first { it.exists() }
        // 允许：显式 indication 的（自己画反馈或不要遮罩）、更新卡（用户已验收，不动）、海报大图灯箱（全屏背景，不在滚动容器里）。
        val offenders = dir.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "UpdatePage.kt" }.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, line ->
                val bare = line.contains(".clickable(") && !line.contains("indication") &&
                    !(f.name == "DetailScreen.kt" && (line.contains("onClick = onDismiss") || line.contains("onClick = close")))
                if (bare) "${f.relativeTo(dir).path}:${i + 1}" else null
            }
        }.toList()
        // 多行 clickable(…indication = null…) 的写法：下一两行才写 indication，单独核对。
        val multiLine = offenders.filterNot { ref ->
            val (name, lineNo) = ref.split(":")
            val lines = File(dir, name).readLines()
            lines.subList(lineNo.toInt(), minOf(lines.size, lineNo.toInt() + 3)).any { it.contains("indication") }
        }
        assertTrue("仍有裸 .clickable（按压遮罩要等 tap timeout）：$multiLine", multiLine.isEmpty())
    }

    @Test
    fun immersiveDrawerAndProgressReadOutsideComposition() {
        val s = source("ImmersiveScreens.kt")
        assertTrue(s.contains("val drawerFraction = animateFloatAsState("))
        assertTrue(s.contains("val animatedProgress = animateFloatAsState("))
        assertTrue(!s.contains(".alpha(topBarAlpha)") && !s.contains(".alpha(chromeAlpha)"))
        assertTrue(!s.contains("fillMaxWidth(animatedProgress)") || s.contains("// = fillMaxWidth(animatedProgress)"))
    }

    @Test
    fun tabsPressOnTouchDownWithCouiHaptic() {
        val s = source("AppTheme.kt")
        val body = s.substringAfter("fun Modifier.quietSelectable").substringBefore("\n}\n")
        assertTrue(body.contains("couiTouchFeedback(source)"))
        assertTrue(body.contains("collectCouiPressedAsState()"))
        assertTrue(body.contains("CouiHapticEffect.Switch"))
    }
}
