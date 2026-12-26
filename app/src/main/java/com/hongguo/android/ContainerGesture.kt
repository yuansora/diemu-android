package com.hongguo.android

import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorizedFiniteAnimationSpec

/**
 * sync14：一镜到底（卡片 → 详情）的预测性返回 1:1 跟手。用户 2026-12-20 08:03 试 sync13：“还能不能再优化 现在还是不跟手”。
 *
 * 根因：详情页的预测性返回由 coui-navigation3-ui NavDisplay 驱动（NavDisplay.kt 632–650），它把手势进度当成
 * **转场时间比例**去 seek：标准返回 `seekTo(progress)`；刚点开还没到位就拖（打断进入）时
 * `seekTo(OpenEnter⁻¹(OpenEnter(f₀)·(1 − progress)))`。转场里的子动画（进度、共享边界）都是 COUI 弹簧，按
 * “播放时间 = fraction × 总时长”取值；临界阻尼弹簧开头最快，所以拖 25% 时页面已经缩了约七成——缩得比手快。
 * 打断进入时，OpenEnter 换算套在弹簧上也不对等，抓住后的位移和手指不成比例（sync12/13 报告里的“小跳”）。
 *
 * 修法（不 fork 库、不自写手势识别：手势仍是 NavDisplay / androidx.navigationevent 分发器那一路）：
 * 进度和共享边界两个子动画的规格包一层 [GestureFollowSpec]。手势进行中（分发器 `transitionState is InProgress`，
 * 与 NavDisplay 读的是同一个分发器），取值不再走弹簧曲线，而是把 NavDisplay seek 到的 fraction **按它自己的换算反解回
 * 手势进度**，再按 COUI 抓取锚点模型（coui-nav gesture/NavPredictiveBackDriver.kt `drivePredictiveBack` /
 * runtime/NavDriver.kt `anchoredProgress`：抓住时以当前实际值为锚点，此后 1:1 线性）得到可见进度：
 * - 标准返回：fraction = 手势进度 → 可见进度 = v₀ · (1 − f) / (1 − f₀)；
 * - 打断进入：OpenEnter(f) = OpenEnter(f₀) · (1 − 手势进度) → 可见进度 = v₀ · OpenEnter(f) / OpenEnter(f₀)。
 * v₀ = 抓住那一刻屏幕上的实际进度、f₀ = 第一次 seek 的 fraction，所以抓住那一帧零位移；之后拖 25% 就缩 25% 的路程。
 * 松手后 NavDisplay 用 COUI 的临界阻尼弹簧（提交 400 / 取消 450，NavDisplay.kt 650–700）继续驱动 fraction，
 * 可见进度沿同一换算跟着弹簧收尾（连续、不跳）；转场落定（或页面离开）时锚点清掉，回到普通弹簧。
 * 圆角、页面透明度都读进度子动画的值，共享边界读同一个可见进度，三者任一帧一致。
 */
internal object ContainerGesture {
    /** 分发器上有返回手势在进行（由 [sharedContainer] 接到 androidx.navigationevent 分发器的 transitionState）。 */
    var inProgress: () -> Boolean = { false }

    /** NavDisplay 根转场（Transition<Scene>）的总时长：SeekableTransitionState 按 fraction × 它 seek。 */
    var rootTotalNanos: () -> Long = { 0L }

    /** COUIPageTransition.OpenEnterEasing（coui-navigation3-ui animation/NavTransitionEasing.kt，库内 internal，照抄数值）。 */
    private val OpenEnter = CubicBezierEasing(0.3f, 0.1f, 0.3f, 1f)

    private var anchored = false
    private var interrupt = false
    private var f0 = 0f
    private var v0 = 1f

    /** 普通（时间驱动）弹簧最近一次算出的进度：抓住时的锚点。 */
    var lastVisual = 1f
        private set

    val isAnchored: Boolean get() = anchored

    fun recordTimeValue(v: Float) {
        if (!anchored) lastVisual = v
    }

    /** 转场落定：清掉锚点，进度就是落定的那一端。 */
    fun settle(value: Float) {
        anchored = false
        gestureSeen = false
        heldG = 0f
        scaleState.floatValue = 1f
        lastVisual = value
    }

    fun reset() {
        anchored = false
        gestureSeen = false
        heldG = 0f
        scaleState.floatValue = 1f
        lastVisual = 1f
    }

    /**
     * 播放时间 [playTimeNanos] 处的可见进度（0 = 卡片，1 = 页面）；不在手势里返回 null（走原弹簧）。
     * [opening] = 正在被求值的那个子动画是不是打开方向（目标是页面）——标准返回时 NavDisplay 已把目标换成上一页，
     * 求值的是 1 → 0 的反向动画；打断进入时求值的仍是 0 → 1 的打开动画。
     */
    fun follow(playTimeNanos: Long, opening: Boolean): Float? {
        val total = rootTotalNanos()
        if (total <= 0L) return null
        val f = (playTimeNanos.toDouble() / total).toFloat().coerceIn(0f, 1f)
        lastF = f
        if (!opening && !anchored) {
            // sync17-d4（照 CapyPlayer 参照）：标准返回手势进行中容器保持整页（进度 1），只做预测性返回缩小
            // （[backScale]，跟手）；不朝卡片走。松手那一刻在当前 fraction 落锚，之后随 NavDisplay 的提交弹簧
            // （fraction → 1）从当前缩放值收向卡片；取消（fraction → 0）时进度留在 1、缩放随 fraction 回到 1。
            if (inProgress()) {
                gestureSeen = true
                heldG = gestureProgress().coerceIn(0f, 1f)
                releaseF = f
                scaleState.floatValue = 1f - BackScaleDepth * heldG
                return 1f
            }
            if (!gestureSeen) return null
            anchored = true
            interrupt = false
            f0 = releaseF
            v0 = 1f
        }
        if (!anchored) {
            if (!inProgress()) return null
            anchored = true
            interrupt = opening
            f0 = f
            v0 = lastVisual
        }
        if (gestureSeen && !interrupt) {
            // 取消：fraction 回 0，缩放随之回到 1；提交：保持松手时的缩放。
            scaleState.floatValue = if (f < f0 && f0 > 0f) 1f - BackScaleDepth * heldG * (f / f0) else 1f - BackScaleDepth * heldG
        }
        return visual(f)
    }

    /** sync17-d4：返回手势的进度（0..1，分发器 InProgress 事件的 progress）。 */
    var gestureProgress: () -> Float = { 0f }
    private var gestureSeen = false
    private var heldG = 0f
    private var releaseF = 0f
    private var lastF = 0f

    /**
     * sync17-d4：预测性返回缩放系数（标准做法：跟手 1 → 0.9，圆角、居中）。手势中跟手；松手提交后保持松手时的值
     * （容器从这个缩小的整页继续收向卡片）；取消时随 fraction 回到 1。
     */
    private val scaleState = androidx.compose.runtime.mutableFloatStateOf(1f)
    fun backScale(): Float = scaleState.floatValue

    const val BackScaleDepth = .1f

    /** 纯函数（单测用）：锚点 (f₀, v₀) 下 fraction f 对应的可见进度。 */
    fun visual(f: Float): Float {
        val v = if (interrupt) {
            if (f <= f0) {
                val e0 = OpenEnter.transform(f0)
                if (e0 <= 1e-6f) 0f else v0 * OpenEnter.transform(f) / e0
            } else {
                // 松手取消后 NavDisplay 用 animateTo(scene, 400 弹簧) 把 fraction 推回 1：从锚点线性回到页面。
                if (f0 >= 1f) 1f else v0 + (1f - v0) * (f - f0) / (1f - f0)
            }
        } else {
            if (f >= f0) {
                if (f0 >= 1f) 0f else v0 * (1f - f) / (1f - f0)
            } else {
                // 取消时 fraction 被推回 0：从锚点线性回到页面。
                if (f0 <= 0f) v0 else v0 + (1f - v0) * (f0 - f) / f0
            }
        }
        return v.coerceIn(0f, 1f)
    }

    /** 单测用：直接设定锚点。 */
    internal fun anchorForTest(interrupt: Boolean, f0: Float, v0: Float) {
        anchored = true; this.interrupt = interrupt; this.f0 = f0; this.v0 = v0
    }
}

/**
 * 进度 / 共享边界的规格包装：平时就是里面的 COUI 弹簧（含首帧补偿）；手势进行中取 [ContainerGesture.follow] 的
 * 可见进度——进度子动画直接等于它，共享边界在卡片边界与页面边界之间按它线性插值。时长、速度不变。
 */
internal class GestureFollowSpec<T>(private val inner: FiniteAnimationSpec<T>, private val bounds: Boolean) : FiniteAnimationSpec<T> {
    override fun <V : AnimationVector> vectorize(converter: TwoWayConverter<T, V>): VectorizedFiniteAnimationSpec<V> =
        GestureFollowVectorizedSpec(inner.vectorize(converter), bounds)
}

internal class GestureFollowVectorizedSpec<V : AnimationVector>(
    private val inner: VectorizedFiniteAnimationSpec<V>,
    private val bounds: Boolean,
) : VectorizedFiniteAnimationSpec<V> {
    override fun getValueFromNanos(playTimeNanos: Long, initialValue: V, targetValue: V, initialVelocity: V): V {
        val opening = isOpening(initialValue, targetValue)
        val g = if (opening != null) ContainerGesture.follow(playTimeNanos, opening) else null
        if (g == null) {
            val v = inner.getValueFromNanos(playTimeNanos, initialValue, targetValue, initialVelocity)
            if (!bounds && v is AnimationVector1D) ContainerGesture.recordTimeValue(v.value)
            return v
        }
        @Suppress("UNCHECKED_CAST")
        return when {
            initialValue is AnimationVector1D && targetValue is AnimationVector1D -> AnimationVector1D(g) as V
            initialValue is AnimationVector4D && targetValue is AnimationVector4D -> {
                val card = if (opening == true) initialValue else targetValue
                val page = if (opening == true) targetValue else initialValue
                AnimationVector4D(
                    card.v1 + (page.v1 - card.v1) * g,
                    card.v2 + (page.v2 - card.v2) * g,
                    card.v3 + (page.v3 - card.v3) * g,
                    card.v4 + (page.v4 - card.v4) * g,
                ) as V
            }
            else -> inner.getValueFromNanos(playTimeNanos, initialValue, targetValue, initialVelocity)
        }
    }

    override fun getVelocityFromNanos(playTimeNanos: Long, initialValue: V, targetValue: V, initialVelocity: V): V =
        inner.getVelocityFromNanos(playTimeNanos, initialValue, targetValue, initialVelocity)

    override fun getDurationNanos(initialValue: V, targetValue: V, initialVelocity: V): Long =
        inner.getDurationNanos(initialValue, targetValue, initialVelocity)

    /** 打开方向：进度 0 → 1（目标大于起点）；边界目标面积大于起点（卡片 → 页面）。起止相同时不判断。 */
    private fun isOpening(a: V, b: V): Boolean? = when {
        a is AnimationVector1D && b is AnimationVector1D -> if (a.value == b.value) null else b.value > a.value
        a is AnimationVector4D && b is AnimationVector4D -> {
            val areaA = (a.v3 - a.v1) * (a.v4 - a.v2)
            val areaB = (b.v3 - b.v1) * (b.v4 - b.v2)
            if (areaA == areaB) null else areaB > areaA
        }
        else -> null
    }
}
