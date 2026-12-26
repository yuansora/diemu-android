package com.hongguo.android

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.State
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.unit.dp
import com.hongguo.android.ui.AppMotion
import io.github.suqi8.coui.kmp.anim.couiSpring
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * sync12：sync11 一镜到底只播 1–2 帧的根因复现与锁定。
 *
 * NavDisplay 普通推入 / 返回用 `SeekableTransitionState.animateTo(scene)`（不带规格）。这里在纯 JVM 上用 Compose runtime
 * 的 Recomposer + 手动帧时钟，按 16.67ms 一帧推进，观察转场 fraction 和子动画值：
 * - 组合时没有子动画（sync11：唯一的共享边界是布局阶段才建的延迟动画）→ 第一帧 fraction 就到 1（转场被截断）；
 * - 组合时有 [containerSpring] 进度子动画（sync12）→ 打开 / 返回都持续多帧、进度单调连续；
 * - 首帧被详情组合拖慢 200ms 时，补偿后第一帧进度仍很小（弹簧从头完整播放）。
 */
class Sync12Test {
    private val floatConv = TwoWayConverter<Float, AnimationVector1D>({ AnimationVector1D(it) }, { it.value })
    private val frame = 16_666_667L

    private class UnitApplier : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) {}
        override fun insertBottomUp(index: Int, instance: Unit) {}
        override fun remove(index: Int, count: Int) {}
        override fun move(from: Int, to: Int, count: Int) {}
        override fun onClear() {}
    }

    /** 一个最小的“NavDisplay 转场”：SeekableTransitionState + 可选的组合阶段子动画。 */
    private class Harness(scope: CoroutineScope, val withChild: Boolean, val spec: (opening: Boolean) -> androidx.compose.animation.core.FiniteAnimationSpec<Float>) {
        val clock = BroadcastFrameClock()
        var now = 0L
        val state = SeekableTransitionState(false)
        var progress: State<Float>? = null
        val recomposer = Recomposer(scope.coroutineContext + clock)
        val recomposeJob: Job = scope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(UnitApplier(), recomposer).apply {
            setContent {
                val t = rememberTransition(state, label = "test")
                if (withChild) {
                    progress = t.animateFloat(transitionSpec = { spec(targetState) }, label = "p") { if (it) 1f else 0f }
                }
            }
        }

        suspend fun pump() { repeat(20) { yield() }; Snapshot.sendApplyNotifications(); repeat(20) { yield() } }

        suspend fun frame(deltaNanos: Long) {
            now += deltaNanos
            clock.sendFrame(now)
            pump()
        }

        fun dispose() { composition.dispose(); recomposer.cancel(); recomposeJob.cancel() }
    }

    /** 跑一次 animateTo，返回每帧 (fraction, progress)。[firstDelta] 模拟详情首帧耗时。 */
    private fun run(withChild: Boolean, firstDelta: Long = 16_666_667L, back: Boolean = false,
                    spec: ((Boolean) -> androidx.compose.animation.core.FiniteAnimationSpec<Float>)? = null): List<Pair<Float, Float>> = runBlocking {
        // 与 SharedContainer 相同：一次打开共用一份首帧补偿，打开用补偿弹簧，返回用同一弹簧不补偿。
        val lag = FirstFrameLag()
        val spec = spec ?: { opening: Boolean -> containerSpring(ProgressThreshold, if (opening) lag else null) }
        val h = Harness(this, withChild, spec)
        val samples = mutableListOf<Pair<Float, Float>>()
        h.frame(frame); h.frame(frame)
        if (back) {
            val j = launch(h.clock) { h.state.animateTo(true) }
            var n = 0
            while (j.isActive && n++ < 200) h.frame(frame)
        }
        val target = !back
        val job = launch(h.clock) { h.state.animateTo(target) }
        h.pump()
        // 第 0 帧：animateTo 记下起始帧时间（目标改变那一帧）；同一帧里组合详情页——若很重，下一帧（第 1 帧）的间隔就是首帧耗时。
        var n = 0
        while (job.isActive && n < 200) {
            h.frame(if (n == 1) firstDelta else frame)
            n++
            samples += h.state.fraction to (h.progress?.value ?: Float.NaN)
        }
        h.dispose()
        samples
    }

    @Test fun rootCause_noCompositionTimeChild_transitionEndsInOneFrame() {
        val s = run(withChild = false)
        assertTrue("组合时转场总时长为 0：animateTo 起步后立刻结束（实际 ${s.size} 帧）", s.size <= 3)
        assertEquals("第一个动画帧 fraction 就到 1", 1f, s[minOf(1, s.lastIndex)].first, 1e-4f)
    }

    @Test fun openPlaysTheWholeSpringOverManyFramesMonotonically() {
        val s = run(withChild = true)
        assertTrue("打开应持续多帧（实际 ${s.size} 帧）", s.size >= 15)
        val p = s.map { it.second }
        assertTrue("第一帧进度应很小（${p.first()}）", p.first() < 0.25f)
        for (i in 1 until p.size) assertTrue("进度应单调不减：$i ${p[i - 1]} -> ${p[i]}", p[i] >= p[i - 1] - 1e-4f)
        // 连续：相邻两帧的跳变不超过弹簧最快一段（临界阻尼最大速度 ≈ ω/e ≈ 7.7/s → 一帧 ≈ 0.13）
        for (i in 1 until p.size) assertTrue("进度不应跳帧：$i ${p[i - 1]} -> ${p[i]}", p[i] - p[i - 1] < 0.16f)
        assertEquals(1f, p.last(), 1e-3f)
    }

    @Test fun returnAlsoPlaysOverManyFrames() {
        val s = run(withChild = true, back = true)
        assertTrue("返回应持续多帧（实际 ${s.size} 帧）", s.size >= 15)
        val p = s.map { it.second }
        assertTrue("返回第一帧仍接近页面（${p.first()}）", p.first() > 0.75f)
        for (i in 1 until p.size) assertTrue("返回进度单调不增", p[i] <= p[i - 1] + 1e-4f)
        for (i in 1 until p.size) assertTrue("返回不应跳帧：$i ${p[i - 1]} -> ${p[i]}", p[i - 1] - p[i] < 0.16f)
        assertEquals(0f, p.last(), 1e-3f)
    }

    @Test fun slowFirstFrameIsCompensated() {
        // 详情首帧组合 + 测量花了 200ms：没有补偿时第一帧弹簧已走完约 92%。
        val plain = run(withChild = true, firstDelta = 200_000_000L) { couiSpring(AppMotion.SpringResponse, AppMotion.SpringBounce, ProgressThreshold) }
        assertTrue("不补偿：首帧之后一帧已接近到位（${plain[1].second}）", plain[1].second > 0.85f)
        val compensated = run(withChild = true, firstDelta = 200_000_000L)
        assertTrue("补偿后首帧之后一帧进度仍很小（${compensated[1].second}）", compensated[1].second < 0.25f)
        assertTrue("补偿后仍持续多帧（${compensated.size}）", compensated.size >= 15)
    }

    @Test fun firstFrameLagDecidesOnceOnFirstPositiveSample() {
        val lag = FirstFrameLag()
        assertEquals("播放时间 0 的采样不决定", 0L, lag.delayFor(0L))
        val d = lag.delayFor(200_000_000L)
        assertEquals(200_000_000L - SharedContainerMotion.FrameNanos, d)
        assertEquals("决定后不变（边界和进度共用）", d, lag.delayFor(400_000_000L))
        val normal = FirstFrameLag()
        assertEquals("正常一帧不补偿", 0L, normal.delayFor(16_000_000L))
        assertEquals(0L, normal.delayFor(300_000_000L))
        assertEquals(SharedContainerMotion.MaxCompensationNanos, FirstFrameLag().delayFor(2_000_000_000L))
    }

    @Test fun compensatedSpecReportsFixedDurationAndMatchesSpringAfterDelay() {
        val s = couiSpring<Float>(AppMotion.SpringResponse, AppMotion.SpringBounce, ProgressThreshold)
        val inner = s.vectorize(floatConv)
        val lag = FirstFrameLag()
        val spec = LagCompensatedSpec(lag, s).vectorize(floatConv)
        val a = AnimationVector1D(0f); val b = AnimationVector1D(1f); val v = AnimationVector1D(0f)
        assertEquals("时长在补偿决定前就固定", inner.getDurationNanos(a, b, v) + SharedContainerMotion.MaxCompensationNanos, spec.getDurationNanos(a, b, v))
        val first = 150_000_000L
        val d = lag.delayFor(first)
        for (t in listOf(0L, 16L, 50L, 120L, 300L)) {
            val ns = t * 1_000_000L
            assertEquals(inner.getValueFromNanos(ns, a, b, v).value, spec.getValueFromNanos(ns + d, a, b, v).value, 1e-5f)
        }
        assertEquals(1f, spec.getValueFromNanos(spec.getDurationNanos(a, b, v), a, b, v).value, 1e-3f)
    }

    @Test fun cornerAndAlphaFollowProgress() {
        assertEquals(20.dp, SharedContainerMotion.cornerRadius(20.dp, 0f))
        assertEquals(0.dp, SharedContainerMotion.cornerRadius(20.dp, 1f))
        assertEquals(0f, SharedContainerMotion.pageAlpha(0f), 1e-4f)
        assertEquals(1f, SharedContainerMotion.pageAlpha(.45f), 1e-4f)
    }

    @Test fun sync13_openAndReturnPlayLongerWithTheFullStepSpring() {
        // sync13：大位移弹簧（COUI NavSettleSpec.Spring 146/1）下打开、返回都比 sync12 的 couiSpring(0.3) 多出明显帧数。
        val old = run(withChild = true) { couiSpring(AppMotion.SpringResponse, AppMotion.SpringBounce, ProgressThreshold) }
        val open = run(withChild = true)
        val back = run(withChild = true, back = true)
        assertTrue("打开帧数 ${open.size} 应明显多于 sync12 的 ${old.size}", open.size >= old.size + 15)
        assertTrue("返回帧数 ${back.size} 应 ≥ 40", back.size >= 40)
        val p = open.map { it.second }
        // 约 133ms（第 8 帧）时进度应仍未过 0.6（sync12 约 80ms 就过半）。
        assertTrue("第 8 帧进度 ${p[8]} 应 < 0.6", p[8] < 0.6f)
    }

    @Test fun tweenSanity_harnessPlaysFixedDurationChildOverManyFrames() {
        val s = run(withChild = true) { tween(350) }
        assertTrue("350ms 补间应约 21 帧（${s.size}）", s.size in 18..24)
    }
}
