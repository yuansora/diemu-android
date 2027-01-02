// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StorageSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun showCache(
        downloading: Boolean = false,
        measure: suspend () -> CacheSnapshot,
        clear: suspend (CacheCategory?, Boolean) -> CacheSnapshot = { _, _ -> error("Unexpected clear") },
    ) {
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                AppOverlayHost {
                    SettingsPage(title = stringResource(R.string.storage_title), onBack = {}, tag = "storage_screen") {
                        CacheUsageGroups(downloading, measure, clear)
                    }
                }
            }
        }
    }

    private fun assertUnknownSize() {
        compose.onAllNodesWithText("0 B", substring = true, useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithText("已清", substring = true, useUnmergedTree = true).assertCountEquals(0)
        for (id in listOf(R.string.storage_empty, R.string.storage_none)) {
            compose.onAllNodesWithText(compose.activity.getString(id), useUnmergedTree = true).assertCountEquals(0)
        }
    }

    private fun categoryButton(key: String) = compose.onNode(
        hasAnyAncestor(hasTestTag("storage_clear_$key")) and hasClickAction(),
        useUnmergedTree = true,
    )

    @Test fun pendingAndFailedMeasurementsNeverReportAnEmptyCache() {
        val first = CompletableDeferred<CacheSnapshot>()
        var attempts = 0
        showCache(measure = { if (++attempts == 1) first.await() else CacheSnapshot(apiBytes = 2048) })
        assertUnknownSize()
        compose.onNodeWithTag("storage_total").assertTextEquals(compose.activity.getString(R.string.storage_measuring))
        compose.onNodeWithTag("storage_clear_all").assertIsNotEnabled()
        categoryButton("api").assertIsNotEnabled()

        first.completeExceptionally(IOException())
        compose.onNodeWithTag("storage_retry").assertIsEnabled()
        compose.onNodeWithTag("storage_total").assertTextEquals(compose.activity.getString(R.string.storage_unknown))
        assertUnknownSize()
        compose.onNodeWithTag("storage_retry").performClick()
        compose.onNodeWithTag("storage_total").assertTextEquals("2 KB")
        compose.onNodeWithTag("storage_clear_all").assertIsEnabled()
    }

    @Test fun anEmptyResultIsShownOnlyAfterClearingFinishes() {
        val cleared = CompletableDeferred<CacheSnapshot>()
        showCache(measure = { CacheSnapshot(imageBytes = 4096) }) { _, _ -> cleared.await() }
        val clearAll = compose.onNodeWithTag("storage_clear_all")
        clearAll.assertIsEnabled().performClick()
        clearAll.assertIsNotEnabled()
        compose.onNodeWithTag("storage_total").assertTextEquals("4 KB")

        cleared.complete(CacheSnapshot())
        compose.onNodeWithTag("storage_total").assertTextEquals("0 B")
        clearAll.assertIsNotEnabled()
        compose.onNodeWithText(compose.activity.getString(R.string.storage_empty)).assertExists()
        compose.onNodeWithText(compose.activity.getString(R.string.storage_released, "4 KB")).assertExists()
    }

    @Test fun updateInProgressIsExcludedFromClearableBytes() {
        showCache(downloading = true, measure = { CacheSnapshot(apiBytes = 512, updatesBytes = 1024) }) { _, allowUpdates ->
            check(!allowUpdates)
            CacheSnapshot(updatesBytes = 1024)
        }
        val clearAll = compose.onNodeWithTag("storage_clear_all")
        clearAll.assertIsEnabled().performClick()
        compose.onNodeWithTag("storage_total").assertTextEquals("1 KB")
        clearAll.assertIsNotEnabled()
        compose.onNodeWithText(compose.activity.getString(R.string.storage_update_in_progress)).assertExists()
        compose.onAllNodesWithText("缓存已清空", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun interruptedCleanupRemeasuresInsteadOfRepeatingTheDeletion() {
        var attempts = 0
        var clears = 0
        showCache(measure = { CacheSnapshot(imageBytes = if (++attempts == 1) 4096 else 2048) }) { _, _ ->
            clears++
            throw IOException()
        }
        compose.onNodeWithTag("storage_clear_all").performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.storage_clear_failed)).assertExists()
        assertUnknownSize()
        compose.onNodeWithTag("storage_retry").performClick()
        compose.onNodeWithTag("storage_total").assertTextEquals("2 KB")
        compose.runOnIdle { check(clears == 1) }
    }

    @Test fun categoryReportsOnlyTheSpaceActuallyReleasedInThatCategory() {
        showCache(measure = { CacheSnapshot(imageBytes = 4096, apiBytes = 1024) }) { category, _ ->
            check(category == CacheCategory.IMAGE)
            CacheSnapshot(imageBytes = 3072, apiBytes = 2048)
        }
        categoryButton("image").performScrollTo().performClick()
        compose.onNodeWithTag("storage_total").assertTextEquals("5 KB")
        compose.onNodeWithText(compose.activity.getString(R.string.storage_released, "1 KB")).assertExists()
        categoryButton("image").assertIsEnabled()
    }

    @Test fun otherCategoryCanClearVideoWithoutTouchingAnActiveUpdate() {
        showCache(downloading = true, measure = { CacheSnapshot(mediaBytes = 4096, updatesBytes = 1024) }) { category, allowUpdates ->
            check(category == CacheCategory.OTHER && !allowUpdates)
            CacheSnapshot(updatesBytes = 2048)
        }
        categoryButton("other").performScrollTo().performClick()
        compose.onNodeWithTag("storage_total").assertTextEquals("2 KB")
        compose.onNodeWithText(compose.activity.getString(R.string.storage_released_except_update, "4 KB")).assertExists()
        categoryButton("other").assertIsNotEnabled()
        compose.onNodeWithTag("storage_clear_all").assertIsNotEnabled()
    }
}
