package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 下拉露出海报（sync17-b 起；d8 重写：竖屏详情改为照 CapyPlayer 录屏的 CinemaHeroBackdrop）：
 * 清晰大海报固定在列表背后、只画一次；正常上滚跟随，COUI 回弹下拉时图层不动、不缩放，渐隐带随内容下移露出更多海报。
 */
class Sync17PullRevealTest {
    private fun src(name: String) = listOf(File("src/main/java/com/hongguo/android/$name"),
        File("app/src/main/java/com/hongguo/android/$name")).first { it.exists() }.readText()
    private val detail = src("DetailScreen.kt")
    private val cinema = src("CinemaComponents.kt")

    private fun body(code: String, name: String): String {
        val a = code.indexOf("fun $name(")
        val b = code.indexOf("\n}\n", a)
        return code.substring(a, b)
    }

    @Test
    fun posterIsDrawnOnceInPinnedLayerOutsideTheList() {
        val portrait = body(detail, "CinemaDramaPortrait")
        assertEquals(1, Regex("CinemaHeroBackdrop\\(").findAll(portrait).count())
        val backdropAt = portrait.indexOf("CinemaHeroBackdrop(")
        val listAt = portrait.indexOf("CouiLazyColumn(")
        assertTrue(backdropAt in 0 until listAt)
        // hero 条目里只有片名块，不再画图。
        val hero = portrait.substring(portrait.indexOf("item(key = \"hero\")"), portrait.indexOf("item(key = \"title_and_actions\")"))
        assertFalse(hero.contains("AsyncImage"))
        assertTrue(hero.contains("CinemaTitleBlock("))
    }

    @Test
    fun pinnedLayerFollowsOnlyRealScrollNeverScalesWithPull() {
        val backdrop = body(cinema, "CinemaHeroBackdrop")
        // 偏移只在 graphicsLayer 里读（绘制阶段），下拉为正时 layerTranslation 恒为 0。
        assertTrue(backdrop.contains("translationY = CinemaHeroGeometry.layerTranslation(heroTopPx())"))
        // 第 4 波（Capy 规范）：下拉时海报等比微放大（最多 1.12×），上滚 / 不拉时恒为 1×。
        assertTrue("下拉等比微放大走 pullScale", backdrop.contains("CinemaHeroGeometry.pullScale(heroTopPx(), slotPx)"))
        assertTrue(backdrop.contains("scaleX = scale"))
        assertEquals(1f, CinemaHeroGeometry.pullScale(0f, 500f), 0f)
        assertEquals(1f, CinemaHeroGeometry.pullScale(-120f, 500f), 0f)
        assertTrue(CinemaHeroGeometry.pullScale(120f, 500f) > 1f)
        assertEquals(1.12f, CinemaHeroGeometry.pullScale(9999f, 500f), 0f)
        assertTrue(backdrop.contains("alignment = Alignment.TopCenter"))
        for (pull in listOf(1f, 40f, 300f)) assertEquals(0f, CinemaHeroGeometry.layerTranslation(pull), 0f)
        // 不自己读 overscroll、不自调回弹参数：回弹全是 CouiLazyColumn 里 COUI 自带的。
        assertFalse(detail.contains("COUIOverscrollEffect"))
        assertFalse(detail.contains("overScrollDragFactor"))
    }

    @Test
    fun fadeBandMovesWithContentAndStaysInsideFrame() {
        val backdrop = body(cinema, "CinemaHeroBackdrop")
        assertTrue(backdrop.contains("CinemaHeroGeometry.fadeBand(slotPx, size.height, heroTopPx())"))
        assertTrue(backdrop.contains("BlendMode.DstIn"))
        val (_, end) = CinemaHeroGeometry.fadeBand(1000f, 1300f, 120f)
        assertEquals(1120f, end, 0f)
        assertEquals(1300f, CinemaHeroGeometry.fadeBand(1000f, 1300f, 1000f).second, 0f)
    }
}
