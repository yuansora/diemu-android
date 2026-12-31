package com.hongguo.android.plugin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.android.AppTab
import com.hongguo.android.CinemaCarousel
import com.hongguo.android.CinemaHomePage
import com.hongguo.android.CinemaPosterCard
import com.hongguo.android.CinemaRow
import com.hongguo.android.CinemaSectionHeader
import com.hongguo.android.CinemaSlide
import com.hongguo.android.HongguoViewModel
import com.hongguo.android.LocalPluginSharedKey
import com.hongguo.android.PluginResultCard
import com.hongguo.android.cinemaPageTone
import com.hongguo.android.openPluginShared
import com.hongguo.android.pluginSharedKey
import com.hongguo.android.rememberCinemaCarouselHeight
import com.hongguo.android.ui.coui.CouiLazyColumn
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.CouiTopBarStyle
import com.hongguo.android.ui.coui.mergedWith
import com.hongguo.android.plusNavClearance
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Recent
import io.github.suqi8.coui.kmp.icon.extended.Search
import io.github.suqi8.coui.kmp.theme.COUITheme

/*
 * d16「推荐」分组（Bangumi / 豆瓣 / TVmaze）。推荐源只做推荐：可以浏览、可以搜索，但它本身不能播放——
 * 详情的主按钮是「在我的源里查找」，在用户自己加的规则和影视接口里搜同名作品让用户选。
 * 推荐源出错 / 被限流时整页只给一句说明，不重试轰炸（被限流的推荐源在页面管理里本次启动内隐藏）。
 */

private fun RecItem.metaLine(): String = listOfNotNull(
    year.ifBlank { null },
    score.takeIf { it > 0 }?.let { "★ %.1f".format(it) },
).joinToString(" · ")

/** 推荐源首页：第一行做轮播，其余按行展示；底部是数据来源署名。 */
@Composable
internal fun RecommendHome(model: HongguoViewModel, providerId: String) {
    val context = LocalContext.current
    val vod = remember(context) { VodRepository.get(context) }
    val rec = vod.recommend
    val provider = remember(providerId) { recommendProvider(providerId) }
    val homes by rec.home.collectAsStateWithLifecycle()
    val blocked by rec.blocked.collectAsStateWithLifecycle()
    // d18：「推荐」= 三家数据混排；各家并发读取，某家失败 / 限流静默不出它的行。
    val sources = remember(providerId, blocked) { recommendSourcesOf(providerId, blocked) }
    LaunchedEffect(sources) { sources.forEach { rec.loadHome(it.id) } }
    // 各家都回来（或最多等 10 秒）再一次铺出轮播和各行，避免后到的一家把页面往下顶。
    var waitedOut by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(10_000); waitedOut = true }
    val merged = remember(homes, sources) { mergeRecHomes(homes, sources) }
    val ready = !merged.loading || waitedOut
    val ui = if (ready) merged.copy(loading = merged.loading && merged.rows.isEmpty()) else RecHomeUi(loading = true)
    val credit = remember(homes, sources) { mergedRecCredit(homes, sources) }
    // 轮播只在各家到齐后定一次（本次冷启动内随机顺序），之后不再跟着数据跳。
    val first = remember(ready) { if (ready) mergedRecSlides(homes, sources) else emptyList() }
    val slideItems = remember(first, providerId) {
        com.hongguo.android.sessionShuffled(first.filter { it.cover.isNotBlank() }.take(12), "rec_$providerId").take(8)
    }
    val slides = remember(slideItems) { slideItems.map { CinemaSlide(it.id, it.title, it.metaLine(), it.cover) } }
    val list = rememberLazyListState()
    val pager = rememberPagerState { slides.size }
    val tone = cinemaPageTone(slides.getOrNull(pager.currentPage)?.image)
    com.hongguo.android.CarouselTintSeed(slides, pager)
    val height = rememberCinemaCarouselHeight()
    val open: (RecItem) -> Unit = { rec.selected = it; model.openPluginShared(AppTab.REC_DETAIL, it.cover) }
    androidx.compose.runtime.CompositionLocalProvider(LocalPluginSharedKey provides pluginSharedKey(AppTab.REC_DETAIL)) { CinemaHomePage(
        list = list,
        tone = tone,
        title = provider?.name ?: "推荐",
        pill = null,
        fadeDistance = height,
        overImage = slides.isNotEmpty(),
        modifier = Modifier.testTag("rec_home"),
        actions = { tint ->
            IconButton(onClick = { model.openPlayHistory() }, modifier = Modifier.testTag("rec_history")) {
                Icon(COUIIcons.Recent, "观看历史", tint = tint)
            }
        },
    ) {
        if (slides.isEmpty()) item(key = "spacer") { Spacer(Modifier.statusBarsPadding().height(56.dp)) }
        else item(key = "carousel") {
            CinemaCarousel(slides, pager, list, height, tone, onClick = { i -> slideItems.getOrNull(i)?.let(open) },
                slideModifier = { com.hongguo.android.sharedContainerSourceModifier(pluginSharedKey(AppTab.REC_DETAIL)) })
        }
        when {
            ui.loading && ui.rows.isEmpty() -> item(key = "loading") { RecLoading("正在读取推荐…") }
            ui.error != null && ui.rows.isEmpty() -> item(key = "error") {
                Box(Modifier.fillParentMaxHeight(0.6f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    PromptText("推荐暂时不可用，稍后再来看看。")
                }
            }
        }
        ui.rows.forEachIndexed { index, row ->
            if (row.items.isEmpty()) return@forEachIndexed
            item(key = "row_${row.key}") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("rec_row")) {
                    CinemaSectionHeader(row.title, count = row.items.size, onMore = if (index == 0) null else ({ model.selectTab(AppTab.CATEGORY) }))
                    CinemaRow(row.items, key = { "${row.key}_${it.id}" }) { _, item ->
                        CinemaPosterCard(item.title, item.metaLine().ifBlank { item.subtitle }, item.cover, onClick = { open(item) },
                            modifier = Modifier.testTag("rec_item"))
                    }
                }
            }
        }
        if (credit.isNotBlank() && ui.rows.isNotEmpty()) item(key = "credit") {
            Text(credit, Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin), style = COUITheme.textStyles.bodyXS,
                color = COUITheme.colorScheme.labelTertiary)
        }
    } }
}

@Composable
private fun RecLoading(text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
        Text(text, style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
    }
}

/** 推荐源的「发现」：provider 的每一行展开成三列海报网格。 */
@Composable
internal fun RecommendDiscover(model: HongguoViewModel, providerId: String) {
    val context = LocalContext.current
    val rec = remember(context) { VodRepository.get(context).recommend }
    val homes by rec.home.collectAsStateWithLifecycle()
    val blocked by rec.blocked.collectAsStateWithLifecycle()
    val sources = remember(providerId, blocked) { recommendSourcesOf(providerId, blocked) }
    LaunchedEffect(sources) { sources.forEach { rec.loadHome(it.id) } }
    val ui = remember(homes, sources) { mergeRecHomes(homes, sources) }
    val credit = remember(homes, sources) { mergedRecCredit(homes, sources) }
    androidx.compose.runtime.CompositionLocalProvider(LocalPluginSharedKey provides pluginSharedKey(AppTab.REC_DETAIL)) {
        CouiPageScaffold(title = "发现", modifier = Modifier.fillMaxSize().testTag("rec_discover"), topBarStyle = CouiTopBarStyle.Section) { scope ->
            CouiLazyColumn(Modifier.fillMaxSize(), contentPadding = scope.contentPadding.mergedWith(PaddingValues(start = com.hongguo.android.ui.DiemuMaterial.PageMargin,
                end = com.hongguo.android.ui.DiemuMaterial.PageMargin, bottom = 16.dp)).plusNavClearance(),
                verticalArrangement = Arrangement.spacedBy(com.hongguo.android.ui.DiemuMaterial.ItemGap)) {
                if (ui.loading && ui.rows.isEmpty()) item(key = "loading") { RecLoading("正在读取…") }
                else if (ui.rows.isEmpty()) item(key = "empty") { PromptText("推荐暂时不可用，稍后再来看看。") }
                ui.rows.forEach { row ->
                    if (row.items.isEmpty()) return@forEach
                    item(key = "h_${row.key}") {
                        Text(row.title, Modifier.padding(top = 8.dp), style = COUITheme.textStyles.headlineS, fontWeight = FontWeight.Bold,
                            color = COUITheme.colorScheme.labelPrimary)
                    }
                    row.items.chunked(3).forEachIndexed { i, chunk ->
                        item(key = "g_${row.key}_$i") {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                chunk.forEach { item ->
                                    Box(Modifier.weight(1f)) {
                                        CinemaPosterCard(item.title, item.metaLine().ifBlank { item.subtitle }, item.cover,
                                            onClick = { rec.selected = item; model.openPluginShared(AppTab.REC_DETAIL, item.cover) },
                                            width = androidx.compose.ui.unit.Dp.Unspecified, modifier = Modifier.fillMaxWidth().testTag("rec_grid_item"))
                                    }
                                }
                                repeat(3 - chunk.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                if (credit.isNotBlank() && ui.rows.isNotEmpty()) item(key = "credit") {
                    Text(credit, style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelTertiary)
                }
            }
        }
    }
}

/** d18：「推荐」搜索结果里的一条原始命中（资源里的可播条目，或只有推荐数据的条目）。 */
internal data class RecSearchHit(
    val title: String,
    val year: String,
    val sourceId: String,
    val itemId: String,
    val anime: AnimeSearchItem? = null,
    val vod: VodItem? = null,
    val rec: RecItem? = null,
) {
    val playable: Boolean get() = anime != null || vod != null
}

/**
 * 合并：资源命中在前、推荐命中在后，一起按归一化片名 + 年份分组（复用 d16 [TitleDedup]）；
 * 组里只要有一条来自用户资源就是「可播放」组，排在前面；只有推荐数据的组排在后面。纯函数，单测见 RecommendMergeTest。
 */
internal fun groupRecSearch(resource: List<RecSearchHit>, recommend: List<RecSearchHit>): List<List<RecSearchHit>> {
    val groups = TitleDedup.group(resource + recommend, { it.title }, { it.year }, { it.sourceId }, { it.itemId })
    return groups.filter { g -> g.any { it.playable } } + groups.filter { g -> g.none { it.playable } }
}

private const val UnifiedSearchTimeoutMs = 12_000L

/**
 * d18（用户「推荐要只有一个 然后里面啥都可以搜到」）：在「推荐」里搜索 = Bangumi / 豆瓣 / TVmaze 三家推荐数据
 * + 用户自己加的全部资源（动漫规则、影视接口、聚合里的各接口、jar 爬虫）一起并发搜，到一家合并一家，
 * 同一部作品只出一张卡（片名 + 年份归一化去重）。12 秒还没回来的源静默跳过，出错的源也静默跳过。
 * 来自用户资源的卡直接进详情播放；只有推荐数据的卡标明「推荐」，点开是推荐详情（主按钮「在我的源里查找」）。
 * 选中具体资源时的搜索不经过这里（仍只搜该资源）。
 */
@Composable
internal fun UnifiedRecommendSearch(query: String, model: HongguoViewModel, sourceKey: String) {
    val context = LocalContext.current
    val vod = remember(context) { VodRepository.get(context) }
    val plugins = remember(context) { PluginRepository.get(context) }
    val rec = vod.recommend
    val recAll by rec.search.collectAsStateWithLifecycle()
    val blocked by rec.blocked.collectAsStateWithLifecycle()
    val animeSearch by plugins.animeSearch.collectAsStateWithLifecycle()
    val vodSearch by vod.search.collectAsStateWithLifecycle()
    val rules by plugins.rules.collectAsStateWithLifecycle()
    val sites by vod.sites.collectAsStateWithLifecycle()
    val bangumi = rememberBangumi()
    val meta by bangumi.meta.collectAsStateWithLifecycle()
    val keyword = query.trim()
    val recSources = remember(blocked) { RecommendProviders.filter { it.id !in blocked } }
    val hasRules = rules.any { it.enabled }
    val hasSites = sites.any { it.enabled && !it.isAggregate && it.searchable }
    var timedOut by remember(keyword) { mutableStateOf(false) }
    LaunchedEffect(keyword) {
        if (keyword.isBlank()) return@LaunchedEffect
        recSources.forEach { rec.search(it.id, keyword) }
        if (hasRules) plugins.searchAnime(keyword)
        if (hasSites) vod.searchVod(keyword)
        kotlinx.coroutines.delay(UnifiedSearchTimeoutMs)
        timedOut = true
    }
    val animeRows = if (animeSearch.query == keyword) animeSearch.results else emptyMap()
    val vodRows = if (vodSearch.query == keyword) vodSearch.results else emptyMap()
    val recRows = recSources.associateWith { p -> recAll[p.id]?.takeIf { it.query == keyword } }
    LaunchedEffect(animeRows) { animeRows.values.flatMap { it.items }.take(30).forEach { bangumi.ensure(it.name) } }
    val pending = !timedOut && (
        recRows.values.any { it == null || it.loading } ||
            (hasRules && (animeSearch.query != keyword || animeRows.values.any { it.loading })) ||
            (hasSites && (vodSearch.query != keyword || vodRows.values.any { it.loading })))
    val siteNames = remember(sites) { sites.associate { it.id to it.name } }
    val resourceHits = buildList {
        vodRows.forEach { (_, row) -> if (row.error == null) row.items.forEach { v ->
            add(RecSearchHit(v.name, v.year, "vod:${v.siteId}", v.id, vod = v)) } }
        animeRows.forEach { (_, row) -> if (row.error == null && !row.captcha) row.items.forEach { a ->
            add(RecSearchHit(a.name, meta[a.name.trim()]?.airDate.orEmpty(), "rule:${a.ruleName}", a.src, anime = a)) } }
    }
    val recHits = recRows.values.filterNotNull().filter { it.error == null }.flatMap { ui ->
        ui.items.map { r -> RecSearchHit(r.title, r.year, "rec:${r.providerId}", r.id, rec = r) }
    }
    val groups = remember(resourceHits, recHits) { groupRecSearch(resourceHits, recHits) }
    Column(Modifier.fillMaxWidth().testTag("rec_search_section"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (pending && groups.isEmpty()) { RecLoading("正在推荐和你的全部资源里搜索…"); return@Column }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("“$keyword”的结果", Modifier.weight(1f), fontWeight = FontWeight.Bold, style = COUITheme.textStyles.headlineS,
                color = COUITheme.colorScheme.labelPrimary, maxLines = 2)
            Text("${groups.size} 部", color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyM)
        }
        if (pending) RecLoading("还有源在搜索，结果会陆续加进来…")
        if (!pending && groups.isEmpty()) {
            PromptText(if (hasRules || hasSites) "推荐和你的资源里都没有找到“$keyword”，试试缩短关键词。"
                else "推荐里没有找到“$keyword”。在源管理里添加你自己的源后，这里也会一起搜索它们。")
        }
        groups.forEachIndexed { index, group ->
            val main = group.firstOrNull { it.playable } ?: group.first()
            val recItem = group.firstNotNullOfOrNull { it.rec }
            val subject = main.anime?.let { meta[it.name.trim()] }
            val cover = main.vod?.pic.orEmpty().ifBlank { main.anime?.cover.orEmpty() }.ifBlank { subject?.cover.orEmpty() }
                .ifBlank { group.firstNotNullOfOrNull { h -> h.vod?.pic?.takeIf { it.isNotBlank() } }.orEmpty() }
                .ifBlank { recItem?.cover.orEmpty() }
            val coverLoading = cover.isBlank() && main.anime != null && !meta.containsKey(main.anime.name.trim())
            val score = recItem?.score?.takeIf { it > 0 } ?: subject?.score?.takeIf { it > 0 }
            val year = TitleDedup.yearOf(main.year).ifBlank { group.firstNotNullOfOrNull { TitleDedup.yearOf(it.year).ifBlank { null } }.orEmpty() }
            val playableHits = group.filter { it.playable }.distinctBy { it.sourceId }
            val whereLine = if (main.playable) {
                val names = playableHits.map { h -> h.vod?.let { siteNames[it.siteId] ?: "影视" } ?: "动漫 · ${h.anime!!.ruleName}" }
                "可播放 · " + names.take(2).joinToString("、") + if (names.size > 2) " 等 ${names.size} 个源" else ""
            } else {
                val names = group.mapNotNull { it.rec?.providerId }.distinct().mapNotNull { recommendProvider(it)?.name }
                "推荐 · ${names.joinToString("、")} · 点开在你的源里查找"
            }
            com.hongguo.android.PluginResultCard(
                title = main.title,
                cover = cover,
                coverLoading = coverLoading,
                lines = listOfNotNull(listOfNotNull(year.ifBlank { null }, score?.let { "★ %.1f".format(it) }).joinToString(" · ").ifBlank { null },
                    main.vod?.let { listOf(it.typeName, it.remarks).filter(String::isNotBlank).joinToString(" · ") }?.ifBlank { null }, whereLine),
                summary = recItem?.summary?.ifBlank { null } ?: main.vod?.content?.ifBlank { null } ?: subject?.summary,
                tag = "rec_unified_$index",
                onClick = {
                    val v = main.vod; val a = main.anime
                    when {
                        v != null -> {
                            com.hongguo.android.SearchRecents.record(com.hongguo.android.SearchRecent(sourceKey, v.name, cover, v.id, "vod:${v.siteId}"))
                            val vods = group.mapNotNull { it.vod }
                            vod.openVod(v, sources = vods.takeIf { it.size > 1 })
                            model.openPluginShared(AppTab.VOD_DETAIL, cover.ifBlank { null })
                        }
                        a != null -> {
                            com.hongguo.android.SearchRecents.record(com.hongguo.android.SearchRecent(sourceKey, a.name, cover, a.src, "anime:${a.ruleName}"))
                            plugins.openAnimeSubject(a.name, subject, a)
                            model.openPluginShared(AppTab.ANIME_DETAIL, cover.ifBlank { null })
                        }
                        recItem != null -> {
                            com.hongguo.android.SearchRecents.record(com.hongguo.android.SearchRecent(sourceKey, recItem.title, recItem.cover, recItem.id, recItem.providerId,
                                summary = recItem.summary))
                            rec.selected = recItem
                            model.openPluginShared(AppTab.REC_DETAIL, recItem.cover.ifBlank { null })
                        }
                    }
                },
            )
        }
        if (groups.any { g -> g.any { it.rec != null } }) {
            Text(recSources.joinToString("；") { it.credit }, style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelTertiary)
        }
    }
}

/**
 * 推荐详情。d18（用户录屏 16:26「点开海报后还要点击查找 然后再跳转再查找源」）：一步到位——
 * 一打开就在用户全部资源（已启用的动漫规则 + 影视接口）里后台找同一部作品，结果原地出在这一页：
 * 找到了主按钮直接是「播放 第01集」，下面「播放源」列出所有找到的源（可切换），线路与选集也在这页，点了直接进播放器；
 * 不再跳第二个详情页、不再二次查找。查找中主按钮是进行中状态、播放源位是骨架；都没找到主按钮置灰「我的源里没有」+「换关键词」。
 * 按钮文字由 [com.hongguo.android.CinemaPlayPill] 淡入淡出切换，源卡片状态在卡内 Crossfade，不跳布局。
 */
@Composable
internal fun RecommendDetailScreen(model: HongguoViewModel) {
    val context = LocalContext.current
    val vod = remember(context) { VodRepository.get(context) }
    val plugins = remember(context) { PluginRepository.get(context) }
    val item = remember { vod.recommend.selected }
    if (item == null) { Box(Modifier.fillMaxSize()) { PromptText("没有打开的作品") }; return }
    val provider = remember(item.providerId) { recommendProvider(item.providerId) }
    val rules by plugins.rules.collectAsStateWithLifecycle()
    val sites by vod.sites.collectAsStateWithLifecycle()
    val animeUi by plugins.animeSubject.collectAsStateWithLifecycle()
    val vodUi by vod.lookup.collectAsStateWithLifecycle()
    val animeHistory by plugins.animeHistory.collectAsStateWithLifecycle()
    val keyword = item.title.trim()
    val hasSources = rules.any { it.enabled } || sites.any { it.enabled && !it.isAggregate && it.searchable }
    // 一打开就查（同一部作品回到这页不重查）。
    LaunchedEffect(item) {
        if (!hasSources) return@LaunchedEffect
        if (plugins.animeSubject.value.title != keyword) plugins.openAnimeSubject(keyword, null, null, 0)
        if (vod.lookup.value.query != keyword) vod.lookupVod(keyword, item.year)
    }
    var timedOut by remember(item) { mutableStateOf(false) }
    LaunchedEffect(item) { kotlinx.coroutines.delay(20_000); timedOut = true }
    val animeSources = if (animeUi.title == keyword) animeUi.sources else emptyList()
    val vodSources = if (vodUi.query == keyword) vodUi.sources else emptyList()
    // 找到了的源（动漫规则在前，影视接口在后）；没找到 / 失败的静默不列。
    val found: List<Pair<String, AnimeSourceState>> = animeSources.filter { it.item != null }.map { "a:${it.ruleName}" to it } +
        vodSources.filter { it.item != null }.map { s ->
            "v:${s.siteId}" to AnimeSourceState(s.siteName, loading = s.loading,
                item = AnimeSearchItem(s.siteId, s.item!!.name, s.item.id, s.item.pic), roads = s.item.roads)
        }
    val searching = hasSources && !timedOut && (animeSources.any { it.loading } || vodSources.any { it.loading } ||
        (rules.any { it.enabled } && animeUi.title != keyword) || (sites.any { it.enabled && !it.isAggregate && it.searchable } && vodUi.query != keyword))
    // 自动选中第一个读好选集的源，之后不跟着后到的结果跳；用户点了哪张就是哪张。
    var picked by remember(item) { mutableStateOf<String?>(null) }
    val firstReady = found.firstOrNull { it.second.ready }?.first
    LaunchedEffect(firstReady) { if (picked == null && firstReady != null) picked = firstReady }
    val current = found.firstOrNull { it.first == picked }
    var road by remember(picked) { mutableStateOf(0) }
    val roads = current?.second?.roads.orEmpty()
    val safeRoad = road.coerceIn(0, (roads.size - 1).coerceAtLeast(0))
    val episodes = roads.getOrNull(safeRoad)?.episodes.orEmpty()
    val vodPick = current?.first?.takeIf { it.startsWith("v:") }?.let { key -> vodSources.firstOrNull { "v:${it.siteId}" == key }?.item }
    val animeResume = current?.second?.item?.takeIf { current.first.startsWith("a:") }?.let { i ->
        animeHistory.firstOrNull { it.id == animeHistoryId(i.ruleName, i.src) }?.takeIf { it.road == safeRoad }
    }
    val play = { ep: Int ->
        val c = current
        if (c != null && episodes.isNotEmpty()) {
            if (vodPick != null) { vod.playVod(vodPick, safeRoad, ep); model.selectTab(AppTab.VOD_PLAYER) }
            else c.second.item?.let { plugins.playAnime(it, roads, safeRoad, ep); model.selectTab(AppTab.ANIME_PLAYER) }
        }
    }
    val noneFound = hasSources && !searching && found.none { it.second.ready }
    val changeKeyword = { model.updateQuery(keyword); model.selectTab(AppTab.SEARCH) }
    PluginCinemaDetail(
        title = item.title,
        image = item.cover,
        meta = listOf(item.year, item.score.takeIf { it > 0 }?.let { "评分 %.1f".format(it) }.orEmpty(),
            current?.second?.takeIf { it.ready }?.let { "全 ${it.episodeCount} 集" } ?: provider?.typeLabel.orEmpty()),
        secondary = current?.second?.let { "播放源：${it.ruleName}" } ?: item.subtitle.ifBlank { null },
        playLabel = when {
            !hasSources -> "先去源管理添加你的源"
            episodes.isNotEmpty() && animeResume != null -> "续播 ${animeResume.episodeName}"
            episodes.isNotEmpty() -> "播放 ${episodes.first().name}"
            searching -> "正在你的源里查找…"
            else -> "我的源里没有"
        },
        playEnabled = episodes.isNotEmpty() || !hasSources,
        playLoading = episodes.isEmpty() && searching,
        onPlay = { if (!hasSources) model.selectTab(AppTab.SOURCE_MANAGER) else play((animeResume?.episode ?: 0).coerceIn(0, (episodes.size - 1).coerceAtLeast(0))) },
        onBack = { model.closePluginPage(AppTab.REC_DETAIL) },
        summary = item.summary.ifBlank { null },
        roads = roads.map { it.name },
        selectedRoad = safeRoad,
        onRoad = { road = it },
        episodes = episodes.map { it.name },
        currentEpisode = animeResume?.episode,
        onEpisode = { play(it) },
        modifier = Modifier.testTag("rec_detail"),
        actions = {
            com.hongguo.android.CinemaRoundAction(COUIIcons.Search, "换关键词", onClick = changeKeyword)
        },
        beforeEpisodes = {
            if (hasSources) item(key = "sources") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CinemaSectionHeader("播放源", count = found.size.takeIf { !searching && it > 0 })
                    when {
                        // 查找中、还一个都没找到：骨架卡（同播放源卡尺寸，结果到了原地换成真卡）。
                        found.isEmpty() && searching -> CinemaRow(listOf(0, 1), key = { "skeleton_$it" }) { _, _ ->
                            AnimeSourceCard(AnimeSourceState("正在查找", loading = true), selected = false) {}
                        }
                        found.isEmpty() -> Column(Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            PromptText("你已添加的源里没有“$keyword”。")
                            SmallAction("换关键词", changeKeyword)
                        }
                        found.size == 1 -> Box(Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin)) {
                            val (key, s) = found.first()
                            AnimeSourceCard(s, selected = key == picked, fill = true, onClick = { if (s.ready) picked = key })
                        }
                        else -> CinemaRow(found, key = { it.first }) { _, (key, s) ->
                            AnimeSourceCard(s, selected = key == picked, onClick = { if (s.ready) picked = key })
                        }
                    }
                }
            }
        },
        extra = {
            if (noneFound && found.isNotEmpty()) item(key = "none_ready") {
                Box(Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin)) { SmallAction("换关键词", changeKeyword) }
            }
            if (provider != null && provider.credit.isNotBlank()) item(key = "credit") {
                Text(provider.credit, Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin), style = COUITheme.textStyles.bodyXS,
                    color = COUITheme.colorScheme.labelTertiary)
            }
        },
    )
}
