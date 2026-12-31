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
}
