package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 推荐页改版（照 Capy 录屏）+ TMDB 分页：
 *  - 分页参数构造（page=2）、total_pages 解析、页缓存往返；
 *  - 首页「片单列表」聚合大卡与「热映 / 高分」分区的数据来源；
 *  - 评分行按来源格式化（TMDB 百分比 / Bangumi 8.3），不造假。
 */
class RecPagingTest {
    @Test fun thirdPagePrefetchStartsWhenTheLastFivePostersEnterTheGrid() {
        // 两页共 40 部，第 36 部在第 12 行（下标 11），第 14 行只有第 40 部。
        assertFalse(recListNearEnd(itemCount = 40, lastVisibleIndex = 10, hasMediaTabs = false))
        assertTrue(recListNearEnd(itemCount = 40, lastVisibleIndex = 11, hasMediaTabs = false))
        assertTrue(recListNearEnd(itemCount = 40, lastVisibleIndex = 13, hasMediaTabs = false))
        assertTrue(recListNearEnd(itemCount = 40, lastVisibleIndex = 14, hasMediaTabs = false))
        // 加入第 3 页后，原来的页脚位置不再触发预取。
        assertFalse(recListNearEnd(itemCount = 60, lastVisibleIndex = 14, hasMediaTabs = false))
        assertTrue(recListNearEnd(itemCount = 60, lastVisibleIndex = 18, hasMediaTabs = false))
    }

    @Test fun mediaTabsAndEmptyRowsDoNotCountAsVisiblePosters() {
        assertFalse(recListNearEnd(itemCount = 40, lastVisibleIndex = 11, hasMediaTabs = true))
        assertTrue(recListNearEnd(itemCount = 40, lastVisibleIndex = 12, hasMediaTabs = true))
        assertFalse(recListNearEnd(itemCount = 0, lastVisibleIndex = 1, hasMediaTabs = true))
        assertFalse(recListNearEnd(itemCount = 2, lastVisibleIndex = -1, hasMediaTabs = false))
        assertFalse(recListNearEnd(itemCount = 2, lastVisibleIndex = 0, hasMediaTabs = true))
        assertTrue(recListNearEnd(itemCount = 2, lastVisibleIndex = 1, hasMediaTabs = true))
    }

    private val series = RecItem("tmdb", "32", "剧集", "c", mediaType = "tv")
    private val movie = RecItem("tmdb", "32", "电影", "c", mediaType = "movie")
    private val platform = RecSectionSource.TmdbPlatformSource(TmdbPlatform("sample", "样例", "2"))
    private val section = RecSection("stream", "样例", RecSectionStyle.WIDE, listOf(series), source = platform)

    @Test fun switchingMediaStartsAtOneAndIsolatesLateResponsesEvenAfterSwitchingBack() {
        val oldTv = RecListPager(section, "tv")
        assertEquals(2, oldTv.requestedPage)
        val movies = RecListPager(section, "movie")
        assertEquals(platform.copy(mediaType = "movie"), movies.source)
        assertTrue(movies.items.isEmpty())
        assertEquals(1, movies.requestedPage)
        movies.receive(RecPage(listOf(movie), page = 1, totalPages = 2))
        assertEquals(2, movies.requestedPage)
        val newTv = RecListPager(section, "tv")
        oldTv.receive(RecPage(page = 2, failed = true))
        movies.receive(RecPage(listOf(movie), page = 2, totalPages = 2))
        assertFalse(newTv.failed)
        assertEquals(2, newTv.requestedPage)
        assertEquals(listOf(series), newTv.items)
    }

    @Test fun errorsPauseAutomaticPagingAndRetryTheSamePageWithoutLosingRows() {
        val pager = RecListPager(section, "movie")
        pager.receive(RecPage(failed = true))
        assertTrue(pager.failed)
        pager.requestMore()
        assertNull(pager.requestedPage)
        pager.requestMore(retry = true)
        assertEquals(1, pager.requestedPage)
        pager.receive(RecPage(listOf(movie), page = 1, totalPages = 3))
        pager.receive(RecPage(page = 2, failed = true))
        assertEquals(listOf(movie), pager.items)
        pager.requestMore()
        assertNull(pager.requestedPage)
        pager.requestMore(retry = true)
        assertEquals(2, pager.requestedPage)
        assertFalse(pager.failed)
        pager.receive(RecPage(page = 2, totalPages = 3))
        assertNull(pager.requestedPage)
        pager.requestMore()
        assertEquals(3, pager.requestedPage)
    }

    @Test fun mixedListDeduplicatesWithinAndAcrossPagesWithoutMergingMovieAndTvIds() {
        val pager = RecListPager(section.copy(source = RecSectionSource.TmdbList("/trending/all/week")), "tv")
        pager.receive(RecPage(listOf(series, movie, movie), page = 2, totalPages = 2))
        assertEquals(listOf(series, movie), pager.items)
        pager.requestMore()
        assertNull(pager.requestedPage)
        assertFalse(pager.hasMore)
    }

    @Test fun staticSectionsAndSinglePageResultsNeverFetchAnExtraPage() {
        val fixed = RecListPager(section.copy(source = null), "tv")
        fixed.requestMore()
        assertNull(fixed.requestedPage)
        assertEquals(listOf(series), fixed.items)
        val movies = RecListPager(section, "movie")
        movies.receive(RecPage(listOf(movie)))
        assertNull(movies.requestedPage)
        assertFalse(movies.hasMore)
    }

    private val page2Json = """
        {
          "page": 2,
          "total_pages": 37,
          "total_results": 740,
          "results": [
            {"id": 501, "name": "第二页剧集", "original_name": "Page Two Show", "poster_path": "/p501.jpg",
             "backdrop_path": "/b501.jpg", "vote_average": 8.1, "first_air_date": "2025-03-01", "overview": "简介一",
             "genre_ids": [18, 80]},
            {"id": 502, "name": "第二页另一部", "poster_path": "/p502.jpg", "vote_average": 7.4, "first_air_date": "2024-06-01"}
          ]
        }
    """.trimIndent()

    @Test fun listUrlCarriesRealPageNumber() {
        assertEquals("https://api.themoviedb.org/3/trending/all/week?language=zh-CN&page=1", TmdbProvider.listUrl("/trending/all/week"))
        assertEquals("https://api.themoviedb.org/3/trending/all/week?language=zh-CN&page=2", TmdbProvider.listUrl("/trending/all/week", 2))
        assertEquals("https://api.themoviedb.org/3/movie/now_playing?language=zh-CN&page=2", TmdbProvider.listUrl("/movie/now_playing", 2))
        assertEquals("https://api.themoviedb.org/3/tv/popular?language=zh-CN&page=3", TmdbProvider.listUrl("/tv/popular", 3))
        // page < 1 收敛到第 1 页；path 已带查询串时用 & 接。
        assertEquals("https://api.themoviedb.org/3/tv/popular?language=zh-CN&page=1", TmdbProvider.listUrl("/tv/popular", 0))
        assertTrue(TmdbProvider.listUrl("/trending/all/week?region=US", 2).contains("?region=US&language=zh-CN&page=2"))
    }

    @Test fun discoverUrlPage2ForTvAndMovie() {
        val netflix = TmdbProvider.STREAMING.first { it.id == "netflix" }
        val tv = TmdbProvider.discoverUrl(netflix, "tv", page = 2)
        assertTrue(tv.startsWith("https://api.themoviedb.org/3/discover/tv?"))
        assertTrue(tv.contains("with_watch_providers=8&"))
        assertTrue(tv.endsWith("&page=2"))
        val movie = TmdbProvider.discoverUrl(netflix, "movie", page = 2)
        assertTrue(movie.startsWith("https://api.themoviedb.org/3/discover/movie?"))
        assertTrue(movie.contains("with_watch_providers=8&"))
        assertTrue(movie.endsWith("&page=2"))
    }

    @Test fun parseListPageReadsPageAndTotalPages() {
        val page = TmdbProvider.parseListPage(page2Json, "tv")
        assertEquals(listOf("501", "502"), page.items.map { it.id })
        assertEquals(2, page.page)
        assertEquals(37, page.totalPages)
        assertFalse(page.failed)
        assertEquals("第二页剧集", page.items[0].title)
        assertEquals(listOf("Page Two Show"), page.items[0].aliases)

        // 缺少 total_pages / 坏 JSON：不崩溃，页数按当前页算。
        val plain = TmdbProvider.parseListPage("""{"page": 3, "results": []}""", "movie")
        assertTrue(plain.items.isEmpty())
        assertEquals(3, plain.page)
        assertEquals(3, plain.totalPages)
        assertEquals(RecPage(), TmdbProvider.parseListPage("not-json", "movie"))
        // 旧 parseList 行为不变。
        assertEquals(2, TmdbProvider.parseList(page2Json, "tv").size)
    }

    @Test fun pageCacheRoundTrip() {
        val page = RecPage(
            listOf(RecItem("tmdb", "501", "第二页剧集", "https://image.tmdb.org/t/p/w500/p501.jpg", 8.1, "2025", "剧集 · 剧情 犯罪",
                backdrop = "https://image.tmdb.org/t/p/w1280/b501.jpg", genres = listOf("剧情", "犯罪"), mediaType = "tv")),
            page = 2, totalPages = 37,
        )
        val text = recPageToJson("tmdb_stream:netflix:tv:2", "Netflix", page)
        val back = recPageFromJson(text)!!
        assertEquals(page.items, back.items)
        assertEquals(2, back.page)
        assertEquals(37, back.totalPages)
        assertNull(recPageFromJson("garbage"))
        // 空页不入缓存（返回 null）。
        assertNull(recPageFromJson(recPageToJson("k", "t", RecPage(emptyList(), 2, 37))))
    }

    @Test fun ratingTextUsesRealScalesPerProvider() {
        assertEquals("72%", recRatingText(TmdbProvider.id, 7.2))
        assertEquals("83%", recRatingText(TmdbProvider.id, 8.34))
        assertEquals("8.3", recRatingText("bangumi", 8.34))
        assertEquals("7.9", recRatingText("douban", 7.86))
        assertEquals("6.7", recRatingText("tvmaze", 6.66))
        val item = RecItem("tmdb", "1", "沙丘", "c", 8.0, "2021")
        val homes = mapOf("bangumi" to RecHomeUi(false, listOf(RecRow("b", "x", listOf(RecItem("bangumi", "2", "沙丘", "c", 8.2, "2021"))))))
        val list = recRatingList(item, homes)
        assertEquals(listOf("tmdb", "bangumi"), list.map { it.providerId })
        assertEquals(listOf("TMDB", "Bangumi"), list.map { it.name })
        assertEquals(listOf("80%", "8.2"), list.map { recRatingText(it.providerId, it.score) })
    }

    @Test fun tmdbSectionsCarryPagingSourceWithRecordingTitles() {
        fun tmdbRow(key: String, n: Int) = RecRow(key, key, (1..n).map {
            RecItem("tmdb", "$key$it", "热门剧$it", "https://image.tmdb.org/t/p/w500/p$it.jpg", 7.5, "2025",
                backdrop = "https://image.tmdb.org/t/p/w1280/b$it.jpg", mediaType = if (key.contains("tv")) "tv" else "movie")
        })
        val homes = mapOf("tmdb" to RecHomeUi(false, listOf(
            tmdbRow("tmdb_trending_week", 20), tmdbRow("tmdb_trending_day", 20), tmdbRow("tmdb_now_playing", 20),
            tmdbRow("tmdb_top_rated", 20), tmdbRow("tmdb_popular_tv", 20),
        )))
        val sections = recSections(homes, listOf(TmdbProvider))
        fun sec(key: String) = sections.first { it.key == key }
        assertEquals("热映", sec("tmdb_now").title)
        assertEquals(RecSectionStyle.WIDE, sec("tmdb_now").style)
        assertEquals(RecSectionSource.TmdbList("/movie/now_playing", "movie"), sec("tmdb_now").source)
        assertEquals("高分", sec("tmdb_top").title)
        assertEquals(RecSectionStyle.POSTER_STACK, sec("tmdb_top").style)
        assertEquals(RecSectionSource.TmdbList("/movie/top_rated", "movie"), sec("tmdb_top").source)
        assertEquals(RecSectionSource.TmdbList("/trending/all/week", "movie"), sec("tmdb_week").source)
        assertEquals(RecSectionSource.TmdbList("/trending/all/day", "movie"), sec("tmdb_today").source)
        assertEquals(RecSectionSource.TmdbList("/tv/popular", "tv"), sec("hot_tv").source)
        assertEquals(RecSectionSource.TmdbList("/tv/popular", "tv"), sec("trend_tv").source)
        // 非 TMDB 来源的分区没有分页来源（没有数据的分区干脆不出）。
        assertNull(sections.firstOrNull { it.key == "hot_movie" }?.source)
        assertNull(sections.firstOrNull { it.key == "calendar" }?.source)
    }

    @Test fun playlistAggregatesSectionsInterleavedAndClassified() {
        fun item(p: String, id: String, title: String, cover: String = "c", anime: Boolean = false, mt: String = "tv") =
            RecItem(p, id, title, cover, anime = anime, mediaType = mt)
        val sections = listOf(
            RecSection("a", "热映", RecSectionStyle.WIDE, listOf(item("tmdb", "1", "一"), item("tmdb", "2", "二"), item("tmdb", "3", "无图", cover = ""))),
            RecSection("b", "高分", RecSectionStyle.POSTER_STACK, listOf(item("tmdb", "2", "二"), item("tmdb", "4", "四", mt = "movie"))),
            RecSection("c", "日历", RecSectionStyle.CALENDAR, listOf(item("bangumi", "9", "日历里的"))),
        )
        val list = recPlaylistItems(sections)
        // 交错取、去重、跳过无图、不带日历分区：a1, b2(重复去掉后是 a2), ...
        assertEquals(listOf("一", "二", "四"), list.map { it.title })
        assertEquals("电影", recPlaylistKind(listOf(item("tmdb", "1", "x", mt = "movie"), item("tmdb", "2", "y", mt = "movie"), item("tmdb", "3", "z"))))
        assertEquals("动画", recPlaylistKind(listOf(item("bangumi", "1", "x", anime = true), item("bangumi", "2", "y", anime = true))))
        assertEquals("剧集", recPlaylistKind(listOf(item("tmdb", "1", "x"), item("tmdb", "2", "y"))))
    }
}
