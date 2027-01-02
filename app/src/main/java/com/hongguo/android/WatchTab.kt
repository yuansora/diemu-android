// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.animation.AnimatedContent
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import com.hongguo.android.plugin.AnimeSearchItem
import com.hongguo.android.plugin.BangumiRecommend
import com.hongguo.android.plugin.PluginDetailPrefs
import com.hongguo.android.plugin.PluginFavorite
import com.hongguo.android.plugin.PluginRepository
import com.hongguo.android.plugin.RecItem
import com.hongguo.android.plugin.VodItem
import com.hongguo.android.plugin.VodRepository
import com.hongguo.android.plugin.animeHistoryId
import com.hongguo.android.ui.AppMotion
import com.hongguo.android.ui.DiemuImageCard
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.EmptyState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.hongguo.android.plugin.HomeSourceKind
import com.hongguo.android.ui.DiemuCard
import com.hongguo.android.ui.DiemuImageScrim
import com.hongguo.android.ui.DiemuMaterial
import com.hongguo.android.ui.couiClickable
import com.hongguo.android.ui.coui.CouiLazyColumn
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.CouiTopBarStyle
import com.hongguo.android.ui.coui.mergedWith
import io.github.suqi8.coui.kmp.basic.DropdownImpl
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.ListPopupColumn
import io.github.suqi8.coui.kmp.basic.PopupPositionProvider
import io.github.suqi8.coui.kmp.basic.SegmentButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.ChevronBackward
import io.github.suqi8.coui.kmp.icon.extended.ChevronForward
import io.github.suqi8.coui.kmp.icon.extended.ExpandMore
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.Months
import io.github.suqi8.coui.kmp.icon.extended.Recent
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.overlay.OverlayListPopup
import io.github.suqi8.coui.kmp.theme.COUITheme
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/*
 * d19（用户 2026-12-31 16:47「那个发现栏没啥用改成观看栏」，参照卡皮巴拉播放器录屏）：叠幕底栏第二个 tab「观看」。
 * 左上 COUI 下拉胶囊切换 继续观看 / 收藏 / 追更 / 统计（弹出菜单选中项打勾）。数据全部来自本机观看记录与收藏，真实统计，不编。
 */

/** 观看页的四个子页。 */
internal enum class WatchMode(val label: String) { CONTINUE("继续观看"), FAVORITES("收藏"), CHASE("追更"), STATS("统计") }

/** 一条观看记录（短剧 / 影视 / 动漫统一成一种），只放本机已有的字段。 */
internal data class WatchRecord(
    val id: String,
    val kind: HomeSourceKind,
    val title: String,
    val cover: String,
    val summary: String,
    val caption: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val finished: Boolean,
    val open: () -> Unit,
) {
    val progress: Float? get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else null
    val remainingMs: Long? get() = if (durationMs > 0) (durationMs - positionMs).coerceAtLeast(0) else null
    fun day(zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochMilli(updatedAt).atZone(zone).toLocalDate()
}

/** 统计里的「部数」：按类型数，在 [from]（含）之后更新过的记录才算。纯函数。 */
internal fun watchKindCounts(records: List<WatchRecord>, from: LocalDate?): Map<HomeSourceKind, Int> =
    records.filter { from == null || it.day() >= from }.groupingBy { it.kind }.eachCount()

/** 今日显示近 7 天，本月显示每天，全部按月汇总。只有整个区间都未观看时才收起折线图。 */
internal fun watchChartPoints(stats: WatchStatsSnapshot, today: LocalDate, range: Int): List<Pair<String, Long>> = when (range) {
    0 -> (6 downTo 0).map { today.minusDays(it.toLong()) }.map { "${it.monthValue}/${it.dayOfMonth}" to stats.millisOn(it) }
    1 -> (1..today.dayOfMonth).map { today.withDayOfMonth(it) }.map { "${it.monthValue}/${it.dayOfMonth}" to stats.millisOn(it) }
    else -> {
        // 存储层保留的 730 天可能横跨 25 个自然月，不能再裁成 24 个月。
        val months = stats.dayMillis.entries.groupingBy { YearMonth.from(it.key) }
            .fold(0L) { sum, entry -> sum + entry.value }
        val last = YearMonth.from(today)
        generateSequence(months.keys.minOrNull()) { it.plusMonths(1) }.takeWhile { it <= last }.map { ym ->
            "${ym.year % 100}/${ym.monthValue}" to (months[ym] ?: 0L)
        }.toList()
    }
}.takeIf { points -> points.any { it.second > 0L } }.orEmpty()

/** 四等分的刻度使用同一整数单位，折线与标签共用向上取整后的上限。 */
internal class WatchChartScale(val unitMillis: Long, step: Long) {
    val ticks = (4 downTo 0).map { it * step }
    val maxMillis = ticks.first() * unitMillis
}

internal fun watchChartScale(peakMillis: Long): WatchChartScale {
    val unit = when {
        peakMillis >= 4 * 3_600_000L -> 3_600_000L
        peakMillis >= 4 * 60_000L -> 60_000L
        peakMillis >= 4 * 1_000L -> 1_000L
        else -> 1L
    }
    val step = (peakMillis - 1) / (4 * unit) + 1
    return WatchChartScale(unit, step)
}

internal fun LibraryEntry.watchProgressCaption(): String {
    val progress = completedCaption ?: if (episodeIndex > 0) "第 $episodeIndex 集" else ""
    val total = card.episodeCount.takeIf { it > 0 }?.let { "共 $it 集" }
    return listOfNotNull(progress.ifBlank { null }, total).joinToString(" / ")
}

@Composable
private fun rememberWatchRecords(state: HongguoUiState, model: HongguoViewModel): List<WatchRecord> {
    val plugin = rememberPluginWatches(model)
    return remember(state.history, plugin, DiemuPrefs.hiddenWorks) {
        val drama = state.history.filter { it.hasKnownTitle }.map { e ->
            WatchRecord("d:${e.card.id}", HomeSourceKind.DRAMA, e.card.title, e.card.cover, e.card.summary,
                listOf("短剧", e.watchProgressCaption()).filter { it.isNotBlank() }.joinToString(" · "),
                e.positionMs, 0L, e.updatedAt, e.seriesCompleted, open = { model.openLibrary(e) })
        }
        val other = plugin.map { w ->
            WatchRecord(w.id, w.kind, w.title, w.cover, "", w.caption, w.positionMs, w.durationMs, w.updatedAt,
                finished = false, open = w.open)
        }
        // 第 3 波：隐藏的作品不进继续观看列表（可在 设置 → 隐藏的作品 里恢复）。
        (drama + other).filter { !DiemuPrefs.isHidden(it.id) }.sortedByDescending { it.updatedAt }
    }
}

internal fun PluginFavorite.historyKey(): String = if (kind == "anime") animeHistoryId(ruleName, src) else key

internal fun PluginFavorite.asRecommendation(): RecItem? {
    val parts = key.split(':', limit = 3)
    if (parts.size != 3 || parts[0] != "rec" || parts[1].isBlank() || parts[2].isBlank()) return null
    return RecItem(parts[1], parts[2], title, cover, anime = parts[1] == BangumiRecommend.id, mediaType = mediaType)
}

/** 详情页使用独立存储；即使观看页仍被分页器保留，收藏和已看也要即时刷新。 */
@Composable
private fun rememberSavedWorks(model: HongguoViewModel, history: List<WatchRecord>): List<WatchRecord> {
    val context = LocalContext.current
    val notice = LocalAppNotice.current
    val prefs = remember(context) { context.getSharedPreferences(PluginDetailPrefs.FILE, Context.MODE_PRIVATE) }
    var revision by remember(prefs) { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val saved = remember(prefs, revision) { PluginDetailPrefs.favorites(context).distinctBy { it.key } }
    val watched = remember(prefs, revision) { PluginDetailPrefs.watchedKeys(context) }
    return remember(saved, watched, history, model, context, notice) {
        val byId = history.associateBy { it.id }
        saved.mapNotNull { f ->
            val kind = when (f.kind) {
                "vod" -> HomeSourceKind.VOD
                "anime" -> HomeSourceKind.ANIME
                "rec" -> HomeSourceKind.RECOMMEND
                else -> return@mapNotNull null
            }
            val previous = byId[f.historyKey()]
            val finished = f.key in watched
            WatchRecord(f.key, kind, f.title, f.cover.ifBlank { previous?.cover.orEmpty() }, "",
                if (finished) "${kind.label} · 已观看" else previous?.caption ?: kind.label,
                previous?.positionMs ?: 0L, previous?.durationMs ?: 0L, f.updatedAt, finished) {
                val cover = f.cover.ifBlank { null }
                when (kind) {
                    HomeSourceKind.VOD -> {
                        val vod = VodRepository.get(context)
                        if (vod.siteOf(f.siteId) == null || f.vodId.isBlank()) notice("原影视源已不可用，请在源管理中恢复")
                        else if (previous != null) previous.open()
                        else {
                            vod.openVod(VodItem(f.siteId, f.vodId, f.title, f.cover))
                            model.openPluginShared(AppTab.VOD_DETAIL, cover)
                        }
                    }
                    HomeSourceKind.ANIME -> if (previous != null) previous.open() else {
                        val pinned = AnimeSearchItem(f.ruleName, f.title, f.src).takeIf { f.ruleName.isNotBlank() && f.src.isNotBlank() }
                        PluginRepository.get(context).openAnimeSubject(f.title, pinnedItem = pinned)
                        model.openPluginShared(AppTab.ANIME_DETAIL, cover)
                    }
                    HomeSourceKind.RECOMMEND -> {
                        val item = f.asRecommendation()
                        if (item == null) notice("收藏信息不完整，请重新搜索片名") else {
                            VodRepository.get(context).recommend.selected = item
                            model.openPluginShared(AppTab.REC_DETAIL, cover)
                        }
                    }
                    HomeSourceKind.DRAMA -> Unit
                }
            }
        }
    }
}

@Composable
internal fun WatchTabScreen(state: HongguoUiState, model: HongguoViewModel) {
    var mode by rememberSaveable { mutableStateOf(WatchMode.CONTINUE) }
    val records = rememberWatchRecords(state, model)
    val saved = rememberSavedWorks(model, records)
    val dramaFavorites = remember(state.chaseFavorites) {
        state.chaseFavorites.map { it.entry }.filter { it.hasKnownTitle }.map { e ->
            WatchRecord("f:${e.card.id}", HomeSourceKind.DRAMA, e.card.title, e.card.cover, e.card.summary,
                "短剧" + (if (e.card.episodeCount > 0) " · 共 ${e.card.episodeCount} 集" else ""),
                e.positionMs, 0L, e.updatedAt, e.seriesCompleted, open = { model.openLibrary(e) })
        }
    }
    val favorites = remember(dramaFavorites, saved) { (dramaFavorites + saved).sortedByDescending { it.updatedAt } }
    val dramaChase = remember(state.chaseFavorites) {
        state.chaseFavorites.map { it.entry }.filter { it.hasKnownTitle && !it.seriesCompleted && (it.episodeIndex > 0 || it.positionMs > 0) }.map { e ->
            WatchRecord("c:${e.card.id}", HomeSourceKind.DRAMA, e.card.title, e.card.cover, e.card.summary,
                e.watchProgressCaption(),
                e.positionMs, 0L, e.updatedAt, false, open = { model.openLibrary(e) })
        }
    }
    val chase = remember(dramaChase, saved) {
        (dramaChase + saved.filter { !it.finished && it.kind != HomeSourceKind.RECOMMEND }).sortedByDescending { it.updatedAt }
    }
    CouiPageScaffold(
        title = "观看",
        modifier = Modifier.fillMaxSize().testTag("watch_tab"),
        topBarStyle = CouiTopBarStyle.Section,
        topBarBottomContent = {
            Box(Modifier.padding(start = DiemuMaterial.PageMargin, bottom = 6.dp)) { WatchModePicker(mode) { mode = it } }
        },
    ) { scope ->
        AnimatedContent(mode, transitionSpec = { fadeIn(AppMotion.fadeSpec()) togetherWith fadeOut(AppMotion.fadeSpec()) }, label = "watchMode") { shown ->
            val padding = scope.contentPadding.mergedWith(PaddingValues(start = DiemuMaterial.PageMargin, end = DiemuMaterial.PageMargin,
                top = 8.dp, bottom = 16.dp)).plusNavClearance()
            when (shown) {
                WatchMode.CONTINUE -> WatchRecordList(records.filter { !it.finished }, padding, shown)
                WatchMode.FAVORITES -> WatchRecordList(favorites, padding, shown)
                WatchMode.CHASE -> WatchRecordList(chase, padding, shown)
                WatchMode.STATS -> WatchStatsPage(model, records, padding)
            }
        }
    }
}

/** 左上角下拉胶囊：COUI 弹出菜单（与「账号操作」同一套 OverlayListPopup + DropdownImpl），选中项打勾。 */
@Composable
private fun WatchModePicker(mode: WatchMode, onPick: (WatchMode) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val colors = COUITheme.colorScheme
    Box {
        Button(
            onClick = { open = true }, minWidth = 0.dp, minHeight = 40.dp,
            modifier = Modifier.testTag("watch_mode_picker"),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(mode.icon(), null, tint = colors.labelPrimary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(mode.label, style = COUITheme.textStyles.bodyM, fontWeight = FontWeight.Medium, color = colors.labelPrimary)
            Spacer(Modifier.width(4.dp))
            Icon(COUIIcons.ExpandMore, null, tint = colors.labelSecondary, modifier = Modifier.size(16.dp))
        }
        OverlayListPopup(show = open, alignment = PopupPositionProvider.Align.TopStart, onDismissRequest = { open = false }) {
            ListPopupColumn {
                val items = WatchMode.entries.map { m -> DropdownItem(text = m.label, icon = { mod -> Icon(m.icon(), null, mod) }) }
                items.forEachIndexed { index, item ->
                    DropdownImpl(item = item, optionSize = items.size, isSelected = WatchMode.entries[index] == mode, index = index,
                        reserveIconSlot = true, onSelectedIndexChange = { open = false; onPick(WatchMode.entries[it]) })
                }
            }
        }
    }
}

private fun WatchMode.icon() = when (this) {
    WatchMode.CONTINUE -> COUIIcons.Recent
    WatchMode.FAVORITES -> COUIIcons.Favorites
    WatchMode.CHASE -> COUIIcons.Refresh
    WatchMode.STATS -> COUIIcons.Months
}

@Composable
private fun WatchRecordList(items: List<WatchRecord>, padding: PaddingValues, mode: WatchMode) {
    val showRemaining = mode == WatchMode.CONTINUE
    val undo = LocalAppUndoNotice.current
    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            when (mode) {
                WatchMode.CONTINUE -> EmptyState(title = "暂无观看记录", subtitle = "播放后可在这里继续观看")
                WatchMode.FAVORITES -> EmptyState(title = "暂无收藏", subtitle = "在详情页点收藏，作品就会出现在这里")
                WatchMode.CHASE -> EmptyState(title = "暂无追更", subtitle = "这里显示未看完的影视、动漫收藏和已开始观看的短剧收藏")
                WatchMode.STATS -> Unit
            }
        }
        return
    }
    CouiLazyColumn(Modifier.fillMaxSize(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        items.forEach { r ->
            item(key = r.id) {
                DiemuImageCard(
                    modifier = Modifier.fillMaxWidth().animateItem().testTag("watch_item"),
                    onClick = r.open,
                    onLongPress = if (!showRemaining) null else ({
                        DiemuPrefs.hideWork(r.id)
                        undo("已从继续观看隐藏") { DiemuPrefs.unhideWork(r.id) }
                    }),
                ) {
                    Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.fillMaxWidth(.44f).aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))
                            .background(COUITheme.colorScheme.container4)) {
                            val request = rememberCrossfadeRequest(r.cover)
                            if (request != null) AsyncImage(request, r.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                            DiemuImageScrim()
                            val remain = r.remainingMs
                            if (showRemaining && remain != null && remain > 0) Text("剩余 ${cinemaClock(remain)}",
                                Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 8.dp),
                                style = COUITheme.textStyles.bodyXS, color = androidx.compose.ui.graphics.Color.White)
                            val p = r.progress
                            if (showRemaining && p != null) io.github.suqi8.coui.kmp.basic.LinearProgressIndicator(
                                progress = p.coerceAtLeast(.02f), height = 3.dp,
                                colors = io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults.progressIndicatorColors(
                                    foregroundColor = androidx.compose.ui.graphics.Color.White,
                                    backgroundColor = androidx.compose.ui.graphics.Color.White.copy(alpha = .28f)),
                                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth())
                        }
                        Column(Modifier.weight(1f).padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(r.title, style = DiemuMaterial.CardTitle, color = COUITheme.colorScheme.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(r.caption, style = DiemuMaterial.CardSub, color = COUITheme.colorScheme.labelSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (r.summary.isNotBlank()) Text(r.summary, style = DiemuMaterial.CardSub, color = COUITheme.colorScheme.labelTertiary,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun WatchStatsPage(model: HongguoViewModel, records: List<WatchRecord>, padding: PaddingValues) {
    val stats by model.watchStats.state.collectAsStateWithLifecycle()
    val today = rememberWatchToday(model.watchStats)
    var range by rememberSaveable { mutableIntStateOf(1) }
    var month by remember(today) { mutableStateOf(YearMonth.from(today)) }
    val colors = COUITheme.colorScheme
    CouiLazyColumn(Modifier.fillMaxSize(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(DiemuMaterial.ItemGap)) {
        // 第 4.1 刀：去掉顶部记录起始日 + 刷新的冗余小字（直接进观影回顾卡）。
        item(key = "review") {
            DiemuCard(modifier = Modifier.fillMaxWidth().testTag("watch_review")) {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("观影回顾", style = DiemuMaterial.SectionTitle, color = colors.labelPrimary, modifier = Modifier.padding(end = 8.dp))
                    SegmentButton(
                        items = listOf("今日", "本月", "全部"), selectedIndex = range, onSelectedIndexChange = { range = it },
                        modifier = Modifier.width(168.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)).testTag("watch_range"),
                    )
                }
                val millis = when (range) {
                    0 -> stats.millisOn(today)
                    1 -> stats.dayMillis.filterKeys { YearMonth.from(it) == YearMonth.from(today) }.values.sum()
                    else -> stats.totalMillis
                }
                WatchReviewDuration(millis)
                val from = when (range) { 0 -> today; 1 -> today.withDayOfMonth(1); else -> null }
                val counts = watchKindCounts(records, from)
                FlowRow(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(HomeSourceKind.VOD to "影视", HomeSourceKind.ANIME to "动漫", HomeSourceKind.DRAMA to "短剧")
                        .forEach { (kind, label) ->
                            Text("观看$label ${counts[kind] ?: 0}", style = COUITheme.textStyles.bodyXS, color = colors.labelSecondary)
                        }
                }
                val points = remember(stats, today, range) { watchChartPoints(stats, today, range) }
                if (points.isNotEmpty()) WatchLineChart(points, Modifier.fillMaxWidth().padding(top = 14.dp).testTag("watch_chart"))
            }
        }
        item(key = "calendar") {
            DiemuCard(modifier = Modifier.fillMaxWidth().testTag("watch_calendar")) {
                Text("观影日历", style = DiemuMaterial.SectionTitle, color = colors.labelPrimary)
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(COUIIcons.ChevronBackward, "上个月", tint = colors.labelPrimary,
                        modifier = Modifier.size(28.dp).clip(RoundedCornerShape(50)).couiClickable(role = Role.Button) { month = month.minusMonths(1) }.padding(5.dp))
                    Text("${month.year}年${month.monthValue}月", Modifier.weight(1f), textAlign = TextAlign.Center,
                        style = COUITheme.textStyles.bodyL, fontWeight = FontWeight.SemiBold, color = colors.labelPrimary)
                    val canNext = month < YearMonth.from(today)
                    Icon(COUIIcons.ChevronForward, "下个月", tint = if (canNext) colors.labelPrimary else colors.labelTertiary,
                        modifier = Modifier.size(28.dp).clip(RoundedCornerShape(50)).couiClickable(enabled = canNext, role = Role.Button) { month = month.plusMonths(1) }.padding(5.dp))
                }
                WatchMonthGrid(month, today, stats, records)
            }
        }
        item(key = "recent") {
            DiemuCard(modifier = Modifier.fillMaxWidth().testTag("watch_recent")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("最近观看", style = DiemuMaterial.SectionTitle, color = colors.labelPrimary, modifier = Modifier.weight(1f))
                    if (records.isNotEmpty()) Text("查看全部", Modifier.couiClickable(role = Role.Button) { model.openPlayHistory() },
                        style = COUITheme.textStyles.bodyS, color = colors.labelSecondary)
                }
                if (records.isEmpty()) Text("还没有观看记录", Modifier.padding(top = 10.dp), style = COUITheme.textStyles.bodyS, color = colors.labelSecondary)
                records.take(5).forEach { r ->
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp).couiClickable(role = Role.Button, onClick = r.open),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Cover(r.cover, Modifier.width(36.dp).aspectRatio(2f / 3f), ContentScale.Crop)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(r.title, style = DiemuMaterial.CardTitle, color = colors.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val d = r.day()
                            Text("${d.year}-%02d-%02d".format(d.monthValue, d.dayOfMonth) + (if (r.caption.isNotBlank()) " · ${r.caption}" else ""),
                                style = DiemuMaterial.CardSub, color = colors.labelSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchReviewDuration(millis: Long) {
    val duration = when {
        millis in 1L until 1_000L -> stringResource(R.string.watch_duration_under_second)
        millis in 1_000L until 60_000L -> stringResource(R.string.watch_duration_seconds, millis / 1_000)
        millis < 3_600_000L -> stringResource(R.string.watch_duration_minutes, millis / 60_000)
        else -> stringResource(R.string.watch_duration_hours_minutes, millis / 3_600_000, millis / 60_000 % 60)
    }
    Text(
        buildAnnotatedString {
            append(duration)
            for (match in Regex("\\p{Nd}+").findAll(duration)) {
                addStyle(SpanStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold), match.range.first, match.range.last + 1)
            }
        },
        modifier = Modifier.padding(top = 12.dp).testTag("watch_duration"),
        style = COUITheme.textStyles.bodyM, lineHeight = 42.sp, color = COUITheme.colorScheme.labelPrimary,
    )
}

@Composable
private fun WatchLineChart(points: List<Pair<String, Long>>, modifier: Modifier) {
    val line = COUITheme.colorScheme.primary
    val grid = COUITheme.colorScheme.labelTertiary.copy(alpha = .25f)
    val label = COUITheme.colorScheme.labelSecondary
    val labelStyle = COUITheme.textStyles.bodyXS.copy(fontSize = 10.sp, lineHeight = 14.sp)
    val labelHeight = with(LocalDensity.current) { labelStyle.lineHeight.toDp() }
    val plotHeight = maxOf(100.dp, labelHeight * 5f)
    val scale = watchChartScale(points.maxOf { it.second })
    val tickFormat = when (scale.unitMillis) {
        1L -> R.string.watch_chart_milliseconds
        1_000L -> R.string.watch_chart_seconds
        60_000L -> R.string.watch_chart_minutes
        else -> R.string.watch_chart_hours
    }
    // 纵轴按文字实际宽度占位，日期与折线共享剩余宽度；首尾网格线正对刻度文字中线。
    Row(modifier) {
        Column(Modifier.weight(1f)) {
            Canvas(Modifier.fillMaxWidth().padding(vertical = labelHeight / 2).height(plotHeight)) {
                for (i in 0..4) {
                    val y = size.height * i / 4f
                    drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                }
                fun y(value: Long) = size.height * (1f - value.toFloat() / scale.maxMillis)
                if (points.size == 1) {
                    drawCircle(line, 4.dp.toPx(), Offset(size.width / 2, y(points.single().second)))
                } else {
                    val path = Path()
                    points.forEachIndexed { i, (_, v) ->
                        val x = size.width * i / (points.size - 1)
                        if (i == 0) path.moveTo(x, y(v)) else path.lineTo(x, y(v))
                    }
                    drawPath(path, line, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (points.size == 1) Arrangement.Center else Arrangement.SpaceBetween) {
                Text(points.first().first, style = labelStyle, color = label)
                if (points.size > 1) Text(points.last().first, style = labelStyle, color = label)
            }
        }
        Column(Modifier.padding(start = 6.dp).height(plotHeight + labelHeight), verticalArrangement = Arrangement.SpaceBetween) {
            for (tick in scale.ticks) Text(stringResource(tickFormat, tick), style = labelStyle, color = label, maxLines = 1)
        }
    }
}

/** 月历：周一起排；有观看的日子显示那天最近一条记录的海报缩略（没有海报就是填色格）。 */
@Composable
private fun WatchMonthGrid(month: YearMonth, today: LocalDate, stats: WatchStatsSnapshot, records: List<WatchRecord>) {
    val colors = COUITheme.colorScheme
    val byDay = remember(records) { records.groupBy { it.day() }.mapValues { it.value.maxBy { r -> r.updatedAt } } }
    val lead = month.atDay(1).dayOfWeek.value - 1
    val cells = List(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            "一二三四五六日".forEach { Text("周$it", Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 10.sp, color = colors.labelTertiary) }
        }
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in 0 until 7) {
                    val day = week.getOrNull(i)
                    Box(Modifier.weight(1f).aspectRatio(.72f)) {
                        if (day != null) {
                            val watched = stats.millisOn(day) > 0 || byDay[day] != null
                            val rec = byDay[day]
                            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(colors.container4)) {
                                if (watched && rec != null && rec.cover.isNotBlank()) {
                                    val request = rememberCrossfadeRequest(rec.cover)
                                    if (request != null) AsyncImage(request, rec.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                } else if (watched) Box(Modifier.fillMaxSize().background(colors.primary.copy(alpha = .22f)))
                                Text("${day.dayOfMonth}", Modifier.padding(start = 4.dp, top = 2.dp), fontSize = 10.sp,
                                    fontWeight = if (day == today) FontWeight.Bold else FontWeight.Normal,
                                    color = when {
                                        watched && rec?.cover?.isNotBlank() == true -> androidx.compose.ui.graphics.Color.White
                                        day == today -> colors.primaryText
                                        day > today -> colors.labelTertiary
                                        else -> colors.labelSecondary
                                    })
                            }
                        }
                    }
                }
            }
        }
    }
}
