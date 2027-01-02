// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.android.plugin.DetailSchedule
import com.hongguo.android.plugin.PluginCinemaDetail
import io.github.suqi8.coui.kmp.layout.BottomSheetDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DetailActionsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun detail(
        roads: List<String> = emptyList(),
        onRoad: (Int) -> Unit = {},
        refresh: (() -> Unit)? = null,
        schedule: DetailSchedule? = null,
        addChase: (() -> Unit)? = null,
        episodes: List<String> = emptyList(),
    ) {
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                AppOverlayHost {
                    PluginCinemaDetail(
                        title = "测试剧集", image = "", meta = emptyList(), secondary = null,
                        playLabel = "播放", playEnabled = false, playLoading = false,
                        onPlay = {}, onBack = {}, summary = null,
                        roads = roads, selectedRoad = 0, onRoad = onRoad, onRefresh = refresh,
                        episodes = episodes, currentEpisode = null, onEpisode = {},
                        schedule = schedule, onAddChase = addChase,
                    )
                }
            }
        }
    }

    @Test fun calendarStaysAnchoredWhilePulledUpAndDismissesOnDragDown() {
        detail(schedule = DetailSchedule.tmdb("2027-01-10", "第 6 集"))
        checkSheetDrag("detail_calendar_button", "detail_calendar_card")
    }

    @Test fun episodeListStaysAnchoredWhilePulledUpAndDismissesOnDragDown() {
        // Two items leave room to pull up; non-numbered labels avoid remote still lookups.
        detail(episodes = listOf("上篇", "下篇"))
        checkSheetDrag("detail_view_all", "plugin_episode_all")
    }

    private fun checkSheetDrag(entryTag: String, sheetTag: String) {
        compose.onNodeWithTag("plugin_detail").performScrollToNode(hasTestTag(entryTag))
        compose.onNodeWithTag(entryTag).touchClick()
        val root = compose.onRoot()
        val sheet = compose.onNodeWithTag(sheetTag).assertIsDisplayed()
        val screen = root.fetchSemanticsNode().boundsInRoot
        val rest = sheet.fetchSemanticsNode().boundsInRoot
        // Both tagged containers run from just below the handle to the panel's bottom.
        // Drag the handle itself: a list can consume the upward gesture without moving the panel.
        val handle = with(compose.density) {
            rest.topCenter - Offset(0f, BottomSheetDefaults.DragHandleShownHeight.toPx() / 2f)
        }

        fun dragAndHold(deltaY: Float, checkHeld: (Rect) -> Unit) {
            root.performTouchInput {
                down(handle)
                repeat(8) { moveBy(Offset(0f, deltaY / 8f)) }
            }
            try {
                // Releasing first would let COUI spring back and hide the gap.
                compose.waitForIdle()
                checkHeld(sheet.fetchSemanticsNode().boundsInRoot)
            } finally {
                root.performTouchInput { up() }
            }
        }

        dragAndHold(-handle.y * .8f) { held ->
            // COUI centers floating panels on wide windows instead of docking them.
            val expectedBottom = with(compose.density) {
                if (screen.width.toDp() < BottomSheetDefaults.LargeScreenWidthThreshold) screen.bottom else rest.bottom
            }
            assertEquals("$sheetTag left a gap at the bottom", expectedBottom, held.bottom, 1f)
            assertEquals("$sheetTag moved up while held", rest.top, held.top, 1f)
        }
        sheet.assertIsDisplayed()
        dragAndHold((screen.bottom - handle.y) * .8f) { held ->
            assertTrue("$sheetTag must follow a downward drag", held.top > rest.top)
        }
        sheet.assertDoesNotExist()
    }

    @Test fun touchingMenuRowsSwitchesRoadAndRefreshesExactlyOnce() {
        val selected = mutableListOf<Int>()
        var refreshed = 0
        detail(listOf("A 线", "B 线"), onRoad = { selected += it }, refresh = { refreshed++ })
        compose.onNodeWithTag("detail_calendar_button").assertDoesNotExist()
        compose.onNodeWithTag("detail_more").touchClick()
        compose.menuRow(compose.activity.getString(R.string.detail_switch_road)).touchClick()
        compose.onNodeWithText("B 线").touchClick()
        compose.runOnIdle { assertEquals(listOf(1), selected) }
        compose.onNodeWithTag("detail_more").touchClick()
        compose.menuRow(compose.activity.getString(R.string.detail_refresh_source)).touchClick()
        compose.onNodeWithTag("detail_more_menu").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, refreshed) }
    }

    @Test fun noInapplicableActionsAndNoDuplicateCalendarInMenu() {
        var added = 0
        detail(roads = listOf("唯一线路"), schedule = DetailSchedule.tmdb("2027-01-10", "第 6 集"), addChase = { added++ })
        compose.onNodeWithTag("detail_more").touchClick()
        compose.menuRow("追更日历").assertDoesNotExist()
        compose.menuRow(compose.activity.getString(R.string.detail_switch_road)).assertDoesNotExist()
        compose.menuRow(compose.activity.getString(R.string.detail_refresh_source)).assertDoesNotExist()
        compose.menuRow(compose.activity.getString(R.string.detail_copy_title)).touchClick()
        compose.onNodeWithTag("detail_more_menu").assertDoesNotExist()
        compose.onNodeWithTag("detail_calendar_button").performScrollTo().touchClick()
        compose.onNodeWithText("第 6 集").assertExists()
        compose.onNodeWithTag("calendar_add_chase").performScrollTo().touchClick()
        compose.runOnIdle { assertEquals(1, added) }
        compose.onNodeWithTag("calendar_close").performScrollTo().touchClick()
        compose.onNodeWithTag("detail_calendar_card").assertDoesNotExist()
    }
}
