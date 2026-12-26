package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** sync17 播放器（用户 17:44）：单击立即响应、进度补间、横屏 IntentSlider、tnum、手势拖动出画面、统一提示胶囊、遮罩、长按调速。 */
class Sync17PlayerFeelTest {

    private fun src(name: String): String =
        listOf(File("src/main/java/com/hongguo/android/$name"), File("app/src/main/java/com/hongguo/android/$name"))
            .first { it.exists() }.readText()

    // ---------- 1. 单击立即响应 ----------

    @Test
    fun secondTapInSameZoneWithinTimeoutIsDoubleTap() {
        val first = TapRecord(100f, 500f, 1_000, DoubleTapAction.FORWARD)
        assertTrue(completesDoubleTap(first, 120f, 520f, 1_200, DoubleTapAction.FORWARD, 300, 40, 100f))
        // Too late, too soon, other zone, too far.
        assertFalse(completesDoubleTap(first, 120f, 520f, 1_400, DoubleTapAction.FORWARD, 300, 40, 100f))
        assertFalse(completesDoubleTap(first, 120f, 520f, 1_020, DoubleTapAction.FORWARD, 300, 40, 100f))
        assertFalse(completesDoubleTap(first, 120f, 520f, 1_200, DoubleTapAction.TOGGLE, 300, 40, 100f))
        assertFalse(completesDoubleTap(first, 260f, 520f, 1_200, DoubleTapAction.FORWARD, 300, 40, 100f))
        assertFalse(completesDoubleTap(null, 120f, 520f, 1_200, DoubleTapAction.FORWARD, 300, 40, 100f))
    }

    @Test
    fun tapFiresOnReleaseWithoutWaitingAndDoubleTapRevertsIt() {
        val layer = src("PlayerInteractionLayer.kt")
        assertFalse(layer.contains("detectTapGestures("))
        assertTrue(layer.contains("waitForUpOrCancellation()"))
        // The tap callback runs on release, before any double-tap timeout.
        val tapAt = layer.indexOf("currentTap(point.x)")
        val doubleAt = layer.indexOf("currentDoubleTap?.invoke(point)")
        assertTrue(tapAt > 0 && doubleAt > 0)
        assertFalse(layer.contains("delay(viewConfiguration.doubleTapTimeoutMillis"))
        val screen = src("EpisodePlayerScreen.kt")
        assertTrue(screen.contains("val onVideoTap: (Float) -> Unit = { cleanScreen = !cleanScreen }"))
        // A confirmed double tap first undoes the tap's toggle.
        val revert = screen.indexOf("// 第一下已经立即切了清屏；判定为双击后先切回去，再做双击动作。")
        assertTrue(revert > 0 && screen.indexOf("cleanScreen = !cleanScreen", revert) < screen.indexOf("when (doubleTapAction(point))", revert))
    }

    // ---------- 2. 进度补间 ----------

    @Test
    fun onlySmallForwardStepsGlideAtPollPace() {
        assertEquals(350, progressGlideMillis(10_000f, 10_350f))
        // 2× and 3× ticks still glide over one poll interval: continuous, no stop-start.
        assertEquals(350, progressGlideMillis(10_000f, 10_700f))
        assertEquals(350, progressGlideMillis(10_000f, 11_050f))
        assertNull(progressGlideMillis(10_000f, 9_000f))
        assertNull(progressGlideMillis(10_000f, 10_000f))
        assertNull(progressGlideMillis(10_000f, 40_000f))
    }

    @Test
    fun progressIsReadOnlyInLeaves() {
        val screen = src("EpisodePlayerScreen.kt")
        val transport = screen.substring(screen.indexOf("private fun PlayerTransportControls("))
        assertFalse(transport.contains("animateFloatAsState("))
        assertFalse(transport.contains("val smoothPositionMs = smoothPosition.value"))
        assertTrue(transport.contains("PlayerSeekBar(value = fractionProvider, bufferedFraction = bufferedProvider"))
        assertTrue(transport.contains("PlayerRollingClock(positionProvider, duration,"))
        assertTrue(screen.contains("derivedStateOf { (latest() / 1000).coerceAtLeast(0) }"))
        assertTrue(transport.contains("snapshotFlow { seekLatch.revision to playback.positionMs }"))
    }

    // ---------- 3 / 4. 横屏 IntentSlider、等宽数字 ----------

    @Test
    fun landscapeUsesCouiIntentSliderToo() {
        val controls = src("PlayerControls.kt")
        assertFalse(controls.contains("        Slider(\n"))
        assertTrue(controls.contains("IntentSlider("))
        assertTrue(controls.contains("followSystemTheme = false"))
        val screen = src("EpisodePlayerScreen.kt")
        assertFalse(screen.contains("val mediaState = if (landscape) null else"))
    }

    @Test
    fun playerTimesUseTabularFigures() {
        val screen = src("EpisodePlayerScreen.kt")
        assertTrue(screen.contains("fontFeatureSettings = \"tnum\""))
        assertTrue(Regex("bodyXS\\.tabular\\(\\)").findAll(screen).count() >= 2)
        val osd = src("PlayerOsd.kt")
        assertEquals(2, Regex("fontFeatureSettings = \"tnum\"").findAll(osd).count())
    }

    // ---------- 5. 手势拖进度出画面 ----------

    @Test
    fun gestureSeekUsesScrubbingLikeTheBar() {
        val screen = src("EpisodePlayerScreen.kt")
        val drag = screen.substring(screen.indexOf("val seekDrag: (SeekDragPhase, Float) -> Boolean"))
        assertTrue(drag.contains("player.setScrubbingModeEnabled(true)"))
        assertTrue(drag.contains("?.seekTo(it)"))
    }

    // ---------- 6. 统一提示胶囊 ----------

    @Test
    fun allPlayerHintsShareOneSurface() {
        val screen = src("EpisodePlayerScreen.kt")
        listOf("player_hold_speed", "player_notice", "player_seek_preview", "player_drag_seek").forEach {
            assertTrue(it, screen.contains("PlayerOsdPill(Modifier.testTag(\"$it\"))") ||
                screen.contains("PlayerOsdPill(modifier.testTag(\"$it\"))"))
        }
        assertFalse(screen.contains("clip(RoundedCornerShape(50)).background(PlayerPanelColor.copy(alpha = .85f))"))
        assertTrue(src("PlayerGestures.kt").contains(".playerOsdSurface()"))
    }

    // ---------- 7. 遮罩 ----------

    @Test
    fun scrimsScaleWithScreenAndKeepTheMiddleClear() {
        for (landscape in listOf(false, true)) {
            val top = playerTopScrim(landscape)
            val bottom = playerBottomScrim(landscape)
            assertTrue(top.heightFraction in .19f..0.26f)
            assertTrue(bottom.heightFraction in .30f..0.43f)
            assertTrue(bottom.maxAlpha >= .7f)
            assertTrue(top.heightFraction + bottom.heightFraction < .7f)
        }
        val stops = playerScrimStops(.8f)
        assertEquals(0f, stops.first().second)
        assertEquals(.8f, stops.last().second, 0.0001f)
        assertTrue(stops.zipWithNext().all { (a, b) -> b.first > a.first && b.second >= a.second })
        // The inner 40% stays light.
        assertTrue(stops.first { it.first == .4f }.second <= .8f * .3f + 0.0001f)
    }

    // ---------- 长按调速 ----------

    @Test
    fun speedRailStepsThroughMenuSpeedsAndClamps() {
        val start = PlaybackSpeeds.indexOf(2f)
        assertEquals(start, speedRailIndex(start, 20f, 36f, PlaybackSpeeds.size))
        assertEquals(start + 1, speedRailIndex(start, 40f, 36f, PlaybackSpeeds.size))
        assertEquals(start - 2, speedRailIndex(start, -75f, 36f, PlaybackSpeeds.size))
        assertEquals(PlaybackSpeeds.lastIndex, speedRailIndex(start, 9_999f, 36f, PlaybackSpeeds.size))
        assertEquals(0, speedRailIndex(start, -9_999f, 36f, PlaybackSpeeds.size))
    }

    @Test
    fun holdSlideAdjustsSpeedInsteadOfSeekingAndLockKeepsChosenSpeed() {
        val layer = src("PlayerInteractionLayer.kt")
        assertTrue(layer.contains("val portraitSeek = !speedRail && !hasLandscapeGestures && onSeekDrag != null"))
        assertTrue(layer.contains("currentHoldSlide?.invoke(0f)"))
        val screen = src("EpisodePlayerScreen.kt")
        assertEquals(2, Regex("onHoldSlide = onHoldSlide").findAll(screen).count())
        assertTrue(screen.contains("model.togglePlaybackSpeedLock(activeVideo.requestId, holdSpeedOverride)"))
        assertTrue(screen.contains("CouiHapticEffect.SteppingShort"))
        // Swipe-down lock stays.
        assertEquals(2, Regex("onHoldSwipeDown = toggleSpeedLock").findAll(screen).count())
    }
}
