// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.height
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupSyncMotionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var document: Uri
    private val picker = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?,
            ) {
                check(contract is ActivityResultContracts.OpenDocument)
                dispatchResult(requestCode, document)
            }
        }
    }

    @Before fun showBackupPage() {
        // WebDavPrefs reads through applicationContext. Keep the real account out of the fixture.
        val context = object : ContextWrapper(compose.activity) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String?, mode: Int) =
                super.getSharedPreferences("backup_sync_motion_fixture", mode)
        }
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                AppOverlayHost {
                    CompositionLocalProvider(LocalContext provides context, LocalActivityResultRegistryOwner provides picker) {
                        BackupSyncScreen(onBack = {})
                    }
                }
            }
        }
    }

    private fun segment(label: String) = compose.onNode(
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
            hasAnyAncestor(hasTestTag("backup_segmented")) and
            (hasText(label) or hasAnyDescendant(hasText(label))),
    )

    @Test fun tappingSegmentsAnimatesTheCardHeightInBothDirections() {
        val card = compose.onNodeWithTag("backup_panel")
        fun height() = card.getUnclippedBoundsInRoot().height
        fun heightDuringSwitchTo(label: String) = try {
            compose.mainClock.autoAdvance = false
            segment(label).performClick()
            compose.mainClock.advanceTimeBy(96)
            height()
        } finally {
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
        }

        segment("本地备份").assertIsSelected()
        val local = height()
        val growing = heightDuringSwitchTo("WebDAV")
        segment("WebDAV").assertIsSelected()
        compose.onNodeWithTag("backup_export").assertDoesNotExist()
        compose.onNodeWithTag("webdav_url").assertExists()
        val remote = height()
        assertTrue("The card must expand, not jump to WebDAV", local < growing && growing < remote)

        val shrinking = heightDuringSwitchTo("本地备份")
        segment("本地备份").assertIsSelected()
        assertTrue("Returning must animate too", local < shrinking && shrinking < remote)
        assertEquals(local.value, height().value, 1f)
        compose.onNodeWithTag("webdav_url").assertDoesNotExist()
        val export = compose.onNodeWithTag("backup_export").getUnclippedBoundsInRoot()
        val importRow = compose.onNodeWithTag("backup_import").getUnclippedBoundsInRoot()
        assertTrue("AnimatedContent must not stack the action rows", export.bottom <= importRow.top)
    }

    @Test fun reversingMidAnimationSettlesOnTheOriginalPanel() {
        val panel = compose.onNodeWithTag("backup_panel")
        val initial = panel.getUnclippedBoundsInRoot().height
        try {
            compose.mainClock.autoAdvance = false
            segment("WebDAV").performClick()
            compose.mainClock.advanceTimeBy(96)
            assertTrue(panel.getUnclippedBoundsInRoot().height > initial)
            segment("本地备份").performClick()
        } finally {
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
        }
        segment("本地备份").assertIsSelected()
        assertEquals(initial.value, panel.getUnclippedBoundsInRoot().height.value, 1f)
        compose.onNodeWithTag("webdav_url").assertDoesNotExist()
        compose.onNodeWithTag("backup_import").assertExists()
    }

    @Test fun cancellingImportKeepsTheDialogUntilItsExitFinishes() {
        val file = File.createTempFile("empty-backup", ".json", compose.activity.cacheDir)
        try {
            file.writeText("{}")
            document = Uri.fromFile(file)
            compose.onNodeWithTag("backup_import").performClick()
            val confirm = compose.onNodeWithText("合并")
            confirm.assertExists()
            compose.mainClock.autoAdvance = false
            compose.onNodeWithText("取消").performClick()
            compose.mainClock.advanceTimeBy(64)
            confirm.assertExists()
            compose.mainClock.advanceTimeBy(500)
            confirm.assertDoesNotExist()
        } finally {
            compose.mainClock.autoAdvance = true
            file.delete()
        }
    }

    @Test fun draggingTheSelectedSegmentSwitchesBeforeReleaseAndKeepsTheDraft() {
        val track = compose.onNodeWithTag("backup_segmented")
        val origin = track.fetchSemanticsNode().boundsInRoot.topLeft
        val local = segment("本地备份")
        val remote = segment("WebDAV")
        val start = local.fetchSemanticsNode().boundsInRoot.center - origin
        val end = remote.fetchSemanticsNode().boundsInRoot.center - origin
        track.performTouchInput {
            down(start)
            moveTo(end)
        }
        try {
            remote.assertIsSelected()
        } finally {
            track.performTouchInput { up() }
        }

        remote.assertIsSelected()
        val url = compose.onNodeWithTag("webdav_url")
        val user = compose.onNodeWithTag("webdav_user")
        val draft = "https://example.invalid/draft"
        url.performTextInput(draft)
        user.performTextInput("tester")
        track.performTouchInput {
            down(end)
            moveTo(start)
            up()
        }
        local.assertIsSelected()
        url.assertDoesNotExist()
        remote.performClick()
        url.assertTextContains(draft)
        user.assertTextContains("tester")
    }
}
