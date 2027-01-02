package com.hongguo.android

import com.hongguo.android.plugin.BangumiRecommend
import com.hongguo.android.plugin.RecHomeUi
import com.hongguo.android.plugin.RecItem
import com.hongguo.android.plugin.RecRow
import com.hongguo.android.plugin.TmdbProvider
import com.hongguo.android.plugin.hasRecImage
import com.hongguo.android.plugin.mergedRecSlides
import com.hongguo.android.plugin.platformGlassIsLight
import com.hongguo.android.plugin.rankRecItems
import com.hongguo.android.plugin.recPageFromJson
import com.hongguo.android.plugin.recPageToJson
import com.hongguo.android.plugin.recQualityScore
import com.hongguo.android.plugin.RecPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 叠幕 home-polish（Capy 同款淡彩首页 + TMDB 推荐源提质）：
 *  1. TMDB 质量筛选 / 重排：有横版剧照 + 票数 / 热度优先，无图丢弃，冷门低票数 / 非中文标题沉底；
 *  2. Hero 轮播优先高热度 + 带 backdrop 的作品，有透明 Logo 只显示 Logo 不叠文字；
 *  3. 整页随主海报做低饱和淡彩渐变（animateColorAsState），浅色深字对比安全、深色保持深底；
 *  4. 「✦ 全网热播发现 ✦」大卡柔雾融底 + 无框线预览卡；
 *  5. 「流媒体平台」单张清晰剧照 + 底部毛玻璃品牌条；「高分」居中左右露边竖版海报轮播保留。
 */
class HomePolishTest {
    private fun src(path: String): String =
        listOf(File("src/main/java/com/hongguo/android/$path"), File("app/src/main/java/com/hongguo/android/$path"))
            .first { it.exists() }.readText()

    private val recommendScreens by lazy { src("plugin/RecommendScreens.kt") }
    private val cinemaHome by lazy { src("CinemaHome.kt") }
    private val engine by lazy { src("PageEngine.kt") }

    // ---------------- 1. TMDB 推荐源质量筛选 / 重排 ----------------

    private fun item(
        id: String, title: String, score: Double = 0.0, year: String = "2025",
        cover: String = "https://image.tmdb.org/t/p/w500/p$id.jpg",
        backdrop: String = "https://image.tmdb.org/t/p/w1280/b$id.jpg",
        popularity: Double = 0.0, voteCount: Int = 0, language: String = "", provider: String = TmdbProvider.id,
    ) = RecItem(providerId = provider, id = id, title = title, cover = cover, score = score, year = year, subtitle = "",
        backdrop = backdrop, mediaType = "movie", popularity = popularity, voteCount = voteCount, originalLanguage = language)

    @Test
    fun qualityRankingPutsPopularMainstreamWithBackdropFirstAndDropsImageless() {
        val blockbuster = item("1", "星际热门", score = 7.6, popularity = 150.0, voteCount = 4200, language = "en")
        val foreignObscure = item("2", "冷门西语片", score = 8.9, popularity = 2.0, voteCount = 4, backdrop = "", language = "es")
        val imageless = item("3", "无图满分片", score = 10.0, cover = "", backdrop = "", popularity = 0.0, voteCount = 0)
        val foreignHot = item("4", "Obscure Show", score = 9.5, popularity = 120.0, voteCount = 5000, language = "en")

        assertFalse("没有任何图的条目应被判为无图", hasRecImage(imageless))
        assertTrue(recQualityScore(blockbuster) > recQualityScore(foreignObscure))
        assertTrue("票数置信度：几千票的热门应高于 4 票的冷门",
            recQualityScore(blockbuster) > recQualityScore(item("9", "同分低票", 9.5, popularity = 0.0, voteCount = 4, backdrop = "", language = "en")))

        val ranked = rankRecItems(listOf(foreignObscure, imageless, foreignHot, blockbuster))
        assertEquals("无图条目被过滤", 3, ranked.size)
        assertEquals("高热度 + 横版剧照 + 中文标题排第一", "1", ranked[0].id)
        assertEquals("非中文标题沉底（热度再高也排在中文标题之后）", "4", ranked[1].id)
        assertEquals("低票数冷门小语种沉底", "2", ranked[2].id)
        // 同分保持原顺序（稳定排序）。
        val tieA = item("a", "同分甲", score = 7.0, voteCount = 100, language = "zh")
        val tieB = item("b", "同分乙", score = 7.0, voteCount = 100, language = "zh")
        assertEquals(listOf("a", "b"), rankRecItems(listOf(tieA, tieB)).map { it.id })
        // 关掉过滤时无图条目保留但会排在最后。
        val kept = rankRecItems(listOf(imageless, blockbuster), dropImageless = false)
        assertEquals(listOf("1", "3"), kept.map { it.id })
    }

    @Test
    fun parseListPageReadsPopularityVotesAndOriginalLanguageAndCacheRoundTripKeepsThem() {
        val json = """
            {"page": 1, "total_pages": 5, "results": [
              {"id": 701, "title": "热门大片", "original_title": "Blockbuster", "poster_path": "/p701.jpg",
               "backdrop_path": "/b701.jpg", "vote_average": 8.2, "vote_count": 3200, "popularity": 188.4,
               "original_language": "en", "release_date": "2025-05-01", "genre_ids": [878]},
              {"id": 702, "title": "冷门小语种", "original_title": "Rare", "poster_path": "/p702.jpg",
               "vote_average": 9.1, "vote_count": 5, "popularity": 1.2, "original_language": "es",
               "release_date": "2024-01-01", "genre_ids": [18]}
            ]}
        """.trimIndent()
        val page = TmdbProvider.parseListPage(json, "movie")
        assertEquals(3200, page.items[0].voteCount)
        assertEquals(188.4, page.items[0].popularity, 0.01)
        assertEquals("en", page.items[0].originalLanguage)
        assertEquals(5, page.items[1].voteCount)
        assertEquals("es", page.items[1].originalLanguage)
        // 24h 缓存往返保留新字段（否则缓存读回来质量分全丢）。
        val back = recPageFromJson(recPageToJson("tmdb_list:movie_trending_all_week:1", "TMDB", page))!!
        assertEquals(page.items, back.items)
        assertEquals(RecPage(page.items, page.page, page.totalPages), back)
        // 源里实际请求路径已带 language=zh-CN（保留中文译名）。
        assertTrue(TmdbProvider.listUrl("/movie/now_playing", 1).contains("language=zh-CN"))
    }

    @Test
    fun tmdbListAndDiscoverPagesAreQualityRankedButRawParseKeepsServerOrder() {
        val recommOpen = src("plugin/RecommendOpen.kt")
        // 原始解析不改顺序（供搜索 / 详情复用）；只在首页与列表页出口做质量重排。
        assertTrue(recommOpen.contains("return p.copy(items = rankRecItems(p.items))"))
        assertTrue(recommOpen.contains("val p = parseListPage(get(http, listUrl(path, page)), defaultMediaType)"))
        assertTrue(recommOpen.contains("val p = parseListPage(get(http, discoverUrl(platform, mediaType, page)), mediaType)"))
    }

    // ---------------- 2. Hero 轮播：高热度 + backdrop + Logo 不叠字 ----------------

    @Test
    fun heroSlidesPreferHotItemsWithBackdropAndSkipForeignImageless() {
        val low = item("1", "冷门小片", score = 6.0, popularity = 1.0, voteCount = 3, backdrop = "")
        val hot = item("2", "热门大片", score = 8.4, popularity = 220.0, voteCount = 6000, language = "zh")
        val foreign = item("3", "Foreign Only", score = 9.0, popularity = 90.0, voteCount = 800, language = "en")
        val imageless = item("4", "无图", cover = "", backdrop = "", score = 9.9, voteCount = 900)
        val bgm = RecItem(BangumiRecommend.id, "9", "番剧甲", "c.jpg", score = 8.0)
        val homes = mapOf(
            TmdbProvider.id to RecHomeUi(false, listOf(RecRow("tmdb_trending_week", "本周热门", listOf(low, imageless, foreign, hot)))),
            BangumiRecommend.id to RecHomeUi(false, listOf(RecRow("bgm_1", "今日放送", listOf(bgm)))),
        )
        val slides = mergedRecSlides(homes, listOf(BangumiRecommend, TmdbProvider))
        assertEquals("有 backdrop 的高热度中文作品领衔 Hero", "2", slides.first().id)
        assertEquals("无图与外文标题不进轮播", setOf("1", "2", "9"), slides.map { it.id }.toSet())
        assertTrue("无 backdrop 的低票数作品排在带 backdrop / 高分之后", slides.map { it.id }.indexOf("1") > slides.map { it.id }.indexOf("9"))
        assertEquals(3, slides.size)
    }

    @Test
    fun heroPrefetchesTmdbDetailForLogoAndNeverOverlaysTextWhenLogoLoads() {
        // 推荐首页：轮播条里的 TMDB 条目排队预取详情（含 images.logos → parseLogo 的 logo）。
        assertTrue(recommendScreens.contains("slideItems.filter { it.providerId == TmdbProvider.id }.forEach(rec::ensureDetail)"))
        assertTrue(recommendScreens.contains("logo = d?.logo.orEmpty()"))
        // 轮播页数据带 logo 字段。
        assertTrue(cinemaHome.contains("val logo: String = \"\")"))
        // 有 Logo 时只渲染 Logo（testTag cinema_slide_logo），文字标题只在「没有 Logo」或「Logo 加载失败」两个分支出现。
        val carousel = cinemaHome.substring(cinemaHome.indexOf("internal fun CinemaCarousel("))
        assertTrue(carousel.contains("testTag(\"cinema_slide_logo\")"))
        assertTrue(carousel.contains("onError = { logoFailed = true }"))
        assertTrue(carousel.contains("if (logoFailed) CinemaSlideTitle(slide.title, colors)"))
        assertTrue(carousel.contains("} else CinemaSlideTitle(slide.title, colors)"))
        assertEquals("文字标题只有 Logo 失败回退 / 无 Logo 两处入口",
            2, Regex("CinemaSlideTitle\\(slide\\.title, colors\\)").findAll(carousel).count())
        // TMDB 详情解析继续走 parseLogo（有 Logo 的数据源）。
        val recOpen = src("plugin/RecommendOpen.kt")
        assertTrue(recOpen.contains("logo = parseLogo(o)"))
    }

    // ---------------- 3. 整页随 Hero 主海报淡彩渐变 ----------------

    @Test
    fun homeWashIsPastelWithReadableDarkTextAndStaysDarkInDarkMode() {
        fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        val ink = argb(0x1B, 0x1B, 0x1F)
        val white = argb(255, 255, 255)
        val seeds = listOf(argb(0x1E, 0x6F, 0x8C), argb(0xE8, 0xD8, 0xC0), argb(0xF0, 0xA0, 0xC8), argb(0x22, 0x88, 0x44),
            argb(20, 40, 255), argb(0x41, 0x4A, 0x51), argb(250, 250, 250), argb(5, 5, 5))
        for (seed in seeds) for (strength in TintStrength.entries) {
            val light = PosterColorMath.cinemaBackdrop(seed, false, strength)
            val wash = PosterColorMath.homeWash(light, false)
            val top = wash[0]; val bottom = wash[1]
            assertTrue("浅色淡彩顶端对深字对比度 ≥ 7: ${PosterColorMath.contrast(ink, top)}",
                PosterColorMath.contrast(ink, top) >= 7.0)
            assertTrue("浅色淡彩底端对深字对比度 ≥ 7: ${PosterColorMath.contrast(ink, bottom)}",
                PosterColorMath.contrast(ink, bottom) >= 7.0)
            assertTrue("渐变顶比底更浅", PosterColorMath.lstar(top) > PosterColorMath.lstar(bottom))
            assertTrue("淡彩保持低饱和（不刺眼）", PosterColorMath.rgbToHsl(top)[1] <= .42f + .001f)

            val dark = PosterColorMath.cinemaBackdrop(seed, true, strength)
            val dw = PosterColorMath.homeWash(dark, true)
            assertTrue("深色模式顶色仍是深底 L*<22: ${PosterColorMath.lstar(dw[0])}", PosterColorMath.lstar(dw[0]) < 22f)
            assertTrue("深色模式底色仍是深底 L*<22: ${PosterColorMath.lstar(dw[1])}", PosterColorMath.lstar(dw[1]) < 22f)
            assertTrue("深色模式白字可读", PosterColorMath.contrast(white, dw[1]) >= 4.5)
        }
        // 纯灰海报保持近灰（s < 0.08），不被硬染成彩色。
        val greyLight = PosterColorMath.homeWash(PosterColorMath.cinemaBackdrop(argb(120, 120, 122), false), false)
        assertTrue(PosterColorMath.rgbToHsl(greyLight[0])[1] < .08f)
    }

    @Test
    fun recommendHomeUsesAnimatedPastelGradientPerSettledPage() {
        assertTrue(recommendScreens.contains("val tone = cinemaPageTone(slides.getOrNull(pager.settledPage)?.image)"))
        assertTrue(recommendScreens.contains("PosterColorMath.homeWash(tone.toArgb(), darkTheme)"))
        assertTrue(recommendScreens.contains("animateColorAsState(Color(wash[0])"))
        assertTrue(recommendScreens.contains("animateColorAsState(Color(wash[1])"))
        assertTrue(recommendScreens.contains("tone = washTop"))
        assertTrue(recommendScreens.contains("bottomTone = washBottom"))
        assertTrue("轮播渐隐落到渐变所在高度的颜色", recommendScreens.contains("val carouselTone = lerp(washTop, washBottom"))
        assertTrue(cinemaHome.contains("bottomTone: Color = tone"))
        assertTrue(cinemaHome.contains("Brush.verticalGradient(listOf(tone, bottomTone))"))
    }

    // ---------------- 4. ✦ 全网热播发现 ✦ 柔雾融底 + 无框预览卡 ----------------

    @Test
    fun playlistBigCardSoftDissolveAndBorderlessPreviewCards() {
        val playlist = engine.substring(engine.indexOf("internal fun PlaylistBigCard("), engine.indexOf("private fun PagePlaylist("))
        // 多段柔雾渐变把全幅剧照融进同系淡彩卡底。
        assertTrue(playlist.contains("0.46f to base.copy(alpha = .18f)"))
        assertTrue(playlist.contains("0.62f to base.copy(alpha = .46f)"))
        assertTrue(playlist.contains("0.76f to base.copy(alpha = .74f)"))
        assertTrue(playlist.contains("0.88f to base.copy(alpha = .92f)"))
        // 卡底向页面淡彩底（backgroundWithCard）靠，不再是硬灰。
        assertTrue(playlist.contains("lerp(avg, colors.backgroundWithCard, .72f)"))
        // 标题 + 左右对齐的「精选… / 共 N 部」保持。
        assertTrue(playlist.contains("Text(\"精选\$kind\""))
        assertTrue(playlist.contains("Text(\"共 \${cards.size} 部\""))
        // 预览卡不再套 PeImage / COUI Card 容器（无生硬框线）。
        assertFalse(playlist.contains("PeImage(c.wide"))
        assertTrue(playlist.contains("clip(SquircleShape(ImageRadius))"))
        assertTrue(playlist.contains("rememberSizedRequest(c.wide, 125.dp, 70.dp)"))
    }

    // ---------------- 5. 流媒体平台毛玻璃条 + 高分居中露边轮播 ----------------

    @Test
    fun streamingCardsUseOneClearPosterAndBlurredGlassBrandBar() {
        val card = recommendScreens.substring(recommendScreens.indexOf("private fun TmdbPlatformCard("), recommendScreens.indexOf("private val PrimeBlue"))
        // 单张清晰剧照铺满（不再斜叠三张）。
        assertTrue(card.contains("rememberSizedRequest(poster, posterWidth, posterHeight)"))
        assertFalse("斜叠堆砌已移除", recommendScreens.contains("tiltedPoster"))
        // 底部毛玻璃品牌条：模糊垫底 + 半透明磨砂 + 顶边高光细线 + 字标。
        assertTrue(card.contains("rec_stream_glass_"))
        assertTrue(card.contains("rememberSizedRequest(poster, 48.dp, 48.dp)"))
        assertTrue(card.contains(".blur(14.dp)"))
        assertTrue(card.contains("platformGlassIsLight(platform.id)"))
        assertTrue(card.contains("PlatformWordmark(platform.id)"))
        assertTrue(recommendScreens.contains("internal fun platformGlassIsLight(platformId: String): Boolean"))
        // 浅磨砂（Disney+ / Apple tv+ / Prime）、深磨砂（Netflix / HBO / Hulu）。
        assertTrue(platformGlassIsLight("disney") && platformGlassIsLight("appletv") && platformGlassIsLight("prime"))
        assertFalse(platformGlassIsLight("netflix") || platformGlassIsLight("hbomax") || platformGlassIsLight("hulu"))
    }

    @Test
    fun topRatedSectionKeepsCenteredPeekingPosterPager() {
        assertTrue(recommendScreens.contains("RecSectionStyle.POSTER_STACK -> PageCardsView(cards, PageView.POSTER_STACK)"))
        assertTrue(engine.contains("PageView.POSTER_STACK -> PeStack(shown, 2f / 3f, 0.617f"))
        val stack = engine.substring(engine.indexOf("private fun PeStack("), engine.indexOf("// 片单视图") .let { if (it > 0) it else engine.length })
        assertTrue("HorizontalPager + contentPadding 居中放大主海报", stack.contains("HorizontalPager(pager, Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = (screen - itemWidth) / 2)"))
        assertTrue("左右邻居缩小露边", stack.contains("val scale = 1f - (1f - sideScale) * offset"))
        assertTrue("下方居中粗体片名", stack.contains("PeTitle(current.title, Modifier.fillMaxWidth(), bold = true, center = true, size = 15f)"))
    }
}
