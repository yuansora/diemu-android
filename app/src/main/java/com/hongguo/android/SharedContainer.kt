package com.hongguo.android

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.Transition
import androidx.compose.runtime.LaunchedEffect
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorizedFiniteAnimationSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.graphics.graphicsLayer
import com.hongguo.android.ui.AppMotion
import io.github.suqi8.coui.kmp.anim.couiSpring
import androidx.compose.animation.core.spring
import io.github.suqi8.coui.kmp.nav.transition.NavSettleSpec
import io.github.suqi8.coui.kmp.utils.getRoundedCorner
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.squircle.addSquircleRect
import io.github.suqi8.coui.kmp.squircle.isSquircleEnabled
import io.github.suqi8.coui.kmp.theme.COUIRoundCorner
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay

/**
 * sync8（D 项）：卡片 → 页面的一镜到底（容器变换）。
 *
 * 写法：Compose 官方 SharedTransitionLayout + Modifier.sharedBounds，匹配作用域用 coui-navigation3-ui 的
 * LocalNavAnimatedContentScope（NavDisplay 每个页面条目自带的 AnimatedContentScope）。COUI 官方 example
 * 目前没有容器变换的示例页。sync8–10 用 COUI 翻页补间（COUIPageTransition 350ms OpenEnter/CloseExit）；
 * sync11 起改用与关于页更新卡同一个 COUI 弹簧 couiSpring(0.3, 0)（用户真机对比后选定），见 [containerSpring]。
 *
 * 性能：列表里的卡片平时不挂 sharedBounds，只有被点中的那一张（[SharedContainerOrigin.armedKey]）挂上，
 * 滚动时每行零额外开销；返回时同一张卡仍挂着，页面缩回它当前的位置。
 */
internal val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

internal object SharedContainerOrigin {
    /** 最近一次被点中的卡片的共享键；为空时一切照旧（COUI 默认推入/返回）。 */
    var armedKey by mutableStateOf<String?>(null)

    /** 被点中卡片的外形（圆角、是否平滑圆角），页面一侧用它从同一个圆角展开。 */
    var armedShape by mutableStateOf(CardDefaults.CornerRadius to true)

    /**
     * sync12：一镜到底的进度（0 = 卡片，1 = 页面）。它是详情页条目在 NavDisplay 转场里注册的一个子动画
     * （[sharedContainer] 里的 animateFloat，和共享边界同一个 COUI 弹簧），圆角和页面透明度都从它算。
     * 只在绘制 / 图层阶段读（getClipPath、graphicsLayer），不触发重组。没有转场时为空，按“完全是页面”处理。
     */
    var progress: State<Float>? = null

    /**
     * sync13：屏幕自身的圆角半径（px，COUI coui-core `getRoundedCorner()`，读系统 RoundedCorner insets）。
     * 一镜到底的圆角从卡片圆角过渡到它，而不是过渡到 0——铺满时裁剪与屏幕物理圆角重合，看起来圆角一直都在。
     * 为 0（拿不到）时退回“离屏幕边缘多远”规则，见 [SharedContainerMotion.cornerPx]。
     */
    var screenCornerPx = 0f
    /** sync13：容器（窗口）尺寸 px，仅供上面的退回规则用。 */
    var containerW = 0f
    var containerH = 0f

    /** sync12：本次打开的首帧补偿（详情页每次首次组合时新建，见 [FirstFrameLag]）。 */
    var openLag = FirstFrameLag()
    /** sync14：本进程上一次打开实测的首帧补偿需求（null = 还没打开过）。 */
    var lastMeasuredLag: Long? = null

    fun arm(key: String) {
        armedKey = key
    }

    /** 每次点卡片递增；推迟的导航只在期间没有更新的点按时执行（连点不会打开两次）。 */
    var openToken = 0

    /** 这张卡还没挂上共享边界（第一次点它）：要先等它挂上、布局一帧再导航。 */
    fun needsArmFrame(key: String): Boolean = armedKey != key
}

/**
 * sync12：首帧补偿。NavDisplay 推入时，转场在“目标改变”那一帧记下起始时间，同一帧里才组合 + 测量详情页；
 * 详情首帧若花了 200ms，转场第一次带时间的采样就已经是 200ms——临界阻尼弹簧开头走得最快，200ms 已走完约 92%，
 * 看起来就是“一下到位”。这里在转场第一次拿到 > 0 的播放时间时，把这段被首帧吃掉的时间（减去正常的一帧）
 * 记下来，打开用的弹簧（进度和共享边界两个）都推迟同样时长起步，于是弹簧从头完整播放。
 * 只决定一次、两边共用同一个对象，所以进度和边界始终同步。
 */
internal class FirstFrameLag(
    /**
     * sync14：这次打开预留给补偿的时长（报告进转场总时长）。sync12/13 固定 300ms，补偿没用完的部分就是转场在终点
     * 空等的时间（用户：“还是不跟手”的一部分）。现在按本进程上一次实测的首帧耗时预留（[SharedContainerMotion.reserveFor]），
     * 首帧耗时稳定时，转场在弹簧到位那一帧就结束。
     */
    val reserveNanos: Long = SharedContainerMotion.MaxCompensationNanos,
) {
    var decided = false
        private set
    var delayNanos = 0L
        private set
    /** 实测的补偿需求（只受 300ms 总上限约束，不受本次预留约束），给下一次打开定预留用。 */
    var measuredNanos = 0L
        private set

    fun delayFor(playTimeNanos: Long): Long {
        if (decided) return delayNanos
        if (playTimeNanos <= 0L) return 0L
        decided = true
        measuredNanos = SharedContainerMotion.compensation(playTimeNanos)
        delayNanos = measuredNanos.coerceAtMost(reserveNanos)
        return delayNanos
    }
}

/** 一镜到底的派生量与常量（纯函数，便于单测）。 */
internal object SharedContainerMotion {
    /** 只有首帧明显超时（> 约 1.5 帧）才补偿；正常一帧不动。 */
    const val MinCompensationNanos = 24_000_000L
    /** 正常一帧（保留给第一帧动起来）。 */
    const val FrameNanos = 16_666_667L
    /**
     * 补偿上限。打开用的弹簧在报告时长里固定加上这一段（[LagCompensatedSpec.getDurationNanos]），
     * 这样转场总时长在首帧前就已确定、不会因为补偿值后来才算出而变化；没用完的部分只是弹簧到位后多保持几帧终点，看不出来。
     */
    const val MaxCompensationNanos = 300_000_000L

    fun compensation(lag: Long): Long = if (lag < MinCompensationNanos) 0L else (lag - FrameNanos).coerceIn(0L, MaxCompensationNanos)

    /**
     * sync14：下一次打开的预留 = 上一次实测补偿（上限 300ms）；本进程第一次打开没有实测值，仍预留 300ms。
     * 不加余量：多 1 帧余量转场就晚 1 帧结束。首帧比上次更慢时，超出部分不补偿（弹簧少播那几毫秒的开头）。
     */
    fun reserveFor(previousMeasuredNanos: Long?): Long =
        if (previousMeasuredNanos == null) MaxCompensationNanos
        else previousMeasuredNanos.coerceIn(0L, MaxCompensationNanos)

    /**
     * sync13 圆角（用户 06:50：“圆角消失太快了 显得很生硬”）。sync12 是卡片圆角 × (1 − 进度)，临界阻尼弹簧开头最快，
     * 圆角在前 100ms 左右就没了。改为 COUI 页面转场的做法：移动中的页面圆角“跟随屏幕圆角”
     * （coui-nav transition/NavTransitions.kt 91–93 `setHasRoundedCorners`、NavDisplayEffects 角裁剪默认取
     * NavSystemCornerRadius）。所以：
     * - [screenPx] > 0：圆角从卡片圆角插值到屏幕圆角，从不归零；铺满时裁剪与屏幕物理圆角重合，转场结束撤掉裁剪也看不出变化。
     * - [screenPx] = 0（取不到屏幕圆角）：圆角只在容器贴近屏幕边缘时才收：r = min(卡片圆角, max(离最近边缘的距离, 卡片圆角 × (1 − 进度)))，
     *   靠边那一侧最后贴边时才归零，返回时同理先长出来。
     */
    fun cornerPx(cardPx: Float, screenPx: Float, progress: Float, minInsetPx: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return if (screenPx > 0f) cardPx + (screenPx - cardPx) * p
        else minOf(cardPx, maxOf(minInsetPx.coerceAtLeast(0f), cardPx * (1f - p)))
    }

    /** 容器边界离窗口四边的最小距离（px）；窗口尺寸未知时视为离边缘足够远。 */
    fun minInset(bounds: Rect, w: Float, h: Float): Float =
        if (w <= 0f || h <= 0f) Float.MAX_VALUE else minOf(minOf(bounds.left, bounds.top), minOf(w - bounds.right, h - bounds.bottom))

    /** 兼容旧单测的 Dp 版本（屏幕圆角未知、离边缘足够远的情况）。 */
    fun cornerRadius(card: Dp, progress: Float): Dp = card * (1f - progress.coerceIn(0f, 1f))

    /**
     * sync13 页面透明度（用户：“动画也太快了 也很生硬”）。sync12 是 min(1, 2×进度)，详情在开头约 80ms 就冒出来。
     * 现在按几何进度 0.2 → 0.8 平滑淡入（smoothstep）：在新弹簧上约 70ms → 250ms，淡入时长约 180ms，与 sync9 照抄的
     * COUI 页面转场淡化时长（350ms 的一半 = 175ms，NavTransitionEasing DimEasing）同量级；卡片海报在下面一起长大，
     * 详情封面就是同一张图（sync12 封面复用缓存），所以是同一张图在交叉淡化、不会闪。返回时同一函数反过来：
     * 页面先不透明地缩，进度降到 0.8 以下才开始淡出，0.2 以下完全露出卡片。
     */
    const val FadeStart = .2f
    const val FadeEnd = .8f
    fun pageAlpha(progress: Float): Float {
        val x = ((progress - FadeStart) / (FadeEnd - FadeStart)).coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }
}

internal fun dramaSharedKey(id: String) = "drama_$id"

/**
 * 一镜到底用与关于页更新卡同一个 COUI 弹簧（[AppMotion.springSpec] = couiSpring(response 0.3, bounce 0)，临界阻尼，
 * 被打断时带着当前速度转向）。用户 2026-12-20 真机对比后选定。
 * 依据：coui-ui anim/COUISpringEasing.kt `couiSpring`（COUISpringForce：stiffness (2π/response)²、damping 1 − bounce）。
 * 临界阻尼弹簧是线性的，归一化后的轨迹与位移大小无关，所以边界（Rect）和进度（0→1）两个弹簧逐帧同步。
 */
internal fun <T> containerSpring(threshold: T, lag: FirstFrameLag?, bounds: Boolean = false): FiniteAnimationSpec<T> {
    val spring = spring(dampingRatio = ContainerMotion.DampingRatio, stiffness = ContainerMotion.Stiffness, visibilityThreshold = threshold)
    // sync14：外面包一层手势跟随（预测性返回时按手势进度 1:1 取值，见 ContainerGesture.kt）；平时就是原弹簧。
    return GestureFollowSpec(if (lag != null) LagCompensatedSpec(lag, spring) else spring, bounds)
}

/**
 * sync13：一镜到底（小卡飞满全屏、大位移）的弹簧。用户 06:50 真机：sync12 用更新卡那个 couiSpring(0.3, 0)
 * “动画也太快了 也很生硬”——更新卡起点已是近全宽大卡、位移小，同一弹簧放在小卡→全屏上就太急（约 190ms 走完九成）。
 *
 * 取 COUI 页面导航整步切换的弹簧：coui-nav `NavSettleSpec.Spring()` 默认值（transition/NavMotion.kt 33–37 →
 * runtime/NavDriver.kt 71/81 `NavDriverSpec.DAMPING_RATIO = 1`、`STIFFNESS = 146`），库注释原文是
 * “a full one-step push/pop settles in roughly half a second … matching the established miuix navigation feel (a ~500ms transition)”，
 * 也就是 COUI 给“整页一步切换”这种最大位移定的手感。这里直接读库里的公开默认值，不抄数字。
 * 等价 couiSpring(response ≈ 0.52, bounce 0)：仍是临界阻尼弹簧、可带速度掉头；约 140ms 过半、约 320ms 走完九成、
 * 约 480ms 走完 98%（sync12 分别约 80 / 190 / 270ms）。更新卡不变（用户满意），仍是 AppMotion.springSpec()。
 */
internal object ContainerMotion {
    private val Settle = NavSettleSpec.Spring()
    val DampingRatio: Float = Settle.dampingRatio
    val Stiffness: Float = Settle.stiffness
}

/** 进度用的阈值：驱动整屏像素，0.001 才不会在收尾跳一下。 */
internal const val ProgressThreshold = 0.001f

/**
 * 推迟起步的包装：前 [FirstFrameLag.delayNanos] 停在起点，之后就是原弹簧。报告时长固定 = 原弹簧 + 补偿上限，
 * 与补偿值无关（转场总时长在组合时就确定，见 [SharedContainerMotion.MaxCompensationNanos]）。
 */
internal class LagCompensatedSpec<T>(private val lag: FirstFrameLag, private val spec: FiniteAnimationSpec<T>) : FiniteAnimationSpec<T> {
    override fun <V : AnimationVector> vectorize(converter: TwoWayConverter<T, V>): VectorizedFiniteAnimationSpec<V> =
        LagCompensatedVectorizedSpec(lag, spec.vectorize(converter))
}

internal class LagCompensatedVectorizedSpec<V : AnimationVector>(
    private val lag: FirstFrameLag,
    private val inner: VectorizedFiniteAnimationSpec<V>,
) : VectorizedFiniteAnimationSpec<V> {
    override fun getValueFromNanos(playTimeNanos: Long, initialValue: V, targetValue: V, initialVelocity: V): V {
        val delay = lag.delayFor(playTimeNanos)
        return if (playTimeNanos < delay) initialValue
        else inner.getValueFromNanos(playTimeNanos - delay, initialValue, targetValue, initialVelocity)
    }

    override fun getVelocityFromNanos(playTimeNanos: Long, initialValue: V, targetValue: V, initialVelocity: V): V {
        val delay = lag.delayFor(playTimeNanos)
        return if (playTimeNanos < delay) initialVelocity
        else inner.getVelocityFromNanos(playTimeNanos - delay, initialValue, targetValue, initialVelocity)
    }

    override fun getDurationNanos(initialValue: V, targetValue: V, initialVelocity: V): Long =
        lag.reserveNanos + inner.getDurationNanos(initialValue, targetValue, initialVelocity)
}

/**
 * 详情页条目的转场元数据。页面层面不滑动：页面条目进出都 KeepUntilTransitionsFinished，保证共享元素动画跑完前两页都在。
 *
 * sync12 根因（sync11 一镜到底只播 1–2 帧）：NavDisplay 普通推入 / 返回调用 `transitionState.animateTo(scene)` 不带规格
 * （coui-navigation3-ui NavDisplay.kt 673）。此时 SeekableTransitionState 按“组合完成那一刻”转场的总时长线性推进
 * （animation-core 1.11.2 SeekableTransitionState.animateTo：animationSpecDuration = totalDurationNanos × (1 − fraction)）。
 * sync11 去掉了页面淡化 / 圆角两个补间后，转场里只剩共享边界——而它是布局阶段才创建的延迟动画，组合时不计入总时长。
 * 总时长 = 0 → 第一帧 fraction 直接到 1 → 转场结束、共享边界被截断，只剩 1–2 帧过渡（录屏所见）。
 * 修法：详情条目在组合阶段就注册一个和边界同一弹簧的进度子动画（[sharedContainer] 里的 animateFloat），
 * 转场总时长在 animateTo 开始计时前就是弹簧的时长，转场按真实时间播放，弹簧完整可见。
 * 预测性返回仍由 NavDisplay 的 SeekableTransitionState 跟手，松手提交 400 / 取消 450（NavDisplay.kt 650–700），与其他页面一致。
 */
internal fun containerTransformMetadata(key: String): Map<String, Any> =
    NavDisplay.transitionSpec {
        EnterTransition.None togetherWith ExitTransition.KeepUntilTransitionsFinished
    } + NavDisplay.popTransitionSpec {
        EnterTransition.None togetherWith ExitTransition.KeepUntilTransitionsFinished
    } + NavDisplay.predictivePopTransitionSpec {
        EnterTransition.None togetherWith ExitTransition.KeepUntilTransitionsFinished
    }

/**
 * 被点中的卡片：挂上共享边界（只在它是 armedKey 时）。[cornerRadius]/[squircle] 必须与卡片自己的外形一致
 * （COUI Card 默认 CardDefaults.CornerRadius 20dp 平滑圆角）。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.sharedContainerSource(
    key: String,
    cornerRadius: Dp = CardDefaults.CornerRadius,
    squircle: Boolean = true,
): Modifier {
    if (SharedContainerOrigin.armedKey != key) return this
    return sharedContainer(key, isPage = false, cornerRadius = cornerRadius, squircle = squircle)
}

/** 目标页面的根（详情页）：同一时刻只有一页，开销固定。 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.sharedContainerTarget(key: String): Modifier {
    if (SharedContainerOrigin.armedKey != key) return this
    // 页面第一次组合：这一次打开用一份新的首帧补偿（进度与边界两个弹簧共用）。
    remember(key) {
        val prev = SharedContainerOrigin.openLag
        if (prev.decided) SharedContainerOrigin.lastMeasuredLag = prev.measuredNanos
        SharedContainerOrigin.openLag = FirstFrameLag(SharedContainerMotion.reserveFor(SharedContainerOrigin.lastMeasuredLag))
        Unit
    }
    val origin = SharedContainerOrigin.armedShape
    return sharedContainer(key, isPage = true, cornerRadius = origin.first, squircle = origin.second)
}

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalAnimationApi::class)
@Composable
private fun Modifier.sharedContainer(key: String, isPage: Boolean, cornerRadius: Dp, squircle: Boolean): Modifier {
    val scope = LocalSharedTransitionScope.current ?: return this
    val animated = LocalNavAnimatedContentScope.current
    if (!isPage) SharedContainerOrigin.armedShape = cornerRadius to squircle
    // sync13：屏幕圆角与窗口尺寸（组合时读一次，绘制阶段用）。
    val density = LocalDensity.current
    SharedContainerOrigin.screenCornerPx = with(density) { getRoundedCorner().toPx() }
    val window = LocalWindowInfo.current.containerSize
    SharedContainerOrigin.containerW = window.width.toFloat()
    SharedContainerOrigin.containerH = window.height.toFloat()
    val progress: State<Float>? = if (isPage) {
        // 组合阶段注册到 NavDisplay 转场里的进度子动画（见 containerTransformMetadata 的根因说明）。
        // 打开（PreEnter → Visible）用带首帧补偿的弹簧，其余（返回、中途掉头）用同一弹簧、不补偿。
        val lag = SharedContainerOrigin.openLag
        val state = animated.transition.animateFloat(
            transitionSpec = {
                val opening = initialState == EnterExitState.PreEnter && targetState == EnterExitState.Visible
                containerSpring(ProgressThreshold, if (opening) lag else null)
            },
            label = "shared container progress",
        ) { if (it == EnterExitState.Visible) 1f else 0f }
        SharedContainerOrigin.progress = state
        DisposableEffect(state) { onDispose { if (SharedContainerOrigin.progress === state) SharedContainerOrigin.progress = null } }
        // sync14：预测性返回 1:1 跟手（ContainerGesture.kt）。手势状态读 NavDisplay 同一个 androidx.navigationevent 分发器；
        // fraction 的分母是 NavDisplay 根转场的总时长。只在转场边界（落定 / 离开）重组两次，不逐帧。
        val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
        val root = remember(animated.transition) {
            var t: Transition<*> = animated.transition
            while (true) t = t.parentTransition ?: break
            t
        }
        ContainerGesture.inProgress = { dispatcher?.transitionState?.value is NavigationEventTransitionState.InProgress }
        ContainerGesture.rootTotalNanos = { root.totalDurationNanos }
        val t = animated.transition
        val settledAt = if (t.currentState == t.targetState) t.currentState else null
        LaunchedEffect(settledAt) {
            if (settledAt != null) ContainerGesture.settle(if (settledAt == EnterExitState.Visible) 1f else 0f)
        }
        DisposableEffect(Unit) { onDispose { ContainerGesture.reset() } }
        state
    } else null
    val squircleOn = squircle && isSquircleEnabled()
    val clip = remember(squircleOn, cornerRadius) { AnimatedCornerClip(cornerRadius, squircleOn) }
    return with(scope) {
        val state = rememberSharedContentState(key)
        this@sharedContainer.sharedBounds(
            sharedContentState = state,
            animatedVisibilityScope = animated,
            // 内容淡化不是独立的补间，由进度推出（页面透明度见下方 graphicsLayer）。
            enter = EnterTransition.None,
            exit = ExitTransition.None,
            boundsTransform = { initial, target ->
                val opening = target.width * target.height >= initial.width * initial.height
                containerSpring(Rect.VisibilityThreshold, if (opening) SharedContainerOrigin.openLag else null, bounds = true)
            },
            // 页面：ScaleToBounds，只按最终尺寸量一次、过程中缩放，不每帧重排整页（同效果更省）。
            // 卡片：sync12 改 RemeasureToBounds——卡片按当前边界重新排版（海报跟着边界长大、标题保持原字号），
            // 不再把整张卡片等比放大成整屏巨图；卡片很小，逐帧排版开销可以忽略。
            resizeMode = if (isPage) SharedTransitionScope.ResizeMode.scaleToBounds() else SharedTransitionScope.ResizeMode.RemeasureToBounds,
            zIndexInOverlay = if (isPage) 1f else 0f,
            clipInOverlayDuringTransition = clip,
        ).then(
            if (progress != null) Modifier.graphicsLayer {
                // 只在共享转场进行中、且两侧确实匹配上时才用派生透明度；匹配失败就照常不透明，不会出现“页面隐形”。
                alpha = if (scope.isTransitionActive && state.isMatchFound) SharedContainerMotion.pageAlpha(progress.value) else 1f
            } else Modifier,
        )
    }
}

/** 随进度变化的圆角裁剪：两侧读同一个进度，任一时刻圆角相同。只在绘制阶段读。 */
@OptIn(ExperimentalSharedTransitionApi::class)
private class AnimatedCornerClip(
    private val cardRadius: Dp,
    private val squircle: Boolean,
) : SharedTransitionScope.OverlayClip {
    private val path = Path()
    override fun getClipPath(
        sharedContentState: SharedTransitionScope.SharedContentState,
        bounds: Rect,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Path {
        val p = SharedContainerOrigin.progress?.value ?: 1f
        path.reset()
        val r = SharedContainerMotion.cornerPx(
            cardPx = with(density) { cardRadius.toPx() },
            screenPx = SharedContainerOrigin.screenCornerPx,
            progress = p,
            minInsetPx = SharedContainerMotion.minInset(bounds, SharedContainerOrigin.containerW, SharedContainerOrigin.containerH),
        )
        path.addSquircleRect(bounds, r, COUIRoundCorner.Normal.Weight, squircleEnabled = squircle)
        return path
    }
}

/** 点卡片进详情：先记下这张卡，再走原来的 openDrama。 */
internal fun HongguoViewModel.openDramaShared(card: DramaCard) {
    PlayerLaunchOrigin.disarm()
    val key = dramaSharedKey(card.id)
    val token = ++SharedContainerOrigin.openToken
    if (!SharedContainerOrigin.needsArmFrame(key)) {
        openDrama(card)
        return
    }
    // sync10：这张卡之前没挂 sharedBounds。先登记，让它在下一帧挂上并完成一次布局（共享元素要有起飞前的边界），
    // 再推入详情——否则起点和终点在同一帧才出现，匹配不上就直接切换（首开无一镜到底的第二个成因）。
    // 只多一帧（~16ms），按压反馈本身是即时的。
    SharedContainerOrigin.arm(key)
    val choreographer = android.view.Choreographer.getInstance()
    choreographer.postFrameCallback {
        choreographer.postFrameCallback { if (SharedContainerOrigin.openToken == token) openDrama(card) }
    }
}

/** 收藏 / 观看历史 / 片单条目：没有续播点时进详情（一镜到底）；有续播点时照旧直接进播放器。 */
internal fun HongguoViewModel.openLibraryShared(entry: LibraryEntry) {
    // 没有续播点：进详情页（卡片 → 详情的一镜到底）。有续播点：直接进播放器——sync9（方案 a）起走黑容器带海报的
    // 一镜到底（PlayerLaunch.kt），卡片点击时已登记锚点；起播逻辑（openLibrary）不变、照样立即开始。
    if (state.value.libraryResumeFor(entry.card.id) == null) {
        PlayerLaunchOrigin.disarm()
        SharedContainerOrigin.arm(dramaSharedKey(entry.card.id))
    } else {
        PlayerLaunchOrigin.armOffered(entry.card.id)
    }
    openLibrary(entry)
}
