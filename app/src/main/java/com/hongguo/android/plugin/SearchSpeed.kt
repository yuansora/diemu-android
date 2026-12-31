// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import kotlinx.coroutines.sync.Semaphore
import okhttp3.Dns
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

/*
 * d19（用户 17:05「提升搜索速度」）：搜索 / 推荐详情查找资源共用的提速件。
 *  - 单源超时：普通接口 / 规则 6 秒，jar 爬虫 8 秒；超时源静默跳过。
 *  - 源健康：本次会话内按源记耗时与成败，快源先发；连续失败（含超时）2 次的源本次会话跳过。
 *  - 结果缓存：同源同关键词 10 分钟内直接用缓存（搜索页、推荐详情查找共享），超过 1 分钟的命中在后台静默刷新。
 *  - 并发上限：同时最多 6 个搜索请求、jar 爬虫最多 2 个，避免把手机打满。
 *  - DNS 缓存：同一域名 5 分钟内不重复解析（配合共享 OkHttpClient 的连接池 / HTTP/2 复用）。
 */
internal object SearchSpeed {
    const val SourceTimeoutMs = 6_000L
    const val SpiderTimeoutMs = 8_000L
    const val CacheTtlMs = 10 * 60_000L
    const val RefreshAfterMs = 60_000L
    const val SkipAfterFailures = 2

    val requests = Semaphore(6)
    val spiders = Semaphore(2)

    private class Health(var avgMs: Double = 0.0, var samples: Int = 0, var failStreak: Int = 0)
    private val health = ConcurrentHashMap<String, Health>()

    fun record(source: String, elapsedMs: Long, ok: Boolean) {
        val h = health.getOrPut(source) { Health() }
        synchronized(h) {
            if (ok) {
                h.avgMs = if (h.samples == 0) elapsedMs.toDouble() else h.avgMs * 0.7 + elapsedMs * 0.3
                h.samples++
                h.failStreak = 0
            } else h.failStreak++
        }
    }

    /** 本次会话连续失败 2 次的源跳过。 */
    fun skipped(source: String): Boolean = (health[source]?.failStreak ?: 0) >= SkipAfterFailures

    /** 发请求的顺序：有记录的快源在前，没记录的居中，失败过的靠后。纯排序（稳定）。 */
    fun <T> ordered(items: List<T>, key: (T) -> String): List<T> = items.sortedBy { item ->
        val h = health[key(item)]
        when {
            h == null -> 3_000.0
            h.failStreak > 0 -> 100_000.0 + h.failStreak
            else -> h.avgMs
        }
    }

    fun reset() { health.clear(); cache.clear() }

    // ---------------- 结果缓存 ----------------
    private class Entry(val at: Long, val value: Any)
    private val cache = ConcurrentHashMap<String, Entry>()

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> cached(key: String, now: Long = System.currentTimeMillis()): Pair<T, Boolean>? {
        val e = cache[key] ?: return null
        if (now - e.at > CacheTtlMs) { cache.remove(key); return null }
        return (e.value as T) to (now - e.at > RefreshAfterMs)
    }

    fun put(key: String, value: Any, now: Long = System.currentTimeMillis()) { cache[key] = Entry(now, value) }

    // ---------------- DNS 缓存 ----------------
    val dns: Dns = object : Dns {
        private val map = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()
        override fun lookup(hostname: String): List<InetAddress> {
            val now = System.currentTimeMillis()
            map[hostname]?.let { (at, list) -> if (now - at < 5 * 60_000L) return list }
            val list = Dns.SYSTEM.lookup(hostname)
            map[hostname] = now to list
            return list
        }
    }
}
