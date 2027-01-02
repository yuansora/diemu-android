// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import android.content.Context
import java.time.LocalDate

/**
 * Capy 风格详情页（影视 / 动漫 / 推荐共用）的纯逻辑状态映射：
 *  - 主按钮文案（▶ 播放 S1 E1 / 续播 S1 E2 · 12:34 / 加载 / 空）；
 *  - 追更 / 季切换状态标签（TMDB next_episode_to_air + season 数 / Bangumi 放送信息）；
 *  - 集卡态（已看 / 正在看进度 / 未看）；
 *  - 资源线卡（来源名 + 实测延迟 / 异常状态）。
 * 纯函数，便于单测。
 */
internal object DetailCapy {
    /** S1 E1 形式的集号。 */
    fun episodeCode(episodeIndex: Int, season: Int = 1): String =
        "S${season.coerceAtLeast(1)} E${(episodeIndex + 1).coerceAtLeast(1)}"

    fun playLabel(
        episodeCount: Int,
        resumeEpisode: Int?,
        resumeMs: Long,
        loading: Boolean,
        error: String?,
        season: Int = 1,
    ): String = when {
        loading -> "正在读取选集…"
        !error.isNullOrBlank() -> error
        episodeCount <= 0 -> "暂无可播放剧集"
        resumeEpisode != null && resumeEpisode in 0 until episodeCount ->
            "续播 ${episodeCode(resumeEpisode, season)}" + (if (resumeMs > 0) " · ${clock(resumeMs)}" else "")
        else -> "播放 ${episodeCode(0, season)}"
    }

    /**
     * 追更 / 季状态标签：
     *  - TMDB `next_episode_to_air`（如 "S2 E5 · 01-08"）优先展示下一集；
     *  - 没有下一集但有季数（>1）时显示「全 N 季」；
     *  - Bangumi 放送平台 / 每周更新日（1=周一 … 7=周日）有值时展示。
     */
    fun followTag(seasonCount: Int = 0, nextEpisode: String? = null, bangumiPlatform: String = "", bangumiWeekday: Int = 0): String? {
        val next = nextEpisode?.trim().orEmpty()
        if (next.isNotEmpty()) return "下集 $next"
        if (seasonCount > 1) return "全 $seasonCount 季"
        val weekday = when (bangumiWeekday) {
            1 -> "每周一更新"; 2 -> "每周二更新"; 3 -> "每周三更新"; 4 -> "每周四更新"
            5 -> "每周五更新"; 6 -> "每周六更新"; 7 -> "每周日更新"; else -> ""
        }
        if (weekday.isNotEmpty()) return weekday
        if (bangumiPlatform.isNotBlank()) return bangumiPlatform.trim()
        return null
    }

    /** 集卡态：正在看（带进度）> 已看 > 未看（[markedAllUnwatched] 时全部置为未看，当前集除外）。 */
    fun episodeState(index: Int, currentEpisode: Int?, progress: Float?, watchedThrough: Int?, markedAllWatched: Boolean = false, markedAllUnwatched: Boolean = false): EpisodeState {
        val selected = currentEpisode != null && index == currentEpisode
        val watched = when {
            markedAllWatched -> true
            markedAllUnwatched -> false
            else -> (watchedThrough != null && index <= watchedThrough) || (currentEpisode != null && index < currentEpisode)
        }
        return when {
            selected -> EpisodeState(current = true, watched = false, progress = progress?.takeIf { it > 0f }?.coerceIn(0f, 1f))
            watched -> EpisodeState(current = false, watched = true, progress = null)
            else -> EpisodeState(current = false, watched = false, progress = null)
        }
    }

    /** 第 4 波：有进度（当前集非空）且至少有 1 集时自动补出第 4 个圆钮「从头播放」。 */
    fun fromStartVisible(hasProgress: Boolean, episodeCount: Int): Boolean = hasProgress && episodeCount > 0

    /**
     * 第 4 波：追更月历的 6×7 格子（周一起始）。[today] 标今日红点；[airWeekday]（1=周一 .. 7=周日）标本月播出日圆点。
     * 纯函数，便于单测。
     */
    fun calendarCells(year: Int, month: Int, today: java.time.LocalDate, airWeekday: Int = 0): List<CalendarCell> {
        val first = runCatching { java.time.LocalDate.of(year, month, 1) }.getOrNull() ?: return emptyList()
        val leading = first.dayOfWeek.value - 1 // 周一 = 0 .. 周日 = 6
        val daysInMonth = first.lengthOfMonth()
        return (0 until 42).map { i ->
            val day = i - leading + 1
            val inMonth = day in 1..daysInMonth
            val date = if (inMonth) first.withDayOfMonth(day) else null
            CalendarCell(
                day = if (inMonth) day else 0,
                inMonth = inMonth,
                today = date != null && date == today,
                air = date != null && airWeekday in 1..7 && date.dayOfWeek.value == airWeekday,
            )
        }
    }

    /** 第 4 波：外部链接小胶囊（有 TMDB ID / IMDb ID 时显示，点击外跳浏览器）。纯函数。 */
    fun externalLinks(tmdbId: String?, imdbId: String?, mediaType: String = "movie"): List<ExternalLink> {
        val out = ArrayList<ExternalLink>()
        val tmdb = tmdbId.orEmpty().trim()
        if (tmdb.isNotEmpty() && tmdb.all(Char::isDigit)) {
            val kind = if (mediaType.trim().lowercase() == "tv") "tv" else "movie"
            out += ExternalLink("TMDB", "https://www.themoviedb.org/$kind/$tmdb")
        }
        val imdb = imdbId.orEmpty().trim()
        if (imdb.matches(Regex("tt\\d+"))) out += ExternalLink("IMDb", "https://www.imdb.com/title/$imdb/")
        return out
    }

    /** 资源线卡右侧状态：异常 / 实测延迟 / 未体检。 */
    fun resourceStatus(abnormal: Boolean, lastOk: Boolean, avgLatencyMs: Long, checked: Boolean): String = when {
        abnormal -> "异常"
        !checked -> "未体检"
        !lastOk -> "不可用"
        avgLatencyMs > 0 -> "实测 ${avgLatencyMs}ms"
        else -> "可用"
    }

    /** 第 3 波：简介优先取中文（含 CJK 的简化字 / 汉字），没有中文时取第一条非空。纯函数。 */
    fun preferChineseSummary(vararg texts: String?): String? {
        val clean = texts.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
        if (clean.isEmpty()) return null
        return clean.firstOrNull { s -> s.any { it.code in 0x4E00..0x9FFF } } ?: clean.first()
    }

    private fun clock(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600; val m = total % 3600 / 60; val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}

internal data class EpisodeState(val current: Boolean, val watched: Boolean, val progress: Float?)

/** 已确认的日程。weekday 仅作文字提示，绝不据此推算未公布的分集日期。 */
internal data class Airing(val date: LocalDate, val label: String) {
    fun status(today: LocalDate): String = when {
        date.isBefore(today) -> "已播出"
        date == today -> "今日播出"
        else -> "待播出"
    }
}

internal data class DetailSchedule(
    val provider: String,
    val known: Airing? = null,
    val bangumiId: Long? = null,
    val weekday: Int = 0,
) {
    companion object {
        fun tmdb(date: String?, episode: String?): DetailSchedule? {
            val day = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
            val label = episode?.substringBefore('·')?.trim().orEmpty().ifEmpty { "新一集" }
            return DetailSchedule("TMDB", Airing(day, label))
        }

        fun bangumi(id: Long?, premiere: String? = null, weekday: Int = 0): DetailSchedule? {
            if (id == null || id <= 0) return null
            val day = premiere?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            return DetailSchedule("Bangumi", day?.let { Airing(it, "首播") }, id, weekday)
        }

        fun episodes(json: String): List<Airing> {
            val data = org.json.JSONObject(json).getJSONArray("data")
            return (0 until data.length()).mapNotNull { i ->
                val ep = data.optJSONObject(i) ?: return@mapNotNull null
                if (ep.optInt("type", 0) != 0) return@mapNotNull null
                val date = runCatching { LocalDate.parse(ep.optString("airdate")) }.getOrNull() ?: return@mapNotNull null
                val number = ep.optDouble("ep").takeIf { it.isFinite() && it > 0 }
                    ?: ep.optDouble("sort").takeIf { it.isFinite() && it > 0 } ?: return@mapNotNull null
                Airing(date, "第 ${number.toString().removeSuffix(".0")} 集")
            }.distinct().sortedBy { it.date }
        }
    }
}

/** 第 4 波：追更月历格子。 */
internal data class CalendarCell(val day: Int, val inMonth: Boolean, val today: Boolean, val air: Boolean)

/** 第 4 波：外部链接（TMDB / IMDb）。 */
internal data class ExternalLink(val label: String, val url: String)

/** 第 3 波 / 第 4 波：批量标已看 / 未观看（双向切换）。纯函数。 */
internal object BatchWatched {
    fun count(watched: List<Boolean>): Int = watched.count { it }
    fun isAll(watched: List<Boolean>): Boolean = watched.isNotEmpty() && watched.all { it }

    /** 双向标签：全已看 →「标记为未观看: X/Y」；否则→「标记为已观看: X/Y」。 */
    fun label(watched: List<Boolean>): String =
        if (isAll(watched)) "标记为未观看: ${count(watched)}/${watched.size}" else "标记为已观看: ${count(watched)}/${watched.size}"

    /** 点一下之后的目标状态：未全看 → 全标已看（true）；已全看（或空列表）→ 全标未看（false）。 */
    fun nextAllWatched(watched: List<Boolean>): Boolean = watched.isNotEmpty() && !isAll(watched)
}

/**
 * 插件详情页的本地「收藏 / 已看」与追更提醒的收藏条目（只存私有 SharedPreferences，不涉及任何账号凭据）。
 * [kind]：vod（影视接口）/ anime（动漫规则）/ rec（推荐作品）。
 */
internal data class PluginFavorite(
    val key: String,
    val kind: String,
    val title: String,
    val cover: String = "",
    val siteId: String = "",
    val vodId: String = "",
    val ruleName: String = "",
    val src: String = "",
    val updatedAt: Long = 0L,
    val mediaType: String = "",
)

internal object PluginDetailPrefs {
    const val FILE = "diemu_plugin_detail"
    private const val KEY_FAVORITES = "favorites_json"
    private const val KEY_WATCHED = "watch_status"
    private const val KEY_WATCHED_WORKS = "watched_works"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun favorites(context: Context): List<PluginFavorite> {
        val raw = runCatching { prefs(context).getString(KEY_FAVORITES, null) }.getOrNull() ?: return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val key = o.optString("key").trim()
                if (key.isEmpty()) null else PluginFavorite(
                    key = key, kind = o.optString("kind"), title = o.optString("title"), cover = o.optString("cover"),
                    siteId = o.optString("siteId"), vodId = o.optString("vodId"), ruleName = o.optString("ruleName"),
                    src = o.optString("src"), updatedAt = o.optLong("updatedAt"), mediaType = o.optString("mediaType"),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun isFavorite(context: Context, key: String): Boolean = favorites(context).any { it.key == key }

    /** 返回切换后的收藏状态。 */
    fun toggleFavorite(context: Context, entry: PluginFavorite): Boolean {
        val list = favorites(context)
        val exists = list.any { it.key == entry.key }
        val next = if (exists) list.filterNot { it.key == entry.key } else (listOf(entry.copy(updatedAt = System.currentTimeMillis())) + list).take(200)
        val arr = org.json.JSONArray()
        next.forEach { f ->
            arr.put(org.json.JSONObject().put("key", f.key).put("kind", f.kind).put("title", f.title).put("cover", f.cover)
                .put("siteId", f.siteId).put("vodId", f.vodId).put("ruleName", f.ruleName).put("src", f.src).put("updatedAt", f.updatedAt).put("mediaType", f.mediaType))
        }
        runCatching { prefs(context).edit().putString(KEY_FAVORITES, arr.toString()).apply() }
        return !exists
    }

    fun watchedKeys(context: Context): Set<String> =
        runCatching { prefs(context).getStringSet(KEY_WATCHED, emptySet()) }.getOrNull().orEmpty()

    fun isWatched(context: Context, key: String): Boolean = key in watchedKeys(context)

    /** 返回切换后的「已看」状态。 */
    fun toggleWatched(context: Context, key: String): Boolean {
        val set = runCatching { prefs(context).getStringSet(KEY_WATCHED, emptySet()) }.getOrNull().orEmpty().toMutableSet()
        val now = if (key in set) { set.remove(key); false } else { set.add(key); true }
        runCatching { prefs(context).edit().putStringSet(KEY_WATCHED, set).apply() }
        return now
    }

    /** 第 3 波：批量标已看——直接写入（true = 全季 / 本剧已看）。 */
    fun markWatched(context: Context, key: String, watched: Boolean): Boolean {
        val set = runCatching { prefs(context).getStringSet(KEY_WATCHED, emptySet()) }.getOrNull().orEmpty().toMutableSet()
        if (watched) set.add(key) else set.remove(key)
        runCatching { prefs(context).edit().putStringSet(KEY_WATCHED, set).apply() }
        return watched
    }
}
