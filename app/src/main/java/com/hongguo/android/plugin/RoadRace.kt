// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/*
 * d19（用户 2026-12-31 16:50 录屏：线路1 解析满 20 秒才报「没有解析到视频地址…需要换线路」，得自己去换。
 * 「这里应该自己自动切换线路啥的 而且一开始就一个自动选择最优线路 不用用户自己选择」）：
 * 点播放后同一集在几条线路上并发解析，谁先拿到可播放地址就用谁；当前线路解析失败 / 超时 / 播放出错 / 卡死，
 * 无缝切到下一条，播放器只给一句轻提示；全部线路都失败才出失败态。该作品上次成功的线路下次优先。
 */

/** 同一时间最多并发解析几条线路（动漫是几个隐藏 WebView，不宜太多）。 */
internal const val RoadRaceParallel = 3

/** 单条线路解析上限：还有别的线路可试时 8 秒；只有这一条线路时放宽到 15 秒（没得换，多等一会儿）。 */
internal fun roadSniffTimeoutMs(candidateCount: Int): Long = if (candidateCount > 1) 8_000L else 15_000L

/**
 * d21（beta 7 真机「这啥也解析不出来」排查）：网页嗅探（动漫规则、影视网页线路）要开隐藏 WebView 跑页面脚本，
 * 几条线路并发时每条都比单开慢，8 秒常常不够——beta 6 单线路等 20 秒能出的，beta 7 并发 8 秒就全判失败。
 * 嗅探单独放宽：多线路 14 秒、单线路 20 秒（同 beta 6）。
 */
internal fun roadWebSniffTimeoutMs(candidateCount: Int): Long = if (candidateCount > 1) 14_000L else 20_000L

/**
 * 播放器重做包：播中「连续卡顿」多久算这条线卡死、自动换下一条（HTTP 403 / 404 / 断连错误不等，立即换）。
 * 8 秒：正常 CDN 抖一下缓 3–5 秒能自己恢复，超过 8 秒基本是这条线死了。
 */
internal const val PluginStallFailoverMs = 8_000L

/** 选集名归一化：「第01集」「01」「EP1」→「1」；没有数字就用去空白的原名。纯函数。 */
internal fun episodeMatchKey(name: String): String =
    // beta 10：集号解析统一到 EpisodeProgress（中文数字、EP/E、完结、v2、清晰度 / 年份剔除）；认不出时用规整后的原名。
    EpisodeProgress.episodeNumberText(name) ?: TitleDedup.toSimplified(TitleDedup.toHalfWidth(name)).filterNot(Char::isWhitespace).lowercase()

/**
 * 某一集在各线路上的候选（线路下标 to 该线路里的集下标）。顺序：手动指定的线路（[pinned]）→ 记住的线路 → 当前线路 → 其余按原顺序。
 * 别的线路按集名匹配（数字归一），匹配不到再按同一下标；该线路没有这一集就不列。纯函数。
 */
internal fun roadCandidates(roads: List<AnimeRoad>, road: Int, episode: Int, remembered: Int?, pinned: Boolean): List<Pair<Int, Int>> {
    val base = roads.getOrNull(road)?.episodes?.getOrNull(episode) ?: return emptyList()
    val key = episodeMatchKey(base.name)
    val order = buildList {
        add(road)
        if (!pinned && remembered != null && remembered in roads.indices) add(0, remembered)
        roads.indices.forEach { add(it) }
    }.distinct()
    return order.mapNotNull { r ->
        if (r == road) return@mapNotNull r to episode
        val eps = roads[r].episodes
        val byName = eps.indexOfFirst { episodeMatchKey(it.name) == key }
        val idx = if (byName >= 0) byName else episode.takeIf { it < eps.size && eps.size == roads[road].episodes.size } ?: -1
        if (idx >= 0) r to idx else null
    }
}

/** beta 10：换线路时找新线路上的「同一集」（集名 / 集号相同；集数一致时按序号），找不到返回 null。 */
internal fun matchEpisodeIndex(roads: List<AnimeRoad>, fromRoad: Int, fromEp: Int, toRoad: Int): Int? {
    if (fromRoad == toRoad) return fromEp
    val base = roads.getOrNull(fromRoad)?.episodes?.getOrNull(fromEp) ?: return null
    val eps = roads.getOrNull(toRoad)?.episodes ?: return null
    val key = episodeMatchKey(base.name)
    eps.indexOfFirst { episodeMatchKey(it.name) == key }.takeIf { it >= 0 }?.let { return it }
    val n = EpisodeProgress.episodeNumber(base.name)
    if (n != null) eps.indexOfFirst { EpisodeProgress.episodeNumber(it.name) == n }.takeIf { it >= 0 }?.let { return it }
    if (eps.size == 1 && roads[fromRoad].episodes.size == 1) return 0
    return fromEp.takeIf { it < eps.size && eps.size == roads[fromRoad].episodes.size }
}

/** 一集的线路竞速状态（Compose 状态，失败 / 胜出都会触发重组）。 */
internal class RoadRace(val candidates: List<Pair<Int, Int>>) {
    var failed by mutableStateOf(emptySet<Int>())
    /**
     * d21：拿到了地址、但预检没通过的线路（不少 CDN 对不带播放器 UA / Referer 的 Range 请求回 403，预检失败不代表放不了）。
     * 它们不算失败：别的线路都没胜出时，按候选顺序把它们拿出来直接交给播放器试，播放出错再换下一条。
     */
    var unverified by mutableStateOf(emptyMap<Int, String>())
    var winner by mutableStateOf<Int?>(null)
    /** 播放中途出错 / 卡死被换掉的线路（用于轻提示「线路1 不可用，已切到线路3」）。 */
    var switchedFrom by mutableStateOf<Int?>(null)

    /** 正在解析的线路：还没有胜出者时，未失败的前 [RoadRaceParallel] 条。 */
    fun probing(): List<Pair<Int, Int>> = if (winner != null) emptyList()
        else candidates.filter { it.first !in failed && it.first !in unverified }.take(RoadRaceParallel)
    val exhausted: Boolean get() = winner == null && candidates.all { it.first in failed }
    val hasMore: Boolean get() = candidates.any { it.first !in failed && it.first != winner }

    /** 预检没过、先记下地址（见 [unverified]）。 */
    fun softFail(road: Int, url: String) { if (road !in failed) unverified = unverified + (road to url) }

    /**
     * 已经没有线路在解析、也没人胜出时，按候选顺序取第一条「未验证」的线路让它胜出；返回 (线路, 地址)。
     * 2027-01-01 紧急修复：[force] = 已有未验证地址时不等慢速网页嗅探（WebView 14 秒）跑完，短宽限后直接先播它。
     */
    fun promoteUnverified(force: Boolean = false): Pair<Int, String>? {
        if (winner != null || (!force && probing().isNotEmpty())) return null
        val road = candidates.map { it.first }.firstOrNull { it in unverified && it !in failed } ?: return null
        val url = unverified.getValue(road)
        unverified = unverified - road
        winner = road
        return road to url
    }

    fun fail(road: Int) { failed = failed + road; unverified = unverified - road }

    /** 返回 true = 这条线路胜出（之前没人胜出）。 */
    fun win(road: Int): Boolean { if (winner != null || road in failed) return false; winner = road; unverified = unverified - road; return true }

    /** 正在播放的线路出错 / 卡死：记失败，重新竞速其余线路。还有可试的返回 true。 */
    fun dropWinner(): Boolean {
        val w = winner ?: return false
        failed = failed + w
        switchedFrom = w
        winner = null
        return candidates.any { it.first !in failed }
    }
}

/** 每部作品上次成功播放的线路（按线路名记，线路顺序变了也找得回来）。 */
internal object RoadMemory {
    private const val FILE = "diemu_road_memory"
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    fun get(context: Context, key: String, roads: List<AnimeRoad>): Int? {
        val name = prefs(context).getString(key, null) ?: return null
        return roads.indexOfFirst { it.name == name }.takeIf { it >= 0 }
    }
    fun put(context: Context, key: String, roadName: String) {
        if (roadName.isBlank() || com.hongguo.android.DiemuPrefs.incognito) return
        prefs(context).edit().putString(key, roadName).apply()
    }
}
