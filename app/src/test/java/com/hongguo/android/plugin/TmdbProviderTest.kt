package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 下一包：TMDB JSON 解析（含 aliases / backdrop / 评分 / 流媒体 provider URL 构造）与 24h 本地缓存。 */
class TmdbProviderTest {
    private val listJson = """
        {
          "page": 1,
          "results": [
            {"id": 101, "media_type": "movie", "title": "流浪地球", "original_title": "The Wandering Earth",
             "poster_path": "/p1.jpg", "backdrop_path": "/b1.jpg", "vote_average": 7.8, "release_date": "2019-02-05",
             "overview": "太阳即将毁灭，人类启动流浪地球计划。", "genre_ids": [878, 12]},
            {"id": 202, "media_type": "tv", "name": "三体", "original_name": "Three-Body", "poster_path": "/p2.jpg",
             "backdrop_path": "/b2.jpg", "vote_average": 8.4, "first_air_date": "2023-01-15", "overview": "物理学家发现的反常。",
             "genre_ids": [18, 878, 16]},
            {"id": 303, "media_type": "person", "name": "某人"},
            {"id": 404, "media_type": "movie", "title": "", "original_title": "", "vote_average": 0},
            {"id": 505, "media_type": "movie", "title": "默默", "original_title": "默默", "poster_path": "", "vote_average": 0, "release_date": ""}
          ]
        }
    """.trimIndent()

    @Test fun parseListReadsTitleAliasesBackdropScoreYearGenres() {
        val items = TmdbProvider.parseList(listJson, "movie")
        // person 与无标题条目被跳过。
        assertEquals(listOf("101", "202", "505"), items.map { it.id })
        items.forEach { assertEquals(TmdbProvider.id, it.providerId) }

        val movie = items[0]
        assertEquals("流浪地球", movie.title)
        assertEquals(listOf("The Wandering Earth"), movie.aliases)
        assertEquals("https://image.tmdb.org/t/p/w500/p1.jpg", movie.cover)
        assertEquals("https://image.tmdb.org/t/p/w1280/b1.jpg", movie.backdrop)
        assertEquals(7.8, movie.score, 0.001)
        assertEquals("2019", movie.year)
        assertEquals("movie", movie.mediaType)
        assertEquals("太阳即将毁灭，人类启动流浪地球计划。", movie.summary)
        assertTrue(movie.genres.containsAll(listOf("科幻", "冒险")))

        val tv = items[1]
        assertEquals("三体", tv.title)
        assertEquals(listOf("Three-Body"), tv.aliases)
        assertEquals("2023", tv.year)
        assertEquals("tv", tv.mediaType)
        assertTrue(tv.anime) // genre_ids 含 16 动画
        assertTrue(tv.subtitle.startsWith("剧集"))

        val plain = items[2]
        assertEquals("默默", plain.title)
        // 原名与标题相同不进 aliases；没有日期年份为空。
        assertTrue(plain.aliases.isEmpty())
        assertEquals("", plain.year)
        assertEquals("", plain.cover)
        assertEquals("", plain.backdrop)
    }

    @Test fun streamingProvidersAndDiscoverUrlsUseOfficialProviderIds() {
        val ids = TmdbProvider.STREAMING.associate { it.name to it.providerIds }
        assertEquals("8", ids["Netflix"])
        assertEquals("337", ids["Disney+"])
        assertEquals("350", ids["Apple TV+"])
        assertEquals("1899|384", ids["HBO Max"])
        assertEquals("9", ids["Prime Video"])
        assertEquals("15", ids["Hulu"])
        assertEquals("531", ids["Paramount+"])

        val netflix = TmdbProvider.STREAMING.first { it.name == "Netflix" }
        val tvUrl = TmdbProvider.discoverUrl(netflix)
        assertTrue(tvUrl.startsWith("https://api.themoviedb.org/3/discover/tv?"))
        assertTrue(tvUrl.contains("with_watch_providers=8&"))
        assertTrue(tvUrl.contains("watch_region=US"))
        assertTrue(tvUrl.contains("language=zh-CN"))
        assertEquals(tvUrl.replace("page=1", "page=3"), TmdbProvider.discoverUrl(netflix, "tv", page = 3))

        val movieUrl = TmdbProvider.discoverUrl(netflix, "movie")
        assertTrue(movieUrl.startsWith("https://api.themoviedb.org/3/discover/movie?"))

        val hbo = TmdbProvider.STREAMING.first { it.name == "HBO Max" }
        val hboUrl = TmdbProvider.discoverUrl(hbo)
        // 两个 provider id 用 | 连接（URL 编码为 %7C），任一平台可看。
        assertTrue(hboUrl.contains("with_watch_providers=1899%7C384&"))
    }

    @Test fun parseDetailReadsBackdropGenresCastAndAliases() {
        val json = """
            {
              "id": 101, "title": "流浪地球", "original_title": "The Wandering Earth", "overview": "太阳危机。",
              "backdrop_path": "/hero.jpg",
              "genres": [{"id": 878, "name": "Science Fiction"}, {"id": 12, "name": "Adventure"}],
              "alternative_titles": {"titles": [
                {"iso_3166_1": "CN", "title": "流浪地球"}, {"iso_3166_1": "HK", "title": "流浪地球：飞跃2020"},
                {"iso_3166_1": "US", "title": "The Wandering Earth"}
              ]},
              "credits": {"cast": [
                {"name": "吴京", "character": "刘培强", "profile_path": "/wj.jpg"},
                {"name": "刘德华", "character": "图恒宇", "profile_path": "/ldh.jpg"},
                {"name": "", "character": "无名"}
              ]}
            }
        """.trimIndent()
        val d = TmdbProvider.parseDetail(json, "movie")
        assertEquals("太阳危机。", d.summary)
        assertEquals(listOf("科幻", "冒险"), d.genres)
        assertEquals("https://image.tmdb.org/t/p/w1280/hero.jpg", d.backdrop)
        assertEquals(2, d.cast.size)
        assertEquals("吴京", d.cast[0].name)
        assertEquals("刘培强", d.cast[0].role)
        assertEquals("https://image.tmdb.org/t/p/w185/wj.jpg", d.cast[0].avatar)
        // aliases 含 original_title 与 alternative_titles；与标题重复的去掉。
        assertTrue(d.aliases.contains("The Wandering Earth"))
        assertTrue(d.aliases.contains("流浪地球：飞跃2020"))
        assertFalse(d.aliases.contains("流浪地球"))
        assertTrue(TmdbProvider.parseDetail("not-json").summary.isEmpty())
    }

    @Test fun recommendationRowCacheRoundTripKeepsAliasesBackdropAndGenres() {
        val rows = listOf(RecRow("tmdb_trending_week", "本周热门", listOf(
            RecItem("tmdb", "101", "流浪地球", "https://image.tmdb.org/t/p/w500/p1.jpg", 7.8, "2019", "电影 · 科幻 冒险",
                "简介", anime = false, backdrop = "https://image.tmdb.org/t/p/w1280/b1.jpg", genres = listOf("科幻", "冒险"),
                mediaType = "movie", aliases = listOf("The Wandering Earth")),
        )))
        val decoded = recRowsFromJson(recRowsToJson(rows))
        assertEquals(rows, decoded)
        assertTrue(recRowsFromJson("garbage").isEmpty())
    }

    @Test fun diskCacheIsFreshFor24HoursAndPersistsAcrossInstances() {
        val dir = Files.createTempDirectory("rec-cache-test").toFile()
        val file = File(dir, "rec_cache.json")
        var clock = 1_800_000_000_000L
        val cache = RecDiskCache(file) { clock }
        assertNull(cache.get("home:tmdb"))
        cache.put("home:tmdb", "value-1")
        assertEquals("value-1", cache.get("home:tmdb"))
        assertTrue(file.isFile)

        // 24 小时内仍有效（86400s 前一毫秒）。
        clock += RecDiskCache.TTL_MS - 1
        assertEquals("value-1", cache.get("home:tmdb"))
        // 满 24 小时过期（86400s 整）。
        clock += 1
        assertNull(cache.get("home:tmdb"))

        assertTrue(RecDiskCache.fresh(1000L, 1000L + RecDiskCache.TTL_MS - 1))
        assertFalse(RecDiskCache.fresh(1000L, 1000L + RecDiskCache.TTL_MS))
        assertEquals(86_400_000L, RecDiskCache.TTL_MS)

        // 新实例（模拟重启 App）读取同一份磁盘缓存；过期时间仍按时间戳判断。
        cache.put("home:tmdb", "value-2")
        val reopened = RecDiskCache(file) { clock + 1000L }
        assertEquals("value-2", reopened.get("home:tmdb"))
        val expired = RecDiskCache(file) { clock + RecDiskCache.TTL_MS }
        assertNull(expired.get("home:tmdb"))

        dir.deleteRecursively()
    }

    @Test fun imageUrlHelperHandlesBlankAndLeadingSlash() {
        assertEquals("", TmdbProvider.posterUrl(""))
        assertEquals("https://image.tmdb.org/t/p/w500/a.jpg", TmdbProvider.posterUrl("/a.jpg"))
        assertEquals("https://image.tmdb.org/t/p/w500/a.jpg", TmdbProvider.posterUrl("a.jpg"))
        assertNotNull(TmdbProvider.discoverUrl(TmdbProvider.STREAMING.first()))
    }
}
