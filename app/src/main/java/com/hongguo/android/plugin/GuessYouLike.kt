// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

/**
 * 「猜你喜欢」推荐行的纯逻辑：
 *  - 只看本地观看历史 & 收藏（短剧 / 影视 / 动漫），完全没有记录时 [seeds] 为空 → 整块不显示；
 *  - 候选来自 TMDB /recommendations（由 RecommendRepository 拉取），这里做归一化去重、过滤掉已经看过的作品；
 *  - 页面编辑里可移除（PageSlot 正常参与 PageConfig）。
 */
internal object GuessYouLike {
    private val noise = Regex("[\\s\\p{Punct}·・：:！!？?，,。、～~—–\\-_'\"“”‘’（）()【】\\[\\]]+")
    private val seasonSuffix = Regex("(第[一二三四五六七八九十0-9]+季|season\\s*\\d+|s\\d+)$", RegexOption.IGNORE_CASE)

    fun normalize(title: String): String =
        title.trim().lowercase().replace(noise, "").replace(seasonSuffix, "")

    /** 从本地收藏 / 观看历史里提取种子片名（去重、去空、最多 [limit] 条）；没有记录返回空列表。 */
    fun seeds(favoriteTitles: Collection<String>, historyTitles: Collection<String>, limit: Int = 6): List<String> {
        val out = LinkedHashMap<String, String>()
        (favoriteTitles + historyTitles).forEach { raw ->
            val title = raw.trim()
            val key = normalize(title)
            if (key.isNotEmpty() && key !in out) out[key] = title
        }
        return out.values.take(limit.coerceAtLeast(0))
    }

    /** 自己已经看过 / 收藏的片名算在排除集里。 */
    fun watchedKeys(vararg titles: Collection<String>): Set<String> =
        titles.asSequence().flatten().map(::normalize).filter { it.isNotEmpty() }.toSet()

    /**
     * 合并多路候选：按 provider:id 与归一化片名去重，剔除已看过 / 收藏的片名，过滤无封面条目，最多 [limit] 条。
     * 保留输入顺序（越靠前越优先）。
     */
    fun rankAndFilter(candidates: List<RecItem>, excludeTitles: Set<String>, limit: Int = 12): List<RecItem> {
        val seenIds = HashSet<String>()
        val seenTitles = HashSet<String>()
        val out = ArrayList<RecItem>()
        for (item in candidates) {
            if (item.title.isBlank()) continue
            val idKey = "${item.providerId}:${item.id}"
            val titleKey = normalize(item.title)
            if (titleKey.isEmpty() || titleKey in excludeTitles) continue
            if (!seenIds.add(idKey) || !seenTitles.add(titleKey)) continue
            out += item
            if (out.size >= limit) break
        }
        return out
    }

    /** 是否该展示「猜你喜欢」：没有任何本地记录，或候选为空，一律不显示。 */
    fun shouldShow(seeds: List<String>, items: List<RecItem>): Boolean = seeds.isNotEmpty() && items.isNotEmpty()
}
