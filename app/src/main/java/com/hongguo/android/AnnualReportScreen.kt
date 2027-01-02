// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.android.plugin.PluginRepository
import com.hongguo.android.plugin.VodRepository
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.couiVerticalScroll
import com.hongguo.android.ui.coui.isWideWindow
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Months
import io.github.suqi8.coui.kmp.theme.COUITheme

@Composable
internal fun AnnualReportScreen(state: HongguoUiState, model: HongguoViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val plugins = remember(context) { PluginRepository.get(context) }
    val vod = remember(context) { VodRepository.get(context) }
    val stats by model.watchStats.state.collectAsStateWithLifecycle()
    val vodHistory by vod.history.collectAsStateWithLifecycle()
    val animeHistory by plugins.animeHistory.collectAsStateWithLifecycle()
    val year = remember { AnnualReportBuilder.currentYear() }
    val data = remember(stats, state.history, vodHistory, animeHistory, year) {
        AnnualReportBuilder.build(year, stats, AnnualReportBuilder.entries(state.history, vodHistory, animeHistory))
    }
    CouiPageScaffold(title = "年度观影报告", onBack = onBack, wide = isWideWindow(),
        modifier = Modifier.fillMaxSize().testTag("annual_report_screen")) { page ->
        Column(Modifier.fillMaxSize().couiVerticalScroll(rememberScrollState()).padding(page.contentPadding)
            .padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("$year 年", style = COUITheme.textStyles.headlineM.copy(fontWeight = FontWeight.Bold),
                color = COUITheme.colorScheme.labelPrimary, modifier = Modifier.testTag("annual_report_year"))
            if (!data.hasData) {
                Card(modifier = Modifier.fillMaxWidth().testTag("annual_report_empty"), cornerRadius = 20.dp) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 42.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(COUIIcons.Months, null, tint = COUITheme.colorScheme.labelTertiary, modifier = Modifier.size(36.dp))
                        Text("今年还没有观看记录", style = COUITheme.textStyles.bodyM, color = COUITheme.colorScheme.labelSecondary)
                    }
                }
                return@Column
            }
            // 总时长 + 部数 / 集数 / 最常看类型
            Card(modifier = Modifier.fillMaxWidth().testTag("annual_report_summary"), cornerRadius = 20.dp) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("观看时长", style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
                    Text(formatWatchDuration(data.totalMillis), style = COUITheme.textStyles.headlineL.copy(fontWeight = FontWeight.Bold, fontSize = 30.sp),
                        color = COUITheme.colorScheme.labelPrimary, modifier = Modifier.testTag("annual_report_total"))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ReportStat("部数", "${data.worksCount}", "annual_report_works", Modifier.weight(1f))
                ReportStat("集数", "${data.episodesCount}", "annual_report_episodes", Modifier.weight(1f))
                ReportStat("最常看", data.topKind?.label ?: "—", "annual_report_kind", Modifier.weight(1f))
            }
            // 月度分布柱状图（纯 Compose，无第三方图表）
            Card(modifier = Modifier.fillMaxWidth().testTag("annual_report_months"), cornerRadius = 20.dp) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("月度分布", style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.SemiBold),
                        color = COUITheme.colorScheme.labelPrimary)
                    val max = data.monthlyMillis.maxOrNull()?.coerceAtLeast(1L) ?: 1L
                    Row(Modifier.fillMaxWidth().height(120.dp), verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        data.monthlyMillis.forEachIndexed { index, millis ->
                            val fraction = (millis.toFloat() / max).coerceIn(0f, 1f)
                            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Bottom) {
                                Box(Modifier.fillMaxWidth().fillMaxHeight((fraction * .88f).coerceAtLeast(if (millis > 0) .04f else .01f))
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (millis > 0) COUITheme.colorScheme.primary else COUITheme.colorScheme.container4))
                                Text("${index + 1}", style = COUITheme.textStyles.bodyXS.copy(fontWeight = FontWeight.Medium),
                                    color = COUITheme.colorScheme.labelSecondary,
                                    modifier = Modifier.padding(top = 3.dp).testTag("annual_report_month_${index + 1}"))
                            }
                        }
                    }
                }
            }
            if (data.topWorks.isNotEmpty()) {
                Card(modifier = Modifier.fillMaxWidth().testTag("annual_report_works"), cornerRadius = 20.dp) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("常看作品", style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.SemiBold),
                            color = COUITheme.colorScheme.labelPrimary)
                        data.topWorks.forEach { (title, count) ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(title, Modifier.weight(1f), style = COUITheme.textStyles.bodyS,
                                    color = COUITheme.colorScheme.labelPrimary, maxLines = 1)
                                Text("$count 条记录", style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary)
                            }
                        }
                    }
                }
            }
            Text("统计仅来自本机观看记录", style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelTertiary,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ReportStat(label: String, value: String, tag: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier.testTag(tag), cornerRadius = 18.dp) {
        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = COUITheme.textStyles.headlineS.copy(fontWeight = FontWeight.Bold),
                color = COUITheme.colorScheme.labelPrimary, maxLines = 1)
            Text(label, style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary)
        }
    }
}
