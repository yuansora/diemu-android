package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第 2 波：capy 详情页状态映射（播放按钮 S1 E1 / 续播、追更标签、集卡态、资源线卡）。 */
class Wave2DetailTest {
    @Test fun playButtonUsesSeasonEpisodeCodesAndResumeTime() {
        assertEquals("播放 S1 E1", DetailCapy.playLabel(episodeCount = 12, resumeEpisode = null, resumeMs = 0L, loading = false, error = null))
        assertEquals("续播 S1 E3 · 12:34", DetailCapy.playLabel(12, resumeEpisode = 2, resumeMs = 754_000L, loading = false, error = null))
        assertEquals("续播 S1 E2", DetailCapy.playLabel(3, 1, 0L, false, null))
        assertEquals("正在读取选集…", DetailCapy.playLabel(0, null, 0L, loading = true, error = null))
        assertEquals("接口失败", DetailCapy.playLabel(5, null, 0L, loading = false, error = "接口失败"))
        assertEquals("暂无可播放剧集", DetailCapy.playLabel(0, null, 0L, false, null))
        // 第 2 季起也按 S2 E1 显示。
        assertEquals("播放 S2 E1", DetailCapy.episodeCode(0, 2).let { "播放 $it" })
    }

    @Test fun followTagPrefersNextEpisodeOverSeasonCountOverBangumi() {
        assertEquals("下集 S2 E5 · 01-08", DetailCapy.followTag(seasonCount = 3, nextEpisode = "S2 E5 · 01-08", bangumiPlatform = "TV", bangumiWeekday = 5))
        assertEquals("全 3 季", DetailCapy.followTag(seasonCount = 3, nextEpisode = "", bangumiPlatform = "TV", bangumiWeekday = 5))
        assertEquals("每周五更新", DetailCapy.followTag(seasonCount = 1, nextEpisode = null, bangumiPlatform = "TV", bangumiWeekday = 5))
        assertEquals("TV", DetailCapy.followTag(seasonCount = 0, nextEpisode = null, bangumiPlatform = "TV", bangumiWeekday = 0))
        assertNull(DetailCapy.followTag())
    }

    @Test fun episodeStatesMapWatchedCurrentAndProgress() {
        val current = DetailCapy.episodeState(2, currentEpisode = 2, progress = 0.4f, watchedThrough = 2, markedAllWatched = false)
        assertTrue(current.current)
        assertFalse(current.watched)
        assertEquals(0.4f, current.progress)

        // 比当前集序号小的 = 已看
        val before = DetailCapy.episodeState(0, currentEpisode = 2, progress = 0.4f, watchedThrough = 2)
        assertFalse(before.current)
        assertTrue(before.watched)
        assertNull(before.progress)

        val after = DetailCapy.episodeState(5, currentEpisode = 2, progress = 0.4f, watchedThrough = 2)
        assertFalse(after.watched)
        // 标为已看：所有非当前集都带已看态；当前集仍显示正在看。
        assertTrue(DetailCapy.episodeState(5, currentEpisode = 2, progress = 0.4f, watchedThrough = 2, markedAllWatched = true).watched)
        assertTrue(DetailCapy.episodeState(0, currentEpisode = null, progress = null, watchedThrough = null, markedAllWatched = true).watched)
    }

    @Test fun resourceStatusShowsAbnormalLatencyOrUnchecked() {
        assertEquals("异常", DetailCapy.resourceStatus(abnormal = true, lastOk = false, avgLatencyMs = 0, checked = true))
        assertEquals("未体检", DetailCapy.resourceStatus(false, false, 0, checked = false))
        assertEquals("不可用", DetailCapy.resourceStatus(false, false, 0, checked = true))
        assertEquals("实测 123ms", DetailCapy.resourceStatus(false, true, 123, checked = true))
        assertEquals("可用", DetailCapy.resourceStatus(false, true, 0, checked = true))
    }

    @Test fun tmdbDetailParsesNextEpisodeAndSeasonCount() {
        val json = """
            {
              "overview": "简介",
              "number_of_seasons": 3,
              "next_episode_to_air": {"season_number": 2, "episode_number": 5, "air_date": "2027-01-08"},
              "genres": [{"name": "剧情"}],
              "credits": {"cast": []},
              "original_name": "原名"
            }
        """.trimIndent()
        val detail = TmdbProvider.parseDetail(json, "tv")
        assertEquals(3, detail.seasonCount)
        assertEquals("S2 E5 · 01-08", detail.nextEpisode)
        assertEquals("简介", detail.summary)
        // 缺字段 / 无下一集时不报错。
        assertEquals("", TmdbProvider.parseNextEpisode(null))
        assertEquals("", TmdbProvider.parseNextEpisode(org.json.JSONObject("{\"season_number\":0,\"episode_number\":0}")))
    }

    @Test fun bangumiSubjectParsesWeekdayAndEpisodeCount() {
        val o = org.json.JSONObject("{\"id\":123,\"name\":\"测试\",\"name_cn\":\"测试番\",\"air_weekday\":5,\"eps\":12,\"platform\":\"TV\"}")
        val subject = BangumiParser.parseSubject(o)!!
        assertEquals(5, subject.airWeekday)
        assertEquals(12, subject.eps)
        assertEquals("每周五更新", DetailCapy.followTag(bangumiPlatform = subject.platform, bangumiWeekday = subject.airWeekday))
    }

    @Test fun allThreeDetailPagesUseCapyStateMappingAndQuickButtons() {
        fun src(path: String): String =
            listOf(java.io.File("src/main/java/com/hongguo/android/$path"), java.io.File("app/src/main/java/com/hongguo/android/$path"))
                .first { it.exists() }.readText()
        val vod = src("plugin/VodScreens.kt")
        val anime = src("plugin/AnimeCinema.kt")
        val rec = src("plugin/RecommendScreens.kt")
        for (text in listOf(vod, anime, rec)) {
            assertTrue("Play 按钮走 DetailCapy.playLabel", text.contains("DetailCapy.playLabel"))
            assertTrue("收藏圆钮", text.contains("PluginDetailPrefs.toggleFavorite") && text.contains("detail_favorite"))
            assertTrue("标为已看圆钮", text.contains("PluginDetailPrefs.toggleWatched") && text.contains("detail_watched"))
            assertFalse("跳过设置圆钮已移除", text.contains("detail_skip") || text.contains("DetailSkipDialog"))
            assertTrue("集卡已看/进度", text.contains("episodeWatched") && text.contains("episodeProgress"))
        }
        assertTrue("详情页 3 枚干净圆钮 + 追更日历", vod.contains("detail_calendar_button") && vod.contains("detail_more_menu"))
        assertTrue("影视详情下方资源线卡", vod.contains("DetailResourceLine"))
        assertTrue("推荐详情追更/季标签", rec.contains("DetailCapy.followTag") && rec.contains("statusTag ="))
        assertTrue("动漫详情 Bangumi 更新标签", anime.contains("DetailCapy.followTag"))
    }
}
