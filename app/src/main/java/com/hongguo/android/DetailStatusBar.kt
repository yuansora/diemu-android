package com.hongguo.android

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

/** Tells the window whether a detail page's picture is behind the status bar, which decides the icons' color. */
internal val LocalDetailPictureUnderBar = compositionLocalOf<(Boolean) -> Unit> { {} }

/**
 * sync17：海报顶部够亮时报告 true，窗口在图片仍压在状态栏下时改用深色图标（判断见
 * PosterColorMath.prefersDarkStatusIcons）；顶栏折叠后照旧按页面底色。没取色时报告 false（原来的浅色图标）。
 */
internal val LocalDetailPictureLight = compositionLocalOf<(Boolean) -> Unit> { {} }

/**
 * Tracks whether a detail page's header picture is still behind the transparent status bar so the window can switch
 * status-bar icon contrast without drawing an opaque cover bar on scroll.
 */
@Composable
internal fun BoxScope.DetailStatusBar(list: LazyListState, pictureBottom: Dp, forceUnderBar: Boolean = false) {
    val barHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val limit = with(LocalDensity.current) { (pictureBottom - barHeight).roundToPx() }
    val underBar by remember(list, limit) { derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < limit } }
    val report = LocalDetailPictureUnderBar.current
    // A page sliding out must not change the bar for the page replacing it.
    val active = LocalPageActive.current
    LaunchedEffect(underBar, forceUnderBar, active) { if (active) report(forceUnderBar || underBar) }
    val poster = LocalPosterPalette.current
    val reportLight = LocalDetailPictureLight.current
    LaunchedEffect(poster, active) {
        if (active) reportLight(poster != null && PosterColorMath.prefersDarkStatusIcons(poster.topMedian))
    }
}
