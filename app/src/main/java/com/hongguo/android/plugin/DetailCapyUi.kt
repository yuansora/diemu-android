// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hongguo.android.LocalDetailTone
import com.hongguo.android.ui.DiemuCard
import com.hongguo.android.ui.DiemuMaterial
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Search
import io.github.suqi8.coui.kmp.theme.COUITheme

/*
 * 第 5 波（settings-polish）：详情页弹窗 / 胶囊一律从详情页成对的明暗色（LocalDetailTone）取色。
 * 浅海报 → 柔和浅米底 + 深字；深海报 → 深炭底 + 亮字；绝不再出现深底黑字 / 浅底白字分裂。
 */

/** 第 5 波：详情页资源区「暂无可播放资源」高对比胶囊（跟随详情页当前明暗成对配色）。 */
@Composable
internal fun DetailEmptyResourceNotice(keyword: String) {
    val tone = LocalDetailTone.current
    val ink = tone?.ink ?: COUITheme.colorScheme.labelPrimary
    val inkSecondary = tone?.inkSecondary ?: COUITheme.colorScheme.labelSecondary
    DiemuCard(
        modifier = Modifier.fillMaxWidth().testTag("detail_empty_resource"),
        padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(COUIIcons.Search, null, tint = ink, modifier = Modifier.size(16.dp))
                Text("暂无可播放资源", color = ink,
                    style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.SemiBold))
            }
            Text("你已添加的源里没有“$keyword”", color = inkSecondary, style = COUITheme.textStyles.bodyS)
        }
    }
}

/** 详情页下方紧凑资源线卡：来源名 + 实测延迟 / 异常状态。 */
@Composable
internal fun DetailResourceLine(name: String, status: String, onClick: (() -> Unit)? = null) {
    val colors = COUITheme.colorScheme
    DiemuCard(
        onClick = onClick,
        padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = DiemuMaterial.PageMargin).testTag("detail_resource_line"),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("资源", style = COUITheme.textStyles.bodyS, color = colors.labelSecondary)
            Text(name, style = DiemuMaterial.CardTitle, color = colors.labelPrimary, modifier = Modifier.weight(1f), maxLines = 1)
            Text(status, style = COUITheme.textStyles.bodyXS,
                color = if (status == "异常" || status == "不可用") colors.error else colors.labelSecondary, maxLines = 1)
        }
    }
}
