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
import androidx.compose.runtime.derivedStateOf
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
import com.hongguo.android.ui.DiemuMaterial
import com.hongguo.android.ui.DiemuImageCard
import com.hongguo.android.ui.DiemuImageScrim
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
internal data class CinemaSlide(val key: String, val title: String, val meta: String, val image: String,
    /** d19（推荐页照卡皮巴拉）：评分行（各家「名 ★分」，有几家给几家）与两行简介；为空不占位，其他首页不受影响。 */
    val ratings: List<Pair<String, String>> = emptyList(), val summary: String = "")

/**
 * d11「取色别的页面不会随轮播图变化」：全局取色种子 = 轮播当前页（与首页底色同一个 currentPage，整页与底栏 / 其他页同步变）。
 * 进首页先把这一组轮播图的颜色都取好，翻页时直接补间，不等解码。离开首页不再写，保留最后一张。
 */
@Composable
internal fun CarouselTintSeed(slides: List<CinemaSlide>, pager: androidx.compose.foundation.pager.PagerState, enabled: Boolean = true) {
    if (!enabled) return
    val context = LocalContext.current
    LaunchedEffect(slides, DiemuPrefs.appTint) { if (DiemuPrefs.appTint) slides.forEach { PosterColors.ensureUrgent(context, it.image) } }
    // d14（真机截图 1000025991 +「颜色啊」：首页已换色、发现页还是上一张的颜色）根因：以前 pager.currentPage 只在
    // SideEffect 的 lambda 里读——那不是组合期读取，翻页不会让本函数重组；它的参数（slides、pager）又没变，父级重组时被
    // 跳过，SideEffect 不再执行，全局种子停在旧图上。首页自己的底色另走一条（url ≠ 种子时的本地补间），所以只有首页变色。
    // 现在在组合期读当前页，翻页即重组、同一帧写入种子。
    val url = carouselSeedUrl(slides.map { it.image }, pager.currentPage)
    androidx.compose.runtime.SideEffect { AppTintSeed.url = url }
}

/** 全局取色种子 = 轮播当前页的图（越界 / 空图时取第一张）。纯函数，便于单测。 */
internal fun carouselSeedUrl(images: List<String>, currentPage: Int): String? =
    images.getOrNull(currentPage)?.takeIf { it.isNotBlank() } ?: images.firstOrNull()

/** d11：本次启动的轮播随机种子（进程内固定）。 */
internal object CarouselSession {
    val seed: Long = kotlin.random.Random.nextLong()
}

/** 按本次启动的种子打乱：同一次启动、同一 [salt] 顺序固定，冷启动换一组。纯函数（给定种子），便于单测。 */
internal fun <T> sessionShuffled(items: List<T>, salt: String, seed: Long = CarouselSession.seed): List<T> =
    items.shuffled(kotlin.random.Random(seed xor salt.hashCode().toLong()))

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
    val enabled = DiemuPrefs.appTint && !url.isNullOrBlank()
    @Suppress("UNUSED_VARIABLE") val revision = PosterColors.revision.intValue
    if (enabled) LaunchedEffect(url) { PosterColors.ensure(context, url!!) }
    val palette = if (enabled) PosterColors.palette(url!!) else null
    // d11：翻到的那张还没取到色时保留上一张的底色（不先闪回默认底色）。
    val held = remember { androidx.compose.runtime.mutableStateOf<Int?>(null) }
    val average = palette?.average ?: if (enabled) held.value else null
    if (palette != null) androidx.compose.runtime.SideEffect { held.value = palette.average }
    val target = average?.let {
        val tone = PosterColorMath.cinemaBackdrop(it, dark, DiemuPrefs.tintStrength)
        Color(if (dark) PosterColorMath.liftAboveLstar(tone, PosterColorMath.lstar(colors.backgroundWithCard.toArgb())) else tone)
    } ?: colors.backgroundWithCard
    // 轮播翻页时底色平滑过渡（COUI 选择色 300ms），不跳色。
    // d13：首页当前那张就是全局种子（AppTintSeed）时，直接用全局取色的同一条补间（GlobalTint），与发现 / 片单 / 我的 /
    // 底栏同一帧变化；否则（取色关闭等）才自己补间。
    val tone by animateColorAsState(target, AppMotion.selectColorSpec(), label = "cinemaHomeTone")
    // d14：取色开着时首页一律读全局那一条（不再要求 url == 种子——那个条件恰好在种子滞后时把首页分走了）。
    if (enabled) GlobalTint.pageNow?.let { return it }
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
    /** d10：页面顶上没有轮播大图（空状态、未配置）时为 false：顶栏一开始就是实的、图标用主文字色，不再白色图标压在浅底上看不见。 */
    overImage: Boolean = true,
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
                verticalArrangement = Arrangement.spacedBy(DiemuMaterial.SectionGap),
                content = content,
            )
        }
        val atTop by remember(list) { derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 8 } }
        LaunchedEffect(atTop) { if (atTop) NavReveal.tick++ }
        val progress = { if (!overImage) 1f else cinemaHomeBarProgress(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, fadePx) }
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
                    // d13（用户截图 1000025971「那个按钮位置不太对要和别的页面对齐」）：照 COUI TopAppBar 的槽位——
                    // 收起高 52dp（TopAppBarDefaults.CollapsedHeight）、左右 16dp（HorizontalPaddingCompact，源胶囊图标圆与
                    // 返回钮同一条竖线：胶囊自带 2dp 起始内距，所以这里 14dp）、action 之间 ActionItemSpacing。
                    Modifier.fillMaxWidth().height(io.github.suqi8.coui.kmp.basic.TopAppBarDefaults.CollapsedHeight)
                        .padding(start = if (LocalHomeSourceChip.current != null) 14.dp else 20.dp,
                            end = io.github.suqi8.coui.kmp.basic.TopAppBarDefaults.HorizontalPaddingCompact),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 操作图标：压在轮播大图上是白色，顶栏凝光出来后换成主文字色。
                    val p = if (!overImage) 1f else cinemaHomeBarProgressState(list, fadePx)
                    val sourceChip = LocalHomeSourceChip.current
                    if (sourceChip != null) {
                        // d11 统一首页：左上角源胶囊常驻（CapyPlayer 同位），取代「首页 / 动漫 / 影视」标题与来源小胶囊。
                        // d13：根因——以前胶囊 weight(1f, fill = false) 再加一个 Spacer.weight(1f)，两者平分剩余宽度、胶囊又不占满，
                        // 多出来的半份空白被留在行尾，右上「观看历史」钮因此被推离右边缘约 40dp（与其他页面的顶栏 action 不对齐）。
                        // 现在胶囊这一格占满剩余宽度（内容靠左），action 贴在 COUI 的 16dp 右边距上。
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { sourceChip(lerp(Color.White, colors.labelPrimary, p)) }
                    } else {
                        Text(title, color = colors.labelPrimary, style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1, modifier = Modifier.graphicsLayer { alpha = progress() })
                        if (!pill.isNullOrBlank()) {
                            Spacer(Modifier.width(10.dp))
                            CinemaSourcePill(pill, onPill, Modifier.graphicsLayer { alpha = progress() })
                        }
                    }
                    if (sourceChip == null) Spacer(Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(io.github.suqi8.coui.kmp.basic.TopAppBarDefaults.ActionItemSpacing),
                        verticalAlignment = Alignment.CenterVertically) {
                        actions(lerp(Color.White, colors.labelPrimary, p))
                    }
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
        colors = CardDefaults.defaultColors(),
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
    // d10：自动翻页开关与间隔来自「软件设置 → 首页」。
    val auto = DiemuPrefs.carouselAuto
    val intervalMs = DiemuPrefs.carouselSeconds * 1000L
    // d12：面板开着时不翻（面板关上后重新计时）。
    if (auto) LaunchedEffect(pager, slides.size, intervalMs, HomeSheetState.open) {
        snapshotFlow { pager.settledPage }.collectLatest { page ->
            delay(intervalMs)
            if (slides.size > 1 && list.firstVisibleItemIndex == 0 && !pager.isScrollInProgress && !HomeSheetState.open) {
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
                // d13（用户截图 1000025975「轮番图和下面这里过渡自然一点」）：更长、更缓的渐隐（缓入曲线多段色标），
                // 海报溶进取色底，不再在 62% 处陡然变实。
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(height * 0.62f).background(CinemaFadeBrush(tone)))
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
                    if (slide.ratings.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        slide.ratings.forEach { (name, score) ->
                            Text("$name ★ $score", color = colors.labelPrimary, style = COUITheme.textStyles.bodyXS.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
                        }
                    }
                    if (slide.summary.isNotBlank()) Text(slide.summary, color = colors.labelSecondary, style = COUITheme.textStyles.bodyXS,
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        // d13：截图 1000025975 的硬边根因——列表上滚时视差把整张图（连同它底部的渐隐）往下推出了槽位，槽位下沿露出的是
        // 图中段、被 clipToBounds 直接截断。槽位底部再叠一层不随视差移动的渐隐，透明度随上滚出现（静止时为 0，不压片名）。
        val fadeHeightPx = heightPx * 0.62f
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(height * 0.62f)
            .graphicsLayer { alpha = (scrolled() / (fadeHeightPx * 0.25f)).coerceIn(0f, 1f) }
            .background(CinemaFadeBrush(tone)))
        if (slides.size > 1) PageIndicator(
            pagerState = pager,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
                .graphicsLayer { alpha = cinemaCarouselTextAlpha(scrolled(), heightPx) }.testTag("cinema_carousel_dots"),
            colors = PageIndicatorDefaults.colors(dotColor = colors.labelTertiary, traceColor = colors.labelPrimary),
        )
    }
}

/**
 * 分类入口行的横版大卡（录屏「媒体库」行）。d10 材质表：有图 = 图片卡（统一圆角 + 统一底部渐变 + 白字），
 * 没图 = 内容卡实底（不再是半透明浅蓝）；选中态 = 统一主题色描边。两种状态同一尺寸、同一文字层级，图晚到按 COUI 淡入盖上。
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
    DiemuImageCard(onClick = onClick, selected = selected, modifier = modifier.width(width)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2.1f)) {
            val request = image?.takeIf { it.isNotBlank() }?.let { rememberCrossfadeRequest(it) }
            if (request != null) {
                AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                DiemuImageScrim()
            } else if (icon != null) androidx.compose.foundation.Image(
                icon, null,
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(if (selected) colors.primary else colors.labelSecondary),
                modifier = Modifier.align(Alignment.TopStart).padding(DiemuMaterial.CardPadding).size(22.dp),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(DiemuMaterial.CardPadding)) {
                Text(title, color = if (request != null) Color.White else if (selected) colors.primaryText else colors.labelPrimary,
                    style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold), maxLines = 1)
                if (!subtitle.isNullOrBlank()) Text(subtitle, color = if (request != null) Color.White.copy(alpha = 0.8f) else colors.labelSecondary,
                    style = DiemuMaterial.CardSub, maxLines = 1)
            }
        }
    }
}

/** d9：每个频道最近一次加载到的首张海报（进程内记住），频道大卡切走后仍有图。 */
internal object FeedCovers {
    val covers = androidx.compose.runtime.mutableStateMapOf<String, String>()
}

/** d13：轮播底部溶进整页底色的渐隐（近似缓入曲线的多段色标，CapyPlayer 式长渐隐）。 */
internal fun CinemaFadeBrush(tone: Color): Brush = Brush.verticalGradient(
    0f to tone.copy(alpha = 0f),
    0.25f to tone.copy(alpha = 0.10f),
    0.45f to tone.copy(alpha = 0.32f),
    0.62f to tone.copy(alpha = 0.58f),
    0.78f to tone.copy(alpha = 0.82f),
    0.9f to tone.copy(alpha = 0.95f),
    1f to tone,
)

/** 首页轮播尺寸（BoxWithConstraints 外的屏幕量）。 */
@Composable
internal fun rememberCinemaCarouselHeight(): Dp {
    val config = LocalConfiguration.current
    return remember(config.screenWidthDp, config.screenHeightDp) {
        cinemaCarouselHeight(config.screenWidthDp.dp, config.screenHeightDp.dp)
    }
}
