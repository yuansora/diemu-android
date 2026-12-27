package com.hongguo.android

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * sync17-c：单层容器变换（SharedContainer.kt）。容器、页面、海报层都由同一个进度在同一帧算出。
 */
class Sync17cContainerTest {
    private val card = Rect(24f, 300f, 520f, 1100f)
    private val full = Rect(0f, 0f, 1080f, 2400f)

    @Test fun containerStartsExactlyOnTheCardAndEndsFullScreen() {
        assertEquals(card, SharedContainerMotion.lerpRect(card, full, 0f))
        assertEquals(full, SharedContainerMotion.lerpRect(card, full, 1f))
        // 中途单调地包住卡片（从卡片向整页长大，不会先缩再长、不会跑偏到卡片外侧另一边）。
        var prev = card
        for (i in 1..20) {
            val r = SharedContainerMotion.lerpRect(card, full, i / 20f)
            assertTrue(r.left <= prev.left && r.top <= prev.top && r.right >= prev.right && r.bottom >= prev.bottom)
            prev = r
        }
    }

    /**
     * d8 重写（按 sync17-d4/d6 现行设计）：起飞那一帧容器整体透明（containerAlpha 0）——画面就是列表里原样的卡片；
     * 海报层在卡片一端是满的（与卡片海报像素重合，角标不会一帧消失），容器 0 → 0.15 淡入。落定时海报层已交还详情海报。
     */
    @Test fun firstFrameDrawsNothingOverTheCard() {
        assertEquals(0f, SharedContainerMotion.containerAlpha(0f), 0f)
        assertEquals(0f, SharedContainerMotion.pageAlpha(0f), 0f)
        assertEquals(1f, SharedContainerMotion.containerAlpha(SharedContainerMotion.ContainerFadeEnd), 0f)
        assertEquals(1f, SharedContainerMotion.faceAlpha(0f), 0f)
        assertEquals(0f, SharedContainerMotion.faceAlpha(1f), 0f)
        assertEquals(1f, SharedContainerMotion.anchorAlpha(1f), 0f)
    }

    @Test fun samePosterIsNeverDrawnInTwoPlaces() {
        // 海报层还在路上（没贴到详情海报上）时，详情海报自己必须是隐去的。
        for (i in 0..1000) {
            val p = i / 1000f
            if (SharedContainerMotion.faceTravel(p) < 1f) assertEquals("p=$p", 0f, SharedContainerMotion.anchorAlpha(p), 0f)
        }
        assertEquals(1f, SharedContainerMotion.faceTravel(SharedContainerMotion.FaceTravelEnd), 0f)
    }

    /** d8 重写：海报层与详情海报从不同时可见——海报层在 0.4 前淡尽，详情海报 0.8 后才接回，中间由容器内容交叉淡变。 */
    @Test fun endCrossfadeIsComplementary() {
        for (i in 0..1000) {
            val p = i / 1000f
            val face = SharedContainerMotion.faceAlpha(p)
            val anchor = SharedContainerMotion.anchorAlpha(p)
            assertTrue("p=$p 两份海报同时可见", face == 0f || anchor == 0f)
        }
        assertEquals(0f, SharedContainerMotion.faceAlpha(.4f), 0f)
        assertEquals(0f, SharedContainerMotion.anchorAlpha(.8f), 0f)
    }

    /** d8 重写：海报层只在卡片一端（0.12 以下满），之后单调淡出、无回弹。 */
    @Test fun faceIsFullyOpaqueWhileTravelling() {
        assertEquals(1f, SharedContainerMotion.faceAlpha(.12f), 0f)
        var last = 1f
        for (i in 0..100) {
            val a = SharedContainerMotion.faceAlpha(i / 100f)
            assertTrue(a <= last + 1e-6f)
            last = a
        }
    }

    @Test fun fitRectMatchesContentScaleFit() {
        val box = Rect(0f, 0f, 70f, 100f)
        assertEquals(box, SharedContainerMotion.fitRect(700f, 1000f, box))
        val wide = SharedContainerMotion.fitRect(1000f, 1000f, box)
        assertEquals(70f, wide.width, 1e-4f)
        assertEquals(70f, wide.height, 1e-4f)
        assertEquals(box.center.y, wide.center.y, 1e-4f)
    }

    @Test fun onlyOnScreenCardsAreCandidates() {
        assertTrue(SharedContainerMotion.visibleIn(card, 1080f, 2400f))
        assertFalse("相邻 tab（横滑页）里同一部剧的卡片", SharedContainerMotion.visibleIn(card.translate(1080f, 0f), 1080f, 2400f))
        assertFalse(SharedContainerMotion.visibleIn(Rect(0f, 0f, 0f, 0f), 1080f, 2400f))
        assertTrue("窗口尺寸未知", SharedContainerMotion.visibleIn(card, 0f, 0f))
    }

    @Test fun disarmClearsStaleCardPosition() {
        SharedContainerOrigin.arm(dramaSharedKey("1"))
        SharedContainerOrigin.lastCardRect = card
        SharedContainerOrigin.disarmContainer()
        assertEquals(null, SharedContainerOrigin.armedKey)
        assertEquals(null, SharedContainerOrigin.lastCardRect)
        assertEquals(null, SharedContainerOrigin.cardRectNow(dramaSharedKey("1")))
    }
}
