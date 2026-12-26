package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** sync17-b 下拉露出海报：图层固定不缩放，COUI 回弹只推内容层（含过渡带）。 */
class Sync17PullRevealTest {
    private val code = listOf(File("src/main/java/com/hongguo/android/DetailScreen.kt"),
        File("app/src/main/java/com/hongguo/android/DetailScreen.kt")).first { it.exists() }.readText()

    private fun body(name: String): String {
        val a = code.indexOf("private fun $name(")
        val b = code.indexOf("\n}\n", a)
        return code.substring(a, b)
    }

    @Test
    fun blurredCoverIsDrawnOnceInPinnedLayerOutsideTheList() {
        assertEquals(1, Regex("\\n            DetailPinnedBackdrop\\(\\n").findAll(code).count())
        assertFalse(code.contains("DetailAmbientBackdrop"))
        val pinnedAt = code.indexOf("            DetailPinnedBackdrop(")
        val listAt = code.indexOf("            CouiLazyColumn(", pinnedAt)
        assertTrue(pinnedAt in 0 until listAt)
        // hero item 里只有过渡带，不再画封面、也没有 round 16 的向上渐变条。
        assertTrue(code.contains("DetailHeroFade(slotHeight = backdropHeight, revealHeight = pullRevealHeight)"))
        assertFalse(code.contains(".offset(y = (-240).dp)"))
        assertFalse(body("DetailHeroFade").contains("AsyncImage"))
    }

    @Test
    fun pinnedLayerFollowsOnlyRealScrollNeverScalesWithPull() {
        val pinned = body("DetailPinnedBackdrop")
        // 偏移只在 graphicsLayer 里读，读的是列表真实滚动量（不含 overscroll）。
        assertTrue(pinned.contains("translationY = -(y ?: 0f)"))
        assertTrue(code.contains("scrollPx = { if (infoList.firstVisibleItemIndex == 0) infoList.firstVisibleItemScrollOffset.toFloat() else null }"))
        // 没有随下拉变的缩放：缩放只有模糊余量的固定常数，top 对齐。
        assertFalse(pinned.contains("scaleX = 1f +"))
        assertTrue(pinned.contains("alignment = Alignment.TopCenter"))
        assertTrue(pinned.contains(".height(slotHeight + revealHeight)"))
        // 不自己读 overscroll、不自调回弹参数：回弹全是 CouiLazyColumn 里 COUI 自带的。
        assertFalse(code.contains("COUIOverscrollEffect"))
        assertFalse(code.contains("overScrollDragFactor"))
    }

    @Test
    fun fadeBandMovesWithContentAndCoversOverdraw() {
        val fade = body("DetailHeroFade")
        assertTrue(fade.contains(".offset(y = slotHeight)"))
        assertTrue(fade.contains(".height(revealHeight)"))
        assertTrue(fade.contains("1.0f to page"))
    }
}
