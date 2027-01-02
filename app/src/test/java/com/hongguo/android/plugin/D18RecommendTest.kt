package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** d18：「推荐」只有一个入口；三家数据混排；统一搜索合并去重，可播放的在前。 */
class D18RecommendTest {
    private fun rec(p: String, id: String, t: String, y: String = "", cover: String = "c") = RecItem(p, id, t, cover, year = y)

    @Test fun onlyOneRecommendEntry() {
        val e = recommendEntries(setOf("douban"), emptyMap())
        assertEquals(1, e.size)
        assertEquals(RecommendHomeSource, e[0].source)
        assertEquals("推荐", e[0].name)
    }

    @Test fun legacyProviderSelectionResolvesToSingleRecommend() {
        listOf("bangumi", "douban", "tvmaze", "all").forEach {
            assertEquals(RecommendHomeSource, resolveHomeSource(HomeSource(HomeSourceKind.RECOMMEND, it), emptyList(), true))
        }
    }

    @Test fun blockedProviderHiddenFromSources() {
        val expected = mutableListOf("bangumi", "tvmaze", "bilibili", "anilist", "anilist_season")
        if (TmdbProvider.isConfigured) expected += "tmdb"
        assertEquals(expected, recommendSourcesOf("all", setOf("douban")).map { it.id })
        // 下一包：TMDB 未配置（local.properties 没有 Token）时优雅隐藏。
        if (!TmdbProvider.isConfigured) assertTrue(TmdbProvider.rows(okhttp3.OkHttpClient()).isEmpty())
    }

    @Test fun interleaveMixesRows() {
        assertEquals(listOf(1, 10, 2, 20, 3), interleave(listOf(listOf(1, 2, 3), listOf(10, 20))))
    }

    @Test fun mergedHomeSkipsFailedProvider() {
        val homes = mapOf(
            "bangumi" to RecHomeUi(false, listOf(RecRow("b", "今日", listOf(rec("bangumi", "1", "甲"))))),
            "douban" to RecHomeUi(false, error = "x"),
            "tvmaze" to RecHomeUi(false, listOf(RecRow("t", "今日", listOf(rec("tvmaze", "2", "乙"))))),
        )
        val m = mergeRecHomes(homes, RecommendProviders)
        assertEquals(listOf("b", "t"), m.rows.map { it.key })
        assertNull(m.error)
        assertEquals(2, mergedRecSlides(homes, RecommendProviders).size)
        assertTrue(!mergedRecCredit(homes, RecommendProviders).contains("豆瓣"))
    }

    @Test fun allFailedIsError() {
        val homes = RecommendProviders.associate { it.id to RecHomeUi(false, error = "x") }
        assertEquals("暂时不可用", mergeRecHomes(homes, RecommendProviders).error)
    }

    @Test fun unifiedSearchMergesAndPutsPlayableFirst() {
        val v = VodItem("site1", "v1", "电锯人", year = "2022")
        val resource = listOf(RecSearchHit("电锯人", "2022", "vod:site1", "v1", vod = v))
        val recs = listOf(
            RecSearchHit("只在推荐", "2020", "rec:douban", "d9", rec = rec("douban", "d9", "只在推荐", "2020")),
            RecSearchHit("電鋸人", "2022", "rec:bangumi", "b1", rec = rec("bangumi", "b1", "電鋸人", "2022")),
        )
        val g = groupRecSearch(resource, recs)
        assertEquals(2, g.size)
        assertTrue(g[0].any { it.playable })
        assertEquals(2, g[0].size)
        assertTrue(g[1].none { it.playable })
    }

    @Test fun unifiedSearchDemotesJunkAndRanksRealChainsawManFirst() {
        fun item(id: String, title: String, year: String, score: Double, aliases: List<String> = emptyList()) =
            RecItem("bangumi", id, title, "c", score = score, year = year, anime = true, aliases = aliases)
        val recs = listOf(
            RecSearchHit("动画【电锯人】手机游戏 OP Movie", "2023", "rec:bangumi", "1", rec = item("1", "动画【电锯人】手机游戏 OP Movie", "2023", 6.2)),
            RecSearchHit("电锯惊魂：重生", "2005", "rec:bangumi", "2", rec = item("2", "电锯惊魂：重生", "2005", 7.2)),
            RecSearchHit("链锯人", "2022", "rec:bangumi", "3", rec = item("3", "链锯人", "2022", 8.3, aliases = listOf("チェンソーマン"))),
            RecSearchHit("剧场版 链锯人 蕾塞篇", "2025", "rec:bangumi", "4", rec = item("4", "剧场版 链锯人 蕾塞篇", "2025", 8.3)),
        )
        val ranked = rankRecSearchGroups(groupRecSearch(emptyList(), recs), "电锯人")
        val titles = ranked.map { it.first().title }
        assertEquals("正片「链锯人」应排第一", "链锯人", titles[0])
        assertTrue("剧场版正片也应排在杂项和无关 2005 片之前：$titles", titles.indexOf("剧场版 链锯人 蕾塞篇") < titles.indexOf("电锯惊魂：重生"))
        assertTrue(titles.indexOf("电锯惊魂：重生") > 1)
        assertEquals("OP Movie 手游杂项置底", "动画【电锯人】手机游戏 OP Movie", titles.last())
        // 杂项判定：OP Movie / PV / CM / 预告 / 特典 / 番外 / 手游 降权，但「剧场版」「游戏人生」这种正常正片不误伤。
        listOf("动画【电锯人】手机游戏 OP Movie", "链锯人 PV", "某作品 CM 15s", "某作品 预告片", "某作品 特典", "第12集 番外", "某手游 宣传片", "某作品 游戏【预告】")
            .forEach { assertTrue("应判杂项：$it", recJunkTitle(it)) }
        listOf("链锯人", "剧场版 链锯人 蕾塞篇", "游戏人生", "进击的巨人 最终季").forEach { assertFalse("不应误伤正片：$it", recJunkTitle(it)) }
        // 完全匹配 / 前缀匹配优先于只包含。
        assertTrue(recTitleRelevance("链锯人", "链锯人") > recTitleRelevance("链锯人 剧场版", "链锯人"))
        assertTrue(recTitleRelevance("链锯人", "链锯人") > recTitleRelevance("新链锯人", "链锯人"))
    }

    @Test fun differentYearNotMerged() {
        val resource = listOf(RecSearchHit("沙丘", "1984", "vod:s", "1", vod = VodItem("s", "1", "沙丘", year = "1984")))
        val recs = listOf(RecSearchHit("沙丘", "2021", "rec:douban", "2", rec = rec("douban", "2", "沙丘", "2021")))
        assertEquals(2, groupRecSearch(resource, recs).size)
    }
}
