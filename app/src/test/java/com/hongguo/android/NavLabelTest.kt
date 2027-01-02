package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 2027-01-01 用户文案调整：底栏极简 3 个 tab（首页 · 观看 · 设置）——「片单」不再占底栏也不再占主壳 Pager；
 * 独立「片单」顶层壳页（LibraryScreen / CinemaChaseScreen / CardsLibrary / ImmersiveLibrary）与其路由已清理，
 * 收藏 / 历史底层数据与「观看」页的功能保留；TV 端仍指向 FAVORITES / HISTORY 的按钮保持可用。
 */
class NavLabelTest {
    private fun src(path: String): String =
        listOf(File("src/main/java/com/hongguo/android/$path"), File("app/src/main/java/com/hongguo/android/$path"))
            .first { it.exists() }.readText()

    private val nav by lazy { src("AppNavigation.kt") }
    private val tabsBlock by lazy {
        val start = nav.indexOf("private val appNavTabs = listOf(")
        val end = nav.indexOf(")\n", nav.indexOf("AppNavTab(AppTab.MINE", start))
        nav.substring(start, end)
    }

    @Test fun bottomNavHasThreeTabsHomeWatchSettings() {
        // 底栏列表（去掉 if/else 后）只剩 3 个 AppNavTab：HOME / CATEGORY / MINE。
        val tabNames = Regex("""AppNavTab\(AppTab\.([A-Z_]+), "([^"]+)"""").findAll(tabsBlock)
            .map { it.groupValues[1] to it.groupValues[2] }.distinctBy { it.first }.toList()
        assertEquals(3, tabNames.size)
        assertEquals(listOf("HOME", "CATEGORY", "MINE"), tabNames.map { it.first })
        assertEquals("首页", tabNames[0].second)
        // 第二 tab：叠幕品牌是「观看」（非叠幕品牌保留「发现」）。
        assertTrue(tabNames[1].second in setOf("观看", "发现"))
        assertEquals("设置", tabNames[2].second)
    }

    @Test fun favoritesTabRemovedFromBottomBarAndMainPagerHasNoDeadLibraryPage() {
        assertFalse("底栏不应再有 FAVORITES tab", tabsBlock.contains("AppTab.FAVORITES"))
        assertFalse(nav.contains("AppNavTab(AppTab.MINE, \"我的\""))
        val main = src("MainActivity.kt")
        // 主壳 Pager 只剩 3 页（首页 / 观看 / 设置），不再有隐藏的独立「片单」页。
        assertTrue(main.contains("internal val MainTabs = listOf(AppTab.HOME, AppTab.CATEGORY, AppTab.MINE)"))
        assertFalse("主壳不应再注入隐藏的 FAVORITES 片单页", main.contains("AppTab.FAVORITES, AppTab.MINE"))
        assertFalse("主壳不应再渲染独立片单壳页", main.contains("LibraryScreen(tabState"))
        assertFalse(main.contains("CardsLibrary("))
        assertFalse(main.contains("ImmersiveLibrary("))
        assertFalse(main.contains("openLibraryTab"))
        // 收藏 / 历史底层数据与「观看」页功能保留（观看页的收藏 / 追更 / 继续观看与查看全部历史）。
        val watch = src("WatchTab.kt")
        assertTrue("观看页保留收藏子页", watch.contains("WatchMode.FAVORITES"))
        assertTrue("观看页保留继续观看", watch.contains("WatchMode.CONTINUE"))
        assertTrue("观看页保留真实观看记录", watch.contains("rememberWatchRecords"))
        assertTrue("观看页查看全部进本机播放历史", watch.contains("model.openPlayHistory()"))
        val vm = src("HongguoViewModel.kt")
        assertTrue("底层收藏 / 历史数据字段保留", vm.contains("val chaseFavorites") && vm.contains("val history"))
        assertTrue("个人收藏 / 历史子页保留", vm.contains("AppTab.PLAY_HISTORY, AppTab.LOCAL_FAVORITES -> myLibraryOrigin"))
        // 独立「片单」壳页已从源码清理，LibraryScreen.kt 只留观看页 / 个人历史共用的列表零件，无残留「片单」文案。
        assertFalse(src("LibraryScreen.kt").contains("internal fun LibraryScreen("))
        assertFalse(src("LibraryScreen.kt").contains("CinemaChaseScreen"))
        assertFalse("LibraryScreen.kt 不应再有「片单」死文案", src("LibraryScreen.kt").contains("片单"))
        assertFalse(src("CardsScreens.kt").contains("internal fun CardsLibrary("))
        assertFalse(src("ImmersiveScreens.kt").contains("internal fun ImmersiveLibrary("))
        // 仍有页面内按钮指向 FAVORITES / HISTORY（TV 端）：保留可用并改成直白的「收藏 / 历史」。
        val tv = src("../tv/TvActivity.kt").let { _ ->
            listOf(File("src/main/java/com/hongguo/tv/TvActivity.kt"), File("app/src/main/java/com/hongguo/tv/TvActivity.kt"))
                .first { it.exists() }.readText()
        }
        assertTrue("TV 端 FAVORITES / HISTORY 路由保留可用", tv.contains("AppTab.FAVORITES, AppTab.HISTORY -> model.closeLibrary()"))
        assertTrue("TV 端收藏 / 历史入口改用直白文案", tv.contains("Destination(AppTab.HISTORY, \"收藏 / 历史\""))
        assertFalse("TV 端不应再叫「片单」", tv.contains("Destination(AppTab.HISTORY, \"片单\""))
    }
}
