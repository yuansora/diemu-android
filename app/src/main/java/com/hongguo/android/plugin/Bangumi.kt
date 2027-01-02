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
    /** 搜索结果里的播出平台（TV / WEB / OVA / 剧场版 …），日历条目里没有。 */
    val platform: String = "",
    /** 放送星期（1=周一 … 7=周日；日历条目有，搜索没有为 0）。 */
    val airWeekday: Int = 0,
    /** 总集数（没有为 0）。 */
    val eps: Int = 0,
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
            platform = o.optString("platform").trim(),
            airWeekday = o.optInt("air_weekday", 0).coerceIn(0, 7),
            eps = o.optInt("eps", o.optInt("total_episodes", 0)).coerceAtLeast(0),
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

    fun parseSearchAll(text: String): List<BangumiSubject> {
        val data = JSONObject(text.trim()).optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { data.optJSONObject(it)?.let(::parseSubject) }
    }

    /** 比较用的片名：去括号杂项、空白与标点，统一小写。 */
    fun normalize(name: String): String = cleanKeyword(name).lowercase()
        .replace(Regex("[\\s\\p{Punct}·・：:！!？?，,。、～~—–\\-]+"), "")

    /** 片名相似度 0..1：相同 1；一方包含另一方按长度比打折；否则字符二元组 Dice 系数。 */
    fun similarity(a: String, b: String): Double {
        val x = normalize(a); val y = normalize(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        if (x.contains(y) || y.contains(x)) return 0.9 * minOf(x.length, y.length).toDouble() / maxOf(x.length, y.length)
        fun grams(s: String) = if (s.length < 2) listOf(s) else (0 until s.length - 1).map { s.substring(it, it + 2) }
        val gx = grams(x); val gy = grams(y).toMutableList()
        var hit = 0
        for (g in gx) { val i = gy.indexOf(g); if (i >= 0) { hit++; gy.removeAt(i) } }
        return 2.0 * hit / (gx.size + grams(y).size)
    }

    /**
     * d9：按片名挑最像的番剧（原来直接取搜索第一条，「电锯人」会配成「动画【电锯人】手机游戏 OP Movie」）。
     * 分数 = 片名相似度（中文名、原名取高）+ TV 动画加分；低于 [MinConfidence] 视为没匹配上，不用 Bangumi 数据。
     */
    fun bestMatch(query: String, candidates: List<BangumiSubject>): BangumiSubject? = candidates
        .map { c ->
            val sim = maxOf(similarity(query, c.nameCn), similarity(query, c.name))
            val bonus = when (c.platform.uppercase()) { "TV" -> 0.08; "WEB" -> 0.03; "" -> 0.0; else -> -0.05 }
            c to (sim + bonus)
        }
        .filter { it.second >= MinConfidence }
        .maxByOrNull { it.second }?.first

    const val MinConfidence = 0.55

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
                http.newCall(request("$Base/v0/search/subjects?limit=10").post(body).build()).execute().use { r ->
                    if (!r.isSuccessful) null else BangumiParser.bestMatch(key, BangumiParser.parseSearchAll(r.body?.string().orEmpty()))
                }
            }.getOrNull()
            _meta.update { it + (key to subject) }
            synchronized(pending) { pending.remove(key) }
        }
    }

    /** d9：每日放送里点开的番剧已经有确切的条目，直接记下，不再按片名去搜（避免配错）。 */
    fun seed(name: String, subject: BangumiSubject) {
        val key = name.trim()
        if (key.isNotEmpty()) _meta.update { it + (key to subject) }
    }

    companion object {
        private const val Base = "https://api.bgm.tv"
        const val UserAgent = "yuansora/diemu-android (https://github.com/yuansora/diemu-android)"
    }
}
