package com.hongguo.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.android.plugin.AnimeSearchItem
import com.hongguo.android.plugin.HomeSource
import com.hongguo.android.plugin.HomeSourceKind
import com.hongguo.android.plugin.PluginRepository
import com.hongguo.android.plugin.VodItem
import com.hongguo.android.plugin.VodRepository
import com.hongguo.android.ui.couiClickable
import io.github.suqi8.coui.kmp.basic.LinearProgressIndicator
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * d15（用户截图 1000025996「我的」页：「这里不要只展示短剧」）：影视接口与动漫规则的观看记录，和短剧记录一起出现在
 * 「继续追剧」大卡与「观看历史」里。[sourceName] 是页面管理里的名称（含自定义名）。
 */
internal data class PluginWatch(
    val id: String,
    val kind: HomeSourceKind,
    val title: String,
    val cover: String,
    val sourceName: String,
    val episodeName: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val open: () -> Unit,
    val remove: () -> Unit,
) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(.03f, 1f) else .05f
    val caption: String get() = listOf(sourceName, episodeName).filter { it.isNotBlank() }.joinToString(" · ")
    val progressCaption: String get() = when {
        episodeName.isNotBlank() && durationMs > 0 -> "$episodeName · 已看 ${(fraction * 100).toInt().coerceIn(1, 100)}%"
        episodeName.isNotBlank() -> episodeName
        positionMs > 0 -> "看到 ${libraryPositionLabel(positionMs)}"
        else -> "查看详情"
    }
}

/** 所有影视 / 动漫观看记录，新的在前。动漫没有封面，按标题取 Bangumi 海报（和动漫详情同一来源）。 */
@Composable
internal fun rememberPluginWatches(model: HongguoViewModel): List<PluginWatch> {
    if (!BuildConfig.DIEMU_BRAND) return emptyList()
    val context = LocalContext.current
    val plugins = remember(context) { PluginRepository.get(context) }
    val vod = remember(context) { VodRepository.get(context) }
    val anime by plugins.animeHistory.collectAsStateWithLifecycle()
    val vodHistory by vod.history.collectAsStateWithLifecycle()
    val meta by vod.bangumi.meta.collectAsStateWithLifecycle()
    val home = rememberHomeSourceState()
    val nameOf = { source: HomeSource -> home.entries.firstOrNull { it.source == source }?.name ?: source.id.ifBlank { source.kind.label } }
    LaunchedEffect(anime.map { it.title }) { anime.forEach { vod.bangumi.ensure(it.title.trim()) } }
    return remember(anime, vodHistory, meta, home.entries) {
        val a = anime.map { e ->
            val subject = meta[e.title.trim()]
            val cover = subject?.cover.orEmpty()
            PluginWatch(e.id, HomeSourceKind.ANIME, e.title, cover, nameOf(HomeSource(HomeSourceKind.ANIME, e.ruleName)),
                e.episodeName, e.positionMs, e.durationMs, e.updatedAt,
                open = {
                    plugins.openAnimeSubject(e.title, subject, AnimeSearchItem(e.ruleName, e.title, e.src), e.road)
                    model.openPluginShared(AppTab.ANIME_DETAIL, cover.ifBlank { null })
                },
                remove = { plugins.removeAnimeHistory(e.id) })
        }
        val v = vodHistory.map { e ->
            PluginWatch(e.id, HomeSourceKind.VOD, e.title, e.pic, nameOf(HomeSource(HomeSourceKind.VOD, e.siteId)),
                e.episodeName, e.positionMs, e.durationMs, e.updatedAt,
                open = {
                    vod.openVod(VodItem(e.siteId, e.vodId, e.title, e.pic), e.road)
                    model.openPluginShared(AppTab.VOD_DETAIL, e.pic.ifBlank { null })
                },
                remove = { vod.removeHistory(e.id) })
        }
        (a + v).sortedByDescending { it.updatedAt }
    }
}

/** 观看历史网格里的一格（影视 / 动漫）：和短剧格同一版式——海报 + 底部进度 + 标题 + 「来源 · 集」。 */
@Composable
internal fun PluginWatchCell(
    item: PluginWatch,
    tag: String,
    modifier: Modifier,
    enabled: Boolean = true,
    badge: @Composable BoxScope.() -> Unit = {},
) {
    Column(
        modifier.couiClickable(enabled = enabled, role = Role.Button, onClick = item.open).testTag(tag),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Cover(item.cover, Modifier.fillMaxWidth().aspectRatio(DramaPosterRatio), ContentScale.Crop) {
            LinearProgressIndicator(
                progress = item.fraction,
                modifier = Modifier.align(Alignment.BottomCenter),
                colors = ProgressIndicatorDefaults.progressIndicatorColors(
                    foregroundColor = COUITheme.colorScheme.primary, backgroundColor = Color.White.copy(alpha = .3f)),
                height = 3.dp,
            )
            badge()
        }
        Text(item.title, color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.bodyS,
            fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(item.caption, color = COUITheme.colorScheme.labelSecondary,
            style = COUITheme.textStyles.bodyXS, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
