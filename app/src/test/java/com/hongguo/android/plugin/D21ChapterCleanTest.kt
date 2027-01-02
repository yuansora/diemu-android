package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * d21：beta 8 真机录屏（黑色五叶草 第二季，用户的动漫规则源）里选集混进整页导航链接、推荐作品、真集重复。
 * 样例照录屏里的页面结构写：线路节点写得太宽（整个 body 下的 div 都算线路，外层包内层），
 * 里面有顶部导航、标签、「最近更新」小块、两条真线路、右侧推荐（别的作品的播放页）。
 */
class D21ChapterCleanTest {
    private val rule = KazumiRuleEngine.parseRule(
        """{"name":"样例","api":"1","type":"anime","version":"1.0","baseURL":"https://anime.example.invalid/",
        "searchURL":"https://anime.example.invalid/s?wd=@keyword","searchList":"//li","searchName":"//a","searchResult":"//a/@href",
        "chapterRoads":"//div[contains(@class,'box')]","chapterResult":"//a"}""",
    )

    private fun eps(road: Int, range: IntProgression) = range.joinToString("") { "<a href=\"/play/3521-$road-$it.html\">第${"%02d".format(it)}集</a>" }

    private val html = """<html><body>
        <div class="box nav"><a href="/">首页</a><a href="/type/new.html">新番</a><a href="/type/1.html">番剧</a><a href="/topic/ai.html">Ai女友陪聊</a>
          <a href="/search.html">高级索引</a><a href="#">简介</a><a href="javascript:void(0)">0</a><a href="/tag/qihuan.html">奇幻</a></div>
        <div class="box all">
          <div class="box latest">${eps(1, 9..13)}</div>
          <div class="box road">${eps(1, 1..13)}</div>
          <div class="box road">${eps(2, 13 downTo 1)}<a href="/play/3521-2-5.html">第05集</a></div>
          <div class="box rec"><a href="/play/1288-1-1.html">一拳超人</a><a href="/play/2001-1-1.html">猎人OVA</a><a href="/random.html">随机推荐</a></div>
        </div>
    </body></html>"""

    @Test
    fun keepsOnlyThisWorksEpisodesPerRoad() {
        val roads = KazumiRuleEngine.parseChapters(html, rule, "/detail/3521.html")
        assertEquals(listOf("播放线路1", "播放线路2"), roads.map { it.name })
        assertEquals((1..13).map { "第%02d集".format(it) }, roads[0].episodes.map { it.name })
        assertTrue(roads[0].episodes.all { it.url.startsWith("https://anime.example.invalid/play/3521-1-") })
        // 第二条线路：去重、按集号排序。
        assertEquals((1..13).map { "第%02d集".format(it) }, roads[1].episodes.map { it.name })
        assertTrue(roads[1].episodes.all { it.url.contains("/play/3521-2-") })
        val names = roads.flatMap { it.episodes }.map { it.name }
        listOf("首页", "新番", "一拳超人", "猎人OVA", "随机推荐", "Ai女友陪聊", "0").forEach { assertTrue(it !in names) }
    }

    @Test
    fun withoutDetailIdUsesMostCommonWork() {
        val roads = KazumiRuleEngine.parseChapters(html, rule)
        assertEquals(2, roads.size)
        assertTrue(roads.flatMap { it.episodes }.none { it.url.contains("/play/1288-") })
    }

    @Test
    fun fallsBackWhenNothingLooksLikeEpisodes() {
        val roads = KazumiRuleEngine.cleanRoads(listOf(listOf(AnimeEpisode("正片", "https://x.invalid/v/a.html"), AnimeEpisode("正片", "https://x.invalid/v/a.html"))))
        assertEquals(1, roads.single().episodes.size)
    }

    @Test fun keepsEpisodeArtWithItsLinkWhenReordering() {
        val html = """<div class="box"><img src="/series.jpg">
            <a href="/play/3521-1-2.html" data-cover="//cdn.example.invalid/2.jpg">第02集</a>
            <a href="/play/3521-1-1.html"><img src="data:image/gif;base64,aa" data-src="./1.jpg">第01集</a>
            <a href="/play/3521-1-3.html">第03集</a></div>"""
        val episodes = KazumiRuleEngine.parseChapters(html, rule, "/detail/3521.html").single().episodes
        assertEquals(listOf("https://anime.example.invalid/detail/1.jpg", "https://cdn.example.invalid/2.jpg", ""), episodes.map { it.cover })
    }

    @Test fun stillsNeverUseSeriesPlaceholdersOrAnotherSeason() {
        val paths = listOf("https://a.invalid/poster", "https://a.invalid/poster", "https://a.invalid/3", "file:///tmp/1", "")
        assertEquals(listOf(null, null, paths[2], null, null), EpisodeCovers.uniqueStills(paths))
        val tmdb = """{"season_number":2,"episodes":[
            {"season_number":2,"episode_number":1,"still_path":"/one.jpg"},
            {"season_number":1,"episode_number":2,"still_path":"/wrong.jpg"},
            {"season_number":2,"episode_number":3,"still_path":null}]}"""
        assertEquals(mapOf("1" to "https://image.tmdb.org/t/p/w300/one.jpg"), TmdbProvider.parseSeasonStills(tmdb, 2))
        assertTrue(TmdbProvider.parseSeasonStills(tmdb, 1).isEmpty())
        val maze = """[{"season":2,"number":1,"image":{"medium":null,"original":"https://a.invalid/1"}},
            {"season":1,"number":2,"image":{"original":"https://a.invalid/wrong"}}]"""
        assertEquals(mapOf("1" to "https://a.invalid/1"), EpisodeCovers.parseTvmazeEpisodes(maze, 2))
        assertEquals("show", EpisodeCovers.baseTitle("Show S02"))
        assertEquals("3", EpisodeCovers.coverNumber("S02E03", 2))
        assertEquals(null, EpisodeCovers.coverNumber("S01E03", 2))
        assertEquals(null, EpisodeCovers.coverNumber("SP03", 2))
        assertEquals(null, EpisodeCovers.coverNumber("第3集 预告", 2))
        assertEquals("12", EpisodeCovers.coverNumber("第十二集", 2))
    }

    @Test fun playerKeepsTheDetailsArtworkAcrossSourceAliasesAndRoadChanges() {
        val artwork = RecItem("tmdb", "42", "列车 第二季", "", year = "2026", mediaType = "tv").episodeArtwork()
        val anime = AnimePlayRequest(AnimeSearchItem("源", "别名", "/show"), emptyList(), 0, 0, artwork = artwork)
        val vod = VodPlayRequest(VodItem("站", "1", "另一个名字"), emptyList(), 0, 0, artwork = artwork)
        val expected = EpisodeCovers.frameKey("列车 第二季", "第3集", "2026")
        for (current in listOf(anime.copy(road = 1, episode = 2).artwork, vod.copy(episode = 2).artwork)) {
            assertEquals(expected, current.frameKeys("S02E03", "别名").first())
            assertEquals(EpisodeCovers.remoteKey("列车 第二季", "2026", null, "42"), current.remoteKey)
            assertTrue(expected != current.copy(year = "2025").frameKeys("第3集", "别名").first())
            assertEquals(listOf(expected), current.frameKeys("第3集", "列车 第一季"))
        }
    }

    @Test fun stillsUseOnlySeriesIdsAndPreserveTheSourceYearWithoutRecommendations() {
        val movie = RecItem("tmdb", "91", "来信", "", mediaType = "movie")
        assertEquals(null, movie.episodeArtwork().tmdbId)
        assertEquals("91", movie.copy(providerId = "tvmaze").episodeArtwork().tvmazeId)
        val vod = VodPlayRequest(VodItem("站", "1", "来信", year = "2024"), emptyList(), 0, 0)
        assertEquals(EpisodeArtwork("来信", "2024"), vod.artwork)
        assertEquals(listOf("来信@2024#3", "别名@2024#3"), vod.artwork.frameKeys("第3集", "别名"))
    }
}
