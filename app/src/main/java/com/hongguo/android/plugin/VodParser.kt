package com.hongguo.android.plugin

import org.json.JSONArray
import org.json.JSONObject

/**
 * d8：「影视」内容模式的数据模型与解析（纯函数，便于单元测试）。
 *
 * 只解析用户自己在「源管理」里填的地址：
 *  - 苹果CMS（MacCMS）采集接口的 JSON 格式（`?ac=list` 分类、`?ac=detail` 列表 / 搜索 / 详情）；
 *  - TVBox 配置 JSON：只取其中 `type = 1`（苹果CMS JSON 接口）的站点；`type = 0`（XML）与 `type = 3`（爬虫 jar）不支持，计入跳过数。
 * 除首启导入的内置精选清单（assets/builtin_sources）外，不内置、不推荐、不搜索任何接口地址或配置。
 */

/** 用户添加的一个苹果CMS 接口。[origin] = 来自哪个 TVBox 配置地址（直接添加的为空）。 */
data class VodSite(
    val id: String,
    val name: String,
    val api: String,
    val origin: String = "",
    val enabled: Boolean = true,
    val addedAt: Long = 0L,
    /** d16：接口返回格式（[VodFormat.JSON] / [VodFormat.XML]）。 */
    val format: String = VodFormat.JSON,
    /** d16：聚合资源包含的接口 id（非空 = 这是一个聚合资源，[api] 为空）。 */
    val members: List<String> = emptyList(),
    /** d17：jar 爬虫站点（[format] == [VodFormat.SPIDER]）的 key / 类名 / ext / 插件地址。 */
    val spiderKey: String = "",
    val spiderApi: String = "",
    val ext: String = "",
    val jar: String = "",
    val searchable: Boolean = true,
    /** 下一包：内置清单里沙箱未完整实测、待手机端活体体检的备用站（先排在已验通站之后）。 */
    val unverifiedOnSandbox: Boolean = false,
) {
    val isAggregate: Boolean get() = members.isNotEmpty()
    val isSpider: Boolean get() = format == VodFormat.SPIDER
    val spiderSpec: com.hongguo.android.plugin.spider.SpiderSiteSpec
        get() = com.hongguo.android.plugin.spider.SpiderSiteSpec(spiderKey, spiderApi, ext, jar)
}

data class VodCategory(val id: String, val name: String)

/** 一部影片（列表里只有前几项；详情接口才有 [roads]）。播放线路复用动漫的 [AnimeRoad] / [AnimeEpisode]。 */
data class VodItem(
    val siteId: String,
    val id: String,
    val name: String,
    val pic: String = "",
    val remarks: String = "",
    val year: String = "",
    val area: String = "",
    val typeName: String = "",
    val content: String = "",
    val actor: String = "",
    val director: String = "",
    val score: String = "",
    val roads: List<AnimeRoad> = emptyList(),
) {
    val key: String get() = vodKey(siteId, id)
}

fun vodKey(siteId: String, vodId: String): String = "vod:$siteId:$vodId"

data class VodPage(val items: List<VodItem>, val page: Int, val pageCount: Int)

/** 影视观看记录（独立存储，id 以 vod: 开头，不与红果、动漫冲突）。 */
data class VodHistoryEntry(
    val siteId: String,
    val vodId: String,
    val title: String,
    val pic: String,
    val road: Int,
    val episode: Int,
    val episodeName: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
) {
    val id: String get() = vodKey(siteId, vodId)
}

/** TVBox 配置导入结果：可用站点 + 跳过的站点数（XML / 爬虫）。 */
data class TvBoxImport(val sites: List<VodSite>, val skipped: Int)

object VodParser {

    /** 在接口地址后拼查询参数（接口本身可能已带 `?`）。 */
    fun url(api: String, vararg params: Pair<String, String>): String {
        val base = api.trim()
        val query = params.joinToString("&") { (k, v) -> "$k=${java.net.URLEncoder.encode(v, "UTF-8")}" }
        val sep = when {
            '?' !in base -> "?"
            base.endsWith("?") || base.endsWith("&") -> ""
            else -> "&"
        }
        return base + sep + query
    }

    fun listUrl(api: String): String = url(api, "ac" to "list")
    fun categoryUrl(api: String, typeId: String, page: Int): String =
        if (typeId.isEmpty()) url(api, "ac" to "detail", "pg" to page.toString())
        else url(api, "ac" to "detail", "t" to typeId, "pg" to page.toString())
    fun searchUrl(api: String, keyword: String, page: Int = 1): String = url(api, "ac" to "detail", "wd" to keyword, "pg" to page.toString())
    fun detailUrl(api: String, vodId: String): String = url(api, "ac" to "detail", "ids" to vodId)

    private fun root(text: String): JSONObject {
        val trimmed = text.trim().removePrefix("\uFEFF")
        return try { JSONObject(trimmed) } catch (e: Exception) {
            throw IllegalArgumentException("接口返回的不是苹果CMS JSON（可能是 XML 接口或网页）")
        }
    }

    private fun excluded(o: JSONObject, types: Set<String>): Boolean = types.isNotEmpty() &&
        (o.optString("type_id").trim() in types || o.optString("type_name").trim() in types)

    fun parseClasses(text: String, excludedTypes: Set<String> = emptySet()): List<VodCategory> {
        val array = root(text).optJSONArray("class") ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val id = o.opt("type_id")?.toString()?.trim().orEmpty()
            val name = o.optString("type_name").trim()
            if (id.isEmpty() || name.isEmpty() || excluded(o, excludedTypes)) null else VodCategory(id, name)
        }
    }

    fun parsePage(text: String, siteId: String, excludedTypes: Set<String> = emptySet()): VodPage {
        val obj = root(text)
        val array = obj.optJSONArray("list") ?: JSONArray()
        val items = (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            if (excluded(item, excludedTypes)) null else parseItem(item, siteId)
        }
        val page = obj.optString("page").toIntOrNull() ?: 1
        val pageCount = obj.optString("pagecount").toIntOrNull() ?: page
        return VodPage(items, page, pageCount)
    }

    fun parseItem(o: JSONObject, siteId: String): VodItem? {
        val id = o.opt("vod_id")?.toString()?.trim().orEmpty()
        val name = o.optString("vod_name").trim()
        if (id.isEmpty() || name.isEmpty()) return null
        return VodItem(
            siteId = siteId,
            id = id,
            name = name,
            pic = o.optString("vod_pic").trim().let { if (it.startsWith("//")) "https:$it" else it },
            remarks = o.optString("vod_remarks").trim(),
            year = o.optString("vod_year").trim().takeIf { it != "0" }.orEmpty(),
            area = o.optString("vod_area").trim(),
            typeName = o.optString("type_name").trim(),
            content = stripHtml(o.optString("vod_content")),
            actor = o.optString("vod_actor").trim(),
            director = o.optString("vod_director").trim(),
            score = (o.optString("vod_score").trim().ifEmpty { o.optString("vod_douban_score").trim() })
                .takeIf { it.isNotEmpty() && it.toDoubleOrNull()?.let { s -> s > 0 } == true }.orEmpty(),
            roads = parseRoads(o.optString("vod_play_from"), o.optString("vod_play_url")),
        )
    }

    /**
     * 苹果CMS 的线路与剧集：`vod_play_from` 用 `$$$` 分线路名，`vod_play_url` 用 `$$$` 分线路、`#` 分集、`集名$地址`。
     * 直链（m3u8 / mp4）的线路排在前面（多数采集站另有一条网页播放器线路，需要嗅探）。
     */
    fun parseRoads(from: String, urls: String, sortDirect: Boolean = true): List<AnimeRoad> {
        if (urls.isBlank()) return emptyList()
        val names = from.split("$$$")
        val roads = urls.split("$$$").mapIndexedNotNull { index, part ->
            val episodes = part.split('#').map(String::trim).filter(String::isNotEmpty).mapIndexedNotNull { n, raw ->
                val cut = raw.indexOf('$')
                val name = if (cut > 0) raw.substring(0, cut).trim() else "第 ${n + 1} 集"
                val rawUrl = (if (cut >= 0) raw.substring(cut + 1) else raw).substringBefore('$').trim()
                // 少数采集站给协议相对地址（//cdn.host/x/index.m3u8），补上 https 才能被识别为直链并播放。
                val url = if (rawUrl.startsWith("//")) "https:$rawUrl" else rawUrl
                if (url.isEmpty()) null else AnimeEpisode(name.ifEmpty { "第 ${n + 1} 集" }, url)
            }
            if (episodes.isEmpty()) null
            else AnimeRoad(names.getOrNull(index)?.trim()?.takeIf { it.isNotEmpty() } ?: "线路 ${index + 1}", episodes)
        }
        if (!sortDirect) return roads
        return roads.sortedByDescending { road -> road.episodes.count { looksLikeMediaUrl(it.url) } * 2 >= road.episodes.size }
    }

    /** 同 VideoSniffer 的 looksLikeMedia，但不依赖 android.net（单元测试可用）。 */
    fun looksLikeMediaUrl(url: String): Boolean {
        val normalized = url.trim().let { if (it.startsWith("//")) "https:$it" else it }
        val path = normalized.substringBefore('?').substringBefore('#').lowercase()
        return path.startsWith("http") && (path.endsWith(".m3u8") || path.endsWith(".m3u") || path.endsWith(".mp4") || path.endsWith(".flv") || path.contains(".m3u8/"))
    }

    fun stripHtml(html: String): String = html
        .replace(Regex("(?i)<br\\s*/?>|</p>"), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace(Regex("[ \\t\\u3000]+"), " ")
        .replace(Regex("\\n\\s*\\n+"), "\n")
        .trim()

    /**
     * TVBox 配置：去掉整行 `//` 注释后按 JSON 解析，取 `sites` 里 `type == 1` 的站点（api 为 http 地址）。
     * 多仓配置（`urls` / `storeHouse`）不展开，提示用户填其中一个仓库地址。
     */
    fun parseTvBox(text: String, origin: String, idOf: (String) -> String, now: Long): TvBoxImport {
        val cleaned = text.trim().removePrefix("\uFEFF").lines()
            .filterNot { it.trimStart().startsWith("//") }
            .joinToString("\n")
        val obj = try { JSONObject(cleaned) } catch (e: Exception) {
            throw IllegalArgumentException("不是有效的 TVBox 配置 JSON（加密或图片包装的配置不支持）")
        }
        val sites = obj.optJSONArray("sites")
        if (sites == null) {
            if (obj.has("urls") || obj.has("storeHouse")) throw IllegalArgumentException("这是多仓配置，请改填其中一个仓库的配置地址")
            throw IllegalArgumentException("配置里没有 sites")
        }
        var skipped = 0
        val out = ArrayList<VodSite>()
        for (i in 0 until sites.length()) {
            val s = sites.optJSONObject(i) ?: continue
            val api = s.optString("api").trim()
            if (s.optInt("type", -1) == 1 && (api.startsWith("http://") || api.startsWith("https://"))) {
                if (out.none { it.api == api }) out += VodSite(idOf(api), s.optString("name").trim().ifEmpty { api }, api, origin, true, now)
            } else skipped++
        }
        return TvBoxImport(out, skipped)
    }

    /** 判断用户粘贴 / 拉取到的文本是 TVBox 配置（有 sites / urls）还是苹果CMS 接口返回。 */
    fun isTvBoxConfig(text: String): Boolean {
        val t = text.trim().removePrefix("\uFEFF")
        return t.startsWith("{") && (Regex("\"sites\"\\s*:").containsMatchIn(t) || Regex("\"urls\"\\s*:").containsMatchIn(t)) &&
            !Regex("\"list\"\\s*:").containsMatchIn(t)
    }
}
