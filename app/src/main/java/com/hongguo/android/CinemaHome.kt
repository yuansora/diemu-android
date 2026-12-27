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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.rememberGraphicsLayer
import com.hongguo.android.ui.coui.LocalCouiBlurEnabled
import io.github.suqi8.coui.kmp.blur.TopAppBarGlow
import io.github.suqi8.coui.kmp.blur.TopAppBarGlowDefaults
import io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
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

/** d9：轮播片名 / 页点随上滑淡出——滚过轮播高度的 35% 时完全消失，片名不会压到下面的内容上。纯函数，便于单测。 */
internal fun cinemaCarouselTextAlpha(scrolledPx: Float, heightPx: Float): Float =
    if (heightPx <= 0f) 1f else (1f - scrolledPx / (heightPx * 0.35f)).coerceIn(0f, 1f)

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
    val density = LocalDensity.current
    val fadePx = with(density) { fadeDistance.toPx() }
    // d9「顶部模糊」：顶栏下面原来只是一块平涂底色 + 硬边，内容滑进去被直接截断。现在列表录进背景层，顶栏用 COUI
    // TopAppBarGlow 原样（渐进模糊 + COUI 色标渐变底 + 24dp 延伸带，示例 AppPage.kt 同参），底色 = 当前整页取色。
    // 压在轮播大图上时整条凝光随 [progress] 淡出（大图顶部保持干净），轮播滚走后渐进出现。
    val blur = LocalCouiBlurEnabled.current && isRuntimeShaderSupported()
    val backdrop = if (blur) rememberLayerBackdrop(rememberGraphicsLayer(), backgroundColor = tone) else null
    val glowFullPx = with(density) { 60.dp.toPx() }
    Box(modifier.fillMaxSize().background(tone)) {
        Box(Modifier.fillMaxSize().then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)) {
            CouiLazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = list,
                contentPadding = PaddingValues(bottom = 24.dp).plusNavClearance(),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                content = content,
            )
        }
        val progress = { cinemaHomeBarProgress(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, fadePx) }
        Box(Modifier.fillMaxWidth().testTag("cinema_home_bar")) {
            Box(Modifier.matchParentSize().graphicsLayer { alpha = progress() }) {
                if (backdrop != null) {
                    TopAppBarGlow(
                        backdrop = backdrop,
                        scrollOffsetPx = { progress() * glowFullPx },
                        isDark = colors.isDark,
                        baseColor = tone,
                        enabled = true,
                    )
                } else {
                    // 不支持模糊：同 COUI 回退，栏区不透明底色，延伸带留空。
                    Box(Modifier.matchParentSize().padding(bottom = TopAppBarGlowDefaults.ExtraHeight).background(tone))
                }
            }
            Column(Modifier.fillMaxWidth()) {
                Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars))
                Row(
                    Modifier.fillMaxWidth().height(52.dp).padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, color = colors.labelPrimary, style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1, modifier = Modifier.graphicsLayer { alpha = progress() })
                    if (!pill.isNullOrBlank()) {
                        Spacer(Modifier.width(10.dp))
                        CinemaSourcePill(pill, onPill, Modifier.graphicsLayer { alpha = progress() })
                    }
                    Spacer(Modifier.weight(1f))
                    // 操作图标：压在轮播大图上是白色，顶栏凝光出来后换成主文字色。
                    val p = cinemaHomeBarProgressState(list, fadePx)
                    actions(lerp(Color.White, colors.labelPrimary, p))
                }
                // COUI 凝光的延伸带（TopAppBarGlowDefaults.ExtraHeight）：内容在这里渐进变清晰，不再硬切。
                Spacer(Modifier.height(TopAppBarGlowDefaults.ExtraHeight))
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
    val heightPx = with(LocalDensity.current) { height.toPx() }
    // d9：轮播随列表上滑淡出、并裁在自己的槽位里。原来视差把大图往下推、又没裁切，片名画到了「继续观看」等下一段上面。
    val scrolled = { if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset.toFloat() else heightPx }
    Box(modifier.fillMaxWidth().height(height).clipToBounds().testTag("cinema_carousel")) {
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
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 28.dp).padding(bottom = 34.dp)
                        .graphicsLayer { alpha = cinemaCarouselTextAlpha(scrolled(), heightPx) },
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
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
                .graphicsLayer { alpha = cinemaCarouselTextAlpha(scrolled(), heightPx) }.testTag("cinema_carousel_dots"),
            colors = PageIndicatorDefaults.colors(dotColor = colors.labelTertiary, traceColor = colors.labelPrimary),
        )
    }
}

/**
 * 分类入口行的横版大卡（录屏「媒体库」行）：有图时图 + 底部暗角 + 白字。
 * d9：没有图时不再是一张空白白卡——主题色淡染的渐变底 + 左上 COUI 线性图标 + 片名与副标题，
 * 图稍后到了（见 [rememberFeedCovers]）再按 COUI 图片淡入盖上去。
 */
@Composable
internal fun CinemaCategoryCard(
    title: String,
    image: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    width: Dp = 220.dp,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    subtitle: String? = null,
) {
    val colors = COUITheme.colorScheme
    val tint = colors.primary.copy(alpha = if (selected) 0.22f else 0.12f).compositeOverSafe(colors.cardBackground)
    val tintEnd = colors.primary.copy(alpha = if (selected) 0.08f else 0.04f).compositeOverSafe(colors.cardBackground)
    Card(
        onClick = onClick,
        cornerRadius = 14.dp,
        insideMargin = PaddingValues(0.dp),
        colors = CardDefaults.defaultColors(color = colors.cardBackground),
        modifier = modifier.width(width),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(2.1f).background(Brush.linearGradient(listOf(tint, tintEnd)))) {
            if (icon != null) androidx.compose.foundation.Image(
                icon, null,
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(colors.primary),
                modifier = Modifier.align(Alignment.TopStart).padding(14.dp).size(22.dp),
            )
            val request = image?.let { rememberCrossfadeRequest(it) }
            if (request != null) {
                AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.05f), 1f to Color.Black.copy(alpha = 0.55f))))
            }
            Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                Text(title, color = if (request != null) Color.White else if (selected) colors.primaryText else colors.labelPrimary,
                    style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold), maxLines = 1)
                if (!subtitle.isNullOrBlank()) Text(subtitle, color = if (request != null) Color.White.copy(alpha = 0.8f) else colors.labelSecondary,
                    style = COUITheme.textStyles.bodyXS, maxLines = 1)
            }
            if (selected) Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(8.dp).clip(CircleShape)
                .background(if (request != null) Color.White else colors.primary))
        }
    }
}

/** d9：每个频道最近一次加载到的首张海报（进程内记住），频道大卡切走后仍有图。 */
internal object FeedCovers {
    val covers = androidx.compose.runtime.mutableStateMapOf<String, String>()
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
