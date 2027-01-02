package com.hongguo.android

import com.hongguo.android.plugin.TmdbProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 第 4.1 刀真机修复回归：自定义非触摸胶囊 / Logo 不重影 / 深底可读 / 隐私边距 / 统计与年度报告。 */
class Wave41FixTest {
    private fun src(rel: String): String =
        listOf(File("src/main/java/com/hongguo/android/$rel"), File("app/src/main/java/com/hongguo/android/$rel"))
            .firstOrNull { it.exists() }?.readText() ?: error("missing $rel")

    private fun script(): File =
        listOf(File("scripts/self_audit.py"), File("../scripts/self_audit.py")).firstOrNull { it.exists() }
            ?: error("missing scripts/self_audit.py")

    @Test fun capsuleIsNonTouchablePopupWindowAboveSafeArea() {
        val cap = src("AppNotice.kt")
        assertTrue(cap.contains("PopupWindow(panel"))
        assertTrue("不可触摸", cap.contains("isTouchable = false"))
        assertTrue("不可聚焦", cap.contains("isFocusable = false"))
        assertTrue("窗口参数强制 NOT_TOUCHABLE", cap.contains("FLAG_NOT_TOUCHABLE") && cap.contains("FLAG_NOT_FOCUSABLE"))
        assertTrue("紧凑胶囊", cap.contains("ViewGroup.LayoutParams.WRAP_CONTENT") && cap.contains("GradientDrawable"))
        assertTrue("白字", cap.contains("AndroidColor.WHITE"))
        assertTrue("淡入淡出", cap.contains("alpha(1f)") && cap.contains("alpha(0f)"))
        // 底部安全区（导航栏）上方 96dp
        assertEquals(196, AppNoticeCapsule.capsuleBottomOffsetPx(navBarBottomPx = 100, density = 1f))
        assertEquals(292, AppNoticeCapsule.capsuleBottomOffsetPx(navBarBottomPx = 100, density = 2f))
    }

    @Test fun noNativeToastAnywhereInMainSources() {
        val mainRoot = listOf(File("src/main/java"), File("app/src/main/java")).firstOrNull { it.exists() } ?: error("no main src")
        val offenders = mainRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().contains("Toast.makeText") || it.readText().contains("android.widget.Toast") }
            .map { it.name }.toList()
        assertTrue("仍有原生 Toast：$offenders", offenders.isEmpty())
        val main = src("MainActivity.kt")
        assertTrue(main.contains("AppNoticeCapsule(this)"))
        assertTrue(main.contains("noticeCapsule.show(this@MainActivity, msg"))
        assertTrue(main.contains("noticeCapsule.dismiss()"))
        assertFalse(main.contains("app_snackbar"))
    }

    @Test fun tmdbLogoPrefersChinesePngAndSkipsSvg() {
        val json = """
            {"images":{"logos":[
              {"file_path":"/en.png","iso_639_1":"en","width":800},
              {"file_path":"/svg.svg","iso_639_1":"zh","width":2000},
              {"file_path":"/ja.png","iso_639_1":"ja","width":1200},
              {"file_path":"/zh.png","iso_639_1":"zh","width":500}
            ]}}
        """.trimIndent()
        val url = TmdbProvider.parseLogo(org.json.JSONObject(json))
        assertTrue(url.endsWith("/zh.png"))
        assertTrue(url.contains("/w500/"))

        val jaOnly = org.json.JSONObject("""{"images":{"logos":[{"file_path":"/ja.png","iso_639_1":"ja","width":1200}]}}""")
        assertTrue(TmdbProvider.parseLogo(jaOnly).endsWith("/ja.png"))
        assertEquals("", TmdbProvider.parseLogo(org.json.JSONObject("{}")))
        assertEquals("", TmdbProvider.parseLogo(org.json.JSONObject("""{"images":{"logos":[{"file_path":"/x.svg","iso_639_1":"zh"}]}}""")))
    }

    @Test fun tmdbDetailCarriesLogoAndFetchesImages() {
        val detailJson = """
            {"id":123,"name":"某剧","overview":"简介","backdrop_path":"/b.jpg","number_of_seasons":1,
             "images":{"logos":[{"file_path":"/logo.png","iso_639_1":"zh","width":900}]}}
        """.trimIndent()
        val d = TmdbProvider.parseDetail(detailJson, "tv")
        assertTrue("RecDetail 带 logo", d.logo.endsWith("/logo.png"))
        val open = src("plugin/RecommendOpen.kt")
        assertTrue(open.contains("append_to_response=credits,alternative_titles,external_ids,images"))
        assertTrue(open.contains("include_image_language=zh,ja,en,null"))
    }

    @Test fun cinemaTitleShowsLogoOrTextNeverBoth() {
        val comp = src("CinemaComponents.kt")
        assertTrue(comp.contains("logoUrl: String? = null"))
        assertTrue(comp.contains("cinema_title_logo"))
        assertTrue(comp.contains("if (logoFailed) CinemaTitleText(title, colors)"))
        assertTrue(comp.contains("} else {\n            CinemaTitleText(title, colors)"))
        assertTrue(src("plugin/VodScreens.kt").contains("CinemaTitleBlock(title, meta, secondary, statusTag, logoUrl = logoUrl)"))
        assertTrue(src("plugin/RecommendScreens.kt").contains("logoUrl = detail?.logo.orEmpty()"))
    }

    @Test fun darkSurfaceReadabilityAndCleanup() {
        val comp = src("CinemaComponents.kt")
        assertTrue(comp.contains("WhitePillDisabledBg = Color(0x40FFFFFF)"))
        assertTrue(comp.contains("WhitePillDisabledText = Color(0xFFF2F5F9)"))
        assertTrue(comp.contains("disabledContentColor = WhitePillDisabledText"))
        val dui = src("plugin/DetailCapyUi.kt")
        // 第 5 波：深色弹窗改用详情页成对明暗（LocalDetailTone），不再硬编码深色 DialogInk。
        assertTrue(dui.contains("LocalDetailTone") && dui.contains("DetailEmptyResourceNotice"))
        assertTrue(src("plugin/VodScreens.kt").contains("COUITheme(colors = tone.colors)"))
        assertTrue(src("plugin/RecommendScreens.kt").contains("DetailEmptyResourceNotice(keyword)"))

        val policy = src("PolicyPages.kt")
        assertTrue(policy.contains("internal val PolicyLinePadding = 20.dp"))
        assertFalse(policy.contains("horizontal = 16.dp"))
        assertFalse("统计页去掉开始记录于小字", src("WatchTab.kt").contains("开始记录于"))
        val report = src("AnnualReportScreen.kt")
        val idx = report.indexOf("annual_report_month_")
        val seg = report.substring((idx - 220).coerceAtLeast(0), idx + 60)
        assertTrue(seg.contains("labelSecondary") && !seg.contains("labelTertiary"))
    }

    @Test fun selfAuditStillCoversNewWave41Rules() {
        val script = script().readText()
        assertTrue(script.contains("def check_custom_capsule_notice"))
        assertTrue(script.contains("def check_logo_no_ghost"))
        assertTrue(script.contains("def check_readable_contrast"))
        assertTrue(script.contains("def check_policy_and_stats_cleanup"))
    }
}
