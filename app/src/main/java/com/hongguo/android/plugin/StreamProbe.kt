// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.BufferedSource
import java.io.IOException
import java.util.concurrent.TimeUnit

/*
 * 播放器重做包（Phase 1）· 线路首分片抢跑探测：
 * d19/d21 的线路竞速只做了一次 `Range: bytes=0-1` 可达检查（或只看地址像不像 m3u8），
 * 一个 200 的网页错误页、一个「#EXTM3U 在但首个分片 404」的死播放列表都能骗过它，
 * 结果起播转圈十秒才报错再换线。这里把「能不能真的播出第一帧」提前到竞速阶段：
 *  - m3u8 / m3u：先取播放列表文本，确认 `#EXTM3U`；主播放列表向下追一条变体子播放列表（最多 2 层）；
 *    再对首个媒体分片发 `Range: bytes=0-1` 抢跑，拿到 2xx / 416 才算这条线通；
 *  - 直链 mp4 / flv：取开头一小段，2xx 且不是网页（text/html）/ 不是坏 m3u8 就算通；
 *  - 单条线路总时限 [StreamProbe.TimeoutMs]（5 秒），并发上限 [StreamProbeParallel]（同 RoadRaceParallel），
 *    一条死线不会把别的线拖住，也不会拖到 14–20 秒。
 * 探测逻辑本身是 suspend 的纯函数（传 OkHttpClient），单测用 MockWebServer 真起 HTTP 服务验证。
 */

/** 播放列表里第一个「真的媒体」入口：主播放列表的一条变体子播放列表，或媒体播放列表的第一个分片。 */
internal data class PlaylistEntry(val url: String, val variant: Boolean)

/** 一条线路首分片探测的结果。 */
internal data class StreamProbeResult(
    val ok: Boolean,
    val elapsedMs: Long,
    val playlist: Boolean = false,
    val firstSegment: String? = null,
    val reason: String? = null,
) {
    companion object {
        fun timeout(ms: Long) = StreamProbeResult(ok = false, elapsedMs = ms, reason = "timeout")
    }
}

internal object StreamProbe {
    /** 单条线路首分片探测的总时限：m3u8 文本 + 首个变体 / 分片，最多这么久；死线不拖住其它线路。
     *  2027-01-01 紧急修复：国内蜂窝 / 高延迟 CDN 首包经常 4–6 秒，5 秒会被误判超时；放宽到 8 秒。 */
    const val TimeoutMs = 8_000L
    /** 单次连接最多等这么久（总时限更短时用总时限）。 */
    private const val ConnectMs = 4_000L
    /** 主播放列表最多向下追几层子播放列表（主 → 变体 → 分片）。 */
    private const val MaxPlaylistHops = 2
    /** 播放列表最多读这么多字节（只读到第一个可播入口就停，不整份下载 200KB+ 的媒体列表）。 */
    private const val PlaylistBytes = 128 * 1024
    /** 直链媒体只看开头这么多字节来判断是不是视频（不整段下载，不浪费流量）。 */
    private const val HeaderBytes = 16 * 1024

    private val PlaylistContentTypes = listOf("mpegurl", "x-mpegurl")

    fun looksLikePlaylistUrl(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.contains(".m3u8") || path.endsWith(".m3u")
    }

    fun isPlaylistText(text: String): Boolean = text.removePrefix("\uFEFF").trimStart().startsWith("#EXTM3U")

    /**
     * 播放列表里第一个能真的播的入口：主播放列表取第一条变体（`#EXT-X-STREAM-INF` 下一行地址，指向子播放列表），
     * 媒体播放列表取第一条分片（`#EXTINF` 后第一条非注释行）。相对地址按 [baseUrl] 解析；
     * 没有标记行时退而取第一条地址行；一条地址都没有返回 null。纯函数。
     */
    fun firstPlaylistEntry(text: String, baseUrl: String): PlaylistEntry? {
        var pending: Boolean? = null // true = 变体子播放列表，false = 媒体分片
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#")) {
                if (line.startsWith("#EXT-X-STREAM-INF")) pending = true
                else if (line.startsWith("#EXTINF")) pending = false
                continue
            }
            pending?.let { return PlaylistEntry(KazumiRuleEngine.normalizeUrl(baseUrl, line), it) }
            // 没有任何 EXT 标记就直接出现地址行（少数简陋直播源）：当分片看。
            return PlaylistEntry(KazumiRuleEngine.normalizeUrl(baseUrl, line), variant = false)
        }
        return null
    }

    /** 一次 GET 拿到的信息（只读需要的前几个字节）。 */
    private class Fetched(val code: Int, val finalUrl: String, val contentType: String?, val text: String?)

    /**
     * 探测一条播放地址：能拿到「首个媒体分片可达」才算 ok。
     * 网络错误 / 超时 / 4xx / 坏播放列表 / 网页错误页都返回 ok = false 并带上原因；不抛异常。
     */
    suspend fun probe(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Long = TimeoutMs,
    ): StreamProbeResult = withContext(Dispatchers.IO) {
        val started = System.nanoTime()
        fun elapsed() = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(0L)
        val deadline = started + timeoutMs.coerceAtLeast(1L) * 1_000_000L
        fun remainingMs(): Long = ((deadline - System.nanoTime()) / 1_000_000L).coerceAtLeast(1L)

        var playlist = looksLikePlaylistUrl(url)
        var current = url
        try {
            for (hop in 0..MaxPlaylistHops) {
                val media = !playlist
                val first = betterFetch(client, current, headers, range = null,
                    maxBytes = if (playlist) PlaylistBytes else HeaderBytes, timeoutMs = remainingMs(), playlistMode = playlist)
                    ?: return@withContext StreamProbeResult(false, elapsed(), playlist, reason = "无法连接")
                if (first.code !in 200..299) return@withContext StreamProbeResult(false, elapsed(), playlist, reason = "HTTP ${first.code}")
                val text = first.text.orEmpty()
                val textIsPlaylist = isPlaylistText(text)
                if (media && !textIsPlaylist) {
                    val type = first.contentType.orEmpty().lowercase()
                    if (PlaylistContentTypes.any { type.contains(it) }) {
                        return@withContext StreamProbeResult(false, elapsed(), true, reason = "播放列表无效")
                    }
                    if (type.contains("text/html")) return@withContext StreamProbeResult(false, elapsed(), reason = "地址返回的是网页")
                    // 直链媒体：已经拿到 2xx 和开头字节，第一个媒体分片（文件本身）可达。
                    return@withContext StreamProbeResult(true, elapsed(), playlist = false)
                }
                if (!textIsPlaylist) return@withContext StreamProbeResult(false, elapsed(), true, reason = "播放列表无效")
                val entry = firstPlaylistEntry(text, first.finalUrl)
                    ?: return@withContext StreamProbeResult(true, elapsed(), playlist = true)
                if (entry.variant && hop < MaxPlaylistHops) {
                    playlist = true
                    current = entry.url
                    continue
                }
                // 抢跑探测首个媒体分片：只要头两个字节（2xx / 416 都算可达），耗时计入 elapsed。
                // 2027-01-01 紧急修复：有些 CDN 对 Range 回 403 / 405 / 501，再不带 Range 取 1KB 试一次（只读开头，不下载整段）。
                var segment = betterFetch(client, entry.url, headers, range = "bytes=0-1", maxBytes = 16, timeoutMs = remainingMs())
                    ?: return@withContext StreamProbeResult(false, elapsed(), true, entry.url, "首分片无法连接")
                if (segment.code !in 200..299 && segment.code != 416 &&
                    (segment.code == 403 || segment.code == 405 || segment.code == 501 || segment.code == 400 || segment.code == 416)) {
                    segment = betterFetch(client, entry.url, headers, range = null, maxBytes = 1024, timeoutMs = remainingMs())
                        ?: return@withContext StreamProbeResult(false, elapsed(), true, entry.url, "首分片无法连接")
                }
                if (segment.code in 200..299 || segment.code == 416) {
                    return@withContext StreamProbeResult(true, elapsed(), playlist = true, firstSegment = entry.url)
                }
                return@withContext StreamProbeResult(false, elapsed(), true, entry.url, "首分片 HTTP ${segment.code}")
            }
            return@withContext StreamProbeResult(false, elapsed(), playlist, reason = "播放列表层数过多")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withContext StreamProbeResult(false, elapsed(), playlist, reason = e.message ?: "探测失败")
        }
    }

    /** 带总时限的一次请求；网络错误返回 null。[playlistMode] 只读开头到第一个可播入口就停（秒开，不整份下载大列表）。 */
    private fun betterFetch(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        range: String?,
        maxBytes: Int,
        timeoutMs: Long,
        playlistMode: Boolean = false,
    ): Fetched? {
        val request = try {
            val builder = Request.Builder().url(url).header("Accept", "*/*")
            if (headers.none { it.key.equals("User-Agent", true) }) builder.header("User-Agent", KazumiRuleEngine.DEFAULT_USER_AGENT)
            headers.forEach { (k, v) -> if (v.isNotBlank() && !k.equals("Accept", true)) builder.header(k, v) }
            if (range != null) builder.header("Range", range)
            builder.build()
        } catch (e: Exception) {
            return null
        }
        val tuned = try {
            client.newBuilder()
                .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .connectTimeout(minOf(timeoutMs, ConnectMs), TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build()
        } catch (e: Exception) {
            return null
        }
        val first = runProbeCall(tuned, request, range, maxBytes, playlistMode)
        if (first != null) return first
        // 系统代理 / VPN 下连接失败：换 Proxy.NO_PROXY 直连重试一次。
        val direct = DirectFallback.directOf(client)
        if (direct === client) return null
        val directTuned = try {
            direct.newBuilder()
                .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .connectTimeout(minOf(timeoutMs, ConnectMs), TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build()
        } catch (e: Exception) {
            return null
        }
        return runProbeCall(directTuned, request, range, maxBytes, playlistMode)
    }

    /** 发一次请求并读回结果；网络层失败返回 null（由调用方决定是否直连重试）。 */
    private fun runProbeCall(
        client: OkHttpClient,
        request: Request,
        range: String?,
        maxBytes: Int,
        playlistMode: Boolean,
    ): Fetched? {
        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body
                val finalUrl = response.request.url.toString()
                val bytes = when {
                    body == null || range != null -> ByteArray(0)
                    playlistMode -> readPlaylistPrefix(body.source(), maxBytes, finalUrl).toByteArray(Charsets.UTF_8)
                    else -> readAtMost(body.source(), maxBytes)
                }
                Fetched(
                    code = response.code,
                    finalUrl = finalUrl,
                    contentType = response.header("Content-Type"),
                    text = if (range == null) String(bytes, Charsets.UTF_8) else null,
                )
            }
        } catch (e: IOException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** 按行读到第一个能播的入口（主列表的变体 / 媒体列表的首个分片）就停；最多 [maxBytes]。 */
    private fun readPlaylistPrefix(source: BufferedSource, maxBytes: Int, baseUrl: String): String {
        val sb = StringBuilder()
        var total = 0
        while (total < maxBytes) {
            val line = try { source.readUtf8Line() } catch (e: IOException) { null }
            if (line == null) break
            sb.append(line).append('\n')
            total += line.length + 1
            if (line.isNotBlank() && !line.trimStart().startsWith("#") && firstPlaylistEntry(sb.toString(), baseUrl) != null) break
        }
        return sb.toString()
    }

    private fun readAtMost(source: BufferedSource, maxBytes: Int): ByteArray {
        val out = okio.Buffer()
        var remaining = maxBytes.toLong()
        while (remaining > 0) {
            val read = source.read(out, minOf(remaining, 8192L))
            if (read == -1L) break
            remaining -= read
        }
        return out.readByteArray()
    }
}

/** 一条待探测的线路：key 把结果对回线路（线路下标）。 */
internal data class ProbeTarget(val key: Int, val url: String, val headers: Map<String, String> = emptyMap())

internal sealed interface ProbeRaceOutcome {
    data class Won(val target: ProbeTarget, val result: StreamProbeResult) : ProbeRaceOutcome
    data class Lost(val results: List<Pair<ProbeTarget, StreamProbeResult>>) : ProbeRaceOutcome
}

/** 同时探测的线路数上限（与线路竞速同一并发上限）。 */
internal const val StreamProbeParallel = RoadRaceParallel

/**
 * 多线路首分片竞速（纯协程，方便单测）：最多 [parallel] 条同时探测，每条单独 [timeoutPerLineMs] 超时；
 * 谁先返回 ok 就立刻返回谁，剩下的立刻取消；死线超时 / 失败就马上补上下一条；
 * 全部失败返回 [ProbeRaceOutcome.Lost]（带每条的结果）。
 */
internal suspend fun raceProbeTargets(
    targets: List<ProbeTarget>,
    parallel: Int = StreamProbeParallel,
    timeoutPerLineMs: Long = StreamProbe.TimeoutMs,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    probe: suspend (ProbeTarget) -> StreamProbeResult,
): ProbeRaceOutcome {
    if (targets.isEmpty()) return ProbeRaceOutcome.Lost(emptyList())
    val limit = parallel.coerceAtLeast(1)
    val results = Channel<Pair<ProbeTarget, StreamProbeResult>>(Channel.UNLIMITED)
    val job = SupervisorJob()
    val scope = CoroutineScope(job + dispatcher)
    val recorded = java.util.Collections.synchronizedList(ArrayList<Pair<ProbeTarget, StreamProbeResult>>())
    var next = 0
    var running = 0

    fun startMore() {
        while (running < limit && next < targets.size) {
            val target = targets[next++]
            running++
            scope.launch {
                val result = try {
                    withTimeoutOrNull(timeoutPerLineMs) { probe(target) } ?: StreamProbeResult.timeout(timeoutPerLineMs)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    StreamProbeResult(false, 0L, reason = e.message ?: "探测失败")
                }
                results.trySend(target to result)
            }
        }
    }

    try {
        startMore()
        while (running > 0) {
            val (target, result) = results.receive()
            running--
            recorded.add(target to result)
            if (result.ok) return ProbeRaceOutcome.Won(target, result)
            startMore()
        }
        return ProbeRaceOutcome.Lost(recorded.toList())
    } finally {
        job.cancel()
        results.close()
    }
}
