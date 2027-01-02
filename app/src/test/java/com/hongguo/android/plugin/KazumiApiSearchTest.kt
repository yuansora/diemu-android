package com.hongguo.android.plugin

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2027-01-01：Kazumi 规则 searchMode = "api"（API 搜索 + XPath 章节混合模式，如囧次元）。
 * 用 MockWebServer 模拟苹果CMS的 /index.php/ajax/suggest 真实 JSON 响应与详情页，验证
 * 搜索请求 → JSON 解析出详情 URL → 拉详情页 → XPath 提取章节全链路。规则与 HTML 均为测试假数据。
 */
class KazumiApiSearchTest {
    private val suggestJson = """
        {"code":1,"msg":"数据列表","page":1,"pagecount":1,"limit":"12","list":[
          {"id":6931,"name":"海贼王","pic":"/upload/vod/1.jpg"},
          {"id":6932,"name":"海贼王女"},
          {"id":"","name":"没有ID的条目"},
          {"id":6933,"name":""}
        ]}
    """.trimIndent()

    private val detailHtml = """
        <html><body>
          <div class="tab-item"><span>线路一</span></div>
          <div class="module-play-list highlight">
            <div class="module-play-list-content">
              <a href="/index.php/vod/play/id/6931/sid/1/nid/1.html">第01集</a>
              <a href="/index.php/vod/play/id/6931/sid/1/nid/2.html">第02集</a>
              <a href="javascript:;">无效</a>
            </div>
          </div>
          <div class="module-play-list">
            <a href="/index.php/vod/play/id/6931/sid/2/nid/1.html">第01集</a>
          </div>
          <div class="module-play-list"></div>
        </body></html>
    """.trimIndent()

    private fun jcyRule(base: String): String {
        val obj = org.json.JSONObject("""
            {
              "api": "9", "type": "anime", "name": "囧次元", "version": "1.1",
              "muliSources": false, "useWebview": false, "useNativePlayer": false,
              "usePost": false, "useLegacyParser": false, "adBlocker": false, "directConnection": true,
              "baseURL": "$base", "userAgent": "", "referer": "",
              "searchMode": "api",
              "searchApiConfig": {
                "request": {
                  "method": "GET",
                  "url": "$base/index.php/ajax/suggest",
                  "headers": {"X-Test": "1"},
                  "query": {"mid": "1", "wd": "@keyword"},
                  "bodyType": "none"
                },
                "listPath": "${'$'}.list[*]",
                "namePath": "${'$'}.name",
                "sourcePath": "${'$'}.id",
                "sourceTemplate": "$base/index.php/vod/detail/id/@source.html"
              },
              "chapterMode": "xpath",
              "chapterRoads": "//div[@class~='module-play-list']",
              "chapterRoadName": "//div[@class~='tab-item']/span",
              "chapterResult": "//a"
            }
        """.trimIndent())
        return obj.toString()
    }

    @Test
    fun parsesApiConfigAndMarksHybridRuleSupported() {
        val rule = KazumiRuleEngine.parseRule(jcyRule("https://www.jcydm1.com"))
        assertEquals("api", rule.searchMode)
        assertEquals("xpath", rule.chapterMode)
        assertTrue(rule.directConnection)
        assertTrue(rule.supported)
        val api = rule.searchApi
        assertNotNull(api)
        assertEquals("GET", api!!.request.method)
        assertEquals("https://www.jcydm1.com/index.php/ajax/suggest", api.request.url)
        assertEquals(listOf("mid" to "1", "wd" to "@keyword"), api.request.query)
        assertEquals("1", api.request.headers["X-Test"])
        assertEquals("$.list[*]", api.listPath)
        assertEquals("$.name", api.namePath)
        assertEquals("$.id", api.sourcePath)
        assertEquals("https://www.jcydm1.com/index.php/vod/detail/id/@source.html", api.sourceTemplate)
        // API 请求自定义头带进 headers()。
        assertEquals("1", KazumiRuleEngine.headers(rule)["X-Test"])
    }

    @Test
    fun oldXpathRulesStayCompatibleAndApiWithoutConfigIsUnsupported() {
        val xpath = KazumiRuleEngine.parseRule(
            """{"name":"x","baseURL":"https://a.invalid/","searchURL":"https://a.invalid/s?wd=@keyword",
               "searchList":"//a","searchName":"//a","searchResult":"//a","chapterRoads":"//div","chapterResult":"//a"}""")
        assertFalse(xpath.directConnection)
        assertEquals(null, xpath.searchApi)
        assertTrue(xpath.supported)
        val brokenApi = KazumiRuleEngine.parseRule("""{"name":"y","baseURL":"https://a.invalid/","searchMode":"api","chapterMode":"xpath"}""")
        assertFalse(brokenApi.supported)
    }

    @Test
    fun buildsApiSearchRequestWithEncodedKeywordAndQuery() {
        val rule = KazumiRuleEngine.parseRule(jcyRule("https://www.jcydm1.com"))
        val req = KazumiRuleEngine.searchRequest(rule, "海贼 王")
        assertEquals("GET", req.method)
        assertEquals(
            "https://www.jcydm1.com/index.php/ajax/suggest?mid=1&wd=%E6%B5%B7%E8%B4%BC%20%E7%8E%8B",
            req.url,
        )
        // POST + json bodyType：参数进 JSON 体，URL 不带查询串。
        val postRule = rule.copy(searchApi = rule.searchApi!!.copy(
            request = rule.searchApi!!.request.copy(method = "POST", bodyType = "json")))
        val post = KazumiRuleEngine.searchRequest(postRule, "海贼王")
        assertEquals("POST", post.method)
        assertEquals("https://www.jcydm1.com/index.php/ajax/suggest", post.url)
        assertEquals("海贼王", org.json.JSONObject(post.jsonBody!!).getString("wd"))
        assertEquals("1", org.json.JSONObject(post.jsonBody!!).getString("mid"))
    }

    @Test
    fun apiSearchFullChainFromSuggestJsonToDetailAndChapters() {
        val server = MockWebServer()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json; charset=utf-8").setBody(suggestJson))
            server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html; charset=utf-8").setBody(detailHtml))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            val rule = KazumiRuleEngine.parseRule(jcyRule(base))
            val client = OkHttpClient()

            // 1) 搜索：GET /index.php/ajax/suggest?mid=1&wd=<关键词>
            val req = KazumiRuleEngine.searchRequest(rule, "海贼王")
            client.newCall(Request.Builder().url(req.url).apply {
                KazumiRuleEngine.headers(rule).forEach { (k, v) -> header(k, v) }
            }.build()).execute().use { resp ->
                assertEquals(200, resp.code)
                val parsed = KazumiRuleEngine.parseSearch(resp.body!!.string(), rule)
                assertFalse(parsed.captcha)
                // 名 / ID 为空的条目跳过。
                assertEquals(listOf("海贼王", "海贼王女"), parsed.items.map { it.name })
                assertEquals(
                    listOf(
                        "$base/index.php/vod/detail/id/6931.html",
                        "$base/index.php/vod/detail/id/6932.html",
                    ),
                    parsed.items.map { it.src },
                )
                // 2) 详情页 URL 由 sourceTemplate 的 @source 替换结果 ID 得到。
                val detailUrl = KazumiRuleEngine.chapterUrl(rule, parsed.items[0].src)
                assertEquals("$base/index.php/vod/detail/id/6931.html", detailUrl)
                val recorded = server.takeRequest()
                assertEquals("/index.php/ajax/suggest?mid=1&wd=%E6%B5%B7%E8%B4%BC%E7%8E%8B", recorded.path)
                assertEquals("1", recorded.getHeader("X-Test"))
                assertTrue(recorded.getHeader("User-Agent")!!.contains("Mozilla"))
            }

            // 3) 拉详情页，XPath（含 @class~= 兼容写法）提取线路与剧集。
            client.newCall(Request.Builder().url("$base/index.php/vod/detail/id/6931.html").build()).execute().use { resp ->
                val roads = KazumiRuleEngine.parseChapters(resp.body!!.string(), rule, "$base/index.php/vod/detail/id/6931.html")
                assertEquals(2, roads.size)
                assertEquals(listOf("第01集", "第02集"), roads[0].episodes.map { it.name })
                assertEquals("$base/index.php/vod/play/id/6931/sid/1/nid/1.html", roads[0].episodes[0].url)
                assertEquals("$base/index.php/vod/play/id/6931/sid/2/nid/1.html", roads[1].episodes[0].url)
            }
            assertEquals(2, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun jsonPathSupportsNestedListsAndMissingFields() {
        val root = org.json.JSONObject("""{"data":{"list":[{"name":"A","id":1},{"name":"B","id":"2"}]},"name":"top"}""")
        val list = KazumiRuleEngine.jsonPathSelect(root, "$.data.list[*]")
        assertEquals(2, list.size)
        assertEquals(listOf("A", "B"), list.map { KazumiRuleEngine.jsonPathSelect(it, "$.name").first() })
        assertEquals(listOf("1", "2"), list.map { KazumiRuleEngine.jsonPathSelect(it, "$.id").first().toString() })
        assertTrue(KazumiRuleEngine.jsonPathSelect(root, "$.data.missing").isEmpty())
        assertTrue(KazumiRuleEngine.jsonPathSelect(root, "$.data.list[5]").isEmpty())
        assertEquals(listOf("top"), KazumiRuleEngine.jsonPathSelect(root, "$.name"))
        assertEquals(listOf("A"), KazumiRuleEngine.jsonPathSelect(root, "$.data.list[0].name"))
    }

    @Test
    fun apiSearchReturnsEmptyOnNonJsonAndHandlesNameVariants() {
        val rule = KazumiRuleEngine.parseRule(jcyRule("https://www.jcydm1.com"))
        val html = "<html><body>403 Forbidden</body></html>"
        val err = runCatching { KazumiRuleEngine.parseSearch(html, rule) }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
        // 苹果CMS 常见包裹：id 是字符串 / 数字都能转成 @source。
        val json = """{"code":1,"list":[{"id":"abc-1","name":"作品甲"}]}"""
        val parsed = KazumiRuleEngine.parseSearch(json, rule)
        assertEquals(1, parsed.items.size)
        assertEquals("https://www.jcydm1.com/index.php/vod/detail/id/abc-1.html", parsed.items[0].src)
    }
}
