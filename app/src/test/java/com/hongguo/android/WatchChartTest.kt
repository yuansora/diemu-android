// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchChartTest {
    private val today = LocalDate.of(2027, 1, 3)

    @Test fun emptyHistoryHasNoTrendInAnyRange() {
        for (range in 0..2) {
            assertTrue("range=$range", watchChartPoints(WatchStatsSnapshot(), today, range).isEmpty())
        }
    }

    @Test fun aWindowWithoutViewingTimeHasNoTrendEvenWhenOtherWindowsDo() {
        val stats = WatchStatsSnapshot(mapOf(today.minusDays(4) to 15_000L))
        assertTrue(watchChartPoints(stats, today, 1).isEmpty())
        assertEquals(7, watchChartPoints(stats, today, 0).size)
        assertEquals(listOf("26/12" to 15_000L, "27/1" to 0L), watchChartPoints(stats, today, 2))
    }

    @Test fun briefViewingKeepsBothTheSampleAndTheSurroundingDays() {
        val stats = WatchStatsSnapshot(mapOf(today.minusDays(1) to 950L))
        assertEquals(listOf("1/1" to 0L, "1/2" to 950L, "1/3" to 0L), watchChartPoints(stats, today, 1))
    }

    @Test fun monthStartsWithOnePointAndTotalsDoNotMixYears() {
        val first = today.withDayOfMonth(1)
        val stats = WatchStatsSnapshot(mapOf(first.minusDays(2) to 1_000L, first.minusDays(1) to 2_000L, first to 450L))
        assertEquals(listOf("1/1" to 450L), watchChartPoints(stats, first, 1))
        assertEquals(listOf("26/12" to 3_000L, "27/1" to 450L), watchChartPoints(stats, first, 2))
    }

    @Test fun allTimeIncludesTheOldestPartialMonthOfThe730DayWindow() {
        val stats = WatchStatsSnapshot(mapOf(today.minusDays(729) to 7_500L))
        val points = watchChartPoints(stats, today, 2)
        assertEquals(25, points.size)
        assertEquals("25/1" to 7_500L, points.first())
        assertEquals("27/1" to 0L, points.last())
        assertEquals(stats.totalMillis, points.sumOf { it.second })
    }

    @Test fun ticksStayDistinctAndCoverThePeakWithoutRoundingShortSessionsToZero() {
        for ((peak, unit) in listOf(
            1L to 1L, 950L to 1L, 4_000L to 1_000L, 59_999L to 1_000L,
            60_000L to 1_000L, 240_000L to 60_000L, 14_400_000L to 3_600_000L,
            31L * WatchStatsCodec.MAX_DAY_MILLIS to 3_600_000L,
        )) {
            val scale = watchChartScale(peak)
            assertEquals(unit, scale.unitMillis)
            assertEquals(5, scale.ticks.distinct().size)
            assertEquals(0L, scale.ticks.last())
            assertTrue(scale.maxMillis >= peak)
            assertTrue(scale.maxMillis - peak < 4 * unit)
            assertEquals(scale.ticks.first() * unit, scale.maxMillis)
        }
    }
}
