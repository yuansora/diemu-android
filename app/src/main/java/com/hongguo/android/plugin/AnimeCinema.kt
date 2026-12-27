package com.hongguo.android.plugin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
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
private fun rememberBangumi(): BangumiClient {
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
    val todayItems = days.firstOrNull()?.items.orEmpty().filter { it.cover.isNotBlank() }
        .sortedByDescending { it.score }.take(6)
    val slides = remember(todayItems) {
        todayItems.map { s -> CinemaSlide("bgm_${s.id}", s.title,
            listOfNotNull("今日放送", s.airDate.take(4).ifBlank { null }, s.score.takeIf { it > 0 }?.let { "★ %.1f".format(it) }).joinToString(" · "), s.cover) }
    }
    val list = rememberLazyListState()
    val pager = rememberPagerState { slides.size }
    val tone = cinemaPageTone(slides.getOrNull(pager.currentPage)?.image)
    val height = rememberCinemaCarouselHeight()
    val openSources = { model.selectTab(AppTab.SOURCE_MANAGER) }
    val searchTitle: (String) -> Unit = { title ->
        repo.pendingAnimeQuery = title
        model.selectTab(AppTab.ANIME_SEARCH)
    }
    val enabled = rules.count { it.enabled }
    CinemaHomePage(
        list = list,
        tone = tone,
        title = "动漫",
        pill = if (rules.isEmpty()) null else "$enabled 条规则",
        fadeDistance = height,
        onPill = openSources,
        modifier = Modifier.testTag("anime_screen"),
        actions = { tint ->
            if (kind == PluginPageKind.Hub) IconButton(onClick = { model.closePluginPage(AppTab.ANIME_HUB) }) { Icon(COUIIcons.Back, "返回", tint = tint) }
            IconButton(onClick = { model.selectTab(AppTab.ANIME_SEARCH) }, modifier = Modifier.testTag("anime_search_entry")) {
                Icon(COUIIcons.Search, "搜索", tint = tint)
            }
            IconButton(onClick = openSources) { Icon(COUIIcons.Layers, "源管理", tint = tint) }
        },
    ) {
        if (slides.isNotEmpty()) item(key = "carousel") {
            CinemaCarousel(slides, pager, list, height, tone, onClick = { i -> todayItems.getOrNull(i)?.let { searchTitle(it.title) } })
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
                            repo.openAnime(AnimeSearchItem(entry.ruleName, entry.title, entry.src), entry.road)
                            model.selectTab(AppTab.ANIME_DETAIL)
                        },
                        modifier = Modifier.testTag("anime_continue"),
                    )
                }
            }
        }
        if (calendar == null && calendarError == null) item(key = "calendar_loading") {
            Text("正在读取每日放送…", Modifier.padding(horizontal = 20.dp), style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
        }
        calendarError?.let { error -> item(key = "calendar_error") {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                            onClick = { searchTitle(s.title) }, modifier = Modifier.testTag("anime_calendar_item"))
                    }
                }
            }
        }
        item(key = "credit") {
            Text("番剧信息来自 Bangumi 番组计划", Modifier.padding(horizontal = 20.dp), style = COUITheme.textStyles.bodyXS,
                color = COUITheme.colorScheme.labelTertiary)
        }
    }
}

/** 动漫详情：影院布局（Bangumi 封面 / 评分 / 简介 + 规则线路与横版选集）。 */
@Composable
internal fun AnimeDetailScreen(model: HongguoViewModel) {
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val bangumi = rememberBangumi()
    val detail by repo.animeDetail.collectAsStateWithLifecycle()
    val history by repo.animeHistory.collectAsStateWithLifecycle()
    val meta by bangumi.meta.collectAsStateWithLifecycle()
    val item = detail.item
    if (item == null) { Box(Modifier) { PromptText("没有选中的动漫") }; return }
    LaunchedEffect(item.name) { bangumi.ensure(item.name) }
    val subject = meta[item.name.trim()]
    val watched = history.firstOrNull { it.id == animeHistoryId(item.ruleName, item.src) }
    val road = detail.road.coerceIn(0, (detail.roads.size - 1).coerceAtLeast(0))
    val episodes = detail.roads.getOrNull(road)?.episodes.orEmpty()
    val play = { ep: Int -> repo.playAnime(item, detail.roads, road, ep); model.selectTab(AppTab.ANIME_PLAYER) }
    val resume = watched?.takeIf { it.road == road }
    PluginCinemaDetail(
        title = subject?.title?.takeIf { it.isNotBlank() } ?: item.name,
        image = subject?.cover.orEmpty(),
        meta = listOfNotNull(subject?.airDate?.take(4)?.ifBlank { null }, subject?.score?.takeIf { it > 0 }?.let { "Bangumi ★ %.1f".format(it) }),
        secondary = "来源：${item.ruleName}",
        playLabel = when {
            detail.loading -> "正在读取剧集…"
            detail.error != null -> detail.error!!
            resume != null && episodes.isNotEmpty() -> "续播 ${resume.episodeName}" + (if (resume.positionMs > 0) " · ${cinemaClock(resume.positionMs)}" else "")
            episodes.isNotEmpty() -> "播放 ${episodes.first().name}"
            else -> "暂无可播放剧集"
        },
        playEnabled = episodes.isNotEmpty(),
        playLoading = detail.loading,
        onPlay = { play((resume?.episode ?: 0).coerceIn(0, (episodes.size - 1).coerceAtLeast(0))) },
        onBack = { model.closePluginPage(AppTab.ANIME_DETAIL) },
        summary = subject?.summary?.ifBlank { null },
        roads = detail.roads.map { it.name },
        selectedRoad = road,
        onRoad = repo::selectRoad,
        episodes = episodes.map { it.name },
        currentEpisode = resume?.episode,
        onEpisode = { play(it) },
        modifier = Modifier.testTag("anime_detail"),
        actions = {
            CinemaRoundAction(COUIIcons.Reset, "从头播放", onClick = { play(0) }, enabled = episodes.isNotEmpty())
            CinemaRoundAction(COUIIcons.Layers, if (detail.roads.size > 1) "换线路" else "线路", enabled = detail.roads.size > 1,
                onClick = { repo.selectRoad((road + 1) % detail.roads.size.coerceAtLeast(1)) })
            CinemaRoundAction(COUIIcons.Refresh, "重新读取", onClick = { repo.openAnime(item, road) })
        },
    )
}
