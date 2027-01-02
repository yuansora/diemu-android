package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.android.auth.DiemuSession
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MyPageFlowTest {
    @get:Rule(order = 0) val startup = startupLoginCompletedRule()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Test fun settingsReachesStorageAndWatchStatsClearWithoutChangingHistory() {
        compose.onNodeWithTag("nav_mine").performClick()
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val history = model.state.value.history
        // 第三十八轮（按 Capy 设置页重做「我的」）：黄圈里重复的区块从「我的」页移除（页面与数据本身保留）。
        compose.onNodeWithTag("my_watch_stats").assertDoesNotExist()
        compose.onNodeWithTag("my_favorites").assertDoesNotExist()
        compose.onNodeWithTag("my_history").assertDoesNotExist()
        compose.onNodeWithTag("my_continue_watching").assertDoesNotExist()
        compose.onNodeWithTag("my_general").performScrollTo().assertExists()
        compose.onNodeWithTag("my_feedback").assertDoesNotExist()
        compose.onNodeWithTag("my_share_app").assertDoesNotExist()
        compose.onNodeWithTag("my_github_star").assertDoesNotExist()
        compose.onNodeWithTag("my_contact").assertDoesNotExist()
        compose.onNodeWithTag("my_settings").assertDoesNotExist()
        // 新的「缓存」行 -> 存储设置页：清空观看统计仍可达。
        compose.onNodeWithTag("my_cache").performScrollTo().performClick()
        compose.onNodeWithTag("storage_screen").assertExists()
        compose.onNodeWithTag("storage_clear_watch_stats").performScrollTo().assertExists()
        compose.onNodeWithTag("coui_back").performClick()
        compose.onNodeWithTag("my_screen").assertExists()
        assertEquals(history, model.state.value.history)
    }

    @Test fun myPageOwnsHistoryUpdatesAndPersistentSettings() {
        lateinit var model: HongguoViewModel
        lateinit var updater: UpdateViewModel
        compose.runOnIdle {
            model = ViewModelProvider(compose.activity)[HongguoViewModel::class.java]
            updater = ViewModelProvider(compose.activity)[UpdateViewModel::class.java]
        }
        val originalAutoplay = model.state.value.autoPlayNext
        val originalPreload = model.state.value.preloadNext
        val originalRecommend = model.state.value.preloadRecommend
        val originalAutomatic = updater.state.value.automaticChecksEnabled
        val app = compose.activity.application
        val updatePreferences = app.getSharedPreferences("app_updates", 0)
        val originalBeta = updatePreferences.all["beta_updates"] as? Boolean
        try {
            compose.onNodeWithTag("update_check").assertDoesNotExist()
            compose.onNodeWithTag("nav_history").assertDoesNotExist()
            compose.onNodeWithTag("nav_mine").performClick()
            compose.onNodeWithTag("my_screen").assertExists()
            compose.onNodeWithText("看过").assertDoesNotExist()
            // 旧「我的收藏 / 观看历史」卡片已从「我的」页移除（入口在片单 / 观看 tab）。
            compose.onNodeWithTag("my_favorites").assertDoesNotExist()
            compose.onNodeWithTag("my_history").assertDoesNotExist()
            compose.onNodeWithTag("my_settings").assertDoesNotExist()
            compose.onNodeWithTag("my_general").performScrollTo().assertExists()
            compose.onNodeWithTag("my_downloads").performScrollTo().assertExists()
            compose.onNodeWithTag("my_playback").performScrollTo().performClick()
            compose.onNodeWithTag("playback_screen").assertExists()
            compose.onNodeWithTag("settings_autoplay").performScrollTo().performClick()
            compose.onNodeWithTag("settings_preload").performScrollTo().performClick()
            assertEquals(originalRecommend, model.state.value.preloadRecommend)
            compose.onNodeWithTag("settings_preload_recommend").performScrollTo().performClick()
            compose.onNodeWithTag("coui_back").performClick()
            compose.onNodeWithTag("my_screen").assertExists()
            // 「关于」只承载应用资料和许可；更新与渠道开关由独立页面承载。
            compose.onNodeWithTag("my_about").performScrollTo().performClick()
            compose.onNodeWithTag("settings_about_page").assertExists()
            compose.onNodeWithTag("my_privacy_about").assertExists()
            compose.onNodeWithTag("my_licenses_about").assertExists()
            compose.onNodeWithTag("update_page").assertDoesNotExist()
            compose.onNodeWithTag("coui_back").performClick()
            compose.onNodeWithTag("my_update").performScrollTo().performClick()
            compose.onNodeWithTag("update_page").assertExists()
            compose.onNodeWithTag("settings_about_page").assertDoesNotExist()
            compose.onNodeWithTag("settings_auto_update").assertDoesNotExist()
            compose.onNodeWithTag("update_more").performClick()
            compose.onNodeWithTag("settings_auto_update").performClick()
            val betaSwitch = compose.onNodeWithTag("settings_beta_updates")
            if (originalBeta == true) betaSwitch.assertIsOn().performClick()
            betaSwitch.assertIsOff().performClick().assertIsOn()
            assertEquals(!originalAutoplay, model.state.value.autoPlayNext)
            assertEquals(!originalPreload, model.state.value.preloadNext)
            assertEquals(!originalAutomatic, updater.state.value.automaticChecksEnabled)
            assertTrue(app.getSharedPreferences("hongguo_local", 0).edit().commit())
            assertTrue(updatePreferences.edit().commit())
            val store = ViewModelStore()
            try {
                compose.runOnIdle {
                    val factory = ViewModelProvider.AndroidViewModelFactory(app)
                    val fresh = ViewModelProvider(store, factory)[HongguoViewModel::class.java]
                    val freshUpdater = ViewModelProvider(store, factory)[UpdateViewModel::class.java]
                    assertEquals(!originalAutoplay, fresh.state.value.autoPlayNext)
                    assertEquals(!originalPreload, fresh.state.value.preloadNext)
                    assertEquals(!originalRecommend, fresh.state.value.preloadRecommend)
                    assertEquals(!originalAutomatic, freshUpdater.state.value.automaticChecksEnabled)
                    assertTrue(freshUpdater.state.value.betaUpdatesEnabled)
                }
            } finally { compose.runOnIdle { store.clear() } }
            compose.onNodeWithTag("update_page").assertExists()
            pressBack() // Close the options menu first.
            pressBack()
            compose.onNodeWithTag("my_screen").assertExists()
        } finally {
            compose.runOnIdle {
                updater.dismiss()
                updater.setAutomaticChecksEnabled(originalAutomatic)
                updater.setBetaUpdatesEnabled(originalBeta == true)
                if (originalBeta == null) updatePreferences.edit().remove("beta_updates").apply()
                model.setAutoPlayNext(originalAutoplay)
                model.setPreloadNext(originalPreload)
                model.setPreloadRecommend(originalRecommend)
            }
        }
    }
}

@RunWith(AndroidJUnit4::class)
class MyPageShortcutsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun clearWatchStatsRequiresConfirmationAndCanBeCancelled() {
        var clears = 0
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                ClearWatchStatsRow(enabled = true) { clears++ }
            }
        }
        val clear = compose.onNodeWithTag("storage_clear_watch_stats")
        clear.performClick()
        compose.onNodeWithText("取消").performClick()
        assertEquals(0, clears)
        clear.performClick()
        compose.onNodeWithTag("confirm_clear_watch_stats").performClick()
        assertEquals(1, clears)
    }

    @Test fun unifiedHistoryShowsCompletedEpisodesAndDismissesClearWhenOwnerChanges() {
        val card = DramaCard("800", "重逢", "", 6, "")
        val entry = LibraryEntry(card, episodeId = "83", episodeIndex = 3, completed = true)
        val history = mutableStateOf(HongguoUiState(tab = AppTab.PLAY_HISTORY, historyOwnerId = "100",
            history = listOf(entry, entry.copy(card = card.copy(id = "900", title = "归途"), episodeIndex = 6))))
        lateinit var model: HongguoViewModel
        compose.runOnIdle { model = ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        compose.setContent { HongguoTheme(applyToWindow = false) { PlayHistoryScreen(history.value, model) } }

        compose.onNodeWithTag("history_item_0").assertTextContains("接着看第 4 集")
        compose.onNodeWithTag("history_item_1").assertTextContains("已看完")
        compose.onNodeWithTag("library_manage").performClick()
        compose.onNodeWithText("从本设备移除").assertExists()
        compose.onNodeWithTag("clear_history").performClick()
        compose.onNodeWithTag("confirm_clear_history").assertExists()
        compose.runOnIdle { history.value = history.value.copy(historyOwnerId = "200", history = emptyList()) }
        compose.onNodeWithTag("confirm_clear_history").assertDoesNotExist()
        compose.onNodeWithText("还没有观看记录").assertExists()
    }

    @Test fun accountAvatarOpensDiemuAuthWhenSignedOutAndBubbleMenuWhenSignedIn() {
        val signedIn = mutableStateOf(false)
        var authOpens = 0
        val session = DiemuSession("token", email = "nihaox@example.com", nickname = "NiHaoX", provider = "google")
        lateinit var model: HongguoViewModel
        lateinit var updater: UpdateViewModel
        compose.runOnIdle {
            val provider = ViewModelProvider(compose.activity)
            model = provider[HongguoViewModel::class.java]
            updater = provider[UpdateViewModel::class.java]
        }
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                MyScreen(HongguoUiState(tab = AppTab.MINE), model, updater,
                    onDiemuAuth = { authOpens++ }, diemuSession = if (signedIn.value) session else null)
            }
        }
        // 旧的独立「叠幕账号」行与短剧账号大卡片都不在「我的」首页，只留顶栏右上角头像。
        compose.onNodeWithTag("my_diemu_auth").assertDoesNotExist()
        compose.onNodeWithTag("my_account_card").assertDoesNotExist()
        compose.onNodeWithTag("my_account_avatar").assertExists()
        // 未登录：点头像直接进叠幕账号登录页。
        compose.onNodeWithTag("my_account_avatar").performClick()
        assertEquals(1, authOpens)
        // 已登录：头像下方弹气泡菜单（设备管理 / 账号与安全 > / 退出登录）。
        compose.runOnIdle { signedIn.value = true }
        compose.onNodeWithTag("my_account_avatar").performClick()
        compose.onNodeWithText("设备管理").assertExists()
        compose.onNodeWithText("账号与安全").performClick()
        compose.onNodeWithTag("diemu_security_dialog").assertExists()
        compose.onNodeWithText("nihaox@example.com").assertExists()
        compose.onNodeWithTag("diemu_account_delete").performClick()
        compose.onNodeWithTag("diemu_delete_confirm").assertExists()
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithTag("diemu_delete_confirm").assertDoesNotExist()
    }
}
