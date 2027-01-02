package com.hongguo.android.plugin

import com.hongguo.android.pageEngine
import com.hongguo.android.openPageEditor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.android.AppTab
import com.hongguo.android.DiemuPrefs
import com.hongguo.android.openPluginShared
import com.hongguo.android.LocalPluginSharedKey
import com.hongguo.android.pluginSharedKey
import com.hongguo.android.CinemaCarousel
import com.hongguo.android.CinemaContinueCard
import com.hongguo.android.CinemaHomePage
import com.hongguo.android.CinemaPosterCard
import com.hongguo.android.CinemaRoundAction
import com.hongguo.android.CinemaRow
import com.hongguo.android.CinemaSectionHeader
import com.hongguo.android.CinemaSlide
import com.hongguo.android.HongguoViewModel
import com.hongguo.android.cinemaClock
import com.hongguo.android.cinemaPageTone
import com.hongguo.android.rememberCinemaCarouselHeight
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.FavoritesFill
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.icon.extended.Hide
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.icon.extended.Recent
import io.github.suqi8.coui.kmp.icon.extended.Back
import io.github.suqi8.coui.kmp.icon.extended.Layers
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.icon.extended.Reset
import io.github.suqi8.coui.kmp.icon.extended.Search
import io.github.suqi8.coui.kmp.theme.COUITheme
import java.util.Calendar

/*
 * d8：动漫页面拉到红果水准。Kazumi 规则的结果只有片名和链接，封面 / 评分 / 简介按片名向 Bangumi 公开 API 补
 * （api.bgm.tv，只发片名，不发其他信息）；首页的「每日放送」也来自 Bangumi，点按后在已启用的规则里搜这个片名。
 */

/** 今天在 Bangumi 日历里的 weekday（1 = 周一 … 7 = 周日）。 */
internal fun bangumiToday(calendar: Calendar = Calendar.getInstance()): Int =
    ((calendar.get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1

/** 每日放送按「今天优先」重排。纯函数，便于单测。 */
internal fun bangumiDaysFromToday(days: List<BangumiDay>, today: Int): List<BangumiDay> =
    days.sortedBy { (it.weekday - today + 7) % 7 }

@Composable
internal fun rememberBangumi(): BangumiClient {
    val context = LocalContext.current
    return remember(context) { VodRepository.get(context).bangumi }
}

/** 规则搜索结果：横向 2:3 海报（Bangumi 补封面与评分，查不到时只显示片名）。 */
@Composable
internal fun AnimeResultPosters(items: List<AnimeSearchItem>, onOpen: (AnimeSearchItem) -> Unit) {
    val bangumi = rememberBangumi()
    val meta by bangumi.meta.collectAsStateWithLifecycle()
    LaunchedEffect(items) { items.take(20).forEach { bangumi.ensure(it.name) } }
    CinemaRow(items, key = { "${it.ruleName}|${it.src}" }) { _, item ->
        val subject = meta[item.name.trim()]
        CinemaPosterCard(
            title = item.name,
            subtitle = subject?.let { s -> listOfNotNull(s.airDate.take(4).ifBlank { null }, s.score.takeIf { it > 0 }?.let { "★ %.1f".format(it) }).joinToString(" · ") },
            cover = subject?.cover.orEmpty(),
            onClick = { onOpen(item) },
            modifier = Modifier.testTag("anime_result"),
        )
    }
}

/**
 * 动漫规则源首页。d16（用户「选中的源只显示它自己真有的内容」）：Kazumi 规则只有搜索能力，没有首页 / 分类数据，
 * 所以这里不再用 Bangumi 每日放送冒充源内容（每日放送挪到「推荐 · Bangumi」）。只显示：这条规则的继续观看、
 * 搜索入口、以及一段空状态说明。Bangumi 只给继续观看里已有的作品补封面。
 */
@Composable
internal fun AnimeCinemaHome(model: HongguoViewModel, kind: PluginPageKind) {
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val bangumi = rememberBangumi()
    val rules by repo.rules.collectAsStateWithLifecycle()
    val loaded by repo.loaded.collectAsStateWithLifecycle()
    val allHistory by repo.animeHistory.collectAsStateWithLifecycle()
    val meta by bangumi.meta.collectAsStateWithLifecycle()
    val homeState = com.hongguo.android.rememberHomeSourceState()
    val ruleName = homeState.current.takeIf { it.kind == HomeSourceKind.ANIME }?.id?.ifBlank { null }
        ?: rules.firstOrNull { it.enabled }?.rule?.name.orEmpty()
    val shownName = homeState.currentName.takeIf { homeState.current.kind == HomeSourceKind.ANIME } ?: ruleName
    val history = remember(allHistory, ruleName) { allHistory.filter { it.ruleName == ruleName } }
    // d18（用户「在自己的动漫源里也要展示封面啊」）：这条规则里搜过并点开过的作品（含在「推荐」里搜到、来自这条规则的），
    // 做成封面行「最近看过」。都是这条规则里真实存在的作品；封面先用规则自带图，没有再按片名用 Bangumi 补。
    val recents = remember(com.hongguo.android.SearchRecents.items, ruleName) {
        com.hongguo.android.SearchRecents.items.filter {
            it.source == "anime:$ruleName" || (it.source.startsWith("recommend:") && it.extra == "anime:$ruleName")
        }.distinctBy { it.title.trim() }
    }
    val ruleCovers = remember(recents) { recents.filter { it.cover.isNotBlank() }.associate { it.title.trim() to it.cover } }
    fun coverOf(title: String): String = ruleCovers[title.trim()].orEmpty().ifBlank { meta[title.trim()]?.cover.orEmpty() }
    LaunchedEffect(history, recents) { (history.map { it.title } + recents.map { it.title }).distinct().take(30).forEach { bangumi.ensure(it) } }
    val list = rememberLazyListState()
    val tone = cinemaPageTone(null)
    val openSources = { model.selectTab(AppTab.SOURCE_MANAGER) }
    val pageKey = HomeSource(HomeSourceKind.ANIME, ruleName).encode()
    val pageSlots = remember(history, recents, meta, ruleName) { listOf(
        com.hongguo.android.PageSlot("continue", "继续观看", "$shownName · 观看记录", history.take(12).map { entry ->
            com.hongguo.android.PageCard(entry.id, entry.title, subtitle = entry.episodeName, poster = coverOf(entry.title),
                progress = if (entry.durationMs > 0) entry.positionMs.toFloat() / entry.durationMs else 0f, onClick = {
                    repo.openAnimeSubject(entry.title, meta[entry.title.trim()], AnimeSearchItem(entry.ruleName, entry.title, entry.src), entry.road)
                    model.openPluginShared(AppTab.ANIME_DETAIL, coverOf(entry.title).ifBlank { null })
                })
        }, kind = "动画") { p ->
            if (history.isNotEmpty()) item(key = p) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CinemaSectionHeader("继续观看", count = history.size)
                CinemaRow(history.take(12), key = { it.id }) { _, entry ->
                    CinemaContinueCard(
                        title = entry.title,
                        subtitle = entry.episodeName,
                        cover = coverOf(entry.title),
                        progress = if (entry.durationMs > 0) entry.positionMs.toFloat() / entry.durationMs else null,
                        badge = if (entry.durationMs > 0) cinemaClock((entry.durationMs - entry.positionMs).coerceAtLeast(0)) else null,
                        onClick = {
                            repo.openAnimeSubject(entry.title, meta[entry.title.trim()],
                                AnimeSearchItem(entry.ruleName, entry.title, entry.src), entry.road)
                            model.openPluginShared(AppTab.ANIME_DETAIL, coverOf(entry.title).ifBlank { null })
                        },
                        modifier = Modifier.testTag("anime_continue"),
                    )
                }
            }
        }
        },
        com.hongguo.android.PageSlot("recent", "最近看过", "$shownName · 最近看过", recents.map { recent ->
            val subject = meta[recent.title.trim()]
            com.hongguo.android.PageCard(recent.key, recent.title, subject?.airDate?.take(4).orEmpty(), subject?.score ?: 0.0, poster = coverOf(recent.title),
                summary = subject?.summary.orEmpty(), onClick = {
                    com.hongguo.android.SearchRecents.record(recent)
                    repo.openAnimeSubject(recent.title, subject, AnimeSearchItem(ruleName, recent.title, recent.id))
                    model.openPluginShared(AppTab.ANIME_DETAIL, coverOf(recent.title).ifBlank { null })
                })
        }, kind = "动画") { p ->
            if (recents.isNotEmpty()) item(key = p) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CinemaSectionHeader("最近看过", count = recents.size)
                CinemaRow(recents, key = { it.key }) { _, recent ->
                    val subject = meta[recent.title.trim()]
                    CinemaPosterCard(
                        title = recent.title,
                        subtitle = subject?.let { s -> listOfNotNull(s.airDate.take(4).ifBlank { null }, s.score.takeIf { it > 0 }?.let { "★ %.1f".format(it) }).joinToString(" · ") },
                        cover = coverOf(recent.title),
                        onClick = {
                            com.hongguo.android.SearchRecents.record(recent)
                            repo.openAnimeSubject(recent.title, subject, AnimeSearchItem(ruleName, recent.title, recent.id))
                            model.openPluginShared(AppTab.ANIME_DETAIL, coverOf(recent.title).ifBlank { null })
                        },
                        modifier = Modifier.testTag("anime_recent"),
                    )
                }
            }
        }
        },
    ) }
    com.hongguo.android.RegisterPage(pageKey, shownName, pageSlots)
    val pageConfig = com.hongguo.android.pageConfigOf(pageKey, pageSlots)
    androidx.compose.runtime.CompositionLocalProvider(LocalPluginSharedKey provides pluginSharedKey(AppTab.ANIME_DETAIL)) { CinemaHomePage(
        list = list,
        tone = tone,
        title = "动漫",
        pill = null,
        fadeDistance = 0.dp,
        onPill = openSources,
        overImage = false,
        modifier = Modifier.testTag("anime_screen"),
        actions = { tint ->
            IconButton(onClick = { model.openPlayHistory() }, modifier = Modifier.testTag("anime_history")) {
                Icon(COUIIcons.Recent, "观看历史", tint = tint)
            }
        },
    ) {
        item(key = "spacer") { Spacer(Modifier.statusBarsPadding().height(56.dp)) }
        if (loaded && rules.isEmpty()) {
            item(key = "empty") {
                PluginEmptyState("还没有动漫规则", "在「源管理」里导入 Kazumi 兼容规则（粘贴 JSON、规则地址或规则仓库地址）后，就能在规则里搜索和观看。",
                    onOpenSources = openSources)
            }
            return@CinemaHomePage
        }
        // 搜索入口（规则唯一的能力）：同搜索页的 COUI 搜索框外观，点开进全局搜索（范围 = 这条规则）。
        item(key = "search_entry") {
            com.hongguo.android.ui.DiemuCard(
                onClick = { model.selectTab(AppTab.SEARCH) },
                padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                modifier = Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin).fillMaxWidth().testTag("anime_rule_search"),
            ) {
                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(COUIIcons.Search, null, tint = COUITheme.colorScheme.labelSecondary, modifier = Modifier.size(20.dp))
                    Text("在「$shownName」中搜索", Modifier.padding(start = 10.dp), style = COUITheme.textStyles.bodyL,
                        color = COUITheme.colorScheme.labelSecondary, maxLines = 1)
                }
            }
        }
        // d21：继续观看 / 最近看过交给页面编辑引擎（这条规则里真实看过的作品；默认 = 原样式）。
        pageEngine(pageConfig, pageSlots) { openPageEditor(model, pageKey) }
        val hasWorks = history.isNotEmpty() || recents.isNotEmpty()
        item(key = "rule_note") {
            Box(Modifier.fillMaxWidth().padding(top = if (!hasWorks) 40.dp else 8.dp), contentAlignment = Alignment.Center) {
                PluginEmptyState(
                    if (!hasWorks) "「$shownName」只支持搜索" else "想看别的？搜一下",
                    "Kazumi 规则只提供搜索，没有首页和分类内容。搜索片名即可在这条规则里找到播放源；想找新番可以切到页面管理里的「推荐」。",
                    onOpenSources = { model.selectTab(AppTab.SEARCH) })
            }
        }
        if (hasWorks) item(key = "credit") { Spacer(Modifier.height(1.dp)) }
    } }
}

/**
 * 动漫详情（d9，照 CapyPlayer 0:09–0:27）：先用 Bangumi 的海报 / 标题 / 评分 / 简介把详情展示出来，下面「播放源」区
 * 每条已启用规则一张卡，后台并发按片名搜索，找到一张淡入一张（规则名 + 匹配到的标题 + 集数 / 线路数），
 * 没找到的显示「未找到」；选中一张后再下面是它的线路与选集。点播放直接进横屏播放器。
 */
@Composable
internal fun AnimeDetailScreen(model: HongguoViewModel) {
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val bangumi = rememberBangumi()
    val ui by repo.animeSubject.collectAsStateWithLifecycle()
    val history by repo.animeHistory.collectAsStateWithLifecycle()
    val rules by repo.rules.collectAsStateWithLifecycle()
    val meta by bangumi.meta.collectAsStateWithLifecycle()
    if (ui.title.isEmpty()) { Box(Modifier) { PromptText("没有选中的动漫") }; return }
    LaunchedEffect(ui.title) { if (ui.subject == null) bangumi.ensure(ui.title) }
    val subject = ui.subject ?: meta[ui.title]
    val current = ui.current
    val item = current?.item
    val roads = current?.roads.orEmpty()
    val road = ui.road.coerceIn(0, (roads.size - 1).coerceAtLeast(0))
    val episodes = roads.getOrNull(road)?.episodes.orEmpty()
    val watched = item?.let { i -> history.firstOrNull { it.id == animeHistoryId(i.ruleName, i.src) } }
    val resume = watched?.takeIf { it.road == road && it.episode in episodes.indices }
    val progress = resume?.takeIf { it.durationMs > 0 }?.let { (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) }
    val workName = subject?.title?.takeIf { it.isNotBlank() } ?: ui.title
    val artwork = EpisodeArtwork(workName, subject?.airDate?.take(4).orEmpty())
    fun play(ep: Int, fromStart: Boolean = false) {
        if (item == null || ep !in episodes.indices) return
        repo.playAnime(item, roads, road, ep, fromStart = fromStart, artwork = artwork)
        model.selectTab(AppTab.ANIME_PLAYER)
    }
    val searching = ui.searching
    val noneFound = !searching && ui.sources.none { it.ready }
    val favKey = item?.let { "anime:${it.ruleName}:${it.src}" } ?: "anime:${ui.title}"
    var favorite by remember(favKey) { mutableStateOf(PluginDetailPrefs.isFavorite(context, favKey)) }
    var markedWatched by remember(favKey) { mutableStateOf(PluginDetailPrefs.isWatched(context, favKey)) }
    var allUnwatched by remember(favKey) { mutableStateOf(false) }
    PluginCinemaDetail(
        title = workName,
        image = subject?.cover.orEmpty().ifBlank { item?.cover.orEmpty() },
        meta = listOfNotNull(subject?.airDate?.take(4)?.ifBlank { null }, subject?.score?.takeIf { it > 0 }?.let { "Bangumi ★ %.1f".format(it) },
            current?.takeIf { it.ready }?.let { "全 ${it.episodeCount} 集" }),
        secondary = item?.let { "播放源：${it.ruleName}" },
        statusTag = DetailCapy.followTag(bangumiPlatform = subject?.platform.orEmpty(), bangumiWeekday = subject?.airWeekday ?: 0),
        playLabel = when {
            current?.ready == true && resume != null -> DetailCapy.playLabel(episodes.size, resume.episode, resume.positionMs, false, null, EpisodeCovers.seasonOf(workName))
            current?.ready == true && episodes.isNotEmpty() -> DetailCapy.playLabel(episodes.size, null, 0L, false, null, EpisodeCovers.seasonOf(workName))
            current?.loading == true || (current == null && searching) -> "正在查找播放源…"
            ui.sources.isEmpty() -> "管理动漫规则"
            noneFound -> "没有找到播放源 · 换个关键词"
            else -> "选择一个播放源"
        },
        // d11：没找到时主按钮可点 = 换个关键词搜索（录屏 00:00–00:05 主按钮像能点却没反应）。
        playEnabled = episodes.isNotEmpty() || noneFound,
        playLoading = episodes.isEmpty() && (current?.loading == true || (current == null && searching)),
        onPlay = {
            if (ui.sources.isEmpty()) model.selectTab(AppTab.SOURCE_MANAGER)
            else if (episodes.isEmpty() && noneFound) { repo.pendingAnimeQuery = ui.title; model.selectTab(AppTab.ANIME_SEARCH) }
            else play((resume?.episode ?: 0).coerceIn(0, (episodes.size - 1).coerceAtLeast(0)))
        },
        onBack = { model.closePluginPage(AppTab.ANIME_DETAIL) },
        summary = subject?.summary?.ifBlank { null },
        roads = roads.map { it.name },
        selectedRoad = road,
        onRoad = repo::selectAnimeSubjectRoad,
        episodes = episodes.map { it.name },
        sourceCovers = episodes.map { it.cover },
        currentEpisode = resume?.episode,
        onEpisode = { play(it) },
        episodeWatched = { i -> markedWatched || DetailCapy.episodeState(i, resume?.episode, if (i == resume?.episode) progress else null, resume?.episode, markedAllWatched = markedWatched, markedAllUnwatched = allUnwatched).watched },
        episodeProgress = { i -> if (i == resume?.episode) progress else null },
        onPlayFromStart = { play(0, fromStart = true) },
        onSetAllWatched = { all ->
            if (all) { allUnwatched = false; markedWatched = PluginDetailPrefs.markWatched(context, favKey, true) }
            else { markedWatched = false; allUnwatched = true; PluginDetailPrefs.markWatched(context, favKey, false) }
        },
        onAddChase = if (item == null || episodes.isEmpty()) null else ({
            if (!PluginDetailPrefs.isFavorite(context, favKey)) favorite = PluginDetailPrefs.toggleFavorite(context, PluginFavorite(favKey, "anime", workName, subject?.cover.orEmpty(),
                ruleName = item?.ruleName.orEmpty(), src = item?.src.orEmpty()))
        }),
        chaseAdded = favorite,
        schedule = DetailSchedule.bangumi(subject?.id, subject?.airDate, subject?.airWeekday ?: 0),
        modifier = Modifier.testTag("anime_detail"),
        artwork = artwork,
        onRefresh = if (rules.none { it.enabled } || searching) null else ({ repo.openAnimeSubject(workName, subject, item, road) }),
        actions = {
            CinemaRoundAction(if (favorite) COUIIcons.FavoritesFill else COUIIcons.Favorites, if (favorite) "已收藏" else "收藏",
                active = favorite,
                onClick = {
                    favorite = PluginDetailPrefs.toggleFavorite(context, PluginFavorite(favKey, "anime", workName, subject?.cover.orEmpty(),
                        ruleName = item?.ruleName.orEmpty(), src = item?.src.orEmpty()))
                },
                modifier = Modifier.testTag("detail_favorite"))
            CinemaRoundAction(COUIIcons.Ok, if (markedWatched) "已观看" else "标为已看", active = markedWatched,
                onClick = { markedWatched = PluginDetailPrefs.toggleWatched(context, favKey); allUnwatched = !markedWatched },
                modifier = Modifier.testTag("detail_watched"))
        },
        beforeEpisodes = {
            item(key = "sources") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CinemaSectionHeader("播放源", count = ui.sources.count { it.ready }.takeIf { !searching })
                    when {
                        ui.sources.isEmpty() -> PluginEmptyState(
                            if (rules.isEmpty()) "还没有动漫规则" else "规则都已停用",
                            "在「源管理」里导入或启用 Kazumi 兼容规则后，这里会列出各规则搜到的播放源。",
                            onOpenSources = { model.selectTab(AppTab.SOURCE_MANAGER) })
                        // d11：只有一个播放源时整宽显示（原来 176dp 小卡只占半行）。
                        ui.sources.size == 1 -> ui.sources.first().let { source ->
                            Box(Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin)) {
                                AnimeSourceCard(source, selected = source.ruleName == ui.selected, fill = true,
                                    onClick = { if (source.ready) repo.selectAnimeSource(source.ruleName) else if (!source.loading) repo.retryAnimeSource(source.ruleName) })
                            }
                        }
                        else -> CinemaRow(ui.sources, key = { "src_${it.ruleName}" }) { _, source ->
                            AnimeSourceCard(source, selected = source.ruleName == ui.selected,
                                onClick = { if (source.ready) repo.selectAnimeSource(source.ruleName) else if (!source.loading) repo.retryAnimeSource(source.ruleName) })
                        }
                    }
                    if (noneFound && ui.sources.isNotEmpty()) SmallAction("换个关键词搜索") {
                        repo.pendingAnimeQuery = ui.title
                        model.selectTab(AppTab.ANIME_SEARCH)
                    }
                }
            }
        },
    )
}

/** 一条规则的播放源卡：规则名、匹配到的标题、集数 / 线路数；搜索中、未找到、失败（点按重试）各有状态，结果到达时淡入。 */
@Composable
internal fun AnimeSourceCard(source: AnimeSourceState, selected: Boolean, fill: Boolean = false, onClick: (() -> Unit)?) {
    val colors = COUITheme.colorScheme
    // d10 材质表：播放源卡 = 内容卡（原灰色实底小圆角、选中换淡蓝底），选中 = 统一主题色描边。
    com.hongguo.android.ui.DiemuCard(
        onClick = onClick.takeUnless { source.loading || (selected && source.ready) },
        selected = selected,
        padding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        modifier = (if (fill) Modifier.fillMaxWidth() else Modifier.width(176.dp)).height(92.dp).testTag("anime_source_${source.ruleName}"),
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = com.hongguo.android.ui.DiemuMaterial.CardPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(when {
                    source.ready -> colors.primary
                    source.loading -> colors.labelTertiary
                    else -> colors.labelQuaternary
                }))
                Text(source.ruleName, color = if (selected) colors.primaryText else colors.labelPrimary,
                    style = COUITheme.textStyles.bodyM.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            val phase = when {
                source.ready -> 2
                source.loading -> 0
                else -> 1
            }
            androidx.compose.animation.Crossfade(phase, animationSpec = com.hongguo.android.ui.AppMotion.fadeSpec(), label = "sourcePhase") { p ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    when (p) {
                        0 -> Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            io.github.suqi8.coui.kmp.basic.CircularProgressIndicator(size = 12.dp, strokeWidth = 1.5.dp)
                            Text(if (source.item != null) "读取选集…" else "搜索中…", color = colors.labelSecondary, style = COUITheme.textStyles.bodyXS)
                        }
                        2 -> {
                            Text(source.item?.name.orEmpty(), color = colors.labelSecondary, style = COUITheme.textStyles.bodyXS, maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text("${source.episodeCount} 集 · ${source.roads.size} 条线路", color = colors.labelSecondary, style = COUITheme.textStyles.bodyXS)
                        }
                        else -> Text(when {
                            source.captcha -> "需要验证 · 点按重试"
                            source.error != null -> if (source.item != null) "加载失败 · 点按重试" else "失败 · 点按重试"
                            else -> "未找到"
                        }, color = colors.labelTertiary, style = COUITheme.textStyles.bodyXS, maxLines = 2)
                    }
                }
            }
        }
    }
}
