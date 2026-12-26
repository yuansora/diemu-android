package com.hongguo.android

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.spring
import com.hongguo.android.ui.AppMotion
import io.github.suqi8.coui.kmp.anim.couiSpring
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** sync11：一镜到底改用 COUI 弹簧；页面透明度时机；播放器淡入阈值。（首帧补偿与进度测试在 sync12 改到 Sync12Test。） */
class Sync11Test {
    private val floatConv = TwoWayConverter<Float, AnimationVector1D>({ AnimationVector1D(it) }, { it.value })

    @Test fun pageFadesInDuringFirstHalfAndOutDuringSecondHalfOfReturn() {
        // sync17-d：几何进度 0.1 → 0.45 的 smoothstep 淡入（容器有了不透明底，见 Sync17dContainerTest）。
        assertEquals(0f, SharedContainerMotion.pageAlpha(0f), 1e-4f)
        assertEquals(0f, SharedContainerMotion.pageAlpha(.1f), 1e-4f)
        assertEquals(.5f, SharedContainerMotion.pageAlpha(.275f), 1e-4f)
        assertEquals(1f, SharedContainerMotion.pageAlpha(.45f), 1e-4f)
        assertEquals(1f, SharedContainerMotion.pageAlpha(.9f), 1e-4f)
    }

    @Test fun mainSpringIsCriticallyDampedCouiSpring() {
        val s = couiSpring<Float>(AppMotion.SpringResponse, AppMotion.SpringBounce)
        assertEquals(1f, s.dampingRatio)
        assertEquals(438.65f, s.stiffness, .05f)
    }

    @Test fun playerRevealsBeforeTheSpringTailSettles() {
        // sync13：容器改用大位移弹簧（ContainerMotion），淡入阈值 0.95 约 390ms 到达（0.98 要约 480ms）。
        val s = spring(ContainerMotion.DampingRatio, ContainerMotion.Stiffness, 0.001f).vectorize(floatConv)
        val a = AnimationVector1D(0f); val b = AnimationVector1D(1f); val v = AnimationVector1D(0f)
        var t = 0L
        while (s.getValueFromNanos(t, a, b, v).value < PlayerLaunchMotion.RevealAt) t += 1_000_000L
        assertTrue("到达淡入阈值的时间 ${t / 1_000_000}ms 应不晚于 420ms", t <= 420_000_000L)
        assertTrue(PlayerLaunchMotion.canReveal(open = true, playerShown = true, progress = .95f))
    }
}
