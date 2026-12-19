package com.hongguo.android

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
 * 目前没有容器变换的示例页；时长与曲线取 COUI 17 自己的翻页规格（coui-navigation3-ui
 * COUIPageTransition：350ms，coui_open_slide_enter / coui_close_slide_exit 插值器），不另造曲线。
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

    fun arm(key: String) {
        armedKey = key
    }

    /** 这张卡还没挂上共享边界（第一次点它）：要先等它挂上、布局一帧再导航。 */
    /** 每次点卡片递增；推迟的导航只在期间没有更新的点按时执行（连点不会打开两次）。 */
    var openToken = 0

    fun needsArmFrame(key: String): Boolean = armedKey != key
}

internal fun dramaSharedKey(id: String) = "drama_$id"

// COUIPageTransition（coui-navigation3-ui androidx/navigation3/animation/NavTransitionEasing.kt，库内 internal，
// 这里照抄数值）：每段 350ms；推入用 OpenEnter，返回用 CloseExit；淡化用 coui_ease（DimEasing）。
private val OpenEasing = CubicBezierEasing(0.3f, 0.1f, 0.3f, 1f)
private val CloseEasing = CubicBezierEasing(0.25f, 0.1f, 0.3f, 1f)
private val FadeEasing = CubicBezierEasing(0.33f, 0f, 0.67f, 1f)
private const val DurationMillis = 350
private const val HalfMillis = DurationMillis / 2

/**
 * 详情页条目的转场元数据。sync9：页面层面不再自己淡入/淡出（sync8 的页面淡入 175ms + 共享元素淡入 350ms
 * 叠在一起，中途卡片与页面半透明互相透出），全部交给 sharedBounds：页面条目进出都 KeepUntilTransitionsFinished，
 * 保证共享元素动画跑完前两页都在。被盖住的页面照 COUI 默认压暗（NavDisplayTransitionEffects.dimAmount 0.5）。
 * 打断与预测性返回：NavDisplay 用 SeekableTransitionState 驱动同一个 Transition（NavDisplay.kt 455–760：
 * 手势中 seekTo、松手临界阻尼弹簧 400/450、半路返回 animateTo 反向），这里所有子动画（边界、圆角、淡化）都挂在
 * 这个 Transition 上，所以拖动时逐帧跟手、中途松手/反向都从当前值继续，不跳、不重启。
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
 * （COUI Card 默认 CardDefaults.CornerRadius 20dp 平滑圆角；sync8 一律按 16dp 圆角裁，与 20dp 卡片对不上，
 * 起飞/落回那一帧圆角会跳）。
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
    val origin = SharedContainerOrigin.armedShape
    return sharedContainer(key, isPage = true, cornerRadius = origin.first, squircle = origin.second)
}

/**
 * 一镜到底的圆角：在“完全是卡片”时等于卡片圆角，“完全是页面”时为 0，中间按同一个导航 Transition 插值。
 * 卡片一侧：可见（停在列表里）= 卡片圆角，被盖住 = 0；页面一侧反过来。两侧同曲线、同进度，任一时刻圆角相同。
 */
internal fun sharedCornerRadius(isPage: Boolean, visible: Boolean, cardRadius: Dp): Dp =
    if (isPage == visible) 0.dp else cardRadius

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Modifier.sharedContainer(key: String, isPage: Boolean, cornerRadius: Dp, squircle: Boolean): Modifier {
    val scope = LocalSharedTransitionScope.current ?: return this
    val animated = LocalNavAnimatedContentScope.current
    if (!isPage) SharedContainerOrigin.armedShape = cornerRadius to squircle
    val squircleOn = squircle && isSquircleEnabled()
    val radius = animated.transition.animateDp(
        transitionSpec = {
            val opening = if (isPage) targetState == EnterExitState.Visible else targetState != EnterExitState.Visible
            tween(DurationMillis, easing = if (opening) OpenEasing else CloseEasing)
        },
        label = "shared container corner",
    ) { state -> sharedCornerRadius(isPage, state == EnterExitState.Visible, cornerRadius) }
    val clip = remember(squircleOn) { AnimatedCornerClip({ radius.value }, squircleOn) }
    return with(scope) {
        this@sharedContainer.sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = animated,
            // 内容淡入时机（sync9）：页面叠在卡片之上（zIndexInOverlay 1），推入时在前半程（175ms）淡入、后半程只剩
            // 放大；返回时页面先保持不透明地缩回，后半程才淡出露出卡片——落回原位时看到的就是卡片本身。
            // 卡片一侧始终不透明垫底，所以任一时刻边界框内都不会透出背后的列表（不再有半透明重影）。
            enter = if (isPage) fadeIn(tween(HalfMillis, easing = FadeEasing)) else EnterTransition.None,
            exit = if (isPage) fadeOut(tween(HalfMillis, delayMillis = HalfMillis, easing = FadeEasing)) else ExitTransition.None,
            boundsTransform = { initial, target ->
                val opening = target.width * target.height >= initial.width * initial.height
                tween(DurationMillis, easing = if (opening) OpenEasing else CloseEasing)
            },
            // ScaleToBounds：页面只按最终尺寸量一次、过程中缩放，不每帧重排整页（同效果更省）。
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(),
            zIndexInOverlay = if (isPage) 1f else 0f,
            clipInOverlayDuringTransition = clip,
        )
    }
}

/** 随导航进度变化的圆角裁剪：每帧只在绘制阶段读圆角，不触发重组。 */
@OptIn(ExperimentalSharedTransitionApi::class)
private class AnimatedCornerClip(
    private val radius: () -> Dp,
    private val squircle: Boolean,
) : SharedTransitionScope.OverlayClip {
    private val path = Path()
    override fun getClipPath(
        sharedContentState: SharedTransitionScope.SharedContentState,
        bounds: Rect,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Path {
        path.reset()
        val r = with(density) { radius().toPx() }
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
