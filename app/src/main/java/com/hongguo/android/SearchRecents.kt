package com.hongguo.android

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * d15（用户截图 1000026000：搜索页「不要有下面那些东西 而是展示上次搜索的视频的封面图」）：从搜索结果点开过的视频，
 * 按主页源分开记，搜索页空白时显示这个源的封面。
 * 短剧：id = 剧 id，extra = 首集 vid；动漫：id = 规则里的 src，extra = 规则名；影视：id = vodId，extra = 接口 id。
 */
internal data class SearchRecent(
    val source: String,
    val title: String,
    val cover: String,
    val id: String,
    val extra: String = "",
    val count: Int = 0,
    val summary: String = "",
) {
    val key: String get() = "$source|$id"

    fun toJson(): JSONObject = JSONObject().put("s", source).put("t", title).put("c", cover).put("i", id)
        .put("e", extra).put("n", count).put("m", summary)

    companion object {
        fun fromJson(o: JSONObject) = SearchRecent(o.optString("s"), o.optString("t"), o.optString("c"), o.optString("i"),
            o.optString("e"), o.optInt("n"), o.optString("m"))

        fun encode(list: List<SearchRecent>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()
        fun decode(text: String?): List<SearchRecent> = if (text.isNullOrBlank()) emptyList() else runCatching {
            val a = JSONArray(text)
            (0 until a.length()).map { fromJson(a.getJSONObject(it)) }.filter { it.source.isNotBlank() && it.id.isNotBlank() }
        }.getOrDefault(emptyList())

        /** 新的放最前、同一部去重、每个源最多 [PerSource] 部。 */
        fun record(list: List<SearchRecent>, item: SearchRecent): List<SearchRecent> {
            val next = listOf(item) + list.filterNot { it.key == item.key }
            val counts = HashMap<String, Int>()
            return next.filter { counts.merge(it.source, 1, Int::plus)!! <= PerSource }
        }

        const val PerSource = 18
    }
}

internal object SearchRecents {
    private var prefs: SharedPreferences? = null
    private const val KEY = "diemu_search_recents"

    var items by mutableStateOf<List<SearchRecent>>(emptyList()); private set

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(ThemePreferences.FILE, Context.MODE_PRIVATE)
        prefs = p
        items = SearchRecent.decode(p.getString(KEY, null))
    }

    fun record(item: SearchRecent) {
        // 第 3 波：无痕模式下暂停写入本机搜索记录。
        if (DiemuPrefs.incognito) return
        items = SearchRecent.record(items, item)
        prefs?.edit()?.putString(KEY, SearchRecent.encode(items))?.apply()
    }

    fun clear(source: String) {
        items = items.filterNot { it.source == source }
        prefs?.edit()?.putString(KEY, SearchRecent.encode(items))?.apply()
    }
}
