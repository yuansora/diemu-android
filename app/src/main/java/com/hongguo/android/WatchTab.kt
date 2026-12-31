// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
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

/** 折线图的点：今日 = 最近 7 天，本月 = 本月每天，全部 = 有记录的每个月。纯函数。 */
internal fun watchChartPoints(stats: WatchStatsSnapshot, today: LocalDate, range: Int): List<Pair<String, Long>> = when (range) {
    0 -> (6 downTo 0).map { today.minusDays(it.toLong()) }.map { "${it.monthValue}/${it.dayOfMonth}" to stats.millisOn(it) }
    1 -> (1..today.dayOfMonth).map { today.withDayOfMonth(it) }.map { "${it.monthValue}/${it.dayOfMonth}" to stats.millisOn(it) }
    else -> {
        val first = stats.dayMillis.keys.minOrNull()?.let(YearMonth::from) ?: YearMonth.from(today)
        val last = YearMonth.from(today)
        generateSequence(first) { it.plusMonths(1) }.takeWhile { it <= last }.toList().takeLast(24).map { ym ->
            "${ym.year % 100}/${ym.monthValue}" to stats.dayMillis.filterKeys { YearMonth.from(it) == ym }.values.sum()
        }
    }
}

@Composable
private fun rememberWatchRecords(state: HongguoUiState, model: HongguoViewModel): List<WatchRecord> {
    val plugin = rememberPluginWatches(model)
    return remember(state.history, plugin) {
        val drama = state.history.filter { it.hasKnownTitle }.map { e ->
            WatchRecord("d:${e.card.id}", HomeSourceKind.DRAMA, e.card.title, e.card.cover, e.card.summary,
                listOf("短剧", "第 ${e.episodeIndex + 1} 集").joinToString(" · ") + (if (e.card.episodeCount > 0) " / 共 ${e.card.episodeCount} 集" else ""),
                e.positionMs, 0L, e.updatedAt, e.seriesCompleted, open = { model.openLibrary(e) })
        }
        val other = plugin.map { w ->
            WatchRecord(w.id, w.kind, w.title, w.cover, "", w.caption, w.positionMs, w.durationMs, w.updatedAt,
                finished = false, open = w.open)
        }
        (drama + other).sortedByDescending { it.updatedAt }
    }
}

@Composable
internal fun WatchTabScreen(state: HongguoUiState, model: HongguoViewModel) {
    var mode by rememberSaveable { mutableStateOf(WatchMode.CONTINUE) }
    val records = rememberWatchRecords(state, model)
    val favorites = remember(state.chaseFavorites) {
        state.chaseFavorites.map { it.entry }.filter { it.hasKnownTitle }.map { e ->
            WatchRecord("f:${e.card.id}", HomeSourceKind.DRAMA, e.card.title, e.card.cover, e.card.summary,
                "短剧" + (if (e.card.episodeCount > 0) " · 共 ${e.card.episodeCount} 集" else ""),
                e.positionMs, 0L, e.updatedAt, e.seriesCompleted, open = { model.openLibrary(e) })
        }
    }
    // 追更：收藏里已经开始看、还没看完的（目前只有短剧有收藏）。
    val chase = remember(state.chaseFavorites) {
        state.chaseFavorites.map { it.entry }.filter { it.hasKnownTitle && !it.seriesCompleted && (it.episodeIndex > 0 || it.positionMs > 0) }.map { e ->
            WatchRecord("c:${e.card.id}", HomeSourceKind.DRAMA, e.card.title, e.card.cover, e.card.summary,
                "看到第 ${e.episodeIndex + 1} 集" + (if (e.card.episodeCount > 0) " / 共 ${e.card.episodeCount} 集" else ""),
                e.positionMs, 0L, e.updatedAt, false, open = { model.openLibrary(e) })
        }
    }
    CouiPageScaffold(
        title = "观看",
        modifier = Modifier.fillMaxSize().testTag("watch_tab"),
        topBarStyle = CouiTopBarStyle.Section,
        topBarBottomContent = {
            Box(Modifier.padding(start = DiemuMaterial.PageMargin, bottom = 6.dp)) { WatchModePicker(mode) { mode = it } }
        },
    ) { scope ->
        AnimatedContent(mode, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }, label = "watchMode") { shown ->
            val padding = scope.contentPadding.mergedWith(PaddingValues(start = DiemuMaterial.PageMargin, end = DiemuMaterial.PageMargin,
                top = 8.dp, bottom = 16.dp)).plusNavClearance()
            when (shown) {
                WatchMode.CONTINUE -> WatchRecordList(records.filter { !it.finished }, padding, showRemaining = true)
                WatchMode.FAVORITES -> WatchRecordList(favorites, padding, showRemaining = false)
                WatchMode.CHASE -> WatchRecordList(chase, padding, showRemaining = false)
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
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(colors.container4)
                .couiClickable(role = Role.Button) { open = true }
                .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp).testTag("watch_mode_picker"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(mode.icon(), null, tint = colors.labelPrimary, modifier = Modifier.size(18.dp))
            Text(mode.label, style = COUITheme.textStyles.bodyM, fontWeight = FontWeight.Medium, color = colors.labelPrimary)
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
private fun WatchEmpty() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(COUIIcons.Recent, null, tint = COUITheme.colorScheme.labelTertiary, modifier = Modifier.size(40.dp))
            Text("暂无内容", style = COUITheme.textStyles.bodyM, color = COUITheme.colorScheme.labelSecondary)
        }
    }
}

/** 继续观看 / 收藏 / 追更：左 16:9 横图（进度条 + 剩余时长），右标题、说明、两行简介。 */
@Composable
private fun WatchRecordList(items: List<WatchRecord>, padding: PaddingValues, showRemaining: Boolean) {
    if (items.isEmpty()) { WatchEmpty(); return }
    CouiLazyColumn(Modifier.fillMaxSize(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        items.forEach { r ->
            item(key = r.id) {
                Row(Modifier.fillMaxWidth().couiClickable(role = Role.Button, onClick = r.open).testTag("watch_item"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.width(168.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(DiemuMaterial.CardRadius))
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
                        Text(r.caption, style = DiemuMaterial.CardSub, color = COUITheme.colorScheme.labelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (r.summary.isNotBlank()) Text(r.summary, style = DiemuMaterial.CardSub, color = COUITheme.colorScheme.labelTertiary,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchStatsPage(model: HongguoViewModel, records: List<WatchRecord>, padding: PaddingValues) {
    val stats by model.watchStats.state.collectAsStateWithLifecycle()
    val today = rememberWatchToday(model.watchStats)
    var range by rememberSaveable { mutableIntStateOf(1) }
    var month by remember(today) { mutableStateOf(YearMonth.from(today)) }
    val colors = COUITheme.colorScheme
    CouiLazyColumn(Modifier.fillMaxSize(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(DiemuMaterial.ItemGap)) {
        item(key = "since") {
            val since = stats.dayMillis.keys.minOrNull()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (since != null) "开始记录于 ${since.year}年${since.monthValue}月${since.dayOfMonth}日" else "还没有观看记录",
                    style = COUITheme.textStyles.bodyXS, color = colors.labelSecondary)
                Text("刷新", Modifier.couiClickable(role = Role.Button) { model.watchStats.refresh() },
                    style = COUITheme.textStyles.bodyXS, color = colors.primaryText)
            }
        }
        item(key = "review") {
            DiemuCard(modifier = Modifier.fillMaxWidth().testTag("watch_review")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("观影回顾", style = DiemuMaterial.SectionTitle, color = colors.labelPrimary, modifier = Modifier.weight(1f))
                    Box(Modifier.width(168.dp)) {
                        SegmentButton(items = listOf("今日", "本月", "全部"), selectedIndex = range, onSelectedIndexChange = { range = it },
                            modifier = Modifier.fillMaxWidth().testTag("watch_range"))
                    }
                }
                val millis = when (range) {
                    0 -> stats.millisOn(today)
                    1 -> stats.dayMillis.filterKeys { YearMonth.from(it) == YearMonth.from(today) }.values.sum()
                    else -> stats.totalMillis
                }
                val minutes = millis / 60_000
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.Bottom) {
                    Text("${minutes / 60}", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = colors.labelPrimary)
                    Text(" 小时 ", style = COUITheme.textStyles.bodyM, color = colors.labelPrimary, modifier = Modifier.padding(bottom = 6.dp))
                    Text("${minutes % 60}", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = colors.labelPrimary)
                    Text(" 分钟", style = COUITheme.textStyles.bodyM, color = colors.labelPrimary, modifier = Modifier.padding(bottom = 6.dp))
                }
                val from = when (range) { 0 -> today; 1 -> today.withDayOfMonth(1); else -> null }
                val counts = watchKindCounts(records, from)
                Text(listOf(HomeSourceKind.VOD to "影视", HomeSourceKind.ANIME to "动漫", HomeSourceKind.DRAMA to "短剧")
                    .joinToString("   ") { (k, label) -> "观看$label ${counts[k] ?: 0}" },
                    style = COUITheme.textStyles.bodyXS, color = colors.labelSecondary, modifier = Modifier.padding(top = 2.dp))
                WatchLineChart(watchChartPoints(stats, today, range), Modifier.fillMaxWidth().height(150.dp).padding(top = 14.dp))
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
                                style = DiemuMaterial.CardSub, color = colors.labelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchLineChart(points: List<Pair<String, Long>>, modifier: Modifier) {
    val line = COUITheme.colorScheme.primary
    val grid = COUITheme.colorScheme.labelTertiary.copy(alpha = .25f)
    val label = COUITheme.colorScheme.labelTertiary
    val maxMinutes = (points.maxOfOrNull { it.second } ?: 0L) / 60_000.0
    Column(modifier) {
        Row(Modifier.weight(1f)) {
            Canvas(Modifier.weight(1f).fillMaxSize()) {
                for (i in 0..4) {
                    val y = size.height * i / 4f
                    drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                }
                if (points.size >= 2 && maxMinutes > 0) {
                    val maxV = points.maxOf { it.second }.toFloat()
                    val path = Path()
                    points.forEachIndexed { i, (_, v) ->
                        val x = size.width * i / (points.size - 1)
                        val y = size.height - size.height * (v / maxV) * .92f
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, line, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                } else if (points.size == 1 && maxMinutes > 0) {
                    drawCircle(line, 4.dp.toPx(), Offset(size.width / 2, size.height * .08f))
                }
            }
            Column(Modifier.padding(start = 6.dp).fillMaxSize().weight(.18f), verticalArrangement = Arrangement.SpaceBetween) {
                for (i in 4 downTo 0) Text(if (maxMinutes > 0) "%.0f 分".format(maxMinutes * i / 4) else "0 分", fontSize = 9.sp, color = label, maxLines = 1)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(points.firstOrNull()?.first.orEmpty(), fontSize = 9.sp, color = label)
            Spacer(Modifier.weight(1f))
            Text(points.lastOrNull()?.first.orEmpty(), fontSize = 9.sp, color = label, modifier = Modifier.padding(end = 40.dp))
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
