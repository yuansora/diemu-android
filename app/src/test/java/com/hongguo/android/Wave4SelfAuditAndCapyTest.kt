package com.hongguo.android

import com.hongguo.android.plugin.BatchWatched
import com.hongguo.android.plugin.DetailCapy
import com.hongguo.android.plugin.PluginPlayerPanel
import com.hongguo.android.plugin.PlaybackSkipMode
import com.hongguo.android.plugin.PlaybackSkipPolicy
import com.hongguo.android.plugin.TmdbProvider
import com.hongguo.android.plugin.pluginGesturesEnabled
import com.hongguo.android.plugin.pluginPanelAnyOpen
import com.hongguo.android.plugin.pluginPanelExclusive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** 第 4 波（Capy 精修终包 + 自我审查硬闸门）：跳过三态 / 任意秒数 / 严格状态机、互斥浮窗、双向批量、追更日历、外链、下拉放大、小部件真实历史、设置页与自我审查。 */
class Wave4SelfAuditAndCapyTest {
    private fun src(rel: String): String =
        listOf(File("src/main/java/com/hongguo/android/$rel"), File("app/src/main/java/com/hongguo/android/$rel"))
            .firstOrNull { it.exists() }?.readText() ?: error("missing $rel")

    private fun rootFile(rel: String): File =
        listOf(File(rel), File("../$rel")).firstOrNull { it.exists() } ?: error("missing $rel")

    // ---------------- 1. 跳过片头片尾：三态 + 任意精确秒数 ----------------

    @Test fun skipModesAndArbitrarySecondsMarkStepParseClear() {
        assertEquals(listOf(PlaybackSkipMode.OFF, PlaybackSkipMode.BUTTON, PlaybackSkipMode.AUTO), PlaybackSkipMode.entries)
        assertEquals(listOf("关闭", "跳过按钮", "自动跳过"), PlaybackSkipMode.entries.map { it.label })
        assertEquals(PlaybackSkipMode.BUTTON, PlaybackSkipMode.fromKey("button"))
        assertEquals(PlaybackSkipMode.AUTO, PlaybackSkipMode.fromKey("AUTO"))
        assertEquals(PlaybackSkipMode.OFF, PlaybackSkipMode.fromKey("bogus"))
        assertEquals(PlaybackSkipMode.OFF, PlaybackSkipMode.fromKey(null))

        // 任意精确秒数（不再局限于 60/85/90/120 固定档）
        assertEquals(33, PlaybackSkipPolicy.normalizeExact(33))
        assertEquals(0, PlaybackSkipPolicy.normalizeExact(-5))
        assertEquals(PlaybackSkipPolicy.MaxSeconds, PlaybackSkipPolicy.normalizeExact(99_999))
        assertEquals(754, PlaybackSkipPolicy.normalizeExact(754))
        assertEquals("01:25", PlaybackSkipPolicy.clockLabel(85))
        assertEquals("12:34", PlaybackSkipPolicy.clockLabel(754))
        assertEquals("未设置", PlaybackSkipPolicy.clockLabel(0))
        // −1s / +1s 微调
        assertEquals(84, PlaybackSkipPolicy.step(85, -1))
        assertEquals(86, PlaybackSkipPolicy.step(85, 1))
        assertEquals(0, PlaybackSkipPolicy.step(0, -1))
        assertEquals(PlaybackSkipPolicy.MaxSeconds, PlaybackSkipPolicy.step(PlaybackSkipPolicy.MaxSeconds, 1))
        // mm:ss / 纯秒数手输
        assertEquals(85, PlaybackSkipPolicy.parseClock("01:25"))
        assertEquals(85, PlaybackSkipPolicy.parseClock(" 1：25 "))
        assertEquals(85, PlaybackSkipPolicy.parseClock("85"))
        assertEquals(0, PlaybackSkipPolicy.parseClock("00:00"))
        assertNull(PlaybackSkipPolicy.parseClock("abc"))
        assertNull(PlaybackSkipPolicy.parseClock(""))
        assertNull(PlaybackSkipPolicy.parseClock("59:59")) // 超过 MaxSeconds
        // 一键标记片头 / 片尾（按当前播放位置精确打点）
        assertEquals(85, PlaybackSkipPolicy.markIntro(84_600))
        assertEquals(1, PlaybackSkipPolicy.markIntro(600))
        assertEquals(0, PlaybackSkipPolicy.markIntro(0))
        assertEquals(240, PlaybackSkipPolicy.markOutro(1_200_000, 1_440_000))
        assertEquals(0, PlaybackSkipPolicy.markOutro(0, 1_440_000))
        assertEquals(0, PlaybackSkipPolicy.markOutro(1_500_000, 1_440_000))
        // 常用 85/90 只作快捷填充，仍可被任意秒数取代
        assertEquals(85, PlaybackSkipPolicy.Presets[0])
        assertEquals(90, PlaybackSkipPolicy.Presets[1])
        val policy = src("plugin/PluginPlayerPolicy.kt")
        assertTrue(policy.contains("enum class PlaybackSkipMode"))
        assertTrue(policy.contains("fun markIntro") && policy.contains("fun markOutro"))
        assertTrue(policy.contains("fun parseClock") && policy.contains("fun step"))
    }

    // ---------------- 2. 严格状态机边界 ----------------

    @Test fun skipStateMachineIsStrictAtEveryBoundary() {
        val dur = 1_440_000L
        val intro = 85
        fun show(mode: PlaybackSkipMode = PlaybackSkipMode.BUTTON, first: Boolean = true, pos: Long = 5_000,
                 d: Long = dur, sec: Int = intro, playing: Boolean = true, loading: Boolean = false,
                 buffering: Boolean = false, triggered: Boolean = false) =
            PlaybackSkipPolicy.showSkipIntroButton(mode, first, pos, d, sec, playing, loading, buffering, triggered)

        // 正常：已出首帧 + 播放中 + 在片头内 → 显示
        assertTrue(show())
        // 未出首帧 / 00:00 黑屏 / 加载 / 缓冲 / 暂停 一律隐藏
        assertFalse("未出首帧隐藏", show(first = false))
        assertFalse("00:00 黑屏隐藏", show(pos = 0))
        assertFalse("加载中隐藏", show(loading = true))
        assertFalse("缓冲中隐藏", show(buffering = true))
        assertFalse("暂停隐藏", show(playing = false))
        // 总时长未知 / 视频过短 / 片头未设置
        assertFalse("时长未知隐藏", show(d = 0))
        assertFalse("视频过短隐藏", show(d = 88_000, pos = 5_000))
        assertFalse("片头未设置隐藏", show(sec = 0))
        // 边界：0 < pos < introEndSec；过了立刻消失
        assertTrue(show(pos = 1))
        assertTrue(show(pos = 84_999))
        assertFalse("到片头结束立刻消失", show(pos = 85_000))
        assertFalse(show(pos = 120_000))
        // 模式边界：OFF / AUTO 不显示按钮；本集已触发过不再显示
        assertFalse(show(mode = PlaybackSkipMode.OFF))
        assertFalse(show(mode = PlaybackSkipMode.AUTO))
        assertFalse("本集已触发不再显示", show(triggered = true))
        // AUTO 模式自动跳过：同一套严格守卫
        assertTrue(PlaybackSkipPolicy.shouldAutoSkipIntro(PlaybackSkipMode.AUTO, true, 5_000, dur, intro, true, false, false))
        assertFalse(PlaybackSkipPolicy.shouldAutoSkipIntro(PlaybackSkipMode.BUTTON, true, 5_000, dur, intro, true, false, false))
        assertFalse(PlaybackSkipPolicy.shouldAutoSkipIntro(PlaybackSkipMode.AUTO, false, 5_000, dur, intro, true, false, false))
        assertFalse(PlaybackSkipPolicy.shouldAutoSkipIntro(PlaybackSkipMode.AUTO, true, 0, dur, intro, true, false, false))
        assertFalse(PlaybackSkipPolicy.shouldAutoSkipIntro(PlaybackSkipMode.AUTO, true, 90_000, dur, intro, true, false, false))
        // 片尾：AUTO 自动切下一集 / BUTTON 显示跳过片尾按钮
        val outro = 90
        assertTrue(PlaybackSkipPolicy.shouldAutoNextAtOutroStrict(PlaybackSkipMode.AUTO, true, dur - 90_000, dur, outro, true, true, false, false))
        assertFalse(PlaybackSkipPolicy.shouldAutoNextAtOutroStrict(PlaybackSkipMode.AUTO, true, dur - 91_000, dur, outro, true, true, false, false))
        assertFalse(PlaybackSkipPolicy.shouldAutoNextAtOutroStrict(PlaybackSkipMode.BUTTON, true, dur - 30_000, dur, outro, true, true, false, false))
        assertFalse(PlaybackSkipPolicy.shouldAutoNextAtOutroStrict(PlaybackSkipMode.AUTO, false, dur - 30_000, dur, outro, true, true, false, false))
        assertFalse(PlaybackSkipPolicy.shouldAutoNextAtOutroStrict(PlaybackSkipMode.AUTO, true, dur - 30_000, dur, outro, false, true, false, false))
        assertFalse(PlaybackSkipPolicy.shouldAutoNextAtOutroStrict(PlaybackSkipMode.AUTO, true, dur - 30_000, dur, outro, true, true, false, false, triggeredThisEpisode = true))
        assertTrue(PlaybackSkipPolicy.showSkipOutroButton(PlaybackSkipMode.BUTTON, true, dur - 30_000, dur, outro, true, true, false, false))
        assertFalse(PlaybackSkipPolicy.showSkipOutroButton(PlaybackSkipMode.AUTO, true, dur - 30_000, dur, outro, true, true, false, false))
        // 播放页接线：hasFirstFrame 已接到播放状态，两个播放页都走 strict + AUTO 门控
        val pluginPlayer = src("plugin/PluginPlayer.kt")
        assertTrue(pluginPlayer.contains("var hasFirstFrame"))
        assertTrue(pluginPlayer.contains("onRenderedFirstFrame() { state.hasFirstFrame = true }"))
        for (file in listOf("plugin/PluginPlayerScreens.kt", "plugin/VodScreens.kt")) {
            val text = src(file)
            // 第 5 波：跳过 UI 与播放器接线已彻底移除（纯策略/偏好保留兼容）。
            assertFalse("$file 不再读三态模式", text.contains("readSkipMode"))
            assertFalse("$file 不再接片尾 AUTO 跳过", text.contains("PlaybackSkipPolicy.shouldAutoNextAtOutroStrict"))
            assertTrue("$file 切集换剧照带", text.contains("episodeImage = episodeCovers"))
        }
    }

    // ---------------- 3. 双向批量切换 ----------------

    @Test fun bidirectionalBatchWatchedToggle() {
        assertEquals("标记为已观看: 2/3", BatchWatched.label(listOf(true, false, true)))
        assertEquals("未全看 → 点一下全标已看", true, BatchWatched.nextAllWatched(listOf(true, false, true)))
        assertEquals("全已看 → 双向切到「标记为未观看」", "标记为未观看: 3/3", BatchWatched.label(listOf(true, true, true)))
        assertFalse("已全看 → 点一下全标未看", BatchWatched.nextAllWatched(listOf(true, true, true)))
        assertFalse("空列表不当全看", BatchWatched.nextAllWatched(emptyList()))
        // 全标未看后：集卡全部未看（当前集仍为 current）
        val s0 = DetailCapy.episodeState(0, currentEpisode = 2, progress = null, watchedThrough = 2, markedAllUnwatched = true)
        assertFalse("全标未看 → 已看态清零", s0.watched)
        val cur = DetailCapy.episodeState(2, currentEpisode = 2, progress = 0.4f, watchedThrough = 2, markedAllUnwatched = true)
        assertTrue(cur.current && !cur.watched)
        assertTrue("全标已看优先", DetailCapy.episodeState(5, 2, null, 2, markedAllWatched = true, markedAllUnwatched = true).watched)
        val vod = src("plugin/VodScreens.kt")
        assertTrue(vod.contains("BatchWatched.nextAllWatched(flags)"))
        assertTrue(vod.contains("PluginDetailPrefs.markWatched(context, favKey, false)"))
        val anime = src("plugin/AnimeCinema.kt")
        assertTrue(anime.contains("markedAllUnwatched = allUnwatched"))
        val rec = src("plugin/RecommendScreens.kt")
        assertTrue(rec.contains("DetailCapy.externalLinks(detail?.tmdbId"))
    }

    // ---------------- 4. 毛玻璃浮窗互斥 + 点空白收起 ----------------

    @Test fun floatingPanelsAreMutuallyExclusive() {
        assertEquals(PluginPlayerPanel.SPEED, pluginPanelExclusive(PluginPlayerPanel.NONE, PluginPlayerPanel.SPEED))
        assertEquals("打开第二个浮窗 → 只剩第二个", PluginPlayerPanel.SKIP, pluginPanelExclusive(PluginPlayerPanel.SPEED, PluginPlayerPanel.SKIP))
        assertEquals("再点同一个 → 收起", PluginPlayerPanel.NONE, pluginPanelExclusive(PluginPlayerPanel.SPEED, PluginPlayerPanel.SPEED))
        assertEquals("点空白 → 全部收起", PluginPlayerPanel.NONE, pluginPanelExclusive(PluginPlayerPanel.ASPECT, PluginPlayerPanel.NONE))
        assertFalse(pluginPanelAnyOpen(PluginPlayerPanel.NONE, episodesVisible = false))
        assertTrue(pluginPanelAnyOpen(PluginPlayerPanel.NONE, episodesVisible = true))
        assertTrue(pluginPanelAnyOpen(PluginPlayerPanel.ASPECT, episodesVisible = false))
        assertFalse("浮窗打开屏蔽手势", pluginGesturesEnabled(locked = false, panelVisible = false, panel = PluginPlayerPanel.ASPECT))
        assertTrue(pluginGesturesEnabled(locked = false, panelVisible = false, panel = PluginPlayerPanel.NONE))
        val player = src("plugin/PluginLandscapePlayer.kt")
        assertTrue("工具按钮统一走互斥入口", player.contains("openPanel = pluginPanelExclusive(openPanel, requested)") &&
            player.contains("onTool(PluginPlayerPanel.ASPECT)") && player.contains("onTool(PluginPlayerPanel.SPEED)"))
        assertTrue("横屏选集优先响应返回", player.contains("BackHandler(enabled = panelVisible, onBack = onDismissPanel)"))
        assertTrue(player.contains("plugin_player_panel_scrim"))
        assertTrue("选集 = 底部无边框 16:9 剧照带", player.contains("plugin_player_episode_strip") && player.contains("slideInVertically"))
        assertTrue("切线 = 底部资源横卡带", player.contains("plugin_player_roads_picker") && player.contains("plugin_player_road_"))
        assertFalse("跳过浮窗已彻底移除", player.contains("plugin_player_skip_window") || player.contains("plugin_skip_mode_"))
        assertTrue("偏移 / 比例顶栏 / 字幕浮窗", player.contains("plugin_player_subtitle_window") && player.contains("plugin_player_aspect_picker"))
        assertTrue("第 5 波：只保留左边缘一枚锁屏图标", player.contains("LockButton(locked = false, Modifier.align(Alignment.CenterStart))") && !player.contains("plugin_player_lock_side"))
        assertTrue("第 5 波：亮度/音量 HUD 轻薄胶囊偏上不挡脸", player.contains("PlayerGestureHud(kind, level, compact = true") && player.contains("Alignment.TopCenter).padding(top = 72.dp)"))
        assertTrue("旧右侧抽屉已移除", !player.contains("PlayerSidePanel"))
    }

    // ---------------- 5. 详情页精修：日历 / 外链 / 从头播放 / 下拉海报 ----------------

    @Test fun detailCalendarExternalLinksFromStartAndPosterPull() {
        val today = LocalDate.of(2027, 1, 1)
        val cells = DetailCapy.calendarCells(2027, 1, today, airWeekday = 5) // 2027-01-01 周五
        assertEquals("6×7 月历格", 42, cells.size)
        val day1 = cells.first { it.inMonth && it.day == 1 }
        assertTrue("今日红点", day1.today && day1.air)
        assertEquals("本月 31 天", 31, cells.count { it.inMonth })
        val airDays = cells.filter { it.inMonth && it.air }.map { it.day }
        assertEquals(listOf(1, 8, 15, 22, 29), airDays)
        assertFalse("非本月格不标今日 / 播出日", cells.filter { !it.inMonth }.any { it.today || it.air })
        assertEquals("闰年 2 月 29 天", 29, DetailCapy.calendarCells(2024, 2, LocalDate.of(2024, 2, 1)).count { it.inMonth })

        // 外部链接小胶囊：有 TMDB ID / IMDb ID 才显示
        val movie = DetailCapy.externalLinks("603", "tt0133093", "movie")
        assertEquals(listOf("TMDB", "IMDb"), movie.map { it.label })
        assertEquals("https://www.themoviedb.org/movie/603", movie[0].url)
        assertEquals("https://www.imdb.com/title/tt0133093/", movie[1].url)
        assertEquals("https://www.themoviedb.org/tv/1396", DetailCapy.externalLinks("1396", "", "tv")[0].url)
        assertTrue("非法 ID 不生成链接", DetailCapy.externalLinks("abc", "not-imdb", "movie").isEmpty())
        assertTrue(DetailCapy.externalLinks(null, null).isEmpty())
        val parsed = TmdbProvider.parseDetail(
            """{"id":1396,"name":"绝命毒师","overview":"简介","number_of_seasons":5,"external_ids":{"imdb_id":"tt0903747"}}""", "tv")
        assertEquals("1396", parsed.tmdbId)
        assertEquals("tt0903747", parsed.imdbId)
        assertTrue(src("plugin/RecommendOpen.kt").contains("append_to_response=credits,alternative_titles,external_ids"))

        // 退出播放器回详情页：有进度立即出现续播 + 第 4 个圆钮「从头播放」
        assertTrue(DetailCapy.fromStartVisible(hasProgress = true, episodeCount = 12))
        assertFalse(DetailCapy.fromStartVisible(hasProgress = false, episodeCount = 12))
        assertFalse(DetailCapy.fromStartVisible(hasProgress = true, episodeCount = 0))
        val vod = src("plugin/VodScreens.kt")
        assertTrue(vod.contains("DetailCapy.fromStartVisible(currentEpisode != null, episodes.size)"))
        assertTrue(vod.contains("detail_calendar_card") && vod.contains("calendar_add_chase") && vod.contains("detail_calendar"))
        assertTrue(vod.contains("detail_external_links") && vod.contains("detail_view_all"))
        assertTrue("外跳浏览器", vod.contains("Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link.url))"))
        assertTrue(vod.contains("EpisodeCovers.seasonOf(title) > 1") && vod.contains("else \"选集\""))
        assertTrue(vod.contains("onMore = { allEpisodesOpen = true }") && vod.contains("show = allEpisodesOpen && episodes.isNotEmpty()"))
        assertTrue(vod.contains("onPlay = { allEpisodesOpen = false; onEpisode(it) }"))

        // 下拉海报等比微放大（最多 1.12×），深色底无缝融色
        assertEquals(1f, CinemaHeroGeometry.pullScale(0f, 500f), 0f)
        assertEquals(1f, CinemaHeroGeometry.pullScale(-40f, 500f), 0f)
        assertEquals(1.012f, CinemaHeroGeometry.pullScale(50f, 500f), 1e-4f)
        assertEquals("最大放大 1.12×", 1.12f, CinemaHeroGeometry.pullScale(10_000f, 500f), 1e-4f)
        val cinema = src("CinemaComponents.kt")
        assertTrue(cinema.contains("pullScale(heroTopPx(), slotPx)"))
        assertTrue(cinema.contains("TransformOrigin(0.5f, 0f)"))
    }

    // ---------------- 6. 小部件：真实三源最新记录 + 封面 / 进度 / 刷新 ----------------

    @Test fun widgetShowsRealLatestHistoryWithCompactLayout() {
        val a = RecentContinue("旧剧", "第 1 集", 100L, positionMs = 1_000, durationMs = 10_000, cover = "c1")
        val b = RecentContinue("新剧", "第03集", 300L, positionMs = 754_000, durationMs = 1_500_000, cover = "c2")
        val c = RecentContinue("中剧", "第 2 集", 200L, positionMs = 2_000, durationMs = 0, cover = "")
        assertEquals("三者取 updatedAt 最新", "新剧", RecentContinueStore.pickLatest(listOf(a, b, c))?.title)
        assertNull(RecentContinueStore.pickLatest(listOf(RecentContinue(" ", "x", 999L))))
        assertNull(RecentContinueStore.pickLatest(emptyList()))
        assertEquals("第 3 集", RecentContinueStore.episodeLabel("第03集"))
        assertEquals("第 3 集", RecentContinueStore.episodeLabel("", 2))
        assertEquals("特别篇", RecentContinueStore.episodeLabel("特别篇"))
        assertEquals("12:34", RecentContinueStore.clock(754_000))
        assertEquals("第 1 集 · 12:34", RecentContinueStore.subtitleLine(RecentContinue("剧", "第1集", 0, 754_000)))
        assertEquals(500, RecentContinueStore.progressPermille(500, 1000))
        assertNull("时长未知不画进度条", RecentContinueStore.progressPermille(500, 0))

        val store = src("RecentContinueStore.kt")
        for (token in listOf("vod_history.json", "anime_history.json", "LibraryStore.PREFERENCES", "LibraryCodec.decode", "pickLatest", "DiemuWidgetProvider.updateAll")) {
            assertTrue("RecentContinueStore 缺少 $token", store.contains(token))
        }
        val prov = src("DiemuWidgetProvider.kt")
        for (token in listOf("RecentContinueStore.read", "setImageViewBitmap", "setProgressBar", "fun refresh(", "cachedCoverBitmap", "暂无观看记录")) {
            assertTrue("DiemuWidgetProvider 缺少 $token", prov.contains(token))
        }
        val layout = rootFile("app/src/main/res/layout/widget_diemu.xml").readText()
        for (token in listOf("widget_poster", "widget_progress", "widget_title", "widget_subtitle", "horizontal")) {
            assertTrue("widget_diemu.xml 缺少 $token", layout.contains(token))
        }
        assertTrue("短剧写历史刷新小部件", src("LibraryStore.kt").contains("DiemuWidgetProvider.refresh"))
        assertTrue(src("plugin/VodRepository.kt").contains("RecentContinueStore.record(app, request.item.name, episode.name, positionMs, durationMs, request.item.pic)"))
        assertTrue(src("plugin/PluginRepository.kt").contains("RecentContinueStore.record(app, request.item.name, episode.name, positionMs, durationMs, request.item.cover)"))
    }

    // ---------------- 7. COUI 设置页、凝光和非触摸提示 ----------------

    @Test fun settingsUseCouiGroupsGlowAndNonBlockingNotices() {
        val my = src("MyScreen.kt")
        val scaffold = src("ui/coui/CouiPage.kt")
        assertTrue("仅背景不可用时使用遮罩", scaffold.contains("topBarScrim && backdrop == null"))
        assertFalse(scaffold.contains("backdrop = if (topBarScrim) null else backdrop"))
        for (token in listOf("backdrop = backdrop", "topBarGlow(scrollBehavior, backdrop)", "layerBackdrop(backdrop)", "LocalPopupMaterialBlur provides popupBlur")) {
            assertTrue("凝光或弹层缺少 $token", scaffold.contains(token))
        }
        val groups = listOf("常规", "播放", "数据", "其它")
        val positions = groups.map { my.indexOf("SettingsGroup(title = \"$it\")") }
        assertTrue("4 组设置分组齐全且顺序正确", positions.all { it > 0 } && positions == positions.sorted())
        val homeStart = my.indexOf("internal fun MyScreen(")
        val generalStart = my.indexOf("private fun GeneralSettingsPage(")
        val home = my.substring(homeStart, generalStart)
        assertTrue("顶层零松散开关", !home.contains("SettingSwitch("))
        for (item in listOf("外观", "通用", "隐私与安全", "字幕", "音频", "播放", "缓存", "下载", "源与订阅", "备份与还原", "年度报告", "检查更新", "关于")) {
            assertTrue("设置首页缺 $item", home.contains("title = \"$item\""))
        }
        val glyphs = Regex("icon = COUIIcons\\.(\\w+),").findAll(home).map { it.groupValues[1] }.toList()
        assertEquals("四组入口数量", 13, glyphs.size)
        assertEquals("顶层图标两两不撞车", glyphs.size, glyphs.toSet().size)
        assertFalse(my.contains("MySettingsGlyph("))
        assertTrue(my.contains("startAction = { Icon(icon,") && my.contains("tint = COUITheme.colorScheme.primary"))
        assertTrue(my.contains("my_privacy_about") && my.contains("my_licenses_about"))
        assertTrue(home.contains("\"my_update\"") && home.contains("\"my_about\""))
        assertFalse(my.contains("about_check_update"))
        assertFalse(home.contains("AppTab.PRIVACY_POLICY") || home.contains("AppTab.OPEN_SOURCE_LICENSES"))
        // 二级子页：通用 / 隐私与安全 / 字幕 / 音频 / 关于 / 外观主题弹窗 / 缓存比例条 / 下载与备份分段胶囊
        for (branch in listOf("GeneralSettingsPage", "PrivacySettingsPage", "SubtitleSettingsPage", "AudioSettingsPage",
            "AboutSettingsPage", "ThemePickerDialog", "theme_preview_cards", "theme_color_balls", "oled_black",
            "incognito_mode", "app_lock", "my_hidden_works", "my_chase_reminder", "storage_ratio_bar", "about_app_info")) {
            assertTrue("缺少 $branch", my.contains(branch))
        }
        val downloadTabs = src("DownloadScreens.kt").substringAfter("item(key = \"segmented\")").substringBefore("managerNotices(")
        for (token in listOf("downloads_segmented", "SegmentButton(", "正在下载", "已下载", "onSelectedIndexChange")) {
            assertTrue("下载页缺 $token", downloadTabs.contains(token))
        }
        for (token in listOf("backup_segmented", "本地备份", "WebDAV")) assertTrue(src("BackupSyncScreen.kt").contains(token))
        // 第 4.1 刀：零原生 Toast；轻提示改自定义非触摸胶囊 PopupWindow（NOT_TOUCHABLE / NOT_FOCUSABLE）
        val main = src("MainActivity.kt")
        assertFalse("禁止原生 Toast.makeText", main.contains("Toast.makeText"))
        assertTrue("轻提示走自定义非触摸胶囊", main.contains("AppNoticeCapsule(this)") && main.contains("noticeCapsule.show(this@MainActivity, msg"))
        assertFalse("不再渲染 app_snackbar 全宽宿主", main.contains("app_snackbar"))
        assertFalse("不再用 snackbar.showSnackbar 发 appNotice", main.contains("snackbar.showSnackbar(msg"))
        assertTrue("可撤销提示走独立小胶囊 Popup", main.contains("app_undo_pill") && main.contains("PopupProperties(focusable = false"))
        val capsule = src("AppNotice.kt")
        assertTrue("胶囊窗口强制不可触摸/不可聚焦", capsule.contains("PopupWindow") && capsule.contains("isTouchable = false") &&
            capsule.contains("FLAG_NOT_TOUCHABLE") && capsule.contains("FLAG_NOT_FOCUSABLE") &&
            capsule.contains("WRAP_CONTENT") && capsule.contains("GradientDrawable"))
    }

    // ---------------- 8. 自我递进审查系统硬闸门 ----------------

    @Test fun selfAuditGateAndQualityDocsExist() {
        val script = rootFile("scripts/self_audit.py").readText()
        assertTrue(script.contains("def main()"))
        assertTrue("退出码 0/非 0", script.contains("sys.exit(0 if all_ok else 1)"))
        assertTrue("追加审查历史", script.contains("audit-history.md"))
        assertTrue("同组图标一致 + 不撞图标检查", script.contains("设置页图标撞车") && script.contains("设置入口缺 COUI 主题图标"))
        assertTrue("零原生 Toast 检查", script.contains("仍用原生 Toast") && script.contains("check_custom_capsule_notice"))
        assertTrue("Logo 不重影检查", script.contains("check_logo_no_ghost") && script.contains("cinema_title_logo"))
        assertTrue("深底可读检查", script.contains("check_readable_contrast") && script.contains("WhitePillDisabledText"))
        assertTrue("隐私/统计/年度报告检查", script.contains("check_policy_and_stats_cleanup") && script.contains("PolicyLinePadding"))
        val checks = Regex("^\\s*\\(\"[^\"]+\", check_", RegexOption.MULTILINE).findAll(script).count()
        assertTrue("至少 10 条可执行检查（实际 $checks）", checks >= 10)
        val gate = rootFile("docs/QUALITY_GATE.md").readText()
        assertTrue(gate.contains("9ca50db4f3d111f3423328134c064d00e621c43d9627fc4aec454e7027f6fa92"))
        assertTrue(gate.contains("Dispatchers.IO") && gate.contains("builtin_sources") && gate.contains("囧次元"))
        assertTrue(gate.contains("SnackbarHost") && gate.contains("同组图标") && gate.contains("撞图标"))
        assertTrue(gate.contains("FLAG_NOT_TOUCHABLE") && gate.contains("FLAG_NOT_FOCUSABLE") && gate.contains("PopupWindow"))
        assertTrue(gate.contains("cinema_title_logo") && gate.contains("PolicyLinePadding") && gate.contains("开始记录于"))
        assertNotNull(rootFile("docs/QUALITY_GATE.md"))
    }
}
