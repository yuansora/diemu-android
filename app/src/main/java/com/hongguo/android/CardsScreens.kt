package com.hongguo.android

import com.hongguo.android.ui.AppMotion
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import com.hongguo.android.ui.AppHaptic
import com.hongguo.android.ui.PosterSkeletonGrid
import com.hongguo.android.ui.rememberAppHaptics
import com.hongguo.android.ui.coui.CouiLazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed as staggeredItemsIndexed
import androidx.compose.foundation.rememberScrollState
import com.hongguo.account.AccountViewModel
import com.hongguo.android.ui.coui.CouiPageContentScope
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.CouiTopBarStyle
import com.hongguo.android.ui.coui.isWideWindow
import com.hongguo.android.ui.coui.mergedWith
import com.hongguo.android.ui.coui.panelBlur
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.ChipTabRow
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.TabRow
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.topAppBarSearchContent
import io.github.suqi8.coui.kmp.basic.topAppBarSearchResults
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Months
import io.github.suqi8.coui.kmp.icon.extended.Contacts
import io.github.suqi8.coui.kmp.icon.extended.Image
import io.github.suqi8.coui.kmp.icon.extended.Promotions
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Recent
import io.github.suqi8.coui.kmp.icon.extended.Tune
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/* ---------------------------------------------------------------------------------------------
 * C · 内容卡片: light gray canvas with white cards. Home switches channels and shows a ranking
 * plus a two-column waterfall, 发现 lists results with summaries, 片单 is a progress grid.
 *
 * COUI 视觉（对照示例 App 的 CatalogHomePage / SettingsPage）：
 * - 首页与发现都用 CouiPageScaffold + 紧凑大标题+ TopAppBarSearchBar
 *   联动搜索，内容放分组卡片（Card 左右 16dp、下 16dp，圆角与分隔线由 CardListGroup 负责）。
 *   网格里的卡片以网格自身的 16dp 内容边距对齐页面边缘，纵向用 12dp 间距。
 * - 颜色只读 COUITheme.colorScheme，文字只读 COUITheme.textStyles（.copy 只改字重/行高）。
 * - 海报/剧照原图保留；占位底色用 container4 槽位。
 * ------------------------------------------------------------------------------------------- */

/**
 * 内容卡片首页：示例 App CatalogHomePage 的结构——CouiPageScaffold + 紧凑大标题，
 * 搜索胶囊长在顶栏里（TopAppBarSearchBar + rememberTopAppBarSearchState），
 * 频道 / 继续看 / 榜单是分组卡片，之后是双列瀑布流。
 * 搜到的本地结果用结果列表；按键盘搜索则带着词去真正的搜索页。
 */
@Composable
internal fun CardsHome(state: HongguoUiState, model: HongguoViewModel) {
    val items = state.home.items
    val ranked = items.take(5)
    val rest = if (items.size > 5) items.drop(5) else emptyList()
    val wide = isWideLayout()
    // d8：竖屏默认样式改为 CapyPlayer 式影院首页（轮播 + 继续观看 + 分类入口 + 横向海报行）；横屏仍是原双栏。
    if (!wide) { CinemaDramaHome(state, model); return }
    val colors = COUITheme.colorScheme
    val portraitGrid = rememberLazyStaggeredGridState()
    val landscapeGrid = rememberLazyStaggeredGridState()
    val grid = if (wide) landscapeGrid else portraitGrid
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val searchState = rememberTopAppBarSearchState(active = searching)
    val searchResults = rememberLazyListState()
    val matches = remember(query, items) {
        if (query.isBlank()) emptyList() else items.filter { it.title.contains(query, ignoreCase = true) }
    }
    CouiPageScaffold(
        title = "首页",
        topBarStyle = CouiTopBarStyle.Section,
        wide = isWideWindow(),
        actions = {
            IconButton(onClick = { model.openPlayHistory() }, modifier = Modifier.testTag("cards_history")) {
                Icon(COUIIcons.Recent, "观看历史", tint = colors.labelPrimary)
            }
        },
        topBarSearchState = searchState,
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = query,
                onQueryChange = { query = it },
                expanded = searching,
                onExpandedChange = { active -> searching = active; if (!active) query = "" },
                cancelText = "取消",
                modifier = Modifier.testTag("cards_search"),
                onSearch = { text -> if (text.isNotBlank()) { model.updateQuery(text); model.search() } },
                label = "搜索剧名或关键词",
                hints = ranked.firstOrNull()?.let { listOf(it.title) } ?: emptyList(),
            )
        },
    ) { scope ->
        Box(Modifier.fillMaxSize()) {
            if (searchState.isContentVisible) {
                Box(Modifier.fillMaxSize().topAppBarSearchContent(searchState)) {
                    if (wide) {
                        WarmTwoPane(
                            contentPadding = scope.contentPadding,
                            left = {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    CardsHomeChannels(state, model)
                                    state.history.firstOrNull()?.let { entry -> CardsHomeContinue(entry, model) }
                                    if (ranked.isNotEmpty()) CardsHomeRanking(state, ranked, model)
                                }
                            },
                            dividerColor = colors.divider,
                            right = {
                                CardsHomeGrid(state, model, grid, wide, ranked, rest, scope,
                                    VerticalPagePadding(scope.contentPadding).mergedWith(PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)).plusNavClearance())
                            },
                        )
                    } else {
                        CardsHomeGrid(state, model, grid, wide, ranked, rest, scope,
                            scope.contentPadding.mergedWith(PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)).plusNavClearance())
                    }
                }
            }
            if (searchState.isResultsVisible) {
                CouiLazyColumn(
                    modifier = Modifier.fillMaxSize().topAppBarSearchResults(searchState),
                    state = searchResults,
                    contentPadding = scope.contentPadding.mergedWith(PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)).plusNavClearance(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (matches.isEmpty()) {
                        item { EmptyPrompt("没有找到相关剧集", "试试缩短关键词，或换个剧名再搜索。") }
                    } else {
                        itemsIndexed(matches, key = { _, card -> card.id }) { index, card ->
                            DramaResult(card, index, tag = "cards_search_$index") { model.openDramaShared(card) }
                        }
                    }
                }
            }
        }
    }
}

/** 首页瀑布流：竖屏时顶部是频道、继续看与榜单；横屏时它们在左栏，网格里不再画一遍。 */
@Composable
private fun CardsHomeGrid(state: HongguoUiState, model: HongguoViewModel,
                          grid: androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState,
                          wide: Boolean, ranked: List<DramaCard>, rest: List<DramaCard>,
                          scope: CouiPageContentScope, contentPadding: PaddingValues) {
    val items = state.home.items
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    // sync17-d7：混合内容模式时的「动漫 / 电视」入口（其余模式为 null）。
    val pluginEntries = com.hongguo.android.plugin.LocalPluginHomeEntries.current
    // Staggered columns lay out independently, so the last visible entry is not always the highest index.
    LoadAheadEffect(state.home, { grid.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index } ?: -1 },
        { grid.layoutInfo.totalItemsCount }, onLoad = model::loadMoreHome)
    LazyVerticalStaggeredGrid(columns = StaggeredGridCells.Fixed(2), state = grid,
        modifier = Modifier.fillMaxSize().testTag("cards_home"),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalItemSpacing = 12.dp,
        flingBehavior = rememberCOUIFlingBehavior()) {
        if (pluginEntries != null) item(key = "plugin_entries", span = StaggeredGridItemSpan.FullLine) { pluginEntries() }
        if (!wide) {
            item(span = StaggeredGridItemSpan.FullLine) { CardsHomeChannels(state, model) }
            // d8（照 CapyPlayer 录屏首页）：「继续观看 ›」横向卡片行（有记录才显示）+ 榜单改为「标题 数量 ›」横向海报行。
            if (state.history.isNotEmpty()) item(key = "cinema_continue", span = StaggeredGridItemSpan.FullLine) {
                CardsHomeContinueRow(state.history, model)
            }
            if (ranked.isNotEmpty()) item(key = "cinema_ranked", span = StaggeredGridItemSpan.FullLine) { CardsHomePosterRow(state, ranked, model) }
        }
        if (state.home.loading && items.isEmpty()) item(span = StaggeredGridItemSpan.FullLine) { CardsLoading("正在读取剧集…") }
        if (state.home.loaded && !state.home.loading && items.isEmpty() && state.home.error == null)
            item(span = StaggeredGridItemSpan.FullLine) { EmptyPrompt("这一页暂时没有剧集", "可以刷新，或切换上方频道。") }
        if (rest.isNotEmpty()) item(span = StaggeredGridItemSpan.FullLine) {
            Box {
                Text(if (state.homeFeed == HomeFeed.LIVE_ACTION) "更多剧集" else "猜你想看", color = colors.labelPrimary,
                    style = styles.headlineXS.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp))
            }
        }
        staggeredItemsIndexed(rest, key = { _, card -> card.id }) { index, card ->
            WaterfallCard(card, "cards_result_${index + 5}",
                Modifier.animateItem(fadeInSpec = AppMotion.fadeSpec(), placementSpec = AppMotion.offsetSpring(), fadeOutSpec = AppMotion.fadeSpec())) { model.openDramaShared(card) }
        }
        state.home.error?.let { error -> item(span = StaggeredGridItemSpan.FullLine) {
            FailurePanel(error, if (items.isNotEmpty() && state.home.hasMore) model::loadMoreHome else model::retryHome, "cards_retry")
        } }
        if (state.home.hasMore && items.isNotEmpty() && state.home.error == null) item(span = StaggeredGridItemSpan.FullLine) {
            LoadAheadFooter("cards_load_more")
        }
        if (!state.home.loading && !state.home.hasMore && items.isNotEmpty()) item(span = StaggeredGridItemSpan.FullLine) {
            Text("已经到底了", Modifier.fillMaxWidth().padding(vertical = 8.dp), color = colors.labelTertiary, style = styles.bodyXS)
        }
    }
}

@Composable
private fun CardsHomeChannels(state: HongguoUiState, model: HongguoViewModel) {
    // 推荐 is the default and sits last；COUI TabRow 自己处理滚动与下划线。
    // 上游 #73 新增「真人剧」频道，顺序跟 HomeFeedOrder（沉浸首页同款）。
    val feeds = HomeFeedOrder.map { feed ->
        feed to when (feed) { HomeFeed.LATEST -> "新剧"; HomeFeed.LIVE_ACTION -> "真人剧"; HomeFeed.COMIC -> "漫剧"; else -> "推荐" }
    }
    val tabHaptics = rememberAppHaptics()
    TabRow(
        tabs = feeds.map { it.second },
        selectedTabIndex = feeds.indexOfFirst { it.first == state.homeFeed }.coerceAtLeast(0),
        onTabSelected = { index -> tabHaptics(AppHaptic.Tap); model.selectHomeFeed(feeds[index].first) },
        modifier = Modifier.fillMaxWidth().testTag("cards_channels"),
    )
}

@Composable
private fun CardsHomeContinue(entry: LibraryEntry, model: HongguoViewModel) {
    val colors = COUITheme.colorScheme
    Card(modifier = Modifier.fillMaxWidth().testTag("cards_continue")) {
        CardListGroup {
            item {
                ArrowPreference(
                    title = "继续看",
                    summary = "${entry.card.title} · ${entry.completedCaption ?: "第 ${entry.episodeIndex.coerceAtLeast(1)} 集"}",
                    startAction = {
                        Icon(COUIIcons.Play, null, tint = colors.primary, modifier = Modifier.size(20.dp))
                    },
                    onClick = { model.openLibrary(entry) },
                )
            }
        }
    }
}

@Composable
private fun CardsHomeRanking(state: HongguoUiState, ranked: List<DramaCard>, model: HongguoViewModel) {
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(when (state.homeFeed) { HomeFeed.LATEST -> "新剧榜"; HomeFeed.LIVE_ACTION -> "真人剧"; HomeFeed.COMIC -> "漫剧榜"; else -> "为你推荐" },
            color = colors.labelPrimary, style = styles.headlineS.copy(fontWeight = FontWeight.Bold))
        Card(modifier = Modifier.fillMaxWidth().testTag("cards_ranking")) {
            CardListGroup {
                ranked.forEachIndexed { index, card ->
                    item(key = card.id) {
                        BasicComponent(
                            title = card.title,
                            startAction = {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("${index + 1}",
                                        color = if (index < 3) colors.primary else colors.labelTertiary,
                                        style = styles.bodyM.copy(fontWeight = FontWeight.Black),
                                        modifier = Modifier.width(20.dp))
                                    Cover(card.cover, Modifier.sharedPosterSource(dramaSharedKey(card.id)).width(40.dp).height(52.dp))
                                }
                            },
                            endActions = {
                                if (card.episodeCount > 0) Text("${card.episodeCount} 集",
                                    color = colors.labelSecondary, style = styles.bodyXS)
                            },
                            // sync17-d6：排行行也走一镜到底（以前 openDrama：详情海报是占位、返回是横向滑出）。
                            onClick = { model.openDramaShared(card) },
                            modifier = Modifier.sharedContainerSource(dramaSharedKey(card.id), cornerRadius = 0.dp, squircle = false).testTag("cards_rank_$index"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WaterfallCard(card: DramaCard, tag: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    Card(onClick = onClick, modifier = modifier.sharedContainerSource(dramaSharedKey(card.id)).testTag(tag)) {
        Column {
            PosterImage(card.cover, Modifier.sharedPosterSource(dramaSharedKey(card.id), 0.dp).fillMaxWidth().aspectRatio(DramaPosterRatio).background(colors.container4))
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(card.title, color = colors.labelPrimary, style = styles.bodyM.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (card.episodeCount > 0) Text("全 ${card.episodeCount} 集", color = colors.labelSecondary, style = styles.bodyXS)
            }
        }
    }
}

@Composable
private fun CardsLoading(label: String) {
    // 首屏加载骨架（第十三轮）：与发现 / 片库共用 ui 的 PosterSkeletonGrid，
    // 不再是转圈 + 内容到达整块硬换；标签文字保留在骨架下方。
    PosterSkeletonGrid(label)
}

/**
 * 发现：与剧场同一套 CouiPageScaffold + 紧凑大标题 + 顶栏搜索胶囊；
 * 剧种用 COUI ChipTabRow 胶囊 tab，筛选 chip 沿用 DarkChip（COUI Chip），
 * 每条结果是一张独立的分组卡片。
 */
@Composable
internal fun CardsDiscover(state: HongguoUiState, model: HongguoViewModel) {
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val items = state.category.items
    val wide = isWideLayout()
    val colors = COUITheme.colorScheme
    val portraitList = rememberLazyListState()
    val landscapeList = rememberLazyListState()
    val list = if (wide) landscapeList else portraitList
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val searchState = rememberTopAppBarSearchState(active = searching)
    val searchResults = rememberLazyListState()
    val matches = remember(query, items) {
        if (query.isBlank()) emptyList() else items.filter { it.title.contains(query, ignoreCase = true) }
    }
    CouiPageScaffold(
        title = "发现",
        topBarStyle = CouiTopBarStyle.Section,
        wide = isWideWindow(),
        actions = {
            NewDramaCalendarEntryButton(model, "cards_discover_calendar")
            RankEntryButton(model, "cards_discover_rank")
        },
        topBarSearchState = searchState,
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = query,
                onQueryChange = { query = it },
                expanded = searching,
                onExpandedChange = { active -> searching = active; if (!active) query = "" },
                cancelText = "取消",
                modifier = Modifier.testTag("cards_discover_search"),
                onSearch = { text -> if (text.isNotBlank()) { model.updateQuery(text); model.search() } },
                label = "搜索剧名或关键词",
            )
        },
    ) { scope ->
        Box(Modifier.fillMaxSize()) {
            if (searchState.isContentVisible) {
                Box(Modifier.fillMaxSize().topAppBarSearchContent(searchState)) {
                    if (wide) {
                        WarmTwoPane(
                            contentPadding = scope.contentPadding,
                            left = {
                                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    CardsDiscoverGenres(state, model)
                                    CardsDiscoverFilters(state, model, stacked = true) { showFilters = true }
                                }
                            },
                            dividerColor = colors.divider,
                            right = {
                                CardsDiscoverList(state, model, list, wide, scope,
                                    VerticalPagePadding(scope.contentPadding).mergedWith(PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)).plusNavClearance()) { showFilters = true }
                            },
                        )
                    } else {
                        CardsDiscoverList(state, model, list, wide, scope,
                            scope.contentPadding.mergedWith(PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)).plusNavClearance()) { showFilters = true }
                    }
                }
            }
            if (searchState.isResultsVisible) {
                CouiLazyColumn(
                    modifier = Modifier.fillMaxSize().topAppBarSearchResults(searchState),
                    state = searchResults,
                    contentPadding = scope.contentPadding.mergedWith(PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)).plusNavClearance(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (matches.isEmpty()) {
                        item { EmptyPrompt("没有找到相关剧集", "试试缩短关键词，或换个剧名再搜索。") }
                    } else {
                        itemsIndexed(matches, key = { _, card -> card.id }) { index, card ->
                            DramaResult(card, index, tag = "cards_discover_search_$index") { model.openDramaShared(card) }
                        }
                    }
                }
            }
            // Swiping the sheet away discards unapplied choices, so quick chips and auto-loading keep working on what is shown.
            // COUI 底部弹窗画在根 Scaffold 的弹窗层里（MainActivity 已换成 COUI Scaffold）；
            // 模糊按 CouiBlur.kt 接 panelBlur，没有页面背景层时退回不透明底色。
            val sheetBlur = panelBlur(MaterialBlurDefaults::bottomSheet)
            OverlayBottomSheet(
                show = showFilters,
                onDismissRequest = { model.discardBrowseDraft(); showFilters = false },
                backgroundModifier = sheetBlur?.backgroundModifier ?: Modifier,
                backgroundColor = sheetBlur?.backgroundColor ?: colors.cardBackground,
                materialStroke = sheetBlur != null,
            ) {
                FilterSheetContent(state, model) { showFilters = false }
            }
        }
    }
}

/** 发现结果列表：竖屏时顶部是剧种与筛选；横屏时它们在左栏，列表里不再画一遍。 */
@Composable
private fun CardsDiscoverList(state: HongguoUiState, model: HongguoViewModel, list: LazyListState,
                              wide: Boolean, scope: CouiPageContentScope, contentPadding: PaddingValues,
                              onShowFilters: () -> Unit) {
    val feed = state.category
    val items = feed.items
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    val canLoadMore = state.browseDraft == state.browseApplied
    LoadAheadEffect(feed, { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 },
        { list.layoutInfo.totalItemsCount }, canLoadMore, model::loadMoreBrowse)
    CouiLazyColumn(Modifier.fillMaxSize().testTag("cards_discover"), state = list,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!wide) {
            item { CardsDiscoverGenres(state, model) }
            item { CardsDiscoverFilters(state, model, stacked = false, onMore = onShowFilters) }
        }
        if (state.category.loading && items.isEmpty()) item { CardsLoading("正在读取剧集…") }
        if (state.category.loaded && !state.category.loading && items.isEmpty() && state.category.error == null)
            item { EmptyPrompt("没有符合条件的剧集", "试试减少筛选条件，或切换类型。") }
        itemsIndexed(items, key = { _, card -> card.id }) { index, card ->
            Card(onClick = { model.openDramaShared(card) },
                modifier = Modifier.fillMaxWidth().sharedContainerSource(dramaSharedKey(card.id), cornerRadius = 16.dp).animateItem(fadeInSpec = AppMotion.fadeSpec(), placementSpec = AppMotion.offsetSpring(), fadeOutSpec = AppMotion.fadeSpec()).testTag("cards_discover_$index"),
                cornerRadius = 16.dp) {
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Cover(card.cover, Modifier.sharedPosterSource(dramaSharedKey(card.id)).width(73.dp).height(104.dp))
                    Column(Modifier.weight(1f).heightIn(min = 104.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(card.title, color = colors.labelPrimary,
                            style = styles.bodyL.copy(fontWeight = FontWeight.Bold),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (card.summary.isNotBlank()) Text(card.summary, color = colors.labelSecondary, style = styles.bodyS,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.weight(1f))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (card.episodeCount > 0) "全 ${card.episodeCount} 集" else "查看剧集", color = colors.labelSecondary,
                                style = styles.bodyXS, modifier = Modifier.weight(1f))
                            Button(onClick = { model.playDrama(card) }, cornerRadius = 50.dp,
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                modifier = Modifier.heightIn(min = 40.dp).testTag("cards_discover_play_$index")) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(COUIIcons.Play, null, modifier = Modifier.size(16.dp))
                                    Text("播放", style = styles.buttonS)
                                }
                            }
                        }
                    }
                }
            }
        }
        feed.error?.let { error -> item {
            FailurePanel(error, if (canLoadMore && items.isNotEmpty() && feed.hasMore) model::loadMoreBrowse else model::applyBrowse, "cards_discover_retry")
        } }
        if (feed.hasMore && items.isNotEmpty() && feed.error == null) item {
            if (canLoadMore) LoadAheadFooter("cards_discover_more")
            else Text("请先应用新的筛选条件", Modifier.fillMaxWidth().padding(vertical = 8.dp),
                color = colors.labelSecondary, style = styles.bodyXS)
        }
        if (!state.category.loading && !state.category.hasMore && items.isNotEmpty()) item {
            Text("已经到底了", Modifier.fillMaxWidth().padding(vertical = 8.dp), color = colors.labelTertiary, style = styles.bodyXS)
        }
    }
}

@Composable
private fun CardsDiscoverGenres(state: HongguoUiState, model: HongguoViewModel) {
    // 原来是手写的分段胶囊 + 滑动 pill；COUI 里胶囊 tab 就是 ChipTabRow。
    val genres = listOf("short_play" to "短剧", "comic_series" to "漫剧", "ai_series" to "AI 剧")
    val tabHaptics = rememberAppHaptics()
    ChipTabRow(
        tabs = genres.map { it.second },
        selectedTabIndex = genres.indexOfFirst { it.first == state.browseDraft.genre }.coerceAtLeast(0),
        onTabSelected = { index -> tabHaptics(AppHaptic.Tap); model.changeGenre(genres[index].first) },
        modifier = Modifier.fillMaxWidth().testTag("cards_genres"),
    )
}

/** The first filter group stays visible as one-tap chips; the rest live in the sheet. */
@Composable
private fun CardsDiscoverFilters(state: HongguoUiState, model: HongguoViewModel, stacked: Boolean, onMore: () -> Unit) {
    val group = state.filterGroups.firstOrNull { it.key == "theme" } ?: state.filterGroups.firstOrNull()
    val count = state.browseApplied.options.values.count { it.isNotBlank() }
    val chips: @Composable () -> Unit = {
        DarkChip(if (count > 0) "筛选 · $count" else "全部筛选", count > 0, "cards_filters", COUIIcons.Tune, onMore)
        group?.options?.filter { it.id.isNotBlank() }?.take(12)?.forEach { option ->
            val selected = state.browseApplied.options[group.key] == option.id
            DarkChip(option.label, selected, "cards_quick_${group.key}_${option.id}") {
                model.selectFilter(group.key, option.id)
                model.applyBrowse()
            }
        }
    }
    if (stacked) {
        // 半宽左栏里横向滚动看不全后面的 chip，改成换行排布。
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            chips()
        }
    } else {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            chips()
        }
    }
}

@Composable
internal fun CardsLibrary(state: HongguoUiState, model: HongguoViewModel, accountModel: AccountViewModel) {
    CinemaChaseScreen(state = state, model = model, accountModel = accountModel, rootTag = "cards_library")
}

@Composable
internal fun CardsDetail(state: HongguoUiState, model: HongguoViewModel, accountModel: AccountViewModel) {
    CinemaDetailScreen(state = state, model = model, accountModel = accountModel, rootTag = "cards_detail")
}

/** Ranked list shown in the search page (C) before the user searches. */
@Composable
internal fun TrendingList(cards: List<DramaCard>, onOpen: (DramaCard) -> Unit) {
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("大家都在看", color = colors.labelPrimary, style = styles.headlineXS.copy(fontWeight = FontWeight.Bold))
        Card(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp).testTag("search_trending")) {
            CardListGroup {
                cards.forEachIndexed { index, card ->
                    item(key = card.id) {
                        BasicComponent(
                            title = card.title,
                            startAction = {
                                Text("${index + 1}",
                                    color = if (index < 3) colors.primary else colors.labelTertiary,
                                    style = styles.bodyM.copy(fontWeight = FontWeight.Black),
                                    modifier = Modifier.width(20.dp))
                            },
                            endActions = {
                                if (card.episodeCount > 0) Text("${card.episodeCount} 集",
                                    color = colors.labelSecondary, style = styles.bodyXS)
                            },
                            onClick = { onOpen(card) },
                            modifier = Modifier.testTag("search_trending_$index"),
                        )
                    }
                }
            }
        }
    }
}


/** d8：首页「继续观看」横向卡片行：16:9 封面、底部进度条、右下「▶ 剩余」角标；点卡片同片库续播卡一镜到底进播放。 */
@Composable
private fun CardsHomeContinueRow(history: List<LibraryEntry>, model: HongguoViewModel) {
    val entries = remember(history) { history.take(10) }
    Column(Modifier.testTag("cards_continue"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CinemaSectionHeader("继续观看", count = history.size, onMore = { model.openPlayHistory() })
        // d10：只有一条时整行一张大卡（不再左边一张小卡、右边一大片空）。
        val single = entries.size == 1
        val singleWidth = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp - com.hongguo.android.ui.DiemuMaterial.PageMargin * 2
        CinemaRow(entries, key = { "resume_${it.card.id}" }) { _, entry ->
            val anchor = rememberLaunchAnchor()
            val total = entry.card.episodeCount
            CinemaContinueCard(
                title = entry.card.title,
                subtitle = entry.completedCaption ?: "第 ${entry.episodeIndex.coerceAtLeast(1)} 集" + (if (total > 0) " / 共 $total 集" else ""),
                cover = entry.card.cover,
                progress = if (total > 0) (entry.episodeIndex.coerceAtLeast(1).toFloat() / total) else null,
                badge = if (entry.positionMs > 0 && entry.completedCaption == null) cinemaClock(entry.positionMs) else null,
                width = if (single) singleWidth else 220.dp,
                onClick = {
                    PlayerLaunchOrigin.offer(entry.card, anchor, com.hongguo.android.ui.DiemuMaterial.CardRadius, squircle = true)
                    model.openLibraryShared(entry)
                },
                cardModifier = Modifier.sharedContainerSource(dramaSharedKey(entry.card.id), cornerRadius = com.hongguo.android.ui.DiemuMaterial.CardRadius).launchAnchor(anchor),
                posterModifier = Modifier.sharedPosterSource(dramaSharedKey(entry.card.id), 0.dp),
                modifier = Modifier.testTag("cards_continue_${entry.card.id}"),
            )
        }
    }
}

/** d8：榜单改成「标题 数量 ›」+ 横向 7:10 海报行（同详情海报比例，一镜到底落点贴合）。 */
@Composable
private fun CardsHomePosterRow(state: HongguoUiState, ranked: List<DramaCard>, model: HongguoViewModel) {
    Column(Modifier.testTag("cards_ranking"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CinemaSectionHeader(
            when (state.homeFeed) { HomeFeed.LATEST -> "新剧榜"; HomeFeed.LIVE_ACTION -> "真人剧"; HomeFeed.COMIC -> "漫剧榜"; else -> "为你推荐" },
            count = ranked.size,
        )
        CinemaRow(ranked, key = { "rank_${it.id}" }) { index, card ->
            CinemaPosterCard(
                title = card.title,
                subtitle = if (card.episodeCount > 0) "全 ${card.episodeCount} 集" else null,
                cover = card.cover,
                onClick = { model.openDramaShared(card) },
                ratio = DramaPosterRatio,
                badge = "${index + 1}",
                cardModifier = Modifier.sharedContainerSource(dramaSharedKey(card.id), cornerRadius = com.hongguo.android.ui.DiemuMaterial.CardRadius),
                posterModifier = Modifier.sharedPosterSource(dramaSharedKey(card.id), 0.dp),
                modifier = Modifier.testTag("cards_rank_$index"),
            )
        }
    }
}

/**
 * d8 竖屏首页（照 CapyPlayer 录屏 0:05–0:10）：
 *  轮播（当前频道前 5 部，铺到状态栏下，自动翻页、可手势切换，整页底色随当前图取色过渡）→ 继续观看 → 频道入口横版大卡
 *  → 「榜单 5 ›」「猜你想看 N ›」横向竖版海报行 → 其余剧集三列海报（滑到底继续加载）。
 * 每张海报卡都是一镜到底的源（sharedContainerSource + sharedPosterSource，同瀑布流卡）。
 */
@Composable
private fun CinemaDramaHome(state: HongguoUiState, model: HongguoViewModel) {
    // d10：切频道时新频道还没到就继续显示上一频道的内容（压暗），新内容到了再按 COUI 淡入替换，
    // 不再一下子清空成骨架（录屏 d9 00:19）。
    val liveItems = state.home.items
    var heldItems by remember { mutableStateOf(liveItems) }
    if (liveItems.isNotEmpty()) heldItems = liveItems
    val switching = liveItems.isEmpty() && state.home.loading && heldItems.isNotEmpty()
    val items = if (switching) heldItems else liveItems
    val slides = remember(items) {
        items.take(5).map { CinemaSlide(it.id, it.title, if (it.episodeCount > 0) "短剧 · 全 ${it.episodeCount} 集" else "短剧", it.cover) }
    }
    val rowItems = remember(items) { items.drop(5).take(15) }
    val gridItems = remember(items) { items.drop(20) }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val pager = androidx.compose.foundation.pager.rememberPagerState { slides.size }
    val tone = cinemaPageTone(slides.getOrNull(pager.currentPage)?.image)
    // d10 全局取色种子：当前频道首图（不跟轮播每 5 秒翻页，整 App 不随之重组）。
    SideEffect { AppTintSeed.url = slides.firstOrNull()?.image }
    val carouselHeight = rememberCinemaCarouselHeight()
    val pluginEntries = com.hongguo.android.plugin.LocalPluginHomeEntries.current
    val feeds = HomeFeedOrder.map { feed ->
        feed to when (feed) { HomeFeed.LATEST -> "新剧"; HomeFeed.LIVE_ACTION -> "真人剧"; HomeFeed.COMIC -> "漫剧"; else -> "推荐" }
    }
    val feedName = feeds.firstOrNull { it.first == state.homeFeed }?.second ?: "推荐"
    val haptics = rememberAppHaptics()
    LoadAheadEffect(state.home, { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 },
        { list.layoutInfo.totalItemsCount }, onLoad = model::loadMoreHome)
    // d9：记下当前频道的首张海报，频道大卡切走后仍显示它。
    LaunchedEffect(state.homeFeed, items.firstOrNull()?.cover) {
        items.firstOrNull()?.cover?.takeIf { it.isNotBlank() }?.let { FeedCovers.covers[state.homeFeed.name] = it }
    }
    // d10：「全部剧集」网格的海报提前排进 Coil 队列（d9 录屏 00:11 网格骨架长时间不换图：滚到时才开始请求）。
    val prefetchContext = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(gridItems) {
        val loader = coil.Coil.imageLoader(prefetchContext)
        gridItems.take(24).forEach { card ->
            if (card.cover.isNotBlank()) loader.enqueue(coil.request.ImageRequest.Builder(prefetchContext).data(card.cover).build())
        }
    }
    // 轮播与页面底色：每次频道切换回到第一张。
    LaunchedEffect(state.homeFeed) { if (pager.pageCount > 0) pager.scrollToPage(0) }
    CinemaHomePage(
        list = list,
        tone = tone,
        title = "首页",
        pill = "短剧 · $feedName",
        fadeDistance = carouselHeight,
        overImage = DiemuPrefs.homeLayout.isShown(HomeModule.CAROUSEL) && slides.isNotEmpty(),
        modifier = Modifier.testTag("cards_home"),
        actions = { tint ->
            IconButton(onClick = { model.openPlayHistory() }, modifier = Modifier.testTag("cards_history")) {
                Icon(COUIIcons.Recent, "观看历史", tint = tint)
            }
        },
    ) {
        // 轮播被关掉时顶栏下面留出状态栏 + 顶栏高度，内容不钻到顶栏下。
        if (!DiemuPrefs.homeLayout.isShown(HomeModule.CAROUSEL)) item(key = "top_spacer") { Spacer(Modifier.statusBarsPadding().height(52.dp)) }
        // d10「首页模块显示与排序」（软件设置 → 首页）：按用户排的顺序渲染，关掉的不渲染。
        DiemuPrefs.homeLayout.visible.forEach { module ->
            when (module) {
                HomeModule.CAROUSEL -> {
                item(key = "carousel") {
                    CinemaCarousel(
                        slides = slides,
                        pager = pager,
                        list = list,
                        height = carouselHeight,
                        tone = tone,
                        onClick = { index -> items.getOrNull(index)?.let(model::openDramaShared) },
                        slideModifier = { index ->
                            val card = items.getOrNull(index)
                            if (card == null) Modifier else Modifier.sharedContainerSource(dramaSharedKey(card.id), cornerRadius = 0.dp, squircle = false)
                        },
                    )
                }
                }
                HomeModule.ENTRIES -> {
                    if (pluginEntries != null) item(key = "plugin_entries") { Box(Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin)) { pluginEntries() } }
                }
                HomeModule.CONTINUE -> {
                    if (state.history.isNotEmpty()) item(key = "cinema_continue") { CardsHomeContinueRow(state.history, model) }
                }
                HomeModule.CHANNELS -> {
                item(key = "cinema_feeds") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CinemaSectionHeader("频道", count = feeds.size)
                        CinemaRow(feeds, key = { it.first.name }) { _, (feed, name) ->
                            val selected = feed == state.homeFeed
                            CinemaCategoryCard(
                                title = name,
                                image = if (selected) items.firstOrNull()?.cover else FeedCovers.covers[feed.name],
                                selected = selected,
                                icon = when (feed) {
                                    HomeFeed.LATEST -> COUIIcons.Months
                                    HomeFeed.LIVE_ACTION -> COUIIcons.Contacts
                                    HomeFeed.COMIC -> COUIIcons.Image
                                    else -> COUIIcons.Promotions
                                },
                                subtitle = when (feed) {
                                    HomeFeed.LATEST -> "最新上线"
                                    HomeFeed.LIVE_ACTION -> "真人演绎"
                                    HomeFeed.COMIC -> "动态漫剧"
                                    else -> "为你挑选"
                                },
                                onClick = { haptics(AppHaptic.Tap); model.selectHomeFeed(feed) },
                                width = 168.dp,
                                modifier = Modifier.testTag("cards_feed_${feed.name}"),
                            )
                        }
                    }
                }
                }
                HomeModule.RANKED -> {
                val ranked = items.take(5)
                if (ranked.isNotEmpty()) item(key = "cinema_ranked") { CardsHomePosterRow(state, ranked, model) }
                }
                HomeModule.GUESS -> {
                if (rowItems.isNotEmpty()) item(key = "cinema_guess") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CinemaSectionHeader(if (state.homeFeed == HomeFeed.LIVE_ACTION) "更多剧集" else "猜你想看", count = items.size - 5)
                        CinemaRow(rowItems, key = { "guess_${it.id}" }) { index, card -> CinemaDramaPoster(card, "cards_result_${index + 5}", model) }
                    }
                }
                }
                HomeModule.ALL -> {
                if (gridItems.isNotEmpty()) {
                    item(key = "cinema_all_header") { CinemaSectionHeader("全部剧集") }
                    val columns = DiemuPrefs.posterSize.gridColumns
                    val rows = gridItems.chunked(columns)
                    items(rows.size, key = { "grid_${rows[it].first().id}" }) { row ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin)
                            .animateItem(fadeInSpec = AppMotion.fadeSpec(), placementSpec = AppMotion.offsetSpring(), fadeOutSpec = AppMotion.fadeSpec()),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            rows[row].forEachIndexed { i, card ->
                                Box(Modifier.weight(1f)) { CinemaDramaPoster(card, "cards_result_${20 + row * columns + i}", model, fill = true) }
                            }
                            repeat(columns - rows[row].size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                }
            }
        }
        if (state.home.loading && items.isEmpty()) item(key = "loading") { CardsLoading("正在读取剧集…") }
        if (state.home.loaded && !state.home.loading && items.isEmpty() && state.home.error == null)
            item(key = "empty") { EmptyPrompt("这一页暂时没有剧集", "可以刷新，或切换上方频道。") }
        state.home.error?.let { error -> item(key = "error") {
            FailurePanel(error, if (items.isNotEmpty() && state.home.hasMore) model::loadMoreHome else model::retryHome, "cards_retry")
        } }
        if (state.home.hasMore && items.isNotEmpty() && state.home.error == null) item(key = "more") { LoadAheadFooter("cards_load_more") }
    }
}

@Composable
private fun CinemaDramaPoster(card: DramaCard, tag: String, model: HongguoViewModel, fill: Boolean = false) {
    CinemaPosterCard(
        title = card.title,
        subtitle = if (card.episodeCount > 0) "全 ${card.episodeCount} 集" else null,
        cover = card.cover,
        onClick = { model.openDramaShared(card) },
        ratio = DramaPosterRatio,
        width = if (fill) androidx.compose.ui.unit.Dp.Unspecified else DiemuPrefs.posterSize.rowWidth,
        cardModifier = Modifier.sharedContainerSource(dramaSharedKey(card.id), cornerRadius = com.hongguo.android.ui.DiemuMaterial.CardRadius),
        posterModifier = Modifier.sharedPosterSource(dramaSharedKey(card.id), 0.dp),
        modifier = (if (fill) Modifier.fillMaxWidth() else Modifier).testTag(tag),
    )
}
