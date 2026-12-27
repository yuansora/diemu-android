package com.hongguo.android.plugin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.android.AppTab
import com.hongguo.android.HongguoViewModel
import com.hongguo.android.plusNavClearance
import com.hongguo.android.ui.coui.CouiLazyColumn
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.CouiTopBarStyle
import com.hongguo.android.ui.coui.isWideWindow
import com.hongguo.android.ui.coui.mergedWith
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.ChipTabRow
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.topAppBarSearchContent
import io.github.suqi8.coui.kmp.basic.topAppBarSearchResults
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.FavoritesFill
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.delay

private const val TabFavorites = "收藏"
private const val TabRecent = "最近"
private const val TabAll = "全部"
/** 一张卡片里放的频道行数：长列表拆成多张卡片懒加载，避免一次组合几百行。 */
private const val RowsPerCard = 30

/** 每分钟走一次的「现在」，给节目单的正在播 / 下一个用。 */
@Composable
internal fun rememberMinuteClock(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            now = System.currentTimeMillis()
        }
    }
    return now
}

/**
 * 电视频道列表：内容模式为电视时的首页 / 搜索页，或混合模式推入的「电视」页。
 * 分组用 COUI ChipTabRow（收藏 / 最近 / 全部 / 各 group-title），频道是卡片里的 COUI 行（台标、节目单、收藏）。
 * 搜索与顶栏联动（TopAppBarSearchBar），按频道名在本地过滤。
 */
@Composable
internal fun TvBrowseScreen(model: HongguoViewModel, kind: PluginPageKind) {
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val playlists by repo.playlists.collectAsStateWithLifecycle()
    val channels by repo.channels.collectAsStateWithLifecycle()
    val favorites by repo.favorites.collectAsStateWithLifecycle()
    val recents by repo.recents.collectAsStateWithLifecycle()
    val dead by repo.deadChannels.collectAsStateWithLifecycle()
    val epg by repo.epg.collectAsStateWithLifecycle()
    val loaded by repo.loaded.collectAsStateWithLifecycle()
    val groupRequest by repo.tvGroupRequest.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var searching by rememberSaveable { mutableStateOf(kind == PluginPageKind.Search) }
    var query by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf(TabAll) }
    LaunchedEffect(groupRequest) { groupRequest?.let { tab = it; repo.tvGroupRequest.value = null } }
    LaunchedEffect(playlists) { repo.loadEpgIfNeeded() }
    val now = rememberMinuteClock()
    val all = remember(playlists, channels) { repo.channelRefs() }
    val groups = remember(all) { all.map { it.channel.group }.filter { it.isNotBlank() }.distinct() }
    val tabs = remember(groups) { listOf(TabFavorites, TabRecent, TabAll) + groups }
    val shown = remember(tab, all, favorites, recents) {
        when (tab) {
            TabFavorites -> favorites.mapNotNull(repo::refOf)
            TabRecent -> recents.mapNotNull(repo::refOf)
            TabAll -> all
            else -> all.filter { it.channel.group == tab }
        }
    }
    val matches = remember(query, all) { if (query.isBlank()) emptyList() else all.filter { it.channel.name.contains(query.trim(), ignoreCase = true) } }
    val searchState = rememberTopAppBarSearchState(active = searching)
    val contentList = rememberLazyListState()
    val play: (List<TvChannelRef>, Int) -> Unit = { list, index ->
        keyboard?.hide(); focus.clearFocus()
        repo.playTv(list, index)
        model.selectTab(AppTab.TV_PLAYER)
    }
    CouiPageScaffold(
        title = "电视",
        modifier = Modifier.fillMaxSize().testTag("tv_screen"),
        onBack = if (kind == PluginPageKind.Hub) ({ model.closePluginPage(AppTab.TV_HUB) }) else null,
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
                    if (!active) query = ""
                },
                cancelText = "取消",
                modifier = Modifier.testTag("tv_search"),
                onSearch = { keyboard?.hide(); focus.clearFocus() },
                label = "搜索频道",
            )
        },
    ) { scope ->
        val padding = scope.contentPadding.mergedWith(PaddingValues(bottom = 16.dp)).plusNavClearance()
        Box(Modifier.fillMaxSize()) {
            if (searchState.isContentVisible) {
                CouiLazyColumn(Modifier.fillMaxSize().topAppBarSearchContent(searchState), state = contentList, contentPadding = padding) {
                    if (loaded && playlists.isEmpty()) {
                        item(key = "empty") {
                            PluginEmptyState("还没有直播源", "在「源管理」里添加 M3U / M3U8 播放列表（填地址或粘贴内容）后，频道会显示在这里。") {
                                model.selectTab(AppTab.SOURCE_MANAGER)
                            }
                        }
                        return@CouiLazyColumn
                    }
                    item(key = "tabs") {
                        ChipTabRow(tabs = tabs, selectedTabIndex = tabs.indexOf(tab).coerceAtLeast(0),
                            onTabSelected = { tab = tabs[it] }, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).testTag("tv_groups"))
                    }
                    if (shown.isEmpty()) {
                        item(key = "none") {
                            PromptText(when (tab) {
                                TabFavorites -> "还没有收藏的频道。点频道右侧的星标即可收藏。"
                                TabRecent -> "还没有看过的频道。"
                                else -> "这个分组里没有频道。"
                            })
                        }
                    } else {
                        channelCards(shown, favorites.toSet(), dead, epg, now, keyPrefix = "tab_$tab",
                            onFavorite = repo::toggleFavorite) { index -> play(shown, index) }
                    }
                }
            }
            if (searchState.isResultsVisible) {
                CouiLazyColumn(Modifier.fillMaxSize().topAppBarSearchResults(searchState).testTag("tv_results"), contentPadding = padding) {
                    when {
                        playlists.isEmpty() -> item { PluginEmptyState("还没有直播源", "先在「源管理」里添加直播源。") { model.selectTab(AppTab.SOURCE_MANAGER) } }
                        query.isBlank() -> item { PromptText("输入频道名查找。") }
                        matches.isEmpty() -> item { PromptText("没有找到“$query”。") }
                        else -> channelCards(matches, favorites.toSet(), dead, epg, now, keyPrefix = "search",
                            onFavorite = repo::toggleFavorite) { index -> play(matches, index) }
                    }
                }
            }
        }
    }
}

/** 频道行拆成每 [RowsPerCard] 行一张 COUI 卡片（Card + CardListGroup），按卡片懒加载。 */
internal fun LazyListScope.channelCards(
    channels: List<TvChannelRef>,
    favorites: Set<String>,
    dead: Set<String>,
    epg: Map<String, List<EpgProgramme>>,
    now: Long,
    keyPrefix: String,
    currentId: String? = null,
    onFavorite: (TvChannelRef) -> Unit,
    onPlay: (Int) -> Unit,
) {
    val chunks = channels.indices.chunked(RowsPerCard)
    // d8：以前每 30 行一张独立卡片、卡间 16dp 空隙，长列表看起来一截一截断开。现在各段首尾相接拼成一张连续卡片：
    // 首段上圆角、末段下圆角、中间直角，同一 COUI 卡片底色，仍按段懒加载。
    itemsIndexed(chunks, key = { index, _ -> "${keyPrefix}_$index" }) { chunkIndex, indices ->
        val first = chunkIndex == 0
        val last = chunkIndex == chunks.lastIndex
        val r = io.github.suqi8.coui.kmp.basic.CardDefaults.CornerRadius
        val shape = when {
            first && last -> io.github.suqi8.coui.kmp.squircle.SquircleShape(r)
            first -> androidx.compose.foundation.shape.RoundedCornerShape(topStart = r, topEnd = r)
            last -> androidx.compose.foundation.shape.RoundedCornerShape(bottomStart = r, bottomEnd = r)
            else -> androidx.compose.ui.graphics.RectangleShape
        }
        androidx.compose.foundation.layout.Box(
            Modifier.padding(horizontal = 16.dp).padding(bottom = if (last) 16.dp else 0.dp)
                .clip(shape).background(COUITheme.colorScheme.cardBackground).testTag("tv_channel_segment"),
        ) {
            CardListGroup {
                indices.forEach { index ->
                    val ref = channels[index]
                    item { ChannelRow(ref, ref.id in favorites, ref.id in dead, epg[ref.id], now, ref.id == currentId, onFavorite) { onPlay(index) } }
                }
            }
        }
    }
}

@Composable
private fun ChannelRow(
    ref: TvChannelRef,
    favorite: Boolean,
    dead: Boolean,
    programmes: List<EpgProgramme>?,
    now: Long,
    current: Boolean,
    onFavorite: (TvChannelRef) -> Unit,
    onClick: () -> Unit,
) {
    val nowNext = remember(programmes, now) { XmltvParser.nowNext(programmes, now) }
    val summary = when {
        dead -> "暂时无法播放，点按重试"
        nowNext.now != null -> "正在播：${nowNext.now.title}" + (nowNext.next?.let { " · ${formatClock(it.startMs)} ${it.title}" } ?: "")
        nowNext.next != null -> "${formatClock(nowNext.next.startMs)} ${nowNext.next.title}"
        else -> ref.channel.group.ifEmpty { null }
    }
    BasicComponent(
        title = ref.channel.name,
        // 播放失败的频道置灰（标题用三级文字色），仍可点按重试。
        titleColor = if (dead) BasicComponentDefaults.titleColor(color = COUITheme.colorScheme.labelTertiary)
            else if (current) BasicComponentDefaults.titleColor(color = COUITheme.colorScheme.primaryText)
            else BasicComponentDefaults.titleColor(),
        summary = summary,
        summaryColor = if (dead) BasicComponentDefaults.summaryColor(color = COUITheme.colorScheme.labelTertiary) else BasicComponentDefaults.summaryColor(),
        startAction = { ChannelLogo(ref.channel.logo) },
        endActions = {
            IconButton(onClick = { onFavorite(ref) }, material = false) {
                Icon(if (favorite) COUIIcons.FavoritesFill else COUIIcons.Favorites, if (favorite) "取消收藏" else "收藏",
                    tint = if (favorite) COUITheme.colorScheme.primary else COUITheme.colorScheme.labelTertiary)
            }
        },
        selected = current,
        onClick = onClick,
        modifier = Modifier.testTag("tv_channel"),
    )
}

/** 内容模式为电视时的「发现」：按分组浏览（点开回到首页并切到该分组）与直播源概览。 */
@Composable
internal fun TvDiscoverScreen(model: HongguoViewModel) {
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val playlists by repo.playlists.collectAsStateWithLifecycle()
    val channels by repo.channels.collectAsStateWithLifecycle()
    val loaded by repo.loaded.collectAsStateWithLifecycle()
    val all = remember(playlists, channels) { repo.channelRefs() }
    val groups = remember(all) { all.groupBy { it.channel.group.ifBlank { "未分组" } } }
    CouiPageScaffold(title = "发现", modifier = Modifier.fillMaxSize().testTag("tv_discover"),
        topBarStyle = CouiTopBarStyle.Section, wide = isWideWindow()) { scope ->
        CouiLazyColumn(Modifier.fillMaxSize(), contentPadding = scope.contentPadding.mergedWith(PaddingValues(bottom = 16.dp)).plusNavClearance(),
            verticalArrangement = Arrangement.Top) {
            if (loaded && playlists.isEmpty()) {
                item { PluginEmptyState("还没有直播源", "在「源管理」里添加 M3U / M3U8 播放列表后，这里会按分组列出频道。") { model.selectTab(AppTab.SOURCE_MANAGER) } }
                return@CouiLazyColumn
            }
            item(key = "groups") {
                PreferenceCategory(title = "分组")
                Card(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        groups.forEach { (group, list) ->
                            item {
                                ArrowPreference(title = group, summary = "${list.size} 个频道", onClick = {
                                    repo.tvGroupRequest.value = if (group == "未分组") TabAll else group
                                    model.selectTab(AppTab.HOME)
                                })
                            }
                        }
                    }
                }
            }
            item(key = "playlists") {
                PreferenceCategory(title = "直播源")
                Card(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    CardListGroup {
                        playlists.forEach { p ->
                            item { ArrowPreference(title = p.name, summary = "${p.channelCount} 个频道", onClick = { model.selectTab(AppTab.SOURCE_MANAGER) }) }
                        }
                    }
                }
            }
        }
    }
}
