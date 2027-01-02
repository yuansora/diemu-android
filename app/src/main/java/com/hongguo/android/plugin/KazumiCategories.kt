// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import org.json.JSONArray
import org.json.JSONObject

/**
 * 规则源频道 / 分类自动识别（drpy 思路的轻量版，纯函数）：
 *  - 先看 Kazumi 规则 JSON 里可选的 channels / categories 字段（数组或字符串）；
 *  - 没有就抓源站首页 HTML，从导航链接里找常见的分类 / 频道词（电影 / 剧集 / 综艺 / 动漫 / 番剧 / 国漫 / 日漫…）；
 *  - 都识别不到就返回空列表，页面优雅退回搜索（不崩、不空转）。
 */
internal object KazumiCategories {
    private val Common = listOf(
        "电影", "剧集", "电视剧", "综艺", "动漫", "动画", "番剧", "国漫", "日漫", "欧美", "港台", "泰国", "韩国",
        "剧场版", "新番", "连载", "完结", "热血", "恋爱", "喜剧", "动作", "科幻", "恐怖", "悬疑", "纯爱", "日常",
        "运动", "机战", "奇幻", "冒险", "搞笑", "校园", "后宫", "治愈", "纪录片", "短剧", "电影解说",
    )
    private val anchor = Regex("<a\\b[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    fun normalizeNames(names: List<String>, limit: Int = 24): List<String> {
        val out = LinkedHashMap<String, String>()
        names.forEach { raw ->
            val name = raw.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim().take(12)
            if (name.isNotEmpty() && name !in out && name.length <= 12) out[name] = name
        }
        return out.keys.take(limit)
    }

    /** 从规则 JSON 的 channels / categories / category 字段读频道名；没有返回空。 */
    fun parseRuleChannels(rawJson: String): List<String> {
        val obj = runCatching { JSONObject(rawJson.trim().removePrefix("\uFEFF")) }.getOrNull() ?: return emptyList()
        val names = ArrayList<String>()
        listOf("channels", "categories", "categoriesList").forEach { key ->
            val arr = obj.optJSONArray(key)
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    when (val v = arr.opt(i)) {
                        is String -> names += v
                        is JSONObject -> names += v.optString("name").ifBlank { v.optString("title") }
                    }
                }
            } else {
                val single = obj.optString(key, "")
                if (single.isNotBlank()) names += single.split(',', '，')
            }
        }
        obj.optJSONObject("category")?.let { names += it.optString("name").ifBlank { it.optString("title") } }
        return normalizeNames(names)
    }

    /** 从源站 HTML 导航链接里识别常见频道名（文本去空白后匹配）；识别不到返回空。 */
    fun detectFromHtml(html: String, baseUrl: String = ""): List<String> {
        if (html.isBlank()) return emptyList()
        val hits = ArrayList<String>()
        for (m in anchor.findAll(html.take(400_000))) {
            val href = m.groupValues[1].lowercase()
            if (href.startsWith("javascript") || href.startsWith("#")) continue
            val text = m.groupValues[2].replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
            if (text.isEmpty() || text.length > 8) continue
            val name = if (text.length > 2 && text.endsWith("片")) text else text
            if (Common.any { it == name || (name.contains(it) && name.length <= 4) }) hits += name
        }
        return normalizeNames(hits)
    }

    /** 汇总：规则内声明 + 首页 HTML 识别（去重）。 */
    fun combine(ruleChannels: List<String>, htmlChannels: List<String>): List<String> = normalizeNames(ruleChannels + htmlChannels)
}
