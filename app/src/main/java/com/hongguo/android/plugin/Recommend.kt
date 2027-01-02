package com.hongguo.android.plugin

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import kotlin.math.roundToInt

/*
 * d16（用户 16:35–16:48）：页面管理里单独一组「推荐」（与用户自己的「资源」分开）：Bangumi（动漫）、豆瓣（电影 + 剧集）、
 * TVmaze（剧集）。推荐源只做推荐：浏览、搜索、看详情；不提供播放——详情主按钮是「在我的源里查找」。
 * 每家是一个 [RecommendProvider] 实现，以后加 TMDB 只要再写一个实现（key 从 local.properties 注入 BuildConfig）。
 *
 * 豆瓣是网页用的非官方接口：低频请求、结果按会话缓存；失败 / 被限流（403/418/429）就把豆瓣标成不可用，
 * 这次启动内不再请求，「推荐」组里静默隐藏它，不重试轰炸，不影响其他功能。
 */

/** 推荐条目（统一后的展示数据）。 */
data class RecItem(
    val providerId: String,
    val id: String,
    val title: String,
    val cover: String,
    val score: Double = 0.0,
    val year: String = "",
    val subtitle: String = "",
    val summary: String = "",
    /** 动漫 / 影视：「在我的源里查找」优先搜哪类源。 */
    val anime: Boolean = false,
    /** d19：横版剧照（豆瓣榜单条目自带；没有就用竖版海报裁切）。 */
    val backdrop: String = "",
    /** d19：类型（豆瓣 card_subtitle 第三段 / TVmaze genres / Bangumi 平台）。 */
    val genres: List<String> = emptyList(),
    /** d19：豆瓣条目类型 movie / tv（取详情与演员用）。 */
    val mediaType: String = "",
    /** beta 11：别名 / 原名（Bangumi 的 name / name_cn 等），宽搜兜底与严配用。 */
    val aliases: List<String> = emptyList(),
    /** 首页提质（TMDB 列表自带）：热度 popularity，0 = 来源没给（豆瓣 / Bangumi 等）。 */
    val popularity: Double = 0.0,
    /** 首页提质（TMDB 列表自带）：票数 vote_count，0 = 来源没给。 */
    val voteCount: Int = 0,
    /** 首页提质（TMDB 列表自带）：原始语种 original_language（zh / en / ja / es …），空 = 来源没给。 */
    val originalLanguage: String = "",
)

/** d19：推荐详情补充（简介、类型、演员 / 角色）。都来自对应推荐源的真实接口，取不到就空。下一包：TMDB 详情额外带高清 backdrop 与 aliases（原名 / 别名，供宽搜严配）。 */
data class RecPerson(val name: String, val role: String, val avatar: String)
data class RecDetail(
    val summary: String = "",
    val genres: List<String> = emptyList(),
    val cast: List<RecPerson> = emptyList(),
    val backdrop: String = "",
    val aliases: List<String> = emptyList(),
    /** TMDB 详情：总季数。 */
    val seasonCount: Int = 0,
    /** TMDB 详情 next_episode_to_air：如 "S2 E5 · 01-08"；没有为空。 */
    val nextEpisode: String = "",
    /** 第 4 波：外部链接小胶囊（TMDB / IMDb，有才显示）。 */
    val tmdbId: String = "",
    val imdbId: String = "",
    /** 第 4.1 刀：透明剧名 Logo（TMDB images.logos，优先中文 / 日文 / 英文）；为空表示没有。 */
    val logo: String = "",
    /** 与缩略文案分开保留完整年月日，跨年时不猜年份。 */
    val nextAirDate: String = "",
)

/** 豆瓣 card_subtitle「2026 / 美国 英国 / 奇幻 冒险 / 导演 / 演员」→ 类型（第三段）。纯函数。 */
fun doubanGenres(cardSubtitle: String): List<String> =
    cardSubtitle.split('/').map { it.trim() }.getOrNull(2)?.split(' ')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

/** 推荐首页的一行。 */
data class RecRow(val key: String, val title: String, val items: List<RecItem>)

interface RecommendProvider {
    val id: String
    val name: String
    val typeLabel: String
    /** 数据来源署名（显示在推荐首页底部）。 */
    val credit: String
    /** 首页的几行（可能抛出网络错误）。 */
    fun rows(http: OkHttpClient): List<RecRow>
    fun search(http: OkHttpClient, keyword: String): List<RecItem>
}

class RateLimited : java.io.IOException("请求太频繁")

private fun OkHttpClient.getText(url: String, headers: Map<String, String> = emptyMap()): String {
    val b = Request.Builder().url(url)
    headers.forEach { (k, v) -> b.header(k, v) }
    newCall(b.build()).execute().use { r ->
        if (r.code == 403 || r.code == 418 || r.code == 429) throw RateLimited()
        if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
        return r.body?.string().orEmpty()
    }
}

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

// ---------------- Bangumi ----------------

object BangumiRecommend : RecommendProvider {
    override val id = "bangumi"
    override val name = "Bangumi"
    override val typeLabel = "动漫推荐"
    override val credit = "番剧信息来自 Bangumi 番组计划"
    private val headers = mapOf("User-Agent" to BangumiClient.UserAgent, "Accept" to "application/json")

    fun fromSubject(s: BangumiSubject): RecItem {
        val aliases = listOf(s.name, s.nameCn).map { it.trim() }.filter { it.isNotEmpty() && it != s.title }.distinct()
        return RecItem(id, s.id.toString(), s.title, s.cover, s.score, s.airDate.take(4), s.platform, s.summary, anime = true,
            genres = listOf("动画"), aliases = aliases)
    }

    override fun rows(http: OkHttpClient): List<RecRow> {
        val days = BangumiParser.parseCalendar(http.getText("https://api.bgm.tv/calendar", headers))
        val ordered = bangumiDaysFromToday(days, bangumiToday())
        return ordered.mapIndexedNotNull { i, d ->
            val items = d.items.filter { it.cover.isNotBlank() }.map(::fromSubject)
            if (items.isEmpty()) null else RecRow("bgm_${d.weekday}", if (i == 0) "今日放送 · ${d.label}" else d.label, items)
        }
    }

    fun detail(http: OkHttpClient, item: RecItem): RecDetail {
        val text = http.getText("https://api.bgm.tv/v0/subjects/${item.id}/characters", headers)
        val array = JSONArray(text.trim())
        val cast = (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("name").trim().ifEmpty { return@mapNotNull null }
            val actor = o.optJSONArray("actors")?.optJSONObject(0)?.optString("name")?.trim().orEmpty()
            val img = o.optJSONObject("images")?.let { it.optString("grid").ifBlank { it.optString("small") } }.orEmpty()
            RecPerson(name, listOf(o.optString("relation").trim(), actor.takeIf { it.isNotEmpty() }?.let { "CV $it" }.orEmpty())
                .filter { it.isNotEmpty() }.joinToString(" · "), img)
        }.take(20)
        return RecDetail(summary = item.summary, cast = cast)
    }

    override fun search(http: OkHttpClient, keyword: String): List<RecItem> {
        val text = http.getText("https://api.bgm.tv/search/subject/${enc(keyword)}?type=2&responseGroup=large&max_results=25", headers)
        val list = JSONObject(text.trim()).optJSONArray("list") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            BangumiParser.parseSubject(o)?.let(::fromSubject)
        }
    }
}

// ---------------- 豆瓣 ----------------

object DoubanRecommend : RecommendProvider {
    override val id = "douban"
    override val name = "豆瓣"
    override val typeLabel = "电影 · 剧集推荐"
    override val credit = "影视信息来自豆瓣"
    private const val Base = "https://m.douban.com/rexxar/api/v2"
    private val headers = mapOf(
        "Referer" to "https://movie.douban.com/",
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36",
        "Accept" to "application/json",
    )

    fun parseHot(text: String): List<RecItem> {
        val root = JSONObject(text.trim())
        // d19：榜单（subject_collection）条目同样字段，另带横版剧照 photos。
        val items = root.optJSONArray("items") ?: root.optJSONArray("subject_collection_items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val o = items.optJSONObject(i) ?: return@mapNotNull null
            val title = o.optString("title").trim()
            val id = o.optString("id").trim()
            if (title.isEmpty() || id.isEmpty()) return@mapNotNull null
            val pic = o.optJSONObject("pic")?.let { it.optString("large").ifBlank { it.optString("normal") } }.orEmpty()
            val sub = o.optString("card_subtitle").trim()
            val photo = o.optJSONArray("photos")?.optString(0)?.trim().orEmpty()
            RecItem(this.id, id, title, pic.ifBlank { o.optString("cover_url").trim() },
                o.optJSONObject("rating")?.optDouble("value", 0.0)?.takeIf { !it.isNaN() } ?: 0.0,
                year = sub.substringBefore('/').trim().takeIf { it.length == 4 && it.all(Char::isDigit) }.orEmpty(),
                subtitle = sub.substringAfter('/', "").trim(), anime = sub.contains("动画"),
                backdrop = photo, genres = doubanGenres(sub), mediaType = o.optString("type").trim().ifEmpty { "tv" })
        }
    }

    fun parseSearch(text: String): List<RecItem> {
        val items = JSONObject(text.trim()).optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val wrap = items.optJSONObject(i) ?: return@mapNotNull null
            val t = wrap.optJSONObject("target") ?: return@mapNotNull null
            val type = wrap.optString("target_type")
            if (type != "movie" && type != "tv") return@mapNotNull null
            val title = t.optString("title").trim()
            val id = t.optString("id").trim()
            if (title.isEmpty() || id.isEmpty()) return@mapNotNull null
            val sub = t.optString("card_subtitle").trim()
            RecItem(this.id, id, title, t.optString("cover_url").trim(),
                t.optJSONObject("rating")?.optDouble("value", 0.0)?.takeIf { !it.isNaN() } ?: 0.0,
                year = t.optString("year").trim(), subtitle = sub, anime = sub.contains("动画"),
                genres = doubanGenres(sub), mediaType = type)
        }
    }

    /**
     * d19（推荐页照卡皮巴拉录屏分区）：热门电影 / 热门剧集各取 30（前 10 做「趋势」），另加国产剧、全球口碑剧集榜、综艺。
     * 前两行必须成功；后几行各自失败就不出那一行（不让一行失败拖垮整家）。被限流照旧整家停用。
     */
    override fun rows(http: OkHttpClient): List<RecRow> {
        val movie = parseHot(http.getText("$Base/subject/recent_hot/movie?start=0&limit=30", headers))
        val tv = parseHot(http.getText("$Base/subject/recent_hot/tv?start=0&limit=30", headers))
        fun optional(url: String): List<RecItem> = try { parseHot(http.getText(url, headers)) }
            catch (e: RateLimited) { throw e } catch (e: Exception) { emptyList() }
        val domestic = optional("$Base/subject/recent_hot/tv?start=0&limit=20&category=tv&type=tv_domestic")
        val global = optional("$Base/subject_collection/tv_global_best_weekly/items?start=0&count=20")
        val show = optional("$Base/subject/recent_hot/tv?start=0&limit=20&category=show&type=show")
        return listOfNotNull(
            movie.takeIf { it.isNotEmpty() }?.let { RecRow("db_movie", "热门电影", it) },
            tv.takeIf { it.isNotEmpty() }?.let { RecRow("db_tv", "热门剧集", it) },
            domestic.takeIf { it.isNotEmpty() }?.let { RecRow("db_domestic", "热门国产剧", it) },
            global.takeIf { it.isNotEmpty() }?.let { RecRow("db_global", "全球口碑剧集", it) },
            show.takeIf { it.isNotEmpty() }?.let { RecRow("db_show", "热门综艺", it) },
        )
    }

    fun detail(http: OkHttpClient, item: RecItem): RecDetail {
        val type = item.mediaType.ifBlank { "tv" }
        val o = JSONObject(http.getText("$Base/$type/${item.id}", headers).trim())
        val genres = o.optJSONArray("genres")?.let { g -> (0 until g.length()).map { g.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
        val cast = try {
            val c = JSONObject(http.getText("$Base/$type/${item.id}/credits", headers).trim()).optJSONArray("items")
            if (c == null) emptyList() else (0 until c.length()).mapNotNull { i ->
                val p = c.optJSONObject(i) ?: return@mapNotNull null
                val name = p.optString("name").trim().ifEmpty { return@mapNotNull null }
                RecPerson(name, p.optString("simple_character").ifBlank { p.optString("character") }.trim(),
                    p.optJSONObject("avatar")?.let { it.optString("normal").ifBlank { it.optString("large") } }.orEmpty())
            }.take(20)
        } catch (e: RateLimited) { throw e } catch (e: Exception) { emptyList() }
        return RecDetail(summary = o.optString("intro").trim(), genres = genres, cast = cast)
    }

    override fun search(http: OkHttpClient, keyword: String): List<RecItem> =
        parseSearch(http.getText("$Base/search/movie?q=${enc(keyword)}&start=0&count=20", headers))
}

// ---------------- TVmaze ----------------

object TvMazeRecommend : RecommendProvider {
    override val id = "tvmaze"
    override val name = "TVmaze"
    override val typeLabel = "剧集推荐"
    override val credit = "剧集信息来自 TVmaze（CC BY-SA）"
    private const val Base = "https://api.tvmaze.com"

    private fun show(o: JSONObject): RecItem? {
        val id = o.optLong("id").takeIf { it > 0 } ?: return null
        val title = o.optString("name").trim().ifEmpty { return null }
        val image = o.optJSONObject("image")?.let { it.optString("original").ifBlank { it.optString("medium") } }.orEmpty()
            .let { if (it.startsWith("http://")) "https://" + it.removePrefix("http://") else it }
        val genres = o.optJSONArray("genres")?.let { g -> (0 until g.length()).map { g.optString(it) } }.orEmpty()
        val premiered = o.optString("premiered").takeIf { it != "null" }.orEmpty()
        return RecItem(this.id, id.toString(), title, image,
            o.optJSONObject("rating")?.optDouble("average", 0.0)?.takeIf { !it.isNaN() } ?: 0.0,
            year = premiered.take(4), subtitle = (listOfNotNull(o.optString("type").takeIf { it.isNotBlank() && it != "null" }) + genres.take(2)).joinToString(" "),
            summary = VodParser.stripHtml(o.optString("summary").takeIf { it != "null" }.orEmpty()),
            anime = genres.any { it.equals("Anime", true) }, genres = genres.map(::zhGenre))
    }

    /** 当天节目单 → 去重后的剧（有海报的在前）。 */
    fun parseSchedule(text: String): List<RecItem> {
        val array = JSONArray(text.trim())
        val seen = HashSet<String>()
        return (0 until array.length()).mapNotNull { i ->
            val ep = array.optJSONObject(i) ?: return@mapNotNull null
            val s = ep.optJSONObject("show") ?: ep.optJSONObject("_embedded")?.optJSONObject("show") ?: return@mapNotNull null
            show(s)?.takeIf { seen.add(it.id) }
        }.sortedByDescending { if (it.cover.isNotBlank()) 1 else 0 }
    }

    fun parseSearch(text: String): List<RecItem> {
        val array = JSONArray(text.trim())
        return (0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.optJSONObject("show")?.let(::show) }
    }

    override fun rows(http: OkHttpClient): List<RecRow> {
        val web = parseSchedule(http.getText("$Base/schedule/web")).filter { it.cover.isNotBlank() }.take(24)
        val us = parseSchedule(http.getText("$Base/schedule?country=US")).filter { it.cover.isNotBlank() }.take(24)
        return listOfNotNull(
            web.takeIf { it.isNotEmpty() }?.let { RecRow("tm_web", "今日上线 · 流媒体", it) },
            us.takeIf { it.isNotEmpty() }?.let { RecRow("tm_us", "今日播出 · 美国", it) },
        )
    }

    override fun search(http: OkHttpClient, keyword: String): List<RecItem> = parseSearch(http.getText("$Base/search/shows?q=${enc(keyword)}"))

    fun detail(http: OkHttpClient, item: RecItem): RecDetail {
        val array = JSONArray(http.getText("$Base/shows/${item.id}/cast").trim())
        val cast = (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val person = o.optJSONObject("person") ?: return@mapNotNull null
            val name = person.optString("name").trim().ifEmpty { return@mapNotNull null }
            val img = (o.optJSONObject("character")?.optJSONObject("image") ?: person.optJSONObject("image"))?.optString("medium").orEmpty()
                .let { if (it.startsWith("http://")) "https://" + it.removePrefix("http://") else it }
            RecPerson(name, o.optJSONObject("character")?.optString("name")?.trim().orEmpty(), img)
        }.take(20)
        return RecDetail(summary = item.summary, genres = item.genres, cast = cast)
    }
}

// d21：加 B 站榜单与 AniList 动画趋势（见 RecommendMore.kt）。
// 下一包：加 TMDB（需 local.properties 里的 Token）与 AniList 季度榜（免 Key；见 RecommendOpen.kt）。
val RecommendProviders: List<RecommendProvider> = listOf(
    BangumiRecommend, DoubanRecommend, TvMazeRecommend, BilibiliRecommend, AniListRecommend, AniListProvider, TmdbProvider,
)

/** 某推荐源当前是否可用：TMDB 没有配置 Token 时优雅隐藏（不请求、不出行、不报错）。 */
fun RecommendProvider.isAvailable(): Boolean = this != TmdbProvider || TmdbProvider.isConfigured

/**
 * d18（用户 2026-12-31「推荐要只有一个 然后里面啥都可以搜到」）：页面管理里只有一个「推荐」。
 * Bangumi / 豆瓣 / TVmaze 退成它的内部数据来源：首页各家的行混排，某家失败 / 被限流就静默不出它那几行；
 * 在「推荐」里搜索 = 三家推荐数据 + 用户自己加的全部资源一起搜（见 RecommendScreens.kt 的 UnifiedRecommendSearch）。
 * 它本身不请求网络，[rows] / [search] 不会被调用。
 */
object AllRecommend : RecommendProvider {
    override val id = "all"
    override val name = "推荐"
    override val typeLabel = "动漫 · 电影 · 剧集"
    override val credit = ""
    override fun rows(http: OkHttpClient): List<RecRow> = emptyList()
    override fun search(http: OkHttpClient, keyword: String): List<RecItem> = emptyList()
}

fun recommendProvider(id: String): RecommendProvider? =
    if (id == AllRecommend.id) AllRecommend else RecommendProviders.firstOrNull { it.id == id }

/** 某个推荐入口背后实际要请求的数据来源（「推荐」= 各家；老版本存下的单家 id 也按各家处理）。 */
fun recommendSourcesOf(id: String, blocked: Set<String>): List<RecommendProvider> =
    RecommendProviders.filter { it.id !in blocked && it.isAvailable() }

/** 交错合并：每家第 1 行、每家第 2 行……（动漫 / 电影 / 剧集混排，不是一家排完再下一家）。纯函数。 */
fun <T> interleave(lists: List<List<T>>): List<T> {
    val out = ArrayList<T>()
    val max = lists.maxOfOrNull { it.size } ?: 0
    for (i in 0 until max) lists.forEach { l -> l.getOrNull(i)?.let(out::add) }
    return out
}

/** 「推荐」首页：把各家的首页状态合成一份。全部失败才算出错；有一家还在读就是 loading。纯函数。 */
fun mergeRecHomes(homes: Map<String, RecHomeUi>, sources: List<RecommendProvider>): RecHomeUi {
    val uis = sources.map { homes[it.id] ?: RecHomeUi() }
    val rows = interleave(uis.map { ui -> ui.rows.filter { it.items.isNotEmpty() } })
    val loading = uis.any { it.loading }
    return RecHomeUi(loading = loading, rows = rows, error = if (!loading && rows.isEmpty()) "暂时不可用" else null)
}

/**
 * 轮播：各家第一行交错取有图的中文作品。首页提质：每家优先「带横版 backdrop + 票数 / 热度高」的作品，
 * 没有热度数据的来源（豆瓣 / Bangumi 等）按原顺序稳定排序。纯函数。
 */
fun mergedRecSlides(homes: Map<String, RecHomeUi>, sources: List<RecommendProvider>): List<RecItem> =
    interleave(sources.map { p ->
        homes[p.id]?.rows?.firstOrNull { r -> r.items.any(::isChineseRecItem) }?.items.orEmpty()
            .filter { (it.cover.isNotBlank() || it.backdrop.isNotBlank()) && isChineseRecItem(it) }
            .withIndex()
            .sortedWith(compareByDescending<IndexedValue<RecItem>> { it.value.backdrop.isNotBlank() }
                .thenByDescending { recQualityScore(it.value) }.thenBy { it.index })
            .map { it.value }.take(4)
    }).withIndex()
        // 各家混排后再按质量排一次：带横版剧照 + 高热度（票数 / 评分 / 主流语种）的作品领衔 Hero。
        .sortedWith(compareByDescending<IndexedValue<RecItem>> { it.value.backdrop.isNotBlank() }
            .thenByDescending { recQualityScore(it.value) }.thenBy { it.index })
        .map { it.value }

/**
 * d20（用户 beta 7 真机：轮播和分区里出现 КСТАТИ / Большая Прожарка 这类俄文、英文条目）：片名里有汉字、
 * 且不含日文假名 / 西里尔 / 拉丁字母为主的才算中文条目。标题中文化（beta 9）之前，没有中文名的外文条目不进轮播和中文分区。纯函数。
 */
fun isChineseTitle(title: String): Boolean {
    val t = title.trim()
    if (t.isEmpty()) return false
    var han = 0; var latin = 0
    for (ch in t) {
        val block = Character.UnicodeBlock.of(ch)
        when {
            block == Character.UnicodeBlock.HIRAGANA || block == Character.UnicodeBlock.KATAKANA ||
                block == Character.UnicodeBlock.CYRILLIC || block == Character.UnicodeBlock.HANGUL_SYLLABLES -> return false
            Character.isIdeographic(ch.code) -> han++
            ch in 'a'..'z' || ch in 'A'..'Z' -> latin++
        }
    }
    return han > 0 && han >= latin / 3
}

fun isChineseRecItem(item: RecItem): Boolean = isChineseTitle(item.title)

/** 首页提质：条目上至少有一张图（竖版海报或横版剧照），无图条目不占推荐位。纯函数。 */
fun hasRecImage(item: RecItem): Boolean = item.cover.isNotBlank() || item.backdrop.isNotBlank()

/** 首页提质：主流语种（中 / 英 / 日 / 韩）优先，冷门小语种条目不占前排。 */
private val MainstreamRecLangs = setOf("zh", "en", "ja", "ko")

/**
 * 推荐首页的质量分（越高越该排前面，满分约 110）。纯函数，不依赖网络：
 *  - 评分 0–35（8 分 ≈ 28）；
 *  - 票数置信 0–25（对数曲线：3 票 ≈ 6，2000 票以上满分）——避免「10 分 3 票」的冷门片压过真正热门；
 *  - 热度 popularity 0–20（100 封顶）；
 *  - 横版 backdrop +12（Hero 轮播 / 横卡首要素材）、竖版海报 +4；
 *  - 中文标题 +8；主流语种 +6。
 */
fun recQualityScore(item: RecItem): Double {
    val rating = item.score.coerceIn(0.0, 10.0) / 10.0 * 35.0
    val votes = if (item.voteCount <= 0) 0.0 else
        (kotlin.math.ln(item.voteCount + 1.0) / kotlin.math.ln(2001.0)).coerceIn(0.0, 1.0) * 25.0
    val pop = (item.popularity.coerceAtLeast(0.0) / 100.0).coerceAtMost(1.0) * 20.0
    val backdrop = if (item.backdrop.isNotBlank()) 12.0 else 0.0
    val poster = if (item.cover.isNotBlank()) 4.0 else 0.0
    val zh = if (isChineseTitle(item.title)) 8.0 else 0.0
    val lang = if (item.originalLanguage.trim().lowercase() in MainstreamRecLangs) 6.0 else 0.0
    return rating + votes + pop + backdrop + poster + zh + lang
}

/**
 * 推荐首页 / 列表的质量重排：默认丢掉完全无图的条目，其余按 [recQualityScore] 降序（同分保持原顺序）。
 * 只用于首页与 TMDB 列表展示，搜索的相关性排序不经过这里。纯函数。
 */
fun rankRecItems(items: List<RecItem>, dropImageless: Boolean = true): List<RecItem> =
    items.filter { !dropImageless || hasRecImage(it) }
        .withIndex()
        .sortedWith(compareByDescending<IndexedValue<RecItem>> { recQualityScore(it.value) }.thenBy { it.index })
        .map { it.value }

/** 首页底部署名：实际出了内容的那几家。 */
fun mergedRecCredit(homes: Map<String, RecHomeUi>, sources: List<RecommendProvider>): String =
    sources.filter { p -> homes[p.id]?.rows?.any { it.items.isNotEmpty() } == true }.joinToString("；") { it.credit }

data class RecHomeUi(val loading: Boolean = true, val rows: List<RecRow> = emptyList(), val error: String? = null)
data class RecSearchUi(val query: String = "", val loading: Boolean = false, val items: List<RecItem> = emptyList(), val error: String? = null)

/** 推荐源仓库：每个 provider 首页按会话 + 24h 本地磁盘缓存；被限流的 provider 本次启动内标为不可用（页面管理里隐藏）。 */
class RecommendRepository(
    private val http: OkHttpClient,
    private val cache: RecDiskCache = RecDiskCache(null),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _home = MutableStateFlow<Map<String, RecHomeUi>>(emptyMap())
    val home: StateFlow<Map<String, RecHomeUi>> = _home.asStateFlow()
    private val _search = MutableStateFlow<Map<String, RecSearchUi>>(emptyMap())
    val search: StateFlow<Map<String, RecSearchUi>> = _search.asStateFlow()
    private val _blocked = MutableStateFlow<Set<String>>(emptySet())
    /** 被限流 / 拒绝的推荐源（本次启动内隐藏）。 */
    val blocked: StateFlow<Set<String>> = _blocked.asStateFlow()
    private val searchJobs = HashMap<String, Job>()
    private val searchCache = HashMap<String, List<RecItem>>()
    private val loadingHome = HashSet<String>()

    var selected: RecItem? = null
    /** d19：分区标题「>」打开的完整列表。 */
    var selectedSection: RecSection? = null

    private val _details = MutableStateFlow<Map<String, RecDetail>>(emptyMap())
    /** d19：推荐详情补充（简介 / 类型 / 演员），按「源:id」缓存本次启动。 */
    val details: StateFlow<Map<String, RecDetail>> = _details.asStateFlow()
    private val loadingDetails = HashSet<String>()

    fun ensureDetail(item: RecItem) {
        val key = "${item.providerId}:${item.id}"
        if (_details.value.containsKey(key) || item.providerId in _blocked.value) return
        synchronized(loadingDetails) { if (!loadingDetails.add(key)) return }
        scope.launch {
            val d = try {
                when (item.providerId) {
                    DoubanRecommend.id -> DoubanRecommend.detail(http, item)
                    TvMazeRecommend.id -> TvMazeRecommend.detail(http, item)
                    BangumiRecommend.id -> BangumiRecommend.detail(http, item)
                    BilibiliRecommend.id -> BilibiliRecommend.detail(http, item)
                    AniListRecommend.id -> RecDetail(summary = item.summary, genres = item.genres)
                    AniListProvider.id -> RecDetail(summary = item.summary, genres = item.genres, backdrop = item.backdrop, aliases = item.aliases)
                    TmdbProvider.id -> TmdbProvider.detail(http, item)
                    else -> RecDetail()
                }
            } catch (e: CancellationException) { throw e }
            catch (e: RateLimited) { _blocked.update { it + item.providerId }; RecDetail() }
            catch (e: Exception) { null }
            if (d != null) _details.update { it + (key to d) }
            synchronized(loadingDetails) { loadingDetails.remove(key) }
        }
    }

    fun loadHome(providerId: String, force: Boolean = false) {
        val p = recommendProvider(providerId) ?: return
        if (providerId in _blocked.value) return
        if (!p.isAvailable()) { _home.update { it + (providerId to RecHomeUi(loading = false)) }; return }
        val cur = _home.value[providerId]
        if (!force && cur != null && cur.error == null && (cur.rows.isNotEmpty())) return
        synchronized(loadingHome) { if (!loadingHome.add(providerId)) return }
        // 24 小时（86400s）本地结果缓存：新鲜就秒开，不重复请求（防限流）。
        if (!force) {
            val cached = cache.get("home:$providerId")?.let { runCatching { recRowsFromJson(it) }.getOrNull() }.orEmpty()
            if (cached.isNotEmpty()) {
                _home.update { it + (providerId to RecHomeUi(loading = false, rows = cached)) }
                synchronized(loadingHome) { loadingHome.remove(providerId) }
                return
            }
        }
        _home.update { it + (providerId to RecHomeUi(loading = true)) }
        scope.launch {
            val next = try {
                val rows = p.rows(http)
                if (rows.isNotEmpty()) cache.put("home:$providerId", recRowsToJson(rows))
                RecHomeUi(loading = false, rows = rows)
            }
            catch (e: CancellationException) { throw e }
            catch (e: RateLimited) { _blocked.update { it + providerId }; RecHomeUi(loading = false, error = "暂时不可用") }
            catch (e: Exception) { RecHomeUi(loading = false, error = "推荐加载失败（${e.message ?: "网络错误"}）") }
            _home.update { it + (providerId to next) }
            synchronized(loadingHome) { loadingHome.remove(providerId) }
        }
    }

    private val _previews = MutableStateFlow<Map<String, List<RecItem>>>(emptyMap())
    /** 流媒体平台卡片背景用的真实剧集海报（每个平台前 3 部热门剧集），异步加载、24h 缓存。 */
    val platformPreviews: StateFlow<Map<String, List<RecItem>>> = _previews.asStateFlow()
    private var previewsLoaded = false

    /** 启动时后台预取每个流媒体平台前 3 部真实剧集海报（给首页「流媒体平台」叠放卡片做背景）；有缓存先给缓存。 */
    fun loadPlatformPreviews() {
        if (!TmdbProvider.isConfigured || previewsLoaded) return
        previewsLoaded = true
        scope.launch {
            TmdbProvider.STREAMING.forEach { platform ->
                val key = "tmdb_preview:${platform.id}"
                val cached = cache.get(key)?.let { recRowsFromJson(it).firstOrNull()?.items }.orEmpty()
                if (cached.isNotEmpty()) { _previews.update { it + (platform.id to cached) }; return@forEach }
                val items = try { TmdbProvider.discoverPage(http, platform, "tv", 1).items } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
                val picks = items.filter { it.cover.isNotBlank() }.take(3)
                if (picks.isNotEmpty()) {
                    cache.put(key, recRowsToJson(listOf(RecRow(key, platform.name, picks))))
                    _previews.update { it + (platform.id to picks) }
                }
            }
        }
    }

    private fun sourceCacheKey(source: RecSectionSource, page: Int): String = when (source) {
        is RecSectionSource.TmdbList -> "tmdb_list:${source.defaultMediaType}${source.path.replace('/', '_')}:$page"
        is RecSectionSource.TmdbPlatformSource -> "tmdb_stream:${source.platform.id}:${source.mediaType}:$page"
    }

    /**
     * 某个可翻页分区来源的第 page 页（TMDB 榜单 / 流媒体平台 discover，tv 或 movie）：24h 缓存优先，
     * 返回当前页条目 + 真实 total_pages。失败 / 无 Token 时返回空页（不崩溃、不抛异常）。
     */
    suspend fun sourcePage(source: RecSectionSource, page: Int): RecPage = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val p = page.coerceAtLeast(1)
        val key = sourceCacheKey(source, p)
        cache.get(key)?.let { text -> recPageFromJson(text)?.let { return@withContext it } }
        val title = when (source) {
            is RecSectionSource.TmdbList -> "TMDB"
            is RecSectionSource.TmdbPlatformSource -> source.platform.name
        }
        val result = try {
            when (source) {
                is RecSectionSource.TmdbList -> TmdbProvider.listPage(http, source.path, source.defaultMediaType, p)
                is RecSectionSource.TmdbPlatformSource -> TmdbProvider.discoverPage(http, source.platform, source.mediaType, p)
            }
        } catch (e: CancellationException) { throw e }
        catch (e: RateLimited) { _blocked.update { it + TmdbProvider.id }; RecPage(page = p, totalPages = p, failed = true) }
        catch (e: Exception) { RecPage(page = p, totalPages = p, failed = true) }
        if (result.items.isNotEmpty()) cache.put(key, recPageToJson(key, title, result))
        result
    }

    /** 流媒体平台片单第 page 页（可指定 mediaType = "tv" / "movie"）；与 [sourcePage] 同一套 24h 缓存。 */
    suspend fun platformItems(platform: TmdbPlatform, page: Int = 1, mediaType: String = platform.mediaType): RecPage =
        sourcePage(RecSectionSource.TmdbPlatformSource(platform, mediaType), page)

    /** 流媒体平台片单第一页（TMDB discover tv）：旧调用方兼容，等价于 [platformItems] 第 1 页。 */
    suspend fun streamingItems(platform: TmdbPlatform): List<RecItem> =
        platformItems(platform, 1, "tv").items

    fun search(providerId: String, keyword: String) {        val p = recommendProvider(providerId) ?: return
        val k = keyword.trim()
        searchJobs.remove(providerId)?.cancel()
        if (k.isEmpty()) { _search.update { it - providerId }; return }
        val cacheKey = "$providerId|$k"
        searchCache[cacheKey]?.let { cached -> _search.update { it + (providerId to RecSearchUi(k, false, cached)) }; return }
        if (providerId in _blocked.value) { _search.update { it + (providerId to RecSearchUi(k, false, error = "暂时不可用")) }; return }
        _search.update { it + (providerId to RecSearchUi(k, loading = true)) }
        searchJobs[providerId] = scope.launch {
            val next = try { p.search(http, k).also { searchCache[cacheKey] = it }.let { RecSearchUi(k, false, it) } }
            catch (e: CancellationException) { throw e }
            catch (e: RateLimited) { _blocked.update { it + providerId }; RecSearchUi(k, false, error = "暂时不可用") }
            catch (e: Exception) { RecSearchUi(k, false, error = e.message ?: "搜索失败") }
            _search.update { if (it[providerId]?.query == k) it + (providerId to next) else it }
        }
    }

    // ---------------- 猜你喜欢（本地观看 / 收藏 → TMDB 推荐） ----------------

    private val _guess = MutableStateFlow<List<RecItem>>(emptyList())
    val guess: StateFlow<List<RecItem>> = _guess.asStateFlow()
    private var guessJob: Job? = null
    private var guessKey: String = ""

    /**
     * 根据本地收藏 / 观看历史的片名拉取「猜你喜欢」（TMDB 搜索 + /recommendations，最多 3 个种子）。
     * 没有任何本地记录时清空并隐藏；同一种子不重复请求；未配置 TMDB 时也隐藏（不报错）。
     */
    fun loadGuess(favoriteTitles: List<String>, historyTitles: List<String>) {
        val seeds = GuessYouLike.seeds(favoriteTitles, historyTitles)
        val key = seeds.joinToString("|")
        if (key == guessKey) return
        guessKey = key
        guessJob?.cancel()
        if (seeds.isEmpty() || !TmdbProvider.isConfigured) { _guess.value = emptyList(); return }
        if (seeds.isEmpty()) { _guess.value = emptyList(); return }
        guessJob = scope.launch {
            val out = ArrayList<RecItem>()
            for (seed in seeds.take(3)) {
                try {
                    val hit = TmdbProvider.searchFirst(http, seed) ?: continue
                    out += TmdbProvider.recommendationsFor(http, hit)
                } catch (e: CancellationException) { throw e } catch (_: Exception) { }
            }
            val exclude = GuessYouLike.watchedKeys(favoriteTitles, historyTitles)
            _guess.value = GuessYouLike.rankAndFilter(out, exclude, 12)
        }
    }

    /** 清空「猜你喜欢」（无本地记录时用，保证整块完全不显示）。 */
    fun clearGuess() {
        guessJob?.cancel()
        guessKey = ""
        _guess.value = emptyList()
    }
}


// ---------------- d19：推荐首页分区（照卡皮巴拉播放器录屏的顺序） ----------------

enum class RecSectionStyle { RANKED, WIDE, CALENDAR, FEATURE, CATEGORIES, POSTER_STACK }

/** 可继续翻页的列表来源（TMDB 榜单 / 流媒体平台 discover，可切 tv 或 movie）。没有 source 的分区只有首页那一页。 */
sealed interface RecSectionSource {
    data class TmdbList(val path: String, val defaultMediaType: String = "movie") : RecSectionSource
    data class TmdbPlatformSource(val platform: TmdbPlatform, val mediaType: String = "tv") : RecSectionSource
}

/** 推荐首页的一个分区。[days] 只有追番日历用（周一…周日），[categories] 只有「按分类浏览」用（类型 → 作品）。 */
data class RecSection(
    val key: String,
    val title: String,
    val style: RecSectionStyle,
    val items: List<RecItem>,
    val days: List<RecRow> = emptyList(),
    val categories: List<Pair<String, List<RecItem>>> = emptyList(),
    /** 可翻页来源：列表页触底加载下一页（TMDB 真实 total_pages）；null = 只有这一页。 */
    val source: RecSectionSource? = null,
)

private fun normTitle(t: String) = t.lowercase().filter { it.isLetterOrDigit() }

/**
 * 分区：热门剧集趋势 / 热门电影趋势（豆瓣前 10，排名卡）→ 热门剧集（豆瓣 11–30；豆瓣不可用时 TVmaze）/ 热门电影（豆瓣 11–30）
 * / 热门动画（Bangumi 本季放送按评分）/ 热门国产剧 → 全球口碑剧集 → 追番日历（Bangumi 每日放送）→ 热门综艺 → 按分类浏览
 * （已读到的作品按类型归组，至少 4 部才成一类）。取不到数据的分区不出。纯函数。
 */
fun recSections(homes: Map<String, RecHomeUi>, sources: List<RecommendProvider>): List<RecSection> {
    val ids = sources.map { it.id }.toSet()
    fun rows(p: String) = if (p in ids) homes[p]?.rows.orEmpty() else emptyList()
    val db = rows(DoubanRecommend.id).associateBy { it.key }
    val bgm = rows(BangumiRecommend.id)
    val tm = rows(TvMazeRecommend.id)
    fun zh(l: List<RecItem>) = l.filter(::isChineseRecItem)
    val tv = zh(db["db_tv"]?.items.orEmpty())
    val movie = zh(db["db_movie"]?.items.orEmpty())
    val anime = zh(bgm.flatMap { it.items }.distinctBy { it.id }).sortedByDescending { it.score }.take(30)
    val tvMaze = zh(tm.flatMap { it.items }.distinctBy { it.id }).take(30)
    // d21：B 站榜单（中文标题）与 AniList 动画趋势（已换成 Bangumi 中文名）。
    val bili = rows(BilibiliRecommend.id).associateBy { it.key }
    fun b(key: String) = zh(bili[key]?.items.orEmpty())
    val aniList = (zh(rows(AniListRecommend.id).flatMap { it.items }) + zh(rows(AniListProvider.id).flatMap { it.items }))
        .distinctBy { normTitle(it.title) }
    // 下一包：TMDB（Token 配置后才有行）——今日 / 本周热门、正在热映、高分佳作、热门剧集。
    val tmdb = rows(TmdbProvider.id).associateBy { it.key }
    fun t(key: String) = zh(tmdb[key]?.items.orEmpty())
    val tmdbWeek = t("tmdb_trending_week")
    val tmdbDay = t("tmdb_trending_day")
    val tmdbNow = t("tmdb_now_playing")
    val tmdbTop = t("tmdb_top_rated")
    val tmdbTv = t("tmdb_popular_tv")
    val out = ArrayList<RecSection>()
    fun add(key: String, title: String, style: RecSectionStyle, items: List<RecItem>, source: RecSectionSource? = null) {
        if (items.isNotEmpty()) out += RecSection(key, title, style, items, source = source)
    }
    add("trend_tv", "热门剧集趋势", RecSectionStyle.RANKED, tv.take(10).ifEmpty { b("bili_tv").take(10) }.ifEmpty { tmdbTv },
        if (tv.isEmpty() && b("bili_tv").isEmpty()) RecSectionSource.TmdbList("/tv/popular", "tv") else null)
    add("trend_movie", "热门电影趋势", RecSectionStyle.RANKED, movie.take(10).ifEmpty { b("bili_movie").take(10) }.ifEmpty { tmdbNow },
        if (movie.isEmpty() && b("bili_movie").isEmpty()) RecSectionSource.TmdbList("/movie/now_playing", "movie") else null)
    add("trend_anime", "全球动画趋势", RecSectionStyle.RANKED, aniList.take(10))
    // TMDB 分区保留整页（20 条）：标题「>」进完整列表时以这一页为第 1 页，触底从 page=2 接着翻。
    add("tmdb_week", "本周热门", RecSectionStyle.RANKED, tmdbWeek, RecSectionSource.TmdbList("/trending/all/week", "movie"))
    add("tmdb_today", "今日热门", RecSectionStyle.WIDE, tmdbDay, RecSectionSource.TmdbList("/trending/all/day", "movie"))
    add("hot_tv", "热门剧集", RecSectionStyle.WIDE, tv.drop(10).ifEmpty { tvMaze }.ifEmpty { tmdbTv },
        if (tv.drop(10).isEmpty() && tvMaze.isEmpty()) RecSectionSource.TmdbList("/tv/popular", "tv") else null)
    add("hot_movie", "热门电影", RecSectionStyle.WIDE, movie.drop(10))
    add("tmdb_now", "热映", RecSectionStyle.WIDE, tmdbNow, RecSectionSource.TmdbList("/movie/now_playing", "movie"))
    add("tmdb_top", "高分", RecSectionStyle.POSTER_STACK, tmdbTop, RecSectionSource.TmdbList("/movie/top_rated", "movie"))
    add("hot_anime", "热门动画", RecSectionStyle.WIDE, anime.ifEmpty { b("bili_anime") })
    add("bili_anime", "番剧热播榜", RecSectionStyle.WIDE, b("bili_anime"))
    add("hot_guochuang", "热门国创", RecSectionStyle.WIDE, b("bili_guochuang"))
    add("hot_domestic", "热门国产剧", RecSectionStyle.WIDE, zh(db["db_domestic"]?.items.orEmpty()))
    add("global", "全球口碑剧集", RecSectionStyle.WIDE, zh(db["db_global"]?.items.orEmpty()))
    if (bgm.isNotEmpty()) out += RecSection("calendar", "追番日历", RecSectionStyle.CALENDAR, zh(bgm.flatMap { it.items }.distinctBy { it.id }), days = bgm)
    add("variety", "热门综艺", RecSectionStyle.FEATURE, zh(db["db_show"]?.items.orEmpty()).ifEmpty { b("bili_show") })
    val all = (tv + movie + zh(db["db_domestic"]?.items.orEmpty()) + zh(db["db_global"]?.items.orEmpty()) + zh(db["db_show"]?.items.orEmpty()) + anime + tvMaze +
        b("bili_anime") + b("bili_guochuang") + b("bili_tv") + b("bili_movie") + aniList +
        tmdbWeek + tmdbDay + tmdbNow + tmdbTop + tmdbTv)
        .distinctBy { "${it.providerId}:${it.id}" }
    val byGenre = LinkedHashMap<String, MutableList<RecItem>>()
    all.forEach { item -> item.genres.forEach { g -> byGenre.getOrPut(g) { ArrayList() }.add(item) } }
    val categories = byGenre.entries.filter { it.value.size >= 4 }.sortedByDescending { it.value.size }.take(10).map { it.key to it.value.toList() }
    if (categories.isNotEmpty()) out += RecSection("categories", "按分类浏览", RecSectionStyle.CATEGORIES, emptyList(), categories = categories)
    return out
}

/** 一家评分：来源 id、显示名、原始分。 */
data class RecRating(val providerId: String, val name: String, val score: Double)

/** 某作品在已读到的各家数据里的评分（同名同年才算同一部），有几家给几家，不造数据。纯函数。 */
fun recRatingList(item: RecItem, homes: Map<String, RecHomeUi>): List<RecRating> {
    val key = normTitle(item.title)
    val out = LinkedHashMap<String, Double>()
    if (item.score > 0) out[item.providerId] = item.score
    homes.forEach { (pid, ui) ->
        if (pid in out) return@forEach
        ui.rows.asSequence().flatMap { it.items }.firstOrNull {
            normTitle(it.title) == key && it.score > 0 && (item.year.isBlank() || it.year.isBlank() || it.year == item.year)
        }?.let { out[pid] = it.score }
    }
    return out.map { (pid, score) -> RecRating(pid, recommendProvider(pid)?.name ?: pid, score) }
}

fun recRatings(item: RecItem, homes: Map<String, RecHomeUi>): List<Pair<String, Double>> =
    recRatingList(item, homes).map { it.name to it.score }

/**
 * 评分显示文字：TMDB 按录屏里的百分比写法（7.2 → 72%），Bangumi / 豆瓣 / TVmaze 等保留一位小数（8.3）。
 * 只用真实读到的分数，不造数据。纯函数。
 */
fun recRatingText(providerId: String, score: Double): String =
    if (providerId == TmdbProvider.id) "${(score * 10).roundToInt().coerceIn(0, 100)}%" else "%.1f".format(score)

/** 首页「片单列表」聚合大卡的作品：把横图 / 竖图 / 榜单分区交错取（热映 / 高分 / 热门混排），去重后最多 [limit] 部。纯函数。 */
fun recPlaylistItems(sections: List<RecSection>, limit: Int = 20): List<RecItem> = interleave(
    sections.filter { it.style == RecSectionStyle.WIDE || it.style == RecSectionStyle.POSTER_STACK || it.style == RecSectionStyle.RANKED }
        .map { sec -> sec.items.filter { it.cover.isNotBlank() || it.backdrop.isNotBlank() } }
).distinctBy { "${it.providerId}:${it.id}" }.take(limit)

/** 片单大卡的副标类别：动画过半写「动画」，电影过半写「电影」，其余写「剧集」。纯函数。 */
fun recPlaylistKind(items: List<RecItem>): String = when {
    items.isNotEmpty() && items.count { it.anime } > items.size / 2 -> "动画"
    items.isNotEmpty() && items.count { it.mediaType == "movie" } > items.size / 2 -> "电影"
    else -> "剧集"
}
