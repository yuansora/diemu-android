package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 设置的入口图标由 COUI ArrowPreference 定位；深浅色跟随主题。 */
class Sync17SettingsIconTest {
    private val my = listOf(File("src/main/java/com/hongguo/android/MyScreen.kt"), File("app/src/main/java/com/hongguo/android/MyScreen.kt"))
        .first { it.exists() }.readText()

    private val page = my.substring(my.indexOf("internal fun MyScreen("), my.indexOf("private fun GeneralSettingsPage("))
    private val entry = my.substringAfter("private fun SettingsEntry(").substringBefore("private fun ThemePickerDialog(")

    @Test
    fun preferencesOwnIconPlacementAndTouchFeedback() {
        for (token in listOf("ArrowPreference(", "startAction = { Icon(icon,", "tint = COUITheme.colorScheme.primary",
            "Modifier.size(24.dp)", "onClick = onClick", "SettingsValueText(value)")) assertTrue(token, entry.contains(token))
        for (token in listOf(".background(", "CircleShape", "Box(", "Color(0x", ".clickable(", ".couiClickable(")) {
            assertFalse("不应在原生偏好行上叠第二层 $token", entry.contains(token))
        }
        assertFalse(my.contains("SettingsGlyph("))
        assertFalse(my.contains("MySettingsEntry("))
    }

    @Test
    fun groupedRowsUseCouiCardCornersAndSwitchFeedback() {
        val group = my.substringAfter("internal fun SettingsGroup(").substringBefore("internal fun SettingsValueText(")
        for (token in listOf("PreferenceCategory(", "Card(", "CardListGroup(")) assertTrue(token, group.contains(token))
        for (token in listOf(".clip(", "Divider(", ".background(", "RoundedCornerShape(")) assertFalse(token, group.contains(token))
        val switches = my.substringAfter("internal fun SettingSwitch(").substringBefore("internal fun AccountAvatarImage(")
        assertTrue(switches.contains("SwitchPreference("))
        assertTrue(switches.contains("onCheckedChange = onChange"))
        assertFalse(switches.contains("AppHaptic.Toggle"))
    }

    @Test
    fun entryIconsAreTheUnifiedOutlineSet() {
        val icons = Regex("icon = COUIIcons\\.(\\w+),").findAll(page).map { it.groupValues[1] }.toList()
        assertEquals(listOf("Theme", "Tune", "Lock", "Notes", "VolumeUp", "Play", "Folder", "Download", "Layers",
            "UploadCloud", "Months", "Update", "Info"), icons)
        assertEquals("设置页不能撞图标", icons.size, icons.toSet().size)
    }

    @Test
    fun oldDuplicateBlocksAreGoneFromMyPage() {
        // 黄圈里重复的区块全部从「我的」页移除（页面与底层数据本身保留）。
        listOf("my_continue_watching", "my_favorites", "my_history", "my_watch_stats",
            "MyBentoSection", "ContinueWatchingCard", "BentoStatTile", "MyMainMenuCard",
            "title = \"观看统计\"", "title = \"我的收藏\"", "title = \"观看历史\"", "title = \"继续观看\"")
            .forEach { assertFalse(it, page.contains(it)) }
    }
}
