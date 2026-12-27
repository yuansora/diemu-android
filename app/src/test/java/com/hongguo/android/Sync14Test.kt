package com.hongguo.android

import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.State
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs

/**
 * sync14：一镜到底预测性返回 1:1 跟手 + 转场结束时机。
 *
 * 和 Sync12Test 同一套纯 JVM 装置（Recomposer + 手动帧时钟），按 NavDisplay 的方式驱动 SeekableTransitionState：
 * 标准返回 `seekTo(progress, 上一页)`；打断进入 `seekTo(OpenEnter⁻¹(OpenEnter(f₀)·(1 − progress)), 本页)`
 * （coui-navigation3-ui NavDisplay.kt 632–650）。进度子动画用真实的 [containerSpring]（含 [GestureFollowSpec]）。
 */
class Sync14Test {
    private val frame = 16_666_667L
    private var gesture = false
    private val openEnter = CubicBezierEasing(0.3f, 0.1f, 0.3f, 1f)

    private class UnitApplier : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) {}
        override fun insertBottomUp(index: Int, instance: Unit) {}
        override fun remove(index: Int, count: Int) {}
        override fun move(from: Int, to: Int, count: Int) {}
        override fun onClear() {}
    }

    private class Harness(scope: CoroutineScope, lag: () -> FirstFrameLag) {
        val clock = BroadcastFrameClock()
        var now = 0L
        val state = SeekableTransitionState(false)
        var progress: State<Float>? = null
        var transition: Transition<Boolean>? = null
        val recomposer = Recomposer(scope.coroutineContext + clock)
        val recomposeJob: Job = scope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(UnitApplier(), recomposer).apply {
            setContent {
                val t = rememberTransition(state, label = "test")
                transition = t
                progress = t.animateFloat(transitionSpec = {
                    containerSpring(ProgressThreshold, if (targetState) lag() else null)
                }, label = "p") { if (it) 1f else 0f }
            }
        }

        suspend fun pump() { repeat(20) { yield() }; Snapshot.sendApplyNotifications(); repeat(20) { yield() } }
        suspend fun frame(d: Long) { now += d; clock.sendFrame(now); pump() }
        fun dispose() { composition.dispose(); recomposer.cancel(); recomposeJob.cancel() }
        val p get() = progress!!.value
    }

    @Before fun setUp() {
        gesture = false
        ContainerGesture.reset()
        ContainerGesture.inProgress = { gesture }
    }

    @After fun tearDown() {
        ContainerGesture.reset()
        ContainerGesture.inProgress = { false }
        ContainerGesture.rootTotalNanos = { 0L }
        ContainerGesture.gestureProgress = { 0f }
    }

    private fun <T> withHarness(lag: () -> FirstFrameLag = { FirstFrameLag() }, block: suspend CoroutineScope.(Harness) -> T): T = runBlocking {
      kotlinx.coroutines.withTimeout(60_000) {
        val h = Harness(this, lag)
        ContainerGesture.rootTotalNanos = { h.transition?.totalDurationNanos ?: 0L }
        h.frame(frame); h.frame(frame)
        try { block(h) } finally { h.dispose() }
      }
    }

    private suspend fun CoroutineScope.openFully(h: Harness) {
        val j = launch(h.clock) { h.state.animateTo(true) }
        h.pump()
        var n = 0
        while (j.isActive && n++ < 300) h.frame(frame)
        ContainerGesture.settle(1f) // SharedContainer 里转场落定的 LaunchedEffect
    }

    /** seekTo 换目标时要等一次组合（需要帧）；像 NavDisplay 一样在帧时钟上跑，并推帧直到完成。 */
    private suspend fun CoroutineScope.seek(h: Harness, f: Float, target: Boolean) {
        val j = launch(h.clock) { h.state.seekTo(f, target) }
        h.pump()
        var n = 0
        while (j.isActive && n++ < 20) h.frame(frame)
        check(!j.isActive) { "seekTo 未完成" }
    }

    private fun inverseOpenEnter(y: Float): Float {
        var lo = 0f; var hi = 1f
        repeat(40) { val m = (lo + hi) / 2; if (openEnter.transform(m) < y) lo = m else hi = m }
        return (lo + hi) / 2
    }

    /**
     * d8 重写（按 sync17-d4/d6 现行设计）：标准返回手势进行中容器保持整页（进度 1），只做跟手的预测性返回缩小
     * （backScale = 1 − 0.1 × 手势进度，照 CapyPlayer / 系统预测性返回），不朝卡片走。
     */
    @Test fun standardBack_holdsPageAndScalesWithFinger() = withHarness { h ->
        openFully(h)
        assertEquals(1f, h.p, 1e-3f)
        gesture = true
        var g = 0.01f
        ContainerGesture.gestureProgress = { g }
        seek(h, 0.01f, false)
        assertTrue("抓住瞬间不跳（${h.p}）", abs(h.p - 1f) < 0.02f)
        for (p in listOf(0.1f, 0.25f, 0.5f, 0.75f)) {
            g = p
            seek(h, p, false)
            assertEquals("拖 $p 时容器仍是整页", 1f, h.p, 1e-3f)
            assertEquals("拖 $p 时缩放跟手", 1f - ContainerGesture.BackScaleDepth * p, ContainerGesture.backScale(), 1e-3f)
        }
    }

    @Test fun sync13Behaviour_withoutFollow_wouldShrinkFasterThanFinger() {
        // 对照：不在手势模式（旧行为）时，seek 到 25% 已缩掉六成以上——这就是“不跟手”。
        withHarness { h ->
            openFully(h)
            seek(h, 0.25f, false)
            assertTrue("旧映射拖 25% 已缩到 ${h.p}", h.p < 0.4f)
        }
    }

    /** d8 重写：松手提交后从整页（锚点 v₀ = 1）随提交弹簧的 fraction 单调、无跳变地收向卡片；缩放保持松手时的值。 */
    @Test fun releaseAfterGesture_continuesSmoothlyToCardAndToPageOnCancel() = withHarness { h ->
        openFully(h)
        gesture = true
        ContainerGesture.gestureProgress = { 0.4f }
        seek(h, 0.01f, false)
        seek(h, 0.4f, false)
        val atRelease = h.p
        assertEquals(1f, atRelease, 1e-3f)
        val heldScale = ContainerGesture.backScale()
        gesture = false // 松手：分发器回到 Idle，但锚点保持到转场落定
        var last = atRelease
        var f = 0.45f
        while (f <= 1.0001f) {
            seek(h, f.coerceAtMost(1f), false)
            assertTrue("提交收尾应单调朝卡片：$last -> ${h.p}", h.p <= last + 1e-4f)
            assertTrue("收尾不跳：$last -> ${h.p}", last - h.p < 0.12f)
            assertEquals("提交时保持松手时的缩放", heldScale, ContainerGesture.backScale(), 1e-3f)
            last = h.p
            f += 0.05f
        }
        assertEquals(0f, h.p, 1e-3f)
    }

    @Test fun cancelAfterGesture_returnsToPage() = withHarness { h ->
        openFully(h)
        gesture = true
        seek(h, 0.01f, false)
        seek(h, 0.3f, false)
        gesture = false
        var last = h.p
        for (f in listOf(0.2f, 0.1f, 0.03f, 0f)) {
            seek(h, f, false)
            assertTrue("取消应单调回到页面：$last -> ${h.p}", h.p >= last - 1e-4f)
            last = h.p
        }
        assertEquals(1f, h.p, 0.02f)
    }

    @Test fun interruptingEntry_grabsAtCurrentVisualAndFollowsLinearly() = withHarness { h ->
        val j = launch(h.clock) { h.state.animateTo(true) }
        h.pump()
        repeat(9) { h.frame(frame) } // 打开约 150ms，还没到位
        val before = h.p
        assertTrue("还在打开途中（$before）", before in 0.2f..0.95f)
        j.cancel(); h.pump() // NavDisplay 切到手势分支，原 animateTo 的 LaunchedEffect 离开组合
        gesture = true
        val fi = h.state.fraction
        fun frac(p: Float) = inverseOpenEnter(openEnter.transform(fi) * (1f - p))
        seek(h, frac(0f), true)
        assertTrue("抓住瞬间不跳：$before -> ${h.p}", abs(h.p - before) < 0.01f)
        for (p in listOf(0.1f, 0.25f, 0.5f, 0.75f)) {
            seek(h, frac(p), true)
            assertEquals("打断进入拖 $p：应为抓住值 × (1 − p)", before * (1f - p), h.p, 0.05f)
        }
    }

    @Test fun boundsFollowSameVisualProgressDuringGesture() {
        val conv = TwoWayConverter<androidx.compose.ui.geometry.Rect, AnimationVector4D>(
            { AnimationVector4D(it.left, it.top, it.right, it.bottom) },
            { androidx.compose.ui.geometry.Rect(it.v1, it.v2, it.v3, it.v4) },
        )
        val spec = containerSpring(androidx.compose.ui.geometry.Rect(.5f, .5f, .5f, .5f), null, bounds = true).vectorize(conv)
        val page = AnimationVector4D(0f, 0f, 1000f, 2000f)
        val card = AnimationVector4D(40f, 600f, 500f, 1300f)
        ContainerGesture.rootTotalNanos = { 1_000_000_000L }
        ContainerGesture.anchorForTest(interrupt = false, f0 = 0f, v0 = 1f)
        // 标准返回：页面 → 卡片，fraction 0.25 → 可见进度 0.75 → 边界离页面走了 25%
        val r = spec.getValueFromNanos(250_000_000L, page, card, AnimationVector4D(0f, 0f, 0f, 0f))
        assertEquals(page.v2 + (card.v2 - page.v2) * 0.25f, r.v2, 0.5f)
        assertEquals(page.v3 + (card.v3 - page.v3) * 0.25f, r.v3, 0.5f)
    }

    @Test fun reserveFollowsMeasuredLag() {
        assertEquals("第一次打开没有实测值：仍预留 300ms", SharedContainerMotion.MaxCompensationNanos, SharedContainerMotion.reserveFor(null))
        assertEquals(0L, SharedContainerMotion.reserveFor(0L))
        assertEquals(100_000_000L, SharedContainerMotion.reserveFor(100_000_000L))
        val lag = FirstFrameLag(reserveNanos = 50_000_000L)
        assertEquals("补偿不超过本次预留", 50_000_000L, lag.delayFor(200_000_000L))
        assertEquals("实测值照记（给下一次用）", 200_000_000L - SharedContainerMotion.FrameNanos, lag.measuredNanos)
    }

    /** 帧序号：进度第一次到位（≥ 0.999 / ≤ 0.001）与转场结束。 */
    private suspend fun CoroutineScope.endVsVisual(h: Harness, open: Boolean, firstDelta: Long): Pair<Int, Int> {
        val j = launch(h.clock) { h.state.animateTo(open) }
        h.pump()
        var n = 0; var visual = -1
        while (j.isActive && n < 300) {
            h.frame(if (n == 1) firstDelta else frame); n++
            val done = if (open) h.p >= 1f - ProgressThreshold else h.p <= ProgressThreshold
            if (done && visual < 0) visual = n
        }
        return visual to n
    }

    @Test fun openEndsWhenVisuallySettled_whenLagMatchesLastMeasurement() {
        // 第二次打开：上一次实测补偿 100ms → 这次预留 100ms；首帧同样慢 100ms + 1 帧。
        val measured = 100_000_000L
        val lagged = measured + SharedContainerMotion.FrameNanos
        val (visual, end) = withHarness(lag = { FirstFrameLag(SharedContainerMotion.reserveFor(measured)) }) { h -> endVsVisual(h, true, lagged) }
        assertTrue("视觉到位帧 $visual", visual > 0)
        assertTrue("转场结束（第 $end 帧）应 ≤ 视觉到位（第 $visual 帧）+ 1 帧", end <= visual + 1)
    }

    @Test fun warmOpenEndsWhenVisuallySettled() {
        val (visual, end) = withHarness(lag = { FirstFrameLag(SharedContainerMotion.reserveFor(0L)) }) { h -> endVsVisual(h, true, frame) }
        assertTrue("热打开：转场结束（第 $end 帧）应 ≤ 视觉到位（第 $visual 帧）+ 1 帧", visual > 0 && end <= visual + 1)
    }

    @Test fun returnEndsWhenVisuallySettled() {
        val (visual, end) = withHarness { h ->
            openFully(h)
            endVsVisual(h, false, frame)
        }
        assertTrue("返回：转场结束（第 $end 帧）应 ≤ 视觉到位（第 $visual 帧）+ 1 帧", visual > 0 && end <= visual + 1)
    }
}
