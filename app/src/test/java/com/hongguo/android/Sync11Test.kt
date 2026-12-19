package com.hongguo.android

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import com.hongguo.android.ui.AppMotion
import io.github.suqi8.coui.kmp.anim.couiSpring
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** sync11：一镜到底改用 COUI 弹簧；由边界推出的圆角 / 透明度；首帧补偿。 */
class Sync11Test {
    private val floatConv = TwoWayConverter<Float, AnimationVector1D>({ AnimationVector1D(it) }, { it.value })

    @Test fun progressFollowsBoundsBetweenCardAndPage() {
        val card = IntSize(300, 400)
        val page = IntSize(1080, 2400)
        assertEquals(0f, SharedContainerMotion.progress(Size(300f, 400f), card, page), 1e-4f)
        assertEquals(1f, SharedContainerMotion.progress(Size(1080f, 2400f), card, page), 1e-4f)
        // 高度变化更大，以高度为准
        assertEquals(.5f, SharedContainerMotion.progress(Size(690f, 1400f), card, page), 1e-3f)
        assertEquals("越界夹住", 1f, SharedContainerMotion.progress(Size(1200f, 2600f), card, page), 1e-4f)
        assertEquals("尺寸未知时视为页面（不隐藏页面）", 1f, SharedContainerMotion.progress(Size(10f, 10f), IntSize.Zero, IntSize.Zero), 1e-4f)
    }

    @Test fun pageFadesInDuringFirstHalfAndOutDuringSecondHalfOfReturn() {
        assertEquals(0f, SharedContainerMotion.pageAlpha(0f), 1e-4f)
        assertEquals(.5f, SharedContainerMotion.pageAlpha(.25f), 1e-4f)
        assertEquals(1f, SharedContainerMotion.pageAlpha(.5f), 1e-4f)
        assertEquals(1f, SharedContainerMotion.pageAlpha(.9f), 1e-4f)
    }

    @Test fun compensationOnlyForSlowFirstFrameAndCapped() {
        assertEquals(0L, SharedContainerMotion.compensation(16_000_000L))
        assertEquals(120_000_000L, SharedContainerMotion.compensation(120_000_000L))
        assertEquals(SharedContainerMotion.MaxCompensationNanos, SharedContainerMotion.compensation(2_000_000_000L))
    }

    @Test fun openDelayIsStableWithinTheFrameAndExpiresAfter() {
        val t0 = 1_000_000_000L
        SharedContainerOrigin.markPageCompose(t0)
        val d1 = SharedContainerOrigin.openDelayNanos(t0 + 200_000_000L)
        val d2 = SharedContainerOrigin.openDelayNanos(t0 + 205_000_000L)
        assertEquals(200_000_000L, d1)
        assertEquals("同一帧源与目标各问一次，结果一致", d1, d2)
        assertEquals("过了这一帧（返回、重定向）不再推迟", 0L, SharedContainerOrigin.openDelayNanos(t0 + 400_000_000L))
        assertEquals(0L, SharedContainerOrigin.openDelayNanos(t0 + 500_000_000L))
    }

    @Test fun delayedSpecHoldsThenPlaysTheSameSpring() {
        val s = couiSpring<Float>(AppMotion.SpringResponse, AppMotion.SpringBounce, 0.001f)
        val delay = 150_000_000L
        val inner = s.vectorize(floatConv)
        val delayed = DelayedSpec(delay, s).vectorize(floatConv)
        val a = AnimationVector1D(0f); val b = AnimationVector1D(1f); val v = AnimationVector1D(0f)
        assertEquals(0f, delayed.getValueFromNanos(100_000_000L, a, b, v).value, 0f)
        for (t in listOf(16L, 50L, 120L, 300L)) {
            val ns = t * 1_000_000L
            assertEquals(inner.getValueFromNanos(ns, a, b, v).value, delayed.getValueFromNanos(ns + delay, a, b, v).value, 1e-5f)
        }
        assertEquals(inner.getDurationNanos(a, b, v) + delay, delayed.getDurationNanos(a, b, v))
    }

    @Test fun mainSpringIsCriticallyDampedCouiSpring() {
        val s = couiSpring<Float>(AppMotion.SpringResponse, AppMotion.SpringBounce)
        assertEquals(1f, s.dampingRatio)
        assertEquals(438.65f, s.stiffness, .05f)
    }

    @Test fun playerRevealsBeforeTheSpringTailSettles() {
        // couiSpring(0.3, 0) 到 0.98 ≈ 280ms，比原 350ms 补间到位还早；到 0.999 要约 440ms。
        val s = couiSpring<Float>(AppMotion.SpringResponse, AppMotion.SpringBounce, 0.001f).vectorize(floatConv)
        val a = AnimationVector1D(0f); val b = AnimationVector1D(1f); val v = AnimationVector1D(0f)
        var t = 0L
        while (s.getValueFromNanos(t, a, b, v).value < PlayerLaunchMotion.RevealAt) t += 1_000_000L
        assertTrue("到达淡入阈值的时间 ${t / 1_000_000}ms 应不晚于 300ms", t <= 300_000_000L)
        assertTrue(PlayerLaunchMotion.canReveal(open = true, playerShown = true, progress = .98f))
    }
}
