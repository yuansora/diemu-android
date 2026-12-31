package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** d21：预检失败的线路不再直接判死，别的线路都没胜出时拿它试播。 */
class D21RoadRaceTest {
    private fun race() = RoadRace(listOf(0 to 0, 1 to 0, 2 to 0))

    @Test fun unverifiedPromotedWhenNothingElseWins() {
        val r = race()
        r.softFail(0, "u0"); r.fail(1)
        assertNull("还有线路在解析时不提前放", r.promoteUnverified())
        r.softFail(2, "u2")
        assertFalse(r.exhausted)
        assertEquals(0 to "u0", r.promoteUnverified())
        assertEquals(0, r.winner)
    }

    @Test fun playbackErrorMovesToNextUnverified() {
        val r = race()
        r.softFail(0, "u0"); r.softFail(1, "u1"); r.fail(2)
        r.promoteUnverified()
        assertTrue(r.dropWinner())
        assertEquals(1 to "u1", r.promoteUnverified())
        assertFalse(r.dropWinner())
        assertTrue(r.exhausted)
    }

    @Test fun realWinnerBeatsUnverified() {
        val r = race()
        r.softFail(0, "u0")
        assertTrue(r.win(1))
        assertNull(r.promoteUnverified())
    }

    @Test fun webSniffGetsMoreTimeThanDirectProbe() {
        assertTrue(roadWebSniffTimeoutMs(3) > roadSniffTimeoutMs(3))
        assertEquals(20_000L, roadWebSniffTimeoutMs(1))
    }
}
