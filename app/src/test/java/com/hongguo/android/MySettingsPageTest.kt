package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 设置首页只有可用的独立目标；隐私说明和开源许可与致谢归入关于页。 */
class MySettingsPageTest {
    private val my by lazy {
        listOf(File("src/main/java/com/hongguo/android/MyScreen.kt"), File("app/src/main/java/com/hongguo/android/MyScreen.kt"))
            .first { it.exists() }.readText()
    }
    private val home by lazy { my.substring(my.indexOf("internal fun MyScreen("), my.indexOf("private fun GeneralSettingsPage(")) }

    @Test
    fun topLevelHasFourCompactGroupsAndNoLooseSwitches() {
        assertTrue(home.contains("title = \"设置\""))
        val groups = listOf("常规", "播放", "数据", "其它")
        val positions = groups.map { home.indexOf("SettingsGroup(title = \"$it\")") }
        assertTrue("4 组齐全", positions.all { it > 0 })
        assertEquals("分组顺序 常规→播放→数据→其它", positions.sorted(), positions)
        assertFalse("顶层零松散开关", home.contains("SettingSwitch("))
        val blocks = groups.map { g ->
            val start = home.indexOf("SettingsGroup(title = \"$g\")")
            val next = positions.filter { it > start }.minOrNull() ?: home.length
            home.substring(start, next)
        }
        for (item in listOf("外观", "通用", "隐私与安全")) assertTrue("常规组缺 $item", blocks[0].contains("title = \"$item\""))
        for (item in listOf("字幕", "音频", "播放")) assertTrue("播放组缺 $item", blocks[1].contains("title = \"$item\""))
        for (item in listOf("缓存", "下载", "源与订阅", "备份与还原", "年度报告")) assertTrue("数据组缺 $item", blocks[2].contains("title = \"$item\""))
        for (item in listOf("检查更新", "关于")) assertTrue("其它组缺 $item", blocks[3].contains("title = \"$item\""))
    }

    @Test
    fun everyRowOpensARealDestinationOrSubpage() {
        val destinations = mapOf(
            "my_theme" to "model.selectTab(AppTab.THEME_STYLE)",
            "my_general" to "section = SettingsSection.GENERAL",
            "my_privacy_security" to "section = SettingsSection.PRIVACY",
            "my_subtitle" to "section = SettingsSection.SUBTITLE",
            "my_audio" to "section = SettingsSection.AUDIO",
            "my_playback" to "model.selectTab(AppTab.PLAYBACK_SETTINGS)",
            "my_cache" to "model.selectTab(AppTab.STORAGE_SETTINGS)",
            "my_downloads" to "model::openDownloadManager",
            "my_sources" to "model.selectTab(AppTab.SOURCE_MANAGER)",
            "my_backup_sync" to "model.selectTab(AppTab.BACKUP_SYNC)",
            "my_annual_report" to "model.selectTab(AppTab.ANNUAL_REPORT)",
            "my_update" to "updateModel.showUpdateDialog(about = false)",
            "my_about" to "section = SettingsSection.ABOUT",
        )
        val rows = home.split("SettingsEntry(").drop(1).map { it.lineSequence().takeWhile { line -> line.trim() != ")" }.joinToString("\n") }
        assertEquals(destinations.size, rows.size)
        destinations.forEach { (tag, action) ->
            val row = rows.single { it.contains("tag = \"$tag\"") }
            assertTrue("$tag 应打开 $action", row.substringAfter("onClick = ", "").contains(action))
        }
        val about = my.substringAfter("private fun AboutSettingsPage(").substringBefore("private fun HiddenWorksDialog(")
        assertEquals("设置页只保留一个检查更新操作", 1, my.split("showUpdateDialog(").size - 1)
        assertFalse(about.contains("showUpdateDialog(") || about.contains("about_check_update"))
        for (destination in listOf("PRIVACY_POLICY", "OPEN_SOURCE_LICENSES")) {
            val action = "model.selectTab(AppTab.$destination)"
            assertFalse(home.contains(action))
            assertTrue(about.contains(action))
            assertEquals(1, my.split(action).size - 1)
        }
        assertFalse(home.contains("TODO"))
    }

    @Test
    fun statusValuesShowRealState() {
        assertTrue(home.contains("value = themeModeLabel"))
        assertTrue(home.contains("state.themeMode.orDefaultFor(state.themeStyle).label"))
        assertTrue(home.contains("value = playbackSpeedLabel(state.playbackSpeed)"))
        assertTrue(home.contains("CacheStorage.measure(context).totalBytes"))
        assertTrue(home.contains("CacheStorage::formatBytes"))
        assertTrue(home.contains("val sourceCount = (sourceRules.size + vodSites.size).takeIf { it > 0 }"))
        assertTrue(home.contains("value = \"v\${BuildConfig.VERSION_NAME}\""))
    }

    @Test
    fun subpagesCarryAllSwitchesAndThemeDialog() {
        for (token in listOf(
            "settings_general_page", "hide_status_bar", "DiemuHomeSettings(model)",
            "settings_privacy_page", "incognito_mode", "app_lock", "my_hidden_works", "ChaseReminderRow()",
            "settings_subtitle_page", "settings_subtitle_size", "settings_subtitle_outline", "settings_subtitle_background",
            "settings_audio_page", "settings_night_volume", "settings_background_playback",
            "settings_about_page", "about_app_info", "my_privacy_about", "my_licenses_about",
            "ThemePickerDialog", "theme_preview_cards", "theme_preview_\${mode.key}",
            "theme_color_balls", "theme_accent_\${accent.key}", "ThemeAccent.entries", "oled_black",
        )) assertTrue("MyScreen 缺少 $token", my.contains(token))
        // 外观主题弹窗：三张预览卡片 + 8 颗色球（ThemeAccent 8 项）+ OLED 开关。
        assertEquals(8, ThemeAccent.entries.size)
        assertEquals(3, ThemeMode.entries.size)
        assertTrue(my.contains("model.setThemeMode(mode)"))
        val swatches = my.substringAfter("ThemeAccent.entries.chunked(4)", "").substringBefore("oled_black")
        for (token in listOf("state.themeAccent == accent", "contentDescription = accent.label", "this.selected = selected",
            "role = Role.RadioButton", "if (!selected) model.setThemeAccent(accent)", "COUIIcons.Ok")) {
            assertTrue("主题色单选缺少 $token", swatches.contains(token))
        }
    }

    @Test
    fun noFakeOrDeadRowsAndNoRepeatedBento() {
        assertFalse(my.contains("\"my_display\""))
        assertEquals(1, my.split("\"settings_background_playback\"").size - 1)
        assertEquals(1, my.split("themeDialog = true").size - 1)
        assertTrue(my.contains("onChange = onBackgroundPlayback"))
        assertTrue(my.contains("onBackgroundPlayback = model::setBackgroundPlayback"))
        listOf("my_diemu_auth", "my_account_card", "RefinedAccountCard", "my_continue_watching", "my_favorites", "my_history", "my_watch_stats")
            .forEach { assertFalse(it, home.contains(it)) }
        listOf("MyQuickAction", "QuickActionDivider").forEach { assertFalse(it, my.contains(it)) }
    }
}
