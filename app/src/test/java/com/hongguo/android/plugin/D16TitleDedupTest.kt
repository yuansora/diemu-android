package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** d16：聚合去重——标题归一化（空格标点、繁简、全半角、季号）+ 年份。 */
class D16TitleDedupTest {
    private data class Hit(val site: String, val id: String, val title: String, val year: String)

    private fun group(vararg hits: Hit) = TitleDedup.group(hits.toList(), { it.title }, { it.year }, { it.site }, { it.id })

    @Test fun traditionalAndSimplifiedAreTheSameTitle() {
        assertEquals(TitleDedup.normalize("电锯人"), TitleDedup.normalize("電鋸人"))
        assertTrue(TitleDedup.same("進擊的巨人", "2013", "进击的巨人", "2013"))
    }

    @Test fun fullWidthSpacesAndPunctuationAreIgnored() {
        assertEquals(TitleDedup.normalize("Re:从零开始"), TitleDedup.normalize("Ｒｅ：从零 开始"))
        assertEquals(TitleDedup.normalize("间谍过家家"), TitleDedup.normalize("间谍·过家家！"))
    }

    @Test fun seasonNumberFormsAreUnified() {
        val cn = TitleDedup.normalize("电锯人 第二季")
        assertEquals(cn, TitleDedup.normalize("电锯人 S2"))
        assertEquals(cn, TitleDedup.normalize("电锯人 Season 2"))
        assertEquals(cn, TitleDedup.normalize("电锯人第2季"))
        assertEquals(TitleDedup.normalize("电锯人"), TitleDedup.normalize("电锯人 第一季"))
    }

    @Test fun differentSeasonsAreNotMerged() {
        assertNotEquals(TitleDedup.normalize("电锯人"), TitleDedup.normalize("电锯人 第二季"))
        assertEquals(2, group(Hit("a", "1", "电锯人", "2022"), Hit("b", "9", "电锯人 第二季", "2025")).size)
    }

    @Test fun sameNameDifferentYearIsNotMerged() {
        assertFalse(TitleDedup.same("三体", "2023", "三体", "2024"))
        assertEquals(2, group(Hit("a", "1", "三体", "2023"), Hit("b", "2", "三体", "2024")).size)
    }

    @Test fun sameWorkAcrossSourcesBecomesOneEntryWithAllSources() {
        val groups = group(
            Hit("a", "1", "电锯人", "2022"),
            Hit("b", "7", "電鋸人", "2022"),
            Hit("c", "3", "电锯人 ", ""),
        )
        assertEquals(1, groups.size)
        assertEquals(listOf("a", "b", "c"), groups.single().map { it.site })
        assertEquals("1", groups.single().first().id)
    }

    @Test fun duplicateIdsInOneSourceCollapse() {
        val groups = group(Hit("a", "1", "电锯人", "2022"), Hit("a", "1", "电锯人", "2022"), Hit("a", "5", "电锯人", "2022"))
        assertEquals(1, groups.size)
        assertEquals(1, groups.single().size)
    }

    @Test fun orderFollowsFirstArrival() {
        val groups = group(Hit("a", "1", "B 片", ""), Hit("b", "2", "A 片", ""), Hit("b", "3", "B片", ""))
        assertEquals(listOf("B 片", "A 片"), groups.map { it.first().title })
    }
}
