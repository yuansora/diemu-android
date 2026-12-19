package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingTest {
    private class MemoryStore(override var acceptedStatement: Int = 0, override var seenGuide: Int = 0) : OnboardingStore

    @Test
    fun firstLaunchShowsStatementThenGuideThenNothing() {
        val store = MemoryStore()
        val flow = OnboardingFlow(store)
        assertEquals(OnboardingStep.STATEMENT, flow.step)
        flow.agree()
        assertEquals(OnboardingStep.GUIDE, flow.step)
        flow.guideDone()
        assertEquals(OnboardingStep.DONE, flow.step)
        assertFalse(flow.active)
        // 再次启动：从同一份持久化数据读，什么都不弹。
        assertEquals(OnboardingStep.DONE, OnboardingFlow(store).step)
    }

    @Test
    fun upgradeFromVersionWithoutFlagsShowsStatementOnce() {
        // sync7 及更早没有这两个键：等同 0。
        val store = MemoryStore()
        assertEquals(OnboardingStep.STATEMENT, OnboardingFlow(store).step)
        OnboardingFlow(store).agree()
        assertEquals(OnboardingStep.GUIDE, OnboardingFlow(store).step)
    }

    @Test
    fun disagreeLeavesStatementPendingForNextLaunch() {
        val store = MemoryStore()
        OnboardingFlow(store) // 用户点「不同意」退出：不写任何标志
        assertEquals(OnboardingStep.STATEMENT, OnboardingFlow(store).step)
    }

    @Test
    fun skippedOrInterruptedGuide() {
        val store = MemoryStore(acceptedStatement = STATEMENT_REVISION)
        // 同意后在引导里杀进程：下次只弹引导，不再弹声明。
        assertEquals(OnboardingStep.GUIDE, OnboardingFlow(store).step)
        OnboardingFlow(store).guideDone() // 跳过同样记为已看
        assertEquals(OnboardingStep.DONE, OnboardingFlow(store).step)
    }

    @Test
    fun raisedStatementRevisionShowsAgainButNotGuide() {
        assertEquals(OnboardingStep.STATEMENT, onboardingStep(STATEMENT_REVISION - 1, GUIDE_REVISION))
        assertEquals(OnboardingStep.GUIDE, onboardingStep(STATEMENT_REVISION, GUIDE_REVISION - 1))
        assertEquals(OnboardingStep.DONE, onboardingStep(STATEMENT_REVISION + 1, GUIDE_REVISION + 1))
    }

    @Test
    fun guideCopyIsShortAndConcrete() {
        assertEquals(4, GuidePagesCopy.size)
        GuidePagesCopy.forEach {
            assertTrue(it.title, it.title.length <= 10)
            assertTrue(it.description, it.description.length <= 40)
        }
    }

    @Test
    fun statementStatesTheRequiredFacts() {
        listOf("第三方开源", "GPL-3.0", "OOIUa/hongguo-android", "非官方", "版权归原平台", "只保存在本机", "网络权限").forEach {
            assertTrue(it, StatementCopy.BODY.contains(it))
        }
        assertEquals("同意并继续", StatementCopy.CONFIRM)
        assertEquals("不同意", StatementCopy.EXIT)
    }
}
