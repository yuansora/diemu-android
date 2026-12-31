package com.hongguo.android.shots

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.hongguo.android.AppThemeStyle
import com.hongguo.android.HongguoTheme
import com.hongguo.android.PageCard
import com.hongguo.android.PageSlot
import com.hongguo.android.PageView
import com.hongguo.android.ViewChoiceItem
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * d21：「选择视图」每种视图的截图（360dp 宽、xhdpi = 720px，与卡皮巴拉 720px 录屏帧同尺寸），
 * 用卡皮巴拉同样的三部作品与它录屏里裁下的海报，输出到 ~/workspace/repos/beta9-compare/ours/，再和参考帧并排对照。
 * 只在设了 -Dshots.out 时运行（平时单测跳过）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h1400dp-night-xhdpi", application = android.app.Application::class)
class PageViewShots {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val assets = System.getProperty("shots.assets").orEmpty()
    private fun f(name: String) = File(assets, name).toURI().toString()

    private val cards by lazy {
        listOf(
            PageCard("oak", "The End of Oak Street", "2026", 6.7, poster = f("oak_tall.png"), backdrop = f("oak_wide.png"),
                summary = "After a cosmic event tears Oak Street from suburbia, the Platt family must stick together to survive.", progress = 0f, onClick = {}),
            PageCard("moana", "Moana", "2026", 7.3, poster = f("moana_tall.png"), backdrop = f("moana_wide.png"),
                summary = "Teenage Moana answers the Ocean's call and voyages beyond her island with an unlikely crew.", progress = 0f, onClick = {}),
            PageCard("spider", "Spider-Man: Brand New Day", "2026", 7.1, poster = f("spider_tall.png"), backdrop = f("oak_wide.png"),
                summary = "Peter Parker faces a brand new day.", progress = 0f, onClick = {}),
        )
    }

    @Test
    fun shots() {
        val out = System.getProperty("shots.out").orEmpty()
        assumeTrue(out.isNotEmpty())
        val slot = PageSlot("hot", "全网热播发现", "推荐", cards, kind = "剧集")
        var view by mutableStateOf(PageView.LANDSCAPE)
        var mode by mutableStateOf("choice")
        rule.setContent {
            HongguoTheme(AppThemeStyle.WARM, dark = true, applyToWindow = false) {
                Box(Modifier.width(360.dp).background(Color(0xFF222220)).padding(vertical = 12.dp)) {
                    when (mode) {
                        "choice" -> Box(Modifier.fillMaxWidth()) { ViewChoiceItem(slot, view, selected = false) {} }
                        "editor" -> Box(Modifier.fillMaxWidth()) {
                            com.hongguo.android.EditorComponentCard(slot, com.hongguo.android.PageComponent("hot", "hot", view), onView = {}, onMenu = {}, handle = Modifier)
                        }
                        else -> androidx.compose.foundation.layout.Row(Modifier.padding(start = 14.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                            com.hongguo.android.plugin.RecGenreCard("剧情", "59 部", f("oak_wide.png")) {}
                            com.hongguo.android.plugin.RecGenreCard("动画", "34 部", f("moana_wide.png")) {}
                        }
                    }
                }
            }
        }
        File(out).mkdirs()
        // 先把每种视图过一遍让图片解码进缓存，第二遍才截图（第一遍常拍到灰占位）。
        for (v in PageView.entries.filter { it != PageView.DEFAULT }) { view = v; repeat(8) { rule.waitForIdle(); Thread.sleep(150); rule.mainClock.advanceTimeBy(300) } }
        mode = "editor"
        for (v in listOf(PageView.PLAYLIST, PageView.POSTER_STACK, PageView.LANDSCAPE)) { view = v; repeat(8) { rule.waitForIdle(); Thread.sleep(150); rule.mainClock.advanceTimeBy(300) } }
        mode = "choice"
        val jobs = PageView.entries.filter { it != PageView.DEFAULT }.map { "choice" to it } +
            listOf("editor" to PageView.PLAYLIST, "editor" to PageView.POSTER_STACK, "editor" to PageView.LANDSCAPE, "genre" to PageView.LANDSCAPE)
        for ((m, v) in jobs) {
            mode = m; view = v
            repeat(20) { rule.waitForIdle(); Thread.sleep(150); rule.mainClock.advanceTimeBy(300) }
            val root = rule.activity.window.decorView
            val h = rule.onRoot().fetchSemanticsNode().size.height.coerceAtLeast(1)
            val full = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            val shot = Class.forName("org.robolectric.shadows.HardwareRenderingScreenshot")
                .getDeclaredMethod("takeScreenshot", android.view.View::class.java, Bitmap::class.java).apply { isAccessible = true }
            val err = runCatching { rule.runOnUiThread { shot.invoke(null, root, full) } }.exceptionOrNull()
            val bmp = if (err == null) Bitmap.createBitmap(full, 0, 0, full.width, h.coerceAtMost(full.height)) else full
            if (err != null) { println("SHOT-FAIL ${v.key}: ${err.message}"); err.printStackTrace(); continue }
            File(out, if (m == "choice") "${v.key}.png" else if (m == "genre") "genre.png" else "editor_${v.key}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
