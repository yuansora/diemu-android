package com.hongguo.android.plugin

import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import java.util.Base64
import javax.xml.parsers.DocumentBuilderFactory

/**
 * d16（用户「适配更多接入源类型 好多源都接入不了」「如果一个JSON中含有多个源 可以选择」）：
 * 用户自己粘贴 / 填地址的配置在这里解码、拆成候选站点。除首启导入的内置精选清单外，不内置、不推荐、不搜索任何地址。
 *
 * 支持：
 *  - 苹果CMS 接口：JSON（`ac=list/detail`）与 XML（`at=xml` / `provide/vod/at/xml`，`<rss><list><video>`）；
 *  - TVBox 单仓配置：`sites` 里 type 0（苹果CMS XML）、type 1（苹果CMS JSON）的站点；
 *  - 多仓配置：`urls: [{url, name}]` 与 `storeHouse: [{sourceName, sourceUrl}]`（各仓库再拉一次）；
 *  - 带 `//` 行尾注释、块注释、尾逗号的 JSON；
 *  - Base64 整段编码的配置、图片包装的配置（图片字节后 `**` + Base64）。
 *  - d17：type 3 的 jar 爬虫（csp_，用配置的 spider 或站点自己的 jar 字段）：在独立的插件进程里运行。
 * 不支持（导入时灰显并写明原因）：type 3 的 Python / JS 爬虫、type 4 远程爬虫、AES 加密配置（需要密钥）。
 */

/** 配置里的一个候选站点（导入前给用户勾选）。 */
data class SourceCandidate(
    val name: String,
    val api: String,
    /** 0 = 苹果CMS XML，1 = 苹果CMS JSON；其他为不支持。 */
    val type: Int,
    /** 不支持的原因；null = 可导入。 */
    val unsupported: String? = null,
    /** 来自哪个仓库（多仓配置时为仓库名）。 */
    val repo: String = "",
    /** d17：爬虫站点的 key / 类名（csp_Xxx）/ ext / 插件地址（`地址;md5;校验码`）；非爬虫为空。[api] 对爬虫是合成的唯一标识。 */
    val spiderKey: String = "",
    val spiderApi: String = "",
    val ext: String = "",
    val jar: String = "",
    val searchable: Boolean = true,
) {
    val supported: Boolean get() = unsupported == null
    val isSpider: Boolean get() = type == 3 && spiderApi.isNotEmpty()
    val format: String get() = when { isSpider -> VodFormat.SPIDER; type == 0 -> VodFormat.XML; else -> VodFormat.JSON }
}

object VodFormat {
    const val JSON = "json"
    const val XML = "xml"
    /** d17：TVBox jar 爬虫（插件进程里运行）。 */
    const val SPIDER = "spider"
}

/** 解出来的配置：单仓 = 站点列表；多仓 = 仓库地址列表（需要再拉）。 */
sealed class DecodedConfig {
    data class Sites(val candidates: List<SourceCandidate>) : DecodedConfig()
    data class Repos(val repos: List<Pair<String, String>>) : DecodedConfig()
}

/** d16（用户 17:01 导入 TVBox 配置却报「规则缺少 name」）：导入前先按结构判别是哪种格式，再交给对应的解析器。 */
enum class SourceFormat(val label: String) {
    TVBOX_SITES("TVBox 配置"),
    TVBOX_MULTI("TVBox 多仓配置"),
    KAZUMI_RULE("Kazumi 规则"),
    KAZUMI_INDEX("Kazumi 规则仓库"),
    CMS_JSON("苹果CMS 接口（JSON）"),
    CMS_XML("苹果CMS 接口（XML）"),
    WEB_PAGE("网页"),
    ENCRYPTED("加密配置"),
    UNKNOWN("无法识别的配置格式");

    val isVod: Boolean get() = this == TVBOX_SITES || this == TVBOX_MULTI || this == CMS_JSON || this == CMS_XML
    val isRule: Boolean get() = this == KAZUMI_RULE || this == KAZUMI_INDEX
}

object SourceImport {

    /**
     * 按结构判别：sites 数组 → TVBox 配置；urls / storeHouse 数组 → 多仓；name + searchURL（或 searchList）→ Kazumi 规则；
     * 顶层数组且元素有 name → 规则仓库 index；有 class / list → 苹果CMS JSON；`<rss` / `<?xml` → 苹果CMS XML。
     * 文本可以带注释、Base64、图片包装。
     */
    fun detect(raw: String): SourceFormat {
        val t0 = raw.trim().removePrefix("\uFEFF").trim()
        if (isXml(t0)) return SourceFormat.CMS_XML
        val low = t0.take(20).lowercase()
        if (low.startsWith("<!doctype") || low.startsWith("<html")) return SourceFormat.WEB_PAGE
        val text = try { unwrap(t0) } catch (e: IllegalArgumentException) {
            return if (e.message?.contains("加密") == true) SourceFormat.ENCRYPTED else SourceFormat.UNKNOWN
        }
        val json = stripJsonComments(text)
        if (json.startsWith("[")) {
            val array = runCatching { JSONArray(json) }.getOrNull() ?: return SourceFormat.UNKNOWN
            val first = array.optJSONObject(0) ?: return SourceFormat.UNKNOWN
            return if (first.has("name")) SourceFormat.KAZUMI_INDEX else SourceFormat.UNKNOWN
        }
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return SourceFormat.UNKNOWN
        return when {
            obj.optJSONArray("sites") != null -> SourceFormat.TVBOX_SITES
            obj.optJSONArray("urls") != null || obj.optJSONArray("storeHouse") != null -> SourceFormat.TVBOX_MULTI
            obj.has("name") && (obj.has("searchURL") || obj.has("searchList")) -> SourceFormat.KAZUMI_RULE
            obj.has("class") || obj.optJSONArray("list") != null -> SourceFormat.CMS_JSON
            else -> SourceFormat.UNKNOWN
        }
    }

    /** 站点名只做显示：去掉 emoji、零宽字符和多余空白（为空时退回 key / 地址）。 */
    fun cleanName(name: String): String = buildString {
        var i = 0
        while (i < name.length) {
            val cp = name.codePointAt(i)
            val skip = cp in 0x200B..0x200F || cp == 0xFEFF || cp in 0x2060..0x2064 || cp == 0xFE0F || cp == 0xFE0E ||
                cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF || cp in 0x231A..0x23FF || cp in 0x1F1E6..0x1F1FF || cp in 0xE0020..0xE007F ||
                Character.getType(cp) == Character.SURROGATE.toInt() || Character.getType(cp) == Character.PRIVATE_USE.toInt()
            if (!skip) appendCodePoint(cp)
            i += Character.charCount(cp)
        }
    }.replace(Regex("\\s+"), " ").trim()

    /** 去掉 JSON 里的 `//` 与 `/* */` 注释（字符串里的 `//`（如 http://）不动），再去掉 `,]` `,}` 尾逗号。 */
    fun stripJsonComments(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        var inString = false
        var quote = '"'
        while (i < text.length) {
            val c = text[i]
            if (inString) {
                out.append(c)
                if (c == '\\' && i + 1 < text.length) { out.append(text[i + 1]); i += 2; continue }
                if (c == quote) inString = false
                i++; continue
            }
            when {
                c == '"' || c == '\'' -> { inString = true; quote = c; out.append(c); i++ }
                c == '/' && i + 1 < text.length && text[i + 1] == '/' -> { while (i < text.length && text[i] != '\n') i++ }
                c == '/' && i + 1 < text.length && text[i + 1] == '*' -> {
                    val end = text.indexOf("*/", i + 2)
                    i = if (end < 0) text.length else end + 2
                }
                c == '#' && (out.isEmpty() || out.last() == '\n') -> { while (i < text.length && text[i] != '\n') i++ }
                else -> { out.append(c); i++ }
            }
        }
        return out.toString().replace(Regex(",\\s*([\\]}])"), "$1")
    }

    private fun looksJson(t: String) = t.startsWith("{") || t.startsWith("[")

    /**
     * 把拿到的文本解成 JSON 文本：原样 JSON、图片包装（`**` 后 Base64）、整段 Base64。
     * AES 加密的配置（`2423` 开头的十六进制或 `$#…#$` 包装）抛出「需要密钥」。
     */
    fun unwrap(raw: String): String {
        val t = raw.trim().removePrefix("\uFEFF").trim()
        if (looksJson(t)) return t
        // d17：开头就是 `//` / `/* */` / `#` 注释的配置（d16 测试抓到的）：去掉注释后是 JSON 就原样返回（后面解析时再去注释）。
        if (t.startsWith("//") || t.startsWith("/*") || t.startsWith("#")) {
            if (looksJson(stripJsonComments(t).trim())) return t
        }
        val marker = t.indexOf("**")
        if (marker >= 0) {
            decodeBase64(t.substring(marker + 2).trim())?.trim()?.let { if (looksJson(it)) return it }
        }
        if (t.startsWith("2423") && t.all { it.isLetterOrDigit() }) throw IllegalArgumentException("这是加密的配置（需要密钥），暂不支持")
        decodeBase64(t)?.trim()?.removePrefix("\uFEFF")?.let { if (looksJson(it)) return it }
        throw IllegalArgumentException("不是有效的配置 JSON（也不是 Base64 或图片包装的配置）")
    }

    private fun decodeBase64(text: String): String? {
        val compact = text.filterNot { it.isWhitespace() }
        if (compact.length < 8 || !compact.all { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' || it == '-' || it == '_' }) return null
        return runCatching { String(Base64.getMimeDecoder().decode(compact.replace('-', '+').replace('_', '/')), Charsets.UTF_8) }.getOrNull()
            ?.takeIf { it.isNotBlank() && it.count { ch -> ch == '\uFFFD' } == 0 }
    }

    /** 解析 TVBox 风格的配置文本（已 unwrap、可能带注释）。 */
    fun decodeConfig(raw: String, repoName: String = "", baseUrl: String = ""): DecodedConfig {
        val json = stripJsonComments(unwrap(raw))
        val obj = try { JSONObject(json) } catch (e: Exception) {
            throw IllegalArgumentException("配置 JSON 格式有误（${e.message?.take(60) ?: "无法解析"}）")
        }
        val sites = obj.optJSONArray("sites")
        if (sites != null) return DecodedConfig.Sites(parseSites(sites, repoName, obj.optString("spider").trim(), baseUrl))
        obj.optJSONArray("urls")?.let { urls ->
            val repos = (0 until urls.length()).mapNotNull { i ->
                val o = urls.optJSONObject(i) ?: return@mapNotNull null
                val url = o.optString("url").trim()
                if (!url.startsWith("http")) null else (o.optString("name").trim().ifEmpty { url } to url)
            }
            if (repos.isNotEmpty()) return DecodedConfig.Repos(repos)
        }
        obj.optJSONArray("storeHouse")?.let { houses ->
            val repos = (0 until houses.length()).mapNotNull { i ->
                val o = houses.optJSONObject(i) ?: return@mapNotNull null
                val url = o.optString("sourceUrl").trim()
                if (!url.startsWith("http")) null else (o.optString("sourceName").trim().ifEmpty { url } to url)
            }
            if (repos.isNotEmpty()) return DecodedConfig.Repos(repos)
        }
        throw IllegalArgumentException("配置里没有 sites（站点）也没有 urls / storeHouse（仓库）")
    }

    fun parseSites(sites: JSONArray, repoName: String = "", spider: String = "", baseUrl: String = ""): List<SourceCandidate> {
        val out = ArrayList<SourceCandidate>()
        for (i in 0 until sites.length()) {
            val s = sites.optJSONObject(i) ?: continue
            val api = s.optString("api").trim()
            val key = s.optString("key").trim()
            val name = cleanName(s.optString("name")).ifEmpty { cleanName(key) }.ifEmpty { api }
            val type = s.optInt("type", -1)
            val isHttp = api.startsWith("http://") || api.startsWith("https://")
            val searchable = s.optInt("searchable", 1) != 0
            if (type == 3 && api.startsWith("csp_")) {
                // d17：jar 爬虫。站点自己的 jar 优先，否则用配置顶层的 spider；相对地址按配置地址补全。
                val jar = com.hongguo.android.plugin.spider.SpiderJar.resolve(baseUrl, s.optString("jar").trim().ifEmpty { spider })
                val ext = when (val e = s.opt("ext")) {
                    null -> ""
                    is String -> com.hongguo.android.plugin.spider.SpiderJar.resolve(baseUrl, e)
                    else -> e.toString()
                }
                val spec = com.hongguo.android.plugin.spider.SpiderJar.parse(jar)
                val reason = when {
                    key.isEmpty() -> "爬虫站点缺少 key，无法加载"
                    spec == null -> "配置里没有爬虫插件（spider）地址，无法加载"
                    else -> com.hongguo.android.plugin.spider.SpiderJar.unreadableReason(spec)
                }
                val uid = "csp://" + key + "/" + api
                if (out.any { it.api == uid }) continue
                out += SourceCandidate(name, uid, type, reason, repoName, spiderKey = key, spiderApi = api, ext = ext, jar = jar, searchable = searchable)
                continue
            }
            val reason = when {
                type == 3 -> when {
                    api.endsWith(".py", true) || api.contains(".py?") -> "需要 Python 爬虫插件，暂不支持"
                    api.endsWith(".js", true) || api.contains(".js?") -> "需要 JS 爬虫插件，暂不支持"
                    else -> "未知的爬虫类型，暂不支持"
                }
                type == 4 -> "远程爬虫接口，暂不支持"
                type != 0 && type != 1 -> "未知站点类型（type $type），暂不支持"
                !isHttp -> "接口地址不是 http(s) 地址，暂不支持"
                else -> null
            }
            if (out.any { it.api == api && it.type == type }) continue
            out += SourceCandidate(name, api, type, reason, repoName, searchable = searchable)
        }
        return out
    }

    /** 判断一段接口返回（或粘贴的文本）是不是配置（而不是苹果CMS 接口返回）。 */
    fun isConfig(text: String): Boolean {
        val t = runCatching { unwrap(text) }.getOrNull() ?: return false
        return t.startsWith("{") && (Regex("\"(sites|urls|storeHouse)\"\\s*:").containsMatchIn(t)) &&
            !Regex("\"list\"\\s*:").containsMatchIn(t)
    }

    fun isXml(text: String): Boolean = text.trim().removePrefix("\uFEFF").trimStart().let { it.startsWith("<?xml") || it.startsWith("<rss") }
}

/**
 * 苹果CMS XML 接口（`<rss version="5.1"><list page pagecount recordcount><video>…</video></list><class><ty id="1">电影</ty></class></rss>`）。
 * 用 javax.xml DOM（Android 与 JVM 单测都有），不依赖 XmlPullParser。
 */
object VodXmlParser {
    private fun doc(text: String): Element {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { isExpandEntityReferences = false }
        }
        val body = text.trim().removePrefix("\uFEFF")
        return try {
            factory.newDocumentBuilder().parse(org.xml.sax.InputSource(java.io.StringReader(body))).documentElement
        } catch (e: Exception) {
            throw IllegalArgumentException("接口返回的不是苹果CMS XML")
        }
    }

    private fun Element.child(name: String): Element? {
        val nodes = getElementsByTagName(name)
        return (0 until nodes.length).map { nodes.item(it) }.firstOrNull { it.parentNode == this } as? Element
    }

    private fun Element.text(name: String): String = child(name)?.textContent?.trim().orEmpty()

    fun parseClasses(text: String): List<VodCategory> {
        val root = doc(text)
        val nodes = root.getElementsByTagName("ty")
        return (0 until nodes.length).mapNotNull { i ->
            val e = nodes.item(i) as? Element ?: return@mapNotNull null
            val id = e.getAttribute("id").trim()
            val name = e.textContent.trim()
            if (id.isEmpty() || name.isEmpty()) null else VodCategory(id, name)
        }
    }

    fun parsePage(text: String, siteId: String): VodPage {
        val root = doc(text)
        val list = root.getElementsByTagName("list").item(0) as? Element
        val videos = root.getElementsByTagName("video")
        val items = (0 until videos.length).mapNotNull { i -> (videos.item(i) as? Element)?.let { parseVideo(it, siteId) } }
        val page = list?.getAttribute("page")?.toIntOrNull() ?: 1
        val pageCount = list?.getAttribute("pagecount")?.toIntOrNull() ?: page
        return VodPage(items, page, pageCount)
    }

    private fun parseVideo(v: Element, siteId: String): VodItem? {
        val id = v.text("id")
        val name = v.text("name")
        if (id.isEmpty() || name.isEmpty()) return null
        val dl = v.child("dl")
        val dds = dl?.getElementsByTagName("dd")
        val froms = ArrayList<String>(); val urls = ArrayList<String>()
        if (dds != null) for (i in 0 until dds.length) {
            val dd = dds.item(i) as? Element ?: continue
            froms += dd.getAttribute("flag").trim()
            urls += dd.textContent.trim()
        }
        return VodItem(
            siteId = siteId,
            id = id,
            name = name,
            pic = v.text("pic").let { if (it.startsWith("//")) "https:$it" else it },
            remarks = v.text("note"),
            year = v.text("year").takeIf { it != "0" }.orEmpty(),
            area = v.text("area"),
            typeName = v.text("type"),
            content = VodParser.stripHtml(v.text("des")),
            actor = v.text("actor"),
            director = v.text("director"),
            roads = VodParser.parseRoads(froms.joinToString("$$$"), urls.joinToString("$$$")),
        )
    }
}
