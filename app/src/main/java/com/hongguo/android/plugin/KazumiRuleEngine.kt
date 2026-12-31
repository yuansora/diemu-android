package com.hongguo.android.plugin

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.helper.W3CDom
import org.w3c.dom.Attr
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.w3c.dom.NodeList
import java.net.URLEncoder
import javax.xml.xpath.XPath
import javax.xml.xpath.XPathConstants
import javax.xml.xpath.XPathFactory

/**
 * Kazumi 规则引擎（XPath 模式），语义照 Predidit/Kazumi（GPL-3.0）的
 * lib/services/plugin/xpath_rule_strategy.dart 与 lib/utils/episode_url.dart：
 *
 * - 搜索：searchURL 里的 `@keyword` 换成 URL 编码（表单编码，空格为 +）的关键词；usePost 时去掉查询串作 POST 地址，
 *   查询参数作表单体；
 * - 在搜索页上求 searchList，对每个节点相对求 searchName（取文本）与 searchResult（取 href）；名称或地址为空的跳过；
 * - 详情页：chapterRoads 是每条线路的节点，线路内 chapterResult 是剧集链接（文本去掉空白作集名，空则「第N集」，
 *   href 按 baseURL 规范化）；没有有效剧集的线路跳过，线路名「播放线路N」；
 * - 反爬：antiCrawlerConfig.enabled 时按 captchaDetectType（1 XPath / 2 文本 / 3 正则）检测验证页。
 *
 * HTML 用 jsoup 解析后转成 W3C DOM，再用 javax.xml.xpath（XPath 1.0）求值。规则里写的 `//x` 在节点上求值时
 * 相对该节点（与 Kazumi 用的 xpath_selector 一致），所以这里给以 `/` 开头的相对表达式补上 `.`。
 */
object KazumiRuleEngine {
    const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    /** 解析一条规则 JSON；格式不对时抛 [IllegalArgumentException]（中文原因）。 */
    fun parseRule(json: String): KazumiRule {
        val obj = try { JSONObject(json.trim().removePrefix("\uFEFF")) } catch (e: Exception) {
            throw IllegalArgumentException("不是有效的规则 JSON")
        }
        val name = obj.optString("name").trim()
        require(name.isNotEmpty()) { "规则缺少 name" }
        val searchMode = obj.optString("searchMode", "xpath").ifBlank { "xpath" }
        if (searchMode == "xpath") require(obj.optString("searchURL").isNotBlank()) { "规则缺少 searchURL" }
        val anti = obj.optJSONObject("antiCrawlerConfig")
        return KazumiRule(
            api = obj.opt("api")?.toString().orEmpty().ifBlank { "1" },
            type = obj.optString("type", "anime"),
            name = name,
            version = obj.opt("version")?.toString().orEmpty(),
            muliSources = obj.optBoolean("muliSources", true),
            useWebview = obj.optBoolean("useWebview", true),
            useNativePlayer = obj.optBoolean("useNativePlayer", true),
            usePost = obj.optBoolean("usePost", false),
            useLegacyParser = obj.optBoolean("useLegacyParser", false),
            adBlocker = obj.optBoolean("adBlocker", false),
            userAgent = obj.optString("userAgent"),
            baseUrl = obj.optString("baseURL"),
            searchUrl = obj.optString("searchURL"),
            searchList = obj.optString("searchList"),
            searchName = obj.optString("searchName"),
            searchResult = obj.optString("searchResult"),
            chapterRoads = obj.optString("chapterRoads"),
            chapterResult = obj.optString("chapterResult"),
            referer = obj.optString("referer"),
            searchMode = searchMode,
            chapterMode = obj.optString("chapterMode", "xpath").ifBlank { "xpath" },
            antiCrawler = AntiCrawlerConfig(
                enabled = anti?.optBoolean("enabled", false) ?: false,
                captchaType = anti?.optInt("captchaType", 1) ?: 1,
                captchaDetectType = anti?.optInt("captchaDetectType", 1) ?: 1,
                captchaDetectValue = anti?.optString("captchaDetectValue").orEmpty(),
                raw = anti?.toString() ?: "{}",
            ),
            rawJson = obj.toString(),
        )
    }

    /** 规则仓库 index.json：数组，每项至少有 name。 */
    fun parseIndex(json: String): List<RepoRuleEntry> {
        val array = try { JSONArray(json.trim().removePrefix("\uFEFF")) } catch (e: Exception) {
            throw IllegalArgumentException("不是有效的规则仓库索引")
        }
        val result = ArrayList<RepoRuleEntry>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val name = item.optString("name").trim()
            if (name.isEmpty()) continue
            result += RepoRuleEntry(
                name = name,
                version = item.opt("version")?.toString().orEmpty(),
                author = item.optString("author"),
                lastUpdate = item.optLong("lastUpdate", 0L),
                antiCrawlerEnabled = item.optBoolean("antiCrawlerEnabled", false),
            )
        }
        return result
    }

    /** index.json 同目录下的 `<name>.json`。 */
    fun ruleUrlInRepo(indexUrl: String, name: String): String {
        val base = indexUrl.substringBefore('?').substringBeforeLast('/')
        return "$base/${URLEncoder.encode(name, "UTF-8").replace("+", "%20")}.json"
    }

    data class RuleRequest(val method: String, val url: String, val form: List<Pair<String, String>> = emptyList())

    fun searchRequest(rule: KazumiRule, keyword: String): RuleRequest {
        val url = rule.searchUrl.replace("@keyword", URLEncoder.encode(keyword, "UTF-8"))
        val parsed = url.toHttpUrlOrNull() ?: throw IllegalArgumentException("搜索 URL 无效: $url")
        if (!rule.usePost) return RuleRequest("GET", url)
        val form = parsed.queryParameterNames.flatMap { name -> parsed.queryParameterValues(name).map { name to it.orEmpty() } }
        return RuleRequest("POST", parsed.newBuilder().query(null).build().toString(), form)
    }

    fun chapterUrl(rule: KazumiRule, src: String): String = normalizeUrl(rule.baseUrl, src)

    fun headers(rule: KazumiRule): Map<String, String> = buildMap {
        put("User-Agent", rule.userAgent.ifBlank { DEFAULT_USER_AGENT })
        if (rule.referer.isNotBlank()) put("Referer", rule.referer)
    }

    class CaptchaRequiredException(val ruleName: String) : Exception("$ruleName 需要验证")

    data class SearchParse(val items: List<AnimeSearchItem>, val captcha: Boolean)

    fun parseSearch(html: String, rule: KazumiRule): SearchParse {
        val doc = HtmlXPath(html, rule.baseUrl)
        if (detectsCaptcha(html, rule.antiCrawler, doc)) return SearchParse(emptyList(), captcha = true)
        val items = ArrayList<AnimeSearchItem>()
        for (node in doc.nodes(rule.searchList, null)) {
            val name = doc.nodes(rule.searchName, node).firstOrNull()?.let(::textOf)?.trim().orEmpty()
            val src = doc.nodes(rule.searchResult, node).firstOrNull()?.let(::hrefOf)?.trim().orEmpty()
            if (name.isEmpty() || src.isEmpty()) continue
            items += AnimeSearchItem(rule.name, name, src, coverOf(doc, node, rule))
        }
        return SearchParse(items, captcha = false)
    }

    fun parseChapters(html: String, rule: KazumiRule, detailUrl: String = ""): List<AnimeRoad> {
        val doc = HtmlXPath(html, rule.baseUrl)
        val raw = ArrayList<List<AnimeEpisode>>()
        for (roadNode in doc.nodes(rule.chapterRoads, null)) {
            val episodes = ArrayList<AnimeEpisode>()
            doc.nodes(rule.chapterResult, roadNode).forEachIndexed { index, episode ->
                val href = hrefOf(episode)?.trim().orEmpty()
                if (href.isEmpty() || href.startsWith("javascript", ignoreCase = true) || href == "#") return@forEachIndexed
                val name = textOf(episode).replace(Regex("\\s+"), "")
                episodes += AnimeEpisode(name.ifEmpty { "第${index + 1}集" }, normalizeUrl(rule.baseUrl, href))
            }
            raw += episodes
        }
        return cleanRoads(raw, normalizeUrl(rule.baseUrl, detailUrl))
    }

    /**
     * d21（beta 8 真机录屏：选集里混进「首页、新番、AI女友、一拳超人」等整页导航/推荐链接，真集重复，点了播别的作品）：
     * 线路节点写得宽（或线路节点互相嵌套）时，chapterResult 会把页面上别的 <a> 也抓进来。这里只留真正的剧集：
     * 1. 链接「形状」（路径里数字换成 #）取剧集名最像「第N集/数字」的那一种，其他形状（导航、详情页、分类页）去掉；
     * 2. 同形状里有多段数字时，第一段是作品 id：只留和详情页 id 一致的（详情页没 id 时取出现最多的）——推荐区别的作品的播放链接去掉；
     * 3. 每条线路内按地址去重；全部集都带集号时按集号排序；
     * 4. 和别的线路完全相同、或是别的线路子集的线路（「最近更新」小块、嵌套的外层节点）去掉。
     * 过滤后一集都不剩时退回原样（不让规则整条失效）。纯函数，单测见 D21ChapterCleanTest。
     */
    internal fun cleanRoads(raw: List<List<AnimeEpisode>>, detailUrl: String = ""): List<AnimeRoad> {
        val all = raw.flatten()
        if (all.isEmpty()) return emptyList()
        fun pathOf(url: String) = url.toHttpUrlOrNull()?.let { it.host + it.encodedPath + (it.encodedQuery?.let { q -> "?$q" } ?: "") } ?: url
        fun shape(url: String) = pathOf(url).replace(Regex("\\d+"), "#")
        fun numbers(url: String) = Regex("\\d+").findAll(pathOf(url).substringAfter('/')).map { it.value }.toList()
        val episodeLike = Regex("^(第?[0-9一二三四五六七八九十百零]+[集话話期回]?|ep?\\d+|\\d+(\\.\\d+)?|.*第[0-9一二三四五六七八九十百零]+[集话話期回].*|sp\\d*|ova\\d*|oad\\d*|[集话]?\\d+[集话話]?[(（].*|.*(完结|全集|特别篇|总集篇|PV|预告|正片|HD|BD|TC|TV)\\d*)$", RegexOption.IGNORE_CASE)
        val score = all.groupBy { shape(it.url) }.mapValues { (_, eps) -> eps.count { episodeLike.matches(it.name) } * 4 + eps.size }
        val bestShape = score.maxByOrNull { it.value }?.key
        val shapeOk = all.filter { shape(it.url) == bestShape }
        var keep: (AnimeEpisode) -> Boolean = { shape(it.url) == bestShape }
        if (shapeOk.isNotEmpty() && numbers(shapeOk.first().url).size >= 2) {
            val detailIds = Regex("\\d{2,}").findAll(pathOf(detailUrl).substringAfter('/')).map { it.value }.toSet()
            val firsts = shapeOk.map { numbers(it.url).first() }
            val workId = firsts.firstOrNull { it in detailIds } ?: firsts.groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
            val prev = keep
            keep = { prev(it) && numbers(it.url).firstOrNull() == workId }
        }
        val numRe = Regex("(\\d+(\\.\\d+)?)")
        fun epNo(e: AnimeEpisode): Double? = numRe.find(e.name)?.value?.toDoubleOrNull()
        var roads = raw.map { eps ->
            val list = eps.filter(keep).distinctBy { it.url }
            if (list.isNotEmpty() && list.all { epNo(it) != null } && list.map { epNo(it) }.distinct().size == list.size) list.sortedBy { epNo(it) } else list
        }.filter { it.isNotEmpty() }
        if (roads.isEmpty()) roads = raw.map { it.distinctBy { e -> e.url } }.filter { it.isNotEmpty() }
        // 外层容器节点（它的集 = 里面两条以上线路的并集）去掉，只留叶子线路。
        run {
            val s0 = roads.map { r -> r.map { it.url }.toSet() }
            roads = roads.filterIndexed { i, _ ->
                val inner = s0.indices.filter { j -> j != i && s0[j].size < s0[i].size && s0[i].containsAll(s0[j]) }
                !(inner.size >= 2 && inner.flatMap { s0[it] }.toSet() == s0[i] && inner.any { a -> inner.any { b -> !s0[a].containsAll(s0[b]) && !s0[b].containsAll(s0[a]) } })
            }
        }
        // 去掉与别的线路相同或被包含的线路（保留集多的那条；相同时保留先出现的）。
        val sets = roads.map { r -> r.map { it.url }.toSet() }
        val kept = roads.indices.filter { i ->
            roads.indices.none { j -> j != i && sets[j].containsAll(sets[i]) && (sets[j].size > sets[i].size || j < i) }
        }
        return kept.mapIndexed { n, i -> AnimeRoad("播放线路${n + 1}", roads[i]) }
    }

    fun detectsCaptcha(html: String, config: AntiCrawlerConfig, parsed: HtmlXPath? = null): Boolean {
        if (!config.enabled) return false
        val value = config.captchaDetectValue.trim()
        if (value.isEmpty()) return false
        return when (config.captchaDetectType) {
            2 -> html.contains(value)
            3 -> runCatching { Regex(value, setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).containsMatchIn(html) }.getOrDefault(false)
            else -> (parsed ?: HtmlXPath(html, "")).nodes(value, null).isNotEmpty()
        }
    }

    /**
     * Kazumi normalizeEpisodeUrl：相对地址按 baseURL 解析；与 baseURL 同主机同端口的 http(s) 换成 baseURL 的协议；
     * 空查询串与空片段去掉。解析不了时原样返回（去首尾空白）。
     */
    fun normalizeUrl(baseUrl: String, raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val base = baseUrl.trim().toHttpUrlOrNull()
        val resolved = trimmed.toHttpUrlOrNull()
            ?: (if (trimmed.startsWith("//")) "${base?.scheme ?: "https"}:$trimmed".toHttpUrlOrNull() else null)
            ?: base?.resolve(trimmed)
            ?: return trimmed
        var builder = resolved.newBuilder()
        if (base != null && resolved.scheme != base.scheme && resolved.host == base.host && samePort(base, resolved)) {
            builder = builder.scheme(base.scheme).port(base.port)
        }
        if (resolved.encodedQuery.isNullOrEmpty()) builder = builder.encodedQuery(null)
        if (resolved.encodedFragment.isNullOrEmpty()) builder = builder.encodedFragment(null)
        return builder.build().toString()
    }

    /** 端口相同，或两边都是各自协议的默认端口（Kazumi：hasPort 相同且端口相同）。 */
    private fun samePort(base: okhttp3.HttpUrl, resolved: okhttp3.HttpUrl): Boolean {
        val baseDefault = base.port == okhttp3.HttpUrl.defaultPort(base.scheme)
        val resolvedDefault = resolved.port == okhttp3.HttpUrl.defaultPort(resolved.scheme)
        return if (baseDefault || resolvedDefault) baseDefault && resolvedDefault else base.port == resolved.port
    }

    /**
     * d16（用户「展示封面啊你展示个文字干啥」）：结果卡的封面先用源自己的图——规则 JSON 里有 `searchImg`（XPath）就用它，
     * 否则取结果节点里第一张 <img>（data-original / data-src / src，跳过 data: 占位）。相对地址按 baseUrl 补全。
     */
    internal fun coverOf(doc: HtmlXPath, node: Node, rule: KazumiRule): String {
        val custom = runCatching { JSONObject(rule.rawJson).optString("searchImg") }.getOrNull().orEmpty().trim()
        val raw = runCatching {
            if (custom.isNotEmpty()) doc.nodes(custom, node).firstOrNull()?.let { n ->
                if (n is Element) imgSrc(n) else textOf(n)
            } else (doc.nodes("//img", node).firstOrNull() as? Element)?.let(::imgSrc)
        }.getOrNull().orEmpty().trim()
        if (raw.isEmpty() || raw.startsWith("data:")) return ""
        return when {
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("http") -> raw
            else -> rule.baseUrl.toHttpUrlOrNull()?.resolve(raw)?.toString().orEmpty()
        }
    }

    private fun imgSrc(e: Element): String = listOf("data-original", "data-src", "data-lazy-src", "src")
        .map { e.getAttribute(it).trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("data:") }.orEmpty()

    private fun textOf(node: Node): String = when (node) {
        is Attr -> node.value
        else -> node.textContent.orEmpty()
    }

    private fun hrefOf(node: Node): String? = when (node) {
        is Attr -> node.value
        is Element -> node.getAttribute("href").takeIf { it.isNotEmpty() }
        else -> node.textContent
    }
}

/** 一页 HTML 的 XPath 视图（jsoup → W3C DOM，非命名空间，`//div` 直接可用）。 */
class HtmlXPath(html: String, baseUri: String) {
    private val document = W3CDom().namespaceAware(false).fromJsoup(Jsoup.parse(html, baseUri))
    private val xpath: XPath = XPathFactory.newInstance().newXPath()

    /** 在 [context]（null = 整个文档）上求 [expression]；节点上以 `/` 开头的表达式相对该节点。 */
    fun nodes(expression: String, context: Node?): List<Node> {
        val expr = expression.trim()
        if (expr.isEmpty()) return emptyList()
        val target: Node = context ?: document
        val relative = if (context != null && expr.startsWith("/")) ".$expr" else expr
        val list = try {
            xpath.evaluate(relative, target, XPathConstants.NODESET) as NodeList
        } catch (e: Exception) {
            throw IllegalArgumentException("XPath 无效：$expression")
        }
        return List(list.length) { list.item(it) }
    }
}
