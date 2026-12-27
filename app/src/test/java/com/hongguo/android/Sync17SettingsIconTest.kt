package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** sync17（用户 18:42）：设置入口图标 = COUI 示例 DemoEntranceIcon 写法，全用主题色，统一线性 COUIIcons。 */
class Sync17SettingsIconTest {
    private val my = listOf(File("src/main/java/com/hongguo/android/MyScreen.kt"), File("app/src/main/java/com/hongguo/android/MyScreen.kt"))
        .first { it.exists() }.readText()

    private val glyph = my.substring(my.indexOf("private fun SettingsGlyph"), my.indexOf("internal fun ThemeStyleScreen"))

    @Test
    fun glyphIsDemoEntranceIcon() {
        assertTrue(glyph.contains(".size(36.dp)"))
        assertTrue(glyph.contains(".background(COUITheme.colorScheme.primary, CircleShape)"))
        assertTrue(glyph.contains("tint = COUITheme.colorScheme.onPrimary"))
        assertTrue(glyph.contains("modifier = Modifier.size(20.dp)"))
        // 全用主题色：没有每行自配颜色的参数。
        assertTrue(glyph.contains("private fun SettingsGlyph(icon: ImageVector)"))
    }

    @Test
    fun entryIconsAreTheUnifiedOutlineSet() {
        val icons = Regex("icon = COUIIcons\\.(\\w+),").findAll(my.substring(my.indexOf("title = \"观看统计\""))).map { it.groupValues[1] }.toList()
        // d14：我的页「关于软件」下面新增「软件更新」入口（COUIIcons.Update）。
        // sync17-d7：设置首页新增「源管理」（COUIIcons.Layers，同一套线性图标）。
        assertEquals(listOf("Stopwatch", "Download", "Settings", "Info", "Update", "UploadCloud", "Theme", "Tune", "Layers", "Download", "Folder"), icons)
        // 实心的 Contacts / Play 和偏重的 Months 已换掉。
        listOf("Contacts", "Play", "Months").forEach { assertFalse(icons.contains(it)) }
        // 只有入口行用圆底。
        assertEquals(1, Regex("startAction = \\{ SettingsGlyph\\(icon\\) \\}").findAll(my).count())
    }
}
