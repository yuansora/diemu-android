package com.hongguo.android

import com.hongguo.android.plugin.AniListRecommend
import com.hongguo.android.plugin.BilibiliRecommend
import com.hongguo.android.plugin.zhGenre
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class D21PageEngineTest {
    private val slots = listOf(PageSlotInfo("a", "A", "x"), PageSlotInfo("b", "B", "x"), PageSlotInfo("c", "C", "x", inDefault = false))

    @Test fun defaultEqualsCurrentLayout() {
        val d = PageConfig.defaultFor(slots)
        assertTrue(d.carousel)
        assertEquals(listOf("a", "b"), d.components.map { it.slot })
        assertTrue(d.components.all { it.view == PageView.DEFAULT })
    }

    @Test fun encodeDecodeRoundTrip() {
        val c = PageConfig.defaultFor(slots).copy(carousel = false).add("c", PageView.POSTER_STACK).setView("a", PageView.PLAYLIST).move(2, 0)
        val back = PageConfig.decode(c.encode())!!
        assertEquals(c, back)
        assertNull(PageConfig.decode(""))
    }

    @Test fun addingSameSlotTwiceGetsUniqueIds() {
        val c = PageConfig.defaultFor(slots).add("a", PageView.LANDSCAPE).add("a", PageView.STACK)
        assertEquals(c.components.size, c.components.map { it.uid }.toSet().size)
        assertEquals(3, c.components.count { it.slot == "a" })
    }

    @Test fun removedSlotsDropOut() {
        val c = PageConfig.defaultFor(slots).existing(setOf("b"))
        assertEquals(listOf("b"), c.components.map { it.slot })
    }

    @Test fun legacyHomeLayoutMigrates() {
        val layout = HomeLayout.Default.toggled(HomeModule.CAROUSEL, false).toggled(HomeModule.RANKED, false).moved(HomeModule.ALL, -10)
        val c = PageConfig.fromHomeLayout(layout)
        assertFalse(c.carousel)
        assertEquals(listOf("all", "continue", "guess"), c.components.map { it.slot })
    }

    @Test fun continueViewOnlyForProgressSlots() {
        assertFalse(PageView.CONTINUE in PageView.choicesFor(hasDefault = true, hasProgress = false))
        assertTrue(PageView.CONTINUE in PageView.choicesFor(hasDefault = false, hasProgress = true))
        assertFalse(PageView.DEFAULT in PageView.choicesFor(hasDefault = false, hasProgress = true))
    }

    @Test fun genreMapAndBilibiliParse() {
        assertEquals("科幻", zhGenre("Science-Fiction"))
        assertEquals("Wuxia", zhGenre("Wuxia"))
        val json = """{"code":0,"data":{"list":[{"season_id":33415,"title":"名侦探柯南（中配）","cover":"http://i0.hdslb.com/a.png",
            "ss_horizontal_cover":"https://i0.hdslb.com/b.png","rating":"8.8分","new_ep":{"index_show":"更新至第1285话"}}]}}"""
        val items = BilibiliRecommend.parseRank(json, 1)
        assertEquals(1, items.size)
        assertEquals("https://i0.hdslb.com/a.png", items[0].cover)
        assertEquals(8.8, items[0].score, 0.01)
        assertTrue(items[0].anime)
    }

    @Test fun aniListUsesBangumiChineseName() {
        val bgm = """{"list":[{"id":1,"name":"葬送のフリーレン","name_cn":"葬送的芙莉莲"}]}"""
        assertEquals("葬送的芙莉莲", AniListRecommend.chineseNameFrom(bgm, "葬送のフリーレン")?.first)
        assertNull(AniListRecommend.chineseNameFrom(bgm, "Other"))
    }
}
