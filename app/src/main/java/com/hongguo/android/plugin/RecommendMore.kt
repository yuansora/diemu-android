// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withPermit

/*
 * d21（用户 2026-12-31 17:14「推荐源还是不够」「有些内容没有翻译展示的是别的语言」）：
 *  - B 站：番剧 / 国创 / 电影 / 电视剧 / 综艺热播榜（公开网页接口，非官方，无 key；中文标题、竖版海报 + 16:9 横图、评分）。
 *  - AniList：全球动画趋势（GraphQL，无 key）。标题只有罗马音 / 日文 / 英文，按日文原名去 Bangumi 查中文名，查不到的不出。
 * 两家都只做「推荐」内部数据，不能播放；读取失败 / 被限流就静默隐藏（同豆瓣）。
 */

private fun OkHttpClient.fetch(url: String, headers: Map<String, String> = emptyMap(), body: String? = null): String {
    val b = Request.Builder().url(url)
    headers.forEach { (k, v) -> b.header(k, v) }
    if (body != null) b.post(body.toRequestBody("application/json".toMediaType()))
    newCall(b.build()).execute().use { r ->
        if (r.code == 403 || r.code == 412 || r.code == 418 || r.code == 429) throw RateLimited()
        if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
        return r.body?.string().orEmpty()
    }
}

private fun https(url: String) = url.trim().let { if (it.startsWith("http://")) "https://" + it.removePrefix("http://") else it }

// ---------------- B 站 ----------------

object BilibiliRecommend : RecommendProvider {
    override val id = "bilibili"
    override val name = "哔哩哔哩"
    override val typeLabel = "番剧 · 国创 · 影视榜"
    override val credit = "榜单来自哔哩哔哩"
    private const val Ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    private val headers = mapOf("User-Agent" to Ua, "Referer" to "https://www.bilibili.com/", "Accept" to "application/json")

    /** 榜单（pgc/season/rank/web/list）→ 推荐条目。纯函数。 */
    fun parseRank(text: String, seasonType: Int): List<RecItem> {
        val root = JSONObject(text.trim())
        val list = (root.optJSONObject("data") ?: root.optJSONObject("result"))?.optJSONArray("list") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val sid = o.optLong("season_id").takeIf { it > 0 } ?: return@mapNotNull null
            val title = o.optString("title").trim().ifEmpty { return@mapNotNull null }
            val score = o.optString("rating").removeSuffix("分").trim().toDoubleOrNull() ?: 0.0
            val ep = o.optJSONObject("new_ep")?.optString("index_show")?.trim().orEmpty()
            RecItem(id, sid.toString(), title, https(o.optString("cover")), score,
                subtitle = ep, anime = seasonType == 1 || seasonType == 4,
                backdrop = https(o.optString("ss_horizontal_cover")),
                genres = listOfNotNull(bilibiliTypeName(seasonType)),
                mediaType = seasonType.toString())
        }
    }

    /** 番剧详情（pgc/view/web/season）：简介、类型、演员（只有名字）、首播年份。 */
    fun parseDetail(text: String): Pair<RecDetail, String> {
        val r = JSONObject(text.trim()).optJSONObject("result") ?: return RecDetail() to ""
        val styles = r.optJSONArray("styles")?.let { a -> (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() } }.orEmpty()
        // actors：「角色：声优」一行一个（番剧），或演员名一行一个（影视）。
        val cast = r.optString("actors").split('\n', '、', '，').map { it.trim() }.filter { it.isNotEmpty() && it.length <= 30 }.take(20).map { line ->
            val sep = line.indexOfFirst { it == '：' || it == ':' }
            if (sep > 0) RecPerson(line.substring(sep + 1).trim(), line.substring(0, sep).trim(), "") else RecPerson(line, "", "")
        }.filter { it.name.isNotEmpty() }
        val year = r.optJSONObject("publish")?.optString("pub_time")?.take(4)?.takeIf { y -> y.length == 4 && y.all(Char::isDigit) }.orEmpty()
        return RecDetail(summary = r.optString("evaluate").trim(), genres = styles, cast = cast) to year
    }

    override fun rows(http: OkHttpClient): List<RecRow> {
        fun rank(type: Int): List<RecItem> = try {
            parseRank(http.fetch("https://api.bilibili.com/pgc/season/rank/web/list?day=3&season_type=$type", headers), type)
        } catch (e: RateLimited) { throw e } catch (e: Exception) { emptyList() }
        val anime = rank(1)
        val guochuang = rank(4)
        if (anime.isEmpty() && guochuang.isEmpty()) throw java.io.IOException("B 站榜单读取失败")
        return listOfNotNull(
            anime.takeIf { it.isNotEmpty() }?.let { RecRow("bili_anime", "番剧热播榜", it.take(30)) },
            guochuang.takeIf { it.isNotEmpty() }?.let { RecRow("bili_guochuang", "国创热播榜", it.take(30)) },
            rank(5).takeIf { it.isNotEmpty() }?.let { RecRow("bili_tv", "B站电视剧榜", it.take(30)) },
            rank(2).takeIf { it.isNotEmpty() }?.let { RecRow("bili_movie", "B站电影榜", it.take(30)) },
            rank(7).takeIf { it.isNotEmpty() }?.let { RecRow("bili_show", "B站综艺榜", it.take(30)) },
        )
    }

    fun detail(http: OkHttpClient, item: RecItem): RecDetail =
        parseDetail(http.fetch("https://api.bilibili.com/pgc/view/web/season?season_id=${item.id}", headers)).first

    /** B 站搜索要登录 Cookie（否则 412），这里不做；「推荐」里的搜索靠其他几家和用户自己的资源。 */
    override fun search(http: OkHttpClient, keyword: String): List<RecItem> = emptyList()
}

internal fun bilibiliTypeName(seasonType: Int): String? = when (seasonType) {
    1 -> "番剧"; 4 -> "国创"; 2 -> "电影"; 5 -> "电视剧"; 7 -> "综艺"; 3 -> "纪录片"; else -> null
}

// ---------------- AniList ----------------

object AniListRecommend : RecommendProvider {
    override val id = "anilist"
    override val name = "AniList"
    override val typeLabel = "全球动画趋势"
    override val credit = "动画趋势来自 AniList"
    private const val Query = "query { Page(perPage: 30) { media(type: ANIME, sort: TRENDING_DESC, isAdult: false) { id title { romaji native } " +
        "coverImage { extraLarge large } bannerImage averageScore seasonYear genres description(asHtml: false) } } }"

    data class Raw(val id: Long, val native: String, val romaji: String, val cover: String, val banner: String, val score: Double,
                   val year: String, val genres: List<String>, val description: String)

    fun parse(text: String): List<Raw> {
        val media = JSONObject(text.trim()).optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media") ?: return emptyList()
        return (0 until media.length()).mapNotNull { i ->
            val o = media.optJSONObject(i) ?: return@mapNotNull null
            val t = o.optJSONObject("title")
            Raw(o.optLong("id"), t?.optString("native").orEmpty().takeIf { it != "null" }.orEmpty().trim(),
                t?.optString("romaji").orEmpty().trim(),
                o.optJSONObject("coverImage")?.let { it.optString("extraLarge").ifBlank { it.optString("large") } }.orEmpty(),
                o.optString("bannerImage").takeIf { it != "null" }.orEmpty(),
                o.optInt("averageScore", 0) / 10.0,
                o.optInt("seasonYear", 0).takeIf { it > 0 }?.toString().orEmpty(),
                o.optJSONArray("genres")?.let { g -> (0 until g.length()).map { g.optString(it) } }.orEmpty(),
                VodParser.stripHtml(o.optString("description").takeIf { it != "null" }.orEmpty()).trim())
        }.filter { it.id > 0 }
    }

    /** Bangumi 搜索结果里取中文名（原名对得上才算）。纯函数。 */
    fun chineseNameFrom(bangumiSearch: String, native: String): Pair<String, Long>? {
        val list = JSONObject(bangumiSearch.trim()).optJSONArray("list") ?: return null
        val key = native.lowercase().filter { it.isLetterOrDigit() }
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val name = o.optString("name").lowercase().filter { it.isLetterOrDigit() }
            val cn = o.optString("name_cn").trim()
            if (cn.isNotEmpty() && key.isNotEmpty() && (name == key || name.startsWith(key) || key.startsWith(name))) return cn to o.optLong("id")
        }
        return null
    }

    override fun rows(http: OkHttpClient): List<RecRow> {
        val raws = parse(http.fetch("https://graphql.anilist.co", mapOf("Accept" to "application/json"),
            JSONObject().put("query", Query).toString()))
        val bgmHeaders = mapOf("User-Agent" to BangumiClient.UserAgent, "Accept" to "application/json")
        // 中文名：逐部按日文原名问 Bangumi（最多 18 部，失败的跳过）。
        // 4 个一组并发，整组最多等 6 秒，不拖住推荐首页。
        val names = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            val gate = kotlinx.coroutines.sync.Semaphore(4)
            raws.filter { it.native.isNotBlank() }.take(18).map { r ->
                async {
                    gate.withPermit {
                        kotlinx.coroutines.withTimeoutOrNull(6_000) {
                            try {
                                chineseNameFrom(http.fetch("https://api.bgm.tv/search/subject/${URLEncoder.encode(r.native, "UTF-8")}?type=2&responseGroup=small&max_results=5", bgmHeaders), r.native)
                            } catch (e: Exception) { null }
                        }
                    }
                }
            }.map { it.await() }
        }
        val items = raws.filter { it.native.isNotBlank() }.take(18).zip(names).mapNotNull { (r, cn) ->
            cn ?: return@mapNotNull null
            RecItem(id, r.id.toString(), cn.first, r.cover, r.score, r.year, summary = r.description, anime = true,
                backdrop = r.banner, genres = r.genres.map(::zhGenre).distinct())
        }
        return listOfNotNull(items.takeIf { it.isNotEmpty() }?.let { RecRow("al_trending", "全球动画趋势", it) })
    }

    override fun search(http: OkHttpClient, keyword: String): List<RecItem> = emptyList()
}

// ---------------- 类型中文化 ----------------

private val GenreZh = mapOf(
    "action" to "动作", "adventure" to "冒险", "comedy" to "喜剧", "drama" to "剧情", "fantasy" to "奇幻", "horror" to "恐怖",
    "mystery" to "悬疑", "romance" to "爱情", "science-fiction" to "科幻", "sci-fi" to "科幻", "thriller" to "惊悚",
    "science fiction" to "科幻", "action & adventure" to "动作冒险", "sci-fi & fantasy" to "科幻奇幻", "war & politics" to "战争政治",
    "crime" to "犯罪", "family" to "家庭", "history" to "历史", "music" to "音乐", "war" to "战争", "western" to "西部",
    "anime" to "动画", "animation" to "动画", "documentary" to "纪录片", "children" to "儿童", "sports" to "运动", "supernatural" to "超自然",
    "legal" to "律政", "medical" to "医疗", "espionage" to "谍战", "food" to "美食", "travel" to "旅行", "nature" to "自然",
    "mecha" to "机甲", "slice of life" to "日常", "psychological" to "心理", "mahou shoujo" to "魔法少女", "ecchi" to "擦边",
    "reality" to "真人秀", "talk show" to "脱口秀", "game show" to "竞技", "scripted" to "剧集", "variety" to "综艺",
)

/** 英文类型 → 中文（对不上的原样返回）。纯函数。 */
fun zhGenre(genre: String): String = GenreZh[genre.trim().lowercase()] ?: genre.trim()
