package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** sync10：首开一镜到底的登记逻辑、重组计数器。 */
class Sync10Test {
    @Test fun firstTapOnACardWaitsOneFrameForSharedBounds_repeatTapDoesNot() {
        SharedContainerOrigin.armedKey = null
        val key = dramaSharedKey("42")
        assertTrue("第一次点这张卡：先挂上共享边界再导航", SharedContainerOrigin.needsArmFrame(key))
        SharedContainerOrigin.arm(key)
        assertFalse("已挂着（第二次点同一张）：直接导航", SharedContainerOrigin.needsArmFrame(key))
        assertTrue("换一张卡又要先挂", SharedContainerOrigin.needsArmFrame(dramaSharedKey("43")))
        SharedContainerOrigin.armedKey = null
    }

    @Test fun recompositionCounterDrainsAndResets() {
        PerfLog.drain()
        repeat(3) { PerfLog.count("UpdatePage") }
        PerfLog.count("UpdateHeroCard")
        assertEquals(mapOf("UpdatePage" to 3, "UpdateHeroCard" to 1), PerfLog.drain())
        assertTrue(PerfLog.drain().isEmpty())
    }
}
