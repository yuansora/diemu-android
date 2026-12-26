package com.hongguo.android

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.Rect
import com.hongguo.android.ui.AppMotion
import io.github.suqi8.coui.kmp.anim.couiSpring
import io.github.suqi8.coui.kmp.nav.transition.NavSettleSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** sync13：一镜到底用 COUI 整页切换弹簧、圆角跟随屏幕圆角 / 贴边才收、页面透明度按 0.2→0.8 淡入。 */
class Sync13Test {
    private val conv = TwoWayConverter<Float, AnimationVector1D>({ AnimationVector1D(it) }, { it.value })
    private val a = AnimationVector1D(0f); private val b = AnimationVector1D(1f); private val v = AnimationVector1D(0f)

    private fun timeToMs(spec: androidx.compose.animation.core.FiniteAnimationSpec<Float>, target: Float): Long {
        val s = spec.vectorize(conv); var t = 0L
        while (s.getValueFromNanos(t, a, b, v).value < target) t += 1_000_000L
        return t / 1_000_000L
    }

    @Test fun containerSpringIsCouiNavFullStepSpring() {
        val d = NavSettleSpec.Spring()
        assertEquals(d.dampingRatio, ContainerMotion.DampingRatio)
        assertEquals(d.stiffness, ContainerMotion.Stiffness)
        assertEquals(1f, ContainerMotion.DampingRatio)
        assertEquals(146f, ContainerMotion.Stiffness)
    }

    @Test fun newSpringIsSlowerAndInPageSwitchRange() {
        val newS = spring(ContainerMotion.DampingRatio, ContainerMotion.Stiffness, ProgressThreshold)
        val old = couiSpring<Float>(AppMotion.SpringResponse, AppMotion.SpringBounce, ProgressThreshold)
        val t90 = timeToMs(newS, .9f); val t98 = timeToMs(newS, .98f)
        assertTrue("新弹簧 90% 时间 ${t90}ms 应在 280–360ms", t90 in 280..360)
        assertTrue("新弹簧 98% 时间 ${t98}ms 应在 400–500ms（COUI 页面切换 350–500ms 量级）", t98 in 400..500)
        assertTrue("应明显慢于更新卡弹簧", t90 > timeToMs(old, .9f) * 3 / 2)
    }

    @Test fun cornerFollowsScreenCornerAndNeverDropsToZero() {
        val card = 60f; val screen = 100f
        assertEquals(card, SharedContainerMotion.cornerPx(card, screen, 0f, 30f), 1e-3f)
        assertEquals(screen, SharedContainerMotion.cornerPx(card, screen, 1f, 0f), 1e-3f)
        for (i in 0..20) assertTrue(SharedContainerMotion.cornerPx(card, screen, i / 20f, 0f) >= card - 1e-3f)
    }

    @Test fun withoutScreenCornerRadiusOnlyShrinksNearTheEdge() {
        val card = 60f
        // 进度前段（离边缘还远）：保持卡片圆角，不像 sync12 那样线性归零。
        assertEquals(card, SharedContainerMotion.cornerPx(card, 0f, .3f, 200f), 1e-3f)
        assertEquals(card, SharedContainerMotion.cornerPx(card, 0f, .6f, 120f), 1e-3f)
        // 贴边时才收：离边缘 10px → 圆角至多为 max(10, 卡片×(1−p))。
        assertEquals(10f, SharedContainerMotion.cornerPx(card, 0f, .95f, 10f), 1e-3f)
        assertEquals(0f, SharedContainerMotion.cornerPx(card, 0f, 1f, 0f), 1e-3f)
        // 窗口尺寸未知：按远离边缘处理，圆角保持。
        assertEquals(card, SharedContainerMotion.cornerPx(card, 0f, .9f, SharedContainerMotion.minInset(Rect(0f, 0f, 10f, 10f), 0f, 0f)), 1e-3f)
        assertEquals(5f, SharedContainerMotion.minInset(Rect(5f, 20f, 90f, 180f), 100f, 200f), 1e-3f)
    }

    @Test fun pageFadesInDuringGrowthNotInTheFirstFrames() {
        val s = spring(ContainerMotion.DampingRatio, ContainerMotion.Stiffness, ProgressThreshold).vectorize(conv)
        fun alphaAt(ms: Long) = SharedContainerMotion.pageAlpha(s.getValueFromNanos(ms * 1_000_000L, a, b, v).value)
        // sync17-d：容器有不透明底，页面内容在约 50ms → 130ms 淡入（见 Sync17dContainerTest）。
        assertTrue("前 50ms 详情几乎不出现（${alphaAt(50)}）", alphaAt(50) < .05f)
        assertTrue("约 80ms 时正在淡入（${alphaAt(80)}）", alphaAt(80) in .2f..0.8f)
        assertTrue("约 160ms 已淡满（${alphaAt(160)}）", alphaAt(160) > .99f)
        for (i in 1..100) assertTrue(SharedContainerMotion.pageAlpha(i / 100f) >= SharedContainerMotion.pageAlpha((i - 1) / 100f))
    }
}
