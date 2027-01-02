// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.android.plugin.HomeSource
import com.hongguo.android.plugin.HomeSourceKind
import com.hongguo.android.plugin.PluginSearchSection
import com.hongguo.android.plugin.VodItem
import com.hongguo.android.plugin.VodRepository
import com.hongguo.android.plugin.VodRowState
import com.hongguo.android.plugin.VodSearchUi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchReturnTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var model: HongguoViewModel

    @Before fun setUp() {
        compose.runOnUiThread {
            model = ViewModelProvider(compose.activity)[HongguoViewModel::class.java]
            // These tests exercise synchronous navigation without fetching a home feed.
            model.viewModelScope.cancel()
        }
    }

    private fun assertRoute(root: AppTab, vararg children: AppTab) {
        val tab = model.state.value.tab
        assertEquals(children.lastOrNull() ?: root, tab)
        assertEquals(children.toList(), model.subPageChain(tab))
        assertEquals(root, model.rootTab(tab))
    }

    @Test fun searchFromAResultKeepsTheOriginalReturnTarget() = compose.runOnIdle {
        model.selectTab(AppTab.CATEGORY)
        model.selectTab(AppTab.SEARCH)
        model.selectTab(AppTab.REC_DETAIL)
        model.openSearchForEditing("  南巷晚风  ")
        assertRoute(AppTab.CATEGORY, AppTab.SEARCH)
        assertEquals("南巷晚风", model.state.value.query)
        assertEquals("", model.state.value.searchedQuery)
        model.closeSearch()
        assertRoute(AppTab.CATEGORY)
        model.selectTab(AppTab.SEARCH)
        assertEquals("", model.state.value.query)
    }

    @Test fun returningFromDetailKeepsTheSearchButEditingStartsANewVisit() = compose.runOnIdle {
        model.openSearchForEditing("旧片名")
        val visit = model.state.value.searchVisit
        model.selectTab(AppTab.REC_DETAIL)
        model.closePluginPage(AppTab.REC_DETAIL)
        assertEquals(visit, model.state.value.searchVisit)
        assertEquals("旧片名", model.state.value.query)
        model.selectTab(AppTab.REC_DETAIL)
        model.openSearchForEditing("新片名")
        assertEquals(visit + 1, model.state.value.searchVisit)
        assertEquals("新片名", model.state.value.query)
        assertRoute(AppTab.HOME, AppTab.SEARCH)
    }

    @Test fun returningFromVodDetailKeepsTheVisibleResultAndOnlyRestartsMissingSearches() {
        val source = HomeSource(HomeSourceKind.VOD, "offline-fixture")
        val vod = VodRepository.get(compose.activity)
        // Seed only the in-memory response. The fixture has no registered site and cannot fetch a URL.
        @Suppress("UNCHECKED_CAST")
        val results = VodRepository::class.java.getDeclaredField("_search").apply {
            isAccessible = true
        }.get(vod) as MutableStateFlow<VodSearchUi>
        val previous = results.value
        var query by mutableStateOf("离线")
        val row = VodRowState(loading = false, items = List(15) { VodItem(source.id, "$it", "离线 $it") })
        compose.runOnIdle { model.selectTab(AppTab.SEARCH) }
        try {
            compose.setContent {
                HongguoTheme(applyToWindow = false) {
                    AppOverlayHost {
                        val state by model.state.collectAsStateWithLifecycle()
                        val holder = rememberSaveableStateHolder()
                        if (state.tab == AppTab.SEARCH) holder.SaveableStateProvider(state.searchVisit) {
                            LazyColumn {
                                item(key = "plugin_search_${source.encode()}") {
                                    PluginSearchSection(query, model, only = source)
                                }
                            }
                        }
                    }
                }
            }
            compose.runOnIdle {
                assertEquals(query, results.value.query)
                results.value = VodSearchUi(query, mapOf(source.id to row))
            }
            val card = compose.onNodeWithTag("plugin_result_9")
            card.performScrollTo().assertIsDisplayed()
            compose.runOnIdle { model.selectTab(AppTab.VOD_DETAIL) }
            card.assertDoesNotExist()
            compose.runOnIdle { model.closePluginPage(AppTab.VOD_DETAIL) }
            card.assertIsDisplayed()
            compose.runOnIdle { assertEquals(row, results.value.results[source.id]) }

            compose.runOnIdle { model.selectTab(AppTab.VOD_DETAIL) }
            card.assertDoesNotExist()
            compose.runOnIdle {
                results.value = VodSearchUi()
                model.closePluginPage(AppTab.VOD_DETAIL)
            }
            compose.runOnIdle { assertEquals(query, results.value.query) }
            compose.runOnIdle { query = "新片名" }
            compose.runOnIdle { assertEquals(query, results.value.query) }
            card.assertDoesNotExist()
        } finally {
            compose.runOnIdle { results.value = previous }
        }
    }

    @Test fun openingANewResultReplacesTheOldDetailBelowSearch() = compose.runOnIdle {
        model.selectTab(AppTab.REC_LIST)
        model.selectTab(AppTab.REC_DETAIL)
        model.selectTab(AppTab.SEARCH)
        assertRoute(AppTab.HOME, AppTab.REC_LIST, AppTab.REC_DETAIL, AppTab.SEARCH)
        model.selectTab(AppTab.REC_DETAIL)
        assertRoute(AppTab.HOME, AppTab.REC_LIST, AppTab.SEARCH, AppTab.REC_DETAIL)
        model.closePluginPage(AppTab.REC_DETAIL)
        assertRoute(AppTab.HOME, AppTab.REC_LIST, AppTab.SEARCH)
        model.closeSearch()
        assertRoute(AppTab.HOME, AppTab.REC_LIST)
        model.closePluginPage(AppTab.REC_LIST)
        assertRoute(AppTab.HOME)
    }

    @Test fun notificationWhileEditingDownloadsReturnsToTheOriginalManager() = compose.runOnIdle {
        model.selectTab(AppTab.MINE)
        model.openDownloadManager()
        model.openDownloadSettings()
        model.openDownloadManagerFromNotification()
        assertRoute(AppTab.MINE, AppTab.DOWNLOADS)
        model.closeDownloadManager()
        assertRoute(AppTab.MINE)
    }

    @Test fun backupReturnsToTheSettingsTab() = compose.runOnIdle {
        model.selectTab(AppTab.MINE)
        model.selectTab(AppTab.BACKUP_SYNC)
        assertRoute(AppTab.MINE, AppTab.BACKUP_SYNC)
        model.closeBackupSync()
        assertRoute(AppTab.MINE)
    }
}
