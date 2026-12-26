package com.hongguo.android

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** sync17-d：返回不再硬切、落地无错位海报；打开时容器是不透明的面。 */
class Sync17dContainerTest {
    private val conv = TwoWayConverter<Float, AnimationVector1D>({ AnimationVector1D(it) }, { it.value })

    @Test fun baseIsOpaqueBeforeContentShows() {
        // 容器不透明底先于页面内容到满：内容开始淡入时，首页已经完全被底色盖住，不会半透明叠在首页上。
        assertEquals(0f, SharedContainerMotion.baseAlpha(0f), 0f)
        assertEquals(1f, SharedContainerMotion.baseAlpha(SharedContainerMotion.BaseEnd), 0f)
        for (i in 0..1000) {
            val p = i / 1000f
            if (SharedContainerMotion.pageAlpha(p) > 0f) assertEquals("p=$p", 1f, SharedContainerMotion.baseAlpha(p), 0f)
        }
    }

    @Test fun pageStaysVisibleUntilContainerNearlyCardSized() {
        // 返回倒放：进度 0.45 以上页面完整可见；只在最后 10% 交还卡片。
        assertEquals(1f, SharedContainerMotion.pageAlpha(.45f), 0f)
        assertEquals(0f, SharedContainerMotion.pageAlpha(.1f), 0f)
        for (i in 1..100) assertTrue(SharedContainerMotion.pageAlpha(i / 100f) >= SharedContainerMotion.pageAlpha((i - 1) / 100f))
    }

    @Test fun commitSpringKeepsPageForMostOfTheShrink() {
        // 预测性返回提交仍走 COUI 原样 spring(1, 400)（NavDisplay GESTURE_COMMIT_STIFFNESS）。sync17-c 页面只撑了约 80ms；
        // 现在从 1 缩到页面全透明（进度 0.1）约 195ms，期间页面完整可见到约 80ms（进度 0.45）。
        val s = spring(1f, 400f, ProgressThreshold).vectorize(conv)
        val a = AnimationVector1D(1f); val b = AnimationVector1D(0f); val v = AnimationVector1D(0f)
        fun pAt(ms: Long) = s.getValueFromNanos(ms * 1_000_000L, a, b, v).value
        val gone = (0..1000).first { SharedContainerMotion.pageAlpha(pAt(it.toLong())) <= 0f }
        assertTrue("页面在 ${gone}ms 才完全交还卡片", gone >= 180)
        val full = (0..1000).first { SharedContainerMotion.pageAlpha(pAt(it.toLong())) < 1f }
        assertTrue("页面完整可见到 ${full}ms", full >= 75)
    }

    @Test fun faceIsBackOnTheCardBeforeItFades() {
        // 海报层在可见（faceAlpha > 0）的末段已整张回到卡片海报上：进度 ≤ 0.1 时行程为 0。
        for (i in 0..100) {
            val p = i / 1000f
            assertEquals("p=$p", 0f, SharedContainerMotion.faceTravel(p), 0f)
        }
        val card = Rect(10f, 200f, 110f, 343f)
        val detail = Rect(16f, 80f, 136f, 240f)
        assertEquals(card, SharedContainerMotion.lerpRect(card, detail, SharedContainerMotion.faceTravel(.08f)))
        assertEquals(1f, SharedContainerMotion.faceTravel(SharedContainerMotion.FaceTravelEnd), 0f)
    }
}
