// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import java.util.concurrent.ConcurrentHashMap

/**
 * 播放器重做包 · 切集预取：当前集稳定播放并存在下一集时，后台用多线路首分片竞速先把下一集的直链解析出来、
 * 探测好（顺带把 DNS / TLS / 连接池预热），切到下一集时直接起播、不再重新竞速。
 *
 * 只存内存、只存一条（按「作品 + 集」做键，与跨源进度表同一套规整），[PrefetchedEpisode.ttlMs] 过期作废，
 * 避免旧签名地址放到失效。尊重「下一集预加载」开关：关掉时播放页根本不会调用 [put]。
 */
internal data class PrefetchedEpisode(
    val road: Int,
    val episode: Int,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val atMs: Long = System.currentTimeMillis(),
)

internal object PluginPrefetch {
    /** 预取结果的保质期：过期的签名地址不能再用。 */
    internal const val TtlMs = 10 * 60_000L
    /** 当前集稳定播放多久之后才开始预取下一集（不抢起播阶段的带宽 / 连接）。 */
    internal const val DelayMs = 1_500L
    private const val MaxEntries = 8

    private val entries = ConcurrentHashMap<String, PrefetchedEpisode>()

    internal fun key(work: String, episode: String, episodeCount: Int): String = EpisodeProgress.key(work, episode, episodeCount)

    fun put(work: String, episode: String, episodeCount: Int, value: PrefetchedEpisode) {
        if (value.url.isBlank()) return
        entries[key(work, episode, episodeCount)] = value
        if (entries.size > MaxEntries) {
            entries.entries.sortedBy { it.value.atMs }.take(entries.size - MaxEntries).forEach { entries.remove(it.key) }
        }
    }

    fun peek(work: String, episode: String, episodeCount: Int, nowMs: Long = System.currentTimeMillis()): PrefetchedEpisode? {
        val k = key(work, episode, episodeCount)
        val found = entries[k] ?: return null
        if (nowMs - found.atMs > TtlMs) { entries.remove(k); return null }
        return found
    }

    /** 取走（用过即删）。过期返回 null。 */
    fun take(work: String, episode: String, episodeCount: Int, nowMs: Long = System.currentTimeMillis()): PrefetchedEpisode? {
        val k = key(work, episode, episodeCount)
        val found = peek(work, episode, episodeCount, nowMs) ?: return null
        entries.remove(k)
        return found
    }

    fun clear() = entries.clear()
}
