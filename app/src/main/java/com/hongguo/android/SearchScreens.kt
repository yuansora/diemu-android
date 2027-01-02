package com.hongguo.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.android.plugin.HomeSourceKind
import com.hongguo.android.ui.couiClickable
import com.hongguo.android.ui.AppMotion
import com.hongguo.android.ui.AppearFade
import com.hongguo.android.ui.coui.CouiLazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import io.github.suqi8.coui.kmp.basic.Chip
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.CouiTopBarStyle
import com.hongguo.android.ui.coui.isWideWindow
import com.hongguo.android.ui.coui.mergedWith
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.EmptyState
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.topAppBarSearchContent
import io.github.suqi8.coui.kmp.basic.topAppBarSearchResults
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.ChevronForward
import io.github.suqi8.coui.kmp.icon.extended.Image
import io.github.suqi8.coui.kmp.icon.extended.Search
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * 搜索页（COUI 示例样式，参照 CatalogHomePage / CatalogSearchBar）：
 * [CouiPageScaffold] + SettingsHome 大标题 + [TopAppBarSearchBar] +
 * [rememberTopAppBarSearchState] 与顶栏联动：进搜索时标题淡出，
 * 内容列表（大家都在看）淡出、结果列表（联想词 / 状态 / 结果）滑入。
 * 取消搜索即关闭本页（phase9 行为）。
 */
@Composable
internal fun SearchScreen(state: HongguoUiState, model: HongguoViewModel, @Suppress("UNUSED_PARAMETER") trending: List<DramaCard> = emptyList()) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    // d15（用户「当前在哪个源就只能搜到哪个源的内容」，录屏 60/602598… 在 mifun 主页搜「电锯人」出的全是短剧）：
    // 搜索范围 = 当前主页源。短剧源走原来的短剧搜索；影视接口 / 动漫规则只搜这一个源，不再搜短剧。
    val home = rememberHomeSourceState()
    val source = home.current
    val sourceKey = source.encode()
    val isDrama = source.kind == HomeSourceKind.DRAMA
    // 影视、动漫与推荐共用本地输入状态。输入内容不交给短剧联想接口。
    var pluginInput by rememberSaveable(sourceKey) { mutableStateOf(state.query) }
    var pluginQuery by rememberSaveable(sourceKey) { mutableStateOf("") }
    val submit: (String) -> Unit = { text ->
        keyboard?.hide(); focus.clearFocus()
        if (isDrama) model.pickSuggestion(text)
        else {
            pluginInput = text.trim()
            pluginQuery = pluginInput
        }
    }
    val close = { keyboard?.hide(); focus.clearFocus(); model.closeSearch() }
    // COUI 第二十四轮：系统返回改由页面栈 NavDisplay 统一处理（预测性返回跟手），页内不再另挂 BackHandler。
    val open: (DramaCard) -> Unit = { card ->
        keyboard?.hide(); focus.clearFocus()
        SearchRecents.record(SearchRecent(sourceKey, card.title, card.cover, card.id, card.firstEpisodeVid, card.episodeCount, card.summary))
        model.openDramaShared(card)
    }
    val list = rememberLazyListState()
    val pickKeyword = submit
    // 上游 b9bd7f9：联想词插入列表顶部会让 LazyColumn 保持原锚点、内容看起来下移；出现时回到顶部。
    // 上游 #92：只在联想词“新出现”时回顶，记住显示状态，从详情返回时不覆盖已恢复的滚动位置。
    val showSuggestions = isDrama && state.suggestions.isNotEmpty() && !state.searching
    var hadSuggestions by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(showSuggestions) {
        val inserted = showSuggestions && !hadSuggestions
        hadSuggestions = showSuggestions
        if (inserted) list.scrollToItem(0)
    }
    // d15（录屏 00:01：打开搜索时先闪出一帧「大标题 搜索 + 最近搜索 chip + 大家都在看」的旧页面）：进页即处于搜索态——
    // 原来先以未展开态画一帧、下一帧才展开，那一帧就是旧页面。现在只有一个搜索页：顶部搜索框 + 下面的结果 / 最近看过。
    var searching by rememberSaveable { mutableStateOf(true) }
    val searchState = rememberTopAppBarSearchState(active = searching)
    if (isDrama) LoadAheadEffect(FeedState(items = state.results, loading = state.searching, loadingMore = state.loadingMore,
        hasMore = state.hasMore, error = state.searchError), { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 },
        { list.layoutInfo.totalItemsCount }, state.selectedCard == null, model::loadMore)
    val searchedBlank = if (isDrama) state.searchedQuery.isBlank() && !state.searching else pluginQuery.isBlank()
    CouiPageScaffold(
        title = "搜索",
        modifier = Modifier.fillMaxSize().testTag("search_screen"),
        topBarStyle = CouiTopBarStyle.SettingsHome,
        wide = isWideWindow(),
        topBarSearchState = searchState,
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = if (isDrama) state.query else pluginInput,
                onQueryChange = { value ->
                    if (isDrama) model.updateQuery(value)
                    else {
                        pluginInput = value
                        if (value.isBlank()) pluginQuery = ""
                    }
                },
                expanded = searching,
                onExpandedChange = { if (it) searching = true else close() },
                cancelText = "取消",
                modifier = Modifier.testTag("search_input"),
                onSearch = submit,
                // d15：占位文字写明当前在哪个源里搜（名称跟页面管理里的自定义名称一致）。
                label = "在「${home.currentName}」中搜索",
            )
        },
    ) { scope ->
        val listPadding = scope.contentPadding.mergedWith(
            PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        ).mergedWith(PaddingValues(bottom = 16.dp)).plusNavClearance()
        Box(Modifier.fillMaxSize()) {
            if (searchState.isResultsVisible) {
                CouiLazyColumn(
                    modifier = Modifier.fillMaxSize().topAppBarSearchResults(searchState)
                        .testTag("search_results"),
                    state = list,
                    contentPadding = listPadding,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (showSuggestions && state.query.isNotBlank()) {
                        item {
                            SuggestionRows(state.suggestions, Modifier.fillMaxWidth(), pickKeyword)
                        }
                    }
                    if (searchedBlank && !showSuggestions) {
                        // 第 3 波：本地搜索历史（一键清空、受无痕模式控制）+ 热搜标签（TMDB / Bangumi 热门词条）。
                        if (state.searchHistory.isNotEmpty()) item(key = "search_history") {
                            SearchHistorySection(state.searchHistory, pickKeyword, model::removeSearchHistory, model::clearSearchHistory)
                        }
                        item(key = "search_hot") { HotSearchSection(pickKeyword) }
                        // d15：这个源最近点开过的视频封面。
                        item(key = "search_recents_$sourceKey") { SearchRecentSection(sourceKey, source.kind, model) }
                    } else if (isDrama) {
                        if (state.searching || state.searchedQuery.isNotEmpty()) item { SearchStatus(state, home.currentName) }
                        searchResultItems(state, model, open)
                    } else if (!searchedBlank) {
                        item(key = "plugin_search_$sourceKey") {
                            com.hongguo.android.plugin.PluginSearchSection(pluginQuery, model, only = source, sourceName = home.currentName)
                        }
                    }
                }
            }
        }
    }
}

/** d15：「最近看过」——当前源里从搜索结果点开过的视频封面，三列海报；可清除；没有记录时一句提示。 */
@Composable
private fun SearchRecentSection(sourceKey: String, kind: HomeSourceKind, model: HongguoViewModel) {
    val items = SearchRecents.items.filter { it.source == sourceKey }
    if (items.isEmpty()) {
        Text("搜过并点开的视频会显示在这里", Modifier.fillMaxWidth().padding(top = 24.dp).testTag("search_recents_empty"),
            color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyS, textAlign = TextAlign.Center)
        return
    }
    val context = LocalContext.current
    val vod = remember(context) { com.hongguo.android.plugin.VodRepository.get(context) }
    val plugins = remember(context) { com.hongguo.android.plugin.PluginRepository.get(context) }
    val meta by vod.bangumi.meta.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().testTag("search_recents"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("最近看过", Modifier.weight(1f), fontWeight = FontWeight.Bold, style = COUITheme.textStyles.headlineXS,
                color = COUITheme.colorScheme.labelPrimary)
            TextButton("清除", onClick = { SearchRecents.clear(sourceKey) }, modifier = Modifier.testTag("search_recents_clear"))
        }
        items.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { recent ->
                    // 动漫规则结果本身没有封面，按标题取 Bangumi 海报（与动漫详情同一来源）。
                    val cover = recent.cover.ifBlank {
                        if (kind == HomeSourceKind.ANIME) {
                            LaunchedEffect(recent.title) { vod.bangumi.ensure(recent.title.trim()) }
                            meta[recent.title.trim()]?.cover.orEmpty()
                        } else ""
                    }
                    Column(
                        Modifier.weight(1f).couiClickable {
                            SearchRecents.record(recent)
                            when (kind) {
                                HomeSourceKind.DRAMA -> model.openDramaShared(
                                    DramaCard(recent.id, recent.title, recent.cover, recent.count, recent.summary, recent.extra))
                                HomeSourceKind.ANIME -> {
                                    plugins.openAnimeSubject(recent.title, meta[recent.title.trim()],
                                        com.hongguo.android.plugin.AnimeSearchItem(recent.extra, recent.title, recent.id))
                                    model.openPluginShared(AppTab.ANIME_DETAIL, cover.ifBlank { null })
                                }
                                HomeSourceKind.VOD -> {
                                    vod.openVod(com.hongguo.android.plugin.VodItem(recent.extra, recent.id, recent.title, recent.cover))
                                    model.openPluginShared(AppTab.VOD_DETAIL, cover.ifBlank { null })
                                }
                                // d18：「推荐」里点开过的可以是资源里的可播条目（extra = vod:接口 / anime:规则），也可以是推荐条目（extra = 推荐来源）。
                                HomeSourceKind.RECOMMEND -> if (recent.extra.startsWith("vod:")) {
                                    vod.openVod(com.hongguo.android.plugin.VodItem(recent.extra.removePrefix("vod:"), recent.id, recent.title, recent.cover))
                                    model.openPluginShared(AppTab.VOD_DETAIL, recent.cover.ifBlank { null })
                                } else if (recent.extra.startsWith("anime:")) {
                                    plugins.openAnimeSubject(recent.title, null,
                                        com.hongguo.android.plugin.AnimeSearchItem(recent.extra.removePrefix("anime:"), recent.title, recent.id))
                                    model.openPluginShared(AppTab.ANIME_DETAIL, recent.cover.ifBlank { null })
                                } else {
                                    vod.recommend.selected = com.hongguo.android.plugin.RecItem(recent.extra, recent.id, recent.title, recent.cover, summary = recent.summary)
                                    model.openPluginShared(AppTab.REC_DETAIL, cover.ifBlank { null })
                                }
                            }
                        }.testTag("search_recent_${recent.id}"),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Cover(cover, Modifier.fillMaxWidth().aspectRatio(DramaPosterRatio), ContentScale.Crop)
                        Text(recent.title, color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.bodyS,
                            fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SuggestionRows(suggestions: List<String>, modifier: Modifier, onPick: (String) -> Unit) {
    Card(modifier = modifier.testTag("search_suggestions"), cornerRadius = 16.dp) {
        CardListGroup {
            suggestions.forEach { suggestion ->
                item {
                    BasicComponent(
                        title = suggestion,
                        startAction = {
                            Icon(COUIIcons.Search, null, tint = COUITheme.colorScheme.labelSecondary,
                                modifier = Modifier.size(20.dp))
                        },
                        onClick = { onPick(suggestion) },
                    )
                }
            }
        }
    }
}

/** The searching row and the "……的结果" row. d15：去掉加载行右边的大「取消」（只留顶部取消），文案按当前源。 */
@Composable
private fun SearchStatus(state: HongguoUiState, sourceName: String, modifier: Modifier = Modifier) {
    if (state.searching) {
        Row(modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text("正在「$sourceName」中搜索…", Modifier.padding(start = 12.dp).weight(1f),
                color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyM)
        }
    } else if (state.searchedQuery.isNotEmpty()) {
        Row(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("“${state.searchedQuery}”的结果", fontWeight = FontWeight.Bold,
                style = COUITheme.textStyles.headlineS,
                modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = COUITheme.colorScheme.labelPrimary)
            Text("${state.results.size} 部", color = COUITheme.colorScheme.labelSecondary,
                style = COUITheme.textStyles.bodyS)
        }
    }
}

private fun LazyListScope.searchResultItems(
    state: HongguoUiState,
    model: HongguoViewModel,
    onOpen: (DramaCard) -> Unit,
) {
    if (state.results.isEmpty() && !state.searching && state.searchError == null) {
        item {
            EmptyPrompt(if (state.searchedQuery.isBlank()) "搜索你想看的短剧" else "没有找到相关剧集",
                if (state.searchedQuery.isBlank()) "输入剧名或关键词，查看完整选集。" else "试试缩短关键词，或换个剧名再搜索。")
        }
    }
    itemsIndexed(state.results, key = { _, item -> item.id }) { index, card ->
        DramaResult(card, index, onClick = { onOpen(card) })
    }
    state.searchError?.let { error ->
        item { FailurePanel(error, onRetry = if (state.results.isEmpty()) model::search else model::loadMore) }
    }
    if (state.hasMore && state.searchError == null) item { LoadAheadFooter("search_load_more") }
    if (state.results.isNotEmpty() && !state.hasMore && !state.loadingMore) {
        item { Text("已经到底了", Modifier.fillMaxWidth().padding(vertical = 16.dp),
            color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyXS,
            textAlign = TextAlign.Center) }
    }
}

/** 一条搜索结果：分组卡片（Card 默认 cardBackground），海报 + 标题 + 集数 + 简介。 */
@Composable
internal fun DramaResult(card: DramaCard, index: Int, tag: String = "result_$index", onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth().sharedContainerSource(dramaSharedKey(card.id), cornerRadius = 16.dp).testTag(tag), cornerRadius = 16.dp) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Cover(card.cover, Modifier.sharedPosterSource(dramaSharedKey(card.id)).width(76.dp).height(108.dp))
            Column(Modifier.weight(1f).heightIn(min = 108.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(card.title, color = COUITheme.colorScheme.labelPrimary,
                    style = COUITheme.textStyles.headlineXS, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (card.episodeCount > 0) "${card.episodeCount} 集" else "查看剧集",
                    style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
                if (card.summary.isNotBlank()) Text(card.summary, color = COUITheme.colorScheme.labelSecondary,
                    style = COUITheme.textStyles.bodyS, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("查看选集", color = COUITheme.colorScheme.primaryText,
                        style = COUITheme.textStyles.bodyS, fontWeight = FontWeight.Medium)
                    Icon(COUIIcons.ChevronForward, null, tint = COUITheme.colorScheme.primaryText, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

internal const val DramaPosterRatio = 7f / 10f

@Composable
internal fun PosterImage(url: String, modifier: Modifier, contentScale: ContentScale = ContentScale.Fit) {
    if (url.isNotBlank()) {
        val context = LocalContext.current
        val request = remember(context, url) { ImageRequest.Builder(context).data(url).crossfade(AppMotion.ImageCrossfadeMillis).build() }
        AsyncImage(model = request, contentDescription = null, modifier = modifier, contentScale = contentScale)
    }
}

internal val DramaPosterShape = SquircleShape(14.dp)

/** One clip for the placeholder, artwork and any badges or progress drawn over it. */
@Composable
internal fun Cover(url: String, modifier: Modifier, contentScale: ContentScale = ContentScale.Fit,
                   overlay: @Composable BoxScope.() -> Unit = {}) {
    Box(modifier.clip(DramaPosterShape).background(COUITheme.colorScheme.container4)) {
        PosterLayers(url, contentScale)
        overlay()
    }
}

/** Upstream's call shape (url, title, modifier), kept for the pages merged from upstream as-is. */
@Composable
internal fun Cover(url: String, @Suppress("UNUSED_PARAMETER") title: String, modifier: Modifier,
                   contentScale: ContentScale = ContentScale.Crop) = Cover(url, modifier, contentScale)

/** Artwork inside a frame that already handles clipping and background. */
@Composable
internal fun PosterArtwork(url: String, modifier: Modifier) {
    Box(modifier) { PosterLayers(url) }
}

@Composable
private fun BoxScope.PosterLayers(url: String, contentScale: ContentScale = ContentScale.Fit) {
    Icon(COUIIcons.Image, null, tint = COUITheme.colorScheme.labelSecondary.copy(alpha = .45f),
        modifier = Modifier.align(Alignment.Center).size(28.dp))
    PosterImage(url, Modifier.matchParentSize(), contentScale)
}

/** 最近搜索（上游 #92 搜索历史）：COUI Chip，点按重新搜索，关闭按钮删除单条；标题行右侧清空。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchHistorySection(
    history: List<String>,
    onPick: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
) {
    val colors = COUITheme.colorScheme
    Column(Modifier.fillMaxWidth().testTag("search_history"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("最近搜索", modifier = Modifier.weight(1f), color = colors.labelPrimary,
                style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold))
            TextButton("清空", onClick = onClear, modifier = Modifier.testTag("search_history_clear"),
                minWidth = 0.dp, colors = ButtonDefaults.textButtonColorsBorderless(textColor = colors.labelSecondary),
                materialBackdrop = false)
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            history.forEach { term ->
                Chip(selected = false, onClick = { onPick(term) }, label = term,
                    onClose = { onRemove(term) }, modifier = Modifier.testTag("search_history_$term"))
            }
        }
    }
}

/** 第 3 波：热搜标签（推荐页 TMDB / Bangumi 热门词条；未加载时用本地兜底热词）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HotSearchSection(onPick: (String) -> Unit) {
    val context = LocalContext.current
    val vod = remember(context) { com.hongguo.android.plugin.VodRepository.get(context) }
    val homes by vod.recommend.home.collectAsStateWithLifecycle()
    val terms = remember(homes) { HotSearch.fromHomes(homes) }
    Column(Modifier.fillMaxWidth().testTag("search_hot"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("热搜", color = COUITheme.colorScheme.labelPrimary,
            style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold))
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            terms.forEach { term ->
                Chip(selected = false, onClick = { onPick(term) }, label = term,
                    modifier = Modifier.testTag("search_hot_$term"))
            }
        }
    }
}

/** 失败提示：分组卡片，底色是 COUI 的 containerRed（提示红），文字是 primaryText。 */
@Composable
internal fun FailurePanel(message: String, onRetry: () -> Unit, tag: String = "retry_request") {
    Card(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp,
        colors = CardDefaults.defaultColors(color = COUITheme.colorScheme.containerRed)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(message, modifier = Modifier.weight(1f), color = COUITheme.colorScheme.primaryText,
                style = COUITheme.textStyles.bodyM)
            TextButton("重试", onClick = onRetry, modifier = Modifier.testTag(tag))
        }
    }
}

@Composable
internal fun EmptyPrompt(title: String, subtitle: String) {
    // 全 App 空状态的唯一实现点（搜索 / 首页 / 片库 / 排行 / 发现都经此处）：
    // 第十三轮在此统一补出现淡入，一处改、全处一致，不再条件渲染瞬现。
    AppearFade {
        EmptyState(title, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 40.dp), subtitle = subtitle)
    }
}

/**
 * d16（用户 16:49 截图 1000026027：mifun 搜「电锯人」结果只有一行文字，「展示封面啊你展示个文字干啥」）：插件源（动漫规则 /
 * 影视接口）的搜索结果和短剧一样用海报结果卡（左封面 + 标题 + 副信息 + 查看选集）。封面还在查（Bangumi 按片名补图）时
 * 封面位是呼吸骨架；查完仍没有图才用 Cover 自带的 COUI 图片占位，不退成纯文字行。
 */
@Composable
internal fun PluginResultCard(
    title: String,
    cover: String,
    coverLoading: Boolean,
    lines: List<String>,
    summary: String?,
    tag: String,
    onClick: () -> Unit,
) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth().testTag(tag), cornerRadius = 16.dp) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val coverModifier = Modifier.width(76.dp).height(108.dp)
            androidx.compose.animation.Crossfade(coverLoading && cover.isBlank(), animationSpec = AppMotion.fadeSpec(), label = "pluginCover") { loading ->
                if (loading) {
                    val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "coverPulse")
                    val alpha by pulse.animateFloat(0.45f, 0.9f,
                        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = io.github.suqi8.coui.kmp.anim.COUIEaseEasing),
                            androidx.compose.animation.core.RepeatMode.Reverse), label = "coverAlpha")
                    Box(coverModifier.graphicsLayer { this.alpha = alpha }.clip(DramaPosterShape).background(COUITheme.colorScheme.container4)
                        .testTag("${tag}_cover_loading"))
                } else Cover(cover, coverModifier, ContentScale.Crop)
            }
            Column(Modifier.weight(1f).heightIn(min = 108.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.headlineXS, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                lines.filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let { meta ->
                    Text(meta.joinToString(" · "), style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (!summary.isNullOrBlank()) Text(summary, color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyS,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("查看选集", color = COUITheme.colorScheme.primaryText, style = COUITheme.textStyles.bodyS, fontWeight = FontWeight.Medium)
                    Icon(COUIIcons.ChevronForward, null, tint = COUITheme.colorScheme.primaryText, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
