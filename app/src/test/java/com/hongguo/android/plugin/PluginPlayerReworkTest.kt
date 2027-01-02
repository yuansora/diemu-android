package com.hongguo.android.plugin

import com.hongguo.android.LandscapeHorizontalGesture
import com.hongguo.android.LandscapeVerticalGesture
import com.hongguo.android.PlayerGestureSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 播放器重做包（Phase 1：并行竞速 + 首分片探测 + 播中失败秒切 / 起播预缓冲 + 切集预取 / Capy 横屏手势与控制栏）。
 * 覆盖：多线路首分片竞速选中最快者、死线自动跳过、播中失败自动切下一线且从 max(0, pos − 3000) 续播、
 * 观看记录每 5 秒 + 退出触发 + 时长统计不断链、长按 2× 不改写默认倍速、预缓冲 LoadControl 参数合理性、锁屏屏蔽手势。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PluginPlayerReworkTest {

    private fun src(path: String): String =
        listOf(File("src/main/java/com/hongguo/android/$path"), File("app/src/main/java/com/hongguo/android/$path"))
            .first { it.exists() }.readText()

    private fun http(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    // ---------------- 首分片探测（StreamProbe） ----------------

    @Test fun firstPlaylistEntryReadsVariantAndSegmentAndResolvesRelative() {
        val media = "#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:10.0,\nseg0.ts?token=1\n#EXTINF:10.0,\nseg1.ts\n"
        val seg = StreamProbe.firstPlaylistEntry(media, "http://h.invalid/video/play.m3u8")!!
        assertEquals("http://h.invalid/video/seg0.ts?token=1", seg.url)
        assertFalse(seg.variant)

        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\nlow/index.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=2000000\nhigh/index.m3u8\n"
        val varEntry = StreamProbe.firstPlaylistEntry(master, "http://h.invalid/master.m3u8")!!
        assertEquals("http://h.invalid/low/index.m3u8", varEntry.url)
        assertTrue(varEntry.variant)

        val noMarkers = "#EXTM3U\nfirst.ts\nsecond.ts\n"
        assertEquals("http://h.invalid/first.ts", StreamProbe.firstPlaylistEntry(noMarkers, "http://h.invalid/live.m3u8")?.url)
        assertNull(StreamProbe.firstPlaylistEntry("#EXTM3U\n", "http://h.invalid/empty.m3u8"))
        assertTrue(StreamProbe.isPlaylistText("\uFEFF  #EXTM3U\n#EXTINF:1,"))
        assertFalse(StreamProbe.isPlaylistText("<html>#EXTM3U</html>"))
    }

    @Test fun probeFollowsMediaPlaylistToFirstSegmentAndSendsRange() = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/play.m3u8" -> MockResponse().setResponseCode(200).setHeader("Content-Type", "application/vnd.apple.mpegurl")
                    .setBody("#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:10.0,\nseg0.ts?token=1\n#EXTINF:10.0,\nseg1.ts\n#EXT-X-ENDLIST\n")
                "/seg0.ts?token=1" -> {
                    assertEquals("bytes=0-1", request.getHeader("Range"))
                    MockResponse().setResponseCode(206).setBody("ab")
                }
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        val client = http()
        try {
            val url = server.url("/play.m3u8").toString()
            val result = StreamProbe.probe(client, url)
            assertTrue("首个分片可达应判定通过", result.ok)
            assertTrue(result.playlist)
            assertEquals(server.url("/seg0.ts?token=1").toString(), result.firstSegment)
            // 第一条请求播放列表文本，第二条抢跑探测首个分片（Range 只取 2 字节）。
            assertEquals("/play.m3u8", server.takeRequest().path)
            assertEquals("/seg0.ts?token=1", server.takeRequest().path)
        } finally {
            server.shutdown(); client.dispatcher.executorService.shutdown()
        }
    }

    @Test fun probeFollowsMasterPlaylistToVariantThenFirstSegment() = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/master.m3u8" -> MockResponse().setBody("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1280000,RESOLUTION=1280x720\nlow/index.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=2560000\nhigh/index.m3u8\n")
                "/low/index.m3u8" -> MockResponse().setBody("#EXTM3U\n#EXT-X-TARGETDURATION:5\n#EXTINF:5,\nseg-0.ts\n#EXTINF:5,\nseg-1.ts\n")
                "/low/seg-0.ts" -> MockResponse().setResponseCode(206).setBody("ab")
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        val client = http()
        try {
            val result = StreamProbe.probe(client, server.url("/master.m3u8").toString())
            assertTrue(result.ok)
            assertTrue(result.playlist)
            assertEquals(server.url("/low/seg-0.ts").toString(), result.firstSegment)
        } finally {
            server.shutdown(); client.dispatcher.executorService.shutdown()
        }
    }

    @Test fun probeRejectsPlaylistWhoseFirstSegmentIsDeadAndHttpErrors() = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/dead-seg.m3u8" -> MockResponse().setBody("#EXTM3U\n#EXTINF:5,\nmissing.ts\n")
                "/missing.ts" -> MockResponse().setResponseCode(404)
                "/forbidden.m3u8" -> MockResponse().setResponseCode(403)
                "/html.m3u8" -> MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html").setBody("<html>blocked</html>")
                "/fake.mp4" -> MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html").setBody("<html>blocked</html>")
                "/real.mp4" -> MockResponse().setResponseCode(200).setHeader("Content-Type", "video/mp4").setBody("....ftypmp42")
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        val client = http()
        try {
            val deadSeg = StreamProbe.probe(client, server.url("/dead-seg.m3u8").toString())
            assertFalse("#EXTM3U 在但首个分片 404 不算通", deadSeg.ok)
            assertTrue(deadSeg.reason.orEmpty().contains("首分片 HTTP 404"))
            assertEquals(server.url("/missing.ts").toString(), deadSeg.firstSegment)

            assertFalse(StreamProbe.probe(client, server.url("/forbidden.m3u8").toString()).ok)
            assertFalse("网页错误页不算有效播放列表", StreamProbe.probe(client, server.url("/html.m3u8").toString()).ok)
            assertFalse("直链返回网页错误页不算通", StreamProbe.probe(client, server.url("/fake.mp4").toString()).ok)

            val real = StreamProbe.probe(client, server.url("/real.mp4").toString())
            assertTrue("直链视频 2xx 即通", real.ok)
            assertFalse(real.playlist)
        } finally {
            server.shutdown(); client.dispatcher.executorService.shutdown()
        }
    }

    // ---------------- 2027-01-01 紧急修复：预检误杀 / 超时不能把能播的线路判死 ----------------

    @Test fun rootRelativeAndRelativeSubPlaylistEntriesResolveCorrectly() {
        val base = "https://vod1.maowushi.com/20261122/AuMaqVX5/index.m3u8"
        // 360资源的主播放列表用根相对地址（/2026.../2647kb/hls/index.m3u8）。
        val root = StreamProbe.firstPlaylistEntry("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2647000\n/20261122/AuMaqVX5/2647kb/hls/index.m3u8\n", base)
        assertTrue(root!!.variant)
        assertEquals("https://vod1.maowushi.com/20261122/AuMaqVX5/2647kb/hls/index.m3u8", root.url)
        // 相对路径（2000k/hls/index.m3u8）按播放列表所在目录解析。
        val relative = StreamProbe.firstPlaylistEntry("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2000000\n2000k/hls/index.m3u8\n", base)
        assertTrue(relative!!.variant)
        assertEquals("https://vod1.maowushi.com/20261122/AuMaqVX5/2000k/hls/index.m3u8", relative.url)
        // 媒体列表首分片：根相对 / 相对都解析成绝对地址。
        val media = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:2.24,\n/20261122/AuMaqVX5/2647kb/hls/TJgXe73O.ts\n"
        assertEquals("https://vod1.maowushi.com/20261122/AuMaqVX5/2647kb/hls/TJgXe73O.ts",
            StreamProbe.firstPlaylistEntry(media, root.url)!!.url)
        val relativeSeg = StreamProbe.firstPlaylistEntry("#EXTM3U\n#EXTINF:2,\nseg-a.ts\n", root.url)
        assertEquals("https://vod1.maowushi.com/20261122/AuMaqVX5/2647kb/hls/seg-a.ts", relativeSeg!!.url)
    }

    @Test fun rangeRejectedWith405Or403FallsBackToPlainGetAndStaysPlayable() = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/play.m3u8" -> MockResponse().setBody("#EXTM3U\n#EXTINF:5,\nseg0.ts\n#EXT-X-ENDLIST\n")
                "/seg0.ts" -> if (request.getHeader("Range") != null) MockResponse().setResponseCode(405)
                else MockResponse().setResponseCode(200).setBody("\u0000\u0000ftyp")
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        val client = http()
        try {
            val result = StreamProbe.probe(client, server.url("/play.m3u8").toString())
            assertTrue("Range 405 后应改用普通 GET 再试，不能把能播的线路判死：${result.reason}", result.ok)
            assertTrue(result.playlist)
            // 第一次带 Range 被 405 拒，第二次不带 Range 成功。
            assertEquals("/play.m3u8", server.takeRequest().path)
            val firstSeg = server.takeRequest()
            assertEquals("/seg0.ts", firstSeg.path)
            assertEquals("bytes=0-1", firstSeg.getHeader("Range"))
            val retry = server.takeRequest()
            assertEquals("/seg0.ts", retry.path)
            assertNull(retry.getHeader("Range"))
        } finally { server.shutdown(); client.dispatcher.executorService.shutdown() }
    }

    @Test fun streamProbeTimeoutIsRelaxedForSlowMobileCdn() {
        assertEquals("国内蜂窝 CDN 首包慢，单线总时限放宽到 8 秒", 8_000L, StreamProbe.TimeoutMs)
    }

    @Test fun timedOutOrRejectedLinesAreStillPromotedForDirectPlayback() = runBlocking {
        // 1) 探测超时：返回 ok = false（reason = timeout），调用方把它当未验证候选而不是判死。
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = MockResponse()
                .setHeadersDelay(2_000, TimeUnit.MILLISECONDS)
                .setBody("#EXTM3U\n#EXTINF:5,\nseg0.ts\n")
        }
        server.start()
        val client = http()
        try {
            val timedOut = StreamProbe.probe(client, server.url("/slow.m3u8").toString(), timeoutMs = 200)
            assertFalse("超时的线路探测失败，但调用方会保留为未验证候选", timedOut.ok)
            assertTrue("要带上失败原因，不能当成功", !timedOut.reason.isNullOrBlank())
        } finally { server.shutdown(); client.dispatcher.executorService.shutdown() }

        // 2) 所有线预检失败 → RoadRace 里记 unverified；宽限后 force 也能先播第一条未验证地址；播放后不再重复挑线。
        val race = RoadRace(listOf(0 to 0, 1 to 0))
        race.softFail(0, "https://cdn.invalid/a.m3u8")
        race.softFail(1, "https://cdn.invalid/b.m3u8")
        assertTrue(race.winner == null && race.unverified.size == 2)
        val picked = race.promoteUnverified(force = true)
        assertEquals(0 to "https://cdn.invalid/a.m3u8", picked)
        assertEquals(0, race.winner)
        assertNull(race.promoteUnverified(force = true))
        // promoteUnverified 已设 winner 时 playResolved(alreadyWon=true) 直接起播；再调 win() 会被拦截（这正是要避开 alreadyWon 的旧坑）。
        assertFalse(race.win(0))
        assertTrue(race.hasMore)
        // 播中出错：把这条记为失败，还有别的线可以换（另一条未验证线路马上被 promote 起播）。
        assertTrue(race.dropWinner())
        assertNull(race.winner)
        // 它还在 unverified 里：不用重新探测，直接 promote 回来接着播（force = true 同样适用）。
        assertEquals(1 to "https://cdn.invalid/b.m3u8", race.promoteUnverified())
        assertEquals(1, race.winner)
    }

    @Test fun vodParserSplitsDollarTripleAndPrefersDirectM3u8Road() {
        // 红牛资源：hnyun 是网页播放页，hnm3u8 是直链；拆分 $$$ 后直链线路排前面。
        val hongniu = "第01集\$https://hn.bfvvs.com/play/lej2mZze#第02集\$https://hn.bfvvs.com/play/lej2mZzc\$\$\$第01集\$https://hn.bfvvs.com/play/lej2mZze/index.m3u8#第02集\$https://hn.bfvvs.com/play/lej2mZzc/index.m3u8"
        val roads = VodParser.parseRoads("hnyun\$\$\$hnm3u8", hongniu)
        assertEquals(2, roads.size)
        assertEquals("hnm3u8", roads[0].name)
        assertEquals(2, roads[0].episodes.size)
        assertTrue(roads[0].episodes.all { VodParser.looksLikeMediaUrl(it.url) })
        assertEquals("hnyun", roads[1].name)
        assertFalse(VodParser.looksLikeMediaUrl(roads[1].episodes[0].url))
        // 如意资源：rym3u8 直链 + ruyi 网页分享，直链排第一；$$$ 后的第二个线路不能丢。
        val ruyi = VodParser.parseRoads("rym3u8\$\$\$ruyi", "HD中字\$https://svip.ryiplay19.com/20260628/4866_bb5b88bc/index.m3u8\$\$\$HD中字\$https://svip.ryiplay19.com/share/d403137434343677b98efc88cbd5493d")
        assertEquals(listOf("rym3u8", "ruyi"), ruyi.map { it.name })
        assertTrue(VodParser.looksLikeMediaUrl(ruyi[0].episodes[0].url))
        // sortDirect=false 时保留接口原始线路顺序（爬虫线路用）。
        val original = VodParser.parseRoads("hnyun\$\$\$hnm3u8", hongniu, sortDirect = false)
        assertEquals(listOf("hnyun", "hnm3u8"), original.map { it.name })
    }

    // ---------------- 多线路竞速（raceProbeTargets） ----------------

    @Test fun fastestReachableLineWinsTheRace() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val targets = listOf(ProbeTarget(0, "dead"), ProbeTarget(1, "bad"), ProbeTarget(2, "good"), ProbeTarget(3, "slow-ok"))
        val outcome = raceProbeTargets(targets, parallel = 3, timeoutPerLineMs = 500, dispatcher = dispatcher) { t ->
            when (t.key) {
                0 -> { delay(10_000); StreamProbeResult(true, 10_000) } // 死线：一直不回
                1 -> { delay(20); StreamProbeResult(false, 20, reason = "HTTP 404") }
                2 -> { delay(60); StreamProbeResult(true, 60) }
                else -> { delay(400); StreamProbeResult(true, 400) }
            }
        }
        assertTrue(outcome is ProbeRaceOutcome.Won)
        val won = outcome as ProbeRaceOutcome.Won
        assertEquals("谁先通就立刻用谁", 2, won.target.key)
        assertEquals(60L, won.result.elapsedMs)
    }

    @Test fun deadLineIsSkippedAndNextLineTakesOverAtTheConcurrencyCap() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val started = ArrayList<Int>()
        val outcome = raceProbeTargets(listOf(ProbeTarget(0, "dead"), ProbeTarget(1, "good")), parallel = 1, timeoutPerLineMs = 200,
            dispatcher = dispatcher) { t ->
            synchronized(started) { started.add(t.key) }
            if (t.key == 0) { delay(5_000); StreamProbeResult(true, 5_000) } else { delay(10); StreamProbeResult(true, 10) }
        }
        assertEquals(1, (outcome as ProbeRaceOutcome.Won).target.key)
        assertEquals("死线超时后才补上下一条", listOf(0, 1), started)
    }

    @Test fun raceNeverRunsMoreThanParallelProbesAndReportsEveryFailure() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val outcome = raceProbeTargets((0 until 7).map { ProbeTarget(it, "u$it") }, parallel = 3, timeoutPerLineMs = 1_000, dispatcher = dispatcher) { t ->
            val now = active.incrementAndGet()
            peak.updateAndGet { maxOf(it, now) }
            try {
                if (t.key == 0) delay(5_000) else delay(50) // 0 号是死线，靠单线超时收尾
                StreamProbeResult(false, 50, reason = if (t.key == 0) "never" else "HTTP 500")
            } finally {
                active.decrementAndGet()
            }
        }
        val lost = outcome as ProbeRaceOutcome.Lost
        assertTrue("并发不得超过上限 3（实际峰值 ${peak.get()}）", peak.get() <= 3)
        assertEquals(7, lost.results.size)
        assertEquals("timeout", lost.results.first { it.first.key == 0 }.second.reason)
        assertEquals("HTTP 500", lost.results.first { it.first.key == 3 }.second.reason)
    }

    @Test fun realServersRacePicksFastLineAndSkipsDeadOne() = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/dead.m3u8" -> MockResponse().setResponseCode(404)
                "/slow.m3u8" -> MockResponse().setHeadersDelay(700, TimeUnit.MILLISECONDS)
                    .setBody("#EXTM3U\n#EXTINF:5,\nslow.ts\n")
                "/slow.ts" -> MockResponse().setResponseCode(206).setBody("ab")
                "/fast.m3u8" -> MockResponse().setBody("#EXTM3U\n#EXTINF:5,\nfast.ts\n")
                "/fast.ts" -> MockResponse().setResponseCode(206).setBody("ab")
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        val client = http()
        try {
            val targets = listOf(
                ProbeTarget(0, server.url("/dead.m3u8").toString()),
                ProbeTarget(1, server.url("/slow.m3u8").toString()),
                ProbeTarget(2, server.url("/fast.m3u8").toString()),
            )
            val outcome = raceProbeTargets(targets, timeoutPerLineMs = 3_000) { StreamProbe.probe(client, it.url, it.headers) }
            assertTrue(outcome is ProbeRaceOutcome.Won)
            val won = outcome as ProbeRaceOutcome.Won
            assertEquals(2, won.target.key)
            assertTrue(won.result.ok)
            assertEquals(server.url("/fast.ts").toString(), won.result.firstSegment)
        } finally {
            server.shutdown(); client.dispatcher.executorService.shutdown()
        }
    }

    // ---------------- 播中失败自动换线 + (pos − 3000) 续播 ----------------

    @Test fun midPlayFailureDropsWinnerAndResumesThreeSecondsBack() {
        val race = RoadRace(listOf(0 to 0, 1 to 0, 2 to 0))
        assertTrue(race.win(1))
        assertTrue("还有其它线路，播中失败可以换", race.hasMore)
        val pos = 42_500L
        // 播中失败：严格 (当前位置 − 3 秒)，不小于 0。
        assertEquals(39_500L, failoverResumeMs(pos))
        assertEquals(0L, failoverResumeMs(2_500L))
        assertEquals(0L, failoverResumeMs(0L))
        assertEquals(0L, failoverResumeMs(-100L))
        assertTrue(race.dropWinner())
        assertEquals("被换掉的线路记下来，用于轻提示", 1, race.switchedFrom)
        assertNull(race.winner)
        assertFalse("刚失败的线路不会再被探测", race.probing().any { it.first == 1 })
        // 下一条可用线路胜出，起播位置就是上面算出的 pos − 3000。
        val next = race.probing().first()
        assertTrue(next.first != 1)
        assertTrue(race.win(next.first))
        assertEquals(next.first, race.winner)
    }

    @Test fun deadLineIsMarkedFailedAndSkippedByTheRace() {
        val race = RoadRace(listOf(0 to 0, 1 to 0, 2 to 0))
        race.fail(0)
        val probing = race.probing()
        assertEquals(listOf(1, 2), probing.map { it.first })
        assertFalse(race.exhausted)
        race.fail(1); race.fail(2)
        assertTrue(race.exhausted)
        // 只有一条线路：失败就是真的没得换了。
        val single = RoadRace(listOf(0 to 0))
        single.win(0)
        assertFalse(single.hasMore)
        assertFalse(single.dropWinner())
    }

    @Test fun autoSwitchAndResumeRuleAreWiredIntoBothPlayers() {
        for (file in listOf("plugin/PluginPlayerScreens.kt", "plugin/VodScreens.kt")) {
            val text = src(file)
            assertTrue("$file 播中失败要按 (pos − 3 秒) 续播", text.contains("failoverResumeMs(pos)"))
            assertTrue("$file 卡顿换线用统一的 8 秒阈值", text.contains("delay(PluginStallFailoverMs)"))
            assertTrue("$file 换线给轻提示", text.contains("已自动切换至"))
            assertTrue("$file 用首分片探测", text.contains("StreamProbe.probe("))
            assertFalse("$file 不该再回到只测 2 字节的旧预检", text.contains("repo.probeMedia("))
        }
        // promoteUnverified 已自己把 winner 设好：之后起播不能再去调 win（否则永远放不出来）。
        assertTrue(src("plugin/VodScreens.kt").contains("playResolved(road, ep, url, softHeaders[road].orEmpty(), true)"))
        assertTrue(src("plugin/PluginPlayerScreens.kt").contains("playResolved(road, ep, url, true)"))
    }

    // ---------------- 观看记录（每 5 秒 + 退出）+ 观看时长统计不断链 ----------------

    @Test fun watchRecordsEveryFiveSecondsAndOnExitAndWatchTimeStatsStayWired() {
        val anime = src("plugin/PluginPlayerScreens.kt")
        val vod = src("plugin/VodScreens.kt")
        for ((name, text) in listOf("anime" to anime, "vod" to vod)) {
            assertTrue("$name 每 5 秒记一次进度", text.contains("delay(5_000)"))
            assertTrue("$name 播放中计时才记", text.contains("if (player.isPlaying)"))
            assertTrue("$name 退出播放器（onDispose）必记一次", Regex("DisposableEffect\\(episodeKey\\)\\s*\\{\\s*onDispose\\s*\\{\\s*[\\s\\S]{0,260}player\\.currentPosition > 0").containsMatchIn(text))
            assertTrue("$name 观看时长统计接线", text.contains("WatchTimeEffect(model, player)"))
        }
        assertTrue(anime.contains("repo.recordAnimeProgress(currentReq, player.currentPosition"))
        assertTrue(anime.contains("repo.recordAnimeProgress(r, player.currentPosition"))
        assertTrue(vod.contains("repo.recordProgress(currentReq, player.currentPosition"))
        assertTrue(vod.contains("repo.recordProgress(req, player.currentPosition"))
        // 观看时长统计本身：WatchTimeBinding 仍在绑定播放器的播放状态。
        assertTrue(anime.contains("WatchTimeBinding(model.watchTimeTracker, player, lifecycle)"))
        // 换线 / 续播仍走「作品 + 集」的跨源进度表。
        assertTrue(vod.contains("EpisodeProgress.resumeAt(req.item.name"))
        assertTrue(anime.contains("EpisodeProgress.resumeAt(req.item.name"))
    }

    // ---------------- 长按 2.0× 不改写默认倍速 ----------------

    @Test fun longPressHoldSpeedNeverRewritesSavedDefaultSpeed() {
        val persisted = ArrayList<Float>()
        val state = PluginSpeedState(1.25f) { persisted.add(it) }
        assertEquals(1.25f, state.effective)

        state.hold(true)
        assertEquals("长按临时 2.0×", 2.0f, state.effective)
        assertEquals("保存的默认倍速不变", 1.25f, state.saved)
        assertTrue("长按不写盘", persisted.isEmpty())

        state.hold(false)
        assertEquals("松手立刻恢复默认倍速", 1.25f, state.effective)
        assertTrue(persisted.isEmpty())

        assertTrue("只有倍速菜单能改默认倍速", state.choose(1.5f))
        assertEquals(1.5f, state.saved)
        assertEquals(1.5f, state.effective)
        assertEquals(listOf(1.5f), persisted)
        assertFalse(state.choose(9.9f))
        assertEquals(1.5f, state.saved)
        assertEquals(1f, normalizePluginSavedSpeed(0.3f))
        assertEquals(2.0f, pluginEffectiveSpeed(1f, holding = true))
        assertEquals(1f, pluginEffectiveSpeed(1f, holding = false))
    }

    @Test fun holdSpeedCapsuleAndWiringUseTemporarySpeedOnly() {
        val player = src("plugin/PluginLandscapePlayer.kt")
        assertTrue(player.contains("\"\${PluginHoldSpeed}× 快进中\""))
        assertTrue(player.contains("player.playbackParameters = PlaybackParameters(speed.effective)"))
        assertTrue(player.contains("speed.hold(h && gesturesOn && player.isPlaying)"))
        assertTrue(player.contains("speed.choose(it)"))
        // 不再有「松手写死回 1×」的旧写法（那会把用户选的默认倍速吞掉）。
        assertFalse(player.contains("PlaybackParameters(if (holding) holdSpeed else 1f)"))
        assertFalse(player.contains("左右滑动调整"))
    }

    // ---------------- 起播预缓冲（LoadControl）+ 切集预取 ----------------

    @Test fun loadControlIsTunedForFastStartAndGenerousAheadBuffer() {
        val (min, max, playback, rebuffer) = PluginBufferConfig.durations().toList()
        assertEquals(12_000, min)
        assertEquals(60_000, max)
        assertEquals(800, playback)
        assertEquals(1_500, rebuffer)
        assertTrue("起播 ≤ 1 秒", playback <= 1_000)
        assertTrue("卡顿恢复 1–2 秒", rebuffer in (playback + 1)..2_000)
        assertTrue("出画后积极往后缓：最大缓冲 ≥ 45 秒", max >= 45_000)
        assertTrue("最小缓冲 8–20 秒：抖一下不马上卡", min in 8_000..20_000 && min < max)
        // ExoPlayer DefaultLoadControl 的硬约束。
        assertTrue(playback <= rebuffer && rebuffer <= min && min <= max)
        // 播放器真的用这份配置建 LoadControl。
        val source = src("plugin/PluginPlayer.kt")
        assertTrue(source.contains("createPluginPlayer(context: Context): ExoPlayer = createVideoPlayer(context, PluginBufferConfig.loadControl())"))
        assertTrue(source.contains(".setPrioritizeTimeOverSizeThresholds(true)"))
    }

    @Test fun nextEpisodePrefetchRespectsPreloadSwitchAndExpires() {
        PluginPrefetch.clear()
        try {
            PluginPrefetch.put("某部作品", "第01集", 24, PrefetchedEpisode(1, 0, "https://cdn.invalid/a.m3u8", atMs = 1_000))
            // 集名规整后同键（第01集 == 第1集）。
            assertEquals("https://cdn.invalid/a.m3u8", PluginPrefetch.take("某部作品", "第1集", 24, nowMs = 2_000)?.url)
            assertNull("用过即删", PluginPrefetch.take("某部作品", "第1集", 24, nowMs = 3_000))

            PluginPrefetch.put("某部作品", "第2集", 24, PrefetchedEpisode(1, 1, "https://cdn.invalid/b.m3u8", atMs = 1_000))
            assertNull("过期作废（签名地址会失效）", PluginPrefetch.peek("某部作品", "第2集", 24, nowMs = 1_000 + PluginPrefetch.TtlMs + 1))
        } finally {
            PluginPrefetch.clear()
        }
        val vod = src("plugin/VodScreens.kt")
        assertTrue("尊重「下一集预加载」开关", vod.contains("if (!preloadNext || prefetchAttempted || nextEpisode == null) return@LaunchedEffect"))
        assertTrue("当前集稳定播放后才预取", vod.contains("if (!playback.playing || playback.buffering || race.winner == null) return@LaunchedEffect"))
        assertTrue("预取结果切集时直接用", vod.contains("val hit = PluginPrefetch.take(req.item.name, epName, count)"))
        val plugin = src("plugin/PluginPlayer.kt")
        assertTrue("只订阅 preloadNext 开关", plugin.contains("model.state.map { it.preloadNext }.distinctUntilChanged()"))
    }

    // ---------------- 锁屏 / 面板屏蔽手势 ----------------

    @Test fun lockBlocksDragDoubleTapHoldAndBrightnessVolumeGestures() {
        val settings = PlayerGestureSettings()
        assertFalse(pluginGesturesEnabled(locked = true, panelVisible = false))
        assertFalse(pluginGesturesEnabled(locked = false, panelVisible = true))
        assertTrue(pluginGesturesEnabled(locked = false, panelVisible = false))
        assertNull("锁屏时不接任何横屏手势", pluginGestureSettingsFor(settings, locked = true, panelVisible = false))
        assertNull("面板打开时不接任何横屏手势", pluginGestureSettingsFor(settings, locked = false, panelVisible = true))

        val unlocked = pluginGestureSettingsFor(settings, locked = false, panelVisible = false)!!
        assertEquals("左三分之一竖滑 = 亮度", LandscapeVerticalGesture.BRIGHTNESS, unlocked.leftVertical)
        assertEquals("右三分之一竖滑 = 音量", LandscapeVerticalGesture.VOLUME, unlocked.rightVertical)
        assertEquals("横滑 = 调进度", LandscapeHorizontalGesture.SEEK, unlocked.horizontal)
        assertEquals("中间竖滑（红果是切集）在插件播放器里关掉", LandscapeVerticalGesture.NONE, unlocked.middleVertical)

        val player = src("plugin/PluginLandscapePlayer.kt")
        for (panel in PluginPlayerPanel.entries.filterNot { it == PluginPlayerPanel.NONE }) {
            assertFalse("$panel 打开时不应响应视频拖动", pluginGesturesEnabled(false, false, panel))
        }
        assertTrue(player.contains("val gesturesOn = pluginGesturesEnabled(locked, panelVisible, openPanel)"))
        assertTrue(player.contains("landscapeGestures = pluginGestureSettingsFor(gestureSettings, locked, panelVisible)"))
        assertTrue(player.contains("onSeekDrag = if (gesturesOn)"))
        assertTrue(player.contains("onDoubleTap = if (gesturesOn)"))
        assertTrue(player.contains("onHoldSpeedChange = { h -> speed.hold(h && gesturesOn && player.isPlaying) }"))
        assertTrue(player.contains("onLandscapeVerticalDrag = if (gesturesOn) verticalDrag else null"))
        // 锁定时只留一个半透明解锁钮；第 5 波：右上角重复的锁屏钮已移除，只保留左边缘一枚。
        assertTrue(player.contains("AnimatedVisibility(locked && lockRevealed > 0"))
        assertTrue(player.contains("LockButton(locked = false, Modifier.align(Alignment.CenterStart))"))
        assertFalse("右上角不再重复放锁屏图标", player.contains("IconButton(onClick = { locked = true; lastTouch = System.nanoTime() }"))
        assertTrue(player.contains("if (locked) lockRevealed++ else onBack()"))
        // 第 5 波：亮度 / 音量 HUD 用轻薄单行胶囊放偏上，不挡画面中央。
        assertTrue(player.contains("PlayerGestureHud(kind, level, compact = true"))
        assertTrue(player.contains("Alignment.TopCenter").not().not())
    }

    @Test fun capyChromeHasTopRoadsLockAndBottomNextSpeedPanel() {
        val player = src("plugin/PluginLandscapePlayer.kt")
        listOf(
            "plugin_player_roads", "plugin_player_lock", "plugin_player_play_pause", "plugin_player_next",
            "plugin_player_speed", "plugin_player_episodes", "plugin_player_hold_speed", "plugin_player_gesture_hud",
            "plugin_player_time", "plugin_player_duration", "plugin_player_speed_picker", "plugin_player_roads_picker",
        ).forEach { assertTrue("缺少 $it", player.contains("\"$it\"")) }
        // 双击左右 ±10 秒（DoubleTapSeekAccumulator 默认 10 秒）+ 横滑进度预览 + 亮度音量 HUD。
        assertTrue(player.contains("DoubleTapAction.REWIND -> step(false)"))
        assertTrue(player.contains("DoubleTapAction.FORWARD -> step(true)"))
        assertTrue(player.contains("dragSeekTarget(from, duration, fraction)"))
        assertTrue(player.contains("PlayerGestureHud(kind, level"))
        // 两个播放页都接上了新底栏 / 顶栏 / 倍速 / 手势。
        for (file in listOf("plugin/PluginPlayerScreens.kt", "plugin/VodScreens.kt")) {
            val text = src(file)
            assertTrue("$file 接倍速状态", text.contains("speedState = speedState"))
            assertTrue("$file 接手势设置", text.contains("gestureSettings = gestureSettings"))
            assertTrue("$file 接下一集", text.contains("onNext = if (req.episode + 1 < roadEpisodes.size)"))
            assertTrue("$file 接线路切换", text.contains("onSelectRoad = "))
            assertTrue("$file 接选集抽屉", text.contains("onOpenPanel = { panelOpen = true }"))
        }
    }
}
