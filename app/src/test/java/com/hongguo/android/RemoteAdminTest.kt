package com.hongguo.android

import com.hongguo.android.plugin.BuiltinSources
import kotlinx.coroutines.CancellationException
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.IOException
import java.nio.file.Files

class RemoteAdminTest {
    private val configJson = """
        {
          "version":1, "updatedAt":" 2027-01-02T08:15:30.123Z ",
          "notice":{
            "enabled":true, "id":" welcome-2027 ", "level":"info", "title":" 公告 ", "message":" 测试 ",
            "ctaLabel":"   ", "ctaUrl":"", "dismissible":true, "updatedAt":" 2027-01-01T00:00:00Z "
          },
          "flags":{
            "recommendEnabled":true, "episodeReminderEnabled":true, "webdavSyncEnabled":true,
            "animeApiSearchEnabled":true, "maintenanceMode":false
          }
        }
    """.trimIndent()
    private val maintenanceJson = """{"version":1,"flags":{"maintenanceMode":true}}"""
    private val updateJson = """
        {
          "schemaVersion":1, "applicationId":"com.diemu.android", "versionCode":100, "versionName":"0.0.12",
          "apkUrl":"https://github.com/yuansora/diemu-android/releases/download/v0.0.12/app.apk",
          "sha256":"0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF",
          "sizeBytes":12345678, "minSdk":33, "notes":"修复播放问题", "publishedAt":"2027-01-02T00:00:00Z"
        }
    """.trimIndent()
    private val manifestJson = """
        {
          "version":7, "generatedAt":"2027-01-01", "description":"额外字段",
          "sites":[{"name":"示例站","api":"https://a.example.com/vod","description":"站点"}],
          "ruleRepos":[{
            "name":"Main","indexUrl":"https://a.example.com/index.json","assetDir":"rules/main",
            "rules":[{"name":"星","file":"star.json","supported":true,"rank":0}]
          }]
        }
    """.trimIndent()
    private val etag = "\"" + "a".repeat(64) + "\""
    private val nextEtag = "\"" + "b".repeat(64) + "\""
    private val configResource = RemoteAdminResource.CONFIG
    private val cachedConfig = CachedRemoteBody(configJson, etag)

    @Test fun publicEndpointsAreFixed() {
        assertEquals("https://admin.tqv8z3mn.us.ci/public/config.json", RemoteAdminEndpoints.CONFIG_URL)
        assertEquals("https://admin.tqv8z3mn.us.ci/public/update.json", RemoteAdminEndpoints.UPDATE_URL)
        assertEquals("https://admin.tqv8z3mn.us.ci/public/manifest.json", RemoteAdminEndpoints.MANIFEST_URL)
    }

    @Test fun configTrimsNoticeAndUsesTheIndependentMaintenanceFlag() {
        val config = requireNotNull(RemoteAdminCodec.parseConfig(configJson))
        assertEquals(1, config.version)
        assertEquals("2027-01-02T08:15:30.123Z", config.updatedAt)
        assertEquals(RemoteNotice(
            enabled = true, id = "welcome-2027", level = RemoteNoticeLevel.INFO, title = "公告",
            message = "测试", ctaLabel = "", ctaUrl = "", dismissible = true, updatedAt = "2027-01-01T00:00:00Z",
        ), config.notice)
        assertEquals(RemoteFlags(), config.flags)
        assertFalse(RemoteAdminCodec.maintenanceActive(null))
        val noticeOnly = requireNotNull(RemoteAdminCodec.parseConfig(configJson.replace("\"info\"", "\"MaInTeNaNcE\"")))
        assertEquals(RemoteNoticeLevel.MAINTENANCE, noticeOnly.notice.level)
        assertFalse(RemoteAdminCodec.maintenanceActive(noticeOnly))
        assertTrue(RemoteAdminCodec.maintenanceActive(RemoteAdminCodec.parseConfig(maintenanceJson)))
        assertEquals(RemoteNoticeLevel.WARNING, RemoteNoticeLevel.from("WARNING"))
        assertEquals(RemoteNoticeLevel.INFO, RemoteNoticeLevel.from(""))
    }

    @Test fun invalidConfigIsRejectedAndMistypedBooleansOrNullStringsUseDefaults() {
        listOf("broken", "[1]", "{}", """{"version":2}""", """{"version":"1"}""", "$configJson trailing").forEach {
            assertNull(it, RemoteAdminCodec.parseConfig(it))
        }
        val minimal = RemoteConfig(1, "", RemoteNotice(), RemoteFlags())
        assertEquals(minimal, RemoteAdminCodec.parseConfig("""{"version":1}"""))
        val invalidFields = """
            {"version":1,"updatedAt":null,
             "notice":{"enabled":"true","level":"unknown","id":null,"message":null,"title":null,
                       "ctaLabel":"前往","ctaUrl":"javascript:alert(1)","dismissible":"false","updatedAt":null},
             "flags":{"recommendEnabled":"false","episodeReminderEnabled":0,"webdavSyncEnabled":null,
                      "maintenanceMode":"true"}}
        """.trimIndent()
        assertEquals(minimal, RemoteAdminCodec.parseConfig(invalidFields))
        val disabled = """{"version":1,"flags":{"recommendEnabled":false,"episodeReminderEnabled":false,
            "webdavSyncEnabled":false,"animeApiSearchEnabled":false,"maintenanceMode":true}}"""
        assertEquals(RemoteFlags(false, false, false, false, true), RemoteAdminCodec.parseConfig(disabled)?.flags)
    }

    @Test fun onlyAbsoluteWebLinksWithoutWhitespaceOrControlCharactersAreAllowed() {
        listOf("http://example.com", "HTTPS://example.com/status?q=1#today").forEach {
            assertEquals(it, RemoteAdminCodec.normalizeCtaUrl("  $it  "))
        }
        listOf("", "/status", "https:///status", "javascript:alert(1)", "https://example.com/a b",
            "https://example.com/a\nb", "https://example.com/a\u007fb").forEach {
            assertEquals("", RemoteAdminCodec.normalizeCtaUrl(it))
        }
    }

    @Test fun aNoticeNeedsContentAndOnlyDismissibleNoticesRespectDismissal() {
        val config = requireNotNull(RemoteAdminCodec.parseConfig(configJson))
        val notice = config.notice
        assertNull(RemoteAdminCodec.visibleNotice(null, null))
        listOf(notice.copy(enabled = false), notice.copy(id = " "), notice.copy(title = " "), notice.copy(message = " "))
            .forEach { assertNull(RemoteAdminCodec.visibleNotice(config.copy(notice = it), null)) }
        assertNull(RemoteAdminCodec.visibleNotice(config, notice.id))
        assertEquals(notice.id, RemoteAdminCodec.visibleNotice(config, "previous")?.id)

        val withLink = JSONObject(configJson).apply {
            getJSONObject("notice").put("ctaUrl", " https://example.com/status ").put("dismissible", false)
        }
        val linkedConfig = RemoteAdminCodec.parseConfig(withLink.toString())
        assertEquals(RemoteNoticeCard(
            "welcome-2027", "公告", "测试", "", "https://example.com/status", false, RemoteNoticeLevel.INFO,
        ), RemoteAdminCodec.visibleNotice(linkedConfig, notice.id))
        withLink.getJSONObject("notice").put("ctaLabel", " 前往 ")
        assertEquals("前往", RemoteAdminCodec.parseConfig(withLink.toString())?.notice?.ctaLabel)
    }

    @Test fun diemuAcceptsOnlyTheOfficialStableUpdateWithAllTenFields() {
        assumeTrue(BuildConfig.DIEMU_BRAND)
        val update = requireNotNull(RemoteAdminCodec.parseUpdate(updateJson))
        assertEquals(100L, update.versionCode)
        assertEquals("0.0.12", update.versionName)
        assertEquals("0123456789abcdef".repeat(4), update.sha256)
        assertNull(RemoteAdminCodec.parseUpdate(updateJson.replace("com.diemu.android", "com.example.other")))
        assertNull(RemoteAdminCodec.parseUpdate(updateJson.replace("\"0.0.12\"", "\"0.0.12 BeTa 1\"")))
        assertNull(RemoteAdminCodec.parseUpdate(updateJson.replace("修复播放问题", "  ")))
        assertNull(RemoteAdminCodec.parseUpdate(updateJson.replace("2027-01-02T00:00:00Z", "invalidZ")))
        for (key in JSONObject(updateJson).keys()) {
            val incomplete = JSONObject(updateJson).apply { remove(key) }
            assertNull(key, RemoteAdminCodec.parseUpdate(incomplete.toString()))
        }
    }

    @Test fun otherBrandsIgnoreAdminUpdatesEvenForTheirOwnPackage() {
        assumeTrue(!BuildConfig.DIEMU_BRAND)
        assertNull(RemoteAdminCodec.parseUpdate(updateJson))
        assertNull(RemoteAdminCodec.parseUpdate(updateJson.replace("com.diemu.android", "com.hongguo.android")))
    }

    @Test fun manifestKeepsSitesAndRulesButRejectsEmptyOrUnversionedData() {
        val manifest = requireNotNull(RemoteAdminCodec.parseManifest(manifestJson))
        assertEquals(7, manifest.version)
        assertEquals("https://a.example.com/vod", manifest.sites.single().api)
        val repo = manifest.ruleRepos.single()
        assertEquals("Main", repo.name)
        assertEquals("star.json", repo.rules.single().file)
        assertTrue(repo.rules.single().supported)
        assertEquals(0, repo.rules.single().rank)
        assertNull(RemoteAdminCodec.parseManifest("broken"))
        assertNull(RemoteAdminCodec.parseManifest(manifestJson.replace("\"version\":7", "\"version\":0")))
        assertNull(RemoteAdminCodec.parseManifest("""{"version":8,"sites":[],"ruleRepos":[]}"""))
    }

    @Test fun onlyANewerUsableManifestOverridesBundledAssets() {
        val bundled = BuiltinSources.parseManifest(manifestJson).copy(vodVersion = 8)
        val newer = bundled.copy(version = 8, ruleRepos = emptyList())
        val empty = newer.copy(sites = emptyList())
        assertSame(newer, BuiltinSources.preferManifest(bundled, newer))
        assertSame(newer, BuiltinSources.preferManifest(null, newer))
        assertNull(BuiltinSources.preferManifest(null, empty))
        listOf(null, empty, newer.copy(version = 7), newer.copy(version = 6), newer.copy(version = 0)).forEach {
            assertSame(bundled, BuiltinSources.preferManifest(bundled, it))
        }
        assertNull(BuiltinSources.preferManifest(null, newer.copy(version = 0)))
    }

    @Test fun conditionalGetReusesTheCachedBodyThenReplacesItAndItsQuotedTag() {
        val transport = FakeTransport(
            RemoteHttpResponse(200, configJson, etag),
            RemoteHttpResponse(304, null, null),
            RemoteHttpResponse(200, maintenanceJson, nextEtag),
        )
        val store = MemoryStore()
        val client = RemoteAdminClient(store, transport)
        val initial = requireNotNull(RemoteAdminCodec.parseConfig(configJson))
        assertEquals(RemoteFetch(initial, false), client.fetchConfig())
        assertEquals(cachedConfig, store.read(configResource))
        assertEquals(RemoteFetch(initial, true), client.fetchConfig())
        assertEquals(cachedConfig, store.read(configResource))
        val updated = client.fetchConfig()
        assertFalse(updated.fromCache)
        assertTrue(RemoteAdminCodec.maintenanceActive(updated.value))
        assertEquals(CachedRemoteBody(maintenanceJson, nextEtag), store.read(configResource))
        assertEquals(listOf(null, etag, etag), transport.calls.map { it.ifNoneMatch })
    }

    @Test fun allResourcesUseTheirOwnUrlAndSizeLimitAndTheDiemuUserAgent() {
        val transport = FakeTransport(
            RemoteHttpResponse(200, configJson, etag),
            RemoteHttpResponse(200, updateJson, nextEtag),
            RemoteHttpResponse(200, manifestJson, null),
        )
        val client = RemoteAdminClient(MemoryStore(), transport)
        client.fetchConfig()
        client.fetchUpdate()
        assertEquals(7, client.fetchManifest().value?.version)
        assertEquals(listOf(RemoteAdminEndpoints.CONFIG_URL, RemoteAdminEndpoints.UPDATE_URL,
            RemoteAdminEndpoints.MANIFEST_URL), transport.calls.map { it.url })
        assertEquals(listOf(256 * 1024, UpdateManifestCodec.MAX_MANIFEST_BYTES, 512 * 1024),
            transport.calls.map { it.maxBytes })
        transport.calls.forEach {
            assertTrue(it.userAgent.contains("diemu-android/"))
            assertNull(it.ifNoneMatch)
        }
    }

    @Test fun offlineAndUnusableResponsesKeepValidCacheAndCancellationPropagates() {
        val store = MemoryStore()
        val offline = RemoteAdminClient(store, RemoteAdminTransport { _, _, _, _ -> throw IOException() })
        assertEquals(RemoteFetch<RemoteConfig>(null, false), offline.fetchConfig())
        store.write(configResource, configJson, etag)
        val fallback = RemoteFetch(requireNotNull(RemoteAdminCodec.parseConfig(configJson)), true)
        assertEquals(fallback, offline.fetchConfig())
        listOf(RemoteHttpResponse(200, "broken", nextEtag), RemoteHttpResponse(200, null, nextEtag),
            RemoteHttpResponse(404, null, null), RemoteHttpResponse(503, null, null)).forEach { response ->
            assertEquals(fallback, RemoteAdminClient(store, FakeTransport(response)).fetchConfig())
            assertEquals(cachedConfig, store.read(configResource))
        }
        val cancelled = RemoteAdminClient(store, RemoteAdminTransport { _, _, _, _ -> throw CancellationException() })
        assertThrows(CancellationException::class.java) { cancelled.fetchConfig() }
    }

    @Test fun corruptCacheNeverSendsItsTagAndRecoversFrom304WithOneUnconditionalGet() {
        val store = MemoryStore()
        store.write(configResource, "broken", etag)
        val transport = FakeTransport(RemoteHttpResponse(304, null, etag), RemoteHttpResponse(200, configJson, nextEtag))
        val result = RemoteAdminClient(store, transport).fetchConfig()
        assertFalse(result.fromCache)
        assertEquals("welcome-2027", result.value?.notice?.id)
        assertEquals(listOf(null, null), transport.calls.map { it.ifNoneMatch })
        assertEquals(CachedRemoteBody(configJson, nextEtag), store.read(configResource))
    }

    @Test fun repeated304WithoutCacheStopsAfterOneRetry() {
        val notModified = RemoteHttpResponse(304, null, etag)
        val transport = FakeTransport(notModified, notModified)
        val result = RemoteAdminClient(MemoryStore(), transport).fetchConfig()
        assertEquals(RemoteFetch<RemoteConfig>(null, false), result)
        assertEquals(listOf(null, null), transport.calls.map { it.ifNoneMatch })
    }

    @Test fun unpublishedUpdateClearsTheCachedReleaseAndItsValidator() {
        assumeTrue(BuildConfig.DIEMU_BRAND)
        val store = MemoryStore()
        store.write(RemoteAdminResource.UPDATE, updateJson, etag)
        store.write(configResource, configJson, nextEtag)
        val unpublished = """{"ok":false,"error":{"code":"UPDATE_NOT_PUBLISHED","message":"暂无可发布的更新"}}"""
        val transport = FakeTransport(RemoteHttpResponse(404, unpublished, null), RemoteHttpResponse(503, null, null))
        val client = RemoteAdminClient(store, transport)
        assertEquals(RemoteFetch<AppUpdate>(null, false), client.fetchUpdate())
        assertNull(store.read(RemoteAdminResource.UPDATE))
        assertEquals(nextEtag, store.read(configResource)?.etag)
        assertEquals(RemoteFetch<AppUpdate>(null, false), client.fetchUpdate())
        assertEquals(listOf(etag, null), transport.calls.map { it.ifNoneMatch })
    }

    @Test fun storageFailuresDoNotHideAnAvailableNetworkResponse() {
        val store = object : RemoteAdminCacheStore {
            override fun read(resource: RemoteAdminResource): CachedRemoteBody? = throw IOException()
            override fun write(resource: RemoteAdminResource, body: String, etag: String?): Unit = throw IOException()
            override fun clear(resource: RemoteAdminResource): Unit = throw IOException()
        }
        val transport = FakeTransport(RemoteHttpResponse(200, configJson, etag), RemoteHttpResponse(404, null, null))
        val client = RemoteAdminClient(store, transport)
        assertEquals(RemoteFetch(RemoteAdminCodec.parseConfig(configJson), false), client.fetchConfig())
        assertEquals(RemoteFetch<AppUpdate>(null, false), client.fetchUpdate())
    }

    @Test fun fileCachePersistsBodyAndTagAndRemovesObsoleteFiles() {
        val root = Files.createTempDirectory("remote-admin").toFile()
        try {
            val dir = root.resolve(RemoteAdminCache.DIR_NAME)
            val store = FileRemoteAdminCacheStore(dir)
            assertNull(store.read(configResource))
            store.write(configResource, configJson, etag)
            assertEquals(configJson, dir.resolve("config.json").readText())
            assertEquals(etag, dir.resolve("config.etag").readText())
            assertEquals(cachedConfig, FileRemoteAdminCacheStore(dir).read(configResource))
            store.write(configResource, maintenanceJson, null)
            assertEquals(CachedRemoteBody(maintenanceJson, null), store.read(configResource))
            assertFalse(dir.resolve("config.etag").exists())
            store.write(configResource, configJson, etag)
            store.clear(configResource)
            assertNull(store.read(configResource))
            assertTrue(dir.listFiles().orEmpty().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun httpTransportSendsAnonymousConditionalGetsAndReadsOnlyThe200Body() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody(configJson).setHeader("ETag", etag))
            server.enqueue(MockResponse().setResponseCode(304).setHeader("ETag", etag))
            val transport = HttpUrlConnectionTransport()
            val url = server.url("/public/config.json").toString()
            val limit = configJson.toByteArray().size
            val agent = "diemu-android/test"
            assertEquals(RemoteHttpResponse(200, configJson, etag), transport.get(url, null, limit, agent))
            assertEquals(RemoteHttpResponse(304, null, etag), transport.get(url, etag, limit, agent))
            assertEquals(2, server.requestCount)
            for (validator in listOf(null, etag)) {
                val request = server.takeRequest()
                assertEquals("GET", request.method)
                assertEquals("/public/config.json", request.path)
                assertEquals("application/json", request.getHeader("Accept"))
                assertEquals("no-cache", request.getHeader("Cache-Control"))
                assertEquals("identity", request.getHeader("Accept-Encoding"))
                assertEquals(agent, request.getHeader("User-Agent"))
                assertNull(request.getHeader("Authorization"))
                assertNull(request.getHeader("Cookie"))
                assertEquals(validator, request.getHeader("If-None-Match"))
            }
        }
    }

    @Test fun httpTransportLimitsUtf8BytesForFixedAndChunkedBodies() {
        MockWebServer().use { server ->
            server.start()
            val transport = HttpUrlConnectionTransport()
            val url = server.url("/public/config.json").toString()
            listOf(MockResponse().setBody("测试"), MockResponse().setChunkedBody("测试", 2)).forEach { response ->
                server.enqueue(response)
                val error = assertThrows(IOException::class.java) { transport.get(url, null, 5, "diemu-android/test") }
                assertEquals("REMOTE_ADMIN_BODY_TOO_LARGE", error.message)
            }
        }
    }

    private class MemoryStore : RemoteAdminCacheStore {
        private val entries = mutableMapOf<RemoteAdminResource, CachedRemoteBody>()
        override fun read(resource: RemoteAdminResource) = entries[resource]
        override fun write(resource: RemoteAdminResource, body: String, etag: String?) {
            entries[resource] = CachedRemoteBody(body, etag)
        }
        override fun clear(resource: RemoteAdminResource) {
            entries.remove(resource)
        }
    }

    private data class Call(val url: String, val ifNoneMatch: String?, val maxBytes: Int, val userAgent: String)

    private class FakeTransport(vararg responses: RemoteHttpResponse) : RemoteAdminTransport {
        val calls = mutableListOf<Call>()
        private val pending = responses.iterator()
        override fun get(url: String, ifNoneMatch: String?, maxBytes: Int, userAgent: String): RemoteHttpResponse {
            calls += Call(url, ifNoneMatch, maxBytes, userAgent)
            if (!pending.hasNext()) throw AssertionError("意外的重复请求")
            return pending.next()
        }
    }
}
