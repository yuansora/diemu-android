package com.hongguo.android

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorizedFiniteAnimationSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.IntSize
import com.hongguo.android.ui.AppMotion
import io.github.suqi8.coui.kmp.anim.couiSpring
import kotlin.math.abs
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
 * sync11 起改用与关于页更新卡同一个 COUI 弹簧 couiSpring(0.3, 0)（用户真机对比后选定），见 [boundsSpring]。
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

    /** sync11：被点中卡片与目标页面的布局尺寸（px）。圆角、页面透明度都由“当前边界在两者之间走到哪”推出来。 */
    var cardSize: IntSize = IntSize.Zero
    var pageSize: IntSize = IntSize.Zero

    /** sync11：页面一侧的透明度（由边界进度推出，见 [SharedContainerMotion.pageAlpha]）。只在图层阶段读。 */
    val pageAlpha = mutableFloatStateOf(1f)

    fun arm(key: String) {
        armedKey = key
    }

    /** 每次点卡片递增；推迟的导航只在期间没有更新的点按时执行（连点不会打开两次）。 */
    var openToken = 0

    /** 这张卡还没挂上共享边界（第一次点它）：要先等它挂上、布局一帧再导航。 */
    fun needsArmFrame(key: String): Boolean = armedKey != key

    // ---- sync11：首帧补偿（详情页首帧组合吃掉弹簧开头） ----
    private var pageComposeAt = 0L
    private var lagFrozenAt = 0L
    private var lagNanos = 0L

    /** 目标页第一次组合时调用（组合阶段，同一帧里重活之前）。 */
    fun markPageCompose(now: Long = System.nanoTime()) {
        pageComposeAt = now
        lagFrozenAt = 0L
        lagNanos = 0L
    }

    /**
     * 推入时边界弹簧要推迟多久起步：= 页面首帧在组合 + 测量上已经花掉的时间（boundsTransform 在这一帧的放置阶段被调用）。
     * 同一帧里多次询问（源与目标各问一次）返回同一个值；过了这一帧就作废，之后的重定向 / 返回 / 预测性返回一律不推迟。
     */
    fun openDelayNanos(now: Long = System.nanoTime()): Long {
        if (pageComposeAt == 0L) return 0L
        if (lagFrozenAt == 0L) {
            lagFrozenAt = now
            lagNanos = SharedContainerMotion.compensation(now - pageComposeAt)
        }
        if (now - lagFrozenAt > SharedContainerMotion.SameFrameNanos) {
            pageComposeAt = 0L
            return 0L
        }
        return lagNanos
    }
}

/** sync11：一镜到底的弹簧与由边界推出的派生量（纯函数，便于单测）。 */
internal object SharedContainerMotion {
    /** 只有首帧明显超时（> 约 1.5 帧）才补偿；正常一帧不动。 */
    const val MinCompensationNanos = 24_000_000L
    /** 补偿上限：再慢也最多推迟这么久起步（避免异常值让卡片停太久）。 */
    const val MaxCompensationNanos = 400_000_000L
    const val SameFrameNanos = 50_000_000L

    fun compensation(lag: Long): Long = if (lag < MinCompensationNanos) 0L else lag.coerceAtMost(MaxCompensationNanos)

    /** 0 = 完全是卡片，1 = 完全是页面：当前边界在卡片尺寸与页面尺寸之间的位置（宽高取变化更大的一维）。 */
    fun progress(bounds: Size, card: IntSize, page: IntSize): Float {
        val dw = page.width - card.width
        val dh = page.height - card.height
        return if (abs(dw) >= abs(dh)) {
            if (abs(dw) < 1) 1f else ((bounds.width - card.width) / dw).coerceIn(0f, 1f)
        } else {
            ((bounds.height - card.height) / dh).coerceIn(0f, 1f)
        }
    }

    /** 圆角：卡片圆角 → 0，随边界进度线性；两侧共用同一边界，任一时刻圆角相同。 */
    fun cornerRadius(card: Dp, progress: Float): Dp = card * (1f - progress.coerceIn(0f, 1f))

    /**
     * 页面透明度：边界走完前一半时淡入到 1；返回时页面先不透明地缩，后一半才淡出露出卡片（与 sync9 的时机一致，
     * 只是改由边界进度驱动——推入、返回、中途掉头都是同一个函数，不会脱节）。
     */
    fun pageAlpha(progress: Float): Float = (progress * 2f).coerceIn(0f, 1f)
}

internal fun dramaSharedKey(id: String) = "drama_$id"

/**
 * sync11：一镜到底改用与关于页更新卡同一个 COUI 弹簧（[AppMotion.springSpec] = couiSpring(response 0.3, bounce 0)，
 * 临界阻尼，被打断时带着当前速度转向）。用户 2026-12-20 真机对比后觉得更新卡的弹簧更流畅。
 * 依据：coui-ui anim/COUISpringEasing.kt `couiSpring`（COUISpringForce：stiffness (2π/response)²、damping 1 − bounce）。
 */
private fun boundsSpring(delayNanos: Long): FiniteAnimationSpec<Rect> {
    val spring = couiSpring<Rect>(response = AppMotion.SpringResponse, bounce = AppMotion.SpringBounce, visibilityThreshold = Rect.VisibilityThreshold)
    return if (delayNanos > 0L) DelayedSpec(delayNanos, spring) else spring
}

/**
 * 推迟起步的包装：前 [delayNanos] 停在起点，之后就是原弹簧。纯时间函数、无内部状态，可被 seek。
 * 用途见 [SharedContainerOrigin.openDelayNanos]：详情页首帧组合偏重时，Transition 的第二帧播放时间会一下跳过一两百毫秒，
 * 弹簧开头位移最大，被跳过就等于“直接到位”；推迟同样时长起步，弹簧从第一帧就完整播放。
 */
internal class DelayedSpec<T>(private val delayNanos: Long, private val spec: FiniteAnimationSpec<T>) : FiniteAnimationSpec<T> {
    override fun <V : AnimationVector> vectorize(converter: TwoWayConverter<T, V>): VectorizedFiniteAnimationSpec<V> =
        DelayedVectorizedSpec(delayNanos, spec.vectorize(converter))
}

internal class DelayedVectorizedSpec<V : AnimationVector>(
    private val delayNanos: Long,
    private val inner: VectorizedFiniteAnimationSpec<V>,
) : VectorizedFiniteAnimationSpec<V> {
    override fun getValueFromNanos(playTimeNanos: Long, initialValue: V, targetValue: V, initialVelocity: V): V =
        if (playTimeNanos < delayNanos) initialValue
        else inner.getValueFromNanos(playTimeNanos - delayNanos, initialValue, targetValue, initialVelocity)

    override fun getVelocityFromNanos(playTimeNanos: Long, initialValue: V, targetValue: V, initialVelocity: V): V =
        if (playTimeNanos < delayNanos) initialVelocity
        else inner.getVelocityFromNanos(playTimeNanos - delayNanos, initialValue, targetValue, initialVelocity)

    override fun getDurationNanos(initialValue: V, targetValue: V, initialVelocity: V): Long =
        delayNanos + inner.getDurationNanos(initialValue, targetValue, initialVelocity)
}

/**
 * 详情页条目的转场元数据。页面层面不自己淡入/淡出、不滑动：页面条目进出都 KeepUntilTransitionsFinished，
 * 保证共享元素动画跑完前两页都在。NavDisplay 普通推入/返回调用 transitionState.animateTo(scene) 时不带规格
 * （NavDisplay.kt 673），于是整段转场就按各子动画自己的规格播——这里唯一的子动画是共享边界的弹簧，
 * 所以一镜到底整段都是 COUI 弹簧，没有残留的 350ms 补间。预测性返回仍由 NavDisplay 的 SeekableTransitionState 跟手，
 * 松手提交 400 / 取消 450（NavDisplay.kt 650–700），与其他页面一致。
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
    return onPlaced { SharedContainerOrigin.cardSize = it.size }
        .sharedContainer(key, isPage = false, cornerRadius = cornerRadius, squircle = squircle)
}

/** 目标页面的根（详情页）：同一时刻只有一页，开销固定。 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.sharedContainerTarget(key: String): Modifier {
    if (SharedContainerOrigin.armedKey != key) return this
    // 页面第一次组合：记下时刻，供首帧补偿用（同一帧稍后的 boundsTransform 读）。
    remember(key) { SharedContainerOrigin.markPageCompose(); Unit }
    val origin = SharedContainerOrigin.armedShape
    return onPlaced { SharedContainerOrigin.pageSize = it.size }
        .sharedContainer(key, isPage = true, cornerRadius = origin.first, squircle = origin.second)
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Modifier.sharedContainer(key: String, isPage: Boolean, cornerRadius: Dp, squircle: Boolean): Modifier {
    val scope = LocalSharedTransitionScope.current ?: return this
    val animated = LocalNavAnimatedContentScope.current
    if (!isPage) SharedContainerOrigin.armedShape = cornerRadius to squircle
    val squircleOn = squircle && isSquircleEnabled()
    val clip = remember(squircleOn, cornerRadius, isPage) { AnimatedCornerClip(cornerRadius, squircleOn, isPage) }
    return with(scope) {
        val state = rememberSharedContentState(key)
        this@sharedContainer.sharedBounds(
            sharedContentState = state,
            animatedVisibilityScope = animated,
            // sync11：内容淡化不再是独立的补间，改由边界进度推出（见 AnimatedCornerClip / pageAlpha）。
            enter = EnterTransition.None,
            exit = ExitTransition.None,
            boundsTransform = { initial, target ->
                val opening = target.width * target.height >= initial.width * initial.height
                boundsSpring(if (opening) SharedContainerOrigin.openDelayNanos() else 0L)
            },
            // ScaleToBounds：页面只按最终尺寸量一次、过程中缩放，不每帧重排整页（同效果更省）。
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(),
            zIndexInOverlay = if (isPage) 1f else 0f,
            clipInOverlayDuringTransition = clip,
        ).then(
            if (isPage) Modifier.graphicsLayer {
                // 只在共享转场进行中、且两侧确实匹配上时才用派生透明度；匹配失败就照常不透明，不会出现“页面隐形”。
                alpha = if (scope.isTransitionActive && state.isMatchFound) SharedContainerOrigin.pageAlpha.floatValue else 1f
            } else Modifier,
        )
    }
}

/**
 * 随边界进度变化的圆角裁剪。[getClipPath] 每帧拿到的就是当前的共享边界：由它推出进度 → 圆角（两侧相同）；
 * 页面一侧顺便写出透明度（只在图层阶段被读，下一帧生效，不触发重组）。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
private class AnimatedCornerClip(
    private val cardRadius: Dp,
    private val squircle: Boolean,
    private val isPage: Boolean,
) : SharedTransitionScope.OverlayClip {
    private val path = Path()
    override fun getClipPath(
        sharedContentState: SharedTransitionScope.SharedContentState,
        bounds: Rect,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Path {
        val p = SharedContainerMotion.progress(bounds.size, SharedContainerOrigin.cardSize, SharedContainerOrigin.pageSize)
        if (isPage) SharedContainerOrigin.pageAlpha.floatValue = SharedContainerMotion.pageAlpha(p)
        path.reset()
        val r = with(density) { SharedContainerMotion.cornerRadius(cardRadius, p).toPx() }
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
