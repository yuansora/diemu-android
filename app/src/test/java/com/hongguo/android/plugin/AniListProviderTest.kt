package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

/** 下一包：AniListProvider（免 Key GraphQL）JSON 解析与季度查询构造。 */
class AniListProviderTest {
    private val json = """
        {
          "data": {
            "Page": {
              "media": [
                {"id": 154587, "title": {"romaji": "Sousou no Frieren", "native": "葬送のフリーレン"},
                 "coverImage": {"extraLarge": "https://s4.anilist.co/file/anilistcdn/cover1.jpg", "large": "https://s4.anilist.co/file/l1.jpg"},
                 "bannerImage": "https://s4.anilist.co/file/banner1.jpg", "averageScore": 92, "seasonYear": 2023,
                 "genres": ["Adventure", "Drama", "Fantasy"], "description": "<p>勇者之后的故事。</p>"},
                {"id": 21, "title": {"romaji": "ONE PIECE", "native": null},
                 "coverImage": {"extraLarge": null, "large": "https://s4.anilist.co/file/l2.jpg"},
                 "bannerImage": null, "averageScore": 88, "seasonYear": 1999, "genres": ["Action"], "description": null},
                {"id": 0, "title": {"romaji": "bad", "native": "bad"}},
                {"id": 999, "title": {"romaji": "", "native": ""}}
              ]
            }
          }
        }
    """.trimIndent()

    @Test fun parseReadsTitlesCoversScoresAndGenres() {
        val list = AniListProvider.parse(json)
        assertEquals(listOf(154587L, 21L), list.map { it.id })
        val first = list[0]
        assertEquals("葬送のフリーレン", first.native)
        assertEquals("Sousou no Frieren", first.romaji)
        assertEquals("https://s4.anilist.co/file/anilistcdn/cover1.jpg", first.cover)
        assertEquals("https://s4.anilist.co/file/banner1.jpg", first.banner)
        assertEquals(9.2, first.score, 0.001)
        assertEquals("2023", first.year)
        assertEquals(listOf("Adventure", "Drama", "Fantasy"), first.genres)
        assertEquals("勇者之后的故事。", first.description)

        // extraLarge 为空回退 large；native 为 null 时保留空串。
        val second = list[1]
        assertEquals("", second.native)
        assertEquals("ONE PIECE", second.romaji)
        assertEquals("https://s4.anilist.co/file/l2.jpg", second.cover)
        assertEquals("", second.banner)
        assertEquals("1999", second.year)
        assertEquals(8.8, second.score, 0.001)

        assertTrue(AniListProvider.parse("not json").isEmpty())
        assertTrue(AniListProvider.parse("""{"data":{"Page":{"media":[]}}}""").isEmpty())
    }

    @Test fun queryCarriesSeasonYearAndSort() {
        val seasonal = AniListProvider.query("POPULARITY_DESC", "WINTER", 2027, 20)
        assertTrue(seasonal.contains("media(type: ANIME, isAdult: false, sort: POPULARITY_DESC, season: WINTER, seasonYear: 2027)"))
        assertTrue(seasonal.contains("Page(perPage: 20)"))
        assertTrue(seasonal.contains("coverImage { extraLarge large }"))
        val top = AniListProvider.query("SCORE_DESC")
        assertTrue(top.contains("media(type: ANIME, isAdult: false, sort: SCORE_DESC)"))
        assertFalse(top.contains("season:"))
        assertFalse(top.contains("seasonYear:"))
    }

    @Test fun currentSeasonFollowsAnimeCalendar() {
        fun seasonAt(month: Int): Pair<String, Int> {
            val cal = GregorianCalendar(2027, month - 1, 15)
            return AniListProvider.currentSeason(cal)
        }
        assertEquals("WINTER" to 2027, seasonAt(1))
        assertEquals("WINTER" to 2027, seasonAt(2))
        assertEquals("WINTER" to 2027, seasonAt(12))
        assertEquals("SPRING" to 2027, seasonAt(4))
        assertEquals("SPRING" to 2027, seasonAt(6))
        assertEquals("SUMMER" to 2027, seasonAt(7))
        assertEquals("SUMMER" to 2027, seasonAt(9))
        assertEquals("FALL" to 2027, seasonAt(10))
        assertEquals("FALL" to 2027, seasonAt(11))
        // 默认参数也可调用（当前时间）。
        val (season, year) = AniListProvider.currentSeason()
        assertTrue(season in setOf("WINTER", "SPRING", "SUMMER", "FALL"))
        assertTrue(year >= 2024)
    }
}
