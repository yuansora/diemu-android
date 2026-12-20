package com.hongguo.android

/**
 * sync9：关于页更新卡展开 / 收起的状态机，纯函数，便于单测。
 *
 * sync8 用一个 LaunchedEffect 串行编排（资料区淡完 → 回顶 → 放大 → 等视频播完 → 面板出场；收起反过来），
 * 每一步都 snapshotFlow 等上一步结束，所以动画中途再点 / 返回只能排队，等不到就“卡住”或者从头来。
 * sync9 改成声明式：只有一个“目标”——[expandedTarget]——由点卡片 / 返回立即翻转；卡片尺寸、圆角、
 * 数字大小、顶栏标题与颜色、面板与资料区的淡入淡出全部直接跟这个目标走，各自用可中断的弹簧 / 补间
 * （animate*AsState 底层是 Animatable.animateTo：目标中途改变时从当前值、带当前速度转向，不跳、不重启）。
 * 写法照 COUI 自己的并行转场：coui-ui basic/TopAppBarSearch.kt `rememberTopAppBarSearchState`——
 * 一个 active 目标，coroutineScope 里同时 launch 两个 Animatable.animateTo，active 再变时 LaunchedEffect
 * 取消重来、从当前值继续。
 *
 * 只有“稳定态才允许”的东西看实际进度 [expansion]：页面滚动（全屏视频层按“页面不动”定位，sync8 问题 1/6）
 * 和全屏定格图接管视频（必须等卡片真正铺满整页，否则定格与视频层错位）。
 */
internal object UpdateExpansion {
    /** 进度离端点这么近就算到位（与 sync8 的 .005 / .995 同值）。 */
    const val SettleEpsilon: Float = .005f

    /** 展开目标：用户点了卡片（或进页时已在下载）且当前不在检查更新。 */
    fun expandedTarget(expandRequested: Boolean, checking: Boolean): Boolean = expandRequested && !checking

    /**
     * 兼容旧的 phase 语义给卡片内部用：0 = 卡片（无新版本），1 = 卡片停在找到的新版本上，
     * 3 = 展开（全屏页）。sync9 没有“2 = 放大中、等视频”这一步了：展开的一切从点下那一帧同时开始。
     */
    fun phase(expandedTarget: Boolean, found: Boolean): Int = when {
        expandedTarget -> 3
        found -> 1
        else -> 0
    }

    /** 进度已停在目标端。 */
    fun isSettled(expandedTarget: Boolean, expansion: Float): Boolean =
        if (expandedTarget) expansion >= 1f - SettleEpsilon else expansion <= SettleEpsilon

    /** 页面只在稳定态接收滚动；动画进行中（含被打断转向时）锁住，防止全屏视频层错位露黑带。 */
    fun scrollEnabled(expandedTarget: Boolean, expansion: Float): Boolean = isSettled(expandedTarget, expansion)

    /** 夜色展开态（以及收起途中）启用顶栏下沿的 fading edge，防止内容与顶栏标题叠字（sync8 问题 2/3）。 */
    fun fadeEdge(expandedTarget: Boolean, expansion: Float): Boolean = expandedTarget || expansion > SettleEpsilon

    /** 全屏定格图接管视频：展开到位且视频已播完。收起一开始就交还给视频层（同一帧、同一裁切）。 */
    fun fullBleedStill(expandedTarget: Boolean, expansion: Float, videoDone: Boolean): Boolean =
        expandedTarget && videoDone && expansion >= 1f - SettleEpsilon

    /** 更新内容（面板）与全屏化同时出现：只看目标，不等进度、不等视频（sync9 规格变化）。 */
    fun panelVisible(expandedTarget: Boolean): Boolean = expandedTarget

    /** 卡片下方的资料区（软件版本行、关于软件）与面板交叉淡变：同样只看目标。 */
    fun restVisible(expandedTarget: Boolean): Boolean = !expandedTarget

    /** 点卡片的结果：检查中无效；展开中或已展开时不响应（全屏页里卡片不是按钮）；否则请求展开——收起途中点也立刻转回展开。 */
    fun onCardTap(expandedTarget: Boolean, checking: Boolean): Boolean? = when {
        checking -> null
        expandedTarget -> null
        else -> true
    }

    /**
     * sync10：面板 / 底栏是否按卡片视频层裁切。只有“展开且已到位”时不裁（此时视频层就是整页，且页面可滚动，
     * 裁切矩形不再跟随内容）；展开途中、收起途中、预测性返回手势中都裁——面板永远不会画到卡片之外。
     */
    fun panelClipActive(expandedTarget: Boolean, expansion: Float): Boolean =
        !(expandedTarget && expansion >= 1f - SettleEpsilon)

    /** sync10：预测性返回手势中的展开进度（COUI coui-nav 抓取锚点模型，见 [CouiBackMotion.follow]）。 */
    fun gestureExpansion(anchor: Float, progress: Float): Float = CouiBackMotion.follow(anchor, progress)

    enum class BackAction { CloseMenu, Collapse, Leave }

    /**
     * 返回（返回键与系统返回 / 预测性返回共用）：先关菜单，再收起回卡片（收起途中再按才离开页面），最后离开。
     *
     * sync16（录屏 00:05.9 / 00:18 / 00:38 / 00:48 / 00:54：展开页点返回整页直接退回「我的」）：除了“目标是否展开”，
     * 还看屏幕上实际的展开进度 [expansion]——只要页面在屏幕上仍是（几乎）完整的展开态（≥ [CollapseFirstThreshold]），
     * 返回一律先收起，绝不越过“收起回卡片”这一步直接离开。这样即使目标值在某一帧先翻成了 false（同一次点击/返回被
     * 送达两次、或调用方拿到的是上一帧的目标），第二次也只会再请求收起；真正离开只发生在收起已经开始之后的再一次返回。
     */
    fun onBack(menuOpen: Boolean, expandedTarget: Boolean, expansion: Float = if (expandedTarget) 1f else 0f): BackAction = when {
        menuOpen -> BackAction.CloseMenu
        expandedTarget || expansion >= CollapseFirstThreshold -> BackAction.Collapse
        else -> BackAction.Leave
    }

    /** 展开进度不低于此值时，返回只收起不离开（见 [onBack]）。 */
    const val CollapseFirstThreshold: Float = .95f

    /**
     * sync16（录屏 00:12.5 / 00:43：点卡展开前几帧「关于软件」「软件更新」两个大标题叠成重影）：标题字符串不再在点下的
     * 那一帧就切，而是在展开进度越过一半时切（收起同理，越过一半切回）。COUI TopAppBar 自己的标题交叉淡变
     * （TopAppBarTitleCrossfade）照旧，只是发生在顶栏颜色已经过渡到一半、两个标题同色的时候，不再是一深一浅两层字。
     */
    fun titleExpanded(expandedTarget: Boolean, expansion: Float): Boolean =
        if (expandedTarget) expansion >= .5f else expansion > .5f

    /** sync16：顶栏随展开进度从页面配色过渡到夜色配色的进度（0..1，钳位，弹簧过冲不越界）。 */
    fun barProgress(expansion: Float): Float = expansion.coerceIn(0f, 1f)

    /** sync16：顶栏按钮换用深色材质的分界（离散切换，见 UpdatePage 顶栏注释）。 */
    fun barButtonsDark(expansion: Float, pageDark: Boolean): Boolean = pageDark || barProgress(expansion) >= .5f
}
