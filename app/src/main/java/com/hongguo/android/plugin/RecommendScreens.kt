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
    LaunchedEffect(providerId) { rec.loadHome(providerId) }
    val ui = homes[providerId] ?: RecHomeUi()
    val first = ui.rows.firstOrNull()?.items.orEmpty()
    val slideItems = remember(first, providerId) {
        com.hongguo.android.sessionShuffled(first.filter { it.cover.isNotBlank() }.take(12), "rec_$providerId").take(6)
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
            ui.loading && ui.rows.isEmpty() -> item(key = "loading") { RecLoading("正在读取「${provider?.name.orEmpty()}」推荐…") }
            ui.error != null && ui.rows.isEmpty() -> item(key = "error") {
                Box(Modifier.fillParentMaxHeight(0.6f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    PromptText("「${provider?.name.orEmpty()}」推荐暂时不可用，稍后再来看看。")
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
        if (provider != null && ui.rows.isNotEmpty()) item(key = "credit") {
            Text(provider.credit, Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin), style = COUITheme.textStyles.bodyXS,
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
    LaunchedEffect(providerId) { rec.loadHome(providerId) }
    val ui = homes[providerId] ?: RecHomeUi()
    val provider = remember(providerId) { recommendProvider(providerId) }
    androidx.compose.runtime.CompositionLocalProvider(LocalPluginSharedKey provides pluginSharedKey(AppTab.REC_DETAIL)) {
        CouiPageScaffold(title = "发现", modifier = Modifier.fillMaxSize().testTag("rec_discover"), topBarStyle = CouiTopBarStyle.Section) { scope ->
            CouiLazyColumn(Modifier.fillMaxSize(), contentPadding = scope.contentPadding.mergedWith(PaddingValues(start = com.hongguo.android.ui.DiemuMaterial.PageMargin,
                end = com.hongguo.android.ui.DiemuMaterial.PageMargin, bottom = 16.dp)).plusNavClearance(),
                verticalArrangement = Arrangement.spacedBy(com.hongguo.android.ui.DiemuMaterial.ItemGap)) {
                if (ui.loading && ui.rows.isEmpty()) item(key = "loading") { RecLoading("正在读取…") }
                else if (ui.rows.isEmpty()) item(key = "empty") { PromptText("「${provider?.name.orEmpty()}」推荐暂时不可用，稍后再来看看。") }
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
                if (provider != null && ui.rows.isNotEmpty()) item(key = "credit") {
                    Text(provider.credit, style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelTertiary)
                }
            }
        }
    }
}

/** 搜索页里范围为某个推荐源时的结果（海报卡，同插件源搜索结果）。 */
@Composable
internal fun ScopedRecommendSearch(query: String, model: HongguoViewModel, providerId: String, sourceName: String) {
    val context = LocalContext.current
    val rec = remember(context) { VodRepository.get(context).recommend }
    val all by rec.search.collectAsStateWithLifecycle()
    val keyword = query.trim()
    LaunchedEffect(keyword, providerId) { if (keyword.isNotBlank()) rec.search(providerId, keyword) }
    val ui = all[providerId]?.takeIf { it.query == keyword } ?: RecSearchUi(keyword, loading = true)
    Column(Modifier.fillMaxWidth().testTag("rec_search_section"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (ui.loading) { RecLoading("正在「$sourceName」中搜索…"); return@Column }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("“$keyword”的结果", Modifier.weight(1f), fontWeight = FontWeight.Bold, style = COUITheme.textStyles.headlineS,
                color = COUITheme.colorScheme.labelPrimary, maxLines = 2)
            if (ui.error == null) Text("${ui.items.size} 部", color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyM)
        }
        when {
            ui.error != null -> PromptText("「$sourceName」搜索暂时不可用（${ui.error}）")
            ui.items.isEmpty() -> PromptText("「$sourceName」里没有找到“$keyword”")
            else -> ui.items.forEach { item ->
                PluginResultCard(
                    title = item.title, cover = item.cover, coverLoading = false,
                    lines = listOf(item.metaLine(), item.subtitle).filter(String::isNotBlank),
                    summary = item.summary.ifBlank { null }, tag = "rec_search_item",
                    onClick = { rec.selected = item; model.openPluginShared(AppTab.REC_DETAIL, item.cover) },
                )
            }
        }
    }
}

/** 推荐详情：主按钮「在我的源里查找」——并发在已启用的动漫规则与影视接口里搜同名作品，结果列出来让用户选。 */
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
    val animeSearch by plugins.animeSearch.collectAsStateWithLifecycle()
    val vodSearch by vod.search.collectAsStateWithLifecycle()
    var looking by remember(item) { mutableStateOf(false) }
    val keyword = item.title.trim()
    val hasSources = rules.any { it.enabled } || sites.any { it.enabled && !it.isAggregate }
    val anime = if (looking && animeSearch.query == keyword) animeSearch.results else emptyMap()
    val vodRows = if (looking && vodSearch.query == keyword) vodSearch.results else emptyMap()
    val pending = looking && (anime.values.any { it.loading } || vodRows.values.any { it.loading } ||
        (animeSearch.query != keyword && rules.any { it.enabled }) || (vodSearch.query != keyword && sites.any { it.enabled && !it.isAggregate }))
    val found = anime.values.sumOf { it.items.size } + vodRows.values.sumOf { it.items.size }
    val lookup = {
        if (hasSources) {
            looking = true
            if (rules.any { it.enabled }) plugins.searchAnime(keyword)
            if (sites.any { it.enabled && !it.isAggregate }) vod.searchVod(keyword)
        } else model.selectTab(AppTab.SOURCE_MANAGER)
    }
    PluginCinemaDetail(
        title = item.title,
        image = item.cover,
        meta = listOf(item.year, item.score.takeIf { it > 0 }?.let { "评分 %.1f".format(it) }.orEmpty(), provider?.typeLabel.orEmpty()),
        secondary = item.subtitle.ifBlank { null },
        playLabel = when {
            !hasSources -> "先去源管理添加你的源"
            pending -> "正在你的源里查找…"
            looking -> if (found > 0) "在你的源里找到 $found 个结果" else "你的源里没有找到，再找一次"
            else -> "在我的源里查找"
        },
        playEnabled = !pending,
        playLoading = pending,
        onPlay = lookup,
        onBack = { model.closePluginPage(AppTab.REC_DETAIL) },
        summary = item.summary.ifBlank { null },
        roads = emptyList(), selectedRoad = 0, onRoad = {},
        episodes = emptyList(), currentEpisode = null, onEpisode = {},
        modifier = Modifier.testTag("rec_detail"),
        actions = {
            com.hongguo.android.CinemaRoundAction(COUIIcons.Search, "查找", onClick = lookup, enabled = !pending)
        },
        extra = {
            if (looking) {
                item(key = "lookup_header") { CinemaSectionHeader("在我的源里", count = found.takeIf { !pending }) }
                rules.filter { it.enabled }.forEach { r ->
                    val state = anime[r.rule.name] ?: return@forEach
                    state.items.forEachIndexed { i, hit ->
                        item(key = "a_${r.rule.name}_$i") {
                            Box(Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin)) {
                                PluginResultCard(hit.name, hit.cover.ifBlank { item.cover }, false,
                                    listOf("动漫 · ${r.rule.name}"), null, "rec_lookup_anime") {
                                    plugins.openAnimeSubject(hit.name, null, hit)
                                    model.openPluginShared(AppTab.ANIME_DETAIL, hit.cover.ifBlank { item.cover })
                                }
                            }
                        }
                    }
                }
                sites.filter { it.enabled && !it.isAggregate }.forEach { s ->
                    val row = vodRows[s.id] ?: return@forEach
                    row.items.forEachIndexed { i, hit ->
                        item(key = "v_${s.id}_$i") {
                            Box(Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin)) {
                                PluginResultCard(hit.name, hit.pic, false,
                                    listOf(listOf(hit.year, hit.typeName).filter(String::isNotBlank).joinToString(" · "), "影视 · ${s.name}").filter(String::isNotBlank),
                                    hit.remarks.ifBlank { null }, "rec_lookup_vod") {
                                    vod.openVod(hit)
                                    model.openPluginShared(AppTab.VOD_DETAIL, hit.pic)
                                }
                            }
                        }
                    }
                }
                if (!pending && found == 0) item(key = "lookup_empty") { PromptText("你已添加的源里没有“$keyword”。可以换个源，或在源管理里添加更多源。") }
            }
            if (provider != null) item(key = "credit") {
                Text(provider.credit, Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin), style = COUITheme.textStyles.bodyXS,
                    color = COUITheme.colorScheme.labelTertiary)
            }
        },
    )
}
