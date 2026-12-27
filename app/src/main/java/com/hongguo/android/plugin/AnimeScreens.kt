package com.hongguo.android.plugin

import androidx.compose.foundation.layout.Arrangement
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
internal enum class PluginPageKind { Home, Hub, Search }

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
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var scopeRule by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        repo.pendingAnimeScope?.let { scopeRule = it; repo.pendingAnimeScope = null; searching = true }
        if (kind == PluginPageKind.Search) searching = true
    }
    val searchState = rememberTopAppBarSearchState(active = searching)
    val contentList = rememberLazyListState()
    val resultList = rememberLazyListState()
    val enabledRules = rules.filter { it.enabled }
    val submit: (String) -> Unit = { text ->
        keyboard?.hide(); focus.clearFocus()
        if (text.isNotBlank()) repo.searchAnime(text, scopeRule)
    }
    val openSources = { model.selectTab(AppTab.SOURCE_MANAGER) }
    val openItem: (AnimeSearchItem, Int) -> Unit = { item, road ->
        keyboard?.hide(); focus.clearFocus()
        repo.openAnime(item, road)
        model.selectTab(AppTab.ANIME_DETAIL)
    }
    var captchaRule by remember { mutableStateOf<String?>(null) }
    CouiPageScaffold(
        title = "动漫",
        modifier = Modifier.fillMaxSize().testTag("anime_screen"),
        onBack = if (kind == PluginPageKind.Hub) ({ model.closePluginPage(AppTab.ANIME_HUB) }) else null,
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
                        else -> state.items.forEach { result ->
                            item {
                                BasicComponent(title = result.name, summary = result.src.substringAfter("://").take(60),
                                    onClick = { onOpen(result) }, modifier = Modifier.testTag("anime_result"))
                            }
                        }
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

/** 内容模式为动漫时的「发现」：已启用的规则（点开只在该规则里搜）与全部观看记录。 */
@Composable
internal fun AnimeDiscoverScreen(model: HongguoViewModel) {
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val rules by repo.rules.collectAsStateWithLifecycle()
    val history by repo.animeHistory.collectAsStateWithLifecycle()
    val loaded by repo.loaded.collectAsStateWithLifecycle()
    CouiPageScaffold(title = "发现", modifier = Modifier.fillMaxSize().testTag("anime_discover"),
        topBarStyle = CouiTopBarStyle.Section, wide = isWideWindow()) { scope ->
        CouiLazyColumn(Modifier.fillMaxSize(), contentPadding = scope.contentPadding.mergedWith(PaddingValues(bottom = 16.dp)).plusNavClearance()) {
            if (loaded && rules.isEmpty()) {
                item { PluginEmptyState("还没有动漫规则", "在「源管理」里导入 Kazumi 兼容规则后，这里会列出可以搜索的站点。") { model.selectTab(AppTab.SOURCE_MANAGER) } }
                return@CouiLazyColumn
            }
            item(key = "rules") {
                PreferenceCategory(title = "规则")
                Card(CardPadding) {
                    CardListGroup {
                        rules.forEach { installed ->
                            item {
                                ArrowPreference(
                                    title = installed.rule.name,
                                    summary = when {
                                        !installed.enabled -> "已关闭"
                                        !installed.rule.supported -> "暂不支持 API 模式"
                                        else -> "在此规则中搜索"
                                    },
                                    onClick = {
                                        if (installed.enabled) {
                                            repo.pendingAnimeScope = installed.rule.name
                                            model.selectTab(AppTab.SEARCH)
                                        } else model.selectTab(AppTab.SOURCE_MANAGER)
                                    },
                                )
                            }
                        }
                        item { ArrowPreference(title = "源管理", summary = "导入、更新或关闭规则", onClick = { model.selectTab(AppTab.SOURCE_MANAGER) }) }
                    }
                }
            }
            animeHistoryItems(history, repo) { entry ->
                repo.openAnime(AnimeSearchItem(entry.ruleName, entry.title, entry.src), entry.road)
                model.selectTab(AppTab.ANIME_DETAIL)
            }
        }
    }
}

/** 动漫详情：线路（ChipTabRow，同红果选集范围）+ 选集网格（同红果详情页的圆角选集按钮）。 */
@Composable
internal fun AnimeDetailScreen(model: HongguoViewModel) {
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val detail by repo.animeDetail.collectAsStateWithLifecycle()
    val history by repo.animeHistory.collectAsStateWithLifecycle()
    val item = detail.item
    val watched = item?.let { i -> history.firstOrNull { it.id == animeHistoryId(i.ruleName, i.src) } }
    CouiPageScaffold(
        title = item?.name ?: "动漫",
        subtitle = item?.ruleName.orEmpty(),
        modifier = Modifier.fillMaxSize().testTag("anime_detail"),
        onBack = { model.closePluginPage(AppTab.ANIME_DETAIL) },
        wide = isWideWindow(),
    ) { scope ->
        CouiLazyColumn(Modifier.fillMaxSize(), contentPadding = scope.contentPadding.mergedWith(PaddingValues(bottom = 24.dp))) {
            if (item == null) {
                item { PromptText("没有选中的动漫") }
                return@CouiLazyColumn
            }
            item(key = "info") {
                Card(CardPadding) {
                    CardListGroup {
                        item { BasicComponent(title = item.name, summary = "来源：${item.ruleName}") }
                        if (watched != null && detail.roads.isNotEmpty()) item {
                            ArrowPreference(title = "继续观看", summary = "${watched.episodeName} · 看到 ${formatDuration(watched.positionMs)}",
                                onClick = {
                                    val road = watched.road.coerceIn(0, detail.roads.size - 1)
                                    val episode = watched.episode.coerceIn(0, detail.roads[road].episodes.size - 1)
                                    repo.playAnime(item, detail.roads, road, episode)
                                    model.selectTab(AppTab.ANIME_PLAYER)
                                })
                        }
                    }
                }
            }
            when {
                detail.loading -> item(key = "loading") {
                    Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(size = 20.dp, strokeWidth = 2.dp)
                        Text("正在读取剧集…", Modifier.padding(start = 12.dp), style = COUITheme.textStyles.bodyM,
                            color = COUITheme.colorScheme.labelSecondary)
                    }
                }
                detail.error != null -> item(key = "error") {
                    Box(Modifier.padding(horizontal = 16.dp)) { FailurePanel(detail.error!!, onRetry = { repo.openAnime(item, detail.road) }, tag = "anime_detail_retry") }
                }
                else -> animeEpisodeItems(detail.roads, detail.road, highlight = watched?.takeIf { it.road == detail.road }?.episode,
                    onRoad = repo::selectRoad) { episode ->
                    repo.playAnime(item, detail.roads, detail.road, episode)
                    model.selectTab(AppTab.ANIME_PLAYER)
                }
            }
        }
    }
}

/** 线路 + 4 列选集（集名可能较长，所以比红果的 6 列少）。 */
internal fun LazyListScope.animeEpisodeItems(
    roads: List<AnimeRoad>,
    road: Int,
    highlight: Int?,
    onRoad: (Int) -> Unit,
    onPlay: (Int) -> Unit,
) {
    val current = roads.getOrNull(road) ?: return
    item(key = "episode_header") {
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

/** 混合模式：红果搜索结果后面接着显示动漫规则与电视频道的结果。 */
@Composable
internal fun PluginSearchSection(query: String, model: HongguoViewModel) {
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val rules by repo.rules.collectAsStateWithLifecycle()
    val search by repo.animeSearch.collectAsStateWithLifecycle()
    val channelsMap by repo.channels.collectAsStateWithLifecycle()
    LaunchedEffect(query, rules.count { it.enabled }) { if (query.isNotBlank() && rules.any { it.enabled }) repo.searchAnime(query) }
    val tvMatches = remember(query, channelsMap) {
        if (query.isBlank()) emptyList() else repo.channelRefs().filter { it.channel.name.contains(query, ignoreCase = true) }.take(30)
    }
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
                                        repo.openAnime(result); model.selectTab(AppTab.ANIME_DETAIL)
                                    })
                                }
                            }
                        }
                    }
                }
            }
        }
        if (tvMatches.isNotEmpty()) {
            PreferenceCategory(title = "电视频道")
            Card(Modifier.padding(bottom = 16.dp)) {
                CardListGroup {
                    tvMatches.forEachIndexed { index, ref ->
                        item {
                            BasicComponent(title = ref.channel.name, summary = ref.channel.group.ifEmpty { null },
                                startAction = { ChannelLogo(ref.channel.logo) },
                                onClick = { repo.playTv(tvMatches, index); model.selectTab(AppTab.TV_PLAYER) })
                        }
                    }
                }
            }
        }
        CaptchaSheet(ruleName = captchaRule, keyword = search.query, onDismiss = { captchaRule = null },
            onDone = { name -> captchaRule = null; repo.retryRuleSearch(name) })
    }
}
