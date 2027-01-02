package com.hongguo.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 第三十八轮（推荐页轻量减负）+ home-polish（毛玻璃品牌条）：
 *  - TmdbPlatformCard / PlaylistBigCard 的小图按实际显示尺寸解码（rememberSizedRequest），不按原图解码；
 *  - TmdbPlatformCard 改成一张清晰剧照 + 底部毛玻璃品牌条（斜叠三张已移除，不建离屏层）；
 *  - Hero 轮播取色只跟稳定页（settledPage），并复用 PosterColors 的 url 缓存。
 */
class RecommendPerfTest {
    private fun src(path: String): String =
        listOf(File("src/main/java/com/hongguo/android/$path"), File("app/src/main/java/com/hongguo/android/$path"))
            .first { it.exists() }.readText()

    private val recommend by lazy { src("plugin/RecommendScreens.kt") }
    private val engine by lazy { src("PageEngine.kt") }
    private val components by lazy { src("CinemaComponents.kt") }
    private val cinema by lazy { src("CinemaHome.kt") }

    private val platformCard by lazy {
        recommend.substring(recommend.indexOf("private fun TmdbPlatformCard("), recommend.indexOf("private val PrimeBlue"))
    }
    private val playlist by lazy {
        engine.substring(engine.indexOf("internal fun PlaylistBigCard("), engine.indexOf("private fun PagePlaylist("))
    }

    @Test
    fun sizedRequestHelperBoundsDecodeSize() {
        val helper = components.substring(components.indexOf("internal fun rememberSizedRequest("), components.indexOf("internal fun CinemaPosterCard("))
        assertTrue(helper.contains(".size(w, h)"))
        assertTrue(helper.contains("width.roundToPx()"))
        assertTrue(helper.contains("height.roundToPx()"))
        assertFalse(components.contains("Size.ORIGINAL"))
    }

    @Test
    fun platformCardDecodesAtCardSizeAndUsesGlassBarWithoutPerPosterLayers() {
        assertTrue(platformCard.contains("rememberSizedRequest(poster, posterWidth, posterHeight)"))
        assertTrue(platformCard.contains("rememberSizedRequest(poster, 48.dp, 48.dp)"))
        assertTrue(platformCard.contains(".blur(14.dp)"))
        assertTrue(platformCard.contains("rec_stream_glass_"))
        assertFalse("斜叠海报堆砌已移除", recommend.contains("tiltedPoster"))
        assertFalse(platformCard.contains("graphicsLayer"))
    }

    @Test
    fun playlistBigCardBoundsHeadAndBlurDecode() {
        assertTrue(playlist.contains("rememberSizedRequest(head, 64.dp, 64.dp)"))
        assertTrue(playlist.contains("rememberSizedRequest(head, headWidth, headHeight)"))
        // 磨砂底不再用整卡宽的原图解码。
        assertFalse(playlist.contains("val blurReq = rememberCrossfadeRequest(head)"))
    }

    @Test
    fun heroTintOnlyFollowsSettledPageAndUsesUrlCache() {
        assertTrue(recommend.contains("val tone = cinemaPageTone(slides.getOrNull(pager.settledPage)?.image)"))
        assertFalse(recommend.contains("cinemaPageTone(slides.getOrNull(pager.currentPage)?.image)"))
        // 全局种子与首页底色同样只跟稳定页；结果按 url 缓存在 PosterColors（已有取舍缓存）。
        val seed = cinema.substring(cinema.indexOf("internal fun CarouselTintSeed("), cinema.indexOf("internal fun carouselSeedUrl"))
        assertTrue(seed.contains("pager.settledPage"))
        assertFalse(seed.contains("pager.currentPage"))
        assertTrue(cinema.contains("PosterColors.palette(url!!)"))
        assertTrue(cinema.contains("PosterColors.ensure(context, url!!)"))
    }
}
