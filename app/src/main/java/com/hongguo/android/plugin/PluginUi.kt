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

// d11：首页三张入口卡（影视 / 动漫 / 电视）与电视台标已删除——首页只有一个，用左上角源胶囊切主页源。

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
