package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import java.io.File

/**
 * d14（真机截图 1000025991 +「颜色啊」）：横滑 tab 到一半时首页已换成新轮播的底色、发现页还是旧色。
 * 根因是全局种子只在 SideEffect 里读 pager.currentPage（不触发重组），翻页后种子停在旧图；首页另走本地补间。
 */
class D14GlobalTintSeedTest {
    @Test
    fun seedFollowsTheCurrentCarouselPage() {
        val images = listOf("a.jpg", "b.jpg", "c.jpg")
        assertEquals("a.jpg", carouselSeedUrl(images, 0))
        assertEquals("c.jpg", carouselSeedUrl(images, 2))
        assertEquals("a.jpg", carouselSeedUrl(images, 9))
        assertEquals("a.jpg", carouselSeedUrl(listOf("a.jpg", ""), 1))
        assertEquals(null, carouselSeedUrl(emptyList(), 0))
    }

    private fun source(name: String): String =
        listOf(File("src/main/java/com/hongguo/android/$name"), File("app/src/main/java/com/hongguo/android/$name")).first { it.exists() }.readText()

    @Test
    fun settledPageIsReadInCompositionNotInsideTheSideEffect() {
        val body = source("CinemaHome.kt").substringAfter("internal fun CarouselTintSeed(").substringBefore("internal fun carouselSeedUrl")
        val sideEffect = body.substringAfter("SideEffect {").substringBefore("}")
        assertFalse("SideEffect 里不能读 pager 页号（不会触发重组）", sideEffect.contains("Page"))
        // 第三十八轮（推荐页减负）：取色只跟当前稳定页（settledPage），滑动过程中不反复切目标。
        assertTrue(body.substringBefore("SideEffect {").contains("pager.settledPage"))
        assertFalse("取色不再跟滑动中的 currentPage", body.contains("pager.currentPage"))
    }

    @Test
    fun homeToneAndEveryOtherPageReadTheSameGlobalTween() {
        val home = source("CinemaHome.kt").substringAfter("internal fun cinemaPageTone(").substringBefore("\n}\n")
        assertTrue(home.contains("if (enabled) GlobalTint.pageNow"))
        assertFalse("首页不能再按 url == 种子分走本地补间", home.contains("url == AppTintSeed.url"))
        val theme = source("PosterColor.kt")
        assertTrue(theme.contains("page = GlobalTint.page(pageTarget)"))
    }

    @Test
    fun darkBackdropStaysInTheDarkBandWithReadableWhiteText() {
        fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        val white = argb(255, 255, 255)
        val posters = listOf(argb(0xE8, 0xD8, 0xC0), argb(0xF0, 0xA0, 0xC8), argb(250, 250, 250), argb(255, 230, 0),
            argb(20, 40, 255), argb(5, 5, 5), argb(0x41, 0x4A, 0x51))
        for (strength in TintStrength.entries) for (p in posters) {
            val dark = PosterColorMath.cinemaBackdrop(p, true, strength)
            assertTrue("L* ${PosterColorMath.lstar(dark)}", PosterColorMath.lstar(dark) < 20f)
            assertTrue(PosterColorMath.contrast(white, dark) >= 4.5)
            // 卡片 = 白 8% 叠在页面底上，白字仍 ≥ 4.5。
            val card = androidx.compose.ui.graphics.Color.White.copy(alpha = .08f)
                .compositeOver(androidx.compose.ui.graphics.Color(dark))
            assertTrue(PosterColorMath.contrast(white, card.toArgb()) >= 4.5)
        }
    }
}
