package com.hongguo.android.plugin

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/** 下一包：VodHealthManager 降权排序、只标不删、记录更新、24h 频控、持久化编解码与活体体检。 */
class VodHealthManagerTest {
    private fun site(id: String, unverified: Boolean = false, enabled: Boolean = true) =
        VodSite(id, "站$id", "https://$id.invalid/api.php/provide/vod/", enabled = enabled, unverifiedOnSandbox = unverified)

    private fun rec(id: String, ok: Boolean, latency: Long = 0, error: String = "", now: Long = 1000L) =
        VodHealthManager.applyResult(id, null, ok, latency, error, now)

    @Test fun applyResultTracksSuccessFailureAndLatency() {
        val s1 = VodHealthManager.applyResult("a", null, true, 300, now = 10)
        assertEquals(1, s1.successCount)
        assertEquals(0, s1.consecutiveFailures)
        assertEquals(300, s1.avgLatencyMs)
        assertTrue(s1.lastOk)
        assertFalse(s1.abnormal)
        assertNull(s1.statusLabel)

        val s2 = VodHealthManager.applyResult("a", s1, true, 500, now = 20)
        assertEquals(2, s2.successCount)
        assertEquals((300 + 500) / 2, s2.avgLatencyMs)

        val f1 = VodHealthManager.applyResult("a", s2, false, 900, "超时", now = 30)
        assertEquals(1, f1.failCount)
        assertEquals(1, f1.consecutiveFailures)
        assertFalse(f1.lastOk)
        assertTrue(f1.abnormal)
        assertEquals("异常/超时", f1.statusLabel)
        assertEquals(30, f1.lastCheckAt)
        // 平均延迟只累计成功样本，不被失败拉高。
        assertEquals(s2.avgLatencyMs, f1.avgLatencyMs)

        val f2 = VodHealthManager.applyResult("a", f1, false, 900, "连接失败", now = 40)
        assertEquals(2, f2.failCount)
        assertEquals(2, f2.consecutiveFailures)
        assertEquals("异常：连接失败", f2.statusLabel)

        val back = VodHealthManager.applyResult("a", f2, true, 200, now = 50)
        assertEquals(0, back.consecutiveFailures)
        assertEquals(3, back.successCount)
        assertTrue(back.lastOk)
    }

    @Test fun orderingDemotesFailuresAndSortsHealthyByLatencyWithoutDeleting() {
        val sites = listOf(
            site("a"), site("b"), site("c"),
            site("x", unverified = true),
            site("slow"), site("fast"), site("bad"),
        )
        val records = mapOf(
            "slow" to rec("slow", ok = true, latency = 800),
            "fast" to rec("fast", ok = true, latency = 120),
            "bad" to rec("bad", ok = false, error = "超时"),
            // 刚失败过一次（未连续）的站也排在未体检站之后、异常站之前或同档尾部
            "b" to rec("b", ok = false, error = "连接失败"),
        )
        val ordered = VodHealthManager.orderSites(sites, records).map { it.id }
        // 一条都没少：只降权不删除。
        assertEquals(sites.size, ordered.size)
        assertEquals(sites.map { it.id }.toSet(), ordered.toSet())
        // 体检通过的按实测延迟升序（fast 120 → slow 800）。
        assertEquals("fast", ordered[0])
        assertEquals("slow", ordered[1])
        // 未体检的已验通站保持原顺序；待手机体检的备用站排在它们之后。
        assertEquals(listOf("a", "c"), ordered.subList(2, 4))
        assertEquals("x", ordered[4])
        // 连续失败（异常/超时）的站排到队尾。
        assertEquals("bad", ordered.last())

        // 待手机体检的站一旦体检通过（最快），自动升序到最前。
        val passed = records + ("x" to rec("x", ok = true, latency = 50))
        assertEquals("x", VodHealthManager.orderSites(sites, passed).first().id)
    }

    @Test fun unverifiedBuiltinSitsAfterVerifiedUntilChecked() {
        val sites = listOf(site("360"), site("modu"), site("ruyi"), site("hongniu", unverified = true))
        assertEquals(listOf("360", "modu", "ruyi", "hongniu"), VodHealthManager.orderSites(sites, emptyMap()).map { it.id })
        // 手机端体检通过后自动升序（哪怕排在最后加入的）。
        val records = mapOf("hongniu" to rec("hongniu", ok = true, latency = 30))
        assertEquals(listOf("hongniu", "360", "modu", "ruyi"), VodHealthManager.orderSites(sites, records).map { it.id })
        // 但即使失败，也还在列表里（不删除），只排到队尾。
        val failed = mapOf("hongniu" to rec("hongniu", ok = false, error = "超时"))
        val after = VodHealthManager.orderSites(sites, failed).map { it.id }
        assertEquals(4, after.size)
        assertEquals("hongniu", after.last())
    }

    @Test fun checkScheduleRespects24hAndNetwork() {
        val sites = listOf(site("a"), site("b", enabled = false), site("c"), VodSite("agg", "聚合", "", members = listOf("a")))
        val now = 10_000_000_000L
        assertTrue(VodHealthManager.sitesToCheck(sites, emptyMap(), now, hasNetwork = false).isEmpty())
        // 从未体检：联网时对所有已启用、非聚合的站体检（不管 24h）。
        assertEquals(listOf("a", "c"), VodHealthManager.sitesToCheck(sites, emptyMap(), now, hasNetwork = true).map { it.id })
        val recent = mapOf("a" to rec("a", true, 100, now = now - 1000), "c" to rec("c", true, 100, now = now - 1000))
        assertTrue(VodHealthManager.sitesToCheck(sites, recent, now, hasNetwork = true).isEmpty())
        // 未满 24 小时不体检；超过 24 小时才体检。
        val almost = now - VodHealthManager.CHECK_INTERVAL_MS + 1
        val oneRecent = mapOf("a" to rec("a", true, 100, now = almost), "c" to rec("c", true, 100, now = almost))
        assertTrue(VodHealthManager.sitesToCheck(sites, oneRecent, now, hasNetwork = true).isEmpty())
        val old = now - VodHealthManager.CHECK_INTERVAL_MS - 1
        val stale = mapOf("a" to rec("a", true, 100, now = old), "c" to rec("c", true, 100, now = almost))
        assertEquals(listOf("a"), VodHealthManager.sitesToCheck(sites, stale, now, hasNetwork = true).map { it.id })
    }

    @Test fun recordsEncodeDecodeRoundTrip() {
        val records = mapOf(
            "a" to VodHealthRecord("a", successCount = 3, failCount = 1, consecutiveFailures = 0, avgLatencyMs = 240, lastCheckAt = 99, lastOk = true),
            "b" to VodHealthRecord("b", successCount = 0, failCount = 2, consecutiveFailures = 2, avgLatencyMs = 0, lastCheckAt = 88, lastOk = false, lastError = "超时"),
        )
        val decoded = VodHealthManager.decode(VodHealthManager.encode(records))
        assertEquals(records, decoded)
        assertTrue(VodHealthManager.decode("").isEmpty())
        assertTrue(VodHealthManager.decode("not json").isEmpty())
    }

    @Test fun probeAcceptsListAndM3u8SampleAndRecordsFailureWithoutRemovingSite() = runBlocking {
        VodHealthManager.clear()
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/api.php/provide/vod/?ac=list") -> MockResponse().setBody(
                        """{"code":1,"class":[{"type_id":1,"type_name":"电影"}],"list":[]}""")
                    path.contains("ac=detail") && path.contains("pg=1") -> MockResponse().setBody(
                        """{"code":1,"page":1,"pagecount":1,"list":[{"vod_id":7,"vod_name":"样片","vod_play_from":"m3u8","vod_play_url":"正片${'$'}http://${server.hostName}:${server.port}/s.m3u8"}]}""")
                    path == "/s.m3u8" -> MockResponse().setBody("#EXTM3U\n#EXT-X-VERSION:3\n")
                    path.startsWith("/api.php/provide/vod/?ac=list&broken") -> MockResponse().setBody("not-json")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val api = server.url("/api.php/provide/vod/").toString()
            val site = VodSite("s1", "测试站", api)
            val ok = VodHealthManager.probe(OkHttpClient(), site, now = 500L)
            assertTrue(ok.lastOk)
            assertEquals(1, ok.successCount)
            assertEquals(0, ok.consecutiveFailures)
            assertTrue(ok.avgLatencyMs >= 1)
            assertEquals(500L, ok.lastCheckAt)

            // 失败的站只记录失败（降权），不会被删除：orderSites 仍返回全部站点。
            val bad = VodSite("s2", "坏站", api)
            val failed = VodHealthManager.record("s2", ok = false, latencyMs = 42, error = "超时", now = 600L)
            assertNotNull(failed.statusLabel)
            assertEquals("异常/超时", failed.statusLabel)
            val ordered = VodHealthManager.orderSites(listOf(site, bad))
            assertEquals(2, ordered.size)
            assertEquals("s2", ordered.last().id)
            assertEquals("s1", ordered.first().id)

            // 返回 HTML / 非 JSON → 体检失败，但记录保留、站点对象不动。
            val broken = VodSite("s3", "坏接口", api + "?broken")
            val r = VodHealthManager.probe(OkHttpClient(), broken, now = 700L)
            assertFalse(r.lastOk)
            assertEquals(1, r.consecutiveFailures)
            assertEquals(3, VodHealthManager.orderSites(listOf(site, bad, broken)).size)
        } finally {
            server.shutdown()
            VodHealthManager.clear()
        }
    }
}
