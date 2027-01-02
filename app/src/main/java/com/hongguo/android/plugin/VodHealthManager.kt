// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/*
 * 下一包（影视源稳定性升级）：手机本地活体体检 + 降权排序。
 *  - 记录每个影视站最近成功 / 失败次数、连续失败次数、平均延迟 ms、最后体检时间；
 *  - 体检：ac=list 能解析出分类 + 抽样 1 条 m3u8 检查 #EXTM3U（不执行任何 jar / spider）；
 *  - 只降权不删除：连续失败的站排到队尾并标「异常/超时」，体检通过的站按实测平均延迟升序；
 *    沙箱未完整实测、标了 unverifiedOnSandbox 的备用站先排在已验通站之后，手机端体检通过后自动升序；
 *  - 低频：启动后超过 24 小时且有网络时静默跑一次，也可在源管理里手动触发。
 * 纯排序 / 记录更新 / 持久化编解码放在 object 里，单测见 VodHealthManagerTest。
 */

data class VodHealthRecord(
    val siteId: String = "",
    val successCount: Int = 0,
    val failCount: Int = 0,
    val consecutiveFailures: Int = 0,
    val avgLatencyMs: Long = 0L,
    val lastCheckAt: Long = 0L,
    val lastOk: Boolean = false,
    val lastError: String = "",
) {
    val checked: Boolean get() = lastCheckAt > 0L
    /** 连续失败（含超时）的站：只降权，不删除。 */
    val abnormal: Boolean get() = consecutiveFailures > 0

    /** 源管理里展示的状态标签；正常 / 未体检返回 null。 */
    val statusLabel: String?
        get() = when {
            !checked || lastOk -> null
            lastError.contains("超时") -> "异常/超时"
            lastError.isBlank() -> "异常"
            else -> "异常：$lastError"
        }
}

object VodHealthManager {
    const val CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L
    const val PROBE_TIMEOUT_MS = 12_000L
    private const val PREFS = "vod_health"
    private const val KEY_RECORDS = "records"
    private const val MAX_RECORDS = 200

    private val _records = MutableStateFlow<Map<String, VodHealthRecord>>(emptyMap())
    /** 各影视站的体检记录（源管理展示 / 排序用）。 */
    val records: StateFlow<Map<String, VodHealthRecord>> = _records.asStateFlow()

    @Volatile private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        _records.value = runCatching { decode(p.getString(KEY_RECORDS, null).orEmpty()) }.getOrDefault(emptyMap())
    }

    /** 更新一条记录：成功累计平均延迟并清零连续失败；失败累计失败次数与连续失败次数。纯函数。 */
    fun applyResult(
        siteId: String,
        previous: VodHealthRecord?,
        ok: Boolean,
        latencyMs: Long,
        error: String = "",
        now: Long,
    ): VodHealthRecord {
        val p = previous?.copy(siteId = siteId) ?: VodHealthRecord(siteId = siteId)
        return if (ok) {
            val n = p.successCount + 1
            val avg = if (p.successCount == 0) latencyMs.coerceAtLeast(0L)
            else ((p.avgLatencyMs * p.successCount + latencyMs.coerceAtLeast(0L)) / n)
            p.copy(successCount = n, consecutiveFailures = 0, avgLatencyMs = avg, lastCheckAt = now, lastOk = true, lastError = "")
        } else {
            p.copy(
                failCount = p.failCount + 1,
                consecutiveFailures = p.consecutiveFailures + 1,
                lastCheckAt = now,
                lastOk = false,
                lastError = error.ifBlank { "连接失败" },
            )
        }
    }

    /**
     * 排序（稳定，只降权不删除）：体检通过（按平均延迟升序）→ 未体检的已验通站 → 未体检的待手机体检站
     * → 最近一次体检失败但未连续失败的站 → 连续失败（异常/超时）的站。同档保持原来的先后顺序。纯函数。
     */
    fun <T> order(
        items: List<T>,
        records: Map<String, VodHealthRecord>,
        idOf: (T) -> String,
        unverifiedOf: (T) -> Boolean = { false },
    ): List<T> {
        fun bucket(item: T): Int {
            val rec = records[idOf(item)]
            return when {
                rec == null -> if (unverifiedOf(item)) 2 else 1
                rec.consecutiveFailures > 0 -> 4
                rec.lastOk -> 0
                else -> 3
            }
        }
        fun latency(item: T): Long = records[idOf(item)]?.takeIf { it.lastOk }?.avgLatencyMs ?: 0L
        return items.withIndex().sortedWith(compareBy({ bucket(it.value) }, { latency(it.value) }, { it.index }))
            .map { it.value }
    }

    /** 按体检记录排序影视站（只降权、绝不删除）。 */
    fun orderSites(sites: List<VodSite>, records: Map<String, VodHealthRecord> = _records.value): List<VodSite> =
        order(sites, records, { it.id }, { it.unverifiedOnSandbox })

    /** 启动时哪些站该体检：有网络、已启用、非聚合、非爬虫，且从未体检或距上次超过 24 小时。纯函数。 */
    fun sitesToCheck(
        sites: List<VodSite>,
        records: Map<String, VodHealthRecord>,
        now: Long,
        hasNetwork: Boolean,
    ): List<VodSite> {
        if (!hasNetwork) return emptyList()
        return sites.filter { it.enabled && !it.isAggregate && !it.isSpider }.filter { site ->
            val at = records[site.id]?.lastCheckAt ?: 0L
            at <= 0L || now - at >= CHECK_INTERVAL_MS
        }
    }

    fun recordOf(siteId: String): VodHealthRecord? = _records.value[siteId]

    fun record(siteId: String, ok: Boolean, latencyMs: Long, error: String = "", now: Long = System.currentTimeMillis()): VodHealthRecord {
        var updated = VodHealthRecord()
        _records.update { map ->
            updated = applyResult(siteId, map[siteId], ok, latencyMs, error, now)
            val next = map + (siteId to updated)
            if (next.size > MAX_RECORDS) next.entries.sortedByDescending { it.value.lastCheckAt }.take(MAX_RECORDS).associate { it.key to it.value }
            else next
        }
        persist()
        return updated
    }

    fun clear() {
        _records.value = emptyMap()
        persist()
    }

    private fun persist() {
        val p = prefs ?: return
        runCatching { p.edit().putString(KEY_RECORDS, encode(_records.value)).apply() }
    }

    /** 记录表 → JSON（纯函数，便于单测）。 */
    fun encode(records: Map<String, VodHealthRecord>): String = JSONArray().apply {
        records.values.forEach { r ->
            put(JSONObject()
                .put("siteId", r.siteId)
                .put("successCount", r.successCount)
                .put("failCount", r.failCount)
                .put("consecutiveFailures", r.consecutiveFailures)
                .put("avgLatencyMs", r.avgLatencyMs)
                .put("lastCheckAt", r.lastCheckAt)
                .put("lastOk", r.lastOk)
                .put("lastError", r.lastError))
        }
    }.toString()

    /** JSON → 记录表（坏条目跳过）。纯函数。 */
    fun decode(text: String): Map<String, VodHealthRecord> {
        if (text.isBlank()) return emptyMap()
        val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, VodHealthRecord>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.optString("siteId").trim()
            if (id.isEmpty()) continue
            out[id] = VodHealthRecord(
                siteId = id,
                successCount = o.optInt("successCount", 0),
                failCount = o.optInt("failCount", 0),
                consecutiveFailures = o.optInt("consecutiveFailures", 0),
                avgLatencyMs = o.optLong("avgLatencyMs", 0L),
                lastCheckAt = o.optLong("lastCheckAt", 0L),
                lastOk = o.optBoolean("lastOk", false),
                lastError = o.optString("lastError"),
            )
        }
        return out
    }

    private fun client(base: OkHttpClient) = base.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(9, TimeUnit.SECONDS)
        .build()

    private suspend fun fetch(client: OkHttpClient, url: String): Pair<Int, String> = runInterruptible(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", KazumiRuleEngine.DEFAULT_USER_AGENT).build()
        // 系统代理（VPN / 代理）下连接失败时回退 Proxy.NO_PROXY 直连重试一次。
        DirectFallback.execute(client, request) { r -> r.code to (r.body?.string().orEmpty()) }
    }

    private fun isXml(text: String) = SourceImport.isXml(text.trim().removePrefix("\uFEFF"))

    private fun parseClasses(site: VodSite, text: String): List<VodCategory> {
        val body = text.trim().removePrefix("\uFEFF")
        return runCatching {
            if (isXml(body) || site.format == VodFormat.XML) VodXmlParser.parseClasses(body) else VodParser.parseClasses(body)
        }.getOrDefault(emptyList())
    }

    private fun parsePage(site: VodSite, text: String): VodPage {
        val body = text.trim().removePrefix("\uFEFF")
        return if (isXml(body) || site.format == VodFormat.XML) VodXmlParser.parsePage(body, site.id) else VodParser.parsePage(body, site.id)
    }

    /**
     * 体检一个影视站：`ac=list` 能解析出分类（或至少能解析出列表）→ 抽样第 1 条 → 取详情线路里第一条 m3u8 →
     * 请求它并检查 `#EXTM3U`。任何一步失败都只记录失败（降权），绝不删除站点。返回写入后的记录。
     */
    suspend fun probe(http: OkHttpClient, site: VodSite, now: Long = System.currentTimeMillis()): VodHealthRecord {
        if (site.isAggregate || site.isSpider || site.api.isBlank()) return recordOf(site.id) ?: VodHealthRecord(site.id)
        val c = client(http)
        val started = System.nanoTime()
        fun elapsedMs() = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)
        try {
            val (listCode, listBody) = fetch(c, VodParser.listUrl(site.api))
            if (listCode !in 200..299) return record(site.id, ok = false, elapsedMs(), "HTTP $listCode", now)
            val classes = parseClasses(site, listBody)
            val page = if (classes.isNotEmpty()) {
                parsePage(site, fetch(c, VodParser.categoryUrl(site.api, "", 1)).second)
            } else {
                parsePage(site, listBody)
            }
            val first = page.items.firstOrNull()
                ?: return record(site.id, ok = false, elapsedMs(), "列表为空", now)
            var roads = first.roads
            if (roads.isEmpty()) {
                val (detailCode, detailBody) = fetch(c, VodParser.detailUrl(site.api, first.id))
                if (detailCode !in 200..299) return record(site.id, ok = false, elapsedMs(), "详情 HTTP $detailCode", now)
                roads = parsePage(site, detailBody).items.firstOrNull()?.roads.orEmpty()
            }
            val m3u8 = roads.asSequence().flatMap { it.episodes.asSequence() }
                .map { it.url.trim().let { u -> if (u.startsWith("//")) "https:$u" else u } }
                .firstOrNull { it.startsWith("http") && it.substringBefore('?').substringBefore('#').lowercase().contains(".m3u8") }
                ?: return record(site.id, ok = false, elapsedMs(), "无 m3u8 样片", now)
            val (sampleCode, sampleBody) = fetch(c, m3u8)
            if (sampleCode !in 200..299) return record(site.id, ok = false, elapsedMs(), "样片 HTTP $sampleCode", now)
            val head = sampleBody.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
            if (!head.startsWith("#EXTM3U")) return record(site.id, ok = false, elapsedMs(), "m3u8 无效", now)
            return record(site.id, ok = true, elapsedMs(), "", now)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = when {
                e is SocketTimeoutException || e.message.orEmpty().contains("timeout", true) -> "超时"
                e is UnknownHostException -> "域名解析失败"
                else -> e.message?.take(40)?.ifBlank { e::class.java.simpleName } ?: e::class.java.simpleName
            }
            return record(site.id, ok = false, elapsedMs(), reason, now)
        }
    }

    /** 并发体检（最多 2 个同时，避免把手机网络打满）；超时按失败记录。返回通过数。 */
    suspend fun checkAll(
        http: OkHttpClient,
        sites: List<VodSite>,
        now: () -> Long = { System.currentTimeMillis() },
    ): Int = withContext(Dispatchers.IO) {
        if (sites.isEmpty()) return@withContext 0
        val gate = Semaphore(2)
        val results = coroutineScope {
            sites.map { site ->
                async {
                    gate.withPermit {
                        val started = System.currentTimeMillis()
                        val done = withTimeoutOrNull(PROBE_TIMEOUT_MS) { probe(http, site, now()) }
                        done ?: record(site.id, ok = false, System.currentTimeMillis() - started, "超时", now())
                    }
                }
            }.awaitAll()
        }
        return@withContext results.count { it.lastOk }
    }
}
