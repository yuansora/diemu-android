package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第 2 波：苹果CMS ac=list 动态分类 + Kazumi 规则源频道 / 分类自动识别（无则优雅退回搜索）。 */
class Wave2CategoriesTest {
    @Test fun appleCmsAcListParsesDynamicClasses() {
        val json = """
            {"code":1,"msg":"数据列表","page":1,"class":[
              {"type_id":1,"type_pid":0,"type_name":"电影"},
              {"type_id":2,"type_pid":0,"type_name":"连续剧"},
              {"type_id":3,"type_pid":0,"type_name":"综艺"},
              {"type_id":4,"type_pid":0,"type_name":"动漫"},
              {"type_id":"","type_name":"坏项"},
              {"type_id":5,"type_name":""}
            ]}
        """.trimIndent()
        val classes = VodParser.parseClasses(json)
        assertEquals(listOf("电影", "连续剧", "综艺", "动漫"), classes.map { it.name })
        assertEquals(listOf("1", "2", "3", "4"), classes.map { it.id })
        assertEquals("https://a.invalid/api.php/provide/vod/?ac=detail&t=4&pg=2", VodParser.categoryUrl("https://a.invalid/api.php/provide/vod/", "4", 2))
    }

    @Test fun appleCmsMalformedClassesReturnsEmptyNotCrash() {
        assertTrue(runCatching { VodParser.parseClasses("not json") }.getOrNull().orEmpty().isEmpty())
        assertTrue(VodParser.parseClasses("{\"code\":1}").isEmpty())
    }

    @Test fun kazumiRuleChannelsReadFromOptionalFields() {
        val json = """{"name":"测试规则","channels":["电影","剧集",{"name":"动漫"}],"categories":"综艺,电影"}"""
        assertEquals(listOf("电影", "剧集", "动漫", "综艺"), KazumiCategories.parseRuleChannels(json))
        assertTrue(KazumiCategories.parseRuleChannels("{\"name\":\"无分类\"}").isEmpty())
    }

    @Test fun kazumiHtmlNavChannelDetectionAndFallback() {
        val html = """
            <html><body>
              <nav>
                <a href="/movie">电影</a>
                <a href="/tv">电视剧</a>
                <a href="/anime">番剧</a>
                <a href="javascript:void(0)">动漫</a>
                <a href="/about">关于我们</a>
              </nav>
            </body></html>
        """.trimIndent()
        val detected = KazumiCategories.detectFromHtml(html, "https://example.invalid/")
        assertEquals(listOf("电影", "电视剧", "番剧"), detected)
        // 没有频道词 / 空页面 → 空列表（页面退回搜索，不崩不空转）。
        assertTrue(KazumiCategories.detectFromHtml("<html><body><a href=\"/x\">首页</a></body></html>").isEmpty())
        assertTrue(KazumiCategories.detectFromHtml("").isEmpty())
        assertEquals(listOf("电影", "番剧"), KazumiCategories.combine(listOf("电影"), listOf("番剧", "电影")))
    }

    @Test fun animeAndVodScreensShowChannelFilterBarOnlyWhenAvailable() {
        fun src(path: String): String =
            listOf(java.io.File("src/main/java/com/hongguo/android/$path"), java.io.File("app/src/main/java/com/hongguo/android/$path"))
                .first { it.exists() }.readText()
        val anime = src("plugin/AnimeScreens.kt")
        assertTrue("动漫页拉取频道探测", anime.contains("repo.probeAnimeChannels()"))
        assertTrue("有频道才展示筛选条", anime.contains("if (channels.isNotEmpty()) item(key = \"channels\")"))
        assertTrue("点频道触发搜索", anime.contains("repo.searchAnime(channel, scopeRule)"))
        val vod = src("plugin/VodScreens.kt")
        assertTrue("影视分类页动态分类标签", vod.contains("vod_category_tabs") && vod.contains("home.categories.forEach"))
        val repo = src("plugin/PluginRepository.kt")
        assertTrue(repo.contains("probeAnimeChannels") && repo.contains("KazumiCategories.detectFromHtml"))
    }
}
