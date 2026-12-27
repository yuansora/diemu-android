package com.hongguo.android.plugin

import com.hongguo.android.cinemaCarouselTextAlpha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** d9：Bangumi 按片名挑最像的 TV 动画、低置信度不用；规则结果挑最像的一条；轮播片名随上滑淡出。只用假数据。 */
class D9MatchTest {
    private fun subject(id: Long, cn: String, platform: String) = BangumiSubject(id, cn, cn, "", 0.0, "", "", platform)

    @Test fun prefersTvAnimeOverPromoMovie() {
        val candidates = listOf(
            subject(1, "动画【电锯人】手机游戏 OP Movie", "WEB"),
            subject(2, "电锯人", "TV"),
            subject(3, "电锯人 蕾塞篇", "剧场版"),
        )
        assertEquals(2L, BangumiParser.bestMatch("电锯人", candidates)?.id)
    }

    @Test fun dropsLowConfidenceMatch() {
        assertNull(BangumiParser.bestMatch("魔法姐妹露露特莉莉", listOf(subject(1, "完全不相干的番剧名", "TV"))))
    }

    @Test fun picksClosestRuleResult() {
        val items = listOf(AnimeSearchItem("r", "电锯人 OP", "/a"), AnimeSearchItem("r", "电锯人", "/b"))
        assertEquals("/b", bestAnimeMatch("电锯人", items)?.src)
        assertNull(bestAnimeMatch("x", emptyList()))
    }

    @Test fun carouselTextFadesOutEarly() {
        assertEquals(1f, cinemaCarouselTextAlpha(0f, 1000f), 0.001f)
        assertEquals(0f, cinemaCarouselTextAlpha(400f, 1000f), 0.001f)
        assertTrue(cinemaCarouselTextAlpha(100f, 1000f) in 0.6f..0.8f)
    }
}
