package com.hongguo.android.plugin

import android.content.Intent
import androidx.compose.ui.res.stringResource
import com.hongguo.android.R
import com.hongguo.android.ui.coui.CouiScreenHost
import com.hongguo.android.ui.coui.topBarGlowFor
import io.github.suqi8.coui.kmp.basic.DropdownImpl
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.ListPopupColumn
import io.github.suqi8.coui.kmp.basic.PopupPositionProvider
import io.github.suqi8.coui.kmp.overlay.OverlayListPopup
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import java.time.LocalDate
import java.time.YearMonth
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.hongguo.android.rememberPlayerPictureInPicture
import com.hongguo.android.pageEngine
import com.hongguo.android.openPageEditor

import io.github.suqi8.coui.kmp.icon.extended.Playlist
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.hongguo.android.ui.couiClickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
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
import com.hongguo.android.DiemuPrefs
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
import com.hongguo.android.DetailTone
import com.hongguo.android.LocalDetailTone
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
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.topAppBarSearchContent
import io.github.suqi8.coui.kmp.basic.topAppBarSearchResults
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.FavoritesFill
import io.github.suqi8.coui.kmp.icon.extended.Copy
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.icon.extended.Recent
import io.github.suqi8.coui.kmp.icon.extended.Image
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.icon.extended.RotateLeft
import io.github.suqi8.coui.kmp.icon.extended.Hide
import io.github.suqi8.coui.kmp.icon.extended.Close
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Back
import io.github.suqi8.coui.kmp.icon.extended.Forward
import io.github.suqi8.coui.kmp.icon.extended.Layers
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.icon.extended.Reset
import io.github.suqi8.coui.kmp.icon.extended.Search
import io.github.suqi8.coui.kmp.icon.extended.ExpandMore
import io.github.suqi8.coui.kmp.icon.extended.Months
import io.github.suqi8.coui.kmp.icon.extended.More
import io.github.suqi8.coui.kmp.icon.extended.Link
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
    // 第三十八轮：取色只跟稳定页（settledPage），滑动过程中不反复切目标 / 取色。
    val tone = cinemaPageTone(slides.getOrNull(pager.settledPage)?.image)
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
    val home by repo.home.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    val rows = ui.items.chunked(3)
    LaunchedEffect(Unit) { if (home.categories.isEmpty()) repo.loadHome() }
    LaunchedEffect(list) {
        snapshotFlow { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 3 }
            .collect { near -> if (near && !repo.category.value.loading && repo.category.value.items.isNotEmpty()) repo.loadMore() }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalPluginSharedKey provides pluginSharedKey(AppTab.VOD_DETAIL)) { CouiPageScaffold(title = ui.category?.name ?: "分类", modifier = Modifier.fillMaxSize().testTag("vod_category"),
        onBack = { model.closePluginPage(AppTab.VOD_CATEGORY) }, wide = isWideWindow()) { scope ->
        CouiLazyColumn(Modifier.fillMaxSize(), state = list,
            contentPadding = scope.contentPadding.mergedWith(PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)).plusNavClearance(),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // 苹果CMS ac=list 动态分类标签（电影 / 剧集 / 综艺 / 动漫…）：点一枚直接切换分类。
            if (home.categories.isNotEmpty()) item(key = "vod_category_tabs") {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState(), flingBehavior = rememberCOUIFlingBehavior()).testTag("vod_category_tabs"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    home.categories.forEach { cat ->
                        val selected = ui.category?.id == cat.id || ui.category?.name == cat.name
                        Text(
                            cat.name,
                            color = if (selected) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelPrimary,
                            style = COUITheme.textStyles.bodyM,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (selected) COUITheme.colorScheme.primary.copy(alpha = 0.16f) else COUITheme.colorScheme.container4)
                                .couiClickable {
                                    if (!selected) { repo.openCategory(cat) }
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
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
    artwork: EpisodeArtwork = EpisodeArtwork(title),
    sourceCovers: List<String> = emptyList(),
    plainPage: Boolean = false,
    /** 追更 / 季状态标签（下集 S2 E5 · 01-08 / 全 3 季 / 每周五更新）。 */
    statusTag: String? = null,
    /** 集卡已看态 / 当前集进度（0..1）。 */
    episodeWatched: (Int) -> Boolean = { false },
    episodeProgress: (Int) -> Float? = { null },
    /** 第 3 波：从头播放（清掉续播点）/ 全季批量标已看（第 4 波双向：true=全标已看 / false=全标未看）。 */
    onPlayFromStart: (() -> Unit)? = null,
    onSetAllWatched: ((Boolean) -> Unit)? = null,
    /** 第 4 波：外部链接小胶囊（TMDB / IMDb，有才显示，点击外跳浏览器）。 */
    externalLinks: List<ExternalLink> = emptyList(),
    /** 第 4 波：追更日历毛玻璃月历卡（＋加入追更 / 是否已加入 / 本月播出日 1=周一..7=周日）。 */
    onAddChase: (() -> Unit)? = null,
    chaseAdded: Boolean = false,
    schedule: DetailSchedule? = null,
    /** 第 4.1 刀：透明剧名 Logo（有且加载成功时不再渲染白色大字标题，消除双重重影）。 */
    logoUrl: String = "",
    /** 第 5 波：右上 ··· 菜单里的「刷新」。 */
    onRefresh: (() -> Unit)? = null,
) {
    // 按剧集取图；缺图只显示集名。
    val episodeCover = rememberEpisodeCovers(artwork, episodes, sourceCovers)
    // 第 5 波（settings-polish）：详情页自适应明暗——整棵子树（含吸顶栏 / 月历 / 根弹窗层的 BottomSheet）
    // 全部从同一套 DetailTone 成对取底色和字色：浅海报 = 柔和浅米底 + 深字；深海报 = 深炭底 + 亮字。
    PosterTintedTheme(coverUrl = image, plainPage = false, forceDark = true) {
        val colors = COUITheme.colorScheme
        val tone = LocalDetailTone.current ?: DetailTone(
            dark = colors.isDark, background = colors.backgroundWithCard, card = colors.cardBackground,
            ink = colors.labelPrimary, inkSecondary = colors.labelSecondary, inkTertiary = colors.labelTertiary, colors = colors,
        )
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
        var allEpisodesOpen by rememberSaveable(title) { mutableStateOf(false) }
        var calendarOpen by rememberSaveable(title) { mutableStateOf(false) }
        var roadOpen by rememberSaveable(title) { mutableStateOf(false) }
        val episodeHeading = if (EpisodeCovers.seasonOf(title) > 1) "第 ${EpisodeCovers.seasonOf(title)} 季" else "选集"
        val notice = com.hongguo.android.LocalAppNotice.current
        CouiScreenHost(
            modifier = modifier.fillMaxSize().background(tone.background).onGloballyPositioned { pageTop[0] = it.positionInWindow().y },
            topBar = {
                DetailTitleBar(title, titleShown, tone, onBack, onRefresh,
                    onChooseRoad = if (roads.size > 1) ({ roadOpen = true }) else null)
            },
        ) {
            // d10：按图片地址重建大图（同一个详情页换了片子时不先闪上一部的海报，录屏 d9 00:51）。
            androidx.compose.runtime.key(image) {
                val request = rememberCrossfadeRequest(image)
                CinemaHeroBackdrop(request, slot, frame, heroTopPx = { heroTop.floatValue }, visible = { list.firstVisibleItemIndex == 0 },
                    contentDescription = title)
            }
            CouiLazyColumn(
                Modifier.fillMaxSize().testTag("plugin_detail"),
                state = list,
                contentPadding = PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                item(key = "hero") {
                    Box(Modifier.fillMaxWidth().height(slot).onGloballyPositioned { heroTop.floatValue = it.positionInWindow().y - pageTop[0] }) {
                        CinemaTitleBlock(title, meta, secondary, statusTag, logoUrl = logoUrl)
                    }
                }
                item(key = "actions") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        CinemaPlayPill(playLabel, onPlay, enabled = playEnabled, loading = playLoading, whitePill = true, modifier = Modifier.testTag("plugin_play"))
                        CinemaActionRow {
                            actions()
                            if (schedule != null) CinemaRoundAction(COUIIcons.Months, "追更日历", onClick = { calendarOpen = true },
                                modifier = Modifier.testTag("detail_calendar_button"))
                            if (onPlayFromStart != null && DetailCapy.fromStartVisible(currentEpisode != null, episodes.size)) CinemaRoundAction(COUIIcons.RotateLeft, "从头播放",
                                onClick = onPlayFromStart, modifier = Modifier.testTag("detail_play_from_start"))
                        }
                    }
                }
                if (!summary.isNullOrBlank()) item(key = "summary") { CinemaSummary(summary, summaryExpanded, { summaryExpanded = !summaryExpanded }) }
                beforeEpisodes()
                if (episodes.isNotEmpty()) item(key = "episodes") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CinemaSectionHeader(episodeHeading, count = episodes.size,
                            onMore = { allEpisodesOpen = true }, modifier = Modifier.testTag("detail_view_all")) {
                            Text("查看全部", style = COUITheme.textStyles.bodyS, color = tone.inkSecondary)
                        }
                        androidx.compose.runtime.key(selectedRoad) {
                            CinemaEpisodeStrip(episodes, episodes.map { null }, currentEpisode, onEpisode, tagPrefix = "plugin_episode",
                                image = episodeCover,
                                watched = episodeWatched, progress = episodeProgress)
                        }
                    }
                }
                extra()
                // 第 4 波：外部链接小胶囊（TMDB / IMDb，有 TMDB ID / IMDb ID 时才显示，点击外跳浏览器）。
                if (externalLinks.isNotEmpty()) item(key = "external_links") {
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState(), flingBehavior = rememberCOUIFlingBehavior())
                        .padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin).testTag("detail_external_links"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        externalLinks.forEach { link ->
                            Row(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                                .border(1.dp, tone.inkTertiary.copy(alpha = .45f), androidx.compose.foundation.shape.RoundedCornerShape(50))
                                .couiClickable { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link.url))) }.onFailure { notice("无法打开链接") } }
                                .padding(horizontal = 12.dp, vertical = 6.dp).testTag("detail_external_${link.label.lowercase()}"),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(COUIIcons.Link, null, tint = tone.inkSecondary, modifier = Modifier.size(14.dp))
                                Text(link.label, style = COUITheme.textStyles.bodyXS, color = tone.ink)
                            }
                        }
                    }
                }
            }
            PluginEpisodeListSheet(
                show = allEpisodesOpen && episodes.isNotEmpty(), title = episodeHeading, episodes = episodes,
                currentEpisode = currentEpisode, watched = episodeWatched, image = episodeCover,
                onPlay = { allEpisodesOpen = false; onEpisode(it) }, onSetAllWatched = onSetAllWatched,
                onDismiss = { allEpisodesOpen = false }, tone = tone,
            )
            if (schedule != null) DetailCalendarSheet(calendarOpen, schedule, title, image, tone,
                onDismiss = { calendarOpen = false }, onAddChase = onAddChase, chaseAdded = chaseAdded)
            OverlayBottomSheet(show = roadOpen && roads.size > 1,
                enablePullUp = false,
                showDragHandle = true, dragHandleColor = tone.inkTertiary, onDismissRequest = { roadOpen = false }) {
                // 根弹层的内置标题继承应用主题，必须和线路行一起在海报主题内绘制。
                COUITheme(colors = tone.colors) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.detail_switch_road), color = tone.ink, style = COUITheme.textStyles.headlineXS,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                        CouiLazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp),
                            state = rememberLazyListState(selectedRoad.coerceIn(0, roads.lastIndex.coerceAtLeast(0)))) {
                            itemsIndexed(roads) { index, name ->
                                BasicComponent(
                                    title = name.ifBlank { stringResource(R.string.detail_road_number, index + 1) },
                                    endActions = {
                                        if (selectedRoad == index) Icon(COUIIcons.Ok, stringResource(R.string.detail_current_road),
                                            tint = tone.colors.primaryText)
                                    },
                                    onClick = { roadOpen = false; if (index != selectedRoad) onRoad(index) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailTitleBar(title: String, titleShown: Boolean, tone: DetailTone, onBack: () -> Unit,
                           onRefresh: (() -> Unit)?, onChooseRoad: (() -> Unit)?) {
    val barAlpha by androidx.compose.animation.core.animateFloatAsState(if (titleShown) 1f else 0f, AppMotion.fadeSpec(), label = "pluginBar")
    val context = LocalContext.current
    val notice = com.hongguo.android.LocalAppNotice.current
    var menu by remember(title) { mutableStateOf(false) }
    val entries = buildList {
        if (onChooseRoad != null) add(DropdownItem(
            text = stringResource(R.string.detail_switch_road), icon = { Icon(COUIIcons.Layers, null, it) }, onClick = onChooseRoad,
        ))
        if (onRefresh != null) add(DropdownItem(
            text = stringResource(R.string.detail_refresh_source), icon = { Icon(COUIIcons.Refresh, null, it) }, onClick = onRefresh,
        ))
        if (title.isNotBlank()) add(DropdownItem(
            text = stringResource(R.string.detail_copy_title), icon = { Icon(COUIIcons.Copy, null, it) },
            onClick = {
                runCatching {
                    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java) ?: error("clipboard unavailable")
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText(context.getString(R.string.detail_copy_title), title))
                }.onFailure { notice(context.getString(R.string.detail_copy_failed)) }
            },
        ))
    }
    Box(Modifier.fillMaxWidth()) {
        val fadeDistance = with(LocalDensity.current) { 30.dp.toPx() }
        val glow = topBarGlowFor({ barAlpha * fadeDistance })
        if (glow != null) glow() else Box(Modifier.matchParentSize().graphicsLayer { alpha = barAlpha }
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(
                tone.background.copy(alpha = .98f), tone.background.copy(alpha = .94f), tone.background.copy(alpha = .78f), tone.background.copy(alpha = 0f)))))
        Row(Modifier.fillMaxWidth().statusBarsPadding().height(52.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            com.hongguo.android.ui.coui.CouiBackButton(onClick = onBack, modifier = Modifier.testTag("plugin_back"))
            Text(title, color = tone.ink, style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.Bold), maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp).graphicsLayer { alpha = barAlpha })
            if (entries.isNotEmpty()) Box {
                // 海报上的按钮用主题底色保证对比度，避免按钮和菜单各自再画一圈发光描边。
                IconButton(
                    onClick = { menu = true }, modifier = Modifier.testTag("detail_more"),
                    material = false, backgroundColor = tone.background.copy(alpha = .65f),
                ) {
                    Icon(COUIIcons.More, stringResource(R.string.detail_more_actions), tint = tone.ink, modifier = Modifier.size(22.dp))
                }
                OverlayListPopup(
                    show = menu, alignment = PopupPositionProvider.Align.TopEnd,
                    popupModifier = Modifier.testTag("detail_more_menu"), onDismissRequest = { menu = false },
                    materialEffect = false, // 仅关边缘光和聚光，保留菜单背景模糊及弹出动画。
                ) {
                    COUITheme(colors = tone.colors) {
                        ListPopupColumn {
                            // COUI 从直接子项读取手势信息，不能再给 DropdownImpl 外包测试标签 Box。
                            entries.forEachIndexed { index, entry ->
                                DropdownImpl(
                                    item = entry, optionSize = entries.size, reserveIconSlot = true,
                                    isSelected = false, index = index,
                                    onSelectedIndexChange = { menu = false; entry.onClick?.invoke() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 月历只标明来源中有日期的剧集；星期提示不保证未来每周都更新。 */
@Composable
private fun DetailCalendarSheet(show: Boolean, schedule: DetailSchedule, title: String, image: String,
                                tone: DetailTone, onDismiss: () -> Unit, onAddChase: (() -> Unit)?, chaseAdded: Boolean) {
    val context = LocalContext.current.applicationContext
    var dates by remember(schedule) { mutableStateOf<List<Airing>?>(null) }
    var partial by remember(schedule) { mutableStateOf(false) }
    var failed by remember(schedule) { mutableStateOf(false) }
    var attempt by remember(schedule) { mutableIntStateOf(0) }
    LaunchedEffect(show, schedule, attempt) {
        val id = schedule.bangumiId ?: return@LaunchedEffect
        if (!show || dates != null) return@LaunchedEffect
        failed = false
        try {
            val (rows, trimmed) = kotlinx.coroutines.runInterruptible(kotlinx.coroutines.Dispatchers.IO) {
                val http = PluginRepository.get(context).http
                fun page(offset: Int): String {
                    val request = okhttp3.Request.Builder()
                        .url("https://api.bgm.tv/v0/episodes?subject_id=$id&type=0&limit=100&offset=$offset")
                        .header("User-Agent", BangumiClient.UserAgent).build()
                    return http.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) throw java.io.IOException("HTTP ${response.code}")
                        response.body?.string().orEmpty()
                    }
                }
                val first = page(0)
                val total = org.json.JSONObject(first).optInt("total")
                // 长篇只补最新一页，避免为了看日历拉取全部历史。
                val latest = if (total > 100) DetailSchedule.episodes(page(total - 100)) else emptyList()
                (DetailSchedule.episodes(first) + latest).distinct().sortedBy { it.date } to (total > 200)
            }
            dates = rows
            partial = trimmed
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    OverlayBottomSheet(show = show, onDismissRequest = onDismiss, showDragHandle = true,
        enablePullUp = false,
        dragHandleColor = tone.inkTertiary) {
        COUITheme(colors = tone.colors) {
            val today = LocalDate.now()
            val entries = remember(schedule, dates) {
                val rows = dates.orEmpty()
                (rows + listOfNotNull(schedule.known?.takeUnless { premiere -> rows.any { it.date == premiere.date } })).sortedBy { it.date }
            }
            val months = remember(entries) { entries.map { YearMonth.from(it.date) }.distinct() }
            val next = entries.firstOrNull { it.date >= today } ?: entries.lastOrNull()
            var monthIndex by remember(months) { mutableIntStateOf(next?.let { months.indexOf(YearMonth.from(it.date)) } ?: 0) }
            val month = months.getOrNull(monthIndex)
            val monthEntries = remember(month, entries) { entries.filter { YearMonth.from(it.date) == month } }
            CouiLazyColumn(Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * .75f).dp)
                .testTag("detail_calendar_card"), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val posterReq = rememberCrossfadeRequest(image)
                        if (posterReq != null) coil.compose.AsyncImage(posterReq, null, Modifier.width(44.dp).height(62.dp).clip(RoundedCornerShape(8.dp)),
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(title, color = tone.ink, style = COUITheme.textStyles.headlineXS, maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            val note = if (schedule.weekday in 1..7) " · 周${"一二三四五六日"[schedule.weekday - 1]}放送" else ""
                            Text("${schedule.provider} · 播出日程$note", color = tone.inkSecondary, style = COUITheme.textStyles.bodyS)
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.testTag("calendar_close")) {
                            Icon(COUIIcons.Close, "关闭", tint = tone.ink, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                if (failed) item {
                    Button(onClick = { attempt++ }) { Text("日程加载失败，点击重试") }
                } else if (schedule.bangumiId != null && dates == null) item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp)
                        Text("正在获取播出日程…", color = tone.inkSecondary, style = COUITheme.textStyles.bodyS)
                    }
                } else if (entries.isEmpty()) item {
                    Text("暂未公布分集播出日期", color = tone.inkSecondary, style = COUITheme.textStyles.bodyM)
                }
                if (partial) item {
                    Text("长篇作品仅显示最早和最近各 100 集的已公布日程", color = tone.inkSecondary, style = COUITheme.textStyles.bodyS)
                }
                if (month != null) {
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("${month.year} 年 ${month.monthValue} 月", Modifier.weight(1f), style = COUITheme.textStyles.bodyL, color = tone.ink)
                            if (months.size > 1) {
                                IconButton(onClick = { monthIndex = (monthIndex - 1).coerceAtLeast(0) }, enabled = monthIndex > 0) { Icon(COUIIcons.Back, "上一个播出月") }
                                IconButton(onClick = { monthIndex = (monthIndex + 1).coerceAtMost(months.lastIndex) }, enabled = monthIndex < months.lastIndex) { Icon(COUIIcons.Forward, "下一个播出月") }
                            }
                        }
                    }
                    item { DetailMonthGrid(month, today, monthEntries, tone) }
                    itemsIndexed(monthEntries) { _, entry ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("${entry.date.dayOfMonth} 日 · 周${"一二三四五六日"[entry.date.dayOfWeek.value - 1]}",
                                color = tone.inkSecondary, style = COUITheme.textStyles.bodyS)
                            Text(entry.label, Modifier.weight(1f), color = tone.ink, style = COUITheme.textStyles.bodyM)
                            Text(entry.status(today), color = if (entry.date < today) tone.inkSecondary else tone.colors.primaryText,
                                style = COUITheme.textStyles.bodyS)
                        }
                    }
                }
                if (onAddChase != null) item {
                    if (chaseAdded) Text("已加入追更", style = COUITheme.textStyles.bodyM, color = tone.colors.success)
                    else Button(onClick = onAddChase, modifier = Modifier.fillMaxWidth().testTag("calendar_add_chase")) { Text("加入追更") }
                }
            }
        }
    }
}

/** 日期格只做概览，同日多集在下方逐条列出。 */
@Composable
private fun DetailMonthGrid(month: YearMonth, today: LocalDate, entries: List<Airing>, tone: DetailTone) {
    val airDays = remember(entries) { entries.map { it.date.dayOfMonth }.toSet() }
    val weeks = remember(month, today) {
        DetailCapy.calendarCells(month.year, month.monthValue, today).chunked(7).filter { week -> week.any { it.inMonth } }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            "一二三四五六日".forEach { day ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(day.toString(), style = COUITheme.textStyles.bodyXS, color = tone.inkSecondary)
                }
            }
        }
        weeks.forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { cell ->
                    Box(Modifier.weight(1f).height(34.dp), contentAlignment = Alignment.Center) {
                        if (cell.inMonth) {
                            val airing = cell.day in airDays
                            val circle = androidx.compose.foundation.shape.CircleShape
                            val marker = if (airing) Modifier.background(tone.colors.primaryText.copy(alpha = .18f), circle) else Modifier
                            Box(marker.size(32.dp).then(if (cell.today) Modifier.border(1.dp, tone.inkSecondary, circle) else Modifier),
                                contentAlignment = Alignment.Center) {
                                Text(cell.day.toString(), style = COUITheme.textStyles.bodyS,
                                    color = if (airing) tone.colors.primaryText else tone.ink,
                                    fontWeight = if (airing) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 全季剧集列表和双向已看标记，使用详情页配色及 COUI 自带的弹层材质。 */
@Composable
private fun PluginEpisodeListSheet(
    show: Boolean,
    title: String,
    episodes: List<String>,
    currentEpisode: Int?,
    watched: (Int) -> Boolean,
    image: (Int) -> String?,
    onPlay: (Int) -> Unit,
    onSetAllWatched: ((Boolean) -> Unit)?,
    onDismiss: () -> Unit,
    tone: DetailTone,
) {
    val green = tone.colors.success
    OverlayBottomSheet(
        enablePullUp = false,
        show = show,
        onDismissRequest = onDismiss,
        dragHandleColor = tone.inkTertiary,
        showDragHandle = true,
    ) {
        COUITheme(colors = tone.colors) {
            val flags = episodes.indices.map { watched(it) }
            val allWatched = BatchWatched.isAll(flags)
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("plugin_episode_all")) {
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, color = tone.ink, style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("episode_all_close")) {
                        Icon(COUIIcons.Close, "关闭", tint = tone.inkSecondary)
                    }
                }
                if (onSetAllWatched != null) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Button(
                        onClick = { onSetAllWatched(BatchWatched.nextAllWatched(flags)) },
                        colors = ButtonDefaults.buttonColors(
                            color = if (allWatched) green.copy(alpha = .18f) else tone.card,
                            contentColor = if (allWatched) green else tone.ink),
                        cornerRadius = 14.dp, minWidth = 0.dp, minHeight = 36.dp,
                        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("detail_mark_all_watched"),
                    ) {
                        if (allWatched) Icon(COUIIcons.Ok, null, tint = green, modifier = Modifier.size(16.dp))
                        Text(BatchWatched.label(flags), style = COUITheme.textStyles.bodyS, color = if (allWatched) green else tone.ink)
                    }
                }
                CouiLazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 520.dp),
                    state = rememberLazyListState((currentEpisode ?: 0).coerceIn(0, episodes.lastIndex.coerceAtLeast(0))),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    itemsIndexed(episodes) { index, label ->
                        val request = rememberCrossfadeRequest(image(index).orEmpty())
                        Row(
                            Modifier.fillMaxWidth().couiClickable { onPlay(index) }.testTag("plugin_episode_all_$index"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(Modifier.width(112.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(tone.card)) {
                                Icon(COUIIcons.Play, null, Modifier.align(Alignment.Center).size(20.dp), tint = tone.inkSecondary)
                                if (request != null) coil.compose.AsyncImage(request, null, Modifier.fillMaxSize(),
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                if (watched(index)) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp)
                                    .clip(androidx.compose.foundation.shape.CircleShape).background(green), contentAlignment = Alignment.Center) {
                                    Icon(COUIIcons.Ok, "已看", tint = Color.White, modifier = Modifier.size(13.dp))
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(label, style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.SemiBold), color = tone.ink,
                                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                if (watched(index)) Text("已看", style = COUITheme.textStyles.bodyXS, color = tone.inkSecondary)
                            }
                            if (index == currentEpisode && !watched(index)) Icon(COUIIcons.Play, "正在看", tint = tone.colors.primaryText, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun VodDetailScreen(model: HongguoViewModel) {
    val context = LocalContext.current
    val repo = remember(context) { VodRepository.get(context) }
    val ui by repo.detail.collectAsStateWithLifecycle()
    val history by repo.history.collectAsStateWithLifecycle()
    val health by VodHealthManager.records.collectAsStateWithLifecycle()
    val item = ui.item
    if (item == null) { Box(Modifier.fillMaxSize()) { PromptText("没有打开的影片") }; return }
    val entry = history.firstOrNull { it.id == item.key }
    val road = ui.road.coerceIn(0, (item.roads.size - 1).coerceAtLeast(0))
    val episodes = item.roads.getOrNull(road)?.episodes.orEmpty()
    val current = entry?.takeIf { it.road == road && it.episode in episodes.indices }?.episode
    val resumeMs = entry?.takeIf { it.road == road }?.positionMs ?: 0L
    val progress = entry?.takeIf { it.road == road && it.durationMs > 0 }?.let { (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) }
    val play = { ep: Int -> repo.playVod(item, road, ep); model.selectTab(AppTab.VOD_PLAYER) }
    val favKey = item.key
    var favorite by remember(favKey) { mutableStateOf(PluginDetailPrefs.isFavorite(context, favKey)) }
    var watched by remember(favKey) { mutableStateOf(PluginDetailPrefs.isWatched(context, favKey)) }
    var allUnwatched by remember(favKey) { mutableStateOf(false) }
    val healthRecord = health[item.siteId]
    val siteName = repo.siteOf(item.siteId)?.name ?: "接口"
    PluginCinemaDetail(
        title = item.name,
        image = item.pic,
        meta = listOf(item.year, item.area, item.typeName, item.score.takeIf { it.isNotBlank() }?.let { "评分 $it" }.orEmpty()),
        secondary = listOf(item.remarks, item.director.takeIf { it.isNotBlank() }?.let { "导演 $it" }.orEmpty()).filter(String::isNotBlank).joinToString(" · "),
        playLabel = DetailCapy.playLabel(episodes.size, current, resumeMs, ui.loading, ui.error.takeIf { episodes.isEmpty() }, EpisodeCovers.seasonOf(item.name)),
        playEnabled = episodes.isNotEmpty(),
        playLoading = ui.loading,
        onPlay = { play((current ?: 0).coerceIn(0, (episodes.size - 1).coerceAtLeast(0))) },
        onBack = { model.closePluginPage(AppTab.VOD_DETAIL) },
        summary = item.content.ifBlank { null },
        roads = item.roads.map { it.name },
        selectedRoad = road,
        onRoad = repo::selectRoad,
        episodes = episodes.map { it.name },
        sourceCovers = episodes.map { it.cover },
        currentEpisode = current,
        onEpisode = { play(it) },
        episodeWatched = { i -> watched || DetailCapy.episodeState(i, current, if (i == current) progress else null, current, markedAllWatched = watched, markedAllUnwatched = allUnwatched).watched },
        episodeProgress = { i -> if (i == current) progress else null },
        onPlayFromStart = { repo.playVod(item, road, 0, fromStart = true); model.selectTab(AppTab.VOD_PLAYER) },
        onSetAllWatched = { all ->
            if (all) { allUnwatched = false; watched = PluginDetailPrefs.markWatched(context, favKey, true) }
            else { watched = false; allUnwatched = true; PluginDetailPrefs.markWatched(context, favKey, false) }
        },
        modifier = Modifier.testTag("vod_detail"),
        artwork = EpisodeArtwork(item.name, item.year),
        // d16：聚合资源里同一作品命中多个接口时，「播放源」列出全部，可切换（同动漫详情的源卡）。
        beforeEpisodes = {
            if (ui.sources.size > 1) item(key = "vod_sources") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CinemaSectionHeader("播放源", count = ui.sources.size)
                    CinemaRow(ui.sources, key = { "vsrc_${it.key}" }) { _, alt ->
                        val selected = alt.key == item.key
                        com.hongguo.android.ui.DiemuCard(
                            onClick = if (selected) null else ({ repo.switchSource(alt) }),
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
        onRefresh = if (ui.loading || repo.siteOf(item.siteId) == null) null else ({ repo.openVod(item, road, ui.sources) }),
        actions = {
            CinemaRoundAction(if (favorite) COUIIcons.FavoritesFill else COUIIcons.Favorites, if (favorite) "已收藏" else "收藏",
                active = favorite,
                onClick = {
                    favorite = PluginDetailPrefs.toggleFavorite(context, PluginFavorite(favKey, "vod", item.name, item.pic,
                        siteId = item.siteId, vodId = item.id))
                },
                modifier = Modifier.testTag("detail_favorite"))
            CinemaRoundAction(COUIIcons.Ok, if (watched) "已观看" else "标为已看",
                active = watched, onClick = { watched = PluginDetailPrefs.toggleWatched(context, favKey); allUnwatched = !watched },
                modifier = Modifier.testTag("detail_watched"))
        },
        extra = {
            item(key = "resource") {
                DetailResourceLine(siteName,
                    DetailCapy.resourceStatus(healthRecord?.abnormal == true, healthRecord?.lastOk == true,
                        healthRecord?.avgLatencyMs ?: 0L, healthRecord?.checked == true))
            }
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
    val plugin = remember(context) { PluginRepository.get(context) }
    val request by repo.play.collectAsStateWithLifecycle()
    // 播放器 Phase 2：动漫超清锐化（设置 → 播放里开关；影视与动漫播放器共用，默认关）。
    val sharpen = remember(context) { PluginPlayerPrefs.readSharpen(context) }
    // 第 3 波：优先软解开关（rememberPluginPlayer 内部读）+ 夜间音量。
    val (player, playback) = rememberPluginPlayer(sharpen = sharpen)
    val nightVolume = remember(context) { PluginPlayerPrefs.readNightVolume(context) }
    LaunchedEffect(nightVolume) { player.volume = PluginNightVolume.effectiveVolume(nightVolume) }
    // 播放器 Phase 2：系统画中画（自动进入开关 + 顶栏 PiP 按钮）。
    val autoPip = rememberPluginAutoPip(model)
    val fullScreen = rememberFullScreenController(forceLandscape = true)
    val close = { fullScreen.exitToPortraitThen { model.closePluginPage(AppTab.VOD_PLAYER) } }
    val req = request
    val episode = req?.roads?.getOrNull(req.road)?.episodes?.getOrNull(req.episode)
    if (req != null && episode != null) EpisodeFrameCapture(player, req.artwork, episode.name, req.item.name)
    if (req == null || episode == null) { Box(Modifier.fillMaxSize()) { PromptText("没有正在播放的影片") }; return }
    val site = repo.siteOf(req.item.siteId)
    // d17：jar 爬虫站点的选集地址是插件自己的 id，先问插件要真实地址（parse = 1 时是网页，再交给嗅探）。
    val spiderSite = site?.isSpider == true
    // d19：以「这次播放请求」为键；同一集在几条线路上并发解析（直链做首分片探测、爬虫问插件、网页嗅探），
    // 先拿到「能真的播」的地址的线路胜出；出错 / 卡死自动换下一条。见 RoadRace.kt / StreamProbe.kt。
    val episodeKey = "${req.item.key}#${req.token}"
    var attempt by remember { mutableIntStateOf(0) }
    var panelOpen by remember { mutableStateOf(false) }
    val memoryKey = "v:" + req.item.key
    val race = remember(episodeKey, attempt) {
        RoadRace(roadCandidates(req.roads, req.road, req.episode, RoadMemory.get(context, memoryKey, req.roads), req.pinned))
    }
    // 需要网页嗅探的线路 → 嗅探页地址（直链 / 插件直接给地址的线路不进这里）。
    val sniffPages = remember(episodeKey, attempt) { androidx.compose.runtime.mutableStateMapOf<Int, String>() }
    var lastError by remember(episodeKey, attempt) { mutableStateOf<String?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    val sniffing = race.winner == null && !race.exhausted
    val resolving = false
    val single = race.candidates.size <= 1
    val sniffError = if (race.exhausted) (lastError ?: if (race.candidates.size > 1) "所有线路都没有解析到视频地址" else "没有解析到视频地址") else null
    val roadName = { r: Int -> req.roads.getOrNull(r)?.name ?: "线路${r + 1}" }
    // 播放器重做包：插件播放器自己的倍速（只由倍速菜单改，长按 2.0× 是临时的）、手势设置、下一集预加载开关。
    // 第 3 波：每部作品记住倍速 / 画面比例；睡眠定时；外挂字幕（.srt/.vtt/.ass）。
    val workName = req.item.name
    val speedState = remember(context, workName) { PluginSpeedState(PluginPlayerPrefs.readSpeed(context, workName)) { PluginPlayerPrefs.writeSpeed(context, workName, it) } }
    val aspectState = remember(context, workName) { PluginAspectState(PluginPlayerPrefs.readAspect(context, workName)) { PluginPlayerPrefs.writeAspect(context, workName, it) } }
    val gestureSettings = rememberPluginGestureSettings(model)
    val preloadNext = rememberPluginPreloadNext(model)
    val autoPlayNext = rememberPluginAutoPlayNext(model)
    val backgroundAudio = rememberPluginBackgroundPlayback(model)
    val subtitleStyle = remember(context) { PluginPlayerPrefs.readSubtitleStyle(context) }
    var subtitle by remember(context, workName) { mutableStateOf(PluginPlayerPrefs.readSubtitle(context, workName)) }
    val latestSubtitle by rememberUpdatedState(subtitle)
    val sleepTimer = rememberPluginSleepTimer(player) { hint = it }
    val pip = rememberPlayerPictureInPicture(
        autoEnterEnabled = autoPip && race.winner != null && !panelOpen,
        playing = playback.playing,
        videoWidth = playback.videoWidth,
        videoHeight = playback.videoHeight,
        onTogglePlay = { if (player.isPlaying) player.pause() else player.play() },
    )
    val appNotice = com.hongguo.android.LocalAppNotice.current
    val enterPip: () -> Unit = { if (!pip.enter()) appNotice("当前无法进入画中画") }
    val activeRace by rememberUpdatedState(race)
    // 第 3 波：当前起播媒体（选 / 清外挂字幕时按当前进度重开）；截当前视频帧存相册。
    var currentMedia by remember(episodeKey) { mutableStateOf<PluginCurrentMedia?>(null) }
    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            PluginSubtitles.takePermission(context, uri)
            val name = PluginSubtitles.displayName(context, uri)
            val format = PluginSubtitleFormat.fromFileName(name)
            if (format == null) appNotice("只支持 .srt / .vtt / .ass 字幕")
            else {
                val sub = PluginSubtitle(uri.toString(), format, name)
                subtitle = sub; PluginPlayerPrefs.writeSubtitle(context, workName, sub)
                currentMedia?.let { m -> player.playUrl(context, m.url, m.userAgent, m.referer, player.currentPosition.coerceAtLeast(0), m.headers, listOf(sub), startPlaying = player.playWhenReady) }
            }
        }
    }
    // 真正起播：线路胜出后记下线路记忆 / 优选项，按「作品 + 集」续播规则（换线 / 换源回退 3 秒）起播。
    // [alreadyWon] = 这条路是 promoteUnverified 已经判胜出的（它自己已把 winner 设好，不能再调 win）。
    val playResolved: (Int, Int, String, Map<String, String>, Boolean) -> Unit = { road, ep, url, headers, alreadyWon ->
        if (alreadyWon || race.win(road)) {
            race.switchedFrom?.let { hint = "已自动切换至${roadName(road)}" }
            val resume = vodResume(repo, req, road, ep)
            if (road != req.road || ep != req.episode) repo.setRoadSilently(road, ep, resume)
            RoadMemory.put(context, memoryKey, req.roads[road].name)
            // beta 11：这个源真的播通了，记下 (作品 -> 源)，下次搜索 / 详情优先展示它。
            PreferredSources.remember(req.item.name, "v:${req.item.siteId}")
            currentMedia = PluginCurrentMedia(url, "", "", headers)
            player.playUrl(context, url, "", "", resume, headers, subtitles = listOfNotNull(latestSubtitle))
        }
    }
    // 首分片探测（多线路才做；只有一条线路直接播）：m3u8 验 #EXTM3U 文本 + 首个媒体分片 / 子播放列表可达，
    // 直链验 2xx 且不是网页 / 坏播放列表。通不过的线路记 unverified（CDN 对探测请求回 403 但播放器带 UA 能放的情况保留），
    // 等别的线路都没胜出时试播。
    val softHeaders = remember(episodeKey, attempt) { androidx.compose.runtime.mutableStateMapOf<Int, Map<String, String>>() }
    // 第 3 波（真机反馈「减少死等黑屏」）：任一线路解析出地址立即起播，其余线路后台继续解析备选。
    val submitResolved: (Int, Int, String, Map<String, String>, Boolean) -> Unit = { road, ep, url, headers, _ ->
        playResolved(road, ep, url, headers, false)
    }
    LaunchedEffect(episodeKey, attempt) {
        playback.error = null
        player.stop()
        player.clearMediaItems()
    }
    // 上一集稳定播放时已经预取这一集：直接用它起播，不再重新竞速（仍按同一套续播规则）。
    LaunchedEffect(episodeKey, attempt) {
        if (attempt > 0) return@LaunchedEffect
        val epName = req.roads.getOrNull(req.road)?.episodes?.getOrNull(req.episode)?.name ?: return@LaunchedEffect
        val count = req.roads.getOrNull(req.road)?.episodes?.size ?: 1
        val hit = PluginPrefetch.take(req.item.name, epName, count) ?: return@LaunchedEffect
        val spot = race.candidates.firstOrNull { it.first == hit.road } ?: return@LaunchedEffect
        val ep = spot.second
        if (episodeMatchKey(req.roads.getOrNull(hit.road)?.episodes?.getOrNull(ep)?.name.orEmpty()) != episodeMatchKey(epName)) return@LaunchedEffect
        playResolved(hit.road, ep, hit.url, hit.headers, false)
    }
    // d21：预检没过的线路先记下（不少 CDN 对探测请求回 403，但播放器带上 UA 能放）；别的线路都没胜出时直接拿它试播。
    val probingNow = race.probing()
    LaunchedEffect(probingNow.isEmpty(), race.winner, race.unverified) {
        if (probingNow.isEmpty() && race.winner == null) race.promoteUnverified()?.let { (road, url) ->
            val ep = race.candidates.firstOrNull { it.first == road }?.second ?: req.episode
            playResolved(road, ep, url, softHeaders[road].orEmpty(), true)
        }
    }
    // 2027-01-01 紧急修复（进播放器黑屏转圈）：预检没过 / 超时的直链（如 CDN 对 Range 回 403/405 或大列表加载慢）
    // 不再等其余线路的网页嗅探慢慢跑完（最长 14 秒）：记下未验证地址后短暂宽限，仍没人胜出就直接让 ExoPlayer 试播。
    LaunchedEffect(race.winner, race.unverified) {
        if (race.winner == null && race.unverified.isNotEmpty()) {
            delay(220)
            if (race.winner == null) race.promoteUnverified(force = true)?.let { (road, url) ->
                val ep = race.candidates.firstOrNull { it.first == road }?.second ?: req.episode
                playResolved(road, ep, url, softHeaders[road].orEmpty(), true)
            }
        }
    }
    // 每条正在竞速的线路各解析一次（以线路为键，胜出 / 失败后不再重跑）。
    val probing = probingNow
    probing.forEach { (road, ep) -> androidx.compose.runtime.key(road) {
        LaunchedEffect(episodeKey, attempt, road) {
            val episodeUrl = req.roads.getOrNull(road)?.episodes?.getOrNull(ep)?.url ?: run { race.fail(road); return@LaunchedEffect }
            try {
                if (spiderSite) {
                    val play = kotlinx.coroutines.withTimeout(roadWebSniffTimeoutMs(race.candidates.size)) { repo.resolveSpiderPlay(req.item, road, ep) }
                    if (play.parse) sniffPages[road] = play.url
                    else playResolved(road, ep, play.url, play.headers, false)
                } else if (VodParser.looksLikeMediaUrl(episodeUrl)) {
                    // 第 3 波：直链立即起播，不再等首分片探测；出错 / 卡顿由 failOver 自动换下一条。
                    playResolved(road, ep, episodeUrl, emptyMap(), false)
                } else sniffPages[road] = episodeUrl
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                lastError = "插件没有给出播放地址（超时）"; race.fail(road)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                lastError = "插件没有给出播放地址（${e.message ?: "未知错误"}）"; race.fail(road)
            }
        }
    } }
    // 播中失败（播放器报错：HTTP 403 / 404 / 断连等）或连续卡顿（8 秒没前进）：自动切下一条线路，
    // 严格从 (当前位置 − 3 秒) 续播；观看记录仍按当前真实位置 pos 记（不回退记录）。
    val failOver = {
        val pos = player.currentPosition.coerceAtLeast(0)
        if (pos > 0) repo.recordProgress(req, pos, player.duration.coerceAtLeast(0))
        if (race.dropWinner()) {
            playback.error = null
            player.stop(); player.clearMediaItems()
            repo.setRoadSilently(req.road, req.episode, failoverResumeMs(pos))
        }
    }
    LaunchedEffect(playback.error, race.winner) { if (playback.error != null && race.winner != null && race.hasMore) failOver() }
    LaunchedEffect(playback.buffering, race.winner) {
        if (playback.buffering && race.winner != null) {
            val at = player.currentPosition
            delay(PluginStallFailoverMs)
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
    val hasNextEpisode = req.episode + 1 < roadEpisodes.size
    // 第 4 波：底部无边框选集剧照带的每集封面（拿不到显示集名占位）。
    val episodeCovers = rememberEpisodeCovers(req.artwork, roadEpisodes.map { it.name }, roadEpisodes.map { it.cover })
    // 第 3 波：自动连播 + 片尾 5 秒倒计时（可取消 / 立即下一集）；「播完本集」睡眠定时优先，本集播完直接暂停。
    var nextCountdown by remember(episodeKey) { mutableStateOf<Int?>(null) }
    var autoNextCancelled by remember(episodeKey) { mutableStateOf(false) }
    LaunchedEffect(episodeKey, playback.ended, hasNextEpisode, autoPlayNext, sleepTimer.option, sniffing) {
        nextCountdown = null
        if (sniffing || race.winner == null) return@LaunchedEffect
        if (playback.ended && sleepTimer.blocksAutoAdvance) {
            // 清空定时会重启这个 effect；先阻止同一集的自动连播。
            autoNextCancelled = true
            player.pause(); sleepTimer.clear(); hint = "本集播完，已暂停"
            return@LaunchedEffect
        }
        if (!PluginAutoNext.shouldCountdown(playback.ended, hasNextEpisode, autoPlayNext, autoNextCancelled, sleepTimer.blocksAutoAdvance)) return@LaunchedEffect
        nextCountdown = PluginAutoNext.Seconds
        while ((nextCountdown ?: 0) > 0) {
            delay(1_000)
            val remaining = nextCountdown ?: return@LaunchedEffect
            nextCountdown = remaining - 1
        }
        nextCountdown = null
        if (!autoNextCancelled) repo.switchEpisode(req.episode + 1)
    }
    PluginBackgroundAudioEffect(backgroundAudio, req.item.name, "${episode.name} · ${site?.name ?: "影视"}", playback.playing,
        hasPrev = req.episode > 0, hasNext = hasNextEpisode,
        onTogglePlay = { if (player.isPlaying) player.pause() else player.play() },
        onPrev = { if (req.episode > 0) repo.switchEpisode(req.episode - 1) },
        onNext = { if (hasNextEpisode) repo.switchEpisode(req.episode + 1) },
        onStop = { player.pause(); close() })
    // 切集预取（起播预缓冲的后半段）：当前集稳定播放并存在下一集时，异步用多线路首分片竞速解析下一集的直链，
    // 只探测首分片（不下载整段、不阻塞当前播放）；尊重「下一集预加载」开关。网页嗅探 / 爬虫站不预取（要开 WebView / 问插件，费流量）。
    var prefetchAttempted by remember(episodeKey, attempt) { mutableStateOf(false) }
    val nextEpisode = req.roads.getOrNull(req.road)?.episodes?.getOrNull(req.episode + 1)
    LaunchedEffect(episodeKey, attempt, playback.playing, playback.buffering, preloadNext, race.winner) {
        if (!preloadNext || prefetchAttempted || nextEpisode == null) return@LaunchedEffect
        if (!playback.playing || playback.buffering || race.winner == null) return@LaunchedEffect
        delay(PluginPrefetch.DelayMs)
        if (!playback.playing || playback.buffering) return@LaunchedEffect
        prefetchAttempted = true
        val count = roadEpisodes.size
        if (PluginPrefetch.peek(req.item.name, nextEpisode.name, count) != null) return@LaunchedEffect
        val nextIndex = req.episode + 1
        val order = roadCandidates(req.roads, req.road, nextIndex, RoadMemory.get(context, memoryKey, req.roads), false)
        val targets = if (spiderSite) emptyList() else order.mapNotNull { (r, e) ->
            val u = req.roads.getOrNull(r)?.episodes?.getOrNull(e)?.url ?: return@mapNotNull null
            if (!VodParser.looksLikeMediaUrl(u)) return@mapNotNull null
            ProbeTarget(r, u)
        }.take(StreamProbeParallel)
        if (targets.isEmpty()) return@LaunchedEffect
        when (val outcome = raceProbeTargets(targets, probe = { StreamProbe.probe(plugin.http, it.url, it.headers) })) {
            is ProbeRaceOutcome.Won -> {
                val ep = order.firstOrNull { it.first == outcome.target.key }?.second ?: nextIndex
                PluginPrefetch.put(req.item.name, nextEpisode.name, count,
                    PrefetchedEpisode(outcome.target.key, ep, outcome.target.url, outcome.target.headers))
            }
            is ProbeRaceOutcome.Lost -> Unit
        }
    }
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
                        onFound = { url -> submitResolved(road, ep, url, emptyMap(), false) },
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
        onOpenPanel = { panelOpen = true },
        onNext = if (req.episode + 1 < roadEpisodes.size) ({ repo.switchEpisode(req.episode + 1) }) else null,
        roads = req.roads.map { it.name },
        selectedRoad = req.road,
        onSelectRoad = { road -> switchRoadKeepingProgress(repo, player, req, road) },
        speedState = speedState,
        gestureSettings = gestureSettings,
        episodes = roadEpisodes.map { it.name },
        currentEpisode = req.episode,
        onSelectEpisode = { repo.switchEpisode(it); panelOpen = false },
        episodeImage = episodeCovers,
        pipSupported = pip.supported && race.winner != null && !panelOpen,
        onEnterPiP = enterPip,
        aspectState = aspectState,
        subtitleStyle = subtitleStyle,
        subtitleLabel = subtitle?.name,
        onPickSubtitle = { subtitlePicker.launch(arrayOf("*/*")) },
        onClearSubtitle = {
            subtitle = null; PluginPlayerPrefs.writeSubtitle(context, workName, null)
            currentMedia?.let { m -> player.playUrl(context, m.url, m.userAgent, m.referer, player.currentPosition.coerceAtLeast(0), m.headers, emptyList(), startPlaying = player.playWhenReady) }
        },
        sleepState = sleepTimer,
        nextCountdown = nextCountdown,
        onCancelAutoNext = { autoNextCancelled = true; nextCountdown = null },
        onNextNow = { autoNextCancelled = true; nextCountdown = null; if (hasNextEpisode) repo.switchEpisode(req.episode + 1) },
    )
}

/** beta 10：手动换线路前先记下当前进度，新线路的同一集按跨源进度表（回退 3 秒）接着播。 */
private fun switchRoadKeepingProgress(repo: VodRepository, player: androidx.media3.exoplayer.ExoPlayer, req: VodPlayRequest, road: Int) {
    if (road == req.road || road !in req.roads.indices) return
    if (player.currentMediaItem != null && player.currentPosition > 0) repo.recordProgress(req, player.currentPosition, player.duration.coerceAtLeast(0))
    repo.switchRoad(road)
}

/** 网页播放地址嗅探用的「伪规则」：只用到 UA / Referer / 解析方式，其余留空；不含任何站点地址以外的内容。 */
internal fun vodSniffRule(api: String): KazumiRule = KazumiRule(
    api = "", type = "vod", name = "影视", version = "", muliSources = false, useWebview = true, useNativePlayer = true,
    usePost = false, useLegacyParser = false, adBlocker = false, userAgent = "", baseUrl = api, searchUrl = "", searchList = "",
    searchName = "", searchResult = "", chapterRoads = "", chapterResult = "", referer = "", searchMode = "xpath", chapterMode = "xpath",
    antiCrawler = AntiCrawlerConfig(), rawJson = "{}",
)

/** beta 10：起播位置——最新请求里带的进度（自动换线时是 (当前位置 − 3 秒)），否则按「作品 + 集」查跨源进度表（回退 3 秒）。 */
internal fun vodResume(repo: VodRepository, req: VodPlayRequest, road: Int, ep: Int): Long {
    val latest = repo.play.value ?: req
    if (latest.fromStart || req.fromStart) return 0L
    latest.resumeMs.takeIf { it > 0 }?.let { return it }
    val e = req.roads.getOrNull(road)?.episodes?.getOrNull(ep) ?: return 0L
    return EpisodeProgress.resumeAt(req.item.name, e.name, req.roads[road].episodes.size)
}
