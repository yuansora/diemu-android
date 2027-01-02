// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import com.hongguo.android.BuildConfig
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.Calendar

/*
 * 下一包（推荐页升级）：用正规免费开放 API 补充推荐数据，套 suqi8 COUI。
 *  - TmdbProvider：官方 v3 API（Bearer Token 只从 local.properties → BuildConfig.TMDB_ACCESS_TOKEN 注入）。
 *    今日 / 本周热门、正在热映、高分佳作、热门剧集；流媒体平台分类入口（discover with_watch_providers）；
 *    详情补充高清 backdrop、类型、简介、演员表、aliases（original_title / original_name 供宽搜严配）。
 *    没有 Token 时 rows() 直接返回空（RecommendSources 里也会隐藏它），不崩溃。
 *  - AniListProvider：免 Key 的 AniList GraphQL，补充「本季热门 / 高分动画」（配合 Bangumi 取中文名），
 *    在 TMDB 未配置或豆瓣 / Bangumi 不可用时也不至于空荡荡。
 *  - RecDiskCache：24 小时（86400s）本地结果缓存，秒开且防限流。
 */

// ---------------- 24 小时本地缓存 ----------------

class RecDiskCache(
    private val file: File?,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private class Entry(val at: Long, val value: String)
    private val memory = LinkedHashMap<String, Entry>()
    private var loaded = false

    companion object {
        const val TTL_MS = 86_400_000L
        const val MAX_ENTRIES = 120
        /** 缓存是否仍在 24 小时有效期内。纯函数。 */
        fun fresh(savedAt: Long, current: Long): Boolean = savedAt > 0L && current >= savedAt && current - savedAt < TTL_MS
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val f = file ?: return
        val text = runCatching { f.takeIf { it.isFile }?.readText() }.getOrNull() ?: return
        val obj = runCatching { JSONObject(text) }.getOrNull() ?: return
        obj.keys().forEach { key ->
            val o = obj.optJSONObject(key) ?: return@forEach
            val at = o.optLong("at", 0L)
            val value = o.optString("v", "")
            if (at > 0L && value.isNotEmpty()) memory[key] = Entry(at, value)
        }
    }

    /** 取缓存：过期当作不存在（并顺手丢掉）。 */
    @Synchronized
    fun get(key: String): String? {
        ensureLoaded()
        val e = memory[key] ?: return null
        if (!fresh(e.at, now())) {
            memory.remove(key)
            return null
        }
        return e.value
    }

    @Synchronized
    fun put(key: String, value: String) {
        ensureLoaded()
        memory[key] = Entry(now(), value)
        if (memory.size > MAX_ENTRIES) {
            memory.entries.sortedBy { it.value.at }.take(memory.size - MAX_ENTRIES).map { it.key }.forEach { memory.remove(it) }
        }
        persist()
    }

    @Synchronized
    fun clear() {
        memory.clear()
        loaded = true
        runCatching { file?.delete() }
    }

    @Synchronized
    fun remove(key: String) {
        ensureLoaded()
        if (memory.remove(key) != null) persist()
    }

    private fun persist() {
        val f = file ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val obj = JSONObject()
            memory.forEach { (k, e) -> obj.put(k, JSONObject().put("at", e.at).put("v", e.value)) }
            val tmp = File.createTempFile("rec-", ".tmp", f.absoluteFile.parentFile)
            try {
                tmp.writeText(obj.toString())
                // File.renameTo 在部分文件系统上不能覆盖已过期的旧缓存。
                try {
                    Files.move(tmp.toPath(), f.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(tmp.toPath(), f.toPath(), REPLACE_EXISTING)
                }
            } finally {
                tmp.delete()
            }
        }
    }
}

/** RecRow → JSON（首页行缓存用）。纯函数。 */
fun recRowsToJson(rows: List<RecRow>): String = JSONArray().apply {
    rows.forEach { row ->
        put(JSONObject().put("key", row.key).put("title", row.title).put("items", JSONArray().apply {
            row.items.forEach { item ->
                put(JSONObject()
                    .put("providerId", item.providerId).put("id", item.id).put("title", item.title).put("cover", item.cover)
                    .put("score", item.score).put("year", item.year).put("subtitle", item.subtitle).put("summary", item.summary)
                    .put("anime", item.anime).put("backdrop", item.backdrop).put("mediaType", item.mediaType)
                    .put("genres", JSONArray(item.genres)).put("aliases", JSONArray(item.aliases))
                    .put("popularity", item.popularity).put("voteCount", item.voteCount).put("originalLanguage", item.originalLanguage))
            }
        }))
    }
}.toString()

/** JSON → RecRow（坏条目跳过）。纯函数。 */
fun recRowsFromJson(text: String): List<RecRow> {
    val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
    return (0 until array.length()).mapNotNull { i ->
        val o = array.optJSONObject(i) ?: return@mapNotNull null
        val key = o.optString("key").trim()
        val title = o.optString("title").trim()
        if (key.isEmpty() || title.isEmpty()) return@mapNotNull null
        val arr = o.optJSONArray("items") ?: JSONArray()
        val items = (0 until arr.length()).mapNotNull { j ->
            val x = arr.optJSONObject(j) ?: return@mapNotNull null
            val id = x.optString("id").trim()
            val t = x.optString("title").trim()
            if (id.isEmpty() || t.isEmpty()) return@mapNotNull null
            fun strings(name: String): List<String> {
                val a = x.optJSONArray(name) ?: return emptyList()
                return (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
            }
            RecItem(
                providerId = x.optString("providerId"),
                id = id,
                title = t,
                cover = x.optString("cover"),
                score = x.optDouble("score", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                year = x.optString("year"),
                subtitle = x.optString("subtitle"),
                summary = x.optString("summary"),
                anime = x.optBoolean("anime", false),
                backdrop = x.optString("backdrop"),
                genres = strings("genres"),
                mediaType = x.optString("mediaType"),
                aliases = strings("aliases"),
                popularity = x.optDouble("popularity", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                voteCount = x.optInt("voteCount", 0).coerceAtLeast(0),
                originalLanguage = x.optString("originalLanguage"),
            )
        }
        if (items.isEmpty()) null else RecRow(key, title, items)
    }
}

// ---------------- TMDB ----------------

/** 一页推荐列表（TMDB 分页）：当前页条目 + 当前页号 + 真实总页数（total_pages）；[failed] = 这次请求失败（可重试）。 */
data class RecPage(val items: List<RecItem> = emptyList(), val page: Int = 1, val totalPages: Int = 1, val failed: Boolean = false)

/** 一页结果 → 缓存文本（含 page / totalPages + 行）。纯函数。 */
fun recPageToJson(key: String, title: String, page: RecPage): String =
    JSONObject().put("page", page.page).put("totalPages", page.totalPages)
        .put("rows", recRowsToJson(listOf(RecRow(key, title, page.items)))).toString()

/** 缓存文本 → 一页结果；坏数据 / 空页返回 null。纯函数。 */
fun recPageFromJson(text: String): RecPage? {
    val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
    val items = recRowsFromJson(o.optString("rows")).flatMap { it.items }
    if (items.isEmpty()) return null
    return RecPage(items, o.optInt("page", 1).coerceAtLeast(1), o.optInt("totalPages", 1).coerceAtLeast(1))
}

/** 一个流媒体平台分类入口。[providerIds] 是 TMDB 的 watch provider id（可多个，用 `|` 表示任一）。 */
data class TmdbPlatform(val id: String, val name: String, val providerIds: String, val mediaType: String = "tv", val subtitle: String = "")

object TmdbProvider : RecommendProvider {
    override val id = "tmdb"
    override val name = "TMDB"
    override val typeLabel = "电影 · 剧集推荐"
    override val credit = "影视信息来自 TMDB"
    const val BASE = "https://api.themoviedb.org/3"
    const val IMAGE_BASE = "https://image.tmdb.org/t/p"
    const val POSTER_SIZE = "w500"
    const val BACKDROP_SIZE = "w1280"
    const val PROFILE_SIZE = "w185"

    val token: String get() = BuildConfig.TMDB_ACCESS_TOKEN.trim()
    val isConfigured: Boolean get() = token.isNotEmpty()

    /** 流媒体平台分类入口（走官方 /discover/tv|movie?with_watch_providers=...）。 */
    val STREAMING: List<TmdbPlatform> = listOf(
        TmdbPlatform("netflix", "Netflix", "8", "tv", "剧集 · 电影"),
        TmdbPlatform("disney", "Disney+", "337", "tv", "剧集 · 电影"),
        TmdbPlatform("appletv", "Apple TV+", "350", "tv", "剧集 · 电影"),
        TmdbPlatform("hbomax", "HBO Max", "1899|384", "tv", "剧集 · 电影"),
        TmdbPlatform("prime", "Prime Video", "9", "tv", "剧集 · 电影"),
        TmdbPlatform("hulu", "Hulu", "15", "tv", "剧集 · 电影"),
        TmdbPlatform("paramount", "Paramount+", "531", "tv", "剧集 · 电影"),
    )

    private val GenreZh = mapOf(
        28 to "动作", 12 to "冒险", 16 to "动画", 35 to "喜剧", 80 to "犯罪", 99 to "纪录", 18 to "剧情", 10751 to "家庭",
        14 to "奇幻", 36 to "历史", 27 to "恐怖", 10402 to "音乐", 9648 to "悬疑", 10749 to "爱情", 878 to "科幻",
        10770 to "电视电影", 53 to "惊悚", 10752 to "战争", 37 to "西部",
        10759 to "动作冒险", 10762 to "儿童", 10763 to "新闻", 10764 to "真人秀", 10765 to "科幻奇幻", 10766 to "肥皂剧",
        10767 to "脱口秀", 10768 to "战争政治",
    )

    fun imageUrl(size: String, path: String): String {
        val p = path.trim()
        if (p.isEmpty()) return ""
        return "$IMAGE_BASE/$size/" + p.trimStart('/')
    }

    fun posterUrl(path: String): String = imageUrl(POSTER_SIZE, path)
    fun backdropUrl(path: String): String = imageUrl(BACKDROP_SIZE, path)
    fun profileUrl(path: String): String = imageUrl(PROFILE_SIZE, path)

    /** 第 4.1 刀：透明剧名 Logo（TMDB images.logos，PNG；w500 够清晰又不浪费流量）。 */
    fun logoUrl(path: String): String = imageUrl("w500", path)

    /**
     * TMDB `images.logos` → 首选透明剧名 Logo 地址。只取 PNG（Coil 未带 SVG 解码）；
     * 语言优先级：中文 zh > 日文 ja > 英文 en > 无语言 null > 其它。没有则返回空串。纯函数。
     */
    fun parseLogo(o: JSONObject): String {
        val logos = o.optJSONObject("images")?.optJSONArray("logos") ?: return ""
        var best = ""
        var bestRank = Int.MAX_VALUE
        var bestWidth = -1
        for (i in 0 until logos.length()) {
            val l = logos.optJSONObject(i) ?: continue
            val path = l.optString("file_path").trim()
            if (path.isEmpty() || !path.lowercase().endsWith(".png")) continue
            val lang = l.optString("iso_639_1").trim().lowercase()
            val rank = when (lang) {
                "zh" -> 0
                "ja" -> 1
                "en" -> 2
                "" -> 3
                else -> 4
            }
            val width = l.optInt("width", 0)
            if (rank < bestRank || (rank == bestRank && width > bestWidth)) {
                bestRank = rank
                bestWidth = width
                best = path
            }
        }
        return if (best.isEmpty()) "" else logoUrl(best)
    }

    /** 流媒体平台 discover 地址（官方接口）：with_watch_providers + watch_region=US + language=zh-CN + 真实分页 page。纯函数。 */
    fun discoverUrl(platform: TmdbPlatform, mediaType: String = platform.mediaType, page: Int = 1, region: String = "US"): String {
        val type = if (mediaType == "movie") "movie" else "tv"
        val providers = URLEncoder.encode(platform.providerIds, "UTF-8")
        return "$BASE/discover/$type?with_watch_providers=$providers&watch_region=$region&language=zh-CN&sort_by=popularity.desc&page=${page.coerceAtLeast(1)}"
    }

    /**
     * 榜单 / 搜索 / 详情的分页地址（官方接口）：path 如 `/trending/all/week`、`/movie/now_playing`、`/tv/popular`；
     * 统一带 language=zh-CN 与 page（1 起）。纯函数（单测覆盖 page=2）。
     */
    fun listUrl(path: String, page: Int = 1, language: String = "zh-CN"): String {
        val p = page.coerceAtLeast(1)
        val sep = if ('?' in path) '&' else '?'
        return "$BASE$path${sep}language=$language&page=$p"
    }

    private fun genreNames(o: JSONObject): List<String> {
        val genres = o.optJSONArray("genres")
        if (genres != null) {
            val names = (0 until genres.length()).mapNotNull { i ->
                val g = genres.optJSONObject(i) ?: return@mapNotNull null
                val n = g.optString("name").trim()
                if (n.isEmpty()) null else zhGenre(n)
            }
            if (names.isNotEmpty()) return names.distinct()
        }
        val ids = o.optJSONArray("genre_ids") ?: return emptyList()
        return (0 until ids.length()).mapNotNull { GenreZh[ids.optInt(it, -1)] }.distinct()
    }

    /**
     * TMDB 列表 / 搜索 / discover 的 JSON → 推荐条目。纯函数：
     *  - title（movie）/ name（tv）；original_title / original_name 进 aliases（宽搜严配用）；
     *  - poster_path / backdrop_path 拼成完整 TMDB 图片地址；vote_average 评分、release_date / first_air_date 年份；
     *  - 兼容 trending/all 与 search/multi（条目自带 media_type；person 跳过）。
     */
    fun parseList(text: String, defaultMediaType: String = "movie"): List<RecItem> =
        parseListPage(text, defaultMediaType).items

    /** 同 [parseList]，另带 TMDB 返回的真实分页信息（page / total_pages），供列表页触底加载下一页。纯函数。 */
    fun parseListPage(text: String, defaultMediaType: String = "movie"): RecPage {
        val root = runCatching { JSONObject(text.trim()) }.getOrNull() ?: return RecPage()
        val results = root.optJSONArray("results") ?: return RecPage()
        val items = (0 until results.length()).mapNotNull { i ->
            val o = results.optJSONObject(i) ?: return@mapNotNull null
            val type = o.optString("media_type").trim().ifBlank { defaultMediaType }
            if (type != "movie" && type != "tv") return@mapNotNull null
            val id = o.opt("id")?.toString()?.trim().orEmpty()
            if (id.isEmpty() || id == "0") return@mapNotNull null
            val title = (if (type == "tv") o.optString("name") else o.optString("title")).trim()
                .ifBlank { o.optString("original_name").trim() }.ifBlank { o.optString("original_title").trim() }
            if (title.isEmpty()) return@mapNotNull null
            val original = (if (type == "tv") o.optString("original_name") else o.optString("original_title")).trim()
            val aliases = listOf(original).filter { it.isNotEmpty() && it != title }.distinct()
            val date = (if (type == "tv") o.optString("first_air_date") else o.optString("release_date")).trim()
            val genres = genreNames(o)
            val score = o.optDouble("vote_average", 0.0).takeIf { !it.isNaN() } ?: 0.0
            RecItem(
                providerId = "tmdb",
                id = id,
                title = title,
                cover = posterUrl(o.optString("poster_path")),
                score = score,
                year = date.takeIf { it.length >= 4 }?.take(4)?.takeIf { y -> y.all(Char::isDigit) }.orEmpty(),
                subtitle = (if (type == "tv") "剧集" else "电影") + if (genres.isNotEmpty()) " · " + genres.take(2).joinToString(" ") else "",
                summary = o.optString("overview").trim(),
                anime = genres.contains("动画"),
                backdrop = backdropUrl(o.optString("backdrop_path")),
                genres = genres,
                mediaType = type,
                aliases = aliases,
                popularity = o.optDouble("popularity", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                voteCount = o.optInt("vote_count", 0).coerceAtLeast(0),
                originalLanguage = o.optString("original_language").trim(),
            )
        }.distinctBy { "${it.mediaType}:${it.id}" }
        val page = root.optInt("page", 1).coerceAtLeast(1)
        val total = root.optInt("total_pages", page).let { if (it <= 0) page else it }
        return RecPage(items, page, total)
    }

    /** TMDB 详情 JSON → RecDetail（简介、类型、演员表、高清 backdrop、aliases）。纯函数。 */
    fun parseDetail(text: String, mediaType: String = "movie"): RecDetail {
        val o = runCatching { JSONObject(text.trim()) }.getOrNull() ?: return RecDetail()
        val summary = o.optString("overview").trim()
        val genres = genreNames(o)
        val castArray = o.optJSONObject("credits")?.optJSONArray("cast")
        val cast = if (castArray == null) emptyList() else (0 until castArray.length()).mapNotNull { i ->
            val c = castArray.optJSONObject(i) ?: return@mapNotNull null
            val name = c.optString("name").trim().ifEmpty { return@mapNotNull null }
            RecPerson(name, c.optString("character").trim(), profileUrl(c.optString("profile_path")))
        }.take(20)
        val aliases = ArrayList<String>()
        listOf("original_title", "original_name").forEach { k -> o.optString(k).trim().takeIf { it.isNotEmpty() }?.let(aliases::add) }
        val alt = o.optJSONObject("alternative_titles")
        val altArray = alt?.optJSONArray("titles") ?: alt?.optJSONArray("results")
        if (altArray != null) for (i in 0 until altArray.length()) {
            val t = altArray.optJSONObject(i)?.optString("title")?.trim().orEmpty()
            if (t.isNotEmpty()) aliases += t
        }
        val title = (if (mediaType == "tv") o.optString("name") else o.optString("title")).trim()
        val distinctAliases = aliases.filter { it.isNotBlank() && it != title }.distinct().take(12)
        val seasonCount = o.optInt("number_of_seasons", 0).coerceAtLeast(0)
        val nextEpisode = parseNextEpisode(o.optJSONObject("next_episode_to_air"))
        val tmdbId = o.optString("id").trim().takeIf { it.all(Char::isDigit) }.orEmpty()
        val imdbId = o.optJSONObject("external_ids")?.optString("imdb_id")?.trim().orEmpty()
        return RecDetail(summary = summary, genres = genres, cast = cast,
            backdrop = backdropUrl(o.optString("backdrop_path")), aliases = distinctAliases,
            seasonCount = seasonCount, nextEpisode = nextEpisode, tmdbId = tmdbId, imdbId = imdbId,
            nextAirDate = o.optJSONObject("next_episode_to_air")?.optString("air_date").orEmpty(),
            logo = parseLogo(o))
    }

    /** TMDB next_episode_to_air → "S2 E5 · 01-08"（缺字段则不拼）。纯函数。 */
    fun parseNextEpisode(next: JSONObject?): String {
        if (next == null) return ""
        val season = next.optInt("season_number", 0)
        val episode = next.optInt("episode_number", 0)
        if (season <= 0 || episode <= 0) return ""
        val date = next.optString("air_date").trim()
        val datePart = if (date.length >= 10) " · " + date.substring(5, 10) else ""
        return "S$season E$episode$datePart"
    }

    /** 一次读取整季缩略图。只按 episode_number 关联，空图、特别集和其它季不参与。 */
    internal fun parseSeasonStills(text: String, season: Int): Map<String, String> {
        val data = runCatching { JSONObject(text) }.getOrNull() ?: return emptyMap()
        if (data.optInt("season_number", -1) != season) return emptyMap()
        val episodes = data.optJSONArray("episodes") ?: return emptyMap()
        return buildMap {
            for (index in 0 until episodes.length()) {
                val episode = episodes.optJSONObject(index) ?: continue
                if (episode.optInt("season_number", season) != season) continue
                val number = episode.optInt("episode_number", -1).takeIf { it > 0 } ?: continue
                val path = episode.optString("still_path").trim()
                if (path.startsWith('/') && path.length > 1) put(number.toString(), imageUrl("w300", path))
            }
        }
    }

    internal fun seasonStills(http: OkHttpClient, tvId: String, season: Int): Map<String, String> {
        val id = tvId.toLongOrNull()?.takeIf { it > 0 } ?: return emptyMap()
        if (!isConfigured || season < 1) return emptyMap()
        return parseSeasonStills(get(http, "$BASE/tv/$id/season/$season?language=zh-CN"), season)
    }

    private fun get(http: OkHttpClient, url: String): String {
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer ${token}")
            .header("Accept", "application/json")
            .build()
        http.newCall(request).execute().use { r ->
            if (r.code == 401 || r.code == 403) throw java.io.IOException("TMDB Token 无效或未授权")
            if (r.code == 429) throw RateLimited()
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            return r.body?.string().orEmpty()
        }
    }

    override fun rows(http: OkHttpClient): List<RecRow> {
        if (!isConfigured) return emptyList()
        fun optional(path: String, defaultType: String): List<RecItem> = try {
            listPage(http, path, defaultType, 1).items
        } catch (e: RateLimited) { throw e } catch (e: Exception) { emptyList() }
        val week = optional("/trending/all/week", "movie")
        val day = optional("/trending/all/day", "movie")
        val nowPlaying = optional("/movie/now_playing", "movie")
        val topRated = optional("/movie/top_rated", "movie")
        val popularTv = optional("/tv/popular", "tv")
        if (listOf(week, day, nowPlaying, topRated, popularTv).all { it.isEmpty() }) throw java.io.IOException("TMDB 读取失败")
        return listOfNotNull(
            week.takeIf { it.isNotEmpty() }?.let { RecRow("tmdb_trending_week", "本周热门", it) },
            day.takeIf { it.isNotEmpty() }?.let { RecRow("tmdb_trending_day", "今日热门", it) },
            nowPlaying.takeIf { it.isNotEmpty() }?.let { RecRow("tmdb_now_playing", "正在热映", it) },
            topRated.takeIf { it.isNotEmpty() }?.let { RecRow("tmdb_top_rated", "高分佳作", it) },
            popularTv.takeIf { it.isNotEmpty() }?.let { RecRow("tmdb_popular_tv", "热门剧集", it) },
        )
    }

    override fun search(http: OkHttpClient, keyword: String): List<RecItem> {
        if (!isConfigured) return emptyList()
        val q = URLEncoder.encode(keyword.trim(), "UTF-8")
        return parseList(get(http, "$BASE/search/multi?language=zh-CN&query=$q&page=1"), "movie")
    }

    fun detail(http: OkHttpClient, item: RecItem): RecDetail {
        val type = if (item.mediaType == "tv") "tv" else "movie"
        return parseDetail(get(http, "$BASE/$type/${item.id}?language=zh-CN&append_to_response=credits,alternative_titles,external_ids,images&include_image_language=zh,ja,en,null"), type)
    }

    /** 按片名在 TMDB 里找最匹配的一部（猜你喜欢用；找不到 / 无 Token 返回 null）。 */
    fun searchFirst(http: OkHttpClient, keyword: String): RecItem? {
        if (!isConfigured) return null
        val wanted = GuessYouLike.normalize(keyword)
        if (wanted.isEmpty()) return null
        return search(http, keyword).firstOrNull { GuessYouLike.normalize(it.title) == wanted }
            ?: search(http, keyword).firstOrNull()
    }

    /** TMDB /recommendations：与 [item] 同类的推荐（无 Token / 失败返回空）。 */
    fun recommendationsFor(http: OkHttpClient, item: RecItem): List<RecItem> {
        if (!isConfigured) return emptyList()
        val type = if (item.mediaType == "tv") "tv" else "movie"
        return runCatching { parseList(get(http, "$BASE/$type/${item.id}/recommendations?language=zh-CN&page=1"), type) }
            .getOrDefault(emptyList())
    }

    /** 流媒体平台 discover 第 page 页（默认 tv；列表页可切 movie）。无 Token 返回空页，不抛异常。 */
    fun discoverPage(http: OkHttpClient, platform: TmdbPlatform, mediaType: String = platform.mediaType, page: Int = 1): RecPage {
        if (!isConfigured) return RecPage(page = page.coerceAtLeast(1), totalPages = 1)
        val p = parseListPage(get(http, discoverUrl(platform, mediaType, page)), mediaType)
        return p.copy(items = rankRecItems(p.items))
    }

    fun discover(http: OkHttpClient, platform: TmdbPlatform, page: Int = 1): List<RecItem> =
        discoverPage(http, platform, platform.mediaType, page).items

    /** TMDB 榜单 / 列表第 page 页（trending / now_playing / top_rated / popular 等）。无 Token 返回空页，不抛异常。 */
    fun listPage(http: OkHttpClient, path: String, defaultMediaType: String = "movie", page: Int = 1): RecPage {
        if (!isConfigured) return RecPage(page = page.coerceAtLeast(1), totalPages = 1)
        val p = parseListPage(get(http, listUrl(path, page)), defaultMediaType)
        // 首页提质：无图 / 低票数 / 冷门小语种条目沉底（丢掉完全无图的），热度 + 票数 + 评分 + 横版剧照优先。
        return p.copy(items = rankRecItems(p.items))
    }
}

// ---------------- AniList 季度榜（免 Key） ----------------

object AniListProvider : RecommendProvider {
    override val id = "anilist_season"
    override val name = "AniList 季度榜"
    override val typeLabel = "本季热门 · 高分动画"
    override val credit = "动画榜单来自 AniList"
    private const val Endpoint = "https://graphql.anilist.co"

    data class Raw(
        val id: Long,
        val native: String,
        val romaji: String,
        val cover: String,
        val banner: String,
        val score: Double,
        val year: String,
        val genres: List<String>,
        val description: String,
    )

    /** AniList GraphQL 返回 → Raw 列表。纯函数（坏条目跳过）。 */
    fun parse(text: String): List<Raw> {
        val media = runCatching { JSONObject(text.trim()) }.getOrNull()
            ?.optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media") ?: return emptyList()
        return (0 until media.length()).mapNotNull { i ->
            val o = media.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optLong("id", 0L)
            if (id <= 0L) return@mapNotNull null
            val t = o.optJSONObject("title")
            val native = t?.optString("native").orEmpty().takeIf { it != "null" }.orEmpty().trim()
            val romaji = t?.optString("romaji").orEmpty().takeIf { it != "null" }.orEmpty().trim()
            if (native.isEmpty() && romaji.isEmpty()) return@mapNotNull null
            val cover = o.optJSONObject("coverImage")?.let { it.optString("extraLarge").ifBlank { it.optString("large") } }.orEmpty()
            val genres = o.optJSONArray("genres")?.let { g -> (0 until g.length()).map { g.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
            Raw(
                id = id,
                native = native,
                romaji = romaji,
                cover = cover,
                banner = o.optString("bannerImage").takeIf { it != "null" }.orEmpty(),
                score = o.optInt("averageScore", 0) / 10.0,
                year = o.optInt("seasonYear", 0).takeIf { it > 0 }?.toString().orEmpty(),
                genres = genres,
                description = VodParser.stripHtml(o.optString("description").takeIf { it != "null" }.orEmpty()).trim(),
            )
        }
    }

    /** 当前动画季度（12–2 月 = WINTER，3–5 = SPRING，6–8 = SUMMER，9–11 = FALL）。纯函数。 */
    fun currentSeason(now: Calendar = Calendar.getInstance()): Pair<String, Int> {
        val month = now.get(Calendar.MONTH) + 1
        val season = when (month) {
            in 1..3, 12 -> "WINTER"
            in 4..6 -> "SPRING"
            in 7..9 -> "SUMMER"
            else -> "FALL"
        }
        val year = now.get(Calendar.YEAR)
        return season to year
    }

    fun query(sort: String, season: String? = null, year: Int? = null, perPage: Int = 20): String {
        val filters = buildString {
            append("type: ANIME, isAdult: false, sort: $sort")
            if (season != null) append(", season: $season")
            if (year != null) append(", seasonYear: $year")
        }
        return "query { Page(perPage: $perPage) { media($filters) { id title { romaji native } " +
            "coverImage { extraLarge large } bannerImage averageScore seasonYear genres description(asHtml: false) } } }"
    }

    private fun post(http: OkHttpClient, query: String): String {
        val body = JSONObject().put("query", query).toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url(Endpoint).header("Accept", "application/json").post(body).build()
        http.newCall(request).execute().use { r ->
            if (r.code == 403 || r.code == 412 || r.code == 418 || r.code == 429) throw RateLimited()
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            return r.body?.string().orEmpty()
        }
    }

    private fun bgmHeaders() = mapOf("User-Agent" to BangumiClient.UserAgent, "Accept" to "application/json")

    private fun fetchBgm(http: OkHttpClient, url: String): String {
        val request = Request.Builder().url(url).apply { bgmHeaders().forEach { (k, v) -> header(k, v) } }.build()
        http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            return r.body?.string().orEmpty()
        }
    }

    private fun toRecItems(http: OkHttpClient, raws: List<Raw>): List<RecItem> {
        val picked = raws.filter { it.native.isNotBlank() || it.romaji.isNotBlank() }.take(18)
        val names = runBlocking {
            val gate = Semaphore(4)
            picked.map { r ->
                async {
                    gate.withPermit {
                        withTimeoutOrNull(6_000) {
                            val keyword = r.native.ifBlank { r.romaji }
                            try {
                                val text = fetchBgm(http, "https://api.bgm.tv/search/subject/${URLEncoder.encode(keyword, "UTF-8")}?type=2&responseGroup=small&max_results=5")
                                AniListRecommend.chineseNameFrom(text, r.native.ifBlank { r.romaji })
                            } catch (e: Exception) { null }
                        }
                    }
                }
            }.map { it.await() }
        }
        return picked.zip(names).mapNotNull { (r, cn) ->
            cn ?: return@mapNotNull null
            RecItem(
                providerId = id,
                id = r.id.toString(),
                title = cn.first,
                cover = r.cover,
                score = r.score,
                year = r.year,
                summary = r.description,
                anime = true,
                backdrop = r.banner,
                genres = r.genres.map(::zhGenre).distinct(),
                aliases = listOf(r.native, r.romaji).map { it.trim() }.filter { it.isNotEmpty() && it != cn.first }.distinct(),
            )
        }
    }

    override fun rows(http: OkHttpClient): List<RecRow> {
        val (season, year) = currentSeason()
        val seasonal = try { parse(post(http, query("POPULARITY_DESC", season, year, 20))) } catch (e: RateLimited) { throw e } catch (e: Exception) { emptyList() }
        val top = try { parse(post(http, query("SCORE_DESC", null, null, 20))) } catch (e: RateLimited) { throw e } catch (e: Exception) { emptyList() }
        if (seasonal.isEmpty() && top.isEmpty()) throw java.io.IOException("AniList 读取失败")
        val seasonalItems = toRecItems(http, seasonal)
        val topItems = toRecItems(http, top.filter { r -> seasonal.none { it.id == r.id } })
        return listOfNotNull(
            seasonalItems.takeIf { it.isNotEmpty() }?.let { RecRow("al_seasonal", "本季热门", it) },
            topItems.takeIf { it.isNotEmpty() }?.let { RecRow("al_top", "高分动画", it) },
        )
    }

    override fun search(http: OkHttpClient, keyword: String): List<RecItem> = emptyList()
}
