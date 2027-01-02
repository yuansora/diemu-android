// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import com.hongguo.android.plugin.BangumiRecommend
import com.hongguo.android.plugin.RecHomeUi
import com.hongguo.android.plugin.TmdbProvider

/** 第 3 波：搜索页「热搜」标签——优先用推荐页已加载的 Bangumi / TMDB 热门词条，没加载时用本地兜底热词。 */
internal object HotSearch {
    val Fallback: List<String> = listOf("进击的巨人", "葬送的芙莉莲", "间谍过家家", "咒术回战", "海贼王", "孤独摇滚")

    fun fromHomes(homes: Map<String, RecHomeUi>, limit: Int = 8): List<String> {
        val rows = homes[BangumiRecommend.id]?.rows.orEmpty().flatMap { it.items } +
            homes[TmdbProvider.id]?.rows.orEmpty().flatMap { it.items }
        val titles = rows.map { it.title.trim() }.filter { it.isNotEmpty() }.distinct().take(limit.coerceAtLeast(1))
        return titles.ifEmpty { Fallback.take(limit.coerceAtLeast(1)) }
    }
}
