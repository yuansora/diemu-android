package com.hongguo.android

import androidx.compose.animation.core.spring

/**
 * sync10：COUI 预测性返回的跟手映射与收敛弹簧，供 COUI NavDisplay 管不到的就地转场（更新卡全屏收起、
 * 继续追剧的播放器容器变换）共用。手势事件本身来自 COUI coui-nav 的
 * `io.github.suqi8.coui.kmp.nav.gesture.PredictiveBackHandler`（coui-nav 2.3.0，gesture/PredictiveBackHandler.kt:81）。
 *
 * - 跟手：coui-nav 的抓取锚点模型（gesture/NavPredictiveBackDriver.kt `drivePredictiveBack`、
 *   runtime/NavDriver.kt `anchoredProgress`）——抓住时先 stop() 再取锚点，此后 1:1 线性跟手，
 *   上限 NavDriverSpec.MAX_FINGER_PROGRESS = 0.999。这些函数在库里是 internal，这里照抄公式。
 * - 收敛：页面栈用的 coui-navigation3-ui NavDisplay（NavDisplay.kt 650–690）松手后的临界阻尼弹簧，
 *   提交 400、取消 450，visibilityThreshold 0.001（COUIPageTransition.GESTURE_COMMIT/CANCEL_STIFFNESS，
 *   ColorOS CrossBackAnimationExt）。与详情页的预测性返回手感一致。
 */
internal object CouiBackMotion {
    const val MaxFingerProgress: Float = .999f

    /**
     * 手势中的“可见进度”（1 = 完全展开 / 全屏，0 = 完全收回）。[anchor] = 抓住时已走过的收回进度
     * （1 - 抓住时的值），[progress] = 系统手势进度。第一个事件（progress≈0）正好落在抓住时的值上。
     */
    fun follow(anchor: Float, progress: Float): Float =
        1f - (anchor + progress).coerceIn(minOf(anchor, 0f), MaxFingerProgress)

    val commitSpring = spring(dampingRatio = 1f, stiffness = 400f, visibilityThreshold = 0.001f)
    val cancelSpring = spring(dampingRatio = 1f, stiffness = 450f, visibilityThreshold = 0.001f)
}
