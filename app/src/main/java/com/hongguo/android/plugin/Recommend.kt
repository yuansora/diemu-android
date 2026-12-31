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
)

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

    fun fromSubject(s: BangumiSubject) = RecItem(id, s.id.toString(), s.title, s.cover, s.score, s.airDate.take(4), s.platform, s.summary, anime = true)

    override fun rows(http: OkHttpClient): List<RecRow> {
        val days = BangumiParser.parseCalendar(http.getText("https://api.bgm.tv/calendar", headers))
        val ordered = bangumiDaysFromToday(days, bangumiToday())
        return ordered.mapIndexedNotNull { i, d ->
            val items = d.items.filter { it.cover.isNotBlank() }.map(::fromSubject)
            if (items.isEmpty()) null else RecRow("bgm_${d.weekday}", if (i == 0) "今日放送 · ${d.label}" else d.label, items)
        }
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
        val items = JSONObject(text.trim()).optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val o = items.optJSONObject(i) ?: return@mapNotNull null
            val title = o.optString("title").trim()
            val id = o.optString("id").trim()
            if (title.isEmpty() || id.isEmpty()) return@mapNotNull null
            val pic = o.optJSONObject("pic")?.let { it.optString("large").ifBlank { it.optString("normal") } }.orEmpty()
            val sub = o.optString("card_subtitle").trim()
            RecItem(this.id, id, title, pic, o.optJSONObject("rating")?.optDouble("value", 0.0)?.takeIf { !it.isNaN() } ?: 0.0,
                year = sub.substringBefore('/').trim().takeIf { it.length == 4 && it.all(Char::isDigit) }.orEmpty(),
                subtitle = sub.substringAfter('/', "").trim(), anime = sub.contains("动画"))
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
                year = t.optString("year").trim(), subtitle = sub, anime = sub.contains("动画"))
        }
    }

    override fun rows(http: OkHttpClient): List<RecRow> {
        val movie = parseHot(http.getText("$Base/subject/recent_hot/movie?start=0&limit=20", headers))
        val tv = parseHot(http.getText("$Base/subject/recent_hot/tv?start=0&limit=20", headers))
        return listOfNotNull(
            movie.takeIf { it.isNotEmpty() }?.let { RecRow("db_movie", "热门电影", it) },
            tv.takeIf { it.isNotEmpty() }?.let { RecRow("db_tv", "热门剧集", it) },
        )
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
            anime = genres.any { it.equals("Anime", true) })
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
}

val RecommendProviders: List<RecommendProvider> = listOf(BangumiRecommend, DoubanRecommend, TvMazeRecommend)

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
    interleave(sources.map { p -> homes[p.id]?.rows?.firstOrNull { it.items.isNotEmpty() }?.items.orEmpty().filter { it.cover.isNotBlank() }.take(4) })

/** 首页底部署名：实际出了内容的那几家。 */
fun mergedRecCredit(homes: Map<String, RecHomeUi>, sources: List<RecommendProvider>): String =
    sources.filter { p -> homes[p.id]?.rows?.any { it.items.isNotEmpty() } == true }.joinToString("；") { it.credit }

data class RecHomeUi(val loading: Boolean = true, val rows: List<RecRow> = emptyList(), val error: String? = null)
data class RecSearchUi(val query: String = "", val loading: Boolean = false, val items: List<RecItem> = emptyList(), val error: String? = null)

/** 推荐源仓库：每个 provider 首页按会话缓存；被限流的 provider 本次启动内标为不可用（页面管理里隐藏）。 */
class RecommendRepository(private val http: OkHttpClient) {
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

    fun loadHome(providerId: String, force: Boolean = false) {
        val p = recommendProvider(providerId) ?: return
        if (providerId in _blocked.value) return
        val cur = _home.value[providerId]
        if (!force && cur != null && cur.error == null && (cur.rows.isNotEmpty())) return
        synchronized(loadingHome) { if (!loadingHome.add(providerId)) return }
        _home.update { it + (providerId to RecHomeUi(loading = true)) }
        scope.launch {
            val next = try { RecHomeUi(loading = false, rows = p.rows(http)) }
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
