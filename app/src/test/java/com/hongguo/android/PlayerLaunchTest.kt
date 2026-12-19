package com.hongguo.android

import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** sync9（方案 a）：继续追剧卡片 → 播放页 的容器变换：登记 / 武装规则与进度 → 播放器透明度的关系。 */
class PlayerLaunchTest {
    private val card = DramaCard("7300000000000000001", "甲", "https://example.invalid/p.jpg", 80, "")

    @After fun reset() = PlayerLaunchOrigin.disarm()

    @Test fun armsOnlyTheOfferedCard() {
        PlayerLaunchOrigin.offer(card, LaunchAnchor(), 20.dp, squircle = true)
        assertTrue(PlayerLaunchOrigin.armOffered(card.id))
        assertEquals(card.id, PlayerLaunchOrigin.cardId)
        assertEquals(card.cover, PlayerLaunchOrigin.cover)
        assertEquals(20.dp, PlayerLaunchOrigin.cornerRadius)
    }

    @Test fun otherCardOrNoOfferFallsBackToDefaultTransition() {
        PlayerLaunchOrigin.offer(card, LaunchAnchor(), 8.dp, squircle = false)
        assertFalse(PlayerLaunchOrigin.armOffered("other"))
        assertNull(PlayerLaunchOrigin.cardId)
        // 登记只用一次：同一个登记不能被下一次打开（比如从别处进同一部剧）误用。
        PlayerLaunchOrigin.offer(card, LaunchAnchor(), 8.dp, squircle = false)
        assertTrue(PlayerLaunchOrigin.armOffered(card.id))
        PlayerLaunchOrigin.disarm()
        assertFalse(PlayerLaunchOrigin.armOffered(card.id))
    }

    @Test fun playerRevealsOnlyAfterContainerIsFull_notTiedToFirstFrame() {
        assertFalse(PlayerLaunchMotion.canReveal(open = true, playerShown = true, progress = .6f))
        assertFalse("播放器还没出来（详情还在取）就不淡入", PlayerLaunchMotion.canReveal(open = true, playerShown = false, progress = 1f))
        assertTrue(PlayerLaunchMotion.canReveal(open = true, playerShown = true, progress = 1f))
        assertFalse("返回途中不再淡入", PlayerLaunchMotion.canReveal(open = false, playerShown = true, progress = 1f))
    }

    @Test fun predictiveBackFollowsCouiCloseCurveAndFadesPlayerFirst() {
        assertEquals(1f, PlayerLaunchMotion.gestureProgress(0f), 1e-4f)
        assertEquals(0f, PlayerLaunchMotion.gestureProgress(1f), 1e-4f)
        var last = 1f
        for (i in 1..20) {
            val p = PlayerLaunchMotion.gestureProgress(i / 20f)
            assertTrue("手势越拖进度越小（单调）", p <= last)
            last = p
        }
        assertEquals(1f, PlayerLaunchMotion.gestureReveal(1f), 1e-4f)
        assertEquals(0f, PlayerLaunchMotion.gestureReveal(.8f), 1e-4f)
        assertEquals(.5f, PlayerLaunchMotion.gestureReveal(.9f), 1e-4f)
    }

    @Test fun cornerGoesFromCardRadiusToZero() {
        assertEquals(20.dp, PlayerLaunchMotion.cornerRadius(20.dp, 0f))
        assertEquals(10.dp, PlayerLaunchMotion.cornerRadius(20.dp, .5f))
        assertEquals(0.dp, PlayerLaunchMotion.cornerRadius(20.dp, 1f))
    }

    @Test fun treeUnderneathKeepsDrawingUntilPlayerIsOpaque() {
        assertTrue(PlayerLaunchMotion.playerCovers(launchManaged = false, reveal = 0f))
        assertFalse(PlayerLaunchMotion.playerCovers(launchManaged = true, reveal = .5f))
        assertTrue(PlayerLaunchMotion.playerCovers(launchManaged = true, reveal = 1f))
    }
}
