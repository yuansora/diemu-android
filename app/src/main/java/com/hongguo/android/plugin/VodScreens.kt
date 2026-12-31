package com.hongguo.android.plugin

import com.hongguo.android.pageEngine
import com.hongguo.android.openPageEditor

import io.github.suqi8.coui.kmp.blur.TopAppBarGlow
import io.github.suqi8.coui.kmp.icon.extended.Playlist
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.android.AppTab
import com.hongguo.android.openPluginShared
import com.hongguo.android.LocalPluginSharedKey
import com.hongguo.android.pluginSharedKey
import com.hongguo.android.CinemaActionRow
import com.hongguo.android.CinemaCarousel
import com.hongguo.android.CinemaCategoryCard
import com.hongguo.android.CinemaContinueCard
import com.hongguo.android.CinemaEpisodeStrip
import com.hongguo.android.CinemaHeroBackdrop
import com.hongguo.android.CinemaHeroGeometry
import com.hongguo.android.CinemaHomePage
import com.hongguo.android.CinemaPlayPill
import com.hongguo.android.CinemaPosterCard
import com.hongguo.android.CinemaRoundAction
import com.hongguo.android.CinemaRow
import com.hongguo.android.CinemaSectionHeader
import com.hongguo.android.CinemaSlide
import com.hongguo.android.CinemaSummary
import com.hongguo.android.CinemaTitleBlock
import com.hongguo.android.HongguoViewModel
import com.hongguo.android.PlayerSeekBar
import com.hongguo.android.PosterTintedTheme
import com.hongguo.android.cinemaClock
import com.hongguo.android.cinemaPageTone
import com.hongguo.android.cinemaTitleVisible
import com.hongguo.android.plusNavClearance
import com.hongguo.android.rememberCinemaCarouselHeight
import com.hongguo.android.rememberCrossfadeRequest
import com.hongguo.android.ui.AppMotion
import com.hongguo.android.ui.coui.CouiLazyColumn
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.CouiTopBarStyle
import com.hongguo.android.ui.coui.isWideWindow
import com.hongguo.android.ui.coui.mergedWith
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.ChipTabRow
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.topAppBarSearchContent
import io.github.suqi8.coui.kmp.basic.topAppBarSearchResults
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Recent
import io.github.suqi8.coui.kmp.icon.extended.Image
import io.github.suqi8.coui.kmp.icon.extended.Back
import io.github.suqi8.coui.kmp.icon.extended.Forward
import io.github.suqi8.coui.kmp.icon.extended.Layers
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.icon.extended.Reset
import io.github.suqi8.coui.kmp.icon.extended.Search
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.delay

/*
 * d8：「影视」内容模式（用户自己添加的苹果CMS JSON 接口 / TVBox 配置里的苹果CMS 站点）。
 * 页面照 CapyPlayer 录屏：首页 = 轮播 + 继续观看 + 分类入口 + 分类海报行；详情 = 大图渐隐 + 白色续播 + 圆形操作 + 横版选集。
 * 首次启动会内置一批预先筛选的苹果CMS JSON 接口，也可在「源管理」里自行添加。
 */

private fun VodItem.metaLine(): String = listOf(year, area, typeName).filter { it.isNotBlank() }.joinToString(" · ")

@Composable
internal fun VodBrowseScreen(model: HongguoViewModel, kind: PluginPageKind) {
    if (kind == PluginPageKind.Search) VodSearchPage(model) else VodHomePage(model, kind)
}

@Composable
private fun VodHomePage(model: HongguoViewModel, kind: PluginPageKind) {
    val context = LocalContext.current
    val repo = remember(context) { VodRepository.get(context) }
    val sites by repo.sites.collectAsStateWithLifecycle()
    val home by repo.home.collectAsStateWithLifecycle()
    val allHistory by repo.history.collectAsStateWithLifecycle()
    val loaded by repo.loaded.collectAsStateWithLifecycle()
    val site = remember(sites, home.siteId) { repo.currentSite() }
    // d16 严格源范围：继续观看只列当前接口（聚合 = 它包含的接口）里看过的。
    val history = remember(allHistory, site?.id, sites) { site?.let { s -> repo.scopeIds(s.id).let { ids -> allHistory.filter { it.siteId in ids } } }.orEmpty() }
    LaunchedEffect(site?.id) { repo.loadHome() }
    val latest = home.rows[""]?.items.orEmpty()
    // d11 轮播随机：最近更新里有图的前 12 部按本次启动的种子打乱取 6 部（同一次启动、同一接口顺序固定）。
    val slideItems = remember(latest, site?.id) {
        com.hongguo.android.sessionShuffled(latest.filter { it.pic.isNotBlank() }.take(12), "vod_${site?.id}").take(6)
    }
    val slides = remember(slideItems) {
        slideItems.map { CinemaSlide(it.key, it.name, listOf(it.metaLine(), it.remarks).filter(String::isNotBlank).joinToString(" · "), it.pic) }
    }
    val list = rememberLazyListState()
    val pager = rememberPagerState { slides.size }
    val tone = cinemaPageTone(slides.getOrNull(pager.currentPage)?.image)
    com.hongguo.android.CarouselTintSeed(slides, pager, enabled = kind == PluginPageKind.Home)
    val height = rememberCinemaCarouselHeight()
    val openSources = { model.selectTab(AppTab.SOURCE_MANAGER) }
    val open: (VodItem) -> Unit = { repo.openVod(it); model.openPluginShared(AppTab.VOD_DETAIL, it.pic) }
    val openCategory: (VodCategory) -> Unit = { repo.openCategory(it); model.selectTab(AppTab.VOD_CATEGORY) }
    val pageKey = com.hongguo.android.plugin.HomeSource(HomeSourceKind.VOD, site?.id.orEmpty()).encode()
    val siteName = site?.name ?: "影视"
    val vodCard = { it: VodItem -> com.hongguo.android.PageCard(it.key, it.name, it.year, it.score.toDoubleOrNull() ?: 0.0, poster = it.pic,
        summary = VodParser.stripHtml(it.content).trim(), subtitle = it.remarks, onClick = { open(it) }) }
    val pageSlots = remember(history, home, site?.id) {
        val continueSlot = com.hongguo.android.PageSlot("continue", "继续观看", "$siteName · 观看记录", history.take(12).map { entry ->
            com.hongguo.android.PageCard(entry.id, entry.title, subtitle = entry.episodeName, poster = entry.pic,
                progress = if (entry.durationMs > 0) entry.positionMs.toFloat() / entry.durationMs else 0f,
                onClick = { repo.openVod(VodItem(entry.siteId, entry.vodId, entry.title, entry.pic), entry.road); model.openPluginShared(AppTab.VOD_DETAIL, entry.pic) })
        }) { p ->
            if (history.isNotEmpty()) item(key = p) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CinemaSectionHeader("继续观看", count = history.size)
                    CinemaRow(history.take(12), key = { it.id }) { _, entry ->
                        CinemaContinueCard(
                            title = entry.title,
                            subtitle = entry.episodeName,
                            cover = entry.pic,
                            progress = if (entry.durationMs > 0) entry.positionMs.toFloat() / entry.durationMs else null,
                            badge = if (entry.durationMs > 0) cinemaClock((entry.durationMs - entry.positionMs).coerceAtLeast(0)) else null,
                            onClick = { repo.openVod(VodItem(entry.siteId, entry.vodId, entry.title, entry.pic), entry.road); model.openPluginShared(AppTab.VOD_DETAIL, entry.pic) },
                            modifier = Modifier.testTag("vod_continue"),
                        )
                    }
                }
            }
        }
        val categorySlot = com.hongguo.android.PageSlot("categories", "分类", "$siteName · 分类", emptyList()) { p ->
            if (home.categories.isNotEmpty()) item(key = p) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CinemaSectionHeader("分类", count = home.categories.size, onMore = if (com.hongguo.android.BuildConfig.DIEMU_BRAND) null else ({ model.selectTab(AppTab.CATEGORY) }))
                    CinemaRow(home.categories, key = { "c_${it.id}" }) { _, category ->
                        CinemaCategoryCard(category.name, home.rows[category.id]?.items?.firstOrNull { it.pic.isNotBlank() }?.pic,
                            onClick = { openCategory(category) }, width = 180.dp, modifier = Modifier.testTag("vod_category_${category.id}"))
                    }
                }
            }
        }
        // d15：读完是 0 条或读取失败的分类整个不显示；读取中仍显示占位行。
        val rowSlots = (listOf(VodCategory("", "最近更新")) + home.categories).mapNotNull { category ->
            val row = home.rows[category.id] ?: return@mapNotNull null
            com.hongguo.android.PageSlot("row_${category.id}", category.name, "$siteName · ${category.name}", row.items.map(vodCard),
                onMore = if (category.id.isEmpty()) null else ({ openCategory(category) })) { p ->
                if (!row.loading && (row.error != null || row.items.isEmpty())) return@PageSlot
                item(key = p) {
                    Box(Modifier.animateItem()) {
                        VodPosterRow(category.name, row, onMore = if (category.id.isEmpty()) null else ({ openCategory(category) }), onOpen = open,
                            onRetry = { repo.loadHome(force = true) })
                    }
                }
            }
        }
        listOf(continueSlot, categorySlot) + rowSlots
    }
    com.hongguo.android.RegisterPage(pageKey, siteName, pageSlots)
    val pageConfig = com.hongguo.android.pageConfigOf(pageKey, pageSlots)
    val showCarousel = pageConfig.carousel && slides.isNotEmpty()
    androidx.compose.runtime.CompositionLocalProvider(LocalPluginSharedKey provides pluginSharedKey(AppTab.VOD_DETAIL)) { CinemaHomePage(
        list = list,
        tone = tone,
        title = "影视",
        pill = site?.name,
        fadeDistance = height,
        onPill = openSources,
        overImage = showCarousel,
        modifier = Modifier.testTag("vod_home"),
        actions = { tint ->
            // d10：分区首页不放返回键（系统返回照常）。
            // d12：同动漫首页——去掉与全局搜索重复的搜索钮，源管理在「页面管理」里；只留与短剧首页相同的「观看历史」。
            IconButton(onClick = { model.openPlayHistory() }, modifier = Modifier.testTag("vod_history")) {
                Icon(COUIIcons.Recent, "观看历史", tint = tint)
            }
        },
    ) {
        if (loaded && sites.isEmpty()) {
            item(key = "spacer") { Spacer(Modifier.statusBarsPadding().height(52.dp)) }
            item(key = "empty") {
                // d10：空状态在可视区里居中（原来挤在顶栏下面）。
                Box(Modifier.fillParentMaxHeight(0.72f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    PluginEmptyState("还没有影视接口", "在「源管理 → 影视接口」里填写苹果CMS 接口地址或 TVBox 配置地址。", onOpenSources = openSources)
                }
            }
            return@CinemaHomePage
        }
        if (site == null) {
            item(key = "spacer") { Spacer(Modifier.statusBarsPadding().height(52.dp)) }
            item(key = "disabled") {
                Box(Modifier.fillParentMaxHeight(0.72f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    PluginEmptyState("影视接口都已关闭", "在「源管理」里打开至少一个接口。", onOpenSources = openSources)
                }
            }
            return@CinemaHomePage
        }
        if (!showCarousel) item(key = "spacer") { Spacer(Modifier.statusBarsPadding().height(52.dp)) }
        else item(key = "carousel") {
            CinemaCarousel(slides, pager, list, height, tone, onClick = { i -> slideItems.getOrNull(i)?.let(open) },
                slideModifier = { com.hongguo.android.sharedContainerSourceModifier(pluginSharedKey(AppTab.VOD_DETAIL)) })
        }
        when {
            home.loading -> item(key = "loading") { LoadingRow("正在读取「${site.name}」…") }
            home.error != null -> item(key = "error") {
                BasicCard { BasicComponent(title = "读取失败", summary = home.error, endActions = { SmallAction("重试") { repo.loadHome(force = true) } }) }
            }
        }
        // d21：继续观看、分类、各分类行交给页面编辑引擎（默认 = 原顺序原样式；只用这个接口自己的真实内容）。
        pageEngine(pageConfig, pageSlots) { openPageEditor(model, pageKey) }
    } }
}

@Composable
private fun LoadingRow(text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
        Text(text, style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
    }
}

@Composable
private fun BasicCard(content: @Composable () -> Unit) {
    Card(Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin)) { CardListGroup { item { content() } } }
}

/** 「标题 数量 ›」+ 横向 2:3 海报行（影视用源自带的海报）。 */
@Composable
internal fun VodPosterRow(title: String, row: VodRowState, onMore: (() -> Unit)?, onOpen: (VodItem) -> Unit, onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("vod_row")) {
        CinemaSectionHeader(title, count = row.items.size.takeIf { !row.loading && row.error == null }, onMore = onMore)
        when {
            row.loading -> LoadingRow("正在读取…")
            row.error != null -> BasicCard { BasicComponent(title = "读取失败", summary = row.error, endActions = { SmallAction("重试", onRetry) }) }
            row.items.isEmpty() -> Text("没有内容", Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin), style = COUITheme.textStyles.bodyS,
                color = COUITheme.colorScheme.labelSecondary)
            else -> CinemaRow(row.items, key = { it.key }) { _, item ->
                CinemaPosterCard(item.name, item.remarks.ifBlank { item.year }, item.pic, onClick = { onOpen(item) },
                    modifier = Modifier.testTag("vod_item"))
            }
        }
    }
}

/** 发现页（影视）：全部分类的横版大卡，两列。 */
@Composable
internal fun VodDiscoverScreen(model: HongguoViewModel) {
    val context = LocalContext.current
    val repo = remember(context) { VodRepository.get(context) }
    val home by repo.home.collectAsStateWithLifecycle()
    val sites by repo.sites.collectAsStateWithLifecycle()
    val allHistory by repo.history.collectAsStateWithLifecycle()
    val history = remember(allHistory, home.siteId, sites) { home.siteId?.let { id -> repo.scopeIds(id).let { ids -> allHistory.filter { it.siteId in ids } } }.orEmpty() }
    val undo = com.hongguo.android.LocalAppUndoNotice.current
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    LaunchedEffect(sites) { repo.loadHome() }
    androidx.compose.runtime.CompositionLocalProvider(LocalPluginSharedKey provides pluginSharedKey(AppTab.VOD_DETAIL)) { CouiPageScaffold(title = "发现", modifier = Modifier.fillMaxSize().testTag("vod_discover"), topBarStyle = CouiTopBarStyle.Section,
        wide = isWideWindow()) { scope ->
        CouiLazyColumn(Modifier.fillMaxSize(), contentPadding = scope.contentPadding.mergedWith(PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)).plusNavClearance(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (sites.isEmpty()) item { PluginEmptyState("还没有影视接口", "先在「源管理」里添加。", onOpenSources = { model.selectTab(AppTab.SOURCE_MANAGER) }) }
            // d13：发现页同动漫源一样接「继续观看」（16:9 封面卡两列，长按删除可撤销），分类在下面。
            if (history.isNotEmpty()) {
                item(key = "continue_header") { Text("继续观看", style = com.hongguo.android.ui.DiemuMaterial.SectionTitle, color = COUITheme.colorScheme.labelPrimary) }
                val continueRows = history.take(6).chunked(2)
                items(continueRows.size, key = { "continue_" + continueRows[it].first().id }) { i ->
                    Row(Modifier.animateItem(fadeInSpec = AppMotion.fadeSpec(), placementSpec = AppMotion.offsetSpring(), fadeOutSpec = AppMotion.fadeSpec()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        continueRows[i].forEach { entry ->
                            CinemaContinueCard(
                                title = entry.title,
                                subtitle = entry.episodeName,
                                cover = entry.pic,
                                progress = if (entry.durationMs > 0) entry.positionMs.toFloat() / entry.durationMs else null,
                                badge = if (entry.durationMs > 0) cinemaClock((entry.durationMs - entry.positionMs).coerceAtLeast(0)) else null,
                                onClick = { repo.openVod(VodItem(entry.siteId, entry.vodId, entry.title, entry.pic), entry.road); model.openPluginShared(AppTab.VOD_DETAIL, entry.pic) },
                                onLongPress = {
                                    haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                    repo.removeHistory(entry.id)
                                    undo("已删除「${entry.title}」") { repo.restoreHistory(entry) }
                                },
                                width = androidx.compose.ui.unit.Dp.Unspecified,
                                modifier = Modifier.weight(1f).testTag("vod_discover_continue"),
                            )
                        }
                        if (continueRows[i].size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                if (home.categories.isNotEmpty()) item(key = "categories_header") {
                    Text("分类", style = com.hongguo.android.ui.DiemuMaterial.SectionTitle, color = COUITheme.colorScheme.labelPrimary,
                        modifier = Modifier.padding(top = 10.dp))
                }
            }
            if (sites.isNotEmpty() && home.loading) item { LoadingRow("正在读取分类…") }
            val pairs = home.categories.chunked(2)
            items(pairs.size, key = { "pair_${pairs[it].first().id}" }) { i ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pairs[i].forEach { category ->
                        CinemaCategoryCard(category.name, home.rows[category.id]?.items?.firstOrNull { it.pic.isNotBlank() }?.pic,
                            onClick = { repo.openCategory(category); model.selectTab(AppTab.VOD_CATEGORY) },
                            width = androidx.compose.ui.unit.Dp.Unspecified, modifier = Modifier.weight(1f))
                    }
                    if (pairs[i].size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    } }
}

/** 分类页：三列 2:3 海报，滑到底继续翻页。 */
@Composable
internal fun VodCategoryScreen(model: HongguoViewModel) {
    val context = LocalContext.current
    val repo = remember(context) { VodRepository.get(context) }
    val ui by repo.category.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    val rows = ui.items.chunked(3)
    LaunchedEffect(list) {
        snapshotFlow { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 3 }
            .collect { near -> if (near && !repo.category.value.loading && repo.category.value.items.isNotEmpty()) repo.loadMore() }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalPluginSharedKey provides pluginSharedKey(AppTab.VOD_DETAIL)) { CouiPageScaffold(title = ui.category?.name ?: "分类", modifier = Modifier.fillMaxSize().testTag("vod_category"),
        onBack = { model.closePluginPage(AppTab.VOD_CATEGORY) }, wide = isWideWindow()) { scope ->
        CouiLazyColumn(Modifier.fillMaxSize(), state = list,
            contentPadding = scope.contentPadding.mergedWith(PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)).plusNavClearance(),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(rows.size, key = { "r_${rows[it].first().key}" }) { i ->
                Row(Modifier.animateItem(fadeInSpec = AppMotion.fadeSpec(), placementSpec = AppMotion.offsetSpring(), fadeOutSpec = AppMotion.fadeSpec()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    rows[i].forEach { item ->
                        Box(Modifier.weight(1f)) {
                            CinemaPosterCard(item.name, item.remarks.ifBlank { item.year }, item.pic,
                                onClick = { repo.openVod(item); model.openPluginShared(AppTab.VOD_DETAIL, item.pic) },
                                width = androidx.compose.ui.unit.Dp.Unspecified, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    repeat(3 - rows[i].size) { Spacer(Modifier.weight(1f)) }
                }
            }
            when {
                ui.loading -> item(key = "loading") { LoadingRow("正在读取…") }
                ui.error != null -> item(key = "error") {
                    Card { CardListGroup { item { BasicComponent(title = "读取失败", summary = ui.error, endActions = { SmallAction("重试", repo::loadMore) }) } } }
                }
                ui.items.isNotEmpty() && ui.page >= ui.pageCount -> item(key = "end") { PromptText("已经到底了") }
            }
        }
    } }
}

/** 搜索（影视）：在全部已启用接口里一起搜，结果按站点分成「站点名 数量」海报行。 */
@Composable
private fun VodSearchPage(model: HongguoViewModel) {
    val context = LocalContext.current
    val repo = remember(context) { VodRepository.get(context) }
    val sites by repo.sites.collectAsStateWithLifecycle()
    val search by repo.search.collectAsStateWithLifecycle()
    val history by repo.history.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var searching by rememberSaveable { mutableStateOf(true) }
    var query by rememberSaveable { mutableStateOf(search.query) }
    val searchState = rememberTopAppBarSearchState(active = searching)
    val open: (VodItem) -> Unit = { keyboard?.hide(); focus.clearFocus(); repo.openVod(it); model.openPluginShared(AppTab.VOD_DETAIL, it.pic) }
    CouiPageScaffold(
        title = "搜索影视",
        modifier = Modifier.fillMaxSize().testTag("vod_search_screen"),
        topBarStyle = CouiTopBarStyle.SettingsHome,
        wide = isWideWindow(),
        topBarSearchState = searchState,
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = query,
                onQueryChange = { query = it },
                expanded = searching,
                onExpandedChange = { active -> if (!active) { repo.clearSearch(); model.closeSearch() } else searching = true },
                cancelText = "取消",
                modifier = Modifier.testTag("vod_search"),
                onSearch = { text -> keyboard?.hide(); focus.clearFocus(); repo.searchVod(text) },
                label = "搜索片名",
            )
        },
    ) { scope ->
        val padding = scope.contentPadding.mergedWith(PaddingValues(bottom = 16.dp)).plusNavClearance()
        Box(Modifier.fillMaxSize()) {
            if (searchState.isContentVisible) {
                CouiLazyColumn(Modifier.fillMaxSize().topAppBarSearchContent(searchState), contentPadding = padding) {
                    item { PromptText(if (sites.isEmpty()) "还没有影视接口，先在「源管理」里添加。" else "输入片名后按搜索。") }
                }
            }
            if (searchState.isResultsVisible) {
                CouiLazyColumn(Modifier.fillMaxSize().topAppBarSearchResults(searchState).testTag("vod_results"), contentPadding = padding,
                    verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    when {
                        sites.isEmpty() -> item { PluginEmptyState("还没有影视接口", "先在「源管理」里添加。", onOpenSources = { model.selectTab(AppTab.SOURCE_MANAGER) }) }
                        search.query.isEmpty() -> {
                            if (history.isNotEmpty()) item(key = "recent") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CinemaSectionHeader("最近看过", count = history.size)
                                    CinemaRow(history.take(12), key = { it.id }) { _, entry ->
                                        CinemaPosterCard(entry.title, entry.episodeName, entry.pic,
                                            onClick = { open(VodItem(entry.siteId, entry.vodId, entry.title, entry.pic)) })
                                    }
                                }
                            }
                            item { PromptText("在全部已启用的接口里一起搜索。") }
                        }
                        else -> search.results.forEach { (siteId, row) ->
                            item(key = "site_$siteId") {
                                VodPosterRow(repo.siteOf(siteId)?.name ?: "接口", row, onMore = null, onOpen = open,
                                    onRetry = { repo.searchVod(search.query) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 插件详情的影院布局（影视 / 动漫共用，照录屏 0:10–0:49）：固定大图渐隐进海报取色底色、片名 + 元信息、
 * 白色续播胶囊、圆形操作行、简介两行折叠、线路 ChipTab + 横版选集；上滑后顶栏出现小标题。
 */
@Composable
internal fun PluginCinemaDetail(
    title: String,
    image: String,
    meta: List<String>,
    secondary: String?,
    playLabel: String,
    playEnabled: Boolean,
    playLoading: Boolean,
    onPlay: () -> Unit,
    onBack: () -> Unit,
    summary: String?,
    roads: List<String>,
    selectedRoad: Int,
    onRoad: (Int) -> Unit,
    episodes: List<String>,
    currentEpisode: Int?,
    onEpisode: (Int) -> Unit,
    modifier: Modifier = Modifier,
    posterRatio: Float = 2f / 3f,
    actions: @Composable () -> Unit = {},
    extra: LazyListScope.() -> Unit = {},
    beforeEpisodes: LazyListScope.() -> Unit = {},
    year: String = "",
    tvmazeId: String? = null,
    plainPage: Boolean = false,
) {
    // d19：每集真实封面（TVmaze 单集图 / 看过的集本地截帧），拿不到再用作品海报。
    val episodeCover = rememberEpisodeCovers(title, year, episodes, tvmazeId)
    PosterTintedTheme(coverUrl = image, plainPage = plainPage) {
        val colors = COUITheme.colorScheme
        val config = LocalConfiguration.current
        val width = config.screenWidthDp.dp
        val slot = CinemaHeroGeometry.slotHeight(width, config.screenHeightDp.dp, posterRatio)
        val frame = CinemaHeroGeometry.frameHeight(width, posterRatio)
        val slotPx = with(LocalDensity.current) { slot.toPx() }
        val list = rememberLazyListState()
        val heroTop = remember { mutableFloatStateOf(0f) }
        val pageTop = remember { floatArrayOf(0f) }
        val titleShown by remember(list, slotPx) {
            derivedStateOf { cinemaTitleVisible(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, slotPx * 0.72f) }
        }
        var summaryExpanded by rememberSaveable(title) { mutableStateOf(false) }
        var posterOpen by remember(image) { mutableStateOf(false) }
        if (posterOpen) com.hongguo.android.DetailPosterLightbox(image, title, wide = false, onDismiss = { posterOpen = false })
        Box(modifier.fillMaxSize().background(colors.backgroundWithCard).onGloballyPositioned { pageTop[0] = it.positionInWindow().y }) {
            // d10：按图片地址重建大图（同一个详情页换了片子时不先闪上一部的海报，录屏 d9 00:51）。
            androidx.compose.runtime.key(image) {
                val request = rememberCrossfadeRequest(image)
                CinemaHeroBackdrop(request, slot, frame, heroTopPx = { heroTop.floatValue }, visible = { list.firstVisibleItemIndex == 0 },
                    contentDescription = title)
            }
            // d9：顶栏模糊改用 COUI TopAppBarGlow。只把列表录进背景层（固定大图不录），回弹位移在录制层里面，
            // 不会出现 sync17-d2 那种第二份模糊标题。
            val blur = com.hongguo.android.ui.coui.LocalCouiBlurEnabled.current && io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported()
            val backdrop = if (blur) io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop(
                androidx.compose.ui.graphics.rememberGraphicsLayer(), backgroundColor = colors.backgroundWithCard) else null
            CouiLazyColumn(
                Modifier.fillMaxSize().then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier).testTag("plugin_detail"),
                state = list,
                contentPadding = PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                item(key = "hero") {
                    Box(Modifier.fillMaxWidth().height(slot).onGloballyPositioned { heroTop.floatValue = it.positionInWindow().y - pageTop[0] }) {
                        CinemaTitleBlock(title, meta, secondary)
                    }
                }
                item(key = "actions") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        CinemaPlayPill(playLabel, onPlay, enabled = playEnabled, loading = playLoading, modifier = Modifier.testTag("plugin_play"))
                        // d10：与短剧详情同一组圆钮，末尾同样有「海报」全屏查看（带进出过渡）。
                        CinemaActionRow {
                            actions()
                            com.hongguo.android.CinemaRoundAction(io.github.suqi8.coui.kmp.icon.COUIIcons.Image, "海报", enabled = image.isNotBlank(),
                                onClick = { posterOpen = true }, modifier = Modifier.testTag("plugin_detail_poster"))
                        }
                    }
                }
                if (!summary.isNullOrBlank()) item(key = "summary") { CinemaSummary(summary, summaryExpanded, { summaryExpanded = !summaryExpanded }) }
                beforeEpisodes()
                if (episodes.isNotEmpty()) item(key = "episodes") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CinemaSectionHeader("选集", count = episodes.size)
                        // d19（用户「图一中的线路选择栏也就可以删掉了」）：选集上方不再有线路选择栏，选集直接按集显示；
                        // 播放时自动选最优线路、出错自动换（见 RoadRace.kt）。
                        androidx.compose.runtime.key(selectedRoad) {
                            // d13：源 / 规则没有单集图——用作品海报（16:9 裁切）做每集的图；d19：有真实单集图 / 本地截帧优先。
                            CinemaEpisodeStrip(episodes, episodes.map { null }, currentEpisode, onEpisode, tagPrefix = "plugin_episode",
                                image = { episodeCover(it) ?: image.takeIf { it.isNotBlank() } })
                        }
                    }
                }
                extra()
            }
            // 顶栏：返回钮常驻（压在大图上是白色），上滑过 hero 后淡入 COUI 凝光（模糊 + 渐变底 + 24dp 延伸带）与小标题。
            val barAlpha by androidx.compose.animation.core.animateFloatAsState(if (titleShown) 1f else 0f, AppMotion.fadeSpec(), label = "pluginBar")
            val glowPx = with(LocalDensity.current) { 60.dp.toPx() }
            Box(Modifier.fillMaxWidth()) {
                Box(Modifier.matchParentSize().graphicsLayer { alpha = barAlpha }) {
                    if (backdrop != null) TopAppBarGlow(
                        backdrop = backdrop,
                        scrollOffsetPx = { barAlpha * glowPx },
                        isDark = colors.isDark,
                        baseColor = colors.backgroundWithCard,
                        enabled = true,
                    ) else Box(Modifier.matchParentSize().padding(bottom = io.github.suqi8.coui.kmp.blur.TopAppBarGlowDefaults.ExtraHeight)
                        .background(colors.backgroundWithCard))
                }
                Column(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.fillMaxWidth().statusBarsPadding())
                    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        // d12（用户截图 1000025945 圈左上返回钮）：d11 的半透明灰圆底 + 白箭头像贴上去的。改成与全应用顶栏同一个
                        // COUI 17 顶栏按钮材质（CouiBackButton = 示例 BackNavigationIcon 的写法），压在大图上与滚动后同一颗钮。
                        com.hongguo.android.ui.coui.CouiBackButton(onClick = onBack, modifier = Modifier.padding(horizontal = 8.dp).testTag("plugin_back"))
                        Text(title, color = colors.labelPrimary, style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.Bold), maxLines = 1,
                            modifier = Modifier.weight(1f).graphicsLayer { alpha = barAlpha })
                    }
                    Spacer(Modifier.height(io.github.suqi8.coui.kmp.blur.TopAppBarGlowDefaults.ExtraHeight))
                }
            }
        }
    }
}

private fun Modifier.background(color: Color): Modifier = this.then(androidx.compose.ui.Modifier.background(color))
private fun Modifier.matchParentSizeSafe(): Modifier = this

@Composable
internal fun VodDetailScreen(model: HongguoViewModel) {
    val context = LocalContext.current
    val repo = remember(context) { VodRepository.get(context) }
    val ui by repo.detail.collectAsStateWithLifecycle()
    val history by repo.history.collectAsStateWithLifecycle()
    val item = ui.item
    if (item == null) { Box(Modifier.fillMaxSize()) { PromptText("没有打开的影片") }; return }
    val entry = history.firstOrNull { it.id == item.key }
    val road = ui.road.coerceIn(0, (item.roads.size - 1).coerceAtLeast(0))
    val episodes = item.roads.getOrNull(road)?.episodes.orEmpty()
    val current = entry?.takeIf { it.road == road }?.episode
    val play = { ep: Int -> repo.playVod(item, road, ep); model.selectTab(AppTab.VOD_PLAYER) }
    PluginCinemaDetail(
        title = item.name,
        image = item.pic,
        meta = listOf(item.year, item.area, item.typeName, item.score.takeIf { it.isNotBlank() }?.let { "评分 $it" }.orEmpty()),
        secondary = listOf(item.remarks, item.director.takeIf { it.isNotBlank() }?.let { "导演 $it" }.orEmpty()).filter(String::isNotBlank).joinToString(" · "),
        playLabel = when {
            ui.loading -> "正在读取选集…"
            ui.error != null -> ui.error!!
            entry != null && episodes.isNotEmpty() -> "续播 ${entry.episodeName}" + (if (entry.positionMs > 0) " · ${cinemaClock(entry.positionMs)}" else "")
            episodes.isNotEmpty() -> "播放 ${episodes.first().name}"
            else -> "暂无可播放剧集"
        },
        playEnabled = episodes.isNotEmpty(),
        playLoading = ui.loading,
        onPlay = { play((entry?.takeIf { it.road == road }?.episode ?: 0).coerceIn(0, (episodes.size - 1).coerceAtLeast(0))) },
        onBack = { model.closePluginPage(AppTab.VOD_DETAIL) },
        summary = item.content.ifBlank { null },
        roads = item.roads.map { it.name },
        selectedRoad = road,
        onRoad = repo::selectRoad,
        episodes = episodes.map { it.name },
        currentEpisode = current,
        onEpisode = { play(it) },
        modifier = Modifier.testTag("vod_detail"),
        year = item.year,
        // d16：聚合资源里同一作品命中多个接口时，「播放源」列出全部，可切换（同动漫详情的源卡）。
        beforeEpisodes = {
            if (ui.sources.size > 1) item(key = "vod_sources") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CinemaSectionHeader("播放源", count = ui.sources.size)
                    CinemaRow(ui.sources, key = { "vsrc_${it.key}" }) { _, alt ->
                        val selected = alt.key == item.key
                        com.hongguo.android.ui.DiemuCard(
                            onClick = { if (!selected) repo.switchSource(alt) },
                            selected = selected,
                            padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                            modifier = Modifier.width(176.dp).testTag("vod_source"),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(repo.siteOf(alt.siteId)?.name ?: "接口", style = com.hongguo.android.ui.DiemuMaterial.CardTitle,
                                    color = if (selected) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelPrimary, maxLines = 1)
                                Text(listOf(alt.name, alt.remarks).filter(String::isNotBlank).joinToString(" · "), style = com.hongguo.android.ui.DiemuMaterial.CardSub,
                                    color = COUITheme.colorScheme.labelSecondary, maxLines = 1)
                            }
                        }
                    }
                }
            }
        },
        actions = {
            CinemaRoundAction(COUIIcons.Reset, "从头播放", onClick = { play(0) }, enabled = episodes.isNotEmpty())
            CinemaRoundAction(COUIIcons.Layers, if (item.roads.size > 1) "换线路" else "线路", enabled = item.roads.size > 1,
                onClick = { repo.selectRoad((road + 1) % item.roads.size.coerceAtLeast(1)) })
            CinemaRoundAction(COUIIcons.Refresh, "刷新", onClick = { repo.openVod(item, road) })
        },
        extra = {
            if (item.actor.isNotBlank()) item(key = "actor") {
                Text("主演：${item.actor}", Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin), style = COUITheme.textStyles.bodyS,
                    color = COUITheme.colorScheme.labelSecondary, maxLines = 3)
            }
        },
    )
}

/** 播放：直链（m3u8 / mp4 等）直接播；网页地址用 WebView 嗅探（同动漫，伪规则只带 UA / Referer）。 */
@Composable
internal fun VodPlayerScreen(model: HongguoViewModel) {
    val context = LocalContext.current
    val repo = remember(context) { VodRepository.get(context) }
    val request by repo.play.collectAsStateWithLifecycle()
    val (player, playback) = rememberPluginPlayer()
    val fullScreen = rememberFullScreenController(forceLandscape = true)
    val close = { fullScreen.exitToPortraitThen { model.closePluginPage(AppTab.VOD_PLAYER) } }
    val req = request
    val episode = req?.roads?.getOrNull(req.road)?.episodes?.getOrNull(req.episode)
    if (req != null && episode != null) EpisodeFrameCapture(player, listOf(req.item.name) +
        repo.lookup.value.takeIf { lu -> lu.sources.any { it.siteId == req.item.siteId && it.item?.id == req.item.id } }?.query.orEmpty(), episode.name)
    if (req == null || episode == null) { Box(Modifier.fillMaxSize()) { PromptText("没有正在播放的影片") }; return }
    val site = repo.siteOf(req.item.siteId)
    // d17：jar 爬虫站点的选集地址是插件自己的 id，先问插件要真实地址（parse = 1 时是网页，再交给嗅探）。
    val spiderSite = site?.isSpider == true
    // d19：以「这次播放请求」为键；同一集在几条线路上并发解析（直链做一次可达检查、爬虫问插件、网页嗅探），
    // 先拿到可播放地址的线路胜出；出错 / 卡死自动换下一条。见 RoadRace.kt。
    val episodeKey = "${req.item.key}#${req.token}"
    var attempt by remember { mutableIntStateOf(0) }
    var panelOpen by remember { mutableStateOf(false) }
    val memoryKey = "v:" + req.item.key
    val race = remember(episodeKey, attempt) {
        RoadRace(roadCandidates(req.roads, req.road, req.episode, RoadMemory.get(context, memoryKey, req.roads), req.pinned))
    }
    var resolved by remember(episodeKey, attempt) { mutableStateOf<String?>(null) }
    // 需要网页嗅探的线路 → 嗅探页地址（直链 / 插件直接给地址的线路不进这里）。
    val sniffPages = remember(episodeKey, attempt) { androidx.compose.runtime.mutableStateMapOf<Int, String>() }
    var lastError by remember(episodeKey, attempt) { mutableStateOf<String?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    val sniffing = race.winner == null && !race.exhausted
    val resolving = false
    val sniffError = if (race.exhausted) (lastError ?: if (race.candidates.size > 1) "所有线路都没有解析到视频地址" else "没有解析到视频地址") else null
    val roadName = { r: Int -> req.roads.getOrNull(r)?.name ?: "线路${r + 1}" }
    val onRoadFound = { road: Int, ep: Int, url: String, headers: Map<String, String> ->
        if (race.win(road)) {
            resolved = url
            val from = race.switchedFrom
            if (from != null) hint = "${roadName(from)} 不可用，已切到${roadName(road)}"
            val resume = vodResume(repo, req, road, ep)
            if (road != req.road || ep != req.episode) repo.setRoadSilently(road, ep, resume)
            RoadMemory.put(context, memoryKey, req.roads[road].name)
            player.playUrl(context, url, "", "", resume, headers)
        }
    }
    LaunchedEffect(episodeKey, attempt) {
        playback.error = null
        player.stop()
        player.clearMediaItems()
    }
    // d21：预检没过的线路先记下（不少 CDN 对预检请求回 403，但播放器带上 UA 能放）；别的线路都没胜出时直接拿它试播。
    val softHeaders = remember(episodeKey, attempt) { androidx.compose.runtime.mutableStateMapOf<Int, Map<String, String>>() }
    val probingNow = race.probing()
    LaunchedEffect(probingNow.isEmpty(), race.winner, race.unverified) {
        if (probingNow.isEmpty() && race.winner == null) race.promoteUnverified()?.let { (road, url) ->
            resolved = url
            val ep = race.candidates.firstOrNull { it.first == road }?.second ?: req.episode
            val from = race.switchedFrom
            if (from != null) hint = "${roadName(from)} 不可用，已切到${roadName(road)}"
            val resume = vodResume(repo, req, road, ep)
            if (road != req.road || ep != req.episode) repo.setRoadSilently(road, ep, resume)
            player.playUrl(context, url, "", "", resume, softHeaders[road].orEmpty())
        }
    }
    // 每条正在竞速的线路各解析一次（以线路为键，胜出 / 失败后不再重跑）。
    val probing = probingNow
    val single = race.candidates.size <= 1
    probing.forEach { (road, ep) -> androidx.compose.runtime.key(road) {
        LaunchedEffect(episodeKey, attempt, road) {
            val episodeUrl = req.roads.getOrNull(road)?.episodes?.getOrNull(ep)?.url ?: run { race.fail(road); return@LaunchedEffect }
            try {
                if (spiderSite) {
                    val play = kotlinx.coroutines.withTimeout(roadWebSniffTimeoutMs(race.candidates.size)) { repo.resolveSpiderPlay(req.item, road, ep) }
                    if (play.parse) sniffPages[road] = play.url
                    else if (single || repo.probeMedia(play.url, play.headers)) onRoadFound(road, ep, play.url, play.headers)
                    else { softHeaders[road] = play.headers; race.softFail(road, play.url) }
                } else if (VodParser.looksLikeMediaUrl(episodeUrl)) {
                    // 只有一条线路就不额外探测，直接播（出错时照样走失败态）。
                    if (single || repo.probeMedia(episodeUrl, emptyMap())) onRoadFound(road, ep, episodeUrl, emptyMap())
                    else race.softFail(road, episodeUrl)
                } else sniffPages[road] = episodeUrl
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                lastError = "插件没有给出播放地址（超时）"; race.fail(road)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                lastError = "插件没有给出播放地址（${e.message ?: "未知错误"}）"; race.fail(road)
            }
        }
    } }
    val failOver = {
        val pos = player.currentPosition.coerceAtLeast(0)
        if (pos > 0) repo.recordProgress(req, pos, player.duration.coerceAtLeast(0))
        if (race.dropWinner()) {
            playback.error = null
            player.stop(); player.clearMediaItems()
            resolved = null
            repo.setRoadSilently(req.road, req.episode, pos)
        }
    }
    LaunchedEffect(playback.error, race.winner) { if (playback.error != null && race.winner != null && race.hasMore) failOver() }
    LaunchedEffect(playback.buffering, race.winner) {
        if (playback.buffering && race.winner != null) {
            val at = player.currentPosition
            delay(12_000)
            if (playback.buffering && player.currentPosition == at && race.hasMore) failOver()
        }
    }
    LaunchedEffect(hint) { if (hint != null) { delay(2_600); hint = null } }
    WatchTimeEffect(model, player)
    PlaybackTelemetry("$episodeKey#$attempt", if (spiderSite) "vod_spider" else "vod_cms", site?.api, playback.playing, race.exhausted,
        playback.error?.takeIf { !race.hasMore })
    val currentReq by rememberUpdatedState(req)
    LaunchedEffect(episodeKey) {
        while (true) {
            delay(5_000)
            if (player.isPlaying) repo.recordProgress(currentReq, player.currentPosition, player.duration.coerceAtLeast(0))
        }
    }
    DisposableEffect(episodeKey) {
        onDispose {
            if (player.currentMediaItem != null && player.currentPosition > 0) repo.recordProgress(req, player.currentPosition, player.duration.coerceAtLeast(0))
        }
    }
    val roadEpisodes = req.roads[req.road].episodes
    LaunchedEffect(playback.ended) { if (playback.ended && req.episode + 1 < roadEpisodes.size) repo.switchEpisode(req.episode + 1) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(player) {
        while (true) { position = player.currentPosition; duration = player.duration.takeIf { it > 0 } ?: 0L; delay(500) }
    }
    var buffered by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(position) { buffered = if (duration > 0) player.bufferedPosition.toFloat() / duration else 0f }
    PluginPlayerFrame(
        title = req.item.name,
        subtitle = "${episode.name} · ${site?.name ?: "影视"}",
        player = player,
        playback = playback,
        fullScreen = fullScreen,
        onBack = close,
        modifier = Modifier.testTag("vod_player"),
        hidden = {
            val timeout = roadWebSniffTimeoutMs(race.candidates.size)
            probing.forEach { (road, ep) ->
                val page = sniffPages[road]
                if (page != null) androidx.compose.runtime.key(episodeKey, attempt, road) {
                    VideoSourceSniffer(
                        pageUrl = page,
                        rule = remember(page) { vodSniffRule(if (spiderSite) page else site?.api.orEmpty()) },
                        onFound = { url -> onRoadFound(road, ep, url, emptyMap()) },
                        onTimeout = { if (race.winner == null) race.fail(road) },
                        timeoutMs = timeout,
                    )
                }
            }
        },
        centerOverlay = {
            // d19：全部线路都试过才出失败态；线路自动换，不再放「换线路」按钮。
            when {
                sniffing || resolving -> Unit // d10：转圈由横屏播放器统一画
                sniffError != null -> PlayerCenterMessage(sniffError) {
                    OverlayButton("重试") { attempt++ }
                    OverlayButton("返回详情") { close() }
                }
                playback.error != null && !race.hasMore -> PlayerCenterMessage(playback.error!!) {
                    OverlayButton("重试") { attempt++ }
                    OverlayButton("返回详情") { close() }
                }
                playback.buffering -> Unit
            }
        },
        landscapeOnly = true,
        loading = sniffing || resolving,
        loadingText = if (sniffing) (if (race.switchedFrom != null) "正在切换线路…" else "正在选择最优线路…") else null,
        hint = hint,
        panelVisible = panelOpen,
        onDismissPanel = { panelOpen = false },
        panel = {
            CouiLazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
                animeEpisodeItems(req.roads, req.road, highlight = req.episode,
                    onRoad = { road ->
                        // beta 10：手动换线路前先记下当前进度，新线路的同一集从这里接着播。
                        if (player.currentMediaItem != null && player.currentPosition > 0) repo.recordProgress(req, player.currentPosition, player.duration.coerceAtLeast(0))
                        repo.switchRoad(road)
                    }) { index -> repo.switchEpisode(index); panelOpen = false }
            }
        },
        topActions = {
            IconButton(onClick = { panelOpen = true }, material = false) { Icon(COUIIcons.Playlist, "选集", tint = Color.White) }
            if (req.episode + 1 < roadEpisodes.size) IconButton(onClick = { repo.switchEpisode(req.episode + 1) }, material = false) {
                Icon(COUIIcons.Forward, "下一集", tint = Color.White)
            }
        },
        bottomBar = {
            val shown = dragging?.let { (it * duration).toLong() } ?: position
            PlayerSeekBar(
                value = { dragging ?: if (duration > 0) position.toFloat() / duration else 0f },
                onValueChange = { dragging = it },
                onValueChangeFinished = { dragging?.let { player.seekTo((it * duration).toLong()) }; dragging = null },
                enabled = resolved != null && duration > 0,
                bufferedFraction = { buffered },
            )
            Text("${formatDuration(shown)} / ${formatDuration(duration)}", color = Color.White.copy(alpha = .85f), style = COUITheme.textStyles.bodyXS)
        },
        below = {
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            CouiLazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(top = 12.dp, bottom = 16.dp + navBottom),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item(key = "info") {
                    Column(Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(req.item.name, style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold), color = COUITheme.colorScheme.labelPrimary)
                        Text(listOf(req.roads[req.road].name, episode.name, req.item.metaLine()).filter(String::isNotBlank).joinToString(" · "),
                            style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary)
                    }
                }
                item(key = "episodes") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CinemaSectionHeader("选集", count = roadEpisodes.size)
                        if (req.roads.size > 1) ChipTabRow(tabs = req.roads.map { it.name }, selectedTabIndex = req.road, onTabSelected = repo::switchRoad,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalPadding = 0.dp)
                        androidx.compose.runtime.key(req.road) {
                            CinemaEpisodeStrip(roadEpisodes.map { it.name }, roadEpisodes.map { null }, req.episode, { repo.switchEpisode(it) },
                                tagPrefix = "vod_player_episode")
                        }
                    }
                }
            }
        },
    )
}

/** 网页播放地址嗅探用的「伪规则」：只用到 UA / Referer / 解析方式，其余留空；不含任何站点地址以外的内容。 */
internal fun vodSniffRule(api: String): KazumiRule = KazumiRule(
    api = "", type = "vod", name = "影视", version = "", muliSources = false, useWebview = true, useNativePlayer = true,
    usePost = false, useLegacyParser = false, adBlocker = false, userAgent = "", baseUrl = api, searchUrl = "", searchList = "",
    searchName = "", searchResult = "", chapterRoads = "", chapterResult = "", referer = "", searchMode = "xpath", chapterMode = "xpath",
    antiCrawler = AntiCrawlerConfig(), rawJson = "{}",
)

/** beta 10：起播位置——最新请求里带的进度（自动换线时是切换那一刻），否则按「作品 + 集」查跨源进度表（回退 3 秒）。 */
internal fun vodResume(repo: VodRepository, req: VodPlayRequest, road: Int, ep: Int): Long {
    val latest = repo.play.value ?: req
    latest.resumeMs.takeIf { it > 0 }?.let { return it }
    val e = req.roads.getOrNull(road)?.episodes?.getOrNull(ep) ?: return 0L
    return EpisodeProgress.resumeAt(req.item.name, e.name, req.roads[road].episodes.size)
}
