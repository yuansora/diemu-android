package com.hongguo.android.plugin

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

/**
 * d16（用户 17:01：导入 TVBox 配置报「规则缺少 name」）：导入前先按结构判别格式。
 * 全部是结构化的假数据，地址一律 example.invalid，不放任何真实源。
 */
class D16SourceImportTest {
    /** 与用户样本同结构：spider/wallpaper/logo/sites/parses/lives/rules/ads/doh/headers，type 3 csp_ 与 type 1 混合。 */
    private fun fakeTvbox(jar: Int = 6, cms: Int = 3): String {
        val sites = JSONArray()
        repeat(jar) { i ->
            sites.put(JSONObject().put("key", "csp_Fake$i").put("name", "\uD83C\uDFAC爬虫站$i\u200B").put("type", 3).put("api", "csp_Fake$i")
                .put("searchable", 1).put("ext", "https://example.invalid/ext$i"))
        }
        repeat(cms) { i ->
            sites.put(JSONObject().put("key", "cms$i").put("name", "\u2B50️采集站$i").put("type", 1).put("api", "https://cms$i.example.invalid/api.php/provide/vod/"))
        }
        return JSONObject()
            .put("spider", "https://example.invalid/fake.jpg;md5;0000")
            .put("wallpaper", "https://example.invalid/w.jpg")
            .put("logo", "https://example.invalid/l.png")
            .put("sites", sites)
            .put("parses", JSONArray().put(JSONObject().put("name", "解析").put("type", 0).put("url", "https://example.invalid/p?url=")))
            .put("lives", JSONArray().put(JSONObject().put("name", "直播").put("url", "https://example.invalid/live.txt")))
            .put("rules", JSONArray().put(JSONObject().put("host", "example.invalid").put("rule", JSONArray().put("m3u8"))))
            .put("ads", JSONArray().put("ad.example.invalid"))
            .put("doh", JSONArray().put(JSONObject().put("name", "doh").put("url", "https://example.invalid/dns-query")))
            .put("headers", JSONArray())
            .toString()
    }

    @Test fun userSampleShapeIsTvboxNotKazumiRule() {
        assertEquals(SourceFormat.TVBOX_SITES, SourceImport.detect(fakeTvbox()))
    }

    @Test fun tvboxSitesMapToCandidatesWithReasons() {
        val decoded = SourceImport.decodeConfig(fakeTvbox(jar = 141, cms = 19)) as DecodedConfig.Sites
        val c = decoded.candidates
        assertEquals(160, c.size)
        // d17：jar 爬虫站点（csp_ + 配置里有 spider）也可勾选了。
        assertEquals(160, c.count { it.supported })
        assertEquals(141, c.count { it.isSpider && it.format == VodFormat.SPIDER })
        val cms = c.first { it.supported && !it.isSpider }
        assertEquals("采集站0", cms.name)
        assertEquals(1, cms.type)
        assertEquals("爬虫站0", c.first().name)
    }

    @Test fun pyAndJsSpidersAndType4HaveTheirOwnReason() {
        val sites = JSONArray()
            .put(JSONObject().put("name", "py").put("type", 3).put("api", "https://example.invalid/a.py"))
            .put(JSONObject().put("name", "js").put("type", 3).put("api", "https://example.invalid/a.js"))
            .put(JSONObject().put("name", "t4").put("type", 4).put("api", "https://example.invalid/t4"))
            .put(JSONObject().put("name", "local").put("type", 1).put("api", "file:///sdcard/x"))
            .put(JSONObject().put("name", "xml").put("type", 0).put("api", "https://example.invalid/xml.php"))
        val c = SourceImport.parseSites(sites)
        assertTrue(c[0].unsupported!!.contains("Python"))
        assertTrue(c[1].unsupported!!.contains("JS"))
        assertTrue(c[2].unsupported!!.contains("远程"))
        assertTrue(c[3].unsupported!!.contains("http"))
        assertNull(c[4].unsupported)
        assertEquals(0, c[4].type)
    }

    @Test fun commentsAndTrailingCommasAreAccepted() {
        val text = """
            // 注释
            {
              /* 块注释 */
              "sites": [
                {"name": "站", "type": 1, "api": "https://example.invalid/api.php/provide/vod/"}, // 行尾
              ],
            }
        """.trimIndent()
        val decoded = SourceImport.decodeConfig(text) as DecodedConfig.Sites
        assertEquals(1, decoded.candidates.size)
    }

    @Test fun slashesInsideStringsAreNotComments() {
        val text = """{"sites":[{"name":"a//b","type":1,"api":"https://example.invalid/x"}]}"""
        val decoded = SourceImport.decodeConfig(text) as DecodedConfig.Sites
        assertEquals("https://example.invalid/x", decoded.candidates.single().api)
    }

    @Test fun base64AndImageWrappedConfigsUnwrap() {
        val json = fakeTvbox(jar = 1, cms = 1)
        val b64 = Base64.getEncoder().encodeToString(json.toByteArray())
        assertEquals(2, (SourceImport.decodeConfig(b64) as DecodedConfig.Sites).candidates.size)
        val wrapped = "\u0089PNG-fake-image-bytes**$b64"
        assertEquals(2, (SourceImport.decodeConfig(wrapped) as DecodedConfig.Sites).candidates.size)
        assertEquals(SourceFormat.TVBOX_SITES, SourceImport.detect(wrapped))
    }

    @Test fun encryptedConfigIsReported() {
        try { SourceImport.unwrap("2423" + "ab12".repeat(20)); fail() } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("加密"))
        }
        assertEquals(SourceFormat.ENCRYPTED, SourceImport.detect("2423" + "ab12".repeat(20)))
    }

    @Test fun multiRepoConfigsListRepos() {
        val urls = JSONObject().put("urls", JSONArray()
            .put(JSONObject().put("name", "仓一").put("url", "https://example.invalid/1.json"))
            .put(JSONObject().put("name", "仓二").put("url", "https://example.invalid/2.json"))).toString()
        assertEquals(SourceFormat.TVBOX_MULTI, SourceImport.detect(urls))
        assertEquals(2, (SourceImport.decodeConfig(urls) as DecodedConfig.Repos).repos.size)
        val house = JSONObject().put("storeHouse", JSONArray()
            .put(JSONObject().put("sourceName", "仓").put("sourceUrl", "https://example.invalid/h.json"))).toString()
        assertEquals(SourceFormat.TVBOX_MULTI, SourceImport.detect(house))
        assertEquals("仓", (SourceImport.decodeConfig(house) as DecodedConfig.Repos).repos.single().first)
    }

    @Test fun kazumiRuleAndIndexStillDetected() {
        val rule = JSONObject().put("api", "3").put("name", "假规则").put("baseURL", "https://example.invalid/")
            .put("searchURL", "https://example.invalid/s?q=@keyword").put("searchList", "//div").toString()
        assertEquals(SourceFormat.KAZUMI_RULE, SourceImport.detect(rule))
        val index = JSONArray().put(JSONObject().put("name", "假规则").put("version", "1.0")).toString()
        assertEquals(SourceFormat.KAZUMI_INDEX, SourceImport.detect(index))
    }

    @Test fun cmsResponsesAndUnknownText() {
        assertEquals(SourceFormat.CMS_JSON, SourceImport.detect("""{"code":1,"class":[],"list":[]}"""))
        assertEquals(SourceFormat.CMS_XML, SourceImport.detect("""<?xml version="1.0"?><rss><list page="1"></list></rss>"""))
        assertEquals(SourceFormat.UNKNOWN, SourceImport.detect("""{"hello":"world"}"""))
        assertEquals(SourceFormat.WEB_PAGE, SourceImport.detect("<!DOCTYPE html><html><body></body></html>"))
    }

    @Test fun cleanNameStripsEmojiAndZeroWidth() {
        assertEquals("采集站", SourceImport.cleanName("\uD83C\uDFAC\u200B采集站\uFE0F\u200D"))
        assertEquals("A 站", SourceImport.cleanName("  ⭐️A 站  "))
    }

    @Test fun cmsXmlParses() {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <rss version="5.1"><list page="2" pagecount="9" pagesize="20" recordcount="170">
            <video><last>2026-01-01</last><id>42</id><tid>1</tid><name><![CDATA[假片]]></name><type>电影</type>
            <pic>//img.example.invalid/42.jpg</pic><note>HD</note><year>2025</year><des><![CDATA[<p>简介</p>]]></des>
            <dl><dd flag="线路一"><![CDATA[第1集${'$'}https://v.example.invalid/1.m3u8#第2集${'$'}https://v.example.invalid/2.m3u8]]></dd></dl></video>
            </list><class><ty id="1">电影</ty><ty id="2">剧集</ty></class></rss>"""
        val page = VodXmlParser.parsePage(xml, "s")
        assertEquals(2, page.page); assertEquals(9, page.pageCount)
        val item = page.items.single()
        assertEquals("假片", item.name)
        assertEquals("https://img.example.invalid/42.jpg", item.pic)
        assertEquals("2025", item.year)
        assertEquals(1, item.roads.size)
        assertEquals(2, item.roads.first().episodes.size)
        val classes = VodXmlParser.parseClasses(xml)
        assertEquals(listOf("电影", "剧集"), classes.map { it.name })
        assertNotNull(classes.firstOrNull { it.id == "2" })
    }
}
