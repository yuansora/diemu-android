package com.hongguo.android

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** d8：照 CapyPlayer 录屏的影院式首页 / 详情的纯逻辑与关键写法。 */
class D8CinemaTest {
    private fun src(name: String) = listOf(File("src/main/java/com/hongguo/android/$name"),
        File("app/src/main/java/com/hongguo/android/$name")).first { it.exists() }.readText()

    @Test fun heroGeometry() {
        val frame = CinemaHeroGeometry.frameHeight(360.dp, 7f / 10f)
        assertEquals(360f / 0.7f, frame.value, 1e-3f)
        // 槽位不超过屏高 58%。
        assertEquals(800f * CinemaHeroGeometry.SlotFraction, CinemaHeroGeometry.slotHeight(360.dp, 800.dp, 0.7f).value, 1e-3f)
        // 下拉（heroTop > 0）时图层不动，正常上滚时跟随。
        assertEquals(0f, CinemaHeroGeometry.layerTranslation(120f), 0f)
        assertEquals(-50f, CinemaHeroGeometry.layerTranslation(-50f), 0f)
        // 渐隐带随下拉下移、露出更多海报，但不超出海报帧。
        val (s0, e0) = CinemaHeroGeometry.fadeBand(1000f, 1400f, 0f)
        val (s1, e1) = CinemaHeroGeometry.fadeBand(1000f, 1400f, 200f)
        assertEquals(1000f, e0, 0f)
        assertEquals(1200f, e1, 0f)
        assertEquals(e0 - s0, e1 - s1, 1e-3f)
        assertEquals(1400f, CinemaHeroGeometry.fadeBand(1000f, 1400f, 900f).second, 0f)
    }

    @Test fun titleAndBarVisibility() {
        assertFalse(cinemaTitleVisible(0, 100, 500f))
        assertTrue(cinemaTitleVisible(0, 501, 500f))
        assertTrue(cinemaTitleVisible(1, 0, 500f))
        assertEquals(0f, cinemaHomeBarProgress(0, 0, 1000f), 0f)
        assertEquals(0f, cinemaHomeBarProgress(0, 600, 1000f), 0f)
        assertEquals(0.5f, cinemaHomeBarProgress(0, 800, 1000f), 1e-4f)
        assertEquals(1f, cinemaHomeBarProgress(0, 1000, 1000f), 0f)
        assertEquals(1f, cinemaHomeBarProgress(2, 0, 1000f), 0f)
    }

    @Test fun clockAndCarouselSize() {
        assertEquals("1:41", cinemaClock(101_000))
        assertEquals("1:02:03", cinemaClock(3_723_000))
        assertEquals(360f * 1.18f, cinemaCarouselHeight(360.dp, 900.dp).value, 1e-3f)
        assertEquals(600f * 0.6f, cinemaCarouselHeight(400.dp, 600.dp).value, 1e-3f)
    }

    @Test fun portraitDetailKeepsSharedContainerInvariants() {
        val detail = src("DetailScreen.kt")
        val body = detail.substring(detail.indexOf("private fun CinemaDramaPortrait("))
        // 一镜到底：每次打开都设容器底色；大海报登记为共享海报目标；回弹全交给 CouiLazyColumn（不自调）。
        assertTrue(body.contains("SetContainerBase(page)"))
        assertTrue(body.contains(".sharedPosterTarget(dramaSharedKey(card.id))"))
        assertTrue(body.contains("CouiLazyColumn("))
        assertFalse(detail.contains("COUIOverscrollEffect"))
        assertFalse(detail.contains("overScrollDragFactor"))
    }

    @Test fun homeCardsAreSharedSourcesAndUseCouiParts() {
        val cards = src("CardsScreens.kt")
        assertTrue(cards.contains("if (!wide) { CinemaDramaHome(state, model); return }"))
        val home = cards.substring(cards.indexOf("private fun CinemaDramaHome("))
        assertTrue(home.contains("CinemaCarousel("))
        assertTrue(home.contains("CardsHomeContinueRow(state.history, model)"))
        assertTrue(cards.contains("PlayerLaunchOrigin.offer(entry.card, anchor"))
        assertTrue(cards.contains(".sharedPosterSource(dramaSharedKey(card.id), 0.dp)"))
        val carousel = src("CinemaHome.kt")
        assertTrue(carousel.contains("PageIndicator("))
        assertTrue(carousel.contains("HorizontalPager("))
        assertTrue(carousel.contains("AppMotion.selectColorSpec()"))
        // 不自拼弹簧。
        assertFalse(carousel.contains("spring("))
    }

    @Test fun imageCrossfadeUsesSharedConstant() {
        val plugin = listOf(File("src/main/java/com/hongguo/android/plugin/PluginUi.kt"),
            File("app/src/main/java/com/hongguo/android/plugin/PluginUi.kt")).first { it.exists() }.readText()
        assertFalse(plugin.contains("crossfade(120)"))
        assertTrue(src("CinemaComponents.kt").contains("crossfade(AppMotion.ImageCrossfadeMillis)"))
    }
}
