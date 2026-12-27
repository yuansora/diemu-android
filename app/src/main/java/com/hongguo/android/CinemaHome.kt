package com.hongguo.android

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.hongguo.android.ui.AppMotion
import com.hongguo.android.ui.couiClickable
import com.hongguo.android.ui.coui.CouiLazyColumn
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.PageIndicator
import io.github.suqi8.coui.kmp.basic.PageIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** d8 首页轮播的一页（照 CapyPlayer 录屏 0:05–0:10：铺到状态栏下的大图 + 片名 + 年份行）。 */
internal data class CinemaSlide(val key: String, val title: String, val meta: String, val image: String)

/** 轮播自动翻页间隔：手动滑过后从头计时（collectLatest 以 settledPage 为键）。 */
internal const val CinemaCarouselIntervalMillis = 5_000L

/** 轮播滚动视差：列表上滚 1px，轮播图只上移这么多（其余由列表本身带走，看起来慢一拍）。 */
internal const val CinemaCarouselParallax = 0.45f

/** 顶栏底色 / 小标题淡入进度：轮播滚过 [fadeDistancePx] 的后 40% 时从 0 到 1。纯函数，便于单测。 */
internal fun cinemaHomeBarProgress(firstIndex: Int, firstOffsetPx: Int, fadeDistancePx: Float): Float = when {
    firstIndex > 0 -> 1f
    fadeDistancePx <= 0f -> 0f
    else -> ((firstOffsetPx - fadeDistancePx * 0.6f) / (fadeDistancePx * 0.4f)).coerceIn(0f, 1f)
}

/** 轮播高度：竖屏宽度的 1.18 倍，最多半屏多一点（录屏约 58%）。 */
internal fun cinemaCarouselHeight(width: Dp, screenHeight: Dp): Dp = minOf(width * 1.18f, screenHeight * 0.6f)

/** 首页整页底色：当前轮播图的影院取色（同详情页 cinemaBackdrop），关掉「跟随海报取色」或没取到时用 App 底色。 */
@Composable
internal fun cinemaPageTone(url: String?): Color {
    val colors = COUITheme.colorScheme
    val dark = colors.isDark
    val context = LocalContext.current
    val enabled = LocalPosterTintEnabled.current && !url.isNullOrBlank()
    @Suppress("UNUSED_VARIABLE") val revision = PosterColors.revision.intValue
    if (enabled) LaunchedEffect(url) { PosterColors.ensure(context, url!!) }
    val palette = if (enabled) PosterColors.palette(url!!) else null
    val target = palette?.let {
        val tone = PosterColorMath.cinemaBackdrop(it.average, dark)
        Color(if (dark) PosterColorMath.liftAboveLstar(tone, PosterColorMath.lstar(colors.backgroundWithCard.toArgb())) else tone)
    } ?: colors.backgroundWithCard
    // 轮播翻页时底色平滑过渡（COUI 选择色 300ms），不跳色。
    val tone by animateColorAsState(target, AppMotion.selectColorSpec(), label = "cinemaHomeTone")
    return tone
}

/**
 * d8 首页骨架（短剧 / 影视 / 动漫共用）：整页底色 [tone]；列表顶到状态栏下（第一项通常是 [CinemaCarousel]）；
 * 顶部浮层 = 状态栏 + 小标题 + 来源胶囊 + 操作，随滚动淡入底色。悬浮底栏 / 搜索附件仍由 MainActivity 的 COUI 版提供。
 */
@Composable
internal fun CinemaHomePage(
    list: LazyListState,
    tone: Color,
    title: String,
    pill: String?,
    fadeDistance: Dp,
    modifier: Modifier = Modifier,
    onPill: (() -> Unit)? = null,
    actions: @Composable RowScope.(tint: Color) -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val colors = COUITheme.colorScheme
    val fadePx = with(LocalDensity.current) { fadeDistance.toPx() }
    Box(modifier.fillMaxSize().background(tone)) {
        CouiLazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(bottom = 24.dp).plusNavClearance(),
            verticalArrangement = Arrangement.spacedBy(22.dp),
            content = content,
        )
        val progress = { cinemaHomeBarProgress(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, fadePx) }
        Column(Modifier.fillMaxWidth().testTag("cinema_home_bar")) {
            Box(Modifier.fillMaxWidth().graphicsLayer { alpha = progress() }.background(tone)
                .windowInsetsTopHeight(WindowInsets.statusBars))
            Box(Modifier.fillMaxWidth().height(52.dp)) {
                Box(Modifier.matchParentSize().graphicsLayer { alpha = progress() }.background(
                    Brush.verticalGradient(0f to tone, 0.75f to tone, 1f to tone.copy(alpha = 0f))))
                Row(
                    Modifier.fillMaxSize().padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, color = colors.labelPrimary, style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1, modifier = Modifier.graphicsLayer { alpha = progress() })
                    if (!pill.isNullOrBlank()) {
                        Spacer(Modifier.width(10.dp))
                        CinemaSourcePill(pill, onPill, Modifier.graphicsLayer { alpha = progress() })
                    }
                    Spacer(Modifier.weight(1f))
                    // 操作图标：压在轮播大图上是白色，顶栏底色出来后换成主文字色。
                    val p = cinemaHomeBarProgressState(list, fadePx)
                    actions(lerp(Color.White, colors.labelPrimary, p))
                }
            }
        }
    }
}

@Composable
private fun cinemaHomeBarProgressState(list: LazyListState, fadePx: Float): Float {
    val p by remember(list, fadePx) {
        androidx.compose.runtime.derivedStateOf {
            val raw = cinemaHomeBarProgress(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, fadePx)
            // 只在 0 / 0.5 / 1 三档重组，图标色在档间不会随每像素滚动重组。
            when { raw >= 0.99f -> 1f; raw <= 0.01f -> 0f; else -> 0.5f }
        }
    }
    val animated by androidx.compose.animation.core.animateFloatAsState(p, AppMotion.fadeSpec(), label = "cinemaBarIcon")
    return animated
}

/** 顶部来源胶囊（录屏左上「服务器」胶囊）：COUI 卡片底色小胶囊。 */
@Composable
internal fun CinemaSourcePill(text: String, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val colors = COUITheme.colorScheme
    Card(
        onClick = onClick,
        cornerRadius = 14.dp,
        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        colors = CardDefaults.defaultColors(color = colors.cardBackground),
        modifier = modifier.testTag("cinema_source_pill"),
    ) {
        Text(text, color = colors.labelSecondary, style = COUITheme.textStyles.bodyXS, maxLines = 1)
    }
}

/**
 * 顶部大图轮播：铺满宽度、顶到状态栏下；底部渐隐进整页底色 [tone]；压片名（无 Logo 用大字）+ 年份行 + COUI PageIndicator。
 * 自动翻页（[CinemaCarouselIntervalMillis]，手动滑过后重新计时，列表已滚走时不翻），可手势切换；列表上滚时视差上移。
 */
@Composable
internal fun CinemaCarousel(
    slides: List<CinemaSlide>,
    pager: PagerState,
    list: LazyListState,
    height: Dp,
    tone: Color,
    onClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    slideModifier: (Int) -> Modifier = { Modifier },
) {
    val colors = COUITheme.colorScheme
    if (slides.isEmpty()) {
        Spacer(modifier.fillMaxWidth().height(height * 0.45f).statusBarsPadding())
        return
    }
    LaunchedEffect(pager, slides.size) {
        snapshotFlow { pager.settledPage }.collectLatest { page ->
            delay(CinemaCarouselIntervalMillis)
            if (slides.size > 1 && list.firstVisibleItemIndex == 0 && !pager.isScrollInProgress) {
                pager.animateScrollToPage((page + 1) % slides.size)
            }
        }
    }
    Box(modifier.fillMaxWidth().height(height).testTag("cinema_carousel")) {
        HorizontalPager(
            state = pager,
            key = { slides.getOrNull(it)?.key ?: it },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // 视差：列表把整项上移 offset，这里再下移一部分，图看起来上移得更慢。
                    translationY = if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset * CinemaCarouselParallax else 0f
                },
        ) { index ->
            val slide = slides[index]
            Box(
                slideModifier(index)
                    .fillMaxSize()
                    .couiClickable { onClick(index) }
                    .testTag("cinema_slide_$index"),
            ) {
                val request = rememberCrossfadeRequest(slide.image)
                if (request != null) AsyncImage(request, slide.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter)
                // 顶部压暗（状态栏 / 白色图标可读），底部渐隐进整页底色。
                Box(Modifier.fillMaxWidth().height(height * 0.28f).background(
                    Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.36f), 1f to Color.Transparent)))
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(height * 0.5f).background(
                    Brush.verticalGradient(0f to tone.copy(alpha = 0f), 0.62f to tone.copy(alpha = 0.86f), 1f to tone)))
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 28.dp).padding(bottom = 34.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(slide.title, color = colors.labelPrimary, textAlign = TextAlign.Center,
                        style = COUITheme.textStyles.headlineL.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Black),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (slide.meta.isNotBlank()) Text(slide.meta, color = colors.labelSecondary, style = COUITheme.textStyles.bodyS,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (slides.size > 1) PageIndicator(
            pagerState = pager,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).testTag("cinema_carousel_dots"),
            colors = PageIndicatorDefaults.colors(dotColor = colors.labelTertiary, traceColor = colors.labelPrimary),
        )
    }
}

/** 分类入口行的横版大卡（录屏「媒体库」行）：有图时图 + 底部暗角 + 白字，无图时 COUI 卡片底色 + 主文字。 */
@Composable
internal fun CinemaCategoryCard(
    title: String,
    image: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    width: Dp = 220.dp,
) {
    val colors = COUITheme.colorScheme
    Card(
        onClick = onClick,
        cornerRadius = 14.dp,
        insideMargin = PaddingValues(0.dp),
        colors = CardDefaults.defaultColors(color = if (selected) colors.primary.copy(alpha = 0.16f).compositeOverSafe(colors.cardBackground) else colors.cardBackground),
        modifier = modifier.width(width),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(2.1f)) {
            val request = image?.let { rememberCrossfadeRequest(it) }
            if (request != null) {
                AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.05f), 1f to Color.Black.copy(alpha = 0.55f))))
            }
            Text(title, color = if (request != null) Color.White else if (selected) colors.primaryText else colors.labelPrimary,
                style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold), maxLines = 1,
                modifier = Modifier.align(Alignment.BottomStart).padding(14.dp))
            if (selected) Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(8.dp).clip(CircleShape)
                .background(if (request != null) Color.White else colors.primary))
        }
    }
}

private fun Color.compositeOverSafe(background: Color): Color {
    val a = alpha
    return Color(red * a + background.red * (1 - a), green * a + background.green * (1 - a), blue * a + background.blue * (1 - a), 1f)
}

/** 首页轮播尺寸（BoxWithConstraints 外的屏幕量）。 */
@Composable
internal fun rememberCinemaCarouselHeight(): Dp {
    val config = LocalConfiguration.current
    return remember(config.screenWidthDp, config.screenHeightDp) {
        cinemaCarouselHeight(config.screenWidthDp.dp, config.screenHeightDp.dp)
    }
}
