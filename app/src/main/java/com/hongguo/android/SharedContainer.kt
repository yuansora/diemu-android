package com.hongguo.android

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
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

    fun arm(key: String) {
        armedKey = key
    }
}

internal fun dramaSharedKey(id: String) = "drama_$id"

/** coui_open_slide_enter_translate_interpolator / coui_close_slide_exit_translate_interpolator（COUIPageTransition）。 */
private val OpenEasing = CubicBezierEasing(0.3f, 0.1f, 0.3f, 1f)
private val CloseEasing = CubicBezierEasing(0.25f, 0.1f, 0.3f, 1f)
private const val DurationMillis = 350

/**
 * 详情页条目的转场元数据：已经从卡片点进来时，页面本身不再横滑（由 sharedBounds 从卡片放大），
 * 被盖住的页面原地保留到转场结束；返回（含预测性返回手势）时反过来缩回卡片。没点卡片进来（深链、直接播放回落等）
 * 返回空表，NavDisplay 用 COUI 默认翻页。
 */
internal fun containerTransformMetadata(key: String): Map<String, Any> =
    NavDisplay.transitionSpec {
        fadeIn(tween(DurationMillis / 2, easing = OpenEasing)) togetherWith ExitTransition.KeepUntilTransitionsFinished
    } + NavDisplay.popTransitionSpec {
        EnterTransition.None togetherWith fadeOut(tween(DurationMillis, easing = CloseEasing))
    } + NavDisplay.predictivePopTransitionSpec {
        EnterTransition.None togetherWith fadeOut(tween(DurationMillis, easing = CloseEasing))
    }

/** 被点中的卡片：挂上共享边界（只在它是 armedKey 时）。[shape] 是卡片自己的圆角，放大/缩回期间按它裁剪。 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.sharedContainerSource(key: String, shape: Shape = RoundedCornerShape(16.dp)): Modifier {
    if (SharedContainerOrigin.armedKey != key) return this
    return sharedContainer(key, shape)
}

/** 目标页面的根（详情页）：始终挂着，同一时刻只有一页，开销固定。 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.sharedContainerTarget(key: String): Modifier {
    if (SharedContainerOrigin.armedKey != key) return this
    return sharedContainer(key, RoundedCornerShape(0.dp))
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Modifier.sharedContainer(key: String, shape: Shape): Modifier {
    val scope = LocalSharedTransitionScope.current ?: return this
    val animated = LocalNavAnimatedContentScope.current
    return with(scope) {
        this@sharedContainer.sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = animated,
            enter = fadeIn(tween(DurationMillis, easing = OpenEasing)),
            exit = fadeOut(tween(DurationMillis, easing = CloseEasing)),
            boundsTransform = { _, _ -> tween(DurationMillis, easing = OpenEasing) },
            // ScaleToBounds：页面只按最终尺寸量一次、过程中缩放，不每帧重排整页（同效果更省）。
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(),
            clipInOverlayDuringTransition = OverlayClip(shape),
        )
    }
}

/** 点卡片进详情：先记下这张卡，再走原来的 openDrama。 */
internal fun HongguoViewModel.openDramaShared(card: DramaCard) {
    SharedContainerOrigin.arm(dramaSharedKey(card.id))
    openDrama(card)
}

/** 收藏 / 观看历史 / 片单条目：没有续播点时进详情（一镜到底）；有续播点时照旧直接进播放器。 */
internal fun HongguoViewModel.openLibraryShared(entry: LibraryEntry) {
    // 有续播点的条目直接进播放器，不走详情页，也就不挂一镜到底。
    if (state.value.libraryResumeFor(entry.card.id) == null) SharedContainerOrigin.arm(dramaSharedKey(entry.card.id))
    openLibrary(entry)
}
