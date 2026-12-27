package com.hongguo.android.plugin

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * d8：Bangumi（bgm.tv）公开 API，只取番剧的元数据（封面、评分、简介、放送日），不涉及任何视频地址。
 * - 动漫首页「每日放送」：`GET /calendar`（Kazumi 首页同源）；
 * - Kazumi 规则搜索结果只有片名和链接：按片名 `POST /v0/search/subjects` 取第一条番剧的封面 / 评分 / 简介。
 * 按 Bangumi API 约定带上可识别的 User-Agent。
 */
data class BangumiSubject(
    val id: Long,
    val name: String,
    val nameCn: String,
    val cover: String,
    val score: Double,
    val summary: String,
    val airDate: String,
) {
    val title: String get() = nameCn.ifBlank { name }
}

data class BangumiDay(val weekday: Int, val label: String, val items: List<BangumiSubject>)

object BangumiParser {
    private fun images(o: JSONObject?): String {
        if (o == null) return ""
        val url = listOf("large", "common", "medium").map { o.optString(it).trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        return if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url
    }

    fun parseSubject(o: JSONObject): BangumiSubject? {
        val id = o.optLong("id")
        if (id <= 0) return null
        val rating = o.optJSONObject("rating")
        return BangumiSubject(
            id = id,
            name = o.optString("name").trim(),
            nameCn = o.optString("name_cn").trim(),
            cover = images(o.optJSONObject("images")),
            score = rating?.optDouble("score", 0.0)?.takeIf { !it.isNaN() } ?: 0.0,
            summary = o.optString("summary").trim(),
            airDate = o.optString("air_date").ifBlank { o.optString("date") }.trim(),
        )
    }

    fun parseCalendar(text: String): List<BangumiDay> {
        val array = JSONArray(text.trim())
        return (0 until array.length()).mapNotNull { i ->
            val day = array.optJSONObject(i) ?: return@mapNotNull null
            val weekday = day.optJSONObject("weekday")
            val items = day.optJSONArray("items") ?: JSONArray()
            BangumiDay(
                weekday = weekday?.optInt("id") ?: (i + 1),
                label = weekday?.optString("cn").orEmpty().ifBlank { "星期${i + 1 }" },
                items = (0 until items.length()).mapNotNull { j -> items.optJSONObject(j)?.let(::parseSubject) }
                .sortedByDescending { it.score },
            )
        }
    }

    fun parseSearch(text: String): BangumiSubject? {
        val data = JSONObject(text.trim()).optJSONArray("data") ?: return null
        return (0 until data.length()).firstNotNullOfOrNull { data.optJSONObject(it)?.let(::parseSubject) }
    }

    /** 搜索关键词：去掉规则站点常见的「第二季」以外的杂项（[] 括号内容、清晰度标记）。 */
    fun cleanKeyword(name: String): String = name
    .replace(Regex("[\\[【（(][^\\]】）)]*[\\]】）)]"), " ")
    .replace(Regex("(?i)\\b(1080p|720p|4k|bd|hd)\\b"), " ")
    .replace(Regex("\\s+"), " ")
    .trim()
}

class BangumiClient(private val http: OkHttpClient) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _calendar = MutableStateFlow<List<BangumiDay>?>(null)
    val calendar: StateFlow<List<BangumiDay>?> = _calendar.asStateFlow()
    private val _calendarError = MutableStateFlow<String?>(null)
    val calendarError: StateFlow<String?> = _calendarError.asStateFlow()

    /** 片名 → 元数据（null = 查过但没有）。 */
    private val _meta = MutableStateFlow<Map<String, BangumiSubject?>>(emptyMap())
    val meta: StateFlow<Map<String, BangumiSubject?>> = _meta.asStateFlow()
    private val pending = HashSet<String>()
    @Volatile private var calendarLoading = false

    private fun request(url: String) = Request.Builder().url(url).header("User-Agent", UserAgent).header("Accept", "application/json")

    fun loadCalendar(force: Boolean = false) {
        if (calendarLoading || (_calendar.value!= null && !force)) return
        calendarLoading = true
        _calendarError.value = null
        scope.launch {
            try {
                http.newCall(request("$Base/calendar").build()).execute().use { r ->
                    if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code }")
                    _calendar.value = BangumiParser.parseCalendar(r.body?.string().orEmpty())
                }
            } catch (e: Exception) {
                _calendarError.value = "每日放送加载失败（${e.message ?: "网络错误" }）"
            } finally {
                calendarLoading = false
            }
        }
    }

    /** 按片名补元数据；已查过或正在查就跳过。 */
    fun ensure(name: String) {
        val key = name.trim()
        if (key.isEmpty() || _meta.value.containsKey(key)) return
        synchronized(pending) { if (!pending.add(key)) return }
        scope.launch {
            val subject = runCatching {
                val body = JSONObject()
                .put("keyword", BangumiParser.cleanKeyword(key).ifEmpty { key })
                .put("filter", JSONObject().put("type", JSONArray().put(2)))
                .toString().toRequestBody("application/json".toMediaType())
                http.newCall(request("$Base/v0/search/subjects?limit=1").post(body).build()).execute().use { r ->
                    if (!r.isSuccessful) null else BangumiParser.parseSearch(r.body?.string().orEmpty())
                }
            }.getOrNull()
            _meta.update { it + (key to subject) }
            synchronized(pending) { pending.remove(key) }
        }
    }

    companion object {
        private const val Base = "https://api.bgm.tv"
        const val UserAgent = "NHXXHNWAN/diemu-android (https://github.com/NHXXHNWAN/hongguo-android-COUI)"
    }
}
