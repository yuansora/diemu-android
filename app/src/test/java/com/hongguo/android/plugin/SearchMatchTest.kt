package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * beta 11（叠幕 0.0.12 第 1 层稳定性增强）：宽搜（有序 fallback 查询词）+ 严配（候选打分与硬过滤）+ 记忆可用源排序。
 * 真实复现病例：Bangumi「剧场版 链锯人 蕾塞篇」（2025）在 3 个内置影视站搜原词 / 「链锯人 蕾塞篇」全 0 条，
 * 搜「链锯人」返回 ['链锯人 剧场版：蕾塞篇', '链锯人', '链锯人 总集篇']——必须精准命中蕾塞篇、严格拒绝 TV 版和总集篇。
 */
class SearchMatchTest {
    private fun vod(id: String, name: String, year: String = "") =
        VodItem("s1", id, name, year = year)

    // ---------------- 宽搜 ----------------

    @Test fun wideSearchForChainsawMovieGeneratesCoreAndLongTokens() {
        val q = SearchMatch.fallbackQueries("剧场版 链锯人 蕾塞篇")
        assertEquals(listOf("链锯人 蕾塞篇", "链锯人", "蕾塞篇"), q)
        assertTrue("兜底词最多 3 个", q.size <= SearchMatch.MaxFallbacks)
        assertTrue(q.contains("链锯人"))
        assertTrue(q.contains("蕾塞篇"))
        // 普通剧集能正常命中：不生成任何兜底词，不增加请求。
        assertTrue(SearchMatch.fallbackQueries("链锯人").isEmpty())
        // 原词永远在 queryPlan 第一位。
        assertEquals("剧场版 链锯人 蕾塞篇", SearchMatch.queryPlan("剧场版 链锯人 蕾塞篇").first())
    }

    @Test fun wideSearchNormalizesTraditionalAndPunctuationThenFallsBackToAliases() {
        val q = SearchMatch.fallbackQueries("劇場版 鏈鋸人 蕾塞篇")
        assertTrue(q.first() == "剧场版 链锯人 蕾塞篇")
        assertTrue(q.any { it.contains("链锯人") })
        assertTrue(SearchMatch.fallbackQueries("链锯人", listOf("电锯人", "Chainsaw Man")).containsAll(listOf("电锯人", "Chainsaw Man")))
        // 全角冒号 / 无空格：核心词会被归一成带空格的可搜词。
        assertTrue(SearchMatch.fallbackQueries("链锯人：蕾塞篇").any { it.contains("链锯人") && it.contains("蕾塞篇") })
    }

    // ---------------- 严配：真实复现病例 ----------------

    @Test fun chainsawMoviePicksRezeMovieAndRejectsTvAndSummary() {
        val candidates = listOf(
            vod("1", "链锯人 剧场版：蕾塞篇", "2025"),
            vod("2", "链锯人", "2022"),
            vod("3", "链锯人 总集篇", ""),
            vod("4", "链锯人 总集篇[电影解说]", ""),
        )
        val best = SearchMatch.bestMatch("剧场版 链锯人 蕾塞篇", "2025", candidates, { it.name }, { it.year })
        assertEquals("链锯人 剧场版：蕾塞篇", best?.name)
        // 逐条硬过滤：TV 版、总集篇、电影解说都不能通过。
        assertNull(SearchMatch.score("剧场版 链锯人 蕾塞篇", "2025", "链锯人", "2022"))
        assertNull(SearchMatch.score("剧场版 链锯人 蕾塞篇", "2025", "链锯人 总集篇", ""))
        assertNull(SearchMatch.score("剧场版 链锯人 蕾塞篇", "2025", "链锯人 总集篇[电影解说]", ""))
        assertNotNull(SearchMatch.score("剧场版 链锯人 蕾塞篇", "2025", "链锯人 剧场版：蕾塞篇", "2025"))
        // 别名兜底同样守严配：TV 版别名对剧场版目标无效。
        assertNull(SearchMatch.score("剧场版 链锯人 蕾塞篇", "2025", "电锯人", "2022", aliases = listOf("电锯人")))
        assertNotNull(SearchMatch.score("剧场版 链锯人 蕾塞篇", "2025", "电锯人 蕾塞篇", "", aliases = listOf("电锯人 蕾塞篇")))
    }

    @Test fun chainsawTvPicksTvAndNeverMovieOrSummary() {
        val tvCandidates = listOf(
            vod("1", "链锯人 剧场版：蕾塞篇", "2025"),
            vod("2", "链锯人", "2022"),
            vod("3", "链锯人 总集篇", ""),
        )
        val best = SearchMatch.bestMatch("链锯人", "2022", tvCandidates, { it.name }, { it.year })
        assertEquals("链锯人", best?.name)
        assertNull(SearchMatch.score("链锯人", "2022", "链锯人 剧场版：蕾塞篇", "2025"))
        assertNull(SearchMatch.score("链锯人", "2022", "链锯人 总集篇", ""))
        // 规则站点的动漫结果走同一个严配：只有 TV 版 / 总集篇时绝不误挑。
        val animeItems = listOf(
            AnimeSearchItem("r", "链锯人 总集篇", "/a"),
            AnimeSearchItem("r", "链锯人", "/b"),
            AnimeSearchItem("r", "链锯人 剧场版：蕾塞篇", "/c"),
        )
        assertEquals("/b", bestAnimeMatch("链锯人", animeItems)?.src)
        val onlyWrong = listOf(AnimeSearchItem("r", "链锯人", "/a"), AnimeSearchItem("r", "链锯人 总集篇", "/b"))
        assertNull(bestAnimeMatch("剧场版 链锯人 蕾塞篇", onlyWrong))
        assertEquals("/a", bestAnimeMatch("剧场版 链锯人 蕾塞篇", listOf(
            AnimeSearchItem("r", "链锯人 剧场版：蕾塞篇", "/a"), AnimeSearchItem("r", "链锯人", "/b")) )?.src)
    }

    @Test fun movieWithoutSubtitleNeverMatchesPureTv() {
        // 目标是不带篇章名的剧场版：纯 TV 候选（无剧场版 / 无副标题）必须拒。
        assertNull(SearchMatch.score("剧场版 链锯人", "2025", "链锯人", "2022"))
        assertNotNull(SearchMatch.score("剧场版 链锯人", "2025", "链锯人 剧场版", ""))
        // 目标带特定副标题 / 篇章名：候选缺了该篇章必须拒。
        assertNull(SearchMatch.score("剧场版 链锯人 蕾塞篇", "2025", "链锯人 剧场版：完结篇", ""))
    }

    // ---------------- 严配：季数、年份、解说 ----------------

    @Test fun seasonMustMatch() {
        val candidates = listOf(
            vod("1", "某动画 第一季", "2020"),
            vod("2", "某动画 第二季", "2023"),
            vod("3", "某动画 第三季", "2025"),
            vod("4", "某动画", ""),
        )
        val best = SearchMatch.bestMatch("某动画 第二季", "2023", candidates, { it.name }, { it.year })
        assertEquals("某动画 第二季", best?.name)
        assertNull(SearchMatch.score("某动画 第二季", "2023", "某动画 第一季", "2020"))
        assertNull(SearchMatch.score("某动画 第二季", "2023", "某动画 第三季", "2025"))
        assertNull(SearchMatch.score("某动画 第二季", "2023", "某动画", ""))
        // S2 / Season 2 / 第2季 都算第二季。
        assertNotNull(SearchMatch.score("某动画 第二季", "2023", "某动画 S2", "2023"))
        assertNotNull(SearchMatch.score("某动画 第二季", "2023", "某动画 Season 2", "2023"))
        // 目标是 TV 原作时，第二季 / 第三季也不会误配。
        assertNull(SearchMatch.score("某动画", "2020", "某动画 第二季", "2023"))
        assertNull(SearchMatch.score("某动画", "2020", "某动画 第三季", "2025"))
        val baseCandidates = listOf(vod("2", "某动画 第二季", "2023"), vod("3", "某动画 第三季", "2025"), vod("4", "某动画", "2020"))
        assertEquals("某动画", SearchMatch.bestMatch("某动画", "2020", baseCandidates, { it.name }, { it.year })?.name)
    }

    @Test fun yearGapTwoOrMoreIsRejectedAndJunkIsFiltered() {
        assertNull(SearchMatch.score("剧场版 链锯人 蕾塞篇", "2025", "链锯人 剧场版：蕾塞篇", "2022"))
        assertNotNull(SearchMatch.score("剧场版 链锯人 蕾塞篇", "2025", "链锯人 剧场版：蕾塞篇", "2024"))
        assertTrue(SearchMatch.score("剧场版 链锯人 蕾塞篇", "2025", "链锯人 剧场版：蕾塞篇", "2025")!! >
            SearchMatch.score("剧场版 链锯人 蕾塞篇", "2025", "链锯人 剧场版：蕾塞篇", "2024")!!)
        // 解说 / 预告片 / 花絮 / PV / CM 不进普通作品。
        listOf("链锯人[电影解说]", "链锯人 预告片", "链锯人 花絮", "链锯人 PV", "链锯人 CM").forEach {
            assertNull(it, SearchMatch.score("链锯人", "2022", it, ""))
        }
        // 目标本身就是解说时才允许解说。
        assertNotNull(SearchMatch.score("链锯人 电影解说", "", "链锯人[电影解说]", ""))
    }

    // ---------------- 简繁 / 冒号 / 空格归一 ----------------

    @Test fun simplifiedTraditionalColonAndSpacingAreNormalized() {
        assertNotNull(SearchMatch.score("剧场版 链锯人 蕾塞篇", "2025", "鏈鋸人 劇場版：蕾塞篇", ""))
        assertNotNull(SearchMatch.score("链锯人：蕾塞篇", "", "鏈鋸人 蕾塞篇", ""))
        assertNotNull(SearchMatch.score("Re:从零开始", "", "Ｒｅ：从零 开始", ""))
        assertNotNull(SearchMatch.score("进击的巨人 最终季", "", "進擊的巨人 最终季", ""))
        // 季号规范化：第一季 = 无季号，第二季 ≠ 第一季。
        assertEquals(TitleDedup.normalize("某动画"), TitleDedup.normalize("某动画 第一季"))
        assertEquals("2#某动画", SearchMatch.workKey("某动画 第二季"))
        assertEquals(SearchMatch.workKey("某动画 Season 2"), SearchMatch.workKey("某动画 第二季"))
    }

    // ---------------- 记忆上次可用源 ----------------

    @Test fun preferredSourceIsOrderedFirstAndWorksAcrossTitleVariants() {
        val items = listOf("v:a", "v:b", "v:c")
        assertEquals(listOf("v:b", "v:a", "v:c"), PreferredSources.order("剧场版 链锯人 蕾塞篇", items, "v:b") { it })
        assertEquals(items, PreferredSources.order("剧场版 链锯人 蕾塞篇", items, "v:x") { it })
        // 目标标题与影视站返回的标题词序不同，规范键也一致（这样播放时记的名字下次查找能命中）。
        assertEquals(SearchMatch.workKey("剧场版 链锯人 蕾塞篇"), SearchMatch.workKey("链锯人 剧场版：蕾塞篇"))
        assertEquals("a:rule1", PreferredSources.order("剧场版 链锯人 蕾塞篇",
            listOf("a:rule1", "a:rule2"), "a:rule1") { it }.first())
    }

    // ---------------- 限流节奏 ----------------

    @Test fun pacedRulesRespectKnownRateLimits() {
        assertEquals(10_000L, SearchPacing.minGapMs("DM84"))
        assertEquals(3_000L, SearchPacing.minGapMs("动漫MIKU"))
        assertEquals(0L, SearchPacing.minGapMs("mifun"))
        assertFalse(SearchMatch.fallbackQueries("剧场版 链锯人 蕾塞篇").size > 3)
    }
}
