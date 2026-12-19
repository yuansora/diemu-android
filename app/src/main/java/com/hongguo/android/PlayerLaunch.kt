package com.hongguo.android

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.anim.couiSpring
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.squircle.addSquircleRect
import io.github.suqi8.coui.kmp.squircle.isSquircleEnabled
import io.github.suqi8.coui.kmp.theme.COUIRoundCorner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * sync9（用户 22:53 定的方案 a）：「继续追剧」/ 有续播点的片库条目 → 播放页 的一镜到底。
 *
 * 点卡片的同一帧：ViewModel 照旧立即开始取详情、起播（openLibrary → openDramaInternal → startEpisode，一行没改），
 * 同时一个黑色容器带着该剧海报从卡片的位置、圆角变换到全屏；变换到位后播放器整页淡入盖上。播放器从一开始就已
 * 组合、在准备 / 起播（alpha 0），ExoPlayer 与它的 SurfaceView 完全不参与变换（不缩放、不换 TextureView），
 * 首帧先到也只是在透明层下面画好，等容器到位再一起淡出来。返回反过来：播放器淡出，同时容器带海报缩回卡片
 * 当前所在的位置（卡片若因观看历史重排而移动，跟随它的实时位置）。
 *
 * sync11 更新：推入 / 收起改为 COUI 弹簧 couiSpring(0.3, 0)（见 launchSpring），下面关于 350ms 补间的描述是 sync9 的历史。
 * 原：动效全部取 COUI 页面切换规格（coui-navigation3-ui androidx/navigation3/animation/NavTransitionEasing.kt
 * `COUIPageTransition`，库内 internal，这里照抄数值）：推入 350ms OpenEnter (0.3,0.1,0.3,1)，返回 350ms
 * CloseExit (0.25,0.1,0.3,1)；预测性返回照 NavDisplay.kt 的做法——手势中逐帧跟手（进度 = CloseExit 曲线
 * 上的位置），松手提交用临界阻尼弹簧 stiffness 400、取消用 450（GESTURE_COMMIT / CANCEL_STIFFNESS）。
 * 进度是一个 Animatable：任何时候改目标都从当前值、当前速度接着走（并行、可打断，不跳、不重启）。
 */
internal object PlayerLaunchOrigin {
    /** 本次容器变换对应的剧；为空时播放器照旧从底部升起（默认转场）。 */
    var cardId by mutableStateOf<String?>(null)
        private set
    var cover: String = ""
        private set
    var cornerRadius: Dp = CardDefaults.CornerRadius
        private set
    var squircle: Boolean = true
        private set
    private var anchor: LaunchAnchor? = null
    private var offered: Offer? = null

    private class Offer(val cardId: String, val cover: String, val anchor: LaunchAnchor, val radius: Dp, val squircle: Boolean)

    /** 卡片被点时先登记自己（位置锚点、圆角）；是否真的走容器变换由 [armOffered] 决定（有续播点才走）。 */
    fun offer(card: DramaCard, anchor: LaunchAnchor, cornerRadius: Dp, squircle: Boolean) {
        offered = Offer(card.id, card.cover, anchor, cornerRadius, squircle)
    }

    fun armOffered(cardId: String): Boolean {
        val o = offered?.takeIf { it.cardId == cardId } ?: return false.also { disarm() }
        offered = null
        cover = o.cover; cornerRadius = o.radius; squircle = o.squircle; anchor = o.anchor
        this.cardId = cardId
        return true
    }

    fun disarm() {
        offered = null
        anchor = null
        cardId = null
    }

    /** 卡片当前在 [container] 坐标系里的位置；卡片已离开组合时用最后一次的位置。 */
    fun cardBounds(container: LayoutCoordinates?): Rect? {
        val coords = anchor?.coords
        if (container != null && container.isAttached && coords != null && coords.isAttached) {
            anchor?.lastBounds = container.localBoundingBoxOf(coords, clipBounds = false)
        }
        return anchor?.lastBounds
    }
}

/** 卡片的位置锚点：onPlaced 只存一个引用，滚动时零额外工作；真正读位置只在变换进行中。 */
@Stable
internal class LaunchAnchor {
    var coords: LayoutCoordinates? = null
    var lastBounds: Rect? = null
}

@Composable
internal fun rememberLaunchAnchor(): LaunchAnchor = remember { LaunchAnchor() }

internal fun Modifier.launchAnchor(anchor: LaunchAnchor): Modifier = onPlaced { anchor.coords = it }

/**
 * sync11：容器变换的推入 / 收起改用与关于页更新卡、卡片→详情同一个 COUI 弹簧（couiSpring(0.3, 0)，临界阻尼，
 * 打断时带速度转向），取代 sync9/10 的 350ms OpenEnter / CloseExit 补间。visibilityThreshold 0.001：进度驱动的是
 * 整屏像素，0.01 的默认阈值会在收尾时跳一二十像素。
 */
private fun launchSpring(): AnimationSpec<Float> =
    // sync13：与卡片→详情同一个大位移弹簧（COUI coui-nav NavSettleSpec.Spring() 默认 = 整页切换手感，见 ContainerMotion）。
    spring(dampingRatio = ContainerMotion.DampingRatio, stiffness = ContainerMotion.Stiffness, visibilityThreshold = 0.001f)
private const val GestureCommitStiffness = 400f
private const val GestureCancelStiffness = 450f

/** 播放器淡入淡出与容器进度的关系（纯函数，便于单测）。 */
internal object PlayerLaunchMotion {
    /** 容器铺满的判定。 */
    const val Full = .999f

    /**
     * sync13：换成大位移弹簧后 0.98 要约 480ms 才到，播放器会迟出；改 0.95（约 390ms，几何上离铺满只差 5%，
     * 被淡入的整屏播放器盖住）。以下为 sync11 原注释。
     * sync11：播放器开始淡入的容器进度。弹簧尾巴很长（0.3/0 临界阻尼到 0.999 约 440ms），等它完全静止才淡入
     * 播放器会明显迟出；0.98 约在 280ms（比原 350ms 补间到位还早），此时容器离铺满只差 2%，被淡入的整屏播放器盖住。
     */
    const val RevealAt = .95f

    /** 预测性返回中播放器的不透明度：容器缩回前 20% 内播放器淡完，之后只剩容器带海报在缩。 */
    fun gestureReveal(progress: Float): Float = ((progress - .8f) / .2f).coerceIn(0f, 1f)

    /** 播放器可以淡入：容器已铺满、播放器在（不看首帧——首帧早到也只是先画在透明层下）。 */
    fun canReveal(open: Boolean, playerShown: Boolean, progress: Float): Boolean = open && playerShown && progress >= RevealAt

    /** 圆角：卡片圆角 → 0，随进度线性（sync12 及以前；保留给旧单测，界面已改用 [SharedContainerMotion.cornerPx]）。 */
    fun cornerRadius(card: Dp, progress: Float): Dp = card * (1f - progress.coerceIn(0f, 1f))

    /** 盖住底下整棵树（停止绘制）只在播放器完全不透明且不在手势中时。 */
    fun playerCovers(launchManaged: Boolean, reveal: Float): Boolean = !launchManaged || reveal >= 1f
}

@Stable
internal class PlayerLaunchState {
    val progress = Animatable(0f, visibilityThreshold = 0.001f)
    val reveal = Animatable(0f)
    var gesture by mutableStateOf(false)
    /** 预测性返回提交时由手势处理器设定，收起用 COUI 的提交弹簧而不是 350ms 补间。 */
    var commitSpring = false

    /**
     * sync10：预测性返回改用 COUI coui-nav 的 PredictiveBackHandler（onProgress / onCommit / onCancel 三段），
     * 跟手照 COUI 抓取锚点模型（[CouiBackMotion.follow]：先 stop() 再取锚点，1:1 线性），不再用 sync9 自己拼的
     * “手势进度过 CloseExit 曲线”。播放器透明度仍按容器进度在最后 20% 内淡掉（[PlayerLaunchMotion.gestureReveal]）。
     */
    suspend fun followBack(events: Flow<io.github.suqi8.coui.kmp.nav.gesture.NavBackEvent>) {
        gesture = true
        progress.stop()
        val anchor = 1f - progress.value
        events.collect { e ->
            val p = CouiBackMotion.follow(anchor, e.progress)
            progress.snapTo(p)
            reveal.snapTo(minOf(reveal.value, PlayerLaunchMotion.gestureReveal(p)))
        }
    }

    /** 松手提交：收起用 COUI 的提交弹簧（400，与 NavDisplay 一致）；返回键这类无手势的提交用主弹簧 couiSpring(0.3, 0)。 */
    fun commitBack() {
        if (gesture) commitSpring = true
        gesture = false
    }

    /** 手势取消：COUI 的取消弹簧（450）回到全屏，播放器淡回。 */
    fun cancelBack(scope: kotlinx.coroutines.CoroutineScope) {
        if (!gesture) return
        gesture = false
        scope.launch { progress.animateTo(1f, CouiBackMotion.cancelSpring) }
        scope.launch { reveal.animateTo(1f, com.hongguo.android.ui.AppMotion.fadeSpec()) }
    }
}

@Composable
internal fun rememberPlayerLaunchState(): PlayerLaunchState = remember { PlayerLaunchState() }

/**
 * 黑色容器 + 海报，画在页面栈之上、播放器之下。[open] 为真时变换到全屏，为假时缩回卡片；
 * [playerShown] 播放器已在（开始准备 / 起播），用来决定何时淡入播放器。
 */
@Composable
internal fun PlayerLaunchContainer(state: PlayerLaunchState, open: Boolean, playerShown: Boolean, onSettledClosed: () -> Unit) {
    LaunchedEffect(open) {
        if (state.gesture) return@LaunchedEffect
        val spec: AnimationSpec<Float> = when {
            open -> launchSpring()
            state.commitSpring -> spring(dampingRatio = 1f, stiffness = GestureCommitStiffness, visibilityThreshold = 0.001f)
            else -> launchSpring()
        }
        state.commitSpring = false
        coroutineScope {
            if (!open) launch { state.reveal.animateTo(0f, com.hongguo.android.ui.AppMotion.fadeSpec()) }
            state.progress.animateTo(if (open) 1f else 0f, spec)
        }
        if (!open) onSettledClosed()
    }
    LaunchedEffect(open, playerShown) {
        if (!open || !playerShown) return@LaunchedEffect
        snapshotFlow { PlayerLaunchMotion.canReveal(open, playerShown, state.progress.value) && !state.gesture }.first { it }
        state.reveal.animateTo(1f, com.hongguo.android.ui.AppMotion.fadeSpec())
    }
    val visible by remember { androidx.compose.runtime.derivedStateOf { state.progress.value > 0f } }
    if (!open && !visible) return
    val container = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val launchBounds = remember { arrayOfNulls<Rect>(1) }
    val squircleOn = PlayerLaunchOrigin.squircle && isSquircleEnabled()
    val cardRadius = PlayerLaunchOrigin.cornerRadius
    // sync13：圆角从卡片圆角过渡到屏幕圆角（COUI 页面转场“跟随屏幕圆角”），取不到屏幕圆角时只在贴边时收，
    // 规则与卡片→详情相同（SharedContainerMotion.cornerPx）。圆角只在 createOutline（图层阶段）读。
    val density = androidx.compose.ui.platform.LocalDensity.current
    val screenPx = with(density) { io.github.suqi8.coui.kmp.utils.getRoundedCorner().toPx() }
    val shape = remember(squircleOn, cardRadius, screenPx) {
        LaunchShape({ size, d ->
            val full = container[0]?.size
            val b = launchBounds[0]
            SharedContainerMotion.cornerPx(
                cardPx = with(d) { cardRadius.toPx() },
                screenPx = screenPx,
                progress = state.progress.value,
                minInsetPx = if (full != null && b != null) SharedContainerMotion.minInset(b, full.width.toFloat(), full.height.toFloat()) else Float.MAX_VALUE,
            )
        }, squircleOn)
    }
    val cover = PlayerLaunchOrigin.cover
    Box(Modifier.fillMaxSize().onPlaced { container[0] = it }) {
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val full = Rect(0f, 0f, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                    val from = PlayerLaunchOrigin.cardBounds(container[0]) ?: full
                    val p = state.progress.value
                    val left = lerpF(from.left, full.left, p)
                    val top = lerpF(from.top, full.top, p)
                    val w = lerpF(from.width, full.width, p).roundToInt().coerceAtLeast(1)
                    val h = lerpF(from.height, full.height, p).roundToInt().coerceAtLeast(1)
                    launchBounds[0] = Rect(left, top, left + w, top + h)
                    val placeable = measurable.measure(Constraints.fixed(w, h))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(left.roundToInt(), top.roundToInt())
                    }
                }
                .graphicsLayer { this.shape = shape; clip = true }
                .background(Color.Black),
        ) {
            // 海报按 Fit 放在黑底中间：卡片大小时是缩小的海报，全屏时就是播放器首帧前的那张竖版海报。
            if (cover.isNotEmpty()) PosterArtwork(cover, Modifier.fillMaxSize())
        }
    }
}

private fun lerpF(a: Float, b: Float, t: Float) = a + (b - a) * t

/** 随进度变化的圆角（平滑圆角与 COUI Card 一致）；在绘制层读圆角，不触发重组。 */
private class LaunchShape(private val radiusPx: (androidx.compose.ui.geometry.Size, Density) -> Float, private val squircle: Boolean) : Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path()
        path.addSquircleRect(size.width, size.height, radiusPx(size, density), COUIRoundCorner.Normal.Weight, squircleEnabled = squircle)
        return Outline.Generic(path)
    }
}
