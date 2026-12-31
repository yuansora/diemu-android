package com.hongguo.android

import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewYearEggLogicTest {
    private val ny = LocalDate.of(2027, 1, 1)

    @Test fun holidayOnlyOnJanFirst() {
        assertTrue(NewYearEggLogic.isHoliday(ny))
        assertFalse(NewYearEggLogic.isHoliday(LocalDate.of(2026, 12, 31)))
        assertFalse(NewYearEggLogic.isHoliday(LocalDate.of(2027, 1, 2)))
    }

    @Test fun splashOncePerDay() {
        assertTrue(NewYearEggLogic.shouldPlaySplash(ny, Long.MIN_VALUE, reduceMotion = false))
        assertFalse(NewYearEggLogic.shouldPlaySplash(ny, ny.toEpochDay(), reduceMotion = false))
        // 去年元旦播过不影响今年
        assertTrue(NewYearEggLogic.shouldPlaySplash(ny, LocalDate.of(2026, 1, 1).toEpochDay(), reduceMotion = false))
    }

    @Test fun splashSkippedWhenReduceMotionOrNotHoliday() {
        assertFalse(NewYearEggLogic.shouldPlaySplash(ny, Long.MIN_VALUE, reduceMotion = true))
        assertFalse(NewYearEggLogic.shouldPlaySplash(LocalDate.of(2027, 1, 2), Long.MIN_VALUE, reduceMotion = false))
    }

    @Test fun countdownWindow() {
        assertNull(NewYearEggLogic.countdownSeconds(LocalDateTime.of(2026, 12, 31, 23, 59, 49)))
        assertEquals(10, NewYearEggLogic.countdownSeconds(LocalDateTime.of(2026, 12, 31, 23, 59, 50)))
        assertEquals(1, NewYearEggLogic.countdownSeconds(LocalDateTime.of(2026, 12, 31, 23, 59, 59)))
        assertNull(NewYearEggLogic.countdownSeconds(LocalDateTime.of(2027, 1, 1, 0, 0, 0)))
        assertNull(NewYearEggLogic.countdownSeconds(LocalDateTime.of(2026, 12, 30, 23, 59, 55)))
    }

    @Test fun midnightCrossing() {
        assertTrue(NewYearEggLogic.crossedMidnight(LocalDateTime.of(2026, 12, 31, 23, 59, 59, 900_000_000), LocalDateTime.of(2027, 1, 1, 0, 0, 0, 100_000_000)))
        assertFalse(NewYearEggLogic.crossedMidnight(LocalDateTime.of(2027, 1, 1, 0, 0, 1), LocalDateTime.of(2027, 1, 1, 0, 0, 2)))
        assertFalse(NewYearEggLogic.crossedMidnight(LocalDateTime.of(2027, 1, 1, 23, 59, 59), LocalDateTime.of(2027, 1, 2, 0, 0, 0)))
    }

    @Test fun yearsPair() {
        assertEquals(2026 to 2027, NewYearEggLogic.years(ny))
    }

    @Test fun particleFieldDeterministicAndInRange() {
        val a = NewYearParticleField.make(42, 1)
        assertEquals(a, NewYearParticleField.make(42, 1))
        assertTrue(a.all { it.x in 0f..1f && it.delay in 0f..0.35f && it.alpha <= 0.9f })
    }
}
