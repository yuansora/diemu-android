package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * sync17-d7：Kazumi 规则解析与 XPath 提取。规则与 HTML 全是为测试编写的假数据（example.invalid），
 * 不对应任何真实站点。
 */
class KazumiRuleEngineTest {
    private val ruleJson = """
        {"api":"10","type":"anime","name":"fixture","version":"1.2","muliSources":true,"useWebview":true,
         "useNativePlayer":true,"usePost":false,"useLegacyParser":false,"adBlocker":false,"userAgent":"",
         "baseURL":"https://anime.example.invalid/","searchURL":"https://anime.example.invalid/search/@keyword/",
         "searchList":"//div[@class='result-item']","searchName":"//h3","searchResult":"//a",
         "chapterRoads":"//div[@class='episode-grid']","chapterResult":"//a","referer":"https://anime.example.invalid/",
         "searchMode":"xpath","chapterMode":"xpath",
         "antiCrawlerConfig":{"enabled":true,"captchaType":1,"captchaImage":"","captchaInput":"","captchaButton":"",
           "captchaDetectType":1,"captchaDetectValue":"//form[@id='verify']","captchaScript":""}}
    """.trimIndent()

    private val searchHtml = """
        <html><head><title>Search</title></head><body>
          <h3>页面标题不该被当成结果名</h3>
          <div class="result-item"><a href="/detail/101.html"><img src="x.jpg"></a><h3> 假想动画 第一季 </h3></div>
          <div class="result-item"><h3>假想动画 剧场版</h3><a href="https://anime.example.invalid/detail/102.html">进入</a></div>
          <div class="result-item"><h3>没有链接的条目</h3></div>
          <div class="other"><h3>不是结果</h3><a href="/nope">x</a></div>
        </body></html>
    """.trimIndent()

    private val detailHtml = """
        <html><body>
          <div class="episode-grid"><a href="/play/101-1-1.html"> 第 01 集 </a><a href="play/101-1-2.html">第02集</a><a>无地址</a></div>
          <div class="episode-grid"></div>
          <div class="episode-grid"><a href="//anime.example.invalid/play/101-2-1.html?"></a></div>
        </body></html>
    """.trimIndent()

    @Test
    fun parsesRuleFields() {
        val rule = KazumiRuleEngine.parseRule(ruleJson)
        assertEquals("fixture", rule.name)
        assertEquals("1.2", rule.version)
        assertEquals("https://anime.example.invalid/", rule.baseUrl)
        assertTrue(rule.supported)
        assertTrue(rule.antiCrawler.enabled)
        assertEquals("//form[@id='verify']", rule.antiCrawler.captchaDetectValue)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsRuleWithoutName() {
        KazumiRuleEngine.parseRule("""{"searchURL":"https://a.example.invalid/@keyword"}""")
    }

    @Test
    fun buildsGetAndPostSearchRequests() {
        val rule = KazumiRuleEngine.parseRule(ruleJson)
        val get = KazumiRuleEngine.searchRequest(rule, "假想 动画")
        assertEquals("GET", get.method)
        assertEquals("https://anime.example.invalid/search/%E5%81%87%E6%83%B3+%E5%8A%A8%E7%94%BB/", get.url)
        val post = KazumiRuleEngine.searchRequest(
            rule.copy(usePost = true, searchUrl = "https://anime.example.invalid/s.php?wd=@keyword&page=1"), "a b")
        assertEquals("POST", post.method)
        assertEquals("https://anime.example.invalid/s.php", post.url)
        assertEquals(listOf("wd" to "a b", "page" to "1"), post.form)
    }

    @Test
    fun extractsSearchResultsRelativeToEachNode() {
        val rule = KazumiRuleEngine.parseRule(ruleJson)
        val parse = KazumiRuleEngine.parseSearch(searchHtml, rule)
        assertFalse(parse.captcha)
        assertEquals(listOf("假想动画 第一季", "假想动画 剧场版"), parse.items.map { it.name })
        assertEquals(listOf("/detail/101.html", "https://anime.example.invalid/detail/102.html"), parse.items.map { it.src })
        assertEquals("https://anime.example.invalid/detail/101.html", KazumiRuleEngine.chapterUrl(rule, parse.items[0].src))
    }

    @Test
    fun detectsCaptchaPage() {
        val rule = KazumiRuleEngine.parseRule(ruleJson)
        val captchaHtml = "<html><body><form id='verify'><input name='code'></form></body></html>"
        assertTrue(KazumiRuleEngine.parseSearch(captchaHtml, rule).captcha)
        val textRule = rule.copy(antiCrawler = rule.antiCrawler.copy(captchaDetectType = 2, captchaDetectValue = "请输入验证码"))
        assertTrue(KazumiRuleEngine.detectsCaptcha("<p>请输入验证码</p>", textRule.antiCrawler))
        val off = rule.copy(antiCrawler = rule.antiCrawler.copy(enabled = false))
        assertFalse(KazumiRuleEngine.parseSearch(captchaHtml, off).captcha)
    }

    @Test
    fun extractsRoadsAndEpisodes() {
        val rule = KazumiRuleEngine.parseRule(ruleJson)
        val roads = KazumiRuleEngine.parseChapters(detailHtml, rule)
        // 空线路被跳过，线路名按有效线路编号。
        assertEquals(listOf("播放线路1", "播放线路2"), roads.map { it.name })
        assertEquals(listOf("第01集", "第02集"), roads[0].episodes.map { it.name })
        assertEquals(listOf("https://anime.example.invalid/play/101-1-1.html", "https://anime.example.invalid/play/101-1-2.html"),
            roads[0].episodes.map { it.url })
        // 空文本的集名用「第N集」；空查询串去掉。
        assertEquals("第1集", roads[1].episodes[0].name)
        assertEquals("https://anime.example.invalid/play/101-2-1.html", roads[1].episodes[0].url)
    }

    @Test
    fun normalizesUrlsLikeKazumi() {
        val base = "https://anime.example.invalid/"
        assertEquals("https://anime.example.invalid/a/b.html", KazumiRuleEngine.normalizeUrl(base, "a/b.html"))
        // 同主机的 http 链接换成 baseURL 的 https。
        assertEquals("https://anime.example.invalid/x.html", KazumiRuleEngine.normalizeUrl(base, "http://anime.example.invalid/x.html"))
        // 其它主机保持原样。
        assertEquals("http://cdn.example.invalid/x.html", KazumiRuleEngine.normalizeUrl(base, "http://cdn.example.invalid/x.html"))
        assertEquals("", KazumiRuleEngine.normalizeUrl(base, "   "))
    }

    @Test
    fun parsesRepoIndexAndRuleUrls() {
        val index = """[{"name":"fixture","version":"1.2","useNativePlayer":true,"author":"tester","lastUpdate":1766000000000},
            {"name":"","version":"9"},{"name":"另一个 规则","version":2}]"""
        val entries = KazumiRuleEngine.parseIndex(index)
        assertEquals(listOf("fixture", "另一个 规则"), entries.map { it.name })
        assertEquals("2", entries[1].version)
        assertEquals("tester", entries[0].author)
        assertEquals("https://repo.example.invalid/rules/fixture.json",
            KazumiRuleEngine.ruleUrlInRepo("https://repo.example.invalid/rules/index.json", "fixture"))
        assertEquals("https://repo.example.invalid/rules/%E5%8F%A6%E4%B8%80%E4%B8%AA%20%E8%A7%84%E5%88%99.json",
            KazumiRuleEngine.ruleUrlInRepo("https://repo.example.invalid/rules/index.json?x=1", "另一个 规则"))
    }
}
