package com.hongguo.android.plugin

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * XMLTV 节目单（只取「正在播 / 下一个」所需）：流式读取，只保留播放列表里有的频道、
 * [windowStartMs]..[windowEndMs] 之间的节目。频道按 tvg-id 匹配 channel id，没有 tvg-id 时按 display-name 匹配。
 */
object XmltvParser {
    /**
     * @param wanted 频道匹配键（小写）：tvg-id、tvg-name 或频道名 → 调用方自己的频道 id 列表。
     * @return 调用方频道 id → 按开始时间排序的节目。
     */
    fun parse(
        input: InputStream,
        wanted: Map<String, List<String>>,
        windowStartMs: Long,
        windowEndMs: Long,
    ): Map<String, List<EpgProgramme>> {
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)
        // XMLTV channel id → 我们的频道 id
        val idMap = HashMap<String, List<String>>()
        val result = HashMap<String, MutableList<EpgProgramme>>()
        var currentChannelId: String? = null
        var inDisplayName = false
        var programmeTargets: List<String>? = null
        var programmeStart = 0L
        var programmeStop = 0L
        var inTitle = false
        var title = ""
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "channel" -> {
                        currentChannelId = parser.getAttributeValue(null, "id")
                        currentChannelId?.let { id -> wanted[id.lowercase()]?.let { idMap[id] = it } }
                    }
                    "display-name" -> inDisplayName = currentChannelId != null
                    "programme" -> {
                        val channel = parser.getAttributeValue(null, "channel")
                        val targets = channel?.let { idMap[it] ?: wanted[it.lowercase()] }
                        val start = parseTime(parser.getAttributeValue(null, "start"))
                        val stop = parseTime(parser.getAttributeValue(null, "stop"))
                        programmeTargets = if (targets != null && stop > windowStartMs && start < windowEndMs) targets else null
                        programmeStart = start; programmeStop = stop; title = ""
                    }
                    "title" -> inTitle = programmeTargets != null && title.isEmpty()
                }
                XmlPullParser.TEXT -> {
                    if (inDisplayName) {
                        val name = parser.text.trim().lowercase()
                        val id = currentChannelId
                        if (id != null && name.isNotEmpty() && id !in idMap) wanted[name]?.let { idMap[id] = it }
                    } else if (inTitle) {
                        title = parser.text.trim()
                    }
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "channel" -> currentChannelId = null
                    "display-name" -> inDisplayName = false
                    "title" -> inTitle = false
                    "programme" -> {
                        programmeTargets?.forEach { target ->
                            result.getOrPut(target) { ArrayList() } += EpgProgramme(title, programmeStart, programmeStop)
                        }
                        programmeTargets = null
                    }
                }
            }
            event = parser.next()
        }
        return result.mapValues { (_, list) -> list.sortedBy { it.startMs } }
    }

    /** XMLTV 时间：`20261227013000 +0800`（无时区时按 UTC）。 */
    fun parseTime(value: String?): Long {
        if (value.isNullOrBlank()) return 0L
        val trimmed = value.trim()
        return runCatching {
            if (trimmed.length > 14) {
                SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).parse(trimmed.replace(Regex("\\s+"), " "))!!.time
            } else {
                SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                    .parse(trimmed.padEnd(14, '0'))!!.time
            }
        }.getOrDefault(0L)
    }

    fun nowNext(programmes: List<EpgProgramme>?, nowMs: Long): EpgNowNext {
        if (programmes.isNullOrEmpty()) return EpgNowNext(null, null)
        val nowIndex = programmes.indexOfFirst { nowMs >= it.startMs && nowMs < it.stopMs }
        return if (nowIndex >= 0) EpgNowNext(programmes[nowIndex], programmes.getOrNull(nowIndex + 1))
        else EpgNowNext(null, programmes.firstOrNull { it.startMs > nowMs })
    }
}
