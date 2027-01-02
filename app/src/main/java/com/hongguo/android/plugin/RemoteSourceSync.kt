// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONArray

/*
 * 下一包（影视源稳定性升级）：远端公开多仓同步。
 *  - 用户可以在「源管理」里配置 / 订阅一个或多个公开 TVBox 配置（单仓 / 多仓）或苹果CMS JSON 列表 URL；
 *  - 启动时距离上次同步超过 24 小时且有网络：「静默」拉取新站点并合并进影视接口列表；
 *  - 合并规则：只追加新站点（按接口地址去重），绝不覆盖、改写、删除用户自己添加的源，也绝不改动已有的启用 / 停用开关
 *    （同名接口已存在就直接跳过，保留用户原来的站点和开关）；
 *  - 只接受可直接请求的苹果CMS JSON / XML 接口（TVBox type 0 / 1）；不自动拉取、不解析、不执行任何 jar / spider
 *    （Python / JS / 远程爬虫一律跳过）。
 * 纯解析 / 合并函数便于单测，见 RemoteSourceSyncTest。
 */

object RemoteSourceSync {
    const val SYNC_INTERVAL_MS = 24 * 60 * 60 * 1000L
    const val ORIGIN_PREFIX = "远端订阅 · "
    private const val PREFS = "remote_sources"
    private const val KEY_URLS = "urls"
    private const val KEY_LAST_SYNC = "last_sync"
    private const val KEY_LAST_RESULT = "last_result"
    private const val MAX_URLS = 20
    const val MAX_REPOS = 8

    /** 一次同步的结果：[errors] = 读取失败的订阅 / 仓库说明。 */
    data class SyncReport(
        val added: Int = 0,
        val errors: List<String> = emptyList(),
    ) {
        val summary: String
            get() = when {
                added > 0 && errors.isNotEmpty() -> "已合并 $added 个新站点（${errors.size} 个订阅读取失败）"
                added > 0 -> "已合并 $added 个新站点"
                errors.isNotEmpty() -> "同步失败：${errors.first()}"
                else -> "没有发现新站点"
            }
    }

    @Volatile private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun urls(): List<String> {
        val text = prefs?.getString(KEY_URLS, null).orEmpty()
        if (text.isBlank()) return emptyList()
        val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { array.optString(it).trim().takeIf { u -> u.startsWith("http://") || u.startsWith("https://") } }
    }

    /** 添加一个订阅地址；只接受 http(s)，重复的不加。返回是否新加。 */
    fun addUrl(url: String): Boolean {
        val clean = url.trim()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return false
        val current = urls()
        if (clean in current || current.size >= MAX_URLS) return false
        saveUrls(current + clean)
        return true
    }

    fun removeUrl(url: String) {
        saveUrls(urls().filterNot { it == url.trim() })
    }

    private fun saveUrls(list: List<String>) {
        val p = prefs ?: return
        p.edit().putString(KEY_URLS, JSONArray(list).toString()).apply()
    }

    fun lastSyncAt(): Long = prefs?.getLong(KEY_LAST_SYNC, 0L) ?: 0L

    fun lastResult(): String = prefs?.getString(KEY_LAST_RESULT, "").orEmpty()

    fun markSynced(now: Long, summary: String) {
        prefs?.edit()?.putLong(KEY_LAST_SYNC, now)?.putString(KEY_LAST_RESULT, summary)?.apply()
    }

    /** 是否该自动同步：有网络，且从未同步或距上次同步 ≥ 24 小时。纯函数。 */
    fun shouldSync(lastSyncAt: Long, now: Long, hasNetwork: Boolean): Boolean =
        hasNetwork && (lastSyncAt <= 0L || now - lastSyncAt >= SYNC_INTERVAL_MS)

    fun hasNetwork(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** 一份订阅内容解析结果：直接可用的站点候选 + 可继续拉取的仓库地址（多仓）。 */
    data class SubscriptionContent(
        val candidates: List<SourceCandidate> = emptyList(),
        val repos: List<Pair<String, String>> = emptyList(),
    )

    /**
     * 只保留可直接请求的苹果CMS JSON / XML 站点（TVBox type 0 / 1）；
     * 任何 jar / spider / Python / JS / 远程爬虫、非 http(s) 地址一律丢弃。纯函数。
     */
    fun syncableCandidates(candidates: List<SourceCandidate>): List<SourceCandidate> {
        val seen = HashSet<String>()
        return candidates.filter { c ->
            val api = c.api.trim()
            c.supported && !c.isSpider && (c.type == 0 || c.type == 1) &&
                (api.startsWith("http://") || api.startsWith("https://")) &&
                !api.startsWith("csp_") && c.jar.isBlank() && c.spiderApi.isBlank() &&
                seen.add(api)
        }
    }

    /**
     * 解析一个订阅地址返回的文本：
     *  - TVBox 单仓（sites）→ 站点候选；
     *  - TVBox 多仓（urls / storeHouse）→ 仓库地址（由调用方再拉一层，最多 [MAX_REPOS] 个）；
     *  - 直接是苹果CMS JSON / XML 接口的返回 → 把这个地址本身当作一个站点候选；
     *  - 其他（规则 / 网页 / 加密配置）→ 空。
     * 纯函数（不联网）。
     */
    fun parseSubscription(url: String, text: String, maxRepos: Int = MAX_REPOS): SubscriptionContent {
        val cleanUrl = url.trim()
        return when (SourceImport.detect(text)) {
            SourceFormat.TVBOX_SITES, SourceFormat.TVBOX_MULTI -> runCatching {
                when (val decoded = SourceImport.decodeConfig(text, cleanUrl, cleanUrl)) {
                    is DecodedConfig.Sites -> SubscriptionContent(syncableCandidates(decoded.candidates))
                    is DecodedConfig.Repos -> SubscriptionContent(repos = decoded.repos.take(maxRepos))
                }
            }.getOrDefault(SubscriptionContent())
            SourceFormat.CMS_JSON, SourceFormat.CMS_XML -> {
                val xml = SourceImport.detect(text) == SourceFormat.CMS_XML
                SubscriptionContent(listOf(SourceCandidate(hostName(cleanUrl), cleanUrl, if (xml) 0 else 1)))
            }
            else -> SubscriptionContent()
        }
    }

    private fun hostName(url: String): String =
        runCatching { java.net.URI(url).host }.getOrNull()?.removePrefix("www.")?.ifBlank { null } ?: "苹果CMS 接口"

    /**
     * 合并计划（纯函数）：只返回「需要新增」的站点，绝不修改 / 删除 [existing] 里的任何一条；
     * 已在 existing 里的接口地址（无论启用还是停用）直接跳过，保留用户原来的站点和启停开关；
     * 同一批 incoming 里重复的接口地址也只加一次。调用方把结果追加到列表末尾即可。
     */
    fun mergeNewSites(
        existing: List<VodSite>,
        incoming: List<SourceCandidate>,
        origin: String,
        now: Long,
        idOf: (String) -> String,
    ): List<VodSite> {
        val have = existing.map { it.api.trim() }.toMutableSet()
        val out = ArrayList<VodSite>()
        for (c in syncableCandidates(incoming)) {
            val api = c.api.trim()
            if (!have.add(api)) continue
            val name = SourceImport.cleanName(c.name).ifEmpty { hostName(api) }
            out += VodSite(
                id = idOf(api),
                name = name,
                api = api,
                origin = origin,
                enabled = true,
                addedAt = now,
                format = if (c.type == 0) VodFormat.XML else VodFormat.JSON,
                searchable = c.searchable,
            )
        }
        return out
    }

    /** 订阅来源署名（源管理 / 站点信息里显示）。 */
    fun originOf(subscriptionUrl: String): String {
        val host = runCatching { java.net.URI(subscriptionUrl.trim()).host }.getOrNull()?.removePrefix("www.") ?: subscriptionUrl.trim().take(40)
        return ORIGIN_PREFIX + host
    }
}
