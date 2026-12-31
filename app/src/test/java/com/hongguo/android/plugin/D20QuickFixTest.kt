package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class D20QuickFixTest {
    @Test fun chineseTitlesPass() {
        assertTrue(isChineseTitle("以他人之名"))
        assertTrue(isChineseTitle("克里夫·布斯的惊险再冒险"))
        assertTrue(isChineseTitle("哈利·波特与魔法石"))
        assertTrue(isChineseTitle("喜人奇妙夜3"))
    }

    @Test fun foreignTitlesBlocked() {
        assertFalse(isChineseTitle("КСТАТИ"))
        assertFalse(isChineseTitle("Большая Прожарка"))
        assertFalse(isChineseTitle("The Late Show"))
        assertFalse(isChineseTitle("葬送のフリーレン"))
        assertFalse(isChineseTitle(""))
    }

    @Test fun startupDefaultsToRecommendOnce() {
        val vod = HomeSource(HomeSourceKind.VOD, "x")
        assertEquals(RecommendHomeSource, startupHomeSource(HomeSource.Drama, defaultedToRecommend = false))
        assertEquals(RecommendHomeSource, startupHomeSource(vod, defaultedToRecommend = false))
        assertEquals(vod, startupHomeSource(vod, defaultedToRecommend = true))
        assertEquals(HomeSource.Drama, startupHomeSource(HomeSource.Drama, defaultedToRecommend = true))
    }
}
