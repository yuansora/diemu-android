// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 第 3 波 / 第 4 波：桌面小部件的「最近继续观看」数据源。
 * 第 4 波（用户实测小部件一片空）：不再只信一条被插件写入的旁路记录，而是每次直接从三份真实观看记录里取
 * updatedAt 最新的一条：
 *  1. 插件影视：files/plugins/vod_history.json（VodHistoryEntry）
 *  2. 插件动漫：files/plugins/anime_history.json（AnimeHistoryEntry；封面从旁路封面缓存取）
 *  3. 短剧：SharedPreferences hongguo_library 的 snapshot JSON（LibraryCodec 解码）
 * 插件每 5 秒 / 退出时记进度顺手调 [record]（调用 [DiemuWidgetProvider.updateAll] 刷新小部件）；短剧写历史时由 LibraryStore 调 refresh。
 * 无痕模式不写任何记录。
 */
internal data class RecentContinue(
    val title: String,
    val episode: String,
    val updatedAt: Long,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val cover: String = "",
)

internal object RecentContinueStore {
    private const val PREFS = "diemu_recent_continue"
    private const val KEY_TITLE = "title"
    private const val KEY_EPISODE = "episode"
    private const val KEY_AT = "updated_at"
    private const val KEY_POSITION = "position_ms"
    private const val KEY_DURATION = "duration_ms"
    private const val KEY_COVER = "cover_url"
    private const val KEY_COVERS = "covers_json"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 纯函数：从候选里挑 updatedAt 最新的一条（时间相同取靠前的）。 */
    fun pickLatest(candidates: List<RecentContinue>): RecentContinue? =
        candidates.filter { it.title.isNotBlank() }.maxByOrNull { it.updatedAt }

    /** 纯函数：集名归一成「第 X 集」（从「第01集 / 01话 / EP03」里取数字；没有数字用下标；都没有保留原名）。 */
    fun episodeLabel(raw: String, index: Int? = null): String {
        val clean = raw.trim()
        val digits = Regex("(\\d+)").find(clean)?.groupValues?.get(1)?.toIntOrNull()
        return when {
            digits != null && digits > 0 -> "第 $digits 集"
            index != null && index >= 0 -> "第 ${index + 1} 集"
            clean.isNotEmpty() -> clean
            else -> ""
        }
    }

    /** 纯函数：播放位置时钟（mm:ss，超过 1 小时 h:mm:ss）。 */
    fun clock(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600; val m = total % 3600 / 60; val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** 纯函数：小部件副标题 ——「第 X 集 · mm:ss」。 */
    fun subtitleLine(recent: RecentContinue): String {
        val ep = episodeLabel(recent.episode)
        val clock = clock(recent.positionMs)
        return listOf(ep, clock).filter { it.isNotBlank() }.joinToString(" · ")
    }

    /** 纯函数：进度千分比（0..1000；时长未知返回 null）。 */
    fun progressPermille(positionMs: Long, durationMs: Long): Int? =
        if (durationMs <= 0L) null else ((positionMs.toDouble() / durationMs) * 1000).toInt().coerceIn(0, 1000)

    fun record(context: Context, title: String, episode: String, positionMs: Long = 0L, durationMs: Long = 0L, cover: String = "") {
        if (DiemuPrefs.incognito) return
        val clean = title.trim()
        if (clean.isEmpty()) return
        runCatching {
            val p = prefs(context)
            val editor = p.edit()
                .putString(KEY_TITLE, clean)
                .putString(KEY_EPISODE, episode.trim())
                .putLong(KEY_AT, System.currentTimeMillis())
                .putLong(KEY_POSITION, positionMs.coerceAtLeast(0))
                .putLong(KEY_DURATION, durationMs.coerceAtLeast(0))
            if (cover.isNotBlank()) editor.putString(KEY_COVER, cover.trim())
            // 按片名记一份封面缓存（动漫历史里没有封面字段，小部件靠它出海报）。
            if (cover.isNotBlank()) {
                val covers = runCatching { JSONObject(p.getString(KEY_COVERS, "{}")) }.getOrNull() ?: JSONObject()
                covers.put(clean, cover.trim())
                editor.putString(KEY_COVERS, covers.toString())
            }
            editor.apply()
        }
        DiemuWidgetProvider.updateAll(context)
    }

    private fun coverFor(context: Context, title: String): String {
        val raw = runCatching { prefs(context).getString(KEY_COVERS, null) }.getOrNull() ?: return ""
        return runCatching { JSONObject(raw).optString(title.trim()) }.getOrDefault("").trim()
    }

    fun read(context: Context): RecentContinue? {
        val app = context.applicationContext
        val out = ArrayList<RecentContinue>()
        // 1) 插件影视历史（最新一条）
        runCatching {
            val f = File(File(app.filesDir, "plugins"), "vod_history.json")
            if (f.exists()) {
                val arr = JSONArray(f.readText())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val title = o.optString("title").trim()
                    if (title.isEmpty()) continue
                    out += RecentContinue(title, o.optString("episodeName"), o.optLong("updatedAt"),
                        o.optLong("position"), o.optLong("duration"), o.optString("pic"))
                }
            }
        }
        // 2) 插件动漫历史（最新一条；封面取旁路封面缓存）
        runCatching {
            val f = File(File(app.filesDir, "plugins"), "anime_history.json")
            if (f.exists()) {
                val arr = JSONArray(f.readText())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val title = o.optString("title").trim()
                    if (title.isEmpty()) continue
                    out += RecentContinue(title, o.optString("episodeName"), o.optLong("updatedAt"),
                        o.optLong("position"), o.optLong("duration"), coverFor(app, title))
                }
            }
        }
        // 3) 短剧历史（hongguo_library 快照；游客 + 已登录账号各自的 key 都看）
        runCatching {
            val p = app.getSharedPreferences(LibraryStore.PREFERENCES, Context.MODE_PRIVATE)
            p.all.forEach { (key, value) ->
                if (value !is String) return@forEach
                if (key != LibraryStore.SNAPSHOT_KEY && !key.startsWith("account_history_")) return@forEach
                val snapshot = LibraryCodec.decode(value)
                snapshot.history.forEach { e ->
                    val title = e.card.title.trim()
                    if (title.isEmpty()) return@forEach
                    out += RecentContinue(title, episodeLabel("", e.episodeIndex), e.updatedAt,
                        e.positionMs, 0L, e.card.cover)
                }
            }
        }
        // 4) 旧旁路记录兜底（三条真实历史都没有时才用）
        if (out.isEmpty()) runCatching {
            val p = prefs(app)
            val title = p.getString(KEY_TITLE, null).orEmpty().trim()
            if (title.isNotEmpty()) out += RecentContinue(title, p.getString(KEY_EPISODE, null).orEmpty(),
                p.getLong(KEY_AT, 0L), p.getLong(KEY_POSITION, 0L), p.getLong(KEY_DURATION, 0L),
                p.getString(KEY_COVER, null).orEmpty())
        }
        return pickLatest(out)
    }

    fun clear(context: Context) {
        runCatching { prefs(context).edit().clear().apply() }
        DiemuWidgetProvider.updateAll(context)
    }
}
