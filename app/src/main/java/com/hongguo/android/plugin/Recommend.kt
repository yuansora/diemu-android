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
)

/** d19：推荐详情补充（简介、类型、演员 / 角色）。都来自对应推荐源的真实接口，取不到就空。 */
data class RecPerson(val name: String, val role: String, val avatar: String)
data class RecDetail(val summary: String = "", val genres: List<String> = emptyList(), val cast: List<RecPerson> = emptyList())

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

    fun fromSubject(s: BangumiSubject) = RecItem(id, s.id.toString(), s.title, s.cover, s.score, s.airDate.take(4), s.platform, s.summary, anime = true,
        genres = listOf("动画"))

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
val RecommendProviders: List<RecommendProvider> = listOf(BangumiRecommend, DoubanRecommend, TvMazeRecommend, BilibiliRecommend, AniListRecommend)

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

/** 某个推荐入口背后实际要请求的数据来源（「推荐」= 三家；老版本存下的单家 id 也按三家处理）。 */
fun recommendSourcesOf(id: String, blocked: Set<String>): List<RecommendProvider> = RecommendProviders.filter { it.id !in blocked }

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

/** 轮播：各家第一行交错取有封面的作品。纯函数。 */
fun mergedRecSlides(homes: Map<String, RecHomeUi>, sources: List<RecommendProvider>): List<RecItem> =
    interleave(sources.map { p ->
        homes[p.id]?.rows?.firstOrNull { r -> r.items.any(::isChineseRecItem) }?.items.orEmpty()
            .filter { it.cover.isNotBlank() && isChineseRecItem(it) }.take(4)
    })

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

/** 首页底部署名：实际出了内容的那几家。 */
fun mergedRecCredit(homes: Map<String, RecHomeUi>, sources: List<RecommendProvider>): String =
    sources.filter { p -> homes[p.id]?.rows?.any { it.items.isNotEmpty() } == true }.joinToString("；") { it.credit }

data class RecHomeUi(val loading: Boolean = true, val rows: List<RecRow> = emptyList(), val error: String? = null)
data class RecSearchUi(val query: String = "", val loading: Boolean = false, val items: List<RecItem> = emptyList(), val error: String? = null)

/** 推荐源仓库：每个 provider 首页按会话缓存；被限流的 provider 本次启动内标为不可用（页面管理里隐藏）。 */
class RecommendRepository(private val http: OkHttpClient) {
    companion object {
        /** d21：外文条目翻译钩子（App 里装 ML Kit 实现；单测里为 null = 不翻译）。 */
        @Volatile var titleTranslator: (suspend (List<RecRow>) -> List<RecRow>)? = null
    }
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
        val cur = _home.value[providerId]
        if (!force && cur != null && cur.error == null && (cur.rows.isNotEmpty())) return
        synchronized(loadingHome) { if (!loadingHome.add(providerId)) return }
        _home.update { it + (providerId to RecHomeUi(loading = true)) }
        scope.launch {
            val next = try { RecHomeUi(loading = false, rows = p.rows(http).let { rows -> titleTranslator?.let { t -> try { t(rows) } catch (e: CancellationException) { throw e } catch (e: Exception) { rows } } ?: rows }) }
            catch (e: CancellationException) { throw e }
            catch (e: RateLimited) { _blocked.update { it + providerId }; RecHomeUi(loading = false, error = "暂时不可用") }
            catch (e: Exception) { RecHomeUi(loading = false, error = "推荐加载失败（${e.message ?: "网络错误"}）") }
            _home.update { it + (providerId to next) }
            synchronized(loadingHome) { loadingHome.remove(providerId) }
        }
    }

    fun search(providerId: String, keyword: String) {
        val p = recommendProvider(providerId) ?: return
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
}


// ---------------- d19：推荐首页分区（照卡皮巴拉播放器录屏的顺序） ----------------

enum class RecSectionStyle { RANKED, WIDE, CALENDAR, FEATURE, CATEGORIES }

/** 推荐首页的一个分区。[days] 只有追番日历用（周一…周日），[categories] 只有「按分类浏览」用（类型 → 作品）。 */
data class RecSection(
    val key: String,
    val title: String,
    val style: RecSectionStyle,
    val items: List<RecItem>,
    val days: List<RecRow> = emptyList(),
    val categories: List<Pair<String, List<RecItem>>> = emptyList(),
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
    val aniList = zh(rows(AniListRecommend.id).flatMap { it.items })
    val out = ArrayList<RecSection>()
    fun add(key: String, title: String, style: RecSectionStyle, items: List<RecItem>) {
        if (items.isNotEmpty()) out += RecSection(key, title, style, items)
    }
    add("trend_tv", "热门剧集趋势", RecSectionStyle.RANKED, tv.take(10).ifEmpty { b("bili_tv").take(10) })
    add("trend_movie", "热门电影趋势", RecSectionStyle.RANKED, movie.take(10).ifEmpty { b("bili_movie").take(10) })
    add("trend_anime", "全球动画趋势", RecSectionStyle.RANKED, aniList.take(10))
    add("hot_tv", "热门剧集", RecSectionStyle.WIDE, tv.drop(10).ifEmpty { tvMaze })
    add("hot_movie", "热门电影", RecSectionStyle.WIDE, movie.drop(10))
    add("hot_anime", "热门动画", RecSectionStyle.WIDE, anime.ifEmpty { b("bili_anime") })
    add("bili_anime", "番剧热播榜", RecSectionStyle.WIDE, b("bili_anime"))
    add("hot_guochuang", "热门国创", RecSectionStyle.WIDE, b("bili_guochuang"))
    add("hot_domestic", "热门国产剧", RecSectionStyle.WIDE, zh(db["db_domestic"]?.items.orEmpty()))
    add("global", "全球口碑剧集", RecSectionStyle.WIDE, zh(db["db_global"]?.items.orEmpty()))
    if (bgm.isNotEmpty()) out += RecSection("calendar", "追番日历", RecSectionStyle.CALENDAR, zh(bgm.flatMap { it.items }.distinctBy { it.id }), days = bgm)
    add("variety", "热门综艺", RecSectionStyle.FEATURE, zh(db["db_show"]?.items.orEmpty()).ifEmpty { b("bili_show") })
    val all = (tv + movie + zh(db["db_domestic"]?.items.orEmpty()) + zh(db["db_global"]?.items.orEmpty()) + zh(db["db_show"]?.items.orEmpty()) + anime + tvMaze +
        b("bili_anime") + b("bili_guochuang") + b("bili_tv") + b("bili_movie") + aniList)
        .distinctBy { "${it.providerId}:${it.id}" }
    val byGenre = LinkedHashMap<String, MutableList<RecItem>>()
    all.forEach { item -> item.genres.forEach { g -> byGenre.getOrPut(g) { ArrayList() }.add(item) } }
    val categories = byGenre.entries.filter { it.value.size >= 4 }.sortedByDescending { it.value.size }.take(10).map { it.key to it.value.toList() }
    if (categories.isNotEmpty()) out += RecSection("categories", "按分类浏览", RecSectionStyle.CATEGORIES, emptyList(), categories = categories)
    return out
}

/** 某作品在已读到的各家数据里的评分（同名同年才算同一部），有几家给几家，不造数据。纯函数。 */
fun recRatings(item: RecItem, homes: Map<String, RecHomeUi>): List<Pair<String, Double>> {
    val key = normTitle(item.title)
    val out = LinkedHashMap<String, Double>()
    if (item.score > 0) out[item.providerId] = item.score
    homes.forEach { (pid, ui) ->
        if (pid in out) return@forEach
        ui.rows.asSequence().flatMap { it.items }.firstOrNull {
            normTitle(it.title) == key && it.score > 0 && (item.year.isBlank() || it.year.isBlank() || it.year == item.year)
        }?.let { out[pid] = it.score }
    }
    return out.map { (pid, score) -> (recommendProvider(pid)?.name ?: pid) to score }
}
