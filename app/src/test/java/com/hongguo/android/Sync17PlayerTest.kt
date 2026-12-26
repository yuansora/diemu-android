package com.hongguo.android

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/** sync17 播放器手感：双击两侧跳转与累加、防误触、seek 登记防回弹、拖动预览、横竖屏归还。 */
class Sync17PlayerTest {

    private fun src(name: String): String =
        listOf(File("src/main/java/com/hongguo/android/$name"), File("app/src/main/java/com/hongguo/android/$name"))
            .first { it.exists() }.readText()

    // ---------- 10 / 11. 双击区域与防误触 ----------

    @Test
    fun doubleTapSidesSeekMiddleToggles() {
        assertEquals(DoubleTapAction.REWIND, doubleTapAction(DoubleTapPoint(0.1f, 0.5f, false)))
        assertEquals(DoubleTapAction.FORWARD, doubleTapAction(DoubleTapPoint(0.9f, 0.5f, false)))
        assertEquals(DoubleTapAction.TOGGLE, doubleTapAction(DoubleTapPoint(0.5f, 0.5f, false)))
    }

    @Test
    fun doubleTapGuardBandsAndSystemEdgeNeverSeek() {
        assertEquals(DoubleTapAction.TOGGLE, doubleTapAction(DoubleTapPoint(0.1f, 0.1f, false)))
        assertEquals(DoubleTapAction.TOGGLE, doubleTapAction(DoubleTapPoint(0.9f, 0.9f, false)))
        assertEquals(DoubleTapAction.TOGGLE, doubleTapAction(DoubleTapPoint(0.02f, 0.5f, true)))
        assertEquals(DoubleTapAction.TOGGLE, doubleTapAction(DoubleTapPoint(0.98f, 0.5f, true)))
        // Just inside the 15% bands still seeks.
        assertEquals(DoubleTapAction.REWIND, doubleTapAction(DoubleTapPoint(0.1f, 0.16f, false)))
    }

    @Test
    fun sameSideTapsAccumulateFromLastTarget() {
        val acc = DoubleTapSeekAccumulator(stepMs = 10_000, windowMs = 900)
        assertEquals(60_000L, acc.next(true, 50_000, 600_000, nowMs = 0))
        // Player still reports the old position (seek not landed) – base is the last target, not 50s.
        assertEquals(70_000L, acc.next(true, 50_000, 600_000, nowMs = 500))
        assertEquals(80_000L, acc.next(true, 50_400, 600_000, nowMs = 1_200))
        assertEquals(30_000L, acc.streakDeltaMs)
        assertTrue(acc.continuing(true, 1_500))
        assertFalse(acc.continuing(false, 1_500))
    }

    @Test
    fun switchingSideOrTimeoutRestartsFromCurrentAndClamps() {
        val acc = DoubleTapSeekAccumulator(stepMs = 10_000, windowMs = 900)
        acc.next(true, 50_000, 600_000, nowMs = 0)
        assertEquals(42_000L, acc.next(false, 52_000, 600_000, nowMs = 300))
        assertEquals(-10_000L, acc.streakDeltaMs)
        assertEquals(20_000L, acc.next(false, 30_000, 600_000, nowMs = 5_000))
        assertEquals(0L, acc.next(false, 4_000, 600_000, nowMs = 10_000))
        // Never past the end (one second before it, like the drag seek).
        assertEquals(599_000L, acc.next(true, 595_000, 600_000, nowMs = 20_000))
    }

    @Test
    fun doubleTapIsWiredWithoutTouchingHoldAndSwipeLock() {
        val layer = src("PlayerInteractionLayer.kt")
        assertTrue(layer.contains("onDoubleTap: ((DoubleTapPoint) -> Unit)?"))
        assertTrue(layer.contains("inSystemEdge = x < currentSystemEdges.first"))
        // Long press 2× is still in the same detector.
        assertTrue(layer.contains("withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis)"))
        val screen = src("EpisodePlayerScreen.kt")
        assertEquals(2, Regex("onDoubleTap = onVideoDoubleTap").findAll(screen).count())
        assertEquals(2, Regex("onHoldSwipeDown = toggleSpeedLock").findAll(screen).count())
        assertTrue(screen.contains("DoubleTapAction.TOGGLE -> togglePlaybackFromVideo()"))
    }

    // ---------- 12. seek 登记 ----------

    @Test
    fun latchHoldsTargetUntilPlayerCatchesUp() {
        val latch = SeekTargetLatch(toleranceMs = 1_200, timeoutMs = 2_500)
        assertEquals(5_000L, latch.resolve(5_000, nowMs = 0))
        latch.register(90_000, nowMs = 0)
        // Stale report from before the seek: keep showing the target.
        assertEquals(90_000L, latch.resolve(5_350, nowMs = 100))
        assertEquals(90_000L, latch.pendingTarget())
        // Caught up: hand back to the player and clear.
        assertEquals(89_500L, latch.resolve(89_500, nowMs = 400))
        assertNull(latch.pendingTarget())
    }

    @Test
    fun latchGivesUpAfterTimeoutAndBumpsRevision() {
        val latch = SeekTargetLatch(toleranceMs = 1_200, timeoutMs = 2_500)
        val before = latch.revision
        latch.register(90_000, nowMs = 0)
        assertEquals(before + 1, latch.revision)
        assertEquals(5_000L, latch.resolve(5_000, nowMs = 3_000))
        assertNull(latch.pendingTarget())
    }

    @Test
    fun everySeekRegistersAndProgressSnaps() {
        val screen = src("EpisodePlayerScreen.kt")
        // Seek bar release, picture drag release and double tap all register before seeking.
        assertTrue(Regex("seekLatch.register\\(target\\)").findAll(screen).count() >= 3)
        assertTrue(screen.contains("seekLatch.resolve(reported)"))
        assertTrue(screen.contains("smoothPosition.snapTo(target)"))
    }

    // ---------- 13. 拖动预览 ----------

    @Test
    fun pictureDragScrubsLatestFrameAndRestoresOnCancel() {
        val screen = src("EpisodePlayerScreen.kt")
        assertTrue(screen.contains("if (!player.isScrubbingModeEnabled) player.setScrubbingModeEnabled(true)"))
        assertTrue(screen.contains("p.isScrubbingModeEnabled }?.seekTo(it)"))
        assertTrue(screen.contains("it.isScrubbingModeEnabled }?.setScrubbingModeEnabled(false)"))
        assertTrue(screen.contains("playback.player?.takeIf { !it.isReleased }?.seekTo(from)"))
        // The picture keeps its last frame between seeks.
        assertTrue(screen.contains("keepContentOnReset = true"))
    }

    // ---------- 14. 横竖屏 ----------

    @Test
    fun orientationGuardKeepsFirstBaselineAcrossOverlappingPlayers() {
        PlayerOrientationGuard.resetForTest()
        PlayerOrientationGuard.acquire(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
        // The second player composes while the first is still in landscape.
        PlayerOrientationGuard.acquire(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
        assertNull(PlayerOrientationGuard.release())
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, PlayerOrientationGuard.release())
        assertNull(PlayerOrientationGuard.release())
        PlayerOrientationGuard.resetForTest()
    }

    @Test
    fun playerLandscapeIsNeverTakenAsTheAppsOrientation() {
        PlayerOrientationGuard.resetForTest()
        PlayerOrientationGuard.acquire(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, PlayerOrientationGuard.release())
        PlayerOrientationGuard.acquire(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT, PlayerOrientationGuard.release())
        PlayerOrientationGuard.resetForTest()
    }

    @Test
    fun playerDisposalGoesThroughTheGuard() {
        val screen = src("EpisodePlayerScreen.kt")
        assertTrue(screen.contains("PlayerOrientationGuard.acquire(activity.requestedOrientation)"))
        assertTrue(screen.contains("PlayerOrientationGuard.release()?.let { PlayerOrientationGuard.restore(activity, it) }"))
        assertFalse(screen.contains("onDispose { activity.requestedOrientation = original }"))
    }
}
