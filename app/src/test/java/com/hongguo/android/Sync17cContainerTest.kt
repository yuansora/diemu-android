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

    @Test fun firstFrameDrawsNothingOverTheCard() {
        // 起飞那一帧：页面透明度 0、海报层透明度 0——画面就是列表里原样的卡片，没有黑块。
        assertEquals(0f, SharedContainerMotion.pageAlpha(0f), 0f)
        assertEquals(0f, SharedContainerMotion.faceAlpha(0f), 0f)
        // 落定那一帧：海报层已经完全交还给详情页自己的海报。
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

    @Test fun endCrossfadeIsComplementary() {
        // 0.8 → 1：海报层与详情海报在同一位置交叉淡化，合计始终 1（不透出底下、不叠成更亮）。
        for (i in 0..20) {
            val p = .8f + i * .01f
            assertEquals(1f, SharedContainerMotion.faceAlpha(p) + SharedContainerMotion.anchorAlpha(p), 1e-4f)
        }
    }

    @Test fun faceIsFullyOpaqueWhileTravelling() {
        assertEquals(1f, SharedContainerMotion.faceAlpha(.3f), 0f)
        assertEquals(1f, SharedContainerMotion.faceAlpha(.6f), 0f)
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
