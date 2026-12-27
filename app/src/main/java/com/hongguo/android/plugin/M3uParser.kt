package com.hongguo.android.plugin

/**
 * M3U / M3U8 播放列表解析（纯 Kotlin，可在 JVM 单元测试里跑）。
 *
 * 支持：
 * - `#EXTM3U url-tvg="…"` / `x-tvg-url="…"`（XMLTV 节目单地址，多个时取第一个）；
 * - `#EXTINF:-1 tvg-id="…" tvg-name="…" tvg-logo="…" group-title="…",显示名`（属性可用双引号、单引号或不加引号）；
 * - `#EXTGRP:分组`（没有 group-title 时用）；
 * - `#EXTVLCOPT:http-user-agent=…` / `http-referrer=…`（播放时作请求头）；
 * - 另外兼容常见的 txt 直播源格式：`分组,#genre#` 与 `频道名,地址`。
 */
object M3uParser {
    private val attrRegex = Regex("""([A-Za-z0-9_-]+)\s*=\s*("([^"]*)"|'([^']*)'|([^\s,]+))""")

    fun parse(text: String): M3uParseResult {
        val lines = text.removePrefix("\uFEFF").lineSequence().map { it.trim() }.toList()
        val firstContent = lines.firstOrNull { it.isNotEmpty() } ?: return M3uParseResult(emptyList())
        if (!firstContent.startsWith("#EXTM3U", ignoreCase = true) && !firstContent.startsWith("#EXTINF", ignoreCase = true)) {
            return M3uParseResult(parseTxt(lines))
        }
        val channels = ArrayList<M3uChannel>()
        var epg = ""
        var pending: PendingEntry? = null
        var extGroup = ""
        var ua = ""
        var referer = ""
        for (line in lines) {
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    val attrs = attributes(line.drop("#EXTM3U".length))
                    val tvg = attrs["url-tvg"] ?: attrs["x-tvg-url"] ?: ""
                    if (epg.isEmpty() && tvg.isNotBlank()) epg = tvg.split(',').first().trim()
                }
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val body = line.substringAfter(':', "")
                    val (attrPart, name) = splitExtinf(body)
                    pending = PendingEntry(attributes(attrPart), name.trim())
                    extGroup = ""; ua = ""; referer = ""
                }
                line.startsWith("#EXTGRP", ignoreCase = true) -> extGroup = line.substringAfter(':', "").trim()
                line.startsWith("#EXTVLCOPT", ignoreCase = true) -> {
                    val opt = line.substringAfter(':', "")
                    val key = opt.substringBefore('=').trim().lowercase()
                    val value = opt.substringAfter('=', "").trim()
                    when (key) {
                        "http-user-agent" -> ua = value
                        "http-referrer", "http-referer" -> referer = value
                    }
                }
                line.startsWith("#") -> Unit
                else -> {
                    val entry = pending
                    val attrs = entry?.attrs ?: emptyMap()
                    val tvgName = attrs["tvg-name"].orEmpty()
                    val display = entry?.name?.takeIf { it.isNotEmpty() } ?: tvgName.ifEmpty { line.substringAfterLast('/') }
                    channels += M3uChannel(
                        name = display,
                        url = line,
                        tvgId = attrs["tvg-id"].orEmpty(),
                        tvgName = tvgName,
                        logo = attrs["tvg-logo"].orEmpty(),
                        group = attrs["group-title"]?.takeIf { it.isNotBlank() } ?: extGroup,
                        userAgent = ua.ifEmpty { attrs["http-user-agent"].orEmpty() },
                        referer = referer.ifEmpty { attrs["http-referrer"].orEmpty() },
                    )
                    pending = null
                    extGroup = ""; ua = ""; referer = ""
                }
            }
        }
        return M3uParseResult(channels, epg)
    }

    /** `#EXTINF:` 之后：属性部分与逗号后的显示名（逗号在引号里时不算分隔）。 */
    internal fun splitExtinf(body: String): Pair<String, String> {
        var quote: Char? = null
        for (i in body.indices) {
            val c = body[i]
            if (quote != null) {
                if (c == quote) quote = null
            } else if (c == '"' || c == '\'') {
                quote = c
            } else if (c == ',') {
                return body.substring(0, i) to body.substring(i + 1)
            }
        }
        return body to ""
    }

    internal fun attributes(text: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        attrRegex.findAll(text).forEach { m ->
            val key = m.groupValues[1].lowercase()
            val value = m.groups[3]?.value ?: m.groups[4]?.value ?: m.groups[5]?.value ?: ""
            if (key !in result) result[key] = value.trim()
        }
        return result
    }

    private fun parseTxt(lines: List<String>): List<M3uChannel> {
        val channels = ArrayList<M3uChannel>()
        var group = ""
        for (line in lines) {
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue
            val name = line.substringBefore(',', "").trim()
            val value = line.substringAfter(',', "").trim()
            if (name.isEmpty() || value.isEmpty()) continue
            if (value.equals("#genre#", ignoreCase = true)) { group = name; continue }
            // 一行里用 # 分隔的多个地址：取第一个。
            val url = value.split('#').first().trim()
            if (url.contains("://")) channels += M3uChannel(name = name, url = url, group = group)
        }
        return channels
    }

    private class PendingEntry(val attrs: Map<String, String>, val name: String)
}
