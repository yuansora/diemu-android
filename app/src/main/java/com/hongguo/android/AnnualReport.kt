// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 第 3 波：年度观影报告（纯本机统计：观看时长 / 部数 / 集数 / 最常看类型 / 月度分布）。 */

internal enum class ReportKind(val label: String) { DRAMA("短剧"), VOD("影视"), ANIME("动漫") }

internal data class ReportEntry(
    val kind: ReportKind,
    val title: String,
    val episodeName: String,
    val episodeIndex: Int,
    val updatedAt: Long,
)

internal data class AnnualReportData(
    val year: Int,
    val totalMillis: Long,
    val worksCount: Int,
    val episodesCount: Int,
    val topKind: ReportKind?,
    val monthlyMillis: List<Long>,
    val topWorks: List<Pair<String, Int>>,
) {
    val hasData: Boolean get() = totalMillis > 0L || worksCount > 0
}

internal object AnnualReportBuilder {
    fun build(year: Int, stats: WatchStatsSnapshot, entries: List<ReportEntry>, zone: ZoneId = ZoneId.systemDefault()): AnnualReportData {
        val monthly = LongArray(12)
        stats.dayMillis.forEach { (day, millis) -> if (day.year == year) monthly[day.monthValue - 1] += millis }
        val total = monthly.sum()
        val inYear = entries.filter {
            runCatching { Instant.ofEpochMilli(it.updatedAt).atZone(zone).year == year }.getOrDefault(false)
        }.filter { it.title.isNotBlank() }
        val works = inYear.groupBy { it.kind to it.title.trim() }
        val episodes = works.values.sumOf { list ->
            list.maxOf { it.episodeIndex + 1 }.coerceAtLeast(1)
        }
        val topKind = works.entries.groupingBy { it.key.first }.eachCount()
            .maxWithOrNull(compareBy<Map.Entry<ReportKind, Int>> { it.value }.thenBy { -it.key.ordinal })?.key
        val topWorks = works.entries.sortedByDescending { it.value.size }.take(5).map { (key, list) -> key.second to list.size }
        return AnnualReportData(year, total, works.size, episodes, topKind, monthly.toList(), topWorks)
    }

    fun entries(
        dramaHistory: List<LibraryEntry>,
        vodHistory: List<com.hongguo.android.plugin.VodHistoryEntry>,
        animeHistory: List<com.hongguo.android.plugin.AnimeHistoryEntry>,
    ): List<ReportEntry> = buildList {
        dramaHistory.filter { it.card.title.isNotBlank() }.forEach {
            // LibraryEntry stores a one-based episode number. ReportEntry uses zero-based indices for all sources.
            val number = it.episodeIndex.coerceAtLeast(1)
            add(ReportEntry(ReportKind.DRAMA, it.card.title, "第 $number 集", number - 1, it.updatedAt))
        }
        vodHistory.forEach { add(ReportEntry(ReportKind.VOD, it.title, it.episodeName, it.episode, it.updatedAt)) }
        animeHistory.forEach { add(ReportEntry(ReportKind.ANIME, it.title, it.episodeName, it.episode, it.updatedAt)) }
    }

    fun monthLabel(index: Int): String = "${index + 1}月"
    fun currentYear(): Int = LocalDate.now().year
}
