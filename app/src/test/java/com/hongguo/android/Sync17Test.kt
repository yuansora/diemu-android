package com.hongguo.android

import android.content.SharedPreferences
import com.hongguo.android.ui.HapticThrottle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * sync17：带搜索附件的 COUI 悬浮底栏、滚动收起胶囊、详情页海报取色、震动防连发。
 */
class Sync17Test {

    private fun src(name: String): String =
        listOf(File("src/main/java/com/hongguo/android/$name"), File("app/src/main/java/com/hongguo/android/$name"))
            .first { it.exists() }.readText()

    // ---------- 1. 底栏 ----------

    @Test
    fun bottomBarIsCouiAccessoryBarWithSearchAccessory() {
        val nav = src("AppNavigation.kt")
        assertTrue(nav.contains("FloatingAccessoryNavigationBar("))
        assertTrue(nav.contains("FloatingNavigationBarAccessory("))
        assertTrue(nav.contains("icon = COUIIcons.Search"))
        assertTrue(nav.contains("endAccessoryVisible = searchVisible"))
        // 胶囊仍是同样的四个 FloatingNavigationBarItem，没有自拼外观参数（全用库默认）。
        assertTrue(nav.contains("FloatingNavigationBarItem("))
        assertFalse(nav.contains("cornerRadius ="))
        assertFalse(nav.contains("shadowElevation ="))
        val main = src("MainActivity.kt")
        assertTrue(main.contains("onSearch = { model.selectTab(AppTab.SEARCH) }"))
        // 原有的首页 / 发现页搜索入口保留。
        assertTrue(src("DiscoveryScreens.kt").contains("\"home_search\""))
        assertTrue(src("DiscoveryScreens.kt").contains("\"category_search\""))
    }

    // ---------- 2. 滚动收起胶囊 ----------

    @Test
    fun capsuleVisibilityFollowsScrollExceptFeedAndComments() {
        // 普通主列表：跟滚动状态。
        assertTrue(navCapsuleVisible(feedCommentsOpen = false, feedDark = false, scrollVisible = true))
        assertFalse(navCapsuleVisible(feedCommentsOpen = false, feedDark = false, scrollVisible = false))
        // 沉浸首页竖向视频流：不跟滚动收。
        assertTrue(navCapsuleVisible(feedCommentsOpen = false, feedDark = true, scrollVisible = false))
        // 评论抽屉开着：一律收（和 sync16 之前 visible = !feedCommentsOpen 一致）。
        assertFalse(navCapsuleVisible(feedCommentsOpen = true, feedDark = true, scrollVisible = true))
    }

    @Test
    fun scrollHideUsesCouiScrollStateNotPerFrameScrollReads() {
        val main = src("MainActivity.kt")
        // COUI 自己的滚动显隐（COUIFloatingButton.ScrollViewBehavior，10px 判方向），不自动弹回。
        assertTrue(main.contains("rememberFloatingActionButtonScrollState(autoShowDelayMillis = 0L)"))
        assertTrue(main.contains(".nestedScroll(navScroll.nestedScrollConnection)"))
        // 换 tab 时胶囊回来。
        assertTrue(main.contains("LaunchedEffect(mainPagerState.selectedPage, feedDark) { navScroll.show() }"))
        // 搜索圆钮不跟滚动收。
        assertTrue(main.contains("searchVisible = !feedCommentsOpen"))
    }

    // ---------- 3. 海报取色 ----------

    private fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun averageIsAlphaWeighted() {
        val red = argb(255, 255, 0, 0)
        val blue = argb(255, 0, 0, 255)
        assertEquals(argb(255, 127, 0, 127), PosterColorMath.averageArgb(intArrayOf(red, blue)))
        // 半透明像素权重减半：两份不透明红 + 一份 alpha 0x80 蓝。
        val halfBlue = argb(128, 0, 0, 255)
        val avg = PosterColorMath.averageArgb(intArrayOf(red, red, halfBlue))!!
        assertEquals(255 * 510 / 638, (avg shr 16) and 0xFF)
        assertEquals(255 * 128 / 638, avg and 0xFF)
        assertEquals(0xFF, (avg ushr 24) and 0xFF)
    }

    @Test
    fun fullyTransparentOrEmptyHasNoColor() {
        assertNull(PosterColorMath.averageArgb(IntArray(256)))
        assertNull(PosterColorMath.averageArgb(IntArray(0)))
    }

    @Test
    fun uniformImageAveragesToItself() {
        val c = argb(255, 0x7A, 0x5A, 0x48)
        assertEquals(c, PosterColorMath.averageArgb(IntArray(256) { c }))
    }

    @Test
    fun sampleSizeKeepsShortSideAtLeastTarget() {
        assertEquals(1, PosterColorMath.sampleSizeFor(64, 90, 64))
        assertEquals(4, PosterColorMath.sampleSizeFor(300, 400, 64))
        assertEquals(8, PosterColorMath.sampleSizeFor(540, 720, 64))
        for ((w, h) in listOf(300 to 400, 540 to 720, 1080 to 1440, 100 to 2000)) {
            val s = PosterColorMath.sampleSizeFor(w, h, 64)
            assertTrue(minOf(w, h) / s >= 64)
            assertTrue(minOf(w, h) / (s * 2) < 64)
        }
    }

    @Test
    fun cachedColorIsReadOnceAtFirstCompositionNoMidwaySwitch() {
        PosterColors.put("https://example.invalid/a.jpg", argb(255, 1, 2, 3))
        assertEquals(argb(255, 1, 2, 3), PosterColors.cached("https://example.invalid/a.jpg"))
        assertNull(PosterColors.cached(""))
        val code = src("PosterColor.kt")
        // sync17-b：颜色晚到也收得到（订阅 revision），交给 COUI Monet Fidelity 配色。
        assertTrue(code.contains("val revision = PosterColors.revision.intValue"))
        assertTrue(code.contains("paletteStyle = ThemePaletteStyle.Fidelity"))
        // 详情页（三种布局共用 CinemaDetailScreen）和预热都走这条路。
        assertTrue(src("DetailScreen.kt").contains("PosterTintedTheme(state.selectedCard?.cover?.trim().orEmpty(), state.detail?.cover)"))
        assertTrue(src("DetailWarmup.kt").contains("LocalPosterSeedOverride provides WarmupSeed"))
    }

    private class MemoryPreferences : SharedPreferences {
        val values = HashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = values
        override fun getString(key: String?, defValue: String?) = values[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?) = defValues
        override fun getInt(key: String?, defValue: Int) = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long) = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float) = values[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean) = values[key] as? Boolean ?: defValue
        override fun contains(key: String?) = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            val pending = HashMap<String, Any?>()
            override fun putString(key: String?, value: String?) = apply { pending[key!!] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { pending[key!!] = values }
            override fun putInt(key: String?, value: Int) = apply { pending[key!!] = value }
            override fun putLong(key: String?, value: Long) = apply { pending[key!!] = value }
            override fun putFloat(key: String?, value: Float) = apply { pending[key!!] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { pending[key!!] = value }
            override fun remove(key: String?) = apply { pending[key!!] = null }
            override fun clear() = apply { values.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() { values.putAll(pending) }
        }
    }

    @Test
    fun posterTintPreferenceDefaultsOnAndPersists() {
        val prefs = MemoryPreferences()
        assertTrue(PosterTintPreference.read(prefs))
        PosterTintPreference.write(prefs, false)
        assertFalse(PosterTintPreference.read(prefs))
        assertEquals(false, prefs.values["detail_poster_tint"])
        PosterTintPreference.write(prefs, true)
        assertTrue(PosterTintPreference.read(prefs))
        // 「海报取色」组紧跟外观主题入口；色球在点击后打开的弹窗内。
        val screen = src("MyScreen.kt").substringAfter("internal fun ThemeStyleScreen(", "").substringBefore("\n}")
        val theme = screen.indexOf("themeDialog = true")
        val tint = screen.indexOf("DiemuTintSettings(state, model)")
        assertTrue(theme in 0 until tint)
        assertTrue(screen.contains("if (themeDialog) ThemePickerDialog(state, model)"))
        assertTrue(src("DiemuSettings.kt").contains("onCheckedChange = model::setDetailPosterTint"))
    }

    // ---------- 4. 震动防连发 ----------

    @Test
    fun hapticsAreThrottledToSixtyMillis() {
        val t = HapticThrottle(60)
        assertTrue(t.tryAcquire(1_000))
        assertFalse(t.tryAcquire(1_001))
        assertFalse(t.tryAcquire(1_059))
        assertTrue(t.tryAcquire(1_060))
        assertFalse(t.tryAcquire(1_100))
        assertTrue(t.tryAcquire(1_200))
        // 第一次永远放行（时钟从 0 起也一样）。
        assertTrue(HapticThrottle(60).tryAcquire(0))
    }

    @Test
    fun everyAppHapticEntryGoesThroughTheGate() {
        assertTrue(File(listOf("src/main/java/com/hongguo/android/ui/AppHaptics.kt", "app/src/main/java/com/hongguo/android/ui/AppHaptics.kt")
            .first { File(it).exists() }).readText().contains("AppHapticGate.tryAcquire()"))
        for (name in listOf("AppTheme.kt", "UpdatePage.kt")) {
            val code = src(name)
            assertFalse(name, code.contains("= rememberCouiHaptic()"))
        }
    }
}
