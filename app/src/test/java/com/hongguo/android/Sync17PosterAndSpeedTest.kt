package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** sync17 第二批（用户 17:38）：状态栏图标、底边过渡色、颜色收敛、按显示尺寸解码、低端机预加载；以及引导第 1 页文案。 */
class Sync17PosterAndSpeedTest {

    private fun src(name: String): String =
        listOf(File("src/main/java/com/hongguo/android/$name"), File("app/src/main/java/com/hongguo/android/$name"))
            .first { it.exists() }.readText()

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    // ---------- 5. 状态栏 ----------

    @Test
    fun brightPosterTopGetsDarkIconsDarkTopKeepsLight() {
        assertTrue(PosterColorMath.prefersDarkStatusIcons(argb(255, 255, 255)))
        assertTrue(PosterColorMath.prefersDarkStatusIcons(argb(250, 236, 200)))
        assertFalse(PosterColorMath.prefersDarkStatusIcons(argb(20, 20, 30)))
        assertFalse(PosterColorMath.prefersDarkStatusIcons(argb(120, 40, 40)))
        // Without the .36 scrim a mid grey would flip; with it the icons stay light.
        assertFalse(PosterColorMath.prefersDarkStatusIcons(argb(150, 150, 150)))
    }

    @Test
    fun topRegionIsTop15PercentMiddleHalf() {
        val w = 8
        val h = 20
        val pixels = IntArray(w * h) { i -> argb(i / w, i % w, 0) }
        val top = PosterColorMath.region(pixels, w, h, .25f, .75f, 0f, .15f)
        assertEquals(4 * 3, top.size)
        assertTrue(top.all { ((it shr 16) and 0xFF) < 3 && ((it shr 8) and 0xFF) in 2..5 })
        val bottom = PosterColorMath.region(pixels, w, h, 0f, 1f, .72f, 1f)
        assertEquals(8 * 6, bottom.size)
        assertTrue(bottom.all { ((it shr 16) and 0xFF) >= 14 })
    }

    @Test
    fun statusBarWiring() {
        assertTrue(src("DetailStatusBar.kt").contains("PosterColorMath.prefersDarkStatusIcons(poster.topMedian)"))
        val main = src("MainActivity.kt")
        assertTrue(main.contains("showDetailPage && detailPictureUnderBar && detailPictureLight"))
        assertTrue(src("AppTheme.kt").contains("if (statusBarOverPicture && pictureLight) SystemBarStyle.light"))
    }

    // ---------- 6. 中位色 ----------

    @Test
    fun medianIgnoresAFewExtremePixels() {
        val mid = argb(90, 60, 40)
        val pixels = IntArray(10) { mid } + intArrayOf(argb(255, 255, 255), argb(255, 255, 255), argb(0, 0, 0))
        assertEquals(mid, PosterColorMath.medianByLuma(pixels))
        // The mean would have been pulled far up by the white highlights.
        assertTrue(PosterColorMath.luma(PosterColorMath.averageArgb(pixels)!!) > PosterColorMath.luma(mid) + .05f)
        assertNull(PosterColorMath.medianByLuma(IntArray(4)))
    }

    @Test
    fun backdropMeltsThroughClampedBottomTone() {
        val detail = src("DetailScreen.kt")
        assertTrue(detail.contains("PosterColorMath.clampPageTone(it.bottomMedian, pageDark)"))
        assertTrue(detail.contains("0.8f to tone.copy(alpha = 0.6f)"))
    }

    // ---------- 7. 收敛 ----------

    @Test
    fun clampKeepsToneInReadableBands() {
        val vivid = argb(255, 20, 60)
        for (dark in listOf(true, false)) {
            val hsl = PosterColorMath.rgbToHsl(PosterColorMath.clampPageTone(vivid, dark))
            // d14：深色影院底色降到 HSL 0.10–0.17。
            if (dark) assertTrue(hsl[2] in .095f..0.175f) else assertTrue(hsl[2] in .875f..0.935f)
            assertTrue(hsl[1] <= (if (dark) .25f else .35f) + .02f)
            // Hue is the poster's.
            val hue = hsl[0]
            assertTrue(hue > 330f || hue < 15f)
        }
    }

    @Test
    fun hslRoundTrips() {
        listOf(argb(12, 200, 99), argb(255, 255, 255), argb(0, 0, 0), argb(130, 40, 220)).forEach { c ->
            val hsl = PosterColorMath.rgbToHsl(c)
            val back = PosterColorMath.hslToRgb(hsl[0], hsl[1], hsl[2])
            for (shift in listOf(16, 8, 0)) assertTrue(kotlin.math.abs(((c shr shift) and 0xFF) - ((back shr shift) and 0xFF)) <= 1)
        }
    }

    // ---------- 8. 按显示尺寸解码 ----------

    @Test
    fun postersDecodeAtLayoutSize() {
        // Cards go through PosterImage → AsyncImage with a request that sets no size, so Coil sizes the decode to the
        // composable's constraints; no ORIGINAL-size requests anywhere.
        val search = src("SearchScreens.kt")
        assertTrue(search.contains("ImageRequest.Builder(context).data(url).crossfade(AppMotion.ImageCrossfadeMillis).build()"))
        listOf("SearchScreens.kt", "DetailScreen.kt", "LoadAhead.kt", "MyScreen.kt").forEach { assertFalse(src(it).contains("Size.ORIGINAL")) }
    }

    // ---------- 9. 低端机 ----------

    @Test
    fun lowEndDevicesPreloadLess() {
        assertTrue(DeviceTier.isLowEnd(true, 512, 8L shl 30))
        assertTrue(DeviceTier.isLowEnd(false, 128, 8L shl 30))
        assertTrue(DeviceTier.isLowEnd(false, 512, 3L shl 30))
        assertFalse(DeviceTier.isLowEnd(false, 256, 8L shl 30))
        assertEquals(PreloadCovers, preloadCoversFor(false))
        assertEquals(LoadAheadItems, loadAheadItemsFor(false))
        assertTrue(preloadCoversFor(true) < PreloadCovers)
        assertTrue(loadAheadItemsFor(true) < LoadAheadItems)
        assertTrue(src("HongguoApplication.kt").contains("DeviceTier.init(this)"))
    }

    // ---------- 引导第 1 页 ----------

    @Test
    fun guidePageOneDescribesSpeedSlide() {
        val first = GuidePagesCopy.first()
        assertEquals("长按加速，左右调速", first.title)
        assertTrue(first.description.contains("左右滑换倍速"))
        assertTrue(first.description.contains("下滑锁定"))
        assertTrue(first.title.length <= 10 && first.description.length <= 40)
        assertTrue(src("GuideScenes.kt").contains("\"2.5× 已锁定\""))
    }
}
