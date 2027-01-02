// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import android.content.Context
import android.content.SharedPreferences

/**
 * beta 11：记忆上次真正播通的源（作品规范键 -> 源 id，影视带 `v:`、动漫规则带 `a:` 前缀）。
 * 只在播放器真正解析到可播放地址（播通）时写入；下次搜索 / 详情展示资源卡时把该源排在前面，
 * 不影响其它源的并发搜索与兜底。只存本机 SharedPreferences，按 [SearchMatch.workKey] 归一化作品名。
 */
internal object PreferredSources {
    private const val FILE = "preferred_sources"
    private const val MAX_ENTRIES = 400
    @Volatile private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    }

    internal fun workKey(title: String): String = SearchMatch.workKey(title)

    fun remember(workTitle: String, sourceId: String) {
        if (com.hongguo.android.DiemuPrefs.incognito) return
        val key = workKey(workTitle)
        if (key.isEmpty() || sourceId.isBlank()) return
        val p = prefs ?: return
        if (p.getString(key, null) == sourceId) return
        p.edit().putString(key, sourceId).apply()
        if (p.all.size > MAX_ENTRIES) trim(p)
    }

    fun preferred(workTitle: String): String? {
        val key = workKey(workTitle)
        if (key.isEmpty()) return null
        return prefs?.getString(key, null)
    }

    /** 稳定排序：指定源排最前，其余保持原顺序。纯函数，便于单测。 */
    fun <T> order(workTitle: String, items: List<T>, preferredId: String?, sourceId: (T) -> String): List<T> {
        if (preferredId.isNullOrEmpty()) return items
        val hit = items.filter { sourceId(it) == preferredId }
        if (hit.isEmpty()) return items
        return hit + items.filter { sourceId(it) != preferredId }
    }

    fun <T> order(workTitle: String, items: List<T>, sourceId: (T) -> String): List<T> =
        order(workTitle, items, preferred(workTitle), sourceId)

    private fun trim(p: SharedPreferences) {
        val keys = p.all.keys.toList()
        if (keys.size > MAX_ENTRIES) {
            p.edit().apply { keys.take(keys.size - MAX_ENTRIES * 4 / 5).forEach { remove(it) } }.apply()
        }
    }
}
