package com.hongguo.android

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** 第 2 波：本地备份 JSON 往返 + 零敏感字段泄漏 + WebDAV 请求构造。 */
class Wave2BackupWebDavTest {
    private val card = DramaCard("1001", "测试短剧", "https://img/1.jpg", 24, "简介", "vid1", 12)
    private val entry = LibraryEntry(card, "ep1", 2, 30_000L, 1_700_000_000_000L, completed = false)

    private fun payload() = BackupPayload(
        exportedAt = 1_700_000_000_000L,
        favorites = listOf(entry),
        history = listOf(entry.copy(positionMs = 123_456L)),
        vodSources = listOf(BackupVodSource("https://360zy.com/api.php/provide/vod/", "360资源", true)),
        ruleStates = listOf(BackupRuleState("囧次元", true), BackupRuleState("AGE", false)),
        settings = mapOf(
            "playback_speed" to "f:1.5",
            "auto_play_next" to "b:true",
            "diemu_poster_size" to "s:medium",
            // 即便调用方塞进敏感键，编码时也必须被过滤掉。
            "TMDB_ACCESS_TOKEN" to "token-secret-value",
            "webdav_password" to "p@ssw0rd-value",
            "supabase_anon_key" to "anon-key-value",
        ),
    )

    @Test fun backupRoundTripKeepsLibrarySourcesAndSettings() {
        val json = BackupCodec.encode(payload())
        val decoded = BackupCodec.decode(json)
        assertNotNull(decoded)
        decoded!!
        assertEquals(1, decoded.favorites.size)
        assertEquals("测试短剧", decoded.favorites.first().card.title)
        assertEquals(24, decoded.favorites.first().card.episodeCount)
        assertEquals(123_456L, decoded.history.first().positionMs)
        assertEquals(listOf("https://360zy.com/api.php/provide/vod/"), decoded.vodSources.map { it.api })
        assertEquals(listOf("囧次元" to true, "AGE" to false), decoded.ruleStates.map { it.name to it.enabled })
        assertEquals("f:1.5", decoded.settings["playback_speed"])
        assertEquals("b:true", decoded.settings["auto_play_next"])
        assertEquals("s:medium", decoded.settings["diemu_poster_size"])
        // 再编码一次结构稳定。
        assertEquals(decoded.vodSources, BackupCodec.decode(BackupCodec.encode(decoded))?.vodSources)
    }

    @Test fun backupNeverContainsTokensPasswordsOrApiKeys() {
        val json = BackupCodec.encode(payload())
        listOf("token-secret-value", "p@ssw0rd-value", "anon-key-value", "TMDB_ACCESS_TOKEN", "webdav_password", "supabase_anon_key")
            .forEach { assertFalse("备份泄漏敏感内容：$it", json.contains(it)) }
        val root = JSONObject(json)
        val settings = root.getJSONObject("settings")
        settings.keys().forEach { assertFalse("敏感键进入设置：$it", BackupCodec.isSensitiveKey(it)) }
        // 白名单本身不能包含任何敏感键名。
        assertTrue(BackupCodec.ALLOWED_SETTING_KEYS.none { BackupCodec.isSensitiveKey(it) })
        // 源只含公开字段（无 ext / jar / spider）。
        val vod = root.getJSONObject("sources").getJSONArray("vod").getJSONObject(0)
        listOf("ext", "jar", "spiderApi", "spiderKey", "cookie", "headers").forEach { assertFalse(vod.has(it)) }
    }

    @Test fun mergeKeepsNewerEntryAndOverwriteReplaces() {
        val localEntry = entry.copy(positionMs = 10L, updatedAt = 2_000L, card = card.copy(title = "本机标题"))
        val remoteEntry = entry.copy(positionMs = 99L, updatedAt = 1_000L, card = card.copy(title = "备份标题"))
        val local = LibrarySnapshot(favorites = listOf(localEntry), history = listOf(localEntry))
        val remote = LibrarySnapshot(favorites = listOf(remoteEntry), history = listOf(remoteEntry))
        val merged = BackupCodec.mergeLibrary(local, remote)
        assertEquals(1, merged.favorites.size)
        assertEquals("本机标题", merged.favorites.first().card.title)
        assertEquals(10L, merged.favorites.first().positionMs)
        // 不存在的作品会合并进来。
        val other = LibraryEntry(DramaCard("2002", "另一部", "", 12, ""), updatedAt = 3_000L)
        assertEquals(2, BackupCodec.mergeLibrary(local, LibrarySnapshot(favorites = listOf(other))).favorites.size)
    }

    @Test fun invalidBackupIsRejectedGracefully() {
        assertNull(BackupCodec.decode("not json"))
        assertNull(BackupCodec.decode("{\"format\":\"other\"}"))
        assertNull(BackupCodec.decode("{\"format\":\"diemu-backup\",\"version\":99}"))
        // 非 http 的源地址丢弃。
        val bad = BackupCodec.decode("{\"format\":\"diemu-backup\",\"version\":1,\"sources\":{\"vod\":[{\"api\":\"javascript:alert(1)\",\"name\":\"x\"}]}}")
        assertNotNull(bad)
        assertTrue(bad!!.vodSources.isEmpty())
    }

    @Test fun webDavRequestsBuildProperUrlsMethodsHeadersAndBodies() {
        val config = WebDavConfig("https://dav.example.invalid/remote.php/dav/files/me/", "alice", "s3cret")
        assertEquals("https://dav.example.invalid/remote.php/dav/files/me/diemu-backup.json", WebDavRequests.fileUrl(config.baseUrl))
        assertEquals("https://dav.example.invalid/diemu-backup.json", WebDavRequests.fileUrl("https://dav.example.invalid/"))
        assertEquals("Basic " + Base64.getEncoder().encodeToString("alice:s3cret".toByteArray()), WebDavRequests.authHeader("alice", "s3cret"))

        val propfind = WebDavRequests.propfindRequest(config)
        assertEquals("PROPFIND", propfind.method)
        assertEquals("0", propfind.header("Depth"))
        assertEquals(WebDavRequests.authHeader("alice", "s3cret"), propfind.header("Authorization"))
        assertEquals("https://dav.example.invalid/remote.php/dav/files/me", propfind.url.toString())
        val propfindBody = okio.Buffer().also { propfind.body!!.writeTo(it) }.readUtf8()
        assertTrue(propfindBody.contains("propfind") && propfindBody.contains("DAV:"))

        val put = WebDavRequests.putRequest(config, "{\"format\":\"diemu-backup\"}")
        assertEquals("PUT", put.method)
        assertEquals(WebDavRequests.fileUrl(config.baseUrl), put.url.toString())
        assertEquals("application/json; charset=utf-8", put.body?.contentType().toString())
        assertEquals("{\"format\":\"diemu-backup\"}", okio.Buffer().also { put.body!!.writeTo(it) }.readUtf8())

        val get = WebDavRequests.getRequest(config)
        assertEquals("GET", get.method)
        assertEquals(WebDavRequests.fileUrl(config.baseUrl), get.url.toString())
    }

    @Test fun webDavClientRoundTripsAgainstMockServerAndNeverLeaksPasswordInUrl() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val base = server.url("/dav/").toString().trimEnd('/')
            val config = WebDavConfig(base, "alice", "s3cret")
            server.enqueue(MockResponse().setResponseCode(207).setBody("<D:multistatus/>"))
            val test = WebDavClient(config).testConnection()
            assertTrue(test.isSuccess)
            val propfindReq = server.takeRequest()
            assertEquals("PROPFIND", propfindReq.method)
            assertEquals("Basic " + Base64.getEncoder().encodeToString("alice:s3cret".toByteArray()), propfindReq.getHeader("Authorization"))
            assertFalse("密码不能出现在 URL 里", propfindReq.path!!.contains("s3cret"))

            server.enqueue(MockResponse().setResponseCode(201))
            assertTrue(WebDavClient(config).upload("{\"ok\":true}").isSuccess)
            val putReq = server.takeRequest()
            assertEquals("PUT", putReq.method)
            assertEquals("/dav/diemu-backup.json", putReq.path)
            assertEquals("{\"ok\":true}", putReq.body.readUtf8())

            server.enqueue(MockResponse().setResponseCode(200).setBody("{\"format\":\"diemu-backup\",\"version\":1}"))
            val down = WebDavClient(config).download()
            assertTrue(down.isSuccess)
            assertEquals("{\"format\":\"diemu-backup\",\"version\":1}", down.getOrNull())
            assertEquals("GET", server.takeRequest().method)
        }
    }

    @Test fun webDavSecretIsObfuscatedInPrivatePrefsAndRoundTrips() {
        val encoded = WebDavPrefs.encodeSecret("my-password-123")
        assertFalse(encoded.contains("my-password-123"))
        assertEquals("my-password-123", WebDavPrefs.decodeSecret(encoded))
        assertEquals("", WebDavPrefs.encodeSecret(""))
        assertEquals("", WebDavPrefs.decodeSecret(""))
    }

    @Test fun backupSettingsScreenIsWiredIntoMyScreenAndStorageIsSafJson() {
        fun src(rel: String): String =
            listOf(java.io.File("src/main/java/com/hongguo/android/$rel"), java.io.File("app/src/main/java/com/hongguo/android/$rel"))
                .first { it.exists() }.readText()
        val my = src("MyScreen.kt")
        assertTrue(my.contains("my_backup_sync") && my.contains("AppTab.BACKUP_SYNC"))
        val screen = src("BackupSyncScreen.kt")
        assertTrue(screen.contains("ActivityResultContracts.CreateDocument") && screen.contains("ActivityResultContracts.OpenDocument"))
        assertTrue(screen.contains("BackupManager.exportJson") && screen.contains("BackupManager.importJson"))
        assertTrue(screen.contains("webdav_test") && screen.contains("webdav_upload") && screen.contains("webdav_download"))
        assertTrue(screen.contains("PasswordVisualTransformation"))
        val main = src("MainActivity.kt")
        assertTrue(main.contains("AppTab.BACKUP_SYNC -> BackupSyncScreen"))
    }
}
