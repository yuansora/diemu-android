package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp

/** rebrand1：叠幕开屏动画的时间曲线必须与 splash3.html 的 cs() 一致（临界阻尼、无过冲）。 */
class LaunchSplashTest {
    private fun cs(t: Double, a: Double, r: Double): Double {
        val x = maxOf(t - a, 0.0); if (x <= 0) return 0.0
        val w = 2 * PI / r
        return 1 - (1 + w * x) * exp(-w * x)
    }

    @Test
    fun springMatchesSplash3() {
        val params = listOf(0.0 to 0.6, 0.12 to 0.65, 0.22 to 0.6, 0.7 to 0.55, 0.45 to 0.35)
        var t = 0.0
        while (t <= 2.0) {
            params.forEach { (d, r) ->
                assertEquals(cs(t, d, r), SplashMotion.spring(t.toFloat(), d.toFloat(), r.toFloat()).toDouble(), 1e-4)
            }
            t += 1.0 / 120
        }
    }

    @Test
    fun noOvershootAndMonotonic() {
        var last = 0f
        var t = 0f
        while (t <= 3f) {
            val p = SplashMotion.spring(t, 0.22f, 0.6f)
            assertTrue(p in 0f..1f)
            assertTrue(p >= last)
            last = p
            t += 0.005f
        }
    }

    @Test
    fun everythingSettledByDuration() {
        assertTrue(SplashMotion.spring(SplashMotion.DURATION, 0.7f, 0.55f) > 0.99f)
        assertTrue(SplashMotion.spring(SplashMotion.DURATION, 0.45f + 6 * 0.03f, 0.35f) > 0.99f)
        assertEquals(0f, SplashMotion.spring(0.69f, 0.7f, 0.55f))
    }

    @Test
    fun sprocketRowsAsDrawnInSplash3() {
        // for(y=19;y<=86;y+=9.6) 浮点累加：19 … 76.6，下一个 86.2 越界 → 7 对。
        assertEquals(7, SplashMotion.HOLE_ROWS.size)
        assertEquals(19f, SplashMotion.HOLE_ROWS.first())
        assertEquals(76.6f, SplashMotion.HOLE_ROWS.last(), 1e-3f)
    }

    @Test
    fun sigmaConversion() {
        assertEquals(0f, SplashMotion.sigmaToRadius(0.3f))
        assertEquals(10f, SplashMotion.sigmaToRadius(10f * 0.57735f + 0.5f), 1e-3f)
    }
}
