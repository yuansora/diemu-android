package com.hongguo.android

import androidx.compose.ui.graphics.toArgb
import com.hongguo.android.plugin.AnimeChapterTimeoutMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 第 5 波（settings-polish 最终收尾包）：
 * 详情页自适应明暗根治明暗分裂 / 砍掉跳过 UI / Capy 极简设置 / ··· 菜单与月历精修 /
 * 动漫选集 10s 超时 / 首页字色恒定中性 / 播放器单一锁屏 + 轻薄偏上 HUD。
 */
class SettingsPolishTest {
    private fun src(rel: String): String =
        listOf(File("src/main/java/com/hongguo/android/$rel"), File("app/src/main/java/com/hongguo/android/$rel"))
            .firstOrNull { it.exists() }?.readText() ?: error("missing $rel")

    // ---------------- 1. 详情页自适应明暗（浅底深字 / 深底亮字成对） ----------------

    @Test
    fun detailThemeChoosesLightOrDarkByPosterLumaWithPairedContrast() {
        val darkPoster = 0xFF101820.toInt()
        val lightPoster = 0xFFF3EFE4.toInt()
        assertEquals("深海报判深色", true, PosterColorMath.detailIsDark(darkPoster))
        assertEquals("浅海报判浅色", false, PosterColorMath.detailIsDark(lightPoster))
        assertEquals("没取到色时跟随应用", null, PosterColorMath.detailIsDark(null))

        val darkBg = PosterColorMath.detailBackdrop(darkPoster, dark = true)
        val lightBg = PosterColorMath.detailBackdrop(lightPoster, dark = false)
        val lightInk = 0xFF14181F.toInt()
        val darkInk = 0xFFF7F9FC.toInt()
        assertTrue("深炭底 + 亮字对比 ≥ 4.5", PosterColorMath.contrast(darkBg, darkInk) >= 4.5)
        assertTrue("柔和浅米底 + 深字对比 ≥ 7", PosterColorMath.contrast(lightBg, lightInk) >= 7.0)
        assertTrue("浅底真的够亮（相对亮度 ≥ 0.72）", PosterColorMath.relativeLuminance(lightBg) >= 0.72)
        // 浅色底向暖米收（色相不再花），依旧比深色底亮很多
        assertTrue(PosterColorMath.lstar(lightBg) > 85f)
        assertTrue(PosterColorMath.lstar(darkBg) < 25f)
    }

    @Test
    fun detailSubtreeAndRootOverlaySheetSharePairedToneColors() {
        val poster = src("PosterColor.kt")
        for (token in listOf("data class DetailTone", "LocalDetailTone", "detailIsDark(posterPalette?.average)",
            "io.github.suqi8.coui.kmp.theme.lightColorScheme()", "surface = page.value", "LocalDetailTone provides detailTone")) {
            assertTrue("PosterColor 缺少 $token", poster.contains(token))
        }
        val vod = src("plugin/VodScreens.kt")
        for (token in listOf(
            "PosterTintedTheme(coverUrl = image, plainPage = false, forceDark = true)",
            "LocalDetailTone.current ?: DetailTone(",
            "COUITheme(colors = tone.colors)",
            "dragHandleColor = tone.inkTertiary",
            // 关闭材质时用详情底色渐变。
            "topBarGlowFor(",
            "Brush.verticalGradient(listOf(",
            "tone.background.copy(alpha = .98f)",
        )) assertTrue("VodScreens 缺少 $token", vod.contains(token))
        val roadSheet = vod.substringAfter("OverlayBottomSheet(show = roadOpen").substringBefore("private fun DetailTitleBar")
        assertFalse("线路标题不继承外层宿主的字色", roadSheet.substringBefore("onDismissRequest").contains("title ="))
        assertTrue("线路标题使用详情主题", roadSheet.substringAfter("COUITheme(colors = tone.colors)", "").contains("color = tone.ink,"))
        assertTrue("全季弹窗自绘标题用 tone.ink", vod.contains("Text(title, color = tone.ink"))
    }

    @Test
    fun detailShowsOneScheduleActionAndOnlyActionableMenuRows() {
        val vod = src("plugin/VodScreens.kt")
        assertTrue("追更日历圆钮", vod.contains("detail_calendar_button") && vod.contains("CinemaRoundAction(COUIIcons.Months, \"追更日历\""))
        assertTrue("有进度补第 4 枚从头播放", vod.contains("DetailCapy.fromStartVisible(currentEpisode != null, episodes.size)"))
        assertTrue("右上 ··· 菜单", vod.contains("detail_more") && vod.contains("detail_more_menu"))
        assertEquals(1, Regex("calendarOpen = true").findAll(vod).count())
        assertTrue(vod.contains("if (schedule != null) CinemaRoundAction"))
        val menu = vod.substringAfter("private fun DetailTitleBar").substringBefore("private fun DetailCalendarSheet")
        assertFalse(menu.contains("追更日历") || menu.contains("detail_more_calendar"))
        val rows = menu.substringAfter("ListPopupColumn {", "")
        assertTrue("使用 COUI 列表菜单", rows.contains("DropdownImpl("))
        assertFalse("菜单项必须是 ListPopupColumn 的直接子项，否则手指点击失效", rows.substringBefore("DropdownImpl(").contains("Box("))
        assertTrue("月历卡顶部小海报", vod.contains("44.dp).height(62.dp)") && vod.contains("rememberCrossfadeRequest(image)"))
        assertTrue("月历卡右侧 × 圆钮", vod.contains("calendar_close") && vod.contains("CircleShape"))
        for (file in listOf("plugin/VodScreens.kt", "plugin/AnimeCinema.kt", "plugin/RecommendScreens.kt")) {
            val code = src(file)
            assertFalse("$file 已移除跳过圆钮", code.contains("detail_skip"))
            assertFalse("$file 已移除隐藏圆钮", code.contains("detail_hide"))
            assertTrue("$file 已观看圆钮", code.contains("detail_watched") && code.contains("\"已观看\""))
        }
    }

    // ---------------- 2. 跳过片头片尾 UI 彻底移除 ----------------

    @Test
    fun skipIntroOutroUiIsGoneButPreferencesStayCompatible() {
        val player = src("plugin/PluginLandscapePlayer.kt")
        for (token in listOf("plugin_player_skip", "plugin_player_skip_window", "plugin_player_skip_intro",
            "PlaybackSkipMode", "SkipSettingBlock", "introSkipSeconds", "outroSkipSeconds")) {
            assertFalse("播放器仍有 $token", player.contains(token))
        }
        val settings = src("MyScreen.kt")
        for (token in listOf("settings_intro_skip", "settings_outro_skip", "跳过片头片尾", "DetailSkipDialog", "跳过设置")) {
            assertFalse("设置/我的仍有 $token", settings.contains(token))
        }
        val dialog = src("plugin/DetailCapyUi.kt")
        assertFalse(dialog.contains("DetailSkipDialog") || dialog.contains("SkipOptionRow"))
        for (file in listOf("plugin/PluginPlayerScreens.kt", "plugin/VodScreens.kt")) {
            val code = src(file)
            assertFalse("$file 不再接跳过", code.contains("PlaybackSkipPolicy") || code.contains("skipMode"))
        }
        // 底层偏好 / 策略保留兼容读空
        val policy = src("plugin/PluginPlayerPolicy.kt")
        for (token in listOf("enum class PlaybackSkipMode", "internal object PlaybackSkipPolicy",
            "fun readIntroSkip", "fun readOutroSkip", "fun readSkipMode", "KEY_INTRO_SKIP")) {
            assertTrue("兼容层缺少 $token", policy.contains(token))
        }
    }

    // ---------------- 3. COUI 设置分组及真实入口 ----------------

    @Test
    fun couiSettingsDestinationsAndPanels() {
        val my = src("MyScreen.kt")
        val home = my.substring(my.indexOf("internal fun MyScreen("), my.indexOf("private fun GeneralSettingsPage("))
        val groups = listOf("常规", "播放", "数据", "其它")
        val positions = groups.map { home.indexOf("SettingsGroup(title = \"$it\")") }
        assertTrue(positions.all { it > 0 } && positions == positions.sorted())
        assertFalse("首页零松散开关", home.contains("SettingSwitch("))
        val icons = Regex("icon = COUIIcons\\.(\\w+),").findAll(home).map { it.groupValues[1] }.toList()
        assertEquals("设置首页功能入口", 13, icons.size)
        assertEquals("零撞图标", icons.size, icons.toSet().size)
        assertFalse("政策入口只在关于页展示", home.contains("AppTab.PRIVACY_POLICY") || home.contains("AppTab.OPEN_SOURCE_LICENSES"))
        for (token in listOf("CouiTopBarStyle.SettingsHome", "NavDisplay(", "rememberSaveableStateHolderNavEntryDecorator()", "couiVerticalScroll(")) {
            assertTrue("设置页需接入 $token", home.contains(token))
        }
        // 外观主题弹窗：3 张预览卡片 + 8 颗色球 + OLED
        assertTrue(my.contains("ThemePickerDialog"))
        assertTrue(my.contains("ThemeMode.entries.forEach { mode ->"))
        assertTrue(my.contains("\"theme_preview_\${mode.key}\""))
        assertTrue(my.contains("ThemeAccent.entries.chunked(4)"))
        assertTrue(my.contains("\"theme_accent_\${accent.key}\""))
        assertTrue(my.contains("tag = \"oled_black\""))
        assertEquals(8, ThemeAccent.entries.size)
        // 二级子页
        for (token in listOf("GeneralSettingsPage", "PrivacySettingsPage", "SubtitleSettingsPage",
            "AudioSettingsPage", "AboutSettingsPage", "about_app_info", "AboutGuideEntry()", "ProjectHomeEntry()")) {
            assertTrue("缺少 $token", my.contains(token))
        }
        assertTrue(home.contains("tag = \"my_update\"") && home.contains("updateModel.showUpdateDialog(about = false)"))
        assertFalse("关于页不再重复检查更新", my.contains("about_check_update"))
        // 缓存管理：比例条 + 4 类明细 + 清除全部
        for (token in listOf("storage_ratio_bar", "storage_clear_all")) {
            assertTrue("缓存页缺少 $token", my.contains(token))
        }
        val strings = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
        val zh = File(strings, "values/strings_storage.xml").readText()
        val en = File(strings, "values-en/strings_storage.xml").readText()
        for ((key, label) in mapOf("image" to "图片缓存", "api" to "接口缓存", "download" to "下载缓存", "other" to "其他缓存")) {
            val id = "storage_${key}_title"
            assertTrue("缓存页缺少 $label", my.contains("R.string.$id") && my.contains("\"storage_clear_$key\""))
            assertTrue("缺少中文分类名 $label", zh.contains("name=\"$id\">$label</string>"))
            assertTrue("缺少英文分类名 $id", en.contains("name=\"$id\""))
        }
        val cache = src("CacheStorage.kt")
        for (token in listOf("apiBytes", "downloadBytes", "val otherBytes", "CacheCategory.API", "CacheCategory.DOWNLOAD")) {
            assertTrue("CacheStorage 缺少 $token", cache.contains(token))
        }
        // 下载 / 备份 顶部分段胶囊
        val download = src("DownloadScreens.kt")
        val tasks = download.substringAfter("item(key = \"segmented\")").substringBefore("managerNotices(")
        for (token in listOf("SegmentButton(", "downloads_segmented", "\"正在下载\"", "\"已下载\"", "selectedIndex = centerTab", "onSelectedIndexChange", "centerTab =")) {
            assertTrue("任务分段缺少 $token", tasks.contains(token))
        }
        assertFalse("任务分段不应重复叠加手绘样式", tasks.contains("RoundedCornerShape(") || tasks.contains(".clickable"))
        assertTrue(download.contains("val wantCompleted = centerTab == 1"))
        assertTrue(download.contains("(it.state == DownloadState.COMPLETED) == wantCompleted"))
        val backup = src("BackupSyncScreen.kt")
        for (token in listOf("SegmentButton(", "backup_segmented", "\"本地备份\"", "\"WebDAV\"", "onSelectedIndexChange",
            "AnimatedContent(", "backup_export", "backup_import", "webdav_url")) {
            assertTrue("备份页缺少 $token", backup.contains(token))
        }
        assertTrue("源管理改名源与订阅", src("plugin/SourceManagerScreen.kt").contains("title = \"源与订阅\""))
    }

    // ---------------- 4. 动漫选集 10s 超时 + 失败重试态 ----------------

    @Test
    fun animeChapterLoadingHasTenSecondTimeoutAndRetryState() {
        assertEquals(10_000L, AnimeChapterTimeoutMs)
        val repo = src("plugin/PluginRepository.kt")
        assertEquals("三处选集读取都接超时", 3, Regex("withTimeout\\(AnimeChapterTimeoutMs\\)").findAll(repo).count())
        assertTrue("选集三处都显式处理超时", Regex("catch \\(e: kotlinx\\.coroutines\\.TimeoutCancellationException\\)").findAll(repo).count() >= 3)
        assertTrue(repo.contains("加载失败 · 点按重试"))
        // TimeoutCancellationException 必须在 CancellationException 之前捕获（否则会当取消吞掉、loading 永不结束）
        val lastFetch = repo.lastIndexOf("withTimeout(AnimeChapterTimeoutMs)")
        val timeoutCatch = repo.indexOf("catch (e: kotlinx.coroutines.TimeoutCancellationException)", lastFetch)
        val cancelCatch = repo.indexOf("catch (e: CancellationException)", timeoutCatch)
        assertTrue("超时要在取消之前接住", timeoutCatch in 0 until cancelCatch)
        val anime = src("plugin/AnimeCinema.kt")
        assertTrue(anime.contains("加载失败 · 点按重试"))
        assertTrue(anime.contains("读取选集…"))
    }

    // ---------------- 5. 首页字色恒定中性（仅背景淡彩随轮播变） ----------------

    @Test
    fun homeTextColorsAreConstantNeutralNotTintedByCarousel() {
        assertEquals(0xFF14181F.toInt(), HomeInk.LightPrimary.toArgb())
        assertEquals(0xFFF7F9FC.toInt(), HomeInk.DarkPrimary.toArgb())
        assertTrue(HomeInk.LightSecondary.toArgb() != 0xFF14181F.toInt())
        val home = src("CinemaHome.kt")
        assertTrue(home.contains("internal object HomeInk"))
        assertTrue(home.contains("HomeInk.primary()") && home.contains("HomeInk.secondary()"))
        assertFalse("首页文字不再跟主题染色", Regex("Text\\([^)]*color\\s*=\\s*colors\\.label").containsMatchIn(home))
        val rec = src("plugin/RecommendScreens.kt")
        val d0 = rec.indexOf("internal fun RecommendDetailScreen(")
        val d1 = rec.indexOf("private fun RecItem.wideImage()")
        val homePart = rec.substring(0, d0) + rec.substring(d1)
        assertTrue(homePart.contains("HomeInk.primary()") && homePart.contains("HomeInk.secondary()"))
        assertFalse(Regex("Text\\([^)]*color\\s*=\\s*(COUITheme\\.colorScheme|colors)\\.label").containsMatchIn(homePart))
        assertTrue("背景淡彩仍随 settledPage 轮播变", rec.contains("slides.getOrNull(pager.settledPage)?.image"))
        val comp = src("CinemaComponents.kt")
        assertTrue(comp.contains("HomeInk.primary()"))
        assertFalse(comp.contains("colorScheme.labelPrimary"))
    }

    // ---------------- 6. 播放器单一锁屏 + 轻薄偏上 HUD ----------------

    @Test
    fun playerHasSingleEdgeLockAndCompactTopGestureHud() {
        val player = src("plugin/PluginLandscapePlayer.kt")
        assertFalse("右上角不再有重复锁屏钮", player.contains("IconButton(onClick = { locked = true; lastTouch = System.nanoTime() }"))
        assertTrue("左边缘一枚锁屏钮", player.contains("LockButton(locked = false, Modifier.align(Alignment.CenterStart))"))
        assertTrue("锁屏 tag 在左边缘按钮", player.contains("plugin_player_lock") && !player.contains("plugin_player_lock_side"))
        assertTrue("HUD 轻薄胶囊 + 偏上位置", player.contains("PlayerGestureHud(kind, level, compact = true") && player.contains("Alignment.TopCenter).padding(top = 72.dp)"))
        val gestures = src("PlayerGestures.kt")
        assertTrue(gestures.contains("compact: Boolean = false"))
        assertTrue(gestures.contains("if (compact)"))
        // 单行轻薄胶囊：图标 15dp / 细进度条 3dp
        assertTrue(gestures.contains("Modifier.size(15.dp)"))
        assertTrue(gestures.contains("height = 3.dp"))
    }
}
