package com.hongguo.android.plugin

import com.hongguo.android.PageComponent
import com.hongguo.android.PageConfig
import com.hongguo.android.PageSlotInfo
import com.hongguo.android.PageView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第 2 波：猜你喜欢 — 无本地记录完全不显示；候选去重过滤；页面编辑可移除。 */
class Wave2GuessTest {
    private fun item(id: String, title: String, provider: String = "tmdb") =
        RecItem(providerId = provider, id = id, title = title, cover = "https://img/$id.jpg")

    @Test fun noLocalRecordsMeansNoSeedsAndNoRow() {
        assertTrue(GuessYouLike.seeds(emptyList(), emptyList()).isEmpty())
        assertTrue(GuessYouLike.seeds(listOf("   ", ""), listOf("")).isEmpty())
        assertFalse(GuessYouLike.shouldShow(emptyList(), listOf(item("1", "某剧"))))
        assertFalse(GuessYouLike.shouldShow(listOf("某剧"), emptyList()))
        assertTrue(GuessYouLike.shouldShow(listOf("某剧"), listOf(item("1", "某剧"))) )
    }

    @Test fun seedsDedupeAndPreferFavoritesThenHistory() {
        val seeds = GuessYouLike.seeds(listOf("庆余年", "庆余年 第二季"), listOf("庆余年", " 漫长的季节 ", ""))
        assertEquals("庆余年", seeds.first())
        assertEquals(2, seeds.size)
        assertTrue(seeds.contains("漫长的季节"))
        assertEquals(seeds.size, seeds.map { GuessYouLike.normalize(it) }.distinct().size)
    }

    @Test fun rankAndFilterRemovesWatchedDedupesAndLimits() {
        val candidates = listOf(
            item("1", "庆余年"),
            item("2", "繁花"),
            item("2", "繁花 重复id"),
            item("3", "繁花"),
            item("4", "漫长的季节"),
            item("5", "三体"),
            RecItem(providerId = "tmdb", id = "6", title = " ", cover = "x"),
        )
        val exclude = GuessYouLike.watchedKeys(listOf("庆余年"))
        val out = GuessYouLike.rankAndFilter(candidates, exclude, limit = 3)
        assertEquals(listOf("繁花", "漫长的季节", "三体"), out.map { it.title })
    }

    @Test fun guessSlotIsARegularPageComponentThatEditorCanRemove() {
        val slots = listOf(
            PageSlotInfo("rec_playlist", "全网热播发现", "TMDB"),
            PageSlotInfo("rec_guess", "猜你喜欢", "根据观看记录"),
        )
        val config = PageConfig.defaultFor(slots)
        assertTrue(config.components.any { it.slot == "rec_guess" })
        val removed = config.remove("rec_guess")
        assertFalse(removed.components.any { it.slot == "rec_guess" })
        // 还能在编辑页「+」里加回来。
        assertTrue(removed.add("rec_guess", PageView.LANDSCAPE).components.any { it.slot == "rec_guess" })
        assertEquals(PageComponent("rec_guess", "rec_guess", PageView.DEFAULT), config.components.first { it.slot == "rec_guess" })
    }

    @Test fun recommendHomeWiresGuessRowAndHiddenWithoutHistory() {
        val text = listOf(java.io.File("src/main/java/com/hongguo/android/plugin/RecommendScreens.kt"),
            java.io.File("app/src/main/java/com/hongguo/android/plugin/RecommendScreens.kt")).first { it.exists() }.readText()
        assertTrue(text.contains("GuessYouLike.seeds(favoriteTitles, historyTitles)"))
        assertTrue(text.contains("rec.clearGuess()"))
        assertTrue(text.contains("GuessYouLike.shouldShow(guessSeeds, guessItems)"))
        assertTrue(text.contains("PageSlot(\"rec_guess\", \"猜你喜欢\""))
    }
}
