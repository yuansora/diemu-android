package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** d8：影视（苹果CMS JSON / TVBox）解析、Bangumi 元数据解析、每日放送排序。全部只用测试里写死的假数据，不含任何真实站点。 */
class D8VodBangumiTest {
    private val api = "https://cms.example.invalid/api.php/provide/vod/"

    @Test fun urlsFollowMacCmsConventions() {
        assertEquals("$api?ac=list", VodParser.listUrl(api))
        assertEquals("$api?ac=detail&t=6&pg=2", VodParser.categoryUrl(api, "6", 2))
        assertEquals("$api?ac=detail&pg=1", VodParser.categoryUrl(api, "", 1))
        assertEquals("$api?ac=detail&wd=%E5%B1%B1%E6%B5%B7&pg=1", VodParser.searchUrl(api, "山海"))
        assertEquals("https://x.invalid/a?x=1&ac=detail&ids=9", VodParser.detailUrl("https://x.invalid/a?x=1", "9"))
    }

    @Test fun parsesClassesAndPage() {
        val classes = VodParser.parseClasses("""{"class":[{"type_id":1,"type_name":"电影"},{"type_id":"2","type_name":"剧集"},{"type_id":"","type_name":"空"}]}""")
        assertEquals(listOf(VodCategory("1", "电影"), VodCategory("2", "剧集")), classes)
        val page = VodParser.parsePage("""{"page":"2","pagecount":5,"list":[
            {"vod_id":11,"vod_name":"甲","vod_pic":"//img.invalid/a.jpg","vod_year":"0","vod_remarks":"HD","vod_content":"<p>第一段</p><p>第二&nbsp;段</p>",
             "vod_play_from":"web$$${'$'}m3u8","vod_play_url":"第1集${'$'}https://p.invalid/1.html#第2集${'$'}https://p.invalid/2.html$$${'$'}第1集${'$'}https://v.invalid/1.m3u8#第2集${'$'}https://v.invalid/2.m3u8"},
            {"vod_id":"","vod_name":"无id"}]}""", "s1")
        assertEquals(2, page.page)
        assertEquals(5, page.pageCount)
        assertEquals(1, page.items.size)
        val item = page.items.first()
        assertEquals("vod:s1:11", item.key)
        assertEquals("https://img.invalid/a.jpg", item.pic)
        assertEquals("", item.year)
        assertEquals("第一段\n第二 段", item.content)
        // 直链线路排在网页线路前面。
        assertEquals(listOf("m3u8", "web"), item.roads.map { it.name })
        assertEquals("https://v.invalid/2.m3u8", item.roads[0].episodes[1].url)
    }

    @Test fun rejectsXmlApis() {
        val error = runCatching { VodParser.parsePage("<?xml version=\"1.0\"?><rss/>", "s") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test fun mediaUrlDetection() {
        assertTrue(VodParser.looksLikeMediaUrl("https://a.invalid/x/index.m3u8?t=1"))
        assertTrue(VodParser.looksLikeMediaUrl("http://a.invalid/v.mp4"))
        assertTrue(VodParser.looksLikeMediaUrl("//cdn.invalid/x/index.m3u8"))
        assertFalse(VodParser.looksLikeMediaUrl("https://a.invalid/play/1.html"))
        // 协议相对的分集地址要补上 https 并识别为直链，不能错当成网页线路。
        val roads = VodParser.parseRoads("web$$${'$'}m3u8", "第1集${'$'}https://a.invalid/share/abc.html#第2集${'$'}https://a.invalid/share/def.html" +
            "$$${'$'}" + "第1集${'$'}//cdn.invalid/x/index.m3u8")
        assertEquals(listOf("m3u8", "web"), roads.map { it.name })
        assertEquals("https://cdn.invalid/x/index.m3u8", roads[0].episodes[0].url)
    }

    @Test fun tvBoxImportsOnlyType1HttpSites() {
        val text = """
            // 注释行
            {"sites":[
              {"key":"a","name":"站A","type":1,"api":"https://a.invalid/api.php/provide/vod/"},
              {"key":"b","name":"爬虫","type":3,"api":"csp_Xxx"},
              {"key":"c","name":"XML","type":0,"api":"https://c.invalid/xml"},
              {"key":"d","name":"重复","type":1,"api":"https://a.invalid/api.php/provide/vod/"}
            ]}
        """.trimIndent()
        assertTrue(VodParser.isTvBoxConfig(text.lines().drop(1).joinToString("\n")))
        val result = VodParser.parseTvBox(text, "https://cfg.invalid/x.json", { "id_" + it.length }, 7L)
        assertEquals(1, result.sites.size)
        assertEquals("站A", result.sites[0].name)
        assertEquals("https://cfg.invalid/x.json", result.sites[0].origin)
        assertEquals(2, result.skipped)
        val multi = runCatching { VodParser.parseTvBox("""{"urls":[]}""", "", { it }, 0L) }.exceptionOrNull()
        assertTrue(multi?.message.orEmpty().contains("多仓"))
    }

    @Test fun sniffRuleCarriesNoSiteData() {
        val rule = vodSniffRule("https://a.invalid/api")
        assertEquals("", rule.searchUrl)
        assertEquals("", rule.userAgent)
        assertTrue(rule.useWebview)
    }

    @Test fun parsesBangumiSubjectsAndCalendar() {
        val calendar = BangumiParser.parseCalendar("""[
            {"weekday":{"id":1,"cn":"星期一"},"items":[
              {"id":10,"name":"A","name_cn":"甲","images":{"large":"http://lain.bgm.tv/a.jpg"},"rating":{"score":7.1},"air_date":"2026-10-01"},
              {"id":11,"name":"B","name_cn":"","images":null,"rating":{"score":8.2}}]},
            {"weekday":{"id":2,"cn":"星期二"},"items":[]}]""")
        assertEquals(2, calendar.size)
        assertEquals("星期一", calendar[0].label)
        // 按评分高到低。
        assertEquals(listOf("B", "甲"), calendar[0].items.map { it.title })
        assertEquals("https://lain.bgm.tv/a.jpg", calendar[0].items[1].cover)
        val subject = BangumiParser.parseSearch("""{"data":[{"id":5,"name":"X","name_cn":"某番","summary":"简介","images":{"common":"https://i.invalid/c.jpg"},"rating":{"score":6.5},"date":"2025-01-02"}]}""")
        assertEquals("某番", subject?.title)
        assertEquals(6.5, subject!!.score, 1e-9)
        assertEquals("2025-01-02", subject.airDate)
        assertEquals(null, BangumiParser.parseSearch("""{"data":[]}"""))
    }

    @Test fun calendarStartsFromToday() {
        val cal = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 27) } // 2026-12-27 周日
        assertEquals(7, bangumiToday(cal))
        cal.set(2026, Calendar.DECEMBER, 28) // 周一
        assertEquals(1, bangumiToday(cal))
        val days = (1..7).map { BangumiDay(it, "d$it", emptyList()) }
        assertEquals(listOf(3, 4, 5, 6, 7, 1, 2), bangumiDaysFromToday(days, 3).map { it.weekday })
    }

    @Test fun vodModeIsParsedByNameAndDoesNotShowDrama() {
        assertEquals(ContentMode.VOD, ContentMode.parse("VOD"))
        assertEquals(ContentMode.DRAMA, ContentMode.parse("nope"))
        assertFalse(ContentMode.VOD.showsDrama)
    }
}
