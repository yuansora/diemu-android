package com.hongguo.android

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import kotlin.math.roundToInt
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
import androidx.compose.runtime.SideEffect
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
    /**
     * sync17-d2「返回后点下一张卡没反应」：一镜到底返回（详情 → 卡片）进行中为 true。COUI NavDisplay 默认在转场没落定前
     * 给非目标页（正在退出的详情）整页挂一层吃掉所有触摸的 pointerInput（blockInputDuringTransition），而详情因
     * KeepUntilTransitionsFinished 要等进度弹簧收尾（到 0.001）才算落定——这段时间首页上的点按全被吞掉。
     * 返回时关掉这层拦截，改为详情只在自己仍可见的容器矩形内接收触摸（见 containerTransform 的命中裁切），容器外直达首页。
     */
    var exitPassThrough by mutableStateOf(false)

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
    /**
     * sync17-d：详情页底色（取色后的 backgroundWithCard，DetailScreen 组合时登记）。容器裁切区先铺这层不透明底，
     * 页面内容画在上面——sync17-c 容器没有底，整页按 pageAlpha 半透明叠在首页上（真机录屏 0.52–0.61s）。
     */
    var containerBase: Color = Color.Unspecified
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

    // ---- sync17-c：单层容器变换的登记表（见文件末尾 [containerTransform] 的根因说明） ----

    /** 列表里每张可一镜到底的卡片（按共享键）。节点只在挂上 / 摘下时登记，滚动零开销。 */
    internal val sources = HashMap<String, MutableList<ContainerSourceNode>>()
    /** 卡片里的海报（按共享键）。 */
    internal val posters = HashMap<String, MutableList<ContainerSourceNode>>()
    /** 详情页里的海报（按共享键），海报“飞”到的落点。 */
    internal val anchors = HashMap<String, MutableList<ContainerSourceNode>>()

    /** 最近一次被按下的卡片节点（同一部剧在屏幕上出现两次时，认被按的那张）。 */
    internal var lastPressed: ContainerSourceNode? = null

    /** 本次一镜到底对应的卡片 / 卡片海报节点，以及点按那一刻它们的位置（窗口坐标）。卡片离开组合后用最后位置。 */
    internal var armedSource: ContainerSourceNode? = null
    internal var armedPosterNode: ContainerSourceNode? = null
    internal var lastCardRect: Rect? = null
    internal var lastPosterRect: Rect? = null
    internal var armedPosterCorner: Dp = 0.dp
    /** 卡片海报相对卡片的位置（卡片海报节点暂时取不到时，跟着卡片走）。 */
    internal var posterOffsetInCard: Rect? = null

    /** 点按那一刻卡片上已经显示的那张海报位图（Coil 内存缓存，同步取）。为空时不画海报层，只做容器 + 页面淡入。 */
    internal var armedPoster: androidx.compose.ui.graphics.ImageBitmap? = null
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
    /** sync17-c：两矩形线性插值（容器、海报层都用它，与进度同一帧）。 */
    fun lerpRect(a: Rect, b: Rect, t: Float): Rect = Rect(
        a.left + (b.left - a.left) * t,
        a.top + (b.top - a.top) * t,
        a.right + (b.right - a.right) * t,
        a.bottom + (b.bottom - a.bottom) * t,
    )

    private fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * sync17-c 海报层的行程：进度 0 → 0.6 走完（smoothstep），此后贴在详情海报上随页面一起缩放。
     * 页面在 0.2 → 0.8 淡入（[pageAlpha]），海报层在页面大半显现前就已到位，所以同一张图不会出现在两个位置。
     */
    const val FaceTravelEnd = .6f
    /**
     * sync17-d：行程从进度 [FaceTravelStart] 才开始。返回时（同一函数倒放）海报层在进度降到 0.1 时已经整张回到卡片海报上，
     * 之后只在同一组像素上淡出（[faceAlpha] 0.08 → 0）——sync17-c 从 0 起算，进度 0.2 时只回到 26%，
     * 落地那 0.1–0.2s 卡片上叠着一张偏位海报（真机录屏 0.526–0.64s）。
     */
    const val FaceTravelStart = .1f
    fun faceTravel(p: Float): Float = smooth(FaceTravelStart, FaceTravelEnd, p)

    /**
     * 海报层透明度：进度 0 → 0.08 显现（起飞那一刻与卡片海报像素重合，从 0 起可以保住卡片海报上的角标 / 进度条，
     * 不会有一帧突然消失），0.8 → 1 与详情海报（同一位置、同一张图）交叉淡化。
     */
    /** sync17-d4：海报层只在卡片一端出现：进度 0.12 以下满、到 0.4 淡尽（容器内容交叉淡变成卡片海报）。 */
    fun faceAlpha(p: Float): Float = 1f - smooth(.12f, .4f, p)

    /** sync17-d4：容器整体透明度——只在最贴近卡片的一段（进度 < 0.06）淡入 / 淡出，露出下面的真卡片，最后一帧无跳变。 */
    fun containerAlpha(p: Float): Float = smooth(0f, ContainerFadeEnd, p)

    /** sync17-d6：0.06 在提交弹簧尾段往往不到一帧，真机上是硬切；放宽到 0.15，落地前两三帧交叉淡化到真卡片。 */
    const val ContainerFadeEnd = .15f

    /** 详情海报自身的透明度：海报层在画的时候隐去，0.8 → 1 交叉淡化接回。 */
    fun anchorAlpha(p: Float): Float = smooth(.8f, 1f, p)

    /** 矩形是否落在窗口里（窗口尺寸未知时算可见）。 */
    fun visibleIn(r: Rect, w: Float, h: Float): Boolean =
        r.width > 0f && r.height > 0f && (w <= 0f || h <= 0f || (r.right > 0f && r.left < w && r.bottom > 0f && r.top < h))

    /** ContentScale.Fit：图在框里居中等比放下（与卡片 / 详情海报同一种缩放）。 */
    fun fitRect(imageW: Float, imageH: Float, box: Rect): Rect {
        if (imageW <= 0f || imageH <= 0f) return box
        val scale = minOf(box.width / imageW, box.height / imageH)
        val w = imageW * scale
        val h = imageH * scale
        return Rect(box.center.x - w / 2f, box.center.y - h / 2f, box.center.x + w / 2f, box.center.y + h / 2f)
    }

    /**
     * sync17-d：页面内容 0.1 → 0.45 淡入（sync17-c 是 0.2 → 0.8）。容器有了不透明底（[baseAlpha]），内容不再半透明叠在首页上；
     * 返回时倒放：容器缩到 45% 之前页面完整可见，缩到 10% 时才完全交给卡片——sync17-c 在提交弹簧上 0.8→0.2 只有约 80ms，
     * 页面在容器还很大时就没了，看起来像硬切。
     */
    const val FadeStart = .1f
    const val FadeEnd = .45f
    /** sync17-d：容器底色的透明度，进度 0 → 0.1（起飞那一刻还是卡片自己，之后容器是一张不透明的面）。 */
    const val BaseEnd = .1f
    fun baseAlpha(p: Float): Float = smooth(0f, BaseEnd, p)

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

/*
 * sync17-c：卡片 → 详情的一镜到底改成「单层容器变换」。
 *
 * 用户 2026-12-26 20:23 真机录屏（sync17-b）逐帧的四处毛病，根因都在 sync8–17-b 的写法：Compose `sharedBounds` 把
 * 卡片和详情页**各自**搬进 SharedTransitionLayout 的覆盖层，两层各有一个边界动画（卡片 RemeasureToBounds、页面
 * ScaleToBounds），再叠一个独立的进度子动画管透明度 / 圆角：
 * 1. 卡片原位先变黑块：页面透明度只在 `isTransitionActive && isMatchFound` 时才按进度算，开头这两个标志要等覆盖层
 *    第一次布局后才变 true，前几帧页面按不透明画在卡片位置——画出来的是还没解码海报的详情页（深色底 = 黑块）。
 * 2. 两层错位：ScaleToBounds 默认 Alignment.Center + FillWidth，页面按宽度缩放后比边界高，被**居中**裁切 → 内容偏上；
 *    卡片层按 RemeasureToBounds 重新排版，海报位置与页面里的海报对不上。两层边界弹簧与进度弹簧不是同一个时钟
 *    （边界动画在布局阶段才创建、首帧补偿各算各的），进度先到 1 → 转场结束 → 覆盖层撤掉，页面“跳满”。
 * 3. 返回闪大海报 / 落点偏、最后跳正：返回开头两侧重新匹配，页面透明度条件翻转，卡片层（全屏大小的海报）先露出来；
 *    卡片的目标边界取的是匹配那一刻的旧位置，主页这时刚重新组合、列表位置还没恢复，最后一帧才按真实位置放回去。
 *
 * 修法（不再用 sharedBounds；动效参数一个不改：同一个 COUI 整页弹簧 [containerSpring]、首帧补偿、圆角
 * [SharedContainerMotion.cornerPx]、页面淡入 [SharedContainerMotion.pageAlpha]、预测性返回 1:1 跟手 [ContainerGesture]）：
 * - 只有**一个**进度值（详情条目在 NavDisplay 转场里的子动画）。容器矩形 = lerp(卡片当前真实位置, 整页, 进度)，
 *   页面内容按容器宽度等比缩放、**顶边对齐**画进这个矩形并按同一圆角裁切；海报层（点按那一刻卡片上已显示的位图）
 *   在同一个绘制节点里、按同一个进度从卡片海报的位置飞到详情页海报的位置。三者同一帧算出，不可能错位。
 * - 卡片不被搬走：它一直在列表里画着，进度 0 时容器与卡片完全重合、页面透明度 0、海报层与卡片海报像素重合——起飞那一帧
 *   画面不变（没有黑洞）。返回时同理落回卡片**当前**位置（每帧向卡片节点要位置：列表滚动 / 重排 / 主页重新组合都跟得上）。
 * - 缩放只在绘制阶段做（画布变换），不改布局，不逐帧重排整页；所有逐帧量（进度、卡片位置）只在绘制阶段读。
 */

internal const val RoleCard = 0
internal const val RolePoster = 1
internal const val RoleAnchor = 2

/**
 * 卡片 / 卡片海报 / 详情海报的登记节点。挂上时登记、摘下时注销，位置只在需要时现取（[windowRect]），
 * 平时没有任何逐帧回调；卡片节点顺带记下“最近被按下的是哪一张”（只看不消费触摸）。
 */
internal class ContainerSourceNode(
    var key: String,
    var role: Int,
    var cornerRadius: Dp,
    var squircle: Boolean,
) : Modifier.Node(), PointerInputModifierNode {
    private fun table(): HashMap<String, MutableList<ContainerSourceNode>> = when (role) {
        RoleCard -> SharedContainerOrigin.sources
        RolePoster -> SharedContainerOrigin.posters
        else -> SharedContainerOrigin.anchors
    }

    override fun onAttach() {
        table().getOrPut(key) { mutableListOf() }.add(this)
    }

    override fun onDetach() {
        table()[key]?.let { list -> list.remove(this); if (list.isEmpty()) table().remove(key) }
        if (SharedContainerOrigin.lastPressed === this) SharedContainerOrigin.lastPressed = null
    }

    /** 当前在窗口里的位置（含祖先的图层位移，不裁切）；没挂上 / 还没布局时为空。 */
    fun windowRect(): Rect? {
        if (!isAttached) return null
        val coords = runCatching { requireLayoutCoordinates() }.getOrNull() ?: return null
        if (!coords.isAttached || coords.size.width <= 0 || coords.size.height <= 0) return null
        return Rect(coords.positionInWindow(), coords.size.toSize())
    }

    /** 相对 [root]（详情页根）的位置；详情海报用。 */
    fun rectIn(root: LayoutCoordinates): Rect? {
        if (!isAttached) return null
        val coords = runCatching { requireLayoutCoordinates() }.getOrNull() ?: return null
        if (!coords.isAttached || !root.isAttached) return null
        return runCatching { root.localBoundingBoxOf(coords, clipBounds = false) }.getOrNull()
    }

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (role == RoleCard && pass == PointerEventPass.Initial && pointerEvent.type == PointerEventType.Press) {
            SharedContainerOrigin.lastPressed = this
        }
    }

    override fun onCancelPointerInput() {}
}

private data class ContainerSourceElement(
    val key: String,
    val role: Int,
    val cornerRadius: Dp,
    val squircle: Boolean,
) : ModifierNodeElement<ContainerSourceNode>() {
    override fun create() = ContainerSourceNode(key, role, cornerRadius, squircle)
    override fun update(node: ContainerSourceNode) {
        if (node.key != key || node.role != role) {
            // 换键：按新键重新登记。
            node.onDetach()
            node.key = key; node.role = role
            node.onAttach()
        }
        node.cornerRadius = cornerRadius; node.squircle = squircle
    }
}

/**
 * 可一镜到底的卡片。[cornerRadius]/[squircle] 必须与卡片自己的外形一致（COUI Card 默认 CardDefaults.CornerRadius 20dp 平滑圆角）。
 * sync17-c 起每张卡都挂一个只登记不绘制的节点（以前只给被点中的那张挂 sharedBounds，要多等一帧才能导航）。
 */
internal fun Modifier.sharedContainerSource(
    key: String,
    cornerRadius: Dp = CardDefaults.CornerRadius,
    squircle: Boolean = true,
): Modifier = this.then(ContainerSourceElement(key, RoleCard, cornerRadius, squircle))

/** 卡片里的海报（海报层从这里起飞 / 落回）。[cornerRadius] = 海报自己的圆角（DramaPosterShape 14dp；顶到卡片边的填 0）。 */
internal fun Modifier.sharedPosterSource(key: String, cornerRadius: Dp = 14.dp): Modifier =
    this.then(ContainerSourceElement(key, RolePoster, cornerRadius, true))

/**
 * 详情页里的海报：海报层的落点。转场中海报层在画时它自己按 [SharedContainerMotion.anchorAlpha] 隐去
 * （同一张图不画两遍），落定前 20% 两者在同一位置交叉淡化。透明度只在图层阶段读。
 */
internal fun Modifier.sharedPosterTarget(key: String, cornerRadius: Dp = 14.dp): Modifier =
    this.then(ContainerSourceElement(key, RoleAnchor, cornerRadius, true))
        .graphicsLayer { alpha = SharedContainerOrigin.anchorAlpha(key) }

internal fun SharedContainerOrigin.anchorAlpha(key: String): Float {
    if (armedKey != key || armedPoster == null) return 1f
    // sync17-d4：海报层不再飞到详情海报上，详情海报始终显示。
    return 1f
}

/** 窗口内可见的那张卡（优先最近被按下的那张）。 */
internal fun SharedContainerOrigin.pickSource(key: String): ContainerSourceNode? {
    val candidates = sources[key]?.filter { it.isAttached } ?: return null
    val pressed = lastPressed?.takeIf { it in candidates && it.windowRect() != null }
    if (pressed != null) return pressed
    // sync17-d4：同一部剧在屏幕上有多张卡（继续追剧、排行、别的分页）时，取和点按那张同尺寸、离它最近的可见卡，
    // 不再取第一张可见的（返回落点偏一行、最后一帧跳正的推断根因）。
    val ref = lastCardRect
    val visible = candidates.mapNotNull { node -> node.windowRect()?.takeIf { SharedContainerMotion.visibleIn(it, containerW, containerH) }?.let { node to it } }
    if (ref == null) return visible.firstOrNull()?.first
    return visible.minByOrNull { (_, r) ->
        kotlin.math.abs(r.width - ref.width) * 4f + kotlin.math.abs(r.height - ref.height) * 4f +
            kotlin.math.abs(r.center.x - ref.center.x) + kotlin.math.abs(r.center.y - ref.center.y)
    }?.first
}

/** 卡片 [card] 里的那张海报。 */
internal fun SharedContainerOrigin.pickPoster(key: String, card: Rect?): ContainerSourceNode? {
    val candidates = posters[key]?.filter { it.isAttached } ?: return null
    if (card == null) return null
    return candidates.firstOrNull { node -> node.windowRect()?.let { card.contains(it.center) } == true }
}

/** 点卡片那一刻：登记卡片、卡片海报、它们的位置和已经显示着的海报位图。 */
internal fun SharedContainerOrigin.armFrom(key: String, poster: () -> androidx.compose.ui.graphics.ImageBitmap?) {
    arm(key)
    val card = pickSource(key)
    if (card == null || card.windowRect() == null) {
        // 屏幕上找不到这张卡（不该发生）：不做一镜到底，走 COUI 默认推入。
        disarmContainer()
        return
    }
    armedSource = card
    armedShape = (card?.cornerRadius ?: CardDefaults.CornerRadius) to (card?.squircle ?: true)
    lastCardRect = card?.windowRect()
    val posterNode = pickPoster(key, lastCardRect)
    armedPosterNode = posterNode
    val posterRect = posterNode?.windowRect()
    lastPosterRect = posterRect
    posterOffsetInCard = if (posterRect != null && lastCardRect != null) posterRect.translate(-lastCardRect!!.topLeft) else null
    armedPosterCorner = posterNode?.cornerRadius ?: 0.dp
    armedPoster = if (posterNode != null) runCatching(poster).getOrNull() else null
}

internal fun SharedContainerOrigin.disarmContainer() {
    armedKey = null
    armedSource = null
    armedPosterNode = null
    lastCardRect = null
    lastPosterRect = null
    posterOffsetInCard = null
    armedPoster = null
}

/** 卡片此刻在窗口里的位置（每帧现取；卡片暂时不在组合里时用最后一次的位置）。 */
internal fun SharedContainerOrigin.cardRectNow(key: String): Rect? {
    val node = armedSource?.takeIf { it.isAttached && it.key == key } ?: pickSource(key)?.also { armedSource = it }
    node?.windowRect()?.let { lastCardRect = it }
    return lastCardRect
}

/** 卡片海报此刻在窗口里的位置。 */
internal fun SharedContainerOrigin.posterRectNow(key: String, card: Rect?): Rect? {
    val node = armedPosterNode?.takeIf { it.isAttached && it.key == key }
        ?: pickPoster(key, card)?.also { armedPosterNode = it }
    val live = node?.windowRect()
    if (live != null) {
        lastPosterRect = live
        if (card != null) posterOffsetInCard = live.translate(-card.topLeft)
        return live
    }
    val offset = posterOffsetInCard
    return if (offset != null && card != null) offset.translate(card.topLeft) else lastPosterRect
}

/** 目标页面的根（详情页）：同一时刻只有一页，开销固定。 */
@Composable
internal fun Modifier.sharedContainerTarget(key: String): Modifier {
    // sync17-d2：只在第一次组合时判断是否由卡片打开；返回途中又点了别的卡（重新登记）时，正在退出的这一页保持自己的变换，
    // 不会突然恢复成整页画在首页上。
    val armed = remember(key) { SharedContainerOrigin.armedKey == key }
    if (!armed) return this
    // 页面第一次组合：这一次打开用一份新的首帧补偿。
    remember(key) {
        val prev = SharedContainerOrigin.openLag
        if (prev.decided) SharedContainerOrigin.lastMeasuredLag = prev.measuredNanos
        SharedContainerOrigin.openLag = FirstFrameLag(SharedContainerMotion.reserveFor(SharedContainerOrigin.lastMeasuredLag))
        Unit
    }
    // 页面离开组合（返回落定 / 被下一页替换）：这次一镜到底结束，清掉登记，免得之后从别处进同一部剧时沿用旧卡位。
    DisposableEffect(key) { onDispose { if (SharedContainerOrigin.armedKey == key) SharedContainerOrigin.disarmContainer() } }
    return containerTransform(key)
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun Modifier.containerTransform(key: String): Modifier {
    val animated = LocalNavAnimatedContentScope.current
    // sync13：屏幕圆角与窗口尺寸（组合时读一次，绘制阶段用）。
    val density = LocalDensity.current
    SharedContainerOrigin.screenCornerPx = with(density) { getRoundedCorner().toPx() }
    val window = LocalWindowInfo.current.containerSize
    SharedContainerOrigin.containerW = window.width.toFloat()
    SharedContainerOrigin.containerH = window.height.toFloat()
    // 组合阶段注册到 NavDisplay 转场里的进度子动画（见 containerTransformMetadata 的根因说明）。
    // 打开（PreEnter → Visible）用带首帧补偿的弹簧，其余（返回、中途掉头）用同一弹簧、不补偿。
    val lag = SharedContainerOrigin.openLag
    val progress = animated.transition.animateFloat(
        transitionSpec = {
            val opening = initialState == EnterExitState.PreEnter && targetState == EnterExitState.Visible
            containerSpring(ProgressThreshold, if (opening) lag else null)
        },
        label = "shared container progress",
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    SharedContainerOrigin.progress = progress
    DisposableEffect(progress) { onDispose { if (SharedContainerOrigin.progress === progress) SharedContainerOrigin.progress = null } }
    // sync14：预测性返回 1:1 跟手（ContainerGesture.kt）。只在转场边界（落定 / 离开）重组两次，不逐帧。
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    val root = remember(animated.transition) {
        var t: Transition<*> = animated.transition
        while (true) t = t.parentTransition ?: break
        t
    }
    ContainerGesture.inProgress = { dispatcher?.transitionState?.value is NavigationEventTransitionState.InProgress }
    ContainerGesture.rootTotalNanos = { root.totalDurationNanos }
    ContainerGesture.gestureProgress = {
        (dispatcher?.transitionState?.value as? NavigationEventTransitionState.InProgress)?.latestEvent?.progress ?: 0f
    }
    val t = animated.transition
    val settledAt = if (t.currentState == t.targetState) t.currentState else null
    LaunchedEffect(settledAt) {
        if (settledAt != null) ContainerGesture.settle(if (settledAt == EnterExitState.Visible) 1f else 0f)
    }
    DisposableEffect(Unit) { onDispose { ContainerGesture.reset(); SharedContainerOrigin.exitPassThrough = false } }
    // sync17-d2：返回进行中（目标是 PostExit、还没落定）放开 NavDisplay 的整页拦截，命中区收成容器矩形。
    val exiting = t.targetState == EnterExitState.PostExit && t.currentState != t.targetState
    SideEffect { SharedContainerOrigin.exitPassThrough = exiting }

    val holder = remember { ContainerDrawCache() }
    holder.squircle = isSquircleEnabled()
    return this
        // sync17-d2：返回途中图层裁切到上一帧容器矩形（绘制本来就裁在这个矩形里，画面不变）——命中测试也随之只在
        // 可见容器内，容器外的点按落到首页卡片上，可以立即打开下一部（NavDisplay 从当前值接着转向）。
        .graphicsLayer {
            alpha = SharedContainerMotion.containerAlpha(progress.value)
            ContainerGesture.backScale() // 手势缩放变化时也更新裁切
            val hit = holder.hitRect
            if (exiting && hit != null) {
                clip = true
                shape = RectShape(hit)
            } else {
                clip = false
            }
        }
        .onPlaced { holder.page = it }
        .drawWithContent { drawContainer(key, progress.value, holder) }
        // sync17-d3：容器内容始终不透明（用户：打开时文字、选集圆点发淡、透出首页）。不再按 pageAlpha 淡入，
        // 卡片 → 页面的过渡由不透明底 + 海报层交接完成。
}

/** 绘制阶段复用的对象（不逐帧分配）。 */
private class ContainerDrawCache {
    var page: LayoutCoordinates? = null
    /** 组合时读的 COUI 超椭圆开关（@Composable，不能在绘制阶段读）。 */
    var squircle: Boolean = false
    val clip = Path()
    val faceClip = Path()
    /** sync17-d2：上一帧容器矩形（页面本地坐标），返回途中作为命中区。 */
    var hitRect: Rect? = null
}

/** sync17-d2：页面本地坐标里的一个矩形（图层裁切 / 命中区用）。 */
private class RectShape(private val r: Rect) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density,
    ): androidx.compose.ui.graphics.Outline = androidx.compose.ui.graphics.Outline.Rectangle(r)
}

private fun ContentDrawScope.drawContainer(key: String, p: Float, cache: ContainerDrawCache) {
    val page = cache.page
    val bs = ContainerGesture.backScale()
    if ((p >= 1f && bs >= 1f) || page == null || !page.isAttached) {
        cache.hitRect = null
        drawContent()
        return
    }
    val origin = page.positionInWindow()
    val w = size.width
    val h = size.height
    // sync17-d2：窗口坐标 → 页面本地坐标用 windowToLocal（含 NavDisplay 预测性返回给整页加的缩放 / 位移）。
    // 以前只减 positionInWindow，返回手势里页面被 COUI 缩小时卡片矩形没按缩放换算，落点偏大、偏右下，最后一帧跳回卡片。
    val card = SharedContainerOrigin.cardRectNow(key)?.let { page.toLocalRect(it) }
    if (card == null) {
        // 找不到卡片（不该发生）：不做几何变换，页面只按进度淡入淡出，不会隐形也不会闪。
        drawContent()
        return
    }
    // sync17-d4：返回手势中的整页 = 预测性返回缩小后的整页（居中、跟手）；松手后从它继续收向卡片。
    val full = Rect(w * (1f - bs) / 2f, h * (1f - bs) / 2f, w * (1f + bs) / 2f, h * (1f + bs) / 2f)
    val r = SharedContainerMotion.lerpRect(card, full, p)
    cache.hitRect = r
    val s = (r.width / w).coerceAtLeast(1e-3f)
    val corner = SharedContainerMotion.cornerPx(
        cardPx = SharedContainerOrigin.armedShape.first.toPx(),
        screenPx = SharedContainerOrigin.screenCornerPx,
        progress = p,
        minInsetPx = SharedContainerMotion.minInset(r, w, h),
    )
    val squircleOn = SharedContainerOrigin.armedShape.second && cache.squircle
    cache.clip.reset()
    cache.clip.addSquircleRect(r, corner, COUIRoundCorner.Normal.Weight, squircleEnabled = squircleOn)
    clipPath(cache.clip) {
        // sync17-d：不透明底（详情页底色），页面内容画在它上面，首页不再透出来。
        val base = SharedContainerOrigin.containerBase
        if (base.isSpecified) drawRect(base, topLeft = r.topLeft, size = r.size)
        // 页面：按容器宽度等比缩放、顶边对齐（海报 / 标题在顶部，和卡片海报同一侧），只在画布上变换，不重排。
        withTransform({
            translate(r.left, r.top)
            scale(s, s, pivot = Offset.Zero)
        }) { this@drawContainer.drawContent() }
        drawPosterFace(key, p, r, s, card, origin, page, cache)
    }
}

/** 海报层：点按那一刻卡片上的位图，从卡片海报的位置飞到详情页海报（随页面缩放后）的位置。 */
private fun DrawScope.drawPosterFace(
    key: String, p: Float, r: Rect, s: Float, card: Rect, origin: Offset, page: LayoutCoordinates, cache: ContainerDrawCache,
) {
    // sync17-d2：返回途中又点了别的卡，登记的海报已换成新卡的，这一页不再画海报层。
    if (SharedContainerOrigin.armedKey != key) return
    val bitmap = SharedContainerOrigin.armedPoster ?: return
    val alpha = SharedContainerMotion.faceAlpha(p)
    if (alpha <= 0f) return
    val cardWindow = SharedContainerOrigin.cardRectNow(key) ?: return
    val from = SharedContainerOrigin.posterRectNow(key, cardWindow)?.let { page.toLocalRect(it) } ?: return
    // sync17-d4（CapyPlayer 参照）：海报层不再从卡片飞到详情海报，而是固定在“卡片海报在卡片里的相对位置”，随容器一起
    // 缩放——容器收到卡片附近时内容交叉淡变成卡片海报，落在卡片上；打开时反过来由海报淡到详情整页。
    // sync17-d6：海报层与页面内容用同一个**等比**缩放（只按宽度）。以前 x 按 r.width/cw、y 按 r.height/ch 分别缩放，
    // 容器从卡片比例插值到整页比例的中段，纵向倍率远大于横向，海报被拉高拉大、偏到卡片左下（真机录屏 sync17-d4 0:05.3、0:12.2）。
    val cw = card.width.coerceAtLeast(1f)
    val k = r.width / cw
    val face = Rect(
        r.left + (from.left - card.left) * k,
        r.top + (from.top - card.top) * k,
        r.left + (from.right - card.left) * k,
        r.top + (from.bottom - card.top) * k,
    )
    val corner = SharedContainerOrigin.armedPosterCorner.toPx() * k
    val dst = SharedContainerMotion.fitRect(bitmap.width.toFloat(), bitmap.height.toFloat(), face)
    cache.faceClip.reset()
    cache.faceClip.addSquircleRect(face, corner, COUIRoundCorner.Normal.Weight, squircleEnabled = cache.squircle)
    clipPath(cache.faceClip) {
        drawImage(
            image = bitmap,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(bitmap.width, bitmap.height),
            dstOffset = IntOffset(dst.left.roundToInt(), dst.top.roundToInt()),
            dstSize = IntSize(dst.width.roundToInt().coerceAtLeast(1), dst.height.roundToInt().coerceAtLeast(1)),
            alpha = alpha,
            filterQuality = FilterQuality.Medium,
        )
    }
}

/** 点卡片进详情：先记下这张卡（位置、外形、已显示的海报），再走原来的 openDrama。 */
internal fun HongguoViewModel.openDramaShared(card: DramaCard) {
    PlayerLaunchOrigin.disarm()
    val key = dramaSharedKey(card.id)
    ++SharedContainerOrigin.openToken
    // sync17-c：卡片节点平时就登记着，位置现取——不用再像 sync10 那样等它挂上 sharedBounds、多等一帧才导航。
    val app = getApplication<android.app.Application>()
    SharedContainerOrigin.armFrom(key) { PosterColors.memoryBitmap(app, card.cover)?.asImageBitmap() }
    openDrama(card)
}

/**
 * d13（用户「为什么动漫源的地方没有一镜到底动画」）：动漫 / 影视详情是一个 tab 页（ANIME_DETAIL / VOD_DETAIL），
 * 同一页每次换内容，所以共享键按页算（[pluginSharedKey]）；页面里所有可点的海报 / 继续观看卡都用这个键登记
 * （[LocalPluginSharedKey]），点中哪张由 [ContainerSourceNode] 记下的「最近被按下的那张」决定，返回落回同一张。
 * 其余（容器变换、海报层、预测性返回）与短剧 openDramaShared 完全同一套。
 */
internal fun pluginSharedKey(tab: AppTab): String = "plugin_${tab.name}"

internal val LocalPluginSharedKey = androidx.compose.runtime.staticCompositionLocalOf<String?> { null }

/** 轮播大图这类贴边、无圆角的源（同 CardsScreens 轮播的写法）。 */
internal fun sharedContainerSourceModifier(key: String): Modifier = Modifier.sharedContainerSource(key, cornerRadius = 0.dp, squircle = false)

internal val PluginSharedTabs = setOf(AppTab.ANIME_DETAIL, AppTab.VOD_DETAIL, AppTab.REC_DETAIL)

internal fun HongguoViewModel.openPluginShared(tab: AppTab, cover: String?) {
    PlayerLaunchOrigin.disarm()
    ++SharedContainerOrigin.openToken
    val app = getApplication<android.app.Application>()
    SharedContainerOrigin.armFrom(pluginSharedKey(tab)) {
        cover?.takeIf { it.isNotBlank() }?.let { PosterColors.memoryBitmap(app, it)?.asImageBitmap() }
    }
    selectTab(tab)
}

/** 收藏 / 观看历史 / 片单条目：没有续播点时进详情（一镜到底）；有续播点时照旧直接进播放器。 */
internal fun HongguoViewModel.openLibraryShared(entry: LibraryEntry) {
    // 没有续播点：进详情页（卡片 → 详情的一镜到底）。有续播点：直接进播放器——sync9（方案 a）起走黑容器带海报的
    // 一镜到底（PlayerLaunch.kt），卡片点击时已登记锚点；起播逻辑（openLibrary）不变、照样立即开始。
    if (state.value.libraryResumeFor(entry.card.id) == null) {
        PlayerLaunchOrigin.disarm()
        val app = getApplication<android.app.Application>()
        SharedContainerOrigin.armFrom(dramaSharedKey(entry.card.id)) { PosterColors.memoryBitmap(app, entry.card.cover)?.asImageBitmap() }
    } else {
        PlayerLaunchOrigin.armOffered(entry.card.id)
    }
    openLibrary(entry)
}


/** sync17-d2：窗口矩形换到 [this] 的本地坐标（两个角分别换算，含图层缩放）。 */
private fun LayoutCoordinates.toLocalRect(r: Rect): Rect {
    val a = windowToLocal(r.topLeft)
    val b = windowToLocal(r.bottomRight)
    return Rect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
}
