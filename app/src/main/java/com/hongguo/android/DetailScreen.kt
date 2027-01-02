package com.hongguo.android

import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import com.hongguo.android.ui.couiClickable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.foundation.lazy.LazyListState
import io.github.suqi8.coui.kmp.icon.extended.Reset
import io.github.suqi8.coui.kmp.icon.extended.Messages
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import com.hongguo.android.ui.AnimatedIconSwap
import com.hongguo.android.ui.AnimatedLoadingSwap
import com.hongguo.android.ui.AppHaptic
import com.hongguo.android.ui.AppMotion
import com.hongguo.android.ui.rememberAppHaptics
import com.hongguo.android.ui.coui.CouiBackButton
import com.hongguo.android.ui.coui.CouiScreenHost
import com.hongguo.android.ui.coui.topBarColor
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import com.hongguo.android.ui.coui.CouiLazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.hongguo.account.AccountViewModel
import com.hongguo.android.ui.diemuSelected
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ChipTabRow
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.SmallTopAppBar
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Close
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.Image
import io.github.suqi8.coui.kmp.icon.extended.FavoritesFill
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Sort
import io.github.suqi8.coui.kmp.icon.extended.Download
import io.github.suqi8.coui.kmp.theme.COUITheme

@Composable
internal fun DetailScreen(state: HongguoUiState, model: HongguoViewModel, accountModel: AccountViewModel) {
    CinemaDetailScreen(state = state, model = model, accountModel = accountModel, rootTag = "detail_screen")
}

/**
 * 详情页由柔焦背景、完整海报和右侧剧集资料组成；点击海报可查看原图。
 */
@Composable
internal fun CinemaDetailScreen(
    state: HongguoUiState,
    model: HongguoViewModel,
    accountModel: AccountViewModel,
    rootTag: String = "detail_screen",
) {
    // sync17：详情页按海报取色（PosterColor.kt）。种子用卡片上那张封面（列表里已经加载过、颜色多半已算好），
    // 进页面时读一次，这一次打开不中途换色。一镜到底 / 预热不受影响：包的是同一棵子树，只换配色。
    PosterTintedTheme(state.selectedCard?.cover?.trim().orEmpty(), state.detail?.cover) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // During rotation the new window bounds can arrive before the orientation changes.
        // A portrait-height measurement would clamp both landscape scroll positions.
        val wide = isWideLayout() && maxWidth >= maxHeight
        val posterWidth = if (wide) (maxHeight * .26f).coerceIn(92.dp, 124.dp) else 120.dp
        CinemaDetailContent(state, model, accountModel, rootTag, wide, posterWidth)
    }
    }
}

/** Linear blend toward [other] by [fraction] (0 = this color, 1 = [other]). */
private fun Color.blendWith(other: Color, fraction: Float): Color = Color(
    red = red + (other.red - red) * fraction,
    green = green + (other.green - green) * fraction,
    blue = blue + (other.blue - blue) * fraction,
    alpha = alpha + (other.alpha - alpha) * fraction,
)

/**
 * sync17-b「下拉露出海报」（照 CapyPlayer 录屏）：模糊大图固定在列表背后，只随正常上滚一起走，
 * 不跟 COUI overscroll 下拉移动、不缩放不拉伸；COUI 自带回弹把列表内容（含大图底边过渡带）往下推，
 * 于是露出更多海报。图层画「槽位高度 + 额外高度」并 top 对齐 Crop，下拉时下面有图可露。
 * 仍然只有这一处画模糊封面（hero item 里不再画），不会出现 round 15 的「画两遍」。
 * [scrollPx] 只在 graphicsLayer 里读，滚动不触发重组。
 */
@Composable
private fun DetailPinnedBackdrop(
    coverUrl: String,
    coverRequest: ImageRequest?,
    slotHeight: Dp,
    revealHeight: Dp,
    scrollPx: () -> Float?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .fillMaxWidth()
            // sync17-d5：只画 hero 槽位这么高（不再多画 revealHeight 那截）——多画的那截在 hero 下方只靠 hero item
            // 的 drawBehind 垫底色盖住，一旦没盖住（录屏里上滑时选集背后的模糊海报带 + 硬横线）就露出来。
            .height(slotHeight)
            .graphicsLayer {
                // 只随列表正常滚动上移；首项滚出后整层不画（不会从透明区透出来）。
                val y = scrollPx()
                alpha = if (y == null) 0f else 1f
                translationY = -(y ?: 0f)
            }
            .clip(RoundedCornerShape(0.dp))
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                // sync17-d5：底部在 hero 内部就完全融进页面底色（55% → 100% 槽位高度淡尽），槽位以下什么都不画。
                drawRect(
                    Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height * .55f, endY = size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
            .testTag("detail_pinned_backdrop"),
    ) {
        val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = 1.24f
                    scaleY = 1.24f
                    transformOrigin = TransformOrigin(0.5f, 0f)
                }
                .blur(28.dp)
        } else {
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = 1.18f
                    scaleY = 1.18f
                    alpha = 0.55f
                    transformOrigin = TransformOrigin(0.5f, 0f)
                }
        }
        Box(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                COUITheme.colorScheme.containerRed,
                COUITheme.colorScheme.backgroundWithCard,
            ))),
        )
        if (coverUrl.isNotBlank()) {
            AsyncImage(
                model = coverRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = blurModifier,
            )
        }
        // 顶部压暗（照片上的黑色 scrim，两种主题都是黑）固定在图上：0 → 0.36，槽位 48% 处 0.16，之后保持 0.16，
        // 下拉露出的部分和静止时中段一样暗，不出断层。
        val density = LocalDensity.current
        val midPx = with(density) { (slotHeight * 0.48f).toPx() }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.36f),
                    1f to Color.Black.copy(alpha = 0.16f),
                    startY = 0f,
                    endY = midPx,
                ),
            ),
        )
    }
}

/**
 * 大图底边融进页面底色的过渡带：在 hero item 里，跟内容一起被 COUI 回弹推下去。
 * 槽位 48% 以上透明（压暗在固定图层上），往下经海报下部 28% 中位色收敛后的色调（sync17），到底边是页面底色；
 * 底边以下再垫 [revealHeight] 高的页面底色，盖住固定图层多画出来的那截，静止和上滚时都看不到。
 */
@Composable
private fun DetailHeroFade(slotHeight: Dp, revealHeight: Dp, modifier: Modifier = Modifier) {
    val posterPalette = LocalPosterPalette.current
    val pageDark = COUITheme.colorScheme.isDark
    val bottomTone = remember(posterPalette, pageDark) {
        posterPalette?.let { Color(PosterColorMath.clampPageTone(it.bottomMedian, pageDark)) }
    }
    val page = COUITheme.colorScheme.backgroundWithCard
    // sync17-d：一镜到底容器的不透明底就用这一色（见 SharedContainerOrigin.containerBase）。
    SideEffect { SharedContainerOrigin.containerBase = page }
    Box(modifier.fillMaxWidth().height(slotHeight)) {
        Box(
            Modifier.fillMaxSize().background(
                bottomTone?.let { tone ->
                    Brush.verticalGradient(
                        0.48f to Color.Transparent,
                        0.8f to tone.copy(alpha = 0.6f),
                        1.0f to page,
                    )
                } ?: Brush.verticalGradient(
                    0.48f to Color.Transparent,
                    1.0f to page,
                ),
            ),
        )
        // sync17-d：垫底色改在绘制阶段画在槽位下方。sync17-b 写成子 Box `.height(revealHeight).offset(y = slotHeight)`，
        // 但父 Box 高度是 slotHeight，子项测量被约束夹到 slotHeight——只垫了一截，固定图层多画的模糊海报从下面
        // 透出来（录屏里相关作品占位、选集格子背后的模糊人像，就是这一截）。drawBehind 不受测量约束。
        Box(
            Modifier
                .matchParentSize()
                .drawBehind {
                    drawRect(page, topLeft = Offset(0f, size.height), size = Size(size.width, revealHeight.toPx()))
                },
        )
    }
}

@Composable
private fun CinemaDetailContent(
    state: HongguoUiState,
    model: HongguoViewModel,
    accountModel: AccountViewModel,
    rootTag: String,
    wide: Boolean,
    posterWidth: Dp,
) {
    val card = state.selectedCard ?: return
    val detail = state.detail
    val pageActive = LocalPageActive.current
    LaunchedEffect(card.id, detail?.id, pageActive) {
        if (pageActive && detail?.id == card.id) model.preloadReviewSummary(card.id)
    }
    // sync12：卡片上已经显示的封面（card.cover）排第一：它就在 Coil 内存缓存里，详情一打开就是同一张图，
    // 和一镜到底里卡片海报连成一张。原来优先 detail.cover，详情数据一到换成另一个地址，封面就退回灰色占位等网络。
    val coverCandidates = remember(detail?.cover, card.cover) {
        listOfNotNull(card.cover, detail?.cover).map(String::trim).filter(String::isNotEmpty).distinct()
    }
    var failedCoverUrls by remember(card.id, coverCandidates) { mutableStateOf(emptySet<String>()) }
    val coverUrl = coverCandidates.firstOrNull { it !in failedCoverUrls }.orEmpty()
    val coverContext = LocalContext.current
    val coverRequest = remember(coverContext, coverUrl) {
        coverUrl.takeIf(String::isNotEmpty)?.let { url ->
            ImageRequest.Builder(coverContext).data(url).crossfade(AppMotion.ImageCrossfadeMillis)
                .apply {
                    // 卡片封面加载失败、退到 detail.cover 时，先用卡片那张（若在内存缓存里）垫着，不出现空白。
                    val cardCover = card.cover.trim()
                    // d10：同一地址也挂（卡片那张是小尺寸，详情要大图，Coil 判尺寸不够会重新解码 → 空容器等图）。
                    if (cardCover.isNotEmpty()) placeholderMemoryCacheKey(cardCover)
                }
                .build()
        }
    }
    var posterLoaded by remember(card.id, coverUrl) { mutableStateOf(false) }
    val title = detail?.title?.takeIf { it.isNotBlank() } ?: card.title
    val totalEpisodes = detail?.episodes?.size ?: card.episodeCount
    val favorite = state.chaseFavorites.any { it.entry.card.id == card.id }

    var range by rememberSaveable(card.id) { mutableIntStateOf(-1) }
    var reverseOrder by rememberSaveable(card.id) { mutableStateOf(false) }
    var summaryExpanded by rememberSaveable(card.id) { mutableStateOf(false) }
    var posterPreviewOpen by rememberSaveable(card.id) { mutableStateOf(false) }
    var reviewsOpen by rememberSaveable(card.id) { mutableStateOf(false) }
    var downloadPickerOpen by rememberSaveable(card.id) { mutableStateOf(false) }
    // The hero geometry is frozen at the project's fixed 3:4 poster ratio. The loaded poster's
    // intrinsic ratio must not resize the hero (and with it the backdrop height and the list's
    // scroll anchor) once content is on screen; the poster itself is fitted inside the box.
    val posterRatio = 0.75f

    val portraitList = rememberLazyListState()
    val wideInfoList = rememberLazyListState()
    val wideEpisodeList = rememberLazyListState()
    val infoList = if (wide) wideInfoList else portraitList
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val posterTop = statusTop + 52.dp
    val posterHeight = posterWidth / posterRatio
    // Exactly the foreground hero row's height (posterTop + posterHeight + its 4.dp bottom
    // padding), so the ambient backdrop and the foreground never disagree about the hero's size.
    val backdropHeight = posterTop + posterHeight + 4.dp
    // 下拉能露出的额外海报高度：半屏。COUI 的拖拽阻尼按整屏高度收敛（COUI 回弹阻尼，原样未改），
    // 实际手指下拉一般到不了半屏；超过时露出的是页面底色，过渡带照样无断层。
    val pullRevealHeight = LocalWindowInfo.current.containerDpSize.height * 0.5f
    // One scroll behaviour for the whole page: it consumes the lists' nested scroll (so the
    // COUI overscroll bounce has somewhere to go) and drives the top bar's progressive glow.
    val scrollBehavior = COUIScrollBehavior()
    val episodeLabel = detail?.episodes?.getOrNull(state.episodePosition)?.index
        ?: detail?.episodes?.firstOrNull()?.index

    val allDownloads by model.downloadManager.downloads.collectAsStateWithLifecycle()
    val downloadedEpisodeIds = remember(card.id, allDownloads) {
        allDownloads.filter { it.series.id == card.id && it.state == DownloadState.COMPLETED }
            .mapTo(HashSet()) { it.episode.id }
    }
    val activeDownloadCount = remember(card.id, allDownloads) {
        allDownloads.count { it.series.id == card.id && it.state in setOf(DownloadState.QUEUED, DownloadState.DOWNLOADING) }
    }

    val episodes: LazyListScope.() -> Unit = {
        if (detail != null) {
            detailEpisodes(
                detail = detail,
                episodePosition = state.episodePosition,
                range = range,
                reverseOrder = reverseOrder,
                downloadedEpisodeIds = downloadedEpisodeIds,
                activeDownloadCount = activeDownloadCount,
                onRange = { range = it },
                onToggleSort = {
                    reverseOrder = !reverseOrder
                    range = -1
                },
                onPlay = model::playEpisode,
                onDownload = { downloadPickerOpen = true },
            )
        }
    }
    // d8（照 CapyPlayer 录屏）：竖屏是全宽大海报 + 大字片名 + 白色续播胶囊 + 圆形操作行 + 两行简介 + 横向选集；
    // 宽屏仍是左右两栏的旧版。
    val screenSize = LocalWindowInfo.current.containerDpSize
    val heroSlot = CinemaHeroGeometry.slotHeight(screenSize.width, screenSize.height, DramaPosterRatio)
    val heroSlotPx = with(androidx.compose.ui.platform.LocalDensity.current) { heroSlot.toPx() }
    val titleShown by remember(portraitList, heroSlotPx) {
        androidx.compose.runtime.derivedStateOf {
            cinemaTitleVisible(portraitList.firstVisibleItemIndex, portraitList.firstVisibleItemScrollOffset, heroSlotPx * 0.72f)
        }
    }
    val historyEntry = state.history.firstOrNull { it.card.id == card.id }
    val infoPane: @Composable () -> Unit = if (!wide) ({
        CinemaDramaPortrait(
            state = state, model = model, accountModel = accountModel, card = card, detail = detail, title = title,
            totalEpisodes = totalEpisodes, episodeLabel = episodeLabel, favorite = favorite, historyEntry = historyEntry,
            coverUrl = coverUrl, coverRequest = coverRequest, list = portraitList, rootTag = rootTag,
            heroSlot = heroSlot, frameHeight = CinemaHeroGeometry.frameHeight(screenSize.width, DramaPosterRatio),
            reverseOrder = reverseOrder, summaryExpanded = summaryExpanded,
            downloadedEpisodeIds = downloadedEpisodeIds, activeDownloadCount = activeDownloadCount,
            onToggleSummary = { summaryExpanded = !summaryExpanded },
            onToggleSort = { reverseOrder = !reverseOrder },
            onPosterLoaded = {
                posterLoaded = true
                if (PosterColors.palette(coverUrl) == null) PosterColors.ensureUrgent(coverContext, coverUrl)
            },
            onPosterFailed = { failedCoverUrls = failedCoverUrls + coverUrl },
            onReviews = { reviewsOpen = true },
            onDownload = { downloadPickerOpen = true },
            onPoster = { if (posterLoaded) posterPreviewOpen = true },
            scrollBehavior = scrollBehavior,
        )
    }) else ({
        // No private backdrop here: the surrounding CouiScreenHost records the page and
        // publishes it through LocalPageBackdrop, so the top bar's glow and in-page panel
        // blurs sample the host's layer. Recording this scrolling column into a backdrop
        // nobody consumed made pull-downs surface blank frames instead of the page.
        Box(Modifier.fillMaxSize().background(COUITheme.colorScheme.backgroundWithCard)) {
            // sync17-b：模糊封面固定在列表背后，只跟真实滚动上移（下拉时不动，露出更多海报）。
            // 和 round 15 的「画两遍」不同：hero item 里不再画封面，只画过渡带，并用底色垫住图层多画的那截，
            // 所以封面只有这一份，也不会从列表的透明区透出来。
            DetailPinnedBackdrop(
                coverUrl = coverUrl,
                coverRequest = coverRequest,
                slotHeight = backdropHeight,
                revealHeight = pullRevealHeight,
                scrollPx = { if (infoList.firstVisibleItemIndex == 0) infoList.firstVisibleItemScrollOffset.toFloat() else null },
            )
            CouiLazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .then(if (wide) Modifier else Modifier.testTag(rootTag)),
                state = infoList,
                contentPadding = PaddingValues(bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Full-bleed backdrop, uncut poster and adjacent detail information
                item(key = "hero") {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        // sync17-b：round 16 的向上渐变条去掉——下拉露出的是固定在背后的海报
                        // （DetailPinnedBackdrop），这里只放跟内容一起走的底边过渡带。
                        DetailHeroFade(slotHeight = backdropHeight, revealHeight = pullRevealHeight)

                        // Foreground A1 Hero: Left uncut vertical poster + Right title, single-line meta & 2+1 stats bento
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = posterTop, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            val posterShape = DramaPosterShape
                            Box(
                                modifier = Modifier
                                    .width(posterWidth)
                                    .aspectRatio(posterRatio)
                                    // sync17-c：一镜到底海报层的落点（转场中海报层在画时它自己隐去，落定前交叉淡化接回）。
                                    .sharedPosterTarget(dramaSharedKey(card.id))
                                    .shadow(
                                        elevation = 16.dp,
                                        shape = posterShape,
                                        ambientColor = Color.Black.copy(alpha = 0.42f),
                                        spotColor = Color.Black.copy(alpha = 0.42f),
                                    )
                                    .clip(posterShape)
                                    // Poster placeholder behind the image: neutral COUI container, not a fixed dark hex.
                                    .background(COUITheme.colorScheme.containerSolid)
                                    .border(1.dp, COUITheme.colorScheme.labelOnColor.copy(alpha = 0.24f), posterShape)
                                    .testTag("detail_poster")
                                    .couiClickable(enabled = posterLoaded) { posterPreviewOpen = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!posterLoaded) {
                                    Icon(
                                        imageVector = COUIIcons.Image,
                                        contentDescription = if (coverUrl.isEmpty()) "$title 海报不可用" else null,
                                        modifier = Modifier.size(28.dp),
                                        tint = COUITheme.colorScheme.labelSecondary.copy(alpha = 0.45f),
                                    )
                                }
                                if (coverUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = coverRequest,
                                        contentDescription = "$title 完整海报",
                                        contentScale = ContentScale.Fit,
                                        onError = { failedCoverUrls = failedCoverUrls + coverUrl },
                                        onSuccess = {
                                            posterLoaded = true
                                            // sync17-b：列表从没显示过这张海报（缓存全未命中）时，详情自己加载完立刻补取色，颜色按 COUI 曲线过渡进来。
                                            if (PosterColors.palette(coverUrl) == null) PosterColors.ensureUrgent(coverContext, coverUrl)
                                        },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                if (posterLoaded) {
                                    Surface(
                                        shape = CircleShape,
                                        color = Color.Black.copy(alpha = 0.54f),
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(6.dp),
                                    ) {
                                        Text(text = "看原图",
                                            style = COUITheme.textStyles.tag,
                                            color = COUITheme.colorScheme.labelOnColor.copy(alpha = 0.92f),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = posterHeight),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(
                                        text = title,
                                        color = COUITheme.colorScheme.labelPrimary,
                                        style = COUITheme.textStyles.headlineXS.copy(
                                            fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Black,
                                        ),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = when {
                                                totalEpisodes > 0 -> "全 $totalEpisodes 集"
                                                state.loadingDetail -> "正在读取剧集"
                                                else -> "短剧详情"
                                            },
                                            color = COUITheme.colorScheme.labelSecondary,
                                            style = COUITheme.textStyles.bodyXS,
                                            maxLines = 1,
                                        )
                                        if (episodeLabel != null) {
                                            Text("·", color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyXS)
                                            Text(
                                                text = "看至第 $episodeLabel 集",
                                                color = AccentInk,
                                                style = COUITheme.textStyles.bodyXS,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }

                                // sync17-c：数据没到时按同样结构预留统计卡的高度（不可见占位），到了原位淡入——
                                // 以前这块凭空长出来，把右栏撑高、带着下面整页往下跳。
                                Crossfade(
                                    targetState = detail?.id == card.id,
                                    animationSpec = AppMotion.fadeSpec(),
                                    label = "detail stats",
                                    modifier = Modifier.padding(top = 10.dp),
                                ) { loaded ->
                                    if (loaded && detail != null) {
                                        SeriesReviewStats(
                                            detail = detail,
                                            reviewCount = state.reviewCount,
                                            onReviews = { reviewsOpen = true },
                                        )
                                    } else {
                                        Box(Modifier.alpha(0f).clearAndSetSemantics { }) {
                                            SeriesReviewStats(detail = statsPlaceholder(card.id), reviewCount = null, onReviews = {})
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Primary Action Row cleanly below the Hero
                item(key = "title_and_actions") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    ) {
                        DetailActions(card, detail, favorite, episodeLabel, state.loadingDetail, model, accountModel)
                    }
                }

                // sync17-c：首次打开、详情还没到时，不再只放一行转圈（数据一到简介 / 相关作品整块闪入、把选集往下推），
                // 而是按真实结构给简介、相关作品预留同样高度的占位，数据到了在原位淡入，已显示的东西不挪位置。
                val firstLoad = !wide && detail == null && state.loadingDetail
                if (!wide && !firstLoad) detailLoadState(state, model)

                // 简介、相关作品：占位与正文是同一格（同一 key、同一个 Crossfade），数据到了原位交叉淡化，格子不重排。
                // 详情已在缓存里（首帧就有）时 Crossfade 直接显示正文，不播淡入。
                val summaryText = detail?.summary?.takeIf { it.isNotBlank() }
                if (firstLoad || summaryText != null) {
                    item(key = "summary") {
                        Crossfade(
                            targetState = summaryText,
                            animationSpec = AppMotion.fadeSpec(),
                            label = "detail summary",
                            modifier = Modifier.animateItem(
                                fadeInSpec = AppMotion.fadeSpec(),
                                placementSpec = detailGlideSpec(),
                                fadeOutSpec = AppMotion.fadeSpec(),
                            ).padding(horizontal = 16.dp),
                        ) { text ->
                            if (text != null) DetailSummary(text, summaryExpanded, { summaryExpanded = !summaryExpanded })
                            else DetailSummarySkeleton()
                        }
                    }
                }
                // sync17-d2：相关作品另走一个请求，确认有内容之前不占位（用户真机：三块灰占位像大灰块，空时收起整段上移）。
                // 有内容时这一格按 COUI 整页弹簧淡入、下面各段平滑让位（detailGlideSpec），不再先占位再收起。
                if (detail != null && state.related.isNotEmpty()) {
                    item(key = "related") {
                        Box(
                            Modifier.animateItem(
                                // sync17-d6：先让下面的选集滑开、再淡入。以前淡入与让位同时开始，新格子在原位一出现就半透明地
                                // 画在还没挪开的选集上（真机录屏 sync17-d4 0:04.9、0:07 的重影）。延迟≈主弹簧（response 0.3s）大半程。
                                fadeInSpec = androidx.compose.animation.core.tween(
                                    durationMillis = AppMotion.FadeMillis,
                                    delayMillis = RelatedFadeDelayMillis,
                                    easing = AppMotion.FadeEasing,
                                ),
                                placementSpec = detailGlideSpec(),
                                fadeOutSpec = AppMotion.fadeSpec(),
                            ),
                        ) {
                            RelatedWorksSection(state, model, accountModel, horizontalPadding = 16)
                        }
                    }
                }

                if (detail != null) {
                    // Section appearance (round 15): these sections materialize
                    // asynchronously when the detail payload lands — 相关作品
                    // used to pop in within one frame and shove the episode
                    // grid down mid-scroll, which the round-13 recording reads
                    // as the detail page's internal "ghosting". They now fade
                    // in on the shared fade tier (a single translucent layer
                    // over the opaque page background — never two contents in
                    // the same pixels) while the items below glide to their
                    // new positions on the shared placement spring instead of
                    // being shoved. Items present at first composition do not
                    // animate; only later arrivals do.
                    if (detail.cast.isNotEmpty()) {
                        item(key = "cast") {
                            Box(
                                Modifier.animateItem(
                                    fadeInSpec = AppMotion.fadeSpec(),
                                    placementSpec = detailGlideSpec(),
                                    fadeOutSpec = AppMotion.fadeSpec(),
                                ).padding(horizontal = 16.dp),
                            ) {
                                CastSection(detail.cast)
                            }
                        }
                    }

                    if (!wide) episodes()
                }
            }

            // Portrait gets its back button from the host's top bar; the wide layout has no
            // top bar, so it keeps the floating button over the info pane.
            if (wide) {
                Box(Modifier.align(Alignment.TopStart)
                    .padding(horizontal = 10.dp, vertical = 6.dp)) {
                    CouiBackButton(
                        onClick = model::closeDetail,
                        modifier = Modifier.testTag("detail_back"),
                        tint = COUITheme.colorScheme.labelOnColor,
                    )
                }
            }

            // Keep light status-bar icons while the blurred backdrop or landscape poster lightbox is behind the bar.
            DetailStatusBar(infoList, backdropHeight - 48.dp, forceUnderBar = wide && posterPreviewOpen)
        }
    })

    // The page lives in CouiScreenHost like the other full pages: the host records the
    // content into the page backdrop (consumed by the top bar glow below and by panel
    // blurs inside the page) and the portrait top bar is a real COUI bar — transparent
    // over the hero, with the progressive TopAppBarGlow taking over as the list scrolls.
    // The wide layout keeps its floating back button and gets no top bar.
    val detailScrollPx: () -> Float = {
        if (infoList.firstVisibleItemIndex > 0) Float.MAX_VALUE else infoList.firstVisibleItemScrollOffset.toFloat()
    }
    CouiScreenHost(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            if (!wide) {
                // d8：上滑过大海报后顶栏出现小标题（录屏 0:15–0:17），淡入淡出同 COUI 淡化档。
                val titleAlpha by androidx.compose.animation.core.animateFloatAsState(
                    if (titleShown) 1f else 0f, AppMotion.fadeSpec(), label = "detailTitle")
                SmallTopAppBar(
                    title = title,
                    titleColor = COUITheme.colorScheme.labelPrimary.copy(alpha = titleAlpha),
                    color = topBarColor(),
                    // sync17-d2「顶部重影」：COUI 凝光（TopAppBarGlow）在顶栏区域画一份页面背景层的模糊副本，它的采样与
                    // 实时内容（含 COUI 回弹位移）不同步，于是顶栏下出现第二份模糊的标题 / 封面。详情页顶栏不再采样任何
                    // 背景层，只保留 TopAppBarGlow 的渐变底（同一组 COUI 色标：顶 1 → 60% 处 0.7 → 底 0，同样按滚动 30dp 淡入），
                    // 内容滑进状态栏时被页面底色渐隐盖住，画面里始终只有实时内容一份。
                    glow = detailTopFade({ detailScrollPx() }),
                    navigationIcon = {
                        CouiBackButton(
                            onClick = model::closeDetail,
                            modifier = Modifier.testTag("detail_back"),
                            // d12：与影视 / 动漫详情同一颗 COUI 顶栏材质钮，箭头始终 labelPrimary（玻璃底上可读），不再白箭头切换。
                            tint = COUITheme.colorScheme.labelPrimary,
                        )
                    },
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { _ ->
        if (wide) {
            Row(Modifier.fillMaxSize().background(COUITheme.colorScheme.backgroundWithCard).testTag(rootTag).statusBarsPadding()) {
                Box(Modifier.weight(1f).fillMaxHeight()) { infoPane() }
                Box(Modifier.width(1.dp).fillMaxHeight().background(COUITheme.colorScheme.divider))
                CouiLazyColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    state = wideEpisodeList,
                    contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    detailLoadState(state, model)
                    episodes()
                }
            }
        } else {
            infoPane()
        }
    }

    if (detail != null && detail.id == card.id) {
        SeriesReviewsOverlay(
            seriesId = detail.id, seriesTitle = title, landscape = wide, visible = reviewsOpen && pageActive,
            initialPage = state.reviewFirstPage, onDismiss = { reviewsOpen = false },
            pageLoader = { offset -> model.loadSeriesReviews(card.id, offset) },
        )
        if (downloadPickerOpen && pageActive && detail.episodes.isNotEmpty()) {
            val downloadDetail = if (detail.cover == coverUrl) detail else detail.copy(cover = coverUrl)
            DownloadEpisodePicker(
                detail = downloadDetail,
                quality = state.playbackQuality,
                manager = model.downloadManager,
                currentEpisodeIndex = state.episodePosition.coerceAtLeast(0),
                onOpenManager = {
                    downloadPickerOpen = false
                    model.closeDetail()
                    model.openDownloadManager()
                },
                onDismiss = { downloadPickerOpen = false },
            )
        }
    }

    if (posterPreviewOpen && posterLoaded) {
        DetailPosterLightbox(
            url = coverUrl,
            title = title,
            wide = wide,
            onDismiss = { posterPreviewOpen = false },
        )
    }
}

private fun LazyListScope.detailLoadState(state: HongguoUiState, model: HongguoViewModel) {
    if (state.loadingDetail) {
        item(key = "loading") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // COUI 圆形进度条没有 color 参数，用 loadingViewColors 指定弧线颜色；轨道透明，与原来一致。
                CircularProgressIndicator(
                    colors = ProgressIndicatorDefaults.loadingViewColors(
                        foregroundColor = COUITheme.colorScheme.primaryText, backgroundColor = Color.Transparent),
                    strokeWidth = 2.dp, size = 20.dp)
                Text("正在获取完整选集…",
                    style = COUITheme.textStyles.bodyM,
                    modifier = Modifier.padding(start = 10.dp),
                    color = COUITheme.colorScheme.labelSecondary
                )
            }
        }
    }

    state.detailError?.let { error ->
        item(key = "error") {
            Box(Modifier.padding(horizontal = 16.dp)) { FailurePanel(error, model::retryDetails) }
        }
    }
}

@Composable
private fun DetailActions(
    card: DramaCard,
    detail: DramaDetail?,
    favorite: Boolean,
    episodeLabel: Int?,
    loading: Boolean,
    model: HongguoViewModel,
    accountModel: AccountViewModel,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = model::openPlayer,
            enabled = detail != null && detail.episodes.isNotEmpty(),
            colors = ButtonDefaults.buttonColorsPrimary(color = COUITheme.colorScheme.primary, contentColor = COUITheme.colorScheme.onPrimary),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("open_player"),
        ) {
            Icon(COUIIcons.Play, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(text = when {
                    episodeLabel != null -> "立即播放 第 $episodeLabel 集"
                    detail != null -> "暂无可播放剧集"
                    loading -> "正在读取选集…"
                    else -> "暂时无法播放"
                },
                style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        val accountState by accountModel.state.collectAsStateWithLifecycle()
        val busy = card.id in accountState.favoriteBusyIds
        val uncertain = card.id in accountState.favoriteUncertainIds
        val favoriteLabel = when {
            busy -> "正在同步收藏"
            uncertain -> "核对收藏状态"
            favorite -> "取消收藏"
            else -> "加入收藏"
        }
        val favoriteColor = if (favorite) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelPrimary
        // The favorite toggle is one of the page's primary actions, so it is COUI's
        // Button (the library component for the ColorOS control), not a clickable
        // Surface: same fills, busy spinner and label; the 1.dp outline the Surface
        // carried is kept as a border over the Button's capsule.
        val favoriteHaptics = rememberAppHaptics()
        Button(
            onClick = { favoriteHaptics(AppHaptic.Tap); model.toggleFavorite(card) },
            enabled = !busy,
            colors = ButtonDefaults.buttonColors(
                color = if (favorite) COUITheme.colorScheme.containerRed else COUITheme.colorScheme.cardBackground,
                contentColor = favoriteColor,
            ),
            minWidth = ButtonDefaults.MinWidthSmall,
            minHeight = 48.dp,
            insideMargin = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            modifier = Modifier
                .border(1.dp, COUITheme.colorScheme.divider, CircleShape)
                .testTag("favorite_toggle")
                .semantics { contentDescription = favoriteLabel },
        ) {
            // 图标 ↔ 转圈与收藏状态互换都走第十三轮的共享状态切换规格（StateSwap.kt），
            // 不再硬换；文字标签同档淡化。忙碌 / 核对 / 收藏三态与文案一字未动。
            AnimatedLoadingSwap(
                loading = busy,
                spinner = {
                    CircularProgressIndicator(
                        colors = ProgressIndicatorDefaults.loadingViewColors(
                            foregroundColor = favoriteColor, backgroundColor = Color.Transparent,
                        ),
                        strokeWidth = 2.dp,
                        size = 18.dp,
                    )
                },
                content = {
                    AnimatedIconSwap(favorite) { fav ->
                        Icon(
                            imageVector = if (fav) COUIIcons.FavoritesFill else COUIIcons.Favorites,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = if (fav) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelPrimary,
                        )
                    }
                },
            )
            Spacer(Modifier.width(5.dp))
            AnimatedContent(
                targetState = if (uncertain) "核对" else if (favorite) "已收藏" else "收藏",
                transitionSpec = { fadeIn(AppMotion.stateFadeSpec()) togetherWith fadeOut(AppMotion.stateFadeSpec()) },
                label = "favoriteToggleLabel",
            ) { label ->
                Text(
                    text = label,
                    color = favoriteColor,
                    style = COUITheme.textStyles.bodyM,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 简介：三行折叠，超过 68 字给「展开 / 收起」。 */
@Composable
private fun DetailSummary(
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("简介",
                style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold),
                color = COUITheme.colorScheme.labelPrimary
            )
            if (summary.length > 68) {
                // COUI 第十九轮：COUI 无底色 TextButton，尺寸、内边距、字号、颜色沿用原手绘版本。
                TextButton(
                    text = if (expanded) "收起" else "展开",
                    onClick = onToggle,
                    modifier = Modifier.testTag("detail_summary_toggle"),
                    minWidth = 0.dp,
                    minHeight = 0.dp,
                    colors = ButtonDefaults.textButtonColorsBorderless(textColor = COUITheme.colorScheme.primaryText),
                    insideMargin = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    textStyle = COUITheme.textStyles.bodyXS.copy(fontWeight = FontWeight.Medium),
                    materialBackdrop = false,
                )
            }
        }
        Text(text = summary,
            style = COUITheme.textStyles.bodyM.copy(lineHeight = 22.sp),
            color = COUITheme.colorScheme.labelSecondary,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 详情与播放器共用的集号格。剧照仅作背景，缺图或加载失败时集号仍可见。 */
@Composable
internal fun EpisodeGridTile(
    episode: Episode,
    selected: Boolean,
    cached: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    overVideo: Boolean = false,
) {
    val colors = COUITheme.colorScheme
    val request = rememberCrossfadeRequest(episode.cover)
    var loaded by remember(request) { mutableStateOf(false) }
    val radius = 12.dp
    Surface(
        onClick = onClick,
        shape = SquircleShape(radius),
        color = when {
            selected -> colors.primary
            overVideo -> colors.labelOnColor.copy(alpha = .10f)
            else -> colors.container4
        },
        modifier = modifier.diemuSelected(selected && loaded, radius).semantics {
            this.selected = selected
            if (cached) stateDescription = "已缓存"
        },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (request != null) {
                AsyncImage(
                    model = request, contentDescription = null,
                    modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop,
                    onSuccess = { loaded = true }, onError = { loaded = false },
                )
            }
            if (loaded) {
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0f to Color.Transparent, 1f to Color.Black.copy(alpha = .76f),
                )))
            }
            Text(
                text = episode.index.toString(),
                style = COUITheme.textStyles.bodyM,
                color = when {
                    loaded -> colors.labelOnColor
                    selected -> colors.onPrimary
                    overVideo -> colors.labelOnColor
                    else -> colors.labelPrimary
                },
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                modifier = if (loaded) Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 6.dp) else Modifier,
            )
            if (cached) {
                Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 9.dp).size(6.dp).clip(CircleShape)
                    .background(if (selected) colors.labelOnColor else if (overVideo) colors.primary else StatusOk))
            }
        }
    }
}

/**
 * 选集：范围 Tab、正序 / 倒序；有剧照用三列，无图保留紧凑集号网格。竖屏作为主列表的分节，横屏放进右栏列表，
 * 两种布局共用这一份实现（避免复制两份选集网格）。
 */
private fun LazyListScope.detailEpisodes(
    detail: DramaDetail,
    episodePosition: Int,
    range: Int,
    reverseOrder: Boolean,
    downloadedEpisodeIds: Set<String>,
    activeDownloadCount: Int,
    onRange: (Int) -> Unit,
    onToggleSort: () -> Unit,
    onPlay: (Int) -> Unit,
    onDownload: () -> Unit,
) {
    if (detail.episodes.isEmpty()) return
    val orderedIndices = if (reverseOrder) detail.episodes.indices.reversed() else detail.episodes.indices.toList()
    val ranges = orderedIndices.chunked(30)
    val currentRange = if (range in ranges.indices) range
    else ranges.indexOfFirst { episodePosition in it }.coerceAtLeast(0)

    item(key = "episode_header") {
        Row(
            // Placement spring only, no fades (round 15): the header and the
            // grid glide when a section appears above them, but a range/sort
            // switch swaps the rows' content hard — fading rows out and in at
            // the same grid slots would cross-fade two episode grids in the
            // same pixels, the exact double-exposure this round removes.
            modifier = Modifier.animateItem(
                fadeInSpec = null,
                placementSpec = detailGlideSpec(),
                fadeOutSpec = null,
            ).fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("选集",
                style = COUITheme.textStyles.headlineS.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                color = COUITheme.colorScheme.labelPrimary
            )
            // COUI 第二十轮（B5）：选集范围改用 COUI ChipTabRow（COUIChipTabLayout 胶囊 tab，自带横向
            // 滚动、边缘渐隐、点选被截断的胶囊会自动滚入视野）。只有一段时不显示，与原来一致。
            if (ranges.size > 1) {
                val rangeLabels = ranges.map { indices ->
                    "${detail.episodes[indices.first()].index}-${detail.episodes[indices.last()].index}"
                }
                ChipTabRow(
                    tabs = rangeLabels,
                    selectedTabIndex = currentRange,
                    onTabSelected = onRange,
                    modifier = Modifier.weight(1f).testTag("episode_ranges"),
                    // 头部行已有 16dp 页边距，胶囊不再叠库默认的 16dp 内缩。
                    horizontalPadding = 0.dp,
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (detail.episodes.size > 1) {
                // COUI 第十九轮：COUI 无底色 Button（内容 lambda 放图标 + 文字），尺寸、间距、颜色沿用原值。
                Button(
                    onClick = onToggleSort,
                    modifier = Modifier.testTag("detail_episode_sort"),
                    minWidth = 0.dp,
                    minHeight = 0.dp,
                    colors = ButtonDefaults.buttonColors(color = Color.Transparent, disabledColor = Color.Transparent,
                        contentColor = COUITheme.colorScheme.labelSecondary),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    materialBackdrop = false,
                ) {
                    Icon(COUIIcons.Sort, null, Modifier.size(14.dp), tint = COUITheme.colorScheme.labelSecondary)
                    Spacer(Modifier.width(3.dp))
                    Text(if (reverseOrder) "倒序" else "正序",
                        style = COUITheme.textStyles.bodyXS,
                        color = COUITheme.colorScheme.labelSecondary
                    )
                }
            }
            val downloadLabel = when {
                activeDownloadCount > 0 -> "缓存中"
                downloadedEpisodeIds.isNotEmpty() -> "已下${downloadedEpisodeIds.size}"
                else -> "下载"
            }
            // 上游 #53 下载入口：与「正序/倒序」同一种 COUI 无底色按钮，主题色图标与文字。
            Button(
                onClick = onDownload,
                modifier = Modifier.testTag("detail_download"),
                minWidth = 0.dp,
                minHeight = 0.dp,
                colors = ButtonDefaults.buttonColors(color = Color.Transparent, disabledColor = Color.Transparent,
                    contentColor = COUITheme.colorScheme.primaryText),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                materialBackdrop = false,
            ) {
                Icon(COUIIcons.Download, null, Modifier.size(14.dp), tint = COUITheme.colorScheme.primaryText)
                Spacer(Modifier.width(3.dp))
                Text(downloadLabel, style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.primaryText, maxLines = 1)
            }
        }
    }

    val activeIndices = ranges.getOrElse(currentRange) { emptyList() }
    val columns = if (detail.episodes.any { it.cover.isNotBlank() }) 3 else 6
    items(activeIndices.chunked(columns), key = { "ep_row_${it.first()}_$reverseOrder" }) { row ->
        Row(
            modifier = Modifier.animateItem(
                fadeInSpec = null,
                placementSpec = detailGlideSpec(),
                fadeOutSpec = null,
            ).fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            row.forEach { index ->
                val episode = detail.episodes[index]
                EpisodeGridTile(
                    episode = episode,
                    selected = episodePosition == index,
                    cached = episode.id in downloadedEpisodeIds,
                    onClick = { onPlay(index) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        .then(if (columns == 3) Modifier.aspectRatio(16f / 9f) else Modifier)
                        .testTag("episode_$index"),
                )
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/**
 * 海报原图全屏查看。COUI 没有全屏图片查看器：OverlayDialog / WindowDialog 都是带标题、
 * 摘要与按钮栏的定宽提示框（DialogDefaults.MaxWidth），装不下全屏原图，所以这里保留
 * androidx Dialog 只做全屏窗口宿主，窗口内的关闭按钮与文字已是 COUI 组件与 COUI 颜色；
 * 背景是盖在照片上的纯黑遮罩（照片面常暗，深浅主题下都保持黑色），不是 UI 配色。
 */
@Composable
internal fun DetailPosterLightbox(url: String, title: String, wide: Boolean, onDismiss: () -> Unit) {
    // d10：进出都有过渡（录屏 d9 00:20 黑底硬切、关闭时半透明叠影）：窗口自身不压暗，黑底淡入淡出，
    // 海报从 0.92 缩放 + 淡入（COUI 小弹簧，无回弹），关闭先播完退出动画再关 Dialog。
    val shown = remember { androidx.compose.animation.core.MutableTransitionState(false) }
    LaunchedEffect(Unit) { shown.targetState = true }
    val close = { shown.targetState = false }
    LaunchedEffect(shown.currentState, shown.targetState, shown.isIdle) {
        if (!shown.targetState && !shown.currentState && shown.isIdle) onDismiss()
    }
    // 上游：旋转时按横竖屏重建 Dialog，否则 window 的 decorFitsSystemWindows 不会跟着变。
    key(wide) {
        Dialog(
            onDismissRequest = close,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                // 横屏让遮罩铺到状态栏区域；竖屏保持原来的窗口内边距。
                decorFitsSystemWindows = !wide,
            ),
        ) {
            val view = LocalView.current
            LaunchedEffect(Unit) {
                (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0f)
            }
            androidx.compose.animation.AnimatedVisibility(shown,
                enter = androidx.compose.animation.fadeIn(AppMotion.fadeSpec()),
                exit = androidx.compose.animation.fadeOut(AppMotion.fadeSpec())) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (wide) 0.36f else 0.92f))
                    .clickable(onClick = close)
                    .testTag("detail_poster_lightbox"),
                contentAlignment = Alignment.Center,
            ) {
                if (wide) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(AppMotion.ImageCrossfadeMillis).build(),
                        contentDescription = "$title 原图海报",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(AppMotion.ImageCrossfadeMillis).build(),
                            contentDescription = "$title 原图海报",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .animateEnterExit(
                                    enter = androidx.compose.animation.scaleIn(AppMotion.springSpec(), initialScale = 0.92f),
                                    exit = androidx.compose.animation.scaleOut(AppMotion.springSpec(), targetScale = 0.92f),
                                )
                                .clip(DramaPosterShape),
                        )
                        Text(text = "完整海报 · 点击任意位置关闭",
                            style = COUITheme.textStyles.bodyXS,
                            color = COUITheme.colorScheme.labelOnColor.copy(alpha = 0.72f)
                        )
                    }
                    IconButton(
                        onClick = close,
                        material = false,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(16.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(COUITheme.colorScheme.labelOnColor.copy(alpha = 0.14f)),
                    ) {
                        Icon(COUIIcons.Close, contentDescription = "关闭原图", tint = COUITheme.colorScheme.labelOnColor)
                    }
                }
            }
            }
        }
    }
}
/** 演员表: 横向头像行，点击演员展开简介；上游未返回数据时隐藏。 */
@Composable
internal fun CastSection(cast: List<CastMember>) {
    var expandedId by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("演员表",
            style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold),
            color = COUITheme.colorScheme.labelPrimary
        )
        LazyRow(flingBehavior = rememberCOUIFlingBehavior(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(cast, key = { it.id }) { member ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .width(68.dp)
                        .couiClickable(enabled = member.intro.isNotBlank()) {
                            expandedId = if (expandedId == member.id) null else member.id
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(COUITheme.colorScheme.container4)
                            .border(1.dp, COUITheme.colorScheme.divider, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (member.avatar.isNotBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(LocalContext.current).data(member.avatar).crossfade(AppMotion.ImageCrossfadeMillis).build(),
                                contentDescription = member.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(CircleShape),
                            )
                        } else {
                            Text(member.name.take(1),
                                style = COUITheme.textStyles.headlineS.copy(fontWeight = FontWeight.SemiBold),
                                color = COUITheme.colorScheme.labelPrimary
                            )
                        }
                    }
                    Text(text = member.name,
                        style = COUITheme.textStyles.bodyXS.copy(fontWeight = FontWeight.SemiBold),
                        color = COUITheme.colorScheme.labelPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(text = if (member.role.isBlank()) "演员" else "饰 ${member.role}",
                        style = COUITheme.textStyles.bodyXS.copy(fontSize = 11.sp),
                        color = COUITheme.colorScheme.labelSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        val selected = cast.firstOrNull { it.id == expandedId }
        if (selected != null && selected.intro.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = COUITheme.colorScheme.cardBackground,
                border = BorderStroke(1.dp, COUITheme.colorScheme.divider),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(selected.name,
                        style = COUITheme.textStyles.bodyXS.copy(fontWeight = FontWeight.SemiBold),
                        color = COUITheme.colorScheme.primaryText
                    )
                    Text(selected.intro,
                        style = COUITheme.textStyles.bodyXS.copy(lineHeight = 19.sp),
                        color = COUITheme.colorScheme.labelSecondary
                    )
                }
            }
        }
    }
}

/** sync17-c：统计卡占位用的假数据（只为量出同样的高度，不可见、不读屏）。 */
private fun statsPlaceholder(id: String) = DramaDetail(
    id = id, title = "", cover = "", summary = "", episodes = emptyList(), hotScore = 1, favorites = 1,
)

/**
 * sync17-c：简介占位。和 [DetailSummary] 收起态同一套排版（同样的标题行、3 行 bodyM / 22sp 的文字高度），
 * 文字位置画 COUI container4 的圆角条。COUI 没有骨架屏组件，配色、圆角沿用 ui/Skeleton.kt 的 PosterSkeletonGrid，不加呼吸动画。
 */
@Composable
private fun DetailSummarySkeleton(modifier: Modifier = Modifier) {
    val colors = COUITheme.colorScheme
    Column(modifier.fillMaxWidth().clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("简介", style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold), color = colors.labelPrimary)
        Box {
            Text("", style = COUITheme.textStyles.bodyM.copy(lineHeight = 22.sp), minLines = 3, modifier = Modifier.fillMaxWidth())
            Column(Modifier.matchParentSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                for (fraction in floatArrayOf(1f, 1f, .62f)) {
                    Box(Modifier.fillMaxWidth(fraction).height(12.dp).clip(RoundedCornerShape(6.dp)).background(colors.container4))
                }
            }
        }
    }
}


/**
 * sync17-d：详情页各段（简介 / 相关作品 / 演员 / 选集）位置变化的滑动。原来用更新卡的 couiSpring(0.3, 0)，约 100ms 走完，
 * 录屏里相关作品为空、占位收起时选集「突然上移」。改用 COUI 整页一步切换的弹簧（coui-nav NavSettleSpec.Spring 默认值，
 * 与一镜到底同一个 [ContainerMotion]，约 480ms 走完 98%），收起是一段平滑的高度过渡。
 */
private fun <T> detailGlideSpec(): androidx.compose.animation.core.FiniteAnimationSpec<T> =
    androidx.compose.animation.core.spring(dampingRatio = ContainerMotion.DampingRatio, stiffness = ContainerMotion.Stiffness)


/**
 * sync17-d2：详情页顶栏的渐隐底——COUI TopAppBarGlow 的渐变底原样（浅色色标 1 / 0.7 / 0，位置 0 / 0.6 / 1，自上而下；
 * 透明度 min(1, 滚动 / 30dp)，COUI AppBarBlurOverlayBehavior），去掉对页面背景层的模糊采样（重影的来源）。
 */
@Composable
private fun detailTopFade(scrollPx: () -> Float): @Composable BoxScope.() -> Unit {
    val base = COUITheme.colorScheme.backgroundWithCard
    val thresholdPx = with(LocalDensity.current) { 30.dp.toPx() }
    return {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = (scrollPx() / thresholdPx).coerceIn(0f, 1f) }
                .background(Brush.verticalGradient(0f to base, .6f to base.copy(alpha = .7f), 1f to base.copy(alpha = 0f))),
        )
    }
}

/** sync17-d6：相关作品淡入前等下面各段让位的时长。 */
private const val RelatedFadeDelayMillis = 260

/**
 * d8 竖屏详情（照 CapyPlayer 录屏 0:10–0:49）：
 *  - 全宽大海报（清晰原图）固定在列表背后，底部渐隐进海报取色的整页底色；下拉时海报不动、内容下移露出更多海报；
 *  - hero 槽位底部压大号片名 + 元信息；下面白色续播胶囊、圆形操作行（收藏 / 从头播放 / 下载 / 评价 / 海报）；
 *  - 简介两行居中折叠，评分统计在简介下；相关作品、演员沿用原来的分段与入场动效；选集改为横向滑动。
 * 一镜到底：页面底色每次打开都写给 SharedContainerOrigin.containerBase；大海报挂 sharedPosterTarget，
 * 3:4（7:10）全宽海报按容器比例缩小后正落在卡片的海报区。
 */
@Composable
private fun CinemaDramaPortrait(
    state: HongguoUiState,
    model: HongguoViewModel,
    accountModel: AccountViewModel,
    card: DramaCard,
    detail: DramaDetail?,
    title: String,
    totalEpisodes: Int,
    episodeLabel: Int?,
    favorite: Boolean,
    historyEntry: LibraryEntry?,
    coverUrl: String,
    coverRequest: ImageRequest?,
    list: LazyListState,
    rootTag: String,
    heroSlot: Dp,
    frameHeight: Dp,
    reverseOrder: Boolean,
    summaryExpanded: Boolean,
    downloadedEpisodeIds: Set<String>,
    activeDownloadCount: Int,
    onToggleSummary: () -> Unit,
    onToggleSort: () -> Unit,
    onPosterLoaded: () -> Unit,
    onPosterFailed: () -> Unit,
    onReviews: () -> Unit,
    onDownload: () -> Unit,
    onPoster: () -> Unit,
    scrollBehavior: io.github.suqi8.coui.kmp.basic.ScrollBehavior,
) {
    val page = COUITheme.colorScheme.backgroundWithCard
    SetContainerBase(page)
    // hero 顶边相对页面的位置（px）：正常上滚为负、COUI 回弹下拉为正；只在绘制阶段读。
    val heroTop = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val pageTop = remember { floatArrayOf(0f) }
    Box(
        Modifier
            .fillMaxSize()
            .background(page)
            .onGloballyPositioned { pageTop[0] = it.positionInWindow().y },
    ) {
        CinemaHeroBackdrop(
            request = coverRequest,
            slotHeight = heroSlot,
            frameHeight = frameHeight,
            heroTopPx = { heroTop.floatValue },
            visible = { list.firstVisibleItemIndex == 0 },
            modifier = Modifier.sharedPosterTarget(dramaSharedKey(card.id)).testTag("detail_poster"),
            contentDescription = "$title 海报",
            onSuccess = onPosterLoaded,
            onError = onPosterFailed,
        )
        CouiLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .testTag(rootTag),
            state = list,
            contentPadding = PaddingValues(bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item(key = "hero") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(heroSlot)
                        .onGloballyPositioned { heroTop.floatValue = it.positionInWindow().y - pageTop[0] }
                        .testTag("detail_hero"),
                ) {
                    CinemaTitleBlock(
                        title = title,
                        meta = listOfNotNull(
                            when {
                                totalEpisodes > 0 -> "全 $totalEpisodes 集"
                                state.loadingDetail -> "正在读取剧集"
                                else -> "短剧"
                            },
                            episodeLabel?.takeIf { historyEntry != null }?.let { "看至第 $it 集" },
                            detail?.heatText?.takeIf { it.isNotBlank() },
                        ),
                    )
                }
            }
            item(key = "title_and_actions") {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    val resumeMs = historyEntry?.positionMs?.takeIf { it > 0 && historyEntry.completedCaption == null }
                    CinemaPlayPill(
                        label = when {
                            detail == null && state.loadingDetail -> "正在读取选集…"
                            detail == null || detail.episodes.isEmpty() -> if (detail == null) "暂时无法播放" else "暂无可播放剧集"
                            resumeMs != null && episodeLabel != null -> "续播 第 $episodeLabel 集 · ${cinemaClock(resumeMs)}"
                            episodeLabel != null -> "播放 第 $episodeLabel 集"
                            else -> "播放"
                        },
                        onClick = model::openPlayer,
                        enabled = detail != null && detail.episodes.isNotEmpty(),
                        loading = detail == null && state.loadingDetail,
                        modifier = Modifier.testTag("open_player"),
                    )
                    CinemaActionRow {
                        DetailFavoriteRound(card, favorite, model, accountModel)
                        CinemaRoundAction(COUIIcons.Reset, "从头播放", onClick = { model.playEpisode(0) },
                            enabled = detail != null && detail.episodes.isNotEmpty(), modifier = Modifier.testTag("detail_play_first"))
                        val downloadLabel = when {
                            activeDownloadCount > 0 -> "缓存中"
                            downloadedEpisodeIds.isNotEmpty() -> "已下${downloadedEpisodeIds.size}"
                            else -> "下载"
                        }
                        CinemaRoundAction(COUIIcons.Download, downloadLabel, onClick = onDownload,
                            enabled = detail != null && detail.episodes.isNotEmpty(), active = activeDownloadCount > 0,
                            modifier = Modifier.testTag("detail_download"))
                        CinemaRoundAction(COUIIcons.Messages, "评价", onClick = onReviews, enabled = detail != null,
                            modifier = Modifier.testTag("detail_reviews"))
                        CinemaRoundAction(COUIIcons.Image, "海报", onClick = onPoster, modifier = Modifier.testTag("detail_poster_preview"))
                    }
                }
            }

            val firstLoad = detail == null && state.loadingDetail
            if (!firstLoad) detailLoadState(state, model)
            val summaryText = detail?.summary?.takeIf { it.isNotBlank() }
            if (firstLoad || summaryText != null) {
                item(key = "summary") {
                    Crossfade(
                        targetState = summaryText,
                        animationSpec = AppMotion.fadeSpec(),
                        label = "detail summary",
                        modifier = Modifier.animateItem(fadeInSpec = AppMotion.fadeSpec(), placementSpec = detailGlideSpec(),
                            fadeOutSpec = AppMotion.fadeSpec()),
                    ) { text ->
                        if (text != null) CinemaSummary(text, summaryExpanded, onToggleSummary)
                        else Box(Modifier.padding(horizontal = 16.dp)) { DetailSummarySkeleton() }
                    }
                }
            }
            if (detail != null && detail.id == card.id) {
                item(key = "stats") {
                    Box(Modifier.animateItem(fadeInSpec = AppMotion.fadeSpec(), placementSpec = detailGlideSpec(),
                        fadeOutSpec = AppMotion.fadeSpec()).padding(horizontal = 16.dp)) {
                        SeriesReviewStats(detail = detail, reviewCount = state.reviewCount, onReviews = onReviews)
                    }
                }
            }
            if (detail != null && detail.episodes.isNotEmpty()) {
                item(key = "episodes") {
                    val ordered: List<Int> = if (reverseOrder) detail.episodes.indices.reversed().toList() else detail.episodes.indices.toList()
                    Column(
                        Modifier.animateItem(fadeInSpec = AppMotion.fadeSpec(), placementSpec = detailGlideSpec(), fadeOutSpec = null),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CinemaSectionHeader("选集", count = detail.episodes.size) {
                            if (detail.episodes.size > 1) {
                                Button(
                                    onClick = onToggleSort,
                                    modifier = Modifier.testTag("detail_episode_sort"),
                                    minWidth = 0.dp,
                                    minHeight = 0.dp,
                                    colors = ButtonDefaults.buttonColors(color = Color.Transparent, disabledColor = Color.Transparent,
                                        contentColor = COUITheme.colorScheme.labelSecondary),
                                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    materialBackdrop = false,
                                ) {
                                    Icon(COUIIcons.Sort, null, Modifier.size(14.dp), tint = COUITheme.colorScheme.labelSecondary)
                                    Spacer(Modifier.width(3.dp))
                                    Text(if (reverseOrder) "倒序" else "正序", style = COUITheme.textStyles.bodyXS,
                                        color = COUITheme.colorScheme.labelSecondary)
                                }
                            }
                        }
                        androidx.compose.runtime.key(reverseOrder) {
                            CinemaEpisodeStrip(
                                labels = ordered.map { "第 ${detail.episodes[it].index} 集" },
                                titles = ordered.map { i -> detail.episodes[i].title.takeIf { t -> t.isNotBlank() && !t.contains("第 ${detail.episodes[i].index} 集") } },
                                current = ordered.indexOf(state.episodePosition).takeIf { it >= 0 },
                                onClick = { model.playEpisode(ordered[it]) },
                                tagPrefix = "episode",
                                downloaded = { detail.episodes[ordered[it]].id in downloadedEpisodeIds },
                                image = { detail.episodes[ordered[it]].cover },
                            )
                        }
                    }
                }
            }
            if (detail != null && state.related.isNotEmpty()) {
                item(key = "related") {
                    Box(
                        Modifier.animateItem(
                            fadeInSpec = androidx.compose.animation.core.tween(
                                durationMillis = AppMotion.FadeMillis, delayMillis = RelatedFadeDelayMillis, easing = AppMotion.FadeEasing),
                            placementSpec = detailGlideSpec(),
                            fadeOutSpec = AppMotion.fadeSpec(),
                        ),
                    ) { RelatedWorksSection(state, model, accountModel, horizontalPadding = 16) }
                }
            }
            if (detail != null && detail.cast.isNotEmpty()) {
                item(key = "cast") {
                    Box(Modifier.animateItem(fadeInSpec = AppMotion.fadeSpec(), placementSpec = detailGlideSpec(),
                        fadeOutSpec = AppMotion.fadeSpec()).padding(horizontal = 16.dp)) { CastSection(detail.cast) }
                }
            }
        }
        DetailStatusBar(list, heroSlot - 48.dp)
    }
}

/** 圆形「收藏」：保留原来的忙碌 / 核对 / 已收藏三态（StateSwap 共享规格）。 */
@Composable
private fun DetailFavoriteRound(card: DramaCard, favorite: Boolean, model: HongguoViewModel, accountModel: AccountViewModel) {
    val accountState by accountModel.state.collectAsStateWithLifecycle()
    val busy = card.id in accountState.favoriteBusyIds
    val uncertain = card.id in accountState.favoriteUncertainIds
    val haptics = rememberAppHaptics()
    val tint = if (favorite) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelPrimary
    CinemaRoundAction(
        icon = COUIIcons.Favorites,
        label = when { busy -> "同步中"; uncertain -> "核对"; favorite -> "已收藏"; else -> "收藏" },
        onClick = { haptics(AppHaptic.Tap); model.toggleFavorite(card) },
        enabled = !busy,
        active = favorite,
        modifier = Modifier.testTag("favorite_toggle"),
        iconContent = {
            AnimatedLoadingSwap(
                loading = busy,
                spinner = {
                    CircularProgressIndicator(
                        colors = ProgressIndicatorDefaults.loadingViewColors(foregroundColor = tint, backgroundColor = Color.Transparent),
                        strokeWidth = 2.dp, size = 18.dp)
                },
                content = {
                    AnimatedIconSwap(favorite) { fav ->
                        Icon(if (fav) COUIIcons.FavoritesFill else COUIIcons.Favorites, if (fav) "取消收藏" else "加入收藏",
                            modifier = Modifier.size(22.dp), tint = if (fav) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelPrimary)
                    }
                },
            )
        },
    )
}
