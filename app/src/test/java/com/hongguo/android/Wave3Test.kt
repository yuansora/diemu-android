package com.hongguo.android

import com.hongguo.android.plugin.BangumiRecommend
import com.hongguo.android.plugin.BatchWatched
import com.hongguo.android.plugin.ClipboardConfig
import com.hongguo.android.plugin.DetailCapy
import com.hongguo.android.plugin.EpisodeProgress
import com.hongguo.android.plugin.PluginAspectMode
import com.hongguo.android.plugin.PluginAspectState
import com.hongguo.android.plugin.PluginAutoNext
import com.hongguo.android.plugin.PluginNightVolume
import com.hongguo.android.plugin.PluginSleepTimer
import com.hongguo.android.plugin.PluginSleepTimerState
import com.hongguo.android.plugin.PluginSubtitleBackground
import com.hongguo.android.plugin.PluginSubtitleFormat
import com.hongguo.android.plugin.PluginSubtitleSize
import com.hongguo.android.plugin.PluginSubtitleStyle
import com.hongguo.android.plugin.PlaybackSkipPolicy
import com.hongguo.android.plugin.RecHomeUi
import com.hongguo.android.plugin.RecItem
import com.hongguo.android.plugin.RecRow
import com.hongguo.android.plugin.TmdbProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** 第 3 波（终章）：播放进阶 / 片库与隐私 / 搜索与源 / 系统集成与发布必备。 */
class Wave3Test {
    private fun src(rel: String): String =
        listOf(File("src/main/java/com/hongguo/android/$rel"), File("app/src/main/java/com/hongguo/android/$rel"))
            .firstOrNull { it.exists() }?.readText() ?: error("missing $rel")

    private fun manifest(): String =
        listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml"))
            .firstOrNull { it.exists() }?.readText() ?: error("missing manifest")

    // ---------------- 1. 每部作品记住倍速 / 画面比例 ----------------

    @Test fun perWorkAspectAndSpeedRemembered() {
        val saved = mutableListOf<PluginAspectMode>()
        val state = PluginAspectState(PluginAspectMode.FIT) { saved += it }
        assertEquals(PluginAspectMode.FIT, state.mode)
        state.choose(PluginAspectMode.ZOOM)
        assertEquals(PluginAspectMode.ZOOM, state.mode)
        assertEquals(listOf(PluginAspectMode.ZOOM), saved)
        state.choose(PluginAspectMode.ZOOM)
        assertEquals("相同值不重复写盘", listOf(PluginAspectMode.ZOOM), saved)
        assertEquals(PluginAspectMode.ZOOM, PluginAspectMode.fromKey("zoom"))
        assertEquals("未知 key 回落适应", PluginAspectMode.FIT, PluginAspectMode.fromKey("bogus"))
        assertEquals(PluginAspectMode.FIT, PluginAspectMode.fromKey(null))
        // 画面比例三档：适应 / 铺满 / 拉伸。
        assertEquals(listOf("适应", "铺满", "拉伸"), PluginAspectMode.entries.map { it.label })

        val policy = src("plugin/PluginPlayerPolicy.kt")
        assertTrue(policy.contains("KEY_WORK_SPEED"))
        assertTrue(policy.contains("fun readSpeed(context: Context, work: String)"))
        assertTrue(policy.contains("fun writeSpeed(context: Context, work: String, speed: Float)"))
        assertTrue(policy.contains("fun readAspect(context: Context, work: String)"))
        assertTrue(policy.contains("fun writeAspect(context: Context, work: String, mode: PluginAspectMode)"))
        for (file in listOf("plugin/PluginPlayerScreens.kt", "plugin/VodScreens.kt")) {
            val text = src(file)
            assertTrue("$file 进入该剧还原本剧倍速", text.contains("PluginPlayerPrefs.readSpeed(context, workName)"))
            assertTrue("$file 切倍速记住本剧", text.contains("PluginPlayerPrefs.writeSpeed(context, workName, it)"))
            assertTrue("$file 进入该剧还原本剧比例", text.contains("PluginPlayerPrefs.readAspect(context, workName)"))
            assertTrue("$file 切比例记住本剧", text.contains("PluginPlayerPrefs.writeAspect(context, workName, it)"))
        }
        val player = src("plugin/PluginLandscapePlayer.kt")
        assertTrue(player.contains("plugin_player_aspect") && player.contains("plugin_player_aspect_picker"))
    }

    // ---------------- 2. 睡眠定时 / 自动连播倒计时 / 跳过片头可见性 ----------------

    @Test fun sleepTimerOptionsCountdownAndEndOfEpisode() {
        assertEquals(listOf(0, 15, 30, 45, 60, -1), PluginSleepTimer.Options)
        assertEquals("关闭", PluginSleepTimer.label(0))
        assertEquals("15 分钟", PluginSleepTimer.label(15))
        assertEquals("播完本集", PluginSleepTimer.label(-1))
        assertEquals("非法档位回落关闭", 0, PluginSleepTimer.normalize(7))
        assertEquals(30, PluginSleepTimer.remainingSeconds(30_000L, 0L))
        assertEquals(0, PluginSleepTimer.remainingSeconds(1_000L, 9_000L))
        assertEquals("14:05", PluginSleepTimer.formatRemaining(845))
        assertEquals("1:01:01", PluginSleepTimer.formatRemaining(3661))

        val state = PluginSleepTimerState()
        assertFalse(state.isActive)
        state.select(15, nowElapsedMs = 1_000L)
        assertTrue(state.isActive)
        assertEquals(900, state.remainingSeconds)
        assertEquals(30, state.remainingSeconds - 870)
        state.tick(12)
        assertEquals("00:12", state.badgeText)
        state.select(-1, nowElapsedMs = 2_000L)
        assertTrue("播完本集阻止自动连播", state.blocksAutoAdvance)
        assertEquals("本集结束", state.badgeText)
        state.clear()
        assertFalse(state.isActive)
        val screens = listOf(src("plugin/PluginPlayerScreens.kt"), src("plugin/VodScreens.kt")).joinToString("\n")
        assertTrue(screens.contains("rememberPluginSleepTimer(player)"))
        assertTrue(src("plugin/Wave3Player.kt").contains("定时结束，已暂停"))
        assertTrue(src("plugin/Wave3Player.kt").contains("player.pause()"))
    }

    @Test fun autoNextCountdownAndSkipIntroVisibilityRules() {
        assertEquals(5, PluginAutoNext.Seconds)
        assertTrue(PluginAutoNext.shouldCountdown(ended = true, hasNext = true, autoPlayNext = true, cancelled = false, sleepBlocksAutoAdvance = false))
        assertFalse(PluginAutoNext.shouldCountdown(true, false, true, false, false))
        assertFalse(PluginAutoNext.shouldCountdown(true, true, false, false, false))
        assertFalse(PluginAutoNext.shouldCountdown(true, true, true, true, false))
        assertFalse(PluginAutoNext.shouldCountdown(true, true, true, false, true))
        assertEquals("5 秒后播放下一集", PluginAutoNext.label(5))
        // 黑屏 / 缓冲中绝不显示跳过片头按钮；出画面播放中且在片头内才显示。
        assertFalse(PlaybackSkipPolicy.showSkipIntroButton(0, 1_440_000, 85, playing = false, loading = true, buffering = false))
        assertFalse(PlaybackSkipPolicy.showSkipIntroButton(0, 1_440_000, 85, playing = true, loading = false, buffering = true))
        assertFalse(PlaybackSkipPolicy.showSkipIntroButton(5_000, 0, 85, playing = true, loading = false, buffering = false))
        assertTrue(PlaybackSkipPolicy.showSkipIntroButton(5_000, 1_440_000, 85, playing = true, loading = false, buffering = false))
        assertFalse(PlaybackSkipPolicy.showSkipIntroButton(90_000, 1_440_000, 85, playing = true, loading = false, buffering = false))
        val player = src("plugin/PluginLandscapePlayer.kt")
        // 第 5 波：跳过片头片尾 UI 已彻底移除（纯策略保留兼容，播放器不再接）。
        assertFalse(player.contains("PlaybackSkipPolicy.showSkipIntroButton"))
        assertFalse(player.contains("plugin_player_skip"))
        for (file in listOf("plugin/PluginPlayerScreens.kt", "plugin/VodScreens.kt")) {
            val text = src(file)
            assertTrue("$file 片尾倒计时条", text.contains("nextCountdown") && text.contains("PluginAutoNext.shouldCountdown"))
            assertTrue("$file 有取消 / 立即下一集", text.contains("autoNextCancelled") && text.contains("onCancelAutoNext"))
            assertTrue("$file 首线快启（拿到地址直接播）", text.contains("立即起播"))
        }
    }

    // ---------------- 3. 批量标已看 / 隐藏作品 ----------------

    @Test fun batchMarkAllWatchedAndHiddenWorks() {
        assertEquals(2, BatchWatched.count(listOf(true, false, true)))
        assertFalse(BatchWatched.isAll(listOf(true, false, true)))
        assertTrue(BatchWatched.isAll(listOf(true, true)))
        assertFalse(BatchWatched.isAll(emptyList()))
        assertEquals("标记为已观看: 2/3", BatchWatched.label(listOf(true, false, true)))
        assertTrue("批量标已看后全部集卡已看", DetailCapy.episodeState(0, null, null, null, markedAllWatched = true).watched)
        val prefs = src("plugin/DetailCapy.kt")
        assertTrue(prefs.contains("fun markWatched(context: Context, key: String, watched: Boolean)"))
        for (file in listOf("plugin/VodScreens.kt", "plugin/AnimeCinema.kt", "plugin/RecommendScreens.kt")) {
            val text = src(file)
            assertTrue("$file 全季批量已看", text.contains("PluginDetailPrefs.markWatched(context, favKey, true)"))
            assertTrue("$file 从头播放", text.contains("fromStart = true"))
        }
        val vod = src("plugin/VodScreens.kt")
        assertTrue("查看全部全季列表", vod.contains("PluginEpisodeListSheet") && vod.contains("detail_mark_all_watched"))
        val sheet = vod.substringAfter("private fun PluginEpisodeListSheet").substringBefore("internal fun VodDetailScreen")
        val badge = sheet.substringAfter("if (watched(index)) Box", "").substringBefore("Column(")
        assertTrue("已看徽标使用 COUI 成功色", sheet.contains("val green = tone.colors.success") && badge.contains("CircleShape).background(green)"))
        assertTrue("已看徽标有可读标签", badge.contains("Icon(COUIIcons.Ok, \"已看\""))
        assertFalse("详情页不再有多余的隐藏圆钮", vod.contains("detail_hide"))
        assertTrue("隐藏作品入口收进隐私与安全", src("MyScreen.kt").contains("PrivacySettingsPage") && src("MyScreen.kt").contains("my_hidden_works"))
        assertTrue("继续观看过滤隐藏", src("WatchTab.kt").contains("DiemuPrefs.isHidden"))
        assertTrue("隐藏列表可恢复", src("MyScreen.kt").contains("HiddenWorksDialog") && src("MyScreen.kt").contains("unhideWork"))
    }

    // ---------------- 4. 年度观影报告 ----------------

    @Test fun annualReportStatistics() {
        val stats = WatchStatsSnapshot(mapOf(
            LocalDate.of(2027, 1, 5) to 30 * 60_000L,
            LocalDate.of(2027, 1, 20) to 30 * 60_000L,
            LocalDate.of(2027, 3, 2) to 45 * 60_000L,
            LocalDate.of(2026, 12, 31) to 99 * 60_000L,
        ))
        val ts = U.time(2027, 2, 1)
        val entries = listOf(
            ReportEntry(ReportKind.VOD, "某剧", "第1集", 0, ts),
            ReportEntry(ReportKind.VOD, "某剧", "第3集", 2, ts + 1),
            ReportEntry(ReportKind.ANIME, "某番", "第2集", 1, ts + 2),
            ReportEntry(ReportKind.DRAMA, "短剧", "第1集", 0, U.time(2026, 12, 31)),
        )
        val report = AnnualReportBuilder.build(2027, stats, entries)
        assertTrue(report.hasData)
        assertEquals(105 * 60_000L, report.totalMillis)
        assertEquals(12, report.monthlyMillis.size)
        assertEquals(60 * 60_000L, report.monthlyMillis[0])
        assertEquals(45 * 60_000L, report.monthlyMillis[2])
        assertEquals(0L, report.monthlyMillis[1])
        assertEquals("只算 2027 年 2 部", 2, report.worksCount)
        assertEquals("某剧 3 集 + 某番 2 集", 5, report.episodesCount)
        assertEquals(ReportKind.VOD, report.topKind)
        val empty = AnnualReportBuilder.build(2027, WatchStatsSnapshot(), emptyList())
        assertFalse(empty.hasData)
        val screen = src("AnnualReportScreen.kt")
        assertTrue(screen.contains("annual_report_empty") && screen.contains("annual_report_months"))
        assertTrue(src("MainActivity.kt").contains("AppTab.ANNUAL_REPORT -> AnnualReportScreen"))
        assertTrue(src("MyScreen.kt").contains("my_annual_report"))
    }

    // ---------------- 5. 搜索历史 + 热搜 + 无痕模式 ----------------

    @Test fun searchHistoryHotSearchAndIncognito() {
        assertEquals(listOf("b", "a"), recordSearchHistory(listOf("a"), "b"))
        assertEquals(listOf("A"), recordSearchHistory(listOf("a", "x"), "A").take(1))
        assertEquals(15, recordSearchHistory((1..20).map { "q$it" }, "new").size)
        assertEquals(listOf("q1"), recordSearchHistory(listOf("q1"), "   "))

        val homes = mapOf(
            BangumiRecommend.id to RecHomeUi(loading = false, rows = listOf(RecRow("r", "热", listOf(
                RecItem(BangumiRecommend.id, "1", "番剧热搜一", ""), RecItem(BangumiRecommend.id, "2", "番剧热搜二", ""))))),
            TmdbProvider.id to RecHomeUi(loading = false, rows = listOf(RecRow("r", "热", listOf(
                RecItem(TmdbProvider.id, "3", "TMDB 热搜", ""))))),
        )
        assertEquals(listOf("番剧热搜一", "番剧热搜二", "TMDB 热搜"), HotSearch.fromHomes(homes))
        assertEquals(HotSearch.Fallback, HotSearch.fromHomes(emptyMap()))

        val screen = src("SearchScreens.kt")
        assertTrue(screen.contains("SearchHistorySection(state.searchHistory, pickKeyword"))
        assertTrue(screen.contains("HotSearchSection(pickKeyword)"))
        assertTrue("搜索历史一键清空", screen.contains("model::clearSearchHistory"))
        val vm = src("HongguoViewModel.kt")
        assertTrue(vm.contains("if (DiemuPrefs.incognito) state.value.searchHistory else recordSearchHistory"))
        assertTrue(src("SearchRecents.kt").contains("if (DiemuPrefs.incognito) return"))
        assertTrue(src("LibraryStore.kt").contains("if (DiemuPrefs.incognito) return"))
        assertTrue(src("plugin/PluginRepository.kt").contains("if (com.hongguo.android.DiemuPrefs.incognito) return"))
        assertTrue(src("plugin/VodRepository.kt").contains("if (com.hongguo.android.DiemuPrefs.incognito) return"))
        assertTrue(src("MyScreen.kt").contains("incognito_mode") && src("MyScreen.kt").contains("DiemuPrefs.updateIncognito"))
    }

    // ---------------- 6. 剪贴板配置识别 ----------------

    @Test fun clipboardConfigDetection() {
        val kazumi = """{"name":"测试规则","version":"1.0","searchURL":"https://example.invalid/s?q=@keyword","searchList":"//a[@class='item']"}"""
        assertEquals(com.hongguo.android.plugin.ClipboardConfigKind.KAZUMI_RULE, ClipboardConfig.detect(kazumi))
        val tvbox = """{"sites":[{"key":"a","name":"A","type":1,"api":"https://example.invalid/api.php/provide/vod/"}]}"""
        assertEquals(com.hongguo.android.plugin.ClipboardConfigKind.VOD_CONFIG, ClipboardConfig.detect(tvbox))
        val cms = """{"class":[{"type_id":1,"type_name":"电影"}],"list":[{"vod_id":1,"vod_name":"x"}]}"""
        assertEquals(com.hongguo.android.plugin.ClipboardConfigKind.VOD_CONFIG, ClipboardConfig.detect(cms))
        assertEquals(com.hongguo.android.plugin.ClipboardConfigKind.CONFIG_URL, ClipboardConfig.detect("https://example.invalid/tvbox/config.json"))
        assertEquals(com.hongguo.android.plugin.ClipboardConfigKind.CONFIG_URL, ClipboardConfig.detect("https://example.invalid/api.php/provide/vod/"))
        assertNull(ClipboardConfig.detect("普通的一段文字"))
        assertNull(ClipboardConfig.detect("https://example.invalid/news/123"))
        assertNull(ClipboardConfig.detect(""))
        assertNull(ClipboardConfig.detect(null))
        assertEquals(ClipboardConfig.fingerprint("abc"), ClipboardConfig.fingerprint("  abc  "))
        val banner = src("plugin/ClipboardConfig.kt")
        assertTrue(banner.contains("IS_SENSITIVE") && banner.contains("wasPrompted") && banner.contains("importClipboardConfig"))
        assertTrue(src("plugin/SourceManagerScreen.kt").contains("ClipboardImportBanner"))
        assertTrue(src("HomeSourceUi.kt").contains("ClipboardImportBanner"))
    }

    // ---------------- 7. 源分组 / 排序 / 单测 / 扫码 ----------------

    @Test fun sourceManagerOrderSpeedTestAndGrouping() {
        val vodRepo = src("plugin/VodRepository.kt")
        assertTrue(vodRepo.contains("fun moveSite(id: String, delta: Int)"))
        assertTrue(vodRepo.contains("suspend fun checkSiteHealthNow(siteId: String)"))
        assertTrue(src("plugin/PluginRepository.kt").contains("fun moveRule(name: String, delta: Int)"))
        val manager = src("plugin/SourceManagerScreen.kt")
        assertTrue("按类型分组", manager.contains("苹果CMS 接口") && manager.contains("TVBox 爬虫") && manager.contains("聚合"))
        assertTrue(manager.contains("source_vod_group"))
        assertTrue("上移 / 下移", manager.contains("source_vod_up") && manager.contains("source_vod_down") && manager.contains("source_rule_up") && manager.contains("source_rule_down"))
        assertTrue("单独测速", manager.contains("source_vod_speed") && manager.contains("source_rule_speed"))
        assertTrue("扫码导入入口", manager.contains("source_scan_import") && manager.contains("zxing.client.android.SCAN"))
    }

    // ---------------- 8. 字幕 / 夜间音量 / 软解 / 后台音频 ----------------

    @Test fun subtitleStyleNightVolumeDecodeAndBackgroundAudio() {
        assertEquals(PluginSubtitleFormat.SRT, PluginSubtitleFormat.fromFileName("a.SRT"))
        assertEquals(PluginSubtitleFormat.VTT, PluginSubtitleFormat.fromFileName("b.vtt"))
        assertEquals(PluginSubtitleFormat.ASS, PluginSubtitleFormat.fromFileName("c.ass"))
        assertEquals(PluginSubtitleFormat.ASS, PluginSubtitleFormat.fromFileName("d.ssa"))
        assertNull(PluginSubtitleFormat.fromFileName("e.txt"))
        val style = PluginSubtitleStyle(PluginSubtitleSize.LARGE, outline = false, background = PluginSubtitleBackground.BLACK)
        assertTrue(style.fontSizeSp() > 18f)
        assertNotNull(style.captionStyle())
        val helper = src("plugin/Wave3Player.kt")
        assertFalse(helper.contains("MediaStore.Images") || helper.contains("PluginScreenshot"))
        for (token in listOf("applySubtitleStyle", "PluginBackgroundAudioEffect", "PluginNightVolume")) {
            if (token.isNotEmpty()) assertTrue("Wave3Player 缺少 $token", helper.contains(token))
        }
        assertEquals(0.82f, PluginNightVolume.effectiveVolume(true), 0.0001f)
        assertEquals(1f, PluginNightVolume.effectiveVolume(false), 0.0001f)
        val video = src("VideoPlayer.kt")
        assertTrue(video.contains("MediaCodecSelector.PREFER_SOFTWARE"))
        assertTrue(video.contains("DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF"))
        val settings = src("MyScreen.kt")
        for (tag in listOf("settings_night_volume", "settings_software_decode", "settings_subtitle_size", "settings_subtitle_outline", "settings_subtitle_background")) {
            assertTrue("播放设置缺少 $tag", settings.contains(tag))
        }
        for (file in listOf("plugin/PluginPlayerScreens.kt", "plugin/VodScreens.kt")) {
            val text = src(file)
            assertTrue("$file 字幕选择器", text.contains("ActivityResultContracts.OpenDocument()"))
            assertFalse("$file 已移除保存到相册功能", text.contains("PluginScreenshot") || text.contains("onScreenshot"))
            assertTrue("$file 夜间音量", text.contains("PluginNightVolume.effectiveVolume"))
            assertTrue("$file 后台音频", text.contains("PluginBackgroundAudioEffect(backgroundAudio"))
            assertTrue("$file 记字幕到本剧", text.contains("PluginPlayerPrefs.writeSubtitle(context, workName"))
        }
        assertTrue("优先软解：rememberPluginPlayer 读偏好", src("plugin/PluginPlayer.kt").contains("PluginPlayerPrefs.readPreferSoftwareDecode(context)"))
        assertTrue("优先软解：软解 ExoPlayer", src("plugin/PluginPlayer.kt").contains("createPluginPlayerSoftware"))
        val player = src("plugin/PluginLandscapePlayer.kt")
        assertFalse("不再提供截屏按钮", player.contains("plugin_player_screenshot") || player.contains("ScreenCapture"))
        assertTrue("字幕入口", player.contains("plugin_player_subtitle_pick") && player.contains("plugin_player_subtitle_clear"))
    }

    // ---------------- 9. OLED / 省流量 / 应用锁 / 快捷方式 / 小部件 / 隐私页 ----------------

    @Test fun oledDataSaverLockShortcutsWidgetAndPolicyPages() {
        assertTrue(src("DiemuSettings.kt").contains("oled_black") && src("DiemuSettings.kt").contains("DiemuPrefs::updateOledBlack"))
        val theme = src("AppTheme.kt")
        assertTrue(theme.contains("DiemuPrefs.oledBlack") && theme.contains("oledBlackColors") && theme.contains("Color.Black"))
        assertTrue(theme.contains("backgroundWithCard = Color.Black"))
        val settings = src("MyScreen.kt")
        assertTrue(settings.contains("settings_data_saver") && settings.contains("DiemuPrefs.updateDataSaver"))
        assertTrue(src("plugin/PluginPlayer.kt").contains("enabled && !com.hongguo.android.DiemuPrefs.dataSaver"))
        assertTrue(src("CinemaComponents.kt").contains("DiemuPrefs.dataSaver"))
        assertTrue(src("HongguoViewModel.kt").contains("if (DiemuPrefs.dataSaver) return"))

        val lock = src("AppLock.kt")
        assertTrue(lock.contains("createConfirmDeviceCredentialIntent") && lock.contains("isDeviceSecure"))
        assertTrue(lock.contains("AppLockGate") && lock.contains("app_lock_gate"))
        assertTrue(src("MainActivity.kt").contains("AppLockGate(DiemuPrefs.appLock)"))
        assertTrue(settings.contains("app_lock") && settings.contains("DiemuPrefs.updateAppLock"))
        assertTrue("应用锁不新增权限（系统锁屏验证）", !manifest().contains("USE_BIOMETRIC"))

        val manifest = manifest()
        assertTrue(manifest.contains("android.app.shortcuts") && manifest.contains("@xml/shortcuts"))
        assertTrue(manifest.contains("com.hongguo.android.shortcut.CONTINUE") && manifest.contains("com.hongguo.android.shortcut.SEARCH"))
        assertTrue(manifest.contains("DiemuWidgetProvider") && manifest.contains("APPWIDGET_UPDATE"))
        assertTrue(src("MainActivity.kt").contains("ACTION_SHORTCUT_CONTINUE") && src("MainActivity.kt").contains("ACTION_SHORTCUT_SEARCH"))
        assertTrue(src("DiemuWidgetProvider.kt").contains("buildViews") && src("DiemuWidgetProvider.kt").contains("RecentContinueStore.read"))
        assertTrue(src("RecentContinueStore.kt").contains("DiemuWidgetProvider.updateAll"))

        assertTrue(settings.contains("my_privacy") && settings.contains("my_licenses"))
        val policy = src("PolicyPages.kt")
        assertTrue(policy.contains("PrivacyPolicyScreen") && policy.contains("OpenSourceLicensesScreen"))
        assertTrue(policy.contains("Telemetry.available") && policy.contains("Telemetry.isPreview") && policy.contains("Telemetry.isEnabledPref"))
        val main = listOf(File("src/main"), File("app/src/main")).first { it.resolve("res/values/policy.xml").isFile }
        val privacy = main.resolve("res/values/policy.xml").readText()
        for (topic in listOf("无痕模式", "WebDAV", "备份不包含账号凭据和密钥", "同步观看进度", "Sentry")) {
            assertTrue("隐私说明缺少：$topic", privacy.contains(topic))
        }
        assertTrue(policy.contains("Intent.ACTION_VIEW") && policy.contains("assets.open"))
        for (name in listOf("GPL-3.0.txt", "Apache-2.0.txt", "hongguo-web-MIT.txt", "jsoup-MIT.txt")) {
            assertTrue("缺少可阅读的许可：$name", policy.contains(name) && main.resolve("assets/licenses/$name").length() > 0)
        }
        assertTrue(src("MainActivity.kt").contains("AppTab.PRIVACY_POLICY -> PrivacyPolicyScreen"))
        assertTrue(src("MainActivity.kt").contains("AppTab.OPEN_SOURCE_LICENSES -> OpenSourceLicensesScreen"))
    }

    // ---------------- 9b. 被杀后回到进度（持久化作品 + 集 + 位置） ----------------

    @Test
    fun processKillResumesFromPersistedWorkEpisodeAndPosition() {
        assertEquals(7_000L, EpisodeProgress.resumeFromStored("10000,60000,123"))
        assertEquals(0L, EpisodeProgress.resumeFromStored("2000,60000,123"))
        assertEquals(0L, EpisodeProgress.resumeFromStored("59000,60000,123"))
        assertEquals(0L, EpisodeProgress.resumeFromStored("bad"))
        assertEquals(EpisodeProgress.episodeKey("第01集", 12), EpisodeProgress.episodeKey("第1集", 12))
        val plugin = src("plugin/PluginRepository.kt")
        val vod = src("plugin/VodRepository.kt")
        assertTrue("动漫历史写盘并在重启时读回", plugin.contains("persistAnimeHistory()") && plugin.contains("readJson(\"anime_history.json\")"))
        assertTrue("影视历史写盘并在重启时读回", vod.contains("persistHistory()") && vod.contains("read(\"vod_history.json\")"))
        assertTrue("跨源进度表按作品 + 集持久化", src("plugin/EpisodeProgress.kt").contains("prefs?.getString(k, null)"))
        assertTrue("打开作品时从持久化进度续播", plugin.contains("EpisodeProgress.resumeAt") && vod.contains("EpisodeProgress.resumeAt"))
    }

    // ---------------- 10. 真机视觉对齐回归 ----------------

    @Test fun visualAlignmentFixesAreWired() {
        val detail = src("plugin/VodScreens.kt")
        assertTrue("详情页强制海报主色深底", detail.contains("PosterTintedTheme(coverUrl = image, plainPage = false, forceDark = true)"))
        assertTrue("主按钮亮白圆胶囊", detail.contains("whitePill = true"))
        assertTrue("去掉海报第 4 钮", !detail.contains("\"plugin_detail_poster\""))
        assertTrue("查看全部", detail.contains("查看全部"))
        val rec = src("plugin/RecommendScreens.kt")
        assertFalse("去掉 AniList 灰字署名", rec.contains("provider.credit"))
        assertTrue("简介优先中文", rec.contains("DetailCapy.preferChineseSummary"))
        val dialog = src("plugin/DetailCapyUi.kt")
        assertFalse("跳过设置弹窗已移除", dialog.contains("SkipOptionRow") || dialog.contains("DetailSkipDialog"))
        assertTrue("详情页资源空提示跟随成对明暗", dialog.contains("LocalDetailTone") && dialog.contains("DetailEmptyResourceNotice"))
        assertTrue("详情页自适应明暗整棵子树", detail.contains("LocalDetailTone.current") && detail.contains("COUITheme(colors = tone.colors)"))
        assertTrue("播放器整体深色主题", src("plugin/PluginLandscapePlayer.kt").contains("HongguoTheme(AppThemeStyle.WARM, dark = true"))
        assertTrue("英文简介最多 1 行", src("CinemaComponents.kt").contains("0x4E00..0x9FFF"))
    }
}

private object U {
    fun time(year: Int, month: Int, day: Int): Long =
        java.time.LocalDate.of(year, month, day).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
}
