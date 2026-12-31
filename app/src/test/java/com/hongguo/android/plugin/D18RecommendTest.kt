package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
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
        assertEquals(listOf("bangumi", "tvmaze", "bilibili", "anilist"), recommendSourcesOf("all", setOf("douban")).map { it.id })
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

    @Test fun differentYearNotMerged() {
        val resource = listOf(RecSearchHit("沙丘", "1984", "vod:s", "1", vod = VodItem("s", "1", "沙丘", year = "1984")))
        val recs = listOf(RecSearchHit("沙丘", "2021", "rec:douban", "2", rec = rec("douban", "2", "沙丘", "2021")))
        assertEquals(2, groupRecSearch(resource, recs).size)
    }
}
