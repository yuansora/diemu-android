package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/** 下一包：远端公开多仓订阅解析、只追加新站（不覆盖 / 不删除用户源与启停开关）、24h 自动同步条件。 */
class RemoteSourceSyncTest {
    private fun idOf(api: String): String = MessageDigest.getInstance("SHA-1").digest(api.trim().toByteArray())
        .take(6).joinToString("") { "%02x".format(it) }

    private val tvboxSites = """
        {
          "spider": "https://example.invalid/remote.jar",
          "sites": [
            {"key": "cms1", "name": "公开JSON站", "type": 1, "api": "https://good.example.invalid/api.php/provide/vod/"},
            {"key": "cms0", "name": "公开XML站", "type": 0, "api": "https://xml.example.invalid/api.php/provide/vod/at/xml/"},
            {"key": "jar1", "name": "爬虫站", "type": 3, "api": "csp_JarSpider", "jar": "https://example.invalid/a.jar", "ext": "https://example.invalid/e.jar"},
            {"key": "py1", "name": "Python站", "type": 3, "api": "https://example.invalid/spider.py"},
            {"key": "js1", "name": "JS站", "type": 3, "api": "https://example.invalid/spider.js"},
            {"key": "remote", "name": "远程爬虫", "type": 4, "api": "https://example.invalid/remote"},
            {"key": "bad", "name": "非http", "type": 1, "api": "ftp://bad.invalid/api"},
            {"key": "nosearch", "name": "不可搜索", "type": 1, "api": "https://nosearch.example.invalid/api.php/provide/vod/", "searchable": 0},
            {"key": "dup", "name": "重复站", "type": 1, "api": "https://good.example.invalid/api.php/provide/vod/"}
          ]
        }
    """.trimIndent()

    @Test fun parseSubscriptionKeepsOnlyDirectCmsSitesAndNeverSpiders() {
        val content = RemoteSourceSync.parseSubscription("https://sub.example.invalid/tvbox.json", tvboxSites)
        assertTrue(content.repos.isEmpty())
        assertEquals(listOf("https://good.example.invalid/api.php/provide/vod/", "https://xml.example.invalid/api.php/provide/vod/at/xml/", "https://nosearch.example.invalid/api.php/provide/vod/"),
            content.candidates.map { it.api })
        assertTrue(content.candidates.all { it.type == 0 || it.type == 1 })
        assertTrue(content.candidates.none { it.isSpider || it.jar.isNotBlank() || it.spiderApi.isNotBlank() })
        assertEquals("公开JSON站", content.candidates[0].name)
        assertFalse(content.candidates.last { it.api.contains("nosearch") }.searchable)

        // 多仓配置只回仓库地址（最多 MAX_REPOS 个）。
        val urls = (1..12).joinToString(",") { """{"url":"https://repo$it.invalid/config.json","name":"仓$it"}""" }
        val multi = RemoteSourceSync.parseSubscription("https://multi.example.invalid/config.json", """{"urls":[$urls]}""")
        assertTrue(multi.candidates.isEmpty())
        assertEquals(RemoteSourceSync.MAX_REPOS, multi.repos.size)
        assertEquals("https://repo1.invalid/config.json", multi.repos.first().second)

        val storeHouse = RemoteSourceSync.parseSubscription("https://m.invalid/c.json",
            """{"storeHouse":[{"sourceName":"仓A","sourceUrl":"https://a.invalid/config.json"}]}""")
        assertEquals(listOf("仓A" to "https://a.invalid/config.json"), storeHouse.repos)
    }

    @Test fun directCmsEndpointAndJunkSubscriptions() {
        val json = """{"code":1,"class":[{"type_id":1,"type_name":"电影"}],"list":[]}"""
        val direct = RemoteSourceSync.parseSubscription("https://api.example.invalid/api.php/provide/vod/", json)
        assertEquals(1, direct.candidates.size)
        assertEquals("https://api.example.invalid/api.php/provide/vod/", direct.candidates.first().api)
        assertEquals("api.example.invalid", direct.candidates.first().name)
        assertEquals(1, direct.candidates.first().type)

        val xml = "<?xml version=\"1.0\"?><rss version=\"5.1\"><list page=\"1\"></list></rss>"
        val directXml = RemoteSourceSync.parseSubscription("https://xml.example.invalid/provide/vod/", xml)
        assertEquals(1, directXml.candidates.size)
        assertEquals(0, directXml.candidates.first().type)

        // 规则仓库 / 网页 / 加密配置 / 空内容不产生任何候选或仓库。
        listOf(
            """[{"name":"规则A","version":"1.0"}]""",
            "<!DOCTYPE html><html><body>hello</body></html>",
            """{"name":"Kazumi规则","searchURL":"https://e.invalid/s?wd=@keyword","searchList":"//a"}""",
            "",
        ).forEach { text ->
            val c = RemoteSourceSync.parseSubscription("https://x.invalid/sub", text)
            assertTrue(text.take(20).ifBlank { "空内容" }, c.candidates.isEmpty() && c.repos.isEmpty())
        }
    }

    @Test fun mergeOnlyAppendsNewSitesAndNeverTouchesUserSitesOrSwitches() {
        val now = 1_800_000_000_000L
        val userSite = VodSite("u1", "我的源", "https://mine.invalid/api.php/provide/vod/", origin = "", enabled = true, addedAt = 1L)
        val userDisabled = VodSite("u2", "我停用的源", "https://good.example.invalid/api.php/provide/vod/", origin = "", enabled = false, addedAt = 2L)
        val oldBuiltin = VodSite("b1", "360资源", "https://360zy.com/api.php/provide/vod/", BuiltinSources.SITE_ORIGIN, true, 3L)
        val existing = listOf(userSite, userDisabled, oldBuiltin)

        val incoming = listOf(
            SourceCandidate("公开JSON站", "https://good.example.invalid/api.php/provide/vod/", 1),
            SourceCandidate("新站", "https://new.example.invalid/api.php/provide/vod/", 1),
            SourceCandidate("XML新站", "https://newxml.example.invalid/api.php/provide/vod/at/xml/", 0, searchable = false),
            SourceCandidate("爬虫站", "csp://jar/https://x", 3, null, spiderKey = "jar", spiderApi = "https://x", jar = "https://e.invalid/a.jar"),
            SourceCandidate("Python站", "https://py.invalid/spider.py", 3, "需要 Python 爬虫插件，暂不支持"),
            SourceCandidate("重复新站", "https://new.example.invalid/api.php/provide/vod/", 1),
            SourceCandidate("坏站", "javascript:alert(1)", 1),
        )
        val added = RemoteSourceSync.mergeNewSites(existing, incoming, "远端订阅 · sub.example.invalid", now, ::idOf)

        // 只新增：已存在的接口（用户停用的那个）绝不覆盖 / 重新启用；爬虫与非 http 丢弃；批内去重。
        assertEquals(listOf("https://new.example.invalid/api.php/provide/vod/", "https://newxml.example.invalid/api.php/provide/vod/at/xml/"), added.map { it.api })
        assertTrue(added.none { it.api == userDisabled.api })
        assertEquals("远端订阅 · sub.example.invalid", added[0].origin)
        assertTrue(added.all { it.enabled && it.addedAt == now && !it.isSpider && !it.isAggregate && it.jar.isEmpty() })
        assertEquals(VodFormat.JSON, added[0].format)
        assertEquals(VodFormat.XML, added[1].format)
        assertFalse(added[1].searchable)
        assertEquals(idOf(added[0].api), added[0].id)
        // 新站点 id 不与已有站点冲突。
        assertTrue(added.none { a -> existing.any { it.id == a.id } })

        // 合并后的最终列表 = 原有站点（原封不动）+ 追加的新站点。
        val merged = existing + added
        assertEquals(existing, merged.take(existing.size))
        assertEquals(existing.size + 2, merged.size)
        // 第二次同步（同样内容）不再新增任何站点。
        val again = RemoteSourceSync.mergeNewSites(merged, incoming, "远端订阅 · sub.example.invalid", now + 1, ::idOf)
        assertTrue(again.isEmpty())
    }

    @Test fun autoSyncOnlyWhenOnlineAndAtLeast24Hours() {
        val now = 1_800_000_000_000L
        assertFalse(RemoteSourceSync.shouldSync(0L, now, hasNetwork = false))
        assertTrue(RemoteSourceSync.shouldSync(0L, now, hasNetwork = true))
        assertFalse(RemoteSourceSync.shouldSync(now - RemoteSourceSync.SYNC_INTERVAL_MS + 1, now, hasNetwork = true))
        assertTrue(RemoteSourceSync.shouldSync(now - RemoteSourceSync.SYNC_INTERVAL_MS, now, hasNetwork = true))
        assertEquals(86_400_000L, RemoteSourceSync.SYNC_INTERVAL_MS)
        assertTrue(RemoteSourceSync.originOf("https://www.public-tvbox.example.invalid/config.json").startsWith(RemoteSourceSync.ORIGIN_PREFIX))
        assertTrue(RemoteSourceSync.originOf("https://www.public-tvbox.example.invalid/config.json").contains("public-tvbox.example.invalid"))
    }
}
