package com.hongguo.android.plugin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.hongguo.android.ui.AppearFade
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.EmptyState
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Image
import io.github.suqi8.coui.kmp.icon.extended.ChevronForward
import io.github.suqi8.coui.kmp.icon.extended.Playlist
import io.github.suqi8.coui.kmp.icon.extended.ScreenMirroring
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * 混合模式下首页插入的「动漫 / 电视」入口（MainActivity 只在混合模式提供，其余模式为 null，短剧页面完全不变）。
 */
internal val LocalPluginHomeEntries = compositionLocalOf<(@Composable () -> Unit)?> { null }

/** 混合模式下红果搜索结果后面追加的插件源结果（参数是已提交的关键词）。 */
internal val LocalPluginSearchSection = compositionLocalOf<(@Composable (String) -> Unit)?> { null }

/** 没有源时的 COUI 空状态，带「去源管理」按钮。 */
@Composable
internal fun PluginEmptyState(title: String, subtitle: String, modifier: Modifier = Modifier, onOpenSources: () -> Unit) {
    AppearFade {
        EmptyState(
            title = title,
            modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 40.dp).testTag("plugin_empty"),
            subtitle = subtitle,
            actionText = "去源管理",
            onActionClick = onOpenSources,
        )
    }
}

/** 混合模式首页的两张入口卡片（COUI Card，图标 + 标题 + 数量）。 */
@Composable
internal fun PluginEntriesRow(onVod: () -> Unit, onAnime: () -> Unit, onTv: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val rules by repo.rules.collectAsStateWithLifecycle()
    val playlists by repo.playlists.collectAsStateWithLifecycle()
    val vodSites by remember(context) { VodRepository.get(context) }.sites.collectAsStateWithLifecycle()
    Row(modifier.fillMaxWidth().testTag("plugin_entries"), horizontalArrangement = Arrangement.spacedBy(com.hongguo.android.ui.DiemuMaterial.ItemGap)) {
        PluginEntryCard("影视", if (vodSites.isEmpty()) "未添加接口" else "${vodSites.count { it.enabled }} 个接口",
            COUIIcons.Image, onVod, Modifier.weight(1f).testTag("plugin_entry_vod"))
        PluginEntryCard("动漫", if (rules.isEmpty()) "未添加规则" else "${rules.count { it.enabled }} 条规则",
            COUIIcons.Playlist, onAnime, Modifier.weight(1f).testTag("plugin_entry_anime"))
        PluginEntryCard("电视", if (playlists.isEmpty()) "未添加直播源" else "${playlists.sumOf { it.channelCount }} 个频道",
            COUIIcons.ScreenMirroring, onTv, Modifier.weight(1f).testTag("plugin_entry_tv"))
    }
}

/**
 * d10：三张并排入口卡原来是「图标 | 标题+副标 | 箭头」横排，1/3 屏宽里标题只剩十几 dp，被挤成竖排「影/视」。
 * 改成竖排布局（图标在上、标题、副标），材质 = 材质表内容卡。
 */
@Composable
private fun PluginEntryCard(title: String, summary: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
                            onClick: () -> Unit, modifier: Modifier) {
    com.hongguo.android.ui.DiemuCard(onClick = onClick, modifier = modifier) {
        Icon(icon, null, tint = COUITheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        androidx.compose.foundation.layout.Spacer(Modifier.size(10.dp))
        Text(title, style = com.hongguo.android.ui.DiemuMaterial.CardTitle.copy(fontSize = COUITheme.textStyles.bodyL.fontSize),
            color = COUITheme.colorScheme.labelPrimary, maxLines = 1, softWrap = false)
        Text(summary, style = com.hongguo.android.ui.DiemuMaterial.CardSub, color = COUITheme.colorScheme.labelSecondary,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** 频道台标（M3U tvg-logo）；没有台标时显示 COUI 图标。 */
@Composable
internal fun ChannelLogo(url: String, modifier: Modifier = Modifier) {
    Box(modifier.size(40.dp).clip(SquircleShape(10.dp)), contentAlignment = Alignment.Center) {
        Icon(COUIIcons.ScreenMirroring, null, tint = COUITheme.colorScheme.labelTertiary, modifier = Modifier.size(22.dp))
        if (url.isNotBlank()) {
            val context = LocalContext.current
            val request = remember(context, url) { ImageRequest.Builder(context).data(url).crossfade(com.hongguo.android.ui.AppMotion.ImageCrossfadeMillis).build() }
            AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}

internal fun formatDate(ms: Long): String {
    if (ms <= 0L) return "未知"
    // Kazumi 仓库的 lastUpdate 是毫秒；个别仓库写秒，按位数区分。
    val millis = if (ms < 100_000_000_000L) ms * 1000 else ms
    return java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA).format(java.util.Date(millis))
}

internal fun formatClock(ms: Long): String =
    java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA).format(java.util.Date(ms))

internal fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600; val m = total % 3600 / 60; val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
