package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingTest {
    private class MemoryStore(override var seenGuide: Int = 0) : OnboardingStore

    @Test
    fun firstLaunchGoesStraightToGuideThenNothing() {
        // rebrand1：首启不再有用户声明弹窗，直接新手引导。
        val store = MemoryStore()
        val flow = OnboardingFlow(store)
        assertEquals(OnboardingStep.GUIDE, flow.step)
        assertTrue(flow.active)
        flow.guideDone()
        assertEquals(OnboardingStep.DONE, flow.step)
        assertFalse(flow.active)
        // 再次启动：从同一份持久化数据读，什么都不弹。
        assertEquals(OnboardingStep.DONE, OnboardingFlow(store).step)
    }

    @Test
    fun interruptedGuideShowsAgainSkippedDoesNot() {
        val store = MemoryStore()
        OnboardingFlow(store) // 在引导里杀进程：不写标志，下次还弹
        assertEquals(OnboardingStep.GUIDE, OnboardingFlow(store).step)
        OnboardingFlow(store).guideDone() // 跳过同样记为已看
        assertEquals(OnboardingStep.DONE, OnboardingFlow(store).step)
    }

    @Test
    fun raisedGuideRevisionShowsAgain() {
        assertEquals(OnboardingStep.GUIDE, onboardingStep(GUIDE_REVISION - 1))
        assertEquals(OnboardingStep.DONE, onboardingStep(GUIDE_REVISION))
        assertEquals(OnboardingStep.DONE, onboardingStep(GUIDE_REVISION + 1))
    }

    @Test
    fun noStatementStepRemains() {
        assertEquals(listOf("GUIDE", "DONE"), OnboardingStep.values().map { it.name })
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
        assertTrue(StatementCopy.BODY.contains("与红果短剧平台及其运营方无关"))
        assertTrue(StatementCopy.BODY.contains("GitHub"))
        assertTrue(StatementCopy.BODY.startsWith(BuildConfig.APP_DISPLAY_NAME))
        assertEquals("用户声明", StatementCopy.FULL_TITLE)
        assertEquals("我知道了", StatementCopy.FULL_CLOSE)
    }
}
