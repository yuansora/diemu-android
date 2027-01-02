package com.hongguo.android.plugin

import com.hongguo.android.ui.coui.couiHorizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clip
import com.hongguo.android.ui.couiClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.hongguo.android.SearchRecent
import com.hongguo.android.SearchRecents
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.android.AppTab
import com.hongguo.android.openPluginShared
import com.hongguo.android.LocalPluginSharedKey
import com.hongguo.android.pluginSharedKey
import com.hongguo.android.FailurePanel
import com.hongguo.android.HongguoViewModel
import com.hongguo.android.plusNavClearance
import com.hongguo.android.ui.coui.CouiLazyColumn
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.CouiTopBarStyle
import com.hongguo.android.ui.coui.isWideWindow
import com.hongguo.android.ui.coui.mergedWith
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.ChipTabRow
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.topAppBarSearchContent
import io.github.suqi8.coui.kmp.basic.topAppBarSearchResults
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme

/** 动漫页用在哪：内容模式为动漫时的首页 / 搜索页，或混合模式下推入的「动漫」页。 */
internal enum class PluginPageKind { Home, Hub, Search, Results }

private val CardPadding = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)

/**
 * 动漫首页 / 搜索：CouiPageScaffold（SettingsHome 大标题）+ TopAppBarSearchBar 与顶栏联动，在已启用规则里搜索，
 * 结果按规则分组（PreferenceCategory + Card + CardListGroup）。同红果搜索页（SearchScreens.kt）的结构。
 */
@Composable
internal fun AnimeBrowseScreen(model: HongguoViewModel, kind: PluginPageKind) {
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val rules by repo.rules.collectAsStateWithLifecycle()
    val history by repo.animeHistory.collectAsStateWithLifecycle()
    val search by repo.animeSearch.collectAsStateWithLifecycle()
    val loaded by repo.loaded.collectAsStateWithLifecycle()
    val channels by repo.animeChannels.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var scopeRule by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        repo.pendingAnimeScope?.let { scopeRule = it; repo.pendingAnimeScope = null; searching = true }
        if (kind == PluginPageKind.Search || kind == PluginPageKind.Results) searching = true
        // d8：首页「每日放送」点进来时带着片名直接搜。
        repo.pendingAnimeQuery?.let { query = it; repo.pendingAnimeQuery = null; searching = true; repo.searchAnime(it) }
    }
    val searchState = rememberTopAppBarSearchState(active = searching)
    val contentList = rememberLazyListState()
    val resultList = rememberLazyListState()
    val enabledRules = rules.filter { it.enabled }
    LaunchedEffect(loaded, enabledRules) { if (loaded && enabledRules.isNotEmpty()) repo.probeAnimeChannels() }
    val submit: (String) -> Unit = { text ->
        keyboard?.hide(); focus.clearFocus()
        if (text.isNotBlank()) repo.searchAnime(text, scopeRule)
    }
    val openSources = { model.selectTab(AppTab.SOURCE_MANAGER) }
    val openItem: (AnimeSearchItem, Int) -> Unit = { item, road ->
        keyboard?.hide(); focus.clearFocus()
        repo.openAnimeSubject(item.name, null, item, road)
        model.openPluginShared(AppTab.ANIME_DETAIL, null)
    }
    var captchaRule by remember { mutableStateOf<String?>(null) }
    CouiPageScaffold(
        title = "动漫",
        modifier = Modifier.fillMaxSize().testTag("anime_screen"),
        onBack = when (kind) {
            PluginPageKind.Hub -> ({ model.closePluginPage(AppTab.ANIME_HUB) })
            PluginPageKind.Results -> ({ repo.clearAnimeSearch(); model.closePluginPage(AppTab.ANIME_SEARCH) })
            else -> null
        },
        topBarStyle = CouiTopBarStyle.SettingsHome,
        wide = isWideWindow(),
        topBarSearchState = searchState,
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = query,
                onQueryChange = { query = it },
                expanded = searching,
                onExpandedChange = { active ->
                    if (!active && kind == PluginPageKind.Search) { model.closeSearch(); return@TopAppBarSearchBar }
                    if (!active && kind == PluginPageKind.Results) { repo.clearAnimeSearch(); model.closePluginPage(AppTab.ANIME_SEARCH); return@TopAppBarSearchBar }
                    searching = active
                    if (!active) { query = ""; scopeRule = null; repo.clearAnimeSearch() }
                },
                cancelText = "取消",
                modifier = Modifier.testTag("anime_search"),
                onSearch = submit,
                label = scopeRule?.let { "在「$it」中搜索" } ?: "搜索动漫",
            )
        },
    ) { scope ->
        val padding = scope.contentPadding.mergedWith(PaddingValues(bottom = 16.dp)).plusNavClearance()
        Box(Modifier.fillMaxSize()) {
            if (searchState.isContentVisible) {
                CouiLazyColumn(Modifier.fillMaxSize().topAppBarSearchContent(searchState), state = contentList, contentPadding = padding) {
                    if (loaded && rules.isEmpty()) {
                        item(key = "empty") {
                            PluginEmptyState("还没有动漫规则", "在「源管理」里导入 Kazumi 兼容规则（粘贴 JSON、规则地址或规则仓库地址）后，就能在这里搜索和观看。", onOpenSources = openSources)
                        }
                    } else {
                        if (channels.isNotEmpty()) item(key = "channels") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.testTag("anime_channels")) {
                                Text("频道", Modifier.padding(horizontal = 16.dp), style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
                                Row(Modifier.fillMaxWidth().couiHorizontalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    channels.forEach { channel ->
                                        Text(
                                            channel,
                                            color = COUITheme.colorScheme.labelPrimary,
                                            style = COUITheme.textStyles.bodyM,
                                            modifier = Modifier
                                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                                                .background(COUITheme.colorScheme.container4)
                                                .couiClickable {
                                                    query = channel
                                                    searching = true
                                                    repo.searchAnime(channel, scopeRule)
                                                }
                                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                                .testTag("anime_channel_$channel"),
                                        )
                                    }
                                }
                            }
                        }
                        animeHistoryItems(history.take(10), repo) { entry ->
                            openItem(AnimeSearchItem(entry.ruleName, entry.title, entry.src), entry.road)
                        }
                        if (enabledRules.isNotEmpty()) item(key = "rules") {
                            PreferenceCategory(title = "按规则搜索")
                            Card(CardPadding) {
                                CardListGroup {
                                    enabledRules.forEach { installed ->
                                        item {
                                            ArrowPreference(title = installed.rule.name,
                                                summary = if (installed.rule.supported) "只在此规则中搜索" else "暂不支持此规则的 API 模式",
                                                onClick = { scopeRule = installed.rule.name; searching = true })
                                        }
                                    }
                                }
                            }
                        } else if (rules.isNotEmpty()) item(key = "all_disabled") {
                            PluginEmptyState("规则都已关闭", "在「源管理」里打开至少一条规则的开关。", onOpenSources = openSources)
                        }
                    }
                }
            }
            if (searchState.isResultsVisible) {
                CouiLazyColumn(Modifier.fillMaxSize().topAppBarSearchResults(searchState).testTag("anime_results"),
                    state = resultList, contentPadding = padding) {
                    if (scopeRule != null) item(key = "scope") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("只在「$scopeRule」中搜索", Modifier.weight(1f), style = COUITheme.textStyles.bodyS,
                                color = COUITheme.colorScheme.labelSecondary)
                            TextButton("搜索全部", onClick = { scopeRule = null; if (query.isNotBlank()) repo.searchAnime(query) },
                                minWidth = 0.dp, materialBackdrop = false,
                                colors = ButtonDefaults.textButtonColorsBorderless(textColor = COUITheme.colorScheme.primaryText))
                        }
                    }
                    if (rules.isEmpty()) {
                        item { PluginEmptyState("还没有动漫规则", "先在「源管理」里导入规则。", onOpenSources = openSources) }
                    } else if (search.query.isEmpty()) {
                        item { PromptText("输入片名后按搜索，会在已启用的规则里一起查找。") }
                    } else {
                        animeResultGroups(search, onOpen = { openItem(it, 0) }, onRetry = repo::retryRuleSearch,
                            onCaptcha = { captchaRule = it })
                    }
                }
            }
            CaptchaSheet(ruleName = captchaRule, keyword = search.query, onDismiss = { captchaRule = null },
                onDone = { name -> captchaRule = null; repo.retryRuleSearch(name) })
        }
    }
}

@Composable
internal fun PromptText(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp), textAlign = TextAlign.Center,
        style = COUITheme.textStyles.bodyM, color = COUITheme.colorScheme.labelSecondary)
}

internal fun LazyListScope.animeHistoryItems(history: List<AnimeHistoryEntry>, repo: PluginRepository, onOpen: (AnimeHistoryEntry) -> Unit) {
    if (history.isEmpty()) return
    item(key = "anime_history") {
        PreferenceCategory(title = "继续观看")
        Card(CardPadding) {
            CardListGroup {
                history.forEach { entry ->
                    item {
                        BasicComponent(
                            title = entry.title,
                            summary = buildString {
                                append(entry.ruleName).append(" · ").append(entry.episodeName)
                                if (entry.positionMs > 0) append(" · 看到 ").append(formatDuration(entry.positionMs))
                            },
                            onClick = { onOpen(entry) },
                        )
                    }
                }
            }
        }
    }
}

/** 搜索结果按规则分组：每条规则一个分类标题 + 一张卡片；加载中、失败、需要验证都在卡片里。 */
internal fun LazyListScope.animeResultGroups(
    search: AnimeSearchUi,
    onOpen: (AnimeSearchItem) -> Unit,
    onRetry: (String) -> Unit,
    onCaptcha: (String) -> Unit,
) {
    if (search.results.isEmpty()) {
        item { PromptText("没有可用的规则：请在「源管理」里打开规则。") }
        return
    }
    search.results.forEach { (ruleName, state) ->
        // d8：有结果时改为「规则名 数量」+ 横向海报行（Bangumi 补封面），加载 / 失败 / 验证仍在 COUI 卡片里。
        if (!state.loading && !state.captcha && state.error == null && state.items.isNotEmpty()) {
            item(key = "rule_$ruleName") {
                Column(Modifier.padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.hongguo.android.CinemaSectionHeader(ruleName, count = state.items.size)
                    AnimeResultPosters(state.items, onOpen)
                }
            }
            return@forEach
        }
        item(key = "rule_$ruleName") {
            PreferenceCategory(title = if (state.loading || state.error != null || state.captcha) ruleName else "$ruleName（${state.items.size}）")
            Card(CardPadding) {
                CardListGroup {
                    when {
                        state.loading -> item {
                            BasicComponent(title = "正在搜索…", startAction = { CircularProgressIndicator(size = 20.dp, strokeWidth = 2.dp) })
                        }
                        state.captcha -> item {
                            BasicComponent(title = "需要验证", summary = "该站点要求先完成验证（由你自己操作，App 不会自动处理）",
                                endActions = { SmallAction("去验证") { onCaptcha(ruleName) } })
                        }
                        state.error != null -> item {
                            BasicComponent(title = "搜索失败", summary = state.error, endActions = { SmallAction("重试") { onRetry(ruleName) } })
                        }
                        state.items.isEmpty() -> item { BasicComponent(title = "没有结果", summary = "换个关键词试试") }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SmallAction(text: String, onClick: () -> Unit) {
    TextButton(text, onClick = onClick, minWidth = 0.dp, materialBackdrop = false,
        colors = ButtonDefaults.textButtonColorsBorderless(textColor = COUITheme.colorScheme.primaryText))
}

/**
 * 内容模式为动漫时的「发现」。d13（用户截图 1000025969「这里改成继续观看页 然后改成显示图片的而不是显示文字
 * 然后继续观看可删去」）：整页是「继续观看」——16:9 封面卡两列网格（与首页继续观看同一张 CinemaContinueCard：
 * 进度条、剩余时间、集名 · 规则），长按删除并给「撤销」。规则 / 源管理入口已在首页「页面管理」里，这里不再重复。
 */
@Composable
internal fun AnimeDiscoverScreen(model: HongguoViewModel) {
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val bangumi = rememberBangumi()
    val allHistory by repo.animeHistory.collectAsStateWithLifecycle()
    // d16 严格源范围：只列当前这条规则的继续观看。
    val homeSource = com.hongguo.android.rememberHomeSourceState().current
    val history = remember(allHistory, homeSource) {
        if (homeSource.kind == HomeSourceKind.ANIME) allHistory.filter { it.ruleName == homeSource.id } else allHistory
    }
    val meta by bangumi.meta.collectAsStateWithLifecycle()
    LaunchedEffect(history) { history.take(40).forEach { bangumi.ensure(it.title) } }
    val undo = com.hongguo.android.LocalAppUndoNotice.current
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    androidx.compose.runtime.CompositionLocalProvider(LocalPluginSharedKey provides pluginSharedKey(AppTab.ANIME_DETAIL)) { CouiPageScaffold(title = "继续观看", modifier = Modifier.fillMaxSize().testTag("anime_discover"),
        topBarStyle = CouiTopBarStyle.Section, wide = isWideWindow()) { scope ->
        CouiLazyColumn(Modifier.fillMaxSize(),
            contentPadding = scope.contentPadding.mergedWith(PaddingValues(start = com.hongguo.android.ui.DiemuMaterial.PageMargin,
                end = com.hongguo.android.ui.DiemuMaterial.PageMargin, bottom = 16.dp)).plusNavClearance(),
            verticalArrangement = Arrangement.spacedBy(com.hongguo.android.ui.DiemuMaterial.ItemGap)) {
            if (history.isEmpty()) {
                item(key = "empty") { PluginEmptyState("还没有观看记录", "在首页点开一部番剧播放后，会出现在这里。", onOpenSources = { model.selectTab(AppTab.SOURCE_MANAGER) }) }
                return@CouiLazyColumn
            }
            val rows = history.chunked(2)
            items(rows.size, key = { "row_" + rows[it].first().id }) { i ->
                Row(Modifier.animateItem(fadeInSpec = com.hongguo.android.ui.AppMotion.fadeSpec(),
                    placementSpec = com.hongguo.android.ui.AppMotion.offsetSpring(), fadeOutSpec = com.hongguo.android.ui.AppMotion.fadeSpec()),
                    horizontalArrangement = Arrangement.spacedBy(com.hongguo.android.ui.DiemuMaterial.ItemGap)) {
                    rows[i].forEach { entry ->
                        com.hongguo.android.CinemaContinueCard(
                            title = entry.title,
                            subtitle = "${entry.episodeName} · ${entry.ruleName}",
                            cover = meta[entry.title.trim()]?.cover.orEmpty(),
                            progress = if (entry.durationMs > 0) entry.positionMs.toFloat() / entry.durationMs else null,
                            badge = if (entry.durationMs > 0) com.hongguo.android.cinemaClock((entry.durationMs - entry.positionMs).coerceAtLeast(0)) else null,
                            onClick = {
                                repo.openAnimeSubject(entry.title, meta[entry.title.trim()],
                                    AnimeSearchItem(entry.ruleName, entry.title, entry.src), entry.road)
                                model.openPluginShared(AppTab.ANIME_DETAIL, meta[entry.title.trim()]?.cover)
                            },
                            onLongPress = {
                                haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                repo.removeAnimeHistory(entry.id)
                                undo("已删除「${entry.title}」") { repo.restoreAnimeHistory(entry) }
                            },
                            width = androidx.compose.ui.unit.Dp.Unspecified,
                            modifier = Modifier.weight(1f).testTag("anime_discover_continue"),
                        )
                    }
                    if (rows[i].size == 1) Spacer(Modifier.weight(1f))
                }
            }
            item(key = "hint") {
                Text("长按卡片可删除记录", Modifier.fillMaxWidth().padding(top = 4.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelTertiary)
            }
        }
    } }
}

/** 动漫详情：线路（ChipTabRow，同红果选集范围）+ 选集网格（同红果详情页的圆角选集按钮）。 */
/** 线路 + 4 列选集（集名可能较长，所以比红果的 6 列少）。 */
internal fun LazyListScope.animeEpisodeItems(
    roads: List<AnimeRoad>,
    road: Int,
    highlight: Int?,
    onRoad: (Int) -> Unit,
    header: Boolean = true,
    onPlay: (Int) -> Unit,
) {
    val current = roads.getOrNull(road) ?: return
    if (header) item(key = "episode_header") { AnimeEpisodeHeader(roads, road, onRoad) }
    episodeGrid(current, road, highlight, onPlay)
}

/** d21：选集标题 + 线路 chip（播放器选集面板里固定在顶部，不随选集滚走——录屏里看不清当前线路）。 */
@Composable
internal fun AnimeEpisodeHeader(roads: List<AnimeRoad>, road: Int, onRoad: (Int) -> Unit) {
    val current = roads.getOrNull(road) ?: return
    run {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("选集", style = COUITheme.textStyles.headlineS.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                color = COUITheme.colorScheme.labelPrimary)
            if (roads.size > 1) {
                ChipTabRow(tabs = roads.map { it.name }, selectedTabIndex = road, onTabSelected = onRoad,
                    modifier = Modifier.weight(1f).testTag("anime_roads"), horizontalPadding = 0.dp)
            } else {
                Spacer(Modifier.weight(1f))
                Text("共 ${current.episodes.size} 集", style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary)
            }
        }
    }
}

private fun LazyListScope.episodeGrid(current: AnimeRoad, road: Int, highlight: Int?, onPlay: (Int) -> Unit) {
    items(current.episodes.indices.chunked(4), key = { "ep_${road}_${it.first()}" }) { row ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { index ->
                val selected = index == highlight
                Surface(
                    onClick = { onPlay(index) },
                    shape = CircleShape,
                    color = if (selected) COUITheme.colorScheme.primary else COUITheme.colorScheme.container4,
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp).testTag("anime_episode_$index"),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(current.episodes[index].name, style = COUITheme.textStyles.bodyM,
                            color = if (selected) COUITheme.colorScheme.onPrimary else COUITheme.colorScheme.labelPrimary,
                            fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp))
                    }
                }
            }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** d11：统一搜索——红果短剧结果后面按源分组接着显示「影视 · 接口名」与「动漫 · 规则名」的结果（电视模式已删）。 */
@Composable
internal fun PluginSearchSection(query: String, model: HongguoViewModel, only: HomeSource? = null, sourceName: String? = null) {
    if (only != null) { ScopedPluginSearch(query, model, only, sourceName ?: only.id); return }
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val rules by repo.rules.collectAsStateWithLifecycle()
    val search by repo.animeSearch.collectAsStateWithLifecycle()
    val vod = remember(context) { VodRepository.get(context) }
    val vodSites by vod.sites.collectAsStateWithLifecycle()
    val vodSearch by vod.search.collectAsStateWithLifecycle()
    LaunchedEffect(query, rules.count { it.enabled }) { if (query.isNotBlank() && rules.any { it.enabled }) repo.searchAnime(query) }
    LaunchedEffect(query, vodSites.count { it.enabled }) { if (query.isNotBlank() && vodSites.any { it.enabled }) vod.searchVod(query) }
    var captchaRule by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().testTag("plugin_search_section")) {
        if (rules.any { it.enabled } && search.query == query.trim()) {
            search.results.forEach { (ruleName, state) ->
                PreferenceCategory(title = "动漫 · $ruleName")
                Card(Modifier.padding(bottom = 16.dp)) {
                    CardListGroup {
                        when {
                            state.loading -> item { BasicComponent(title = "正在搜索…", startAction = { CircularProgressIndicator(size = 20.dp, strokeWidth = 2.dp) }) }
                            state.captcha -> item { BasicComponent(title = "需要验证", endActions = { SmallAction("去验证") { captchaRule = ruleName } }) }
                            state.error != null -> item { BasicComponent(title = "搜索失败", summary = state.error, endActions = { SmallAction("重试") { repo.retryRuleSearch(ruleName) } }) }
                            state.items.isEmpty() -> item { BasicComponent(title = "没有结果") }
                            else -> state.items.take(10).forEach { result ->
                                item {
                                    BasicComponent(title = result.name, summary = result.ruleName, onClick = {
                                        repo.openAnimeSubject(result.name, null, result); model.openPluginShared(AppTab.ANIME_DETAIL, null)
                                    })
                                }
                            }
                        }
                    }
                }
            }
        }
        if (vodSites.any { it.enabled } && vodSearch.query == query.trim()) {
            vodSearch.results.forEach { (siteId, state) ->
                PreferenceCategory(title = "影视 · ${vod.siteOf(siteId)?.name ?: siteId}")
                Card(Modifier.padding(bottom = 16.dp)) {
                    CardListGroup {
                        when {
                            state.loading -> item { BasicComponent(title = "正在搜索…", startAction = { CircularProgressIndicator(size = 20.dp, strokeWidth = 2.dp) }) }
                            state.error != null -> item { BasicComponent(title = "搜索失败", summary = state.error) }
                            state.items.isEmpty() -> item { BasicComponent(title = "没有结果") }
                            else -> state.items.take(10).forEach { result ->
                                item {
                                    BasicComponent(title = result.name, summary = result.remarks.ifBlank { null }, onClick = {
                                        vod.openVod(result); model.openPluginShared(AppTab.VOD_DETAIL, null)
                                    })
                                }
                            }
                        }
                    }
                }
            }
        }
        CaptchaSheet(ruleName = captchaRule, keyword = search.query, onDismiss = { captchaRule = null },
            onDone = { name -> captchaRule = null; repo.retryRuleSearch(name) })
    }
}


/**
 * d15（用户「当前在哪个源就只能搜到哪个源的内容」）：只搜当前主页源（一条动漫规则或一个影视接口）。
 * 版式与短剧搜索一致：加载行（只留顶部取消）→「“关键词”的结果 N 部」→ 结果卡片。点开的结果记进搜索页「最近看过」。
 */
@Composable
private fun ScopedPluginSearch(query: String, model: HongguoViewModel, source: HomeSource, sourceName: String) {
    if (source.kind == HomeSourceKind.RECOMMEND) { UnifiedRecommendSearch(query, model, source.encode()); return }
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val vod = remember(context) { VodRepository.get(context) }
    val animeSearch by repo.animeSearch.collectAsStateWithLifecycle()
    val vodSearch by vod.search.collectAsStateWithLifecycle()
    val sourceKey = source.encode()
    val keyword = query.trim()
    // 详情返回时列表项会重新进入组合。只复用本次搜索仍在仓库里的那一行，避免重置滚动位置。
    val anime = animeSearch.results[source.id].takeIf { source.kind == HomeSourceKind.ANIME && animeSearch.query == keyword }
    val vodRow = vodSearch.results[source.id].takeIf { source.kind == HomeSourceKind.VOD && vodSearch.query == keyword }
    var submitted by rememberSaveable(sourceKey, keyword) { mutableStateOf(false) }
    LaunchedEffect(keyword, sourceKey) {
        if (keyword.isBlank() || (submitted && (anime != null || vodRow != null))) return@LaunchedEffect
        when (source.kind) {
            HomeSourceKind.ANIME -> repo.searchAnime(keyword, onlyRule = source.id)
            HomeSourceKind.VOD -> vod.searchVod(keyword, onlySite = source.id)
            HomeSourceKind.DRAMA, HomeSourceKind.RECOMMEND -> Unit
        }
        submitted = true
    }
    var captchaRule by remember { mutableStateOf<String?>(null) }
    // 当前这个源的一行状态（换关键词后旧结果不显示）。
    data class ScopeRow(val loading: Boolean, val error: String?, val captcha: Boolean, val count: Int)
    val row = when {
        anime != null -> ScopeRow(anime.loading, anime.error, anime.captcha, anime.items.size)
        vodRow != null -> ScopeRow(vodRow.loading, vodRow.error, false, vodRow.items.size)
        else -> ScopeRow(true, null, false, 0)
    }
    Column(Modifier.fillMaxWidth().testTag("plugin_search_section"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (row.loading) {
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(size = 20.dp, strokeWidth = 2.dp)
                Text("正在「$sourceName」中搜索…", Modifier.padding(start = 12.dp).weight(1f),
                    color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyM)
            }
            return@Column
        }
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("“$keyword”的结果", fontWeight = FontWeight.Bold, style = COUITheme.textStyles.headlineS,
                modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = COUITheme.colorScheme.labelPrimary)
            if (row.error == null && !row.captcha) Text("${row.count} 部", color = COUITheme.colorScheme.labelSecondary,
                style = COUITheme.textStyles.bodyS)
        }
        val bangumi = rememberBangumi()
        val meta by bangumi.meta.collectAsStateWithLifecycle()
        LaunchedEffect(anime?.items) { anime?.items?.take(30)?.forEach { bangumi.ensure(it.name) } }
        when {
            row.captcha || row.error != null || row.count == 0 -> Card(Modifier.fillMaxWidth()) {
                CardListGroup {
                    when {
                        row.captcha -> item { BasicComponent(title = "需要验证", endActions = { SmallAction("去验证") { captchaRule = source.id } }) }
                        row.error != null -> item {
                            BasicComponent(title = "搜索失败", summary = row.error, endActions = {
                                SmallAction("重试") {
                                    if (source.kind == HomeSourceKind.ANIME) repo.retryRuleSearch(source.id) else vod.searchVod(keyword, onlySite = source.id)
                                }
                            })
                        }
                        else -> item { BasicComponent(title = "没有找到相关内容", summary = "试试缩短关键词，或换个名称再搜索。") }
                    }
                }
            }
            // d16：结果一律海报卡（规则结果没有图 → Bangumi 按片名补封面，查的时候封面位是骨架）。
            anime != null -> anime.items.forEachIndexed { index, result ->
                val key = result.name.trim()
                val subject = meta[key]
                com.hongguo.android.PluginResultCard(
                    title = result.name,
                    // 源自己的图优先；没有 → Bangumi 按片名补；还在查 → 骨架；都没有 → COUI 图片占位。
                    cover = result.cover.ifBlank { subject?.cover.orEmpty() },
                    coverLoading = result.cover.isBlank() && !meta.containsKey(key),
                    lines = listOfNotNull(subject?.airDate?.take(4), subject?.score?.takeIf { it > 0 }?.let { "★ %.1f".format(it) }, sourceName),
                    summary = subject?.summary,
                    tag = "plugin_result_$index",
                    onClick = {
                        SearchRecents.record(SearchRecent(sourceKey, result.name, result.cover.ifBlank { subject?.cover.orEmpty() }, result.src, result.ruleName))
                        repo.openAnimeSubject(result.name, subject, result); model.openPluginShared(AppTab.ANIME_DETAIL, result.cover.ifBlank { subject?.cover.orEmpty() }.ifBlank { null })
                    },
                )
            }
            vodRow != null -> vodRow.items.forEachIndexed { index, result ->
                com.hongguo.android.PluginResultCard(
                    title = result.name,
                    cover = result.pic,
                    coverLoading = false,
                    lines = listOf(result.year, result.typeName, result.remarks),
                    summary = result.content.ifBlank { null },
                    tag = "plugin_result_$index",
                    onClick = {
                        SearchRecents.record(SearchRecent(sourceKey, result.name, result.pic, result.id, result.siteId))
                        vod.openVod(result); model.openPluginShared(AppTab.VOD_DETAIL, result.pic.ifBlank { null })
                    },
                )
            }
        }
    }
    CaptchaSheet(ruleName = captchaRule, keyword = animeSearch.query, onDismiss = { captchaRule = null },
        onDone = { name -> captchaRule = null; repo.retryRuleSearch(name) })
}
