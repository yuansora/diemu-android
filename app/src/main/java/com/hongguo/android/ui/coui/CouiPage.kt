@file:OptIn(ExperimentalScrollBarApi::class)

package com.hongguo.android.ui.coui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.asPaddingValues
import com.hongguo.android.LocalNavClearance
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.FabPosition
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.SmallTopAppBar
import io.github.suqi8.coui.kmp.basic.SnackbarHost
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.ToolbarPosition
import io.github.suqi8.coui.kmp.basic.TopAppBar
import io.github.suqi8.coui.kmp.basic.TopAppBarDefaults
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.VerticalScrollBar
import io.github.suqi8.coui.kmp.basic.rememberScrollBarAdapter
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.effect.LocalPanelMaterialBlur
import io.github.suqi8.coui.kmp.effect.LocalPopupMaterialBlur
import io.github.suqi8.coui.kmp.interfaces.ExperimentalScrollBarApi

/**
 * COUI 页面脚手架。照抄 `.claude/skills/coui-app/references/scaffold.md`
 * 的 CouiPage.kt 模板（包名改为 com.hongguo.android.ui.coui）。
 *
 * 与模板不同的是，[CouiTopBarStyle]、[CouiPageContentScope] 和
 * [PageContentPadding] 不在本文件定义——它们在同包的
 * CouiTopBarStyle.kt / CouiPageContentScope.kt / PageContentPadding.kt 里，
 * 是按 phase9 反编译（docs/decompiled-phase9/.../ui/coui/）还原的小文件。
 * 行为与模板一致。
 *
 * 注意：phase9 的 APK 里没有发现 CouiPage / CouiPageScaffold / CouiPageTopBar
 * 的调用者（见 README“移植状态”）；活的页面骨架是 [CouiScreenHost]。
 * 这里保留模板是为了以后把设置类页面迁到 CouiPage。
 */

/** 窗口是否够宽、该用固定的小顶栏：840dp，或横屏时 600dp。 */
@Composable
fun isWideWindow(): Boolean {
    val size = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) {
        val width = size.width.toDp()
        val height = size.height.toDp()
        width >= 840.dp || (width >= 600.dp && height < width)
    }
}

/**
 * 一个 COUI 页面：带 COUI 17 光晕的顶栏、录进 [LocalPageBackdrop] 的页面
 * （对话框等可以模糊它），以及拿到页面做材质背景的栏 / FAB / 工具栏槽位。
 */
@Composable
fun CouiPageScaffold(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    topBarStyle: CouiTopBarStyle = CouiTopBarStyle.Large,
    wide: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    topBarBottomContent: @Composable () -> Unit = {},
    topBarContainer: @Composable (topBar: @Composable () -> Unit) -> Unit = { topBar -> topBar() },
    topBarSearchState: TopAppBarSearchState? = null,
    snackbarHostState: SnackbarHostState? = null,
    bottomBar: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    floatingActionButtonPosition: FabPosition = FabPosition.End,
    floatingToolbar: @Composable () -> Unit = {},
    floatingToolbarPosition: ToolbarPosition = ToolbarPosition.BottomCenter,
    backdrop: LayerBackdrop? = rememberPageBackdrop(),
    /** 第 4 波：吸顶栏用足够不透明的渐变底（不让滚上来的图标 / 文字从标题与头像后透出来重叠）。 */
    topBarScrim: Boolean = false,
    content: @Composable (CouiPageContentScope) -> Unit,
) {
    val overlayNav = LocalNavClearance.current > 0.dp
    val scrollBehavior = COUIScrollBehavior()
    val materialBackdrop = rememberMaterialBackdropProvider(backdrop)
    val popupBlur = rememberPopupMaterialBlur(backdrop)
    // 顶栏、工具栏和弹出层共享页面录制。正文内部仍禁用自采样。
    CompositionLocalProvider(
        LocalPageBackdrop provides backdrop,
        LocalMaterialBackdrop provides materialBackdrop,
        LocalPopupMaterialBlur provides popupBlur,
        LocalPanelMaterialBlur provides popupBlur,
    ) {
        Scaffold(
            modifier = modifier,
            contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout).let {
                if (overlayNav) it.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) else it
            },
            topBar = {
                // topBarContainer 可以包住顶栏，例如把东西锚到它上面。
                topBarContainer {
                    val scrimColor = COUITheme.colorScheme.backgroundWithCard
                    Box(if (topBarScrim && backdrop == null) Modifier.fillMaxWidth().background(
                        Brush.verticalGradient(listOf(scrimColor, scrimColor, scrimColor.copy(alpha = .88f)))) else Modifier) {
                        CouiPageTopBar(
                            title = title,
                            scrollBehavior = scrollBehavior,
                            backdrop = backdrop,
                            subtitle = subtitle,
                            onBack = onBack,
                            style = topBarStyle,
                            wide = wide,
                            actions = actions,
                            searchState = topBarSearchState,
                            bottomContent = topBarBottomContent,
                        )
                    }
                }
            },
            // 这些槽位在页面录制之外，所以它们的材质可以模糊页面。
            bottomBar = bottomBar,
            floatingActionButton = floatingActionButton,
            floatingActionButtonPosition = floatingActionButtonPosition,
            floatingToolbar = floatingToolbar,
            floatingToolbarPosition = floatingToolbarPosition,
            snackbarHost = { if (snackbarHostState != null) SnackbarHost(state = snackbarHostState) },
        ) { innerPadding ->
            val navBottom = if (overlayNav) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            // 在列表布局时再读脚手架的内边距，不要在组合时读：否则列表会比
            // 收缩中的顶栏慢一帧。
            val padding = remember(innerPadding, navBottom) { PageContentPadding(innerPadding, navBottom) }
            val scope = remember(padding, scrollBehavior, backdrop) {
                CouiPageContentScope(padding, scrollBehavior, backdrop)
            }
            Box(
                Modifier.fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
            ) {
                CompositionLocalProvider(
                    LocalMaterialBackdrop provides null,
                ) {
                    content(scope)
                }
            }
        }
    }
}

/**
 * 一个内容是懒加载列表的 [CouiPageScaffold]，带页面滚动行为和滚动条。
 *
 * @param wide 用宽屏窗口固定的小顶栏，如 `wide = isWideWindow()`。
 * @param overlays 页面的对话框和底部弹窗。它们放在列表旁边而不是某个
 *   lazy item 里，这样 item 滚出视野时对话框不会跟着被销毁。
 */
@Composable
fun CouiPage(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    topBarStyle: CouiTopBarStyle = CouiTopBarStyle.Large,
    wide: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    topBarBottomContent: @Composable () -> Unit = {},
    snackbarHostState: SnackbarHostState? = null,
    listState: LazyListState = rememberLazyListState(),
    overlays: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    CouiPageScaffold(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        onBack = onBack,
        topBarStyle = topBarStyle,
        wide = wide,
        actions = actions,
        topBarBottomContent = topBarBottomContent,
        snackbarHostState = snackbarHostState,
    ) { scope ->
        Box(Modifier.fillMaxSize()) {
            CouiLazyColumn(
                state = listState,
                modifier = Modifier.fillMaxHeight(),
                contentPadding = scope.contentPadding,
            ) {
                content()
                item(key = "coui_page_tail") { Spacer(Modifier.height(32.dp)) }
            }
            VerticalScrollBar(
                adapter = rememberScrollBarAdapter(listState),
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                trackPadding = scope.contentPadding,
            )
            overlays()
        }
    }
}

/** 页面顶栏：页面录进 [backdrop] 时带 COUI 17 凝光，否则用实色。 */
@Composable
fun CouiPageTopBar(
    title: String,
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    style: CouiTopBarStyle = CouiTopBarStyle.Large,
    wide: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    searchState: TopAppBarSearchState? = null,
    bottomContent: @Composable () -> Unit = {},
) {
    val barColor = topBarColor(backdrop)
    val glow = topBarGlow(scrollBehavior, backdrop)
    val navigationIcon: @Composable () -> Unit = {
        if (onBack != null) CouiBackButton(onClick = onBack, modifier = Modifier.testTag("coui_back"))
    }
    if (style == CouiTopBarStyle.Small || (wide && searchState == null && style == CouiTopBarStyle.Large)) {
        SmallTopAppBar(
            title = title,
            modifier = modifier,
            subtitle = subtitle,
            color = barColor,
            glow = glow,
            scrollBehavior = scrollBehavior,
            navigationIcon = navigationIcon,
            actions = actions,
            bottomContent = bottomContent,
        )
    } else {
        // d12「大标题顶栏穿模」：照示例 AppPage.kt AppPageTopBar 的 Large 分支逐参数写——只有 Large 与 SettingsHome 两种，
        // titleColor / largeTitleColor 同色，SettingsHome 的整条大标题随收起淡出（fadeLargeTitleOnCollapse）。
        // d9 自造的 Section（88dp / 32sp）不在示例里，按 Large 处理。
        val home = style == CouiTopBarStyle.SettingsHome
        val titleColor = io.github.suqi8.coui.kmp.theme.COUITheme.colorScheme.labelPrimary
        TopAppBar(
            title = title,
            modifier = modifier,
            subtitle = subtitle,
            color = barColor,
            titleColor = titleColor,
            largeTitleColor = titleColor,
            glow = glow,
            scrollBehavior = scrollBehavior,
            expandedHeight = if (home) 116.dp else TopAppBarDefaults.ExpandedHeight,
            largeTitleFontSize = if (home) 40.sp else TopAppBarDefaults.largeTitleFontSize(),
            titlePadding = if (home) 24.dp else Dp.Unspecified,
            largeTitleBottomMargin = if (home) 18.dp else Dp.Unspecified,
            fadeLargeTitleOnCollapse = home,
            navigationIcon = navigationIcon,
            actions = actions,
            searchState = searchState,
            bottomContent = bottomContent,
        )
    }
}
