package com.hongguo.android.plugin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.android.AppTab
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
 * 动漫首页（照 CapyPlayer 首页）：轮播 = 今天的每日放送（Bangumi 封面），继续观看，然后一周七天的放送海报行（今天在前）。
 * 点海报 → 在已启用的规则里搜这个片名。
 */
@Composable
internal fun AnimeCinemaHome(model: HongguoViewModel, kind: PluginPageKind) {
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val bangumi = rememberBangumi()
    val rules by repo.rules.collectAsStateWithLifecycle()
    val loaded by repo.loaded.collectAsStateWithLifecycle()
    val history by repo.animeHistory.collectAsStateWithLifecycle()
    val calendar by bangumi.calendar.collectAsStateWithLifecycle()
    val calendarError by bangumi.calendarError.collectAsStateWithLifecycle()
    val meta by bangumi.meta.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { bangumi.loadCalendar() }
    LaunchedEffect(history) { history.take(12).forEach { bangumi.ensure(it.title) } }
    val days = remember(calendar) { bangumiDaysFromToday(calendar.orEmpty(), bangumiToday()) }
    // d11 轮播随机：今日放送里有封面的按本次启动的种子打乱取 6 部（同一次启动顺序固定）。
    val todayAll = days.firstOrNull()?.items.orEmpty().filter { it.cover.isNotBlank() }
    val todayItems = remember(todayAll) { com.hongguo.android.sessionShuffled(todayAll, "anime_today").take(6) }
    val slides = remember(todayItems) {
        todayItems.map { s -> CinemaSlide("bgm_${s.id}", s.title,
            listOfNotNull("今日放送", s.airDate.take(4).ifBlank { null }, s.score.takeIf { it > 0 }?.let { "★ %.1f".format(it) }).joinToString(" · "), s.cover) }
    }
    val list = rememberLazyListState()
    val pager = rememberPagerState { slides.size }
    val tone = cinemaPageTone(slides.getOrNull(pager.currentPage)?.image)
    com.hongguo.android.CarouselTintSeed(slides, pager, enabled = kind == PluginPageKind.Home)
    val height = rememberCinemaCarouselHeight()
    val openSources = { model.selectTab(AppTab.SOURCE_MANAGER) }
    // d9：点番剧直接进详情（Bangumi 信息先出），播放源在详情下方后台逐条搜索，不再先跳搜索页。
    val openSubject: (BangumiSubject) -> Unit = { s ->
        bangumi.seed(s.title, s)
        repo.openAnimeSubject(s.title, subject = s)
        model.openPluginShared(AppTab.ANIME_DETAIL, s.cover)
    }
    val enabled = rules.count { it.enabled }
    androidx.compose.runtime.CompositionLocalProvider(LocalPluginSharedKey provides pluginSharedKey(AppTab.ANIME_DETAIL)) { CinemaHomePage(
        list = list,
        tone = tone,
        title = "动漫",
        pill = if (rules.isEmpty()) null else "$enabled 条规则",
        fadeDistance = height,
        onPill = openSources,
        overImage = slides.isNotEmpty(),
        modifier = Modifier.testTag("anime_screen"),
        actions = { tint ->
            // d12（用户截图 1000025948 圈右上两颗钮）：搜索与右下角全局搜索钮重复、源管理已在「页面管理 → 添加资源」。
            // 顶栏与短剧首页同一组：源胶囊 + 「观看历史」一颗 COUI 顶栏钮。
            IconButton(onClick = { model.openPlayHistory() }, modifier = Modifier.testTag("anime_history")) {
                Icon(COUIIcons.Recent, "观看历史", tint = tint)
            }
        },
    ) {
        if (slides.isNotEmpty()) item(key = "carousel") {
            CinemaCarousel(slides, pager, list, height, tone, onClick = { i -> todayItems.getOrNull(i)?.let(openSubject) },
                slideModifier = { com.hongguo.android.sharedContainerSourceModifier(pluginSharedKey(AppTab.ANIME_DETAIL)) })
        } else item(key = "spacer") { Spacer(Modifier.statusBarsPadding().height(56.dp)) }
        if (loaded && rules.isEmpty()) item(key = "empty") {
            PluginEmptyState("还没有动漫规则", "在「源管理」里导入 Kazumi 兼容规则（粘贴 JSON、规则地址或规则仓库地址）后，点下面的番剧就能在规则里搜索和观看。",
                onOpenSources = openSources)
        }
        if (history.isNotEmpty()) item(key = "continue") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CinemaSectionHeader("继续观看", count = history.size)
                CinemaRow(history.take(12), key = { it.id }) { _, entry ->
                    CinemaContinueCard(
                        title = entry.title,
                        subtitle = "${entry.episodeName} · ${entry.ruleName}",
                        cover = meta[entry.title.trim()]?.cover.orEmpty(),
                        progress = if (entry.durationMs > 0) entry.positionMs.toFloat() / entry.durationMs else null,
                        badge = if (entry.durationMs > 0) cinemaClock((entry.durationMs - entry.positionMs).coerceAtLeast(0)) else null,
                        onClick = {
                            repo.openAnimeSubject(entry.title, meta[entry.title.trim()],
                                AnimeSearchItem(entry.ruleName, entry.title, entry.src), entry.road)
                            model.openPluginShared(AppTab.ANIME_DETAIL, meta[entry.title.trim()]?.cover)
                        },
                        modifier = Modifier.testTag("anime_continue"),
                    )
                }
            }
        }
        if (calendar == null && calendarError == null) item(key = "calendar_loading") {
            // d9：每日放送加载中用海报骨架（同首页 PosterSkeletonGrid 的呼吸），不再只是一行空的「正在读取…」。
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CinemaSectionHeader("今日放送")
                com.hongguo.android.ui.PosterSkeletonGrid("正在读取每日放送…", Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin), columns = 3, rows = 1)
            }
        }
        calendarError?.let { error -> item(key = "calendar_error") {
            Column(Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(error, style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
                SmallAction("重试") { bangumi.loadCalendar(force = true) }
            }
        } }
        days.forEachIndexed { index, day ->
            if (day.items.isEmpty()) return@forEachIndexed
            item(key = "day_${day.weekday}") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CinemaSectionHeader(if (index == 0) "今日放送 · ${day.label}" else day.label, count = day.items.size)
                    CinemaRow(day.items, key = { "bgm_${day.weekday}_${it.id}" }) { _, s ->
                        CinemaPosterCard(s.title, s.score.takeIf { it > 0 }?.let { "★ %.1f".format(it) }, s.cover,
                            onClick = { openSubject(s) }, modifier = Modifier.testTag("anime_calendar_item"))
                    }
                }
            }
        }
        item(key = "credit") {
            Text("番剧信息来自 Bangumi 番组计划", Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin), style = COUITheme.textStyles.bodyXS,
                color = COUITheme.colorScheme.labelTertiary)
        }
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
    val resume = watched?.takeIf { it.road == road }
    val play = { ep: Int -> if (item != null) { repo.playAnime(item, roads, road, ep); model.selectTab(AppTab.ANIME_PLAYER) } }
    val searching = ui.searching
    val noneFound = !searching && ui.sources.none { it.ready }
    PluginCinemaDetail(
        title = subject?.title?.takeIf { it.isNotBlank() } ?: ui.title,
        image = subject?.cover.orEmpty(),
        meta = listOfNotNull(subject?.airDate?.take(4)?.ifBlank { null }, subject?.score?.takeIf { it > 0 }?.let { "Bangumi ★ %.1f".format(it) },
            current?.takeIf { it.ready }?.let { "全 ${it.episodeCount} 集" }),
        secondary = item?.let { "播放源：${it.ruleName}" },
        playLabel = when {
            current?.ready == true && resume != null -> "续播 ${resume.episodeName}" + (if (resume.positionMs > 0) " · ${cinemaClock(resume.positionMs)}" else "")
            current?.ready == true && episodes.isNotEmpty() -> "播放 ${episodes.first().name}"
            current?.loading == true || (current == null && searching) -> "正在查找播放源…"
            ui.sources.isEmpty() -> "还没有启用的规则"
            noneFound -> "没有找到播放源 · 换个关键词"
            else -> "选择一个播放源"
        },
        // d11：没找到时主按钮可点 = 换个关键词搜索（录屏 00:00–00:05 主按钮像能点却没反应）。
        playEnabled = episodes.isNotEmpty() || (noneFound && ui.sources.isNotEmpty()),
        playLoading = episodes.isEmpty() && (current?.loading == true || (current == null && searching)),
        onPlay = {
            if (episodes.isEmpty() && noneFound) { repo.pendingAnimeQuery = ui.title; model.selectTab(AppTab.ANIME_SEARCH) }
            else play((resume?.episode ?: 0).coerceIn(0, (episodes.size - 1).coerceAtLeast(0)))
        },
        onBack = { model.closePluginPage(AppTab.ANIME_DETAIL) },
        summary = subject?.summary?.ifBlank { null },
        roads = roads.map { it.name },
        selectedRoad = road,
        onRoad = repo::selectAnimeSubjectRoad,
        episodes = episodes.map { it.name },
        currentEpisode = resume?.episode,
        onEpisode = { play(it) },
        modifier = Modifier.testTag("anime_detail"),
        actions = {
            CinemaRoundAction(COUIIcons.Reset, "从头播放", onClick = { play(0) }, enabled = episodes.isNotEmpty())
            CinemaRoundAction(COUIIcons.Search, "换关键词", onClick = {
                repo.pendingAnimeQuery = ui.title
                model.selectTab(AppTab.ANIME_SEARCH)
            })
            CinemaRoundAction(COUIIcons.Refresh, "重新搜索", onClick = {
                repo.openAnimeSubject(ui.title, ui.subject, null, 0)
            })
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
private fun AnimeSourceCard(source: AnimeSourceState, selected: Boolean, fill: Boolean = false, onClick: () -> Unit) {
    val colors = COUITheme.colorScheme
    // d10 材质表：播放源卡 = 内容卡（原灰色实底小圆角、选中换淡蓝底），选中 = 统一主题色描边。
    com.hongguo.android.ui.DiemuCard(
        onClick = onClick,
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
                            source.error != null -> "失败 · 点按重试"
                            else -> "未找到"
                        }, color = colors.labelTertiary, style = COUITheme.textStyles.bodyXS, maxLines = 2)
                    }
                }
            }
        }
    }
}
