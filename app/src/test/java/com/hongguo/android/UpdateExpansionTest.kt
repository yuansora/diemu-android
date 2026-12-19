package com.hongguo.android

import com.hongguo.android.UpdateExpansion.BackAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * sync9：更新卡展开 / 收起状态机（并行、可打断）。
 * 用一个最小“页面”模拟：expandRequested 是唯一可变状态，expansion 是动画当前值（测试里手动推进），
 * 其余全部由 UpdateExpansion 派生——与 UpdatePage 的接法一致。
 */
class UpdateExpansionTest {
    private class Page(var checking: Boolean = false, var found: Boolean = true, var videoDone: Boolean = false) {
        var expandRequested = false
        var expansion = 0f
        var menuOpen = false
        val target get() = UpdateExpansion.expandedTarget(expandRequested, checking)
        fun tapCard() { if (UpdateExpansion.onCardTap(target, checking) == true) expandRequested = true }
        fun back(): BackAction = UpdateExpansion.onBack(menuOpen, target).also {
            when (it) {
                BackAction.CloseMenu -> menuOpen = false
                BackAction.Collapse -> expandRequested = false
                BackAction.Leave -> Unit
            }
        }
    }

    @Test fun tapExpandsEverythingAtOnce_contentDoesNotWaitForAnimationOrVideo() {
        val p = Page(videoDone = false)
        p.tapCard()
        // 点下那一帧：目标已是展开，面板与资料区同时翻转（并行），不等 expansion、不等视频。
        assertTrue(p.target)
        assertEquals(0f, p.expansion)
        assertTrue(UpdateExpansion.panelVisible(p.target))
        assertFalse(UpdateExpansion.restVisible(p.target))
        assertEquals(3, UpdateExpansion.phase(p.target, p.found))
    }

    @Test fun backMidExpansionReversesImmediately() {
        val p = Page()
        p.tapCard(); p.expansion = .4f
        assertEquals(BackAction.Collapse, p.back())
        // 立即转向：目标回到卡片，内容目标同时翻回，进度保持当前值（由弹簧从 .4 带速度继续），不跳到 0 或 1。
        assertFalse(p.target)
        assertEquals(.4f, p.expansion)
        assertFalse(UpdateExpansion.panelVisible(p.target))
        assertTrue(UpdateExpansion.restVisible(p.target))
        assertEquals(1, UpdateExpansion.phase(p.target, p.found))
    }

    @Test fun tapMidCollapseReExpands() {
        val p = Page()
        p.tapCard(); p.expansion = 1f
        p.back(); p.expansion = .6f
        p.tapCard()
        assertTrue("收起途中点卡片要立刻转回展开", p.target)
    }

    @Test fun tapWhileExpandedIsIgnored_andCheckingBlocksTap() {
        val p = Page()
        p.tapCard(); p.expansion = .5f
        assertNull(UpdateExpansion.onCardTap(true, false))
        assertNull(UpdateExpansion.onCardTap(false, true))
    }

    @Test fun upToDateCardStillExpands() {
        val p = Page(found = false)
        p.tapCard()
        assertTrue(p.target)
        assertEquals(3, UpdateExpansion.phase(p.target, p.found))
        p.back()
        assertEquals(0, UpdateExpansion.phase(p.target, p.found))
    }

    @Test fun checkingCollapses() {
        val p = Page()
        p.tapCard(); p.expansion = 1f
        p.checking = true
        assertFalse(p.target)
    }

    @Test fun scrollOnlyWhenSettledAtTarget() {
        assertTrue(UpdateExpansion.scrollEnabled(false, 0f))
        assertTrue(UpdateExpansion.scrollEnabled(true, 1f))
        assertTrue(UpdateExpansion.scrollEnabled(true, .996f))
        assertFalse(UpdateExpansion.scrollEnabled(true, .5f))
        assertFalse(UpdateExpansion.scrollEnabled(false, .5f))
        // 被打断：进度在 1 但目标已翻回卡片 → 还没到位，锁滚动。
        assertFalse(UpdateExpansion.scrollEnabled(false, 1f))
        assertFalse(UpdateExpansion.scrollEnabled(true, 0f))
    }

    @Test fun fullBleedStillOnlyWhenExpandedSettledAndVideoDone() {
        assertFalse(UpdateExpansion.fullBleedStill(true, 1f, videoDone = false))
        assertFalse(UpdateExpansion.fullBleedStill(true, .7f, videoDone = true))
        assertTrue(UpdateExpansion.fullBleedStill(true, 1f, videoDone = true))
        // 收起一开始就交还视频层（停在最后一帧），不等进度。
        assertFalse(UpdateExpansion.fullBleedStill(false, 1f, videoDone = true))
    }

    @Test fun fadeEdgeCoversWholeTransitionBothWays() {
        assertFalse(UpdateExpansion.fadeEdge(false, 0f))
        assertTrue(UpdateExpansion.fadeEdge(true, 0f))
        assertTrue(UpdateExpansion.fadeEdge(false, .3f))
        assertTrue(UpdateExpansion.fadeEdge(true, 1f))
    }

    @Test fun backOrder_menuThenCollapseThenLeave() {
        val p = Page()
        p.tapCard(); p.menuOpen = true
        assertEquals(BackAction.CloseMenu, p.back())
        assertEquals(BackAction.Collapse, p.back())
        assertEquals(BackAction.Leave, p.back())
    }

    @Test fun rapidTogglingNeverRestartsFromAnEnd() {
        val p = Page()
        var progress = 0f
        repeat(6) { i ->
            if (i % 2 == 0) p.tapCard() else p.back()
            // 模拟每次切换前动画只走了一部分：进度在状态机里从不被重置。
            progress += if (p.target) .25f else -.1f
            p.expansion = progress.coerceIn(0f, 1f)
            assertEquals(p.expansion, progress.coerceIn(0f, 1f))
            assertFalse(UpdateExpansion.isSettled(p.target, p.expansion) && p.expansion in .01f..0.99f)
        }
    }

    @Test fun sharedCornerRadiusMatchesOnBothSides() {
        val card = androidx.compose.ui.unit.Dp(20f)
        // 卡片停在列表 = 卡片圆角；页面停住 = 0；被盖住的卡片 / 未进场的页面 = 对方的值，两侧任一端点相同。
        assertEquals(card, sharedCornerRadius(isPage = false, visible = true, cardRadius = card))
        assertEquals(androidx.compose.ui.unit.Dp(0f), sharedCornerRadius(isPage = false, visible = false, cardRadius = card))
        assertEquals(androidx.compose.ui.unit.Dp(0f), sharedCornerRadius(isPage = true, visible = true, cardRadius = card))
        assertEquals(card, sharedCornerRadius(isPage = true, visible = false, cardRadius = card))
    }

    // sync10：面板只画在卡片视频层之内——展开途中、收起途中、手势中都裁，只有展开且到位时不裁。
    @Test fun panelIsClippedToCardEverywhereExceptSettledExpanded() {
        assertTrue("展开起步", UpdateExpansion.panelClipActive(true, 0f))
        assertTrue("展开途中", UpdateExpansion.panelClipActive(true, .6f))
        assertFalse("展开到位", UpdateExpansion.panelClipActive(true, 1f))
        assertTrue("收起一开始就裁（双层文字的复发点）", UpdateExpansion.panelClipActive(false, 1f))
        assertTrue("收起途中", UpdateExpansion.panelClipActive(false, .4f))
        assertTrue("预测性返回手势中（目标仍是展开、进度已离开 1）", UpdateExpansion.panelClipActive(true, .9f))
    }

    @Test fun backGestureFollowsFingerFromWhereverTheCardIs() {
        // 停在全屏时抓住：锚点 0，1:1 跟手。
        assertEquals(1f, UpdateExpansion.gestureExpansion(0f, 0f), 1e-4f)
        assertEquals(.75f, UpdateExpansion.gestureExpansion(0f, .25f), 1e-4f)
        // 展开动画进行到 0.8 时抓住：第一帧就是 0.8，不跳回 1。
        assertEquals(.8f, UpdateExpansion.gestureExpansion(.2f, 0f), 1e-4f)
        // 永远到不了完全收起（COUI MAX_FINGER_PROGRESS），提交后由弹簧收完。
        assertTrue(UpdateExpansion.gestureExpansion(0f, 1f) > 0f)
    }
}
