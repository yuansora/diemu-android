package com.hongguo.android

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.hongguo.android.plugin.HomeSource
import com.hongguo.android.plugin.HomeSourceEntry
import com.hongguo.android.plugin.HomeSourceKind
import com.hongguo.android.plugin.PluginRepository
import com.hongguo.android.plugin.VodRepository
import com.hongguo.android.ui.DiemuMaterial
import com.hongguo.android.ui.couiClickable
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.basic.TextFieldMode
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Album
import io.github.suqi8.coui.kmp.icon.extended.Community
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.Home
import io.github.suqi8.coui.kmp.icon.extended.Image
import io.github.suqi8.coui.kmp.icon.extended.Music
import io.github.suqi8.coui.kmp.icon.extended.Photos
import io.github.suqi8.coui.kmp.icon.extended.Playlist
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Promotions
import io.github.suqi8.coui.kmp.icon.extended.Recording
import io.github.suqi8.coui.kmp.icon.extended.Store
import io.github.suqi8.coui.kmp.icon.extended.Theme
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.theme.COUITheme
import java.io.File

/** d15：页面管理可选的内置图标（COUI 扩展图标，画在主题色圆上，与默认图标同一写法）。 */
internal val SourceBuiltinIcons: List<Pair<String, ImageVector>> = listOf(
    "promotions" to COUIIcons.Promotions,
    "play" to COUIIcons.Play,
    "image" to COUIIcons.Image,
    "playlist" to COUIIcons.Playlist,
    "recording" to COUIIcons.Recording,
    "photos" to COUIIcons.Photos,
    "album" to COUIIcons.Album,
    "music" to COUIIcons.Music,
    "favorites" to COUIIcons.Favorites,
    "store" to COUIIcons.Store,
    "home" to COUIIcons.Home,
    "theme" to COUIIcons.Theme,
    "community" to COUIIcons.Community,
)

/** 资源图标：自定义的图片 / 海报裁成圆；内置图标或默认类型图标画在主题色圆上（d11 原样的 36dp / 20dp）。 */
@Composable
internal fun SourceIcon(source: HomeSource?, kind: HomeSourceKind, size: Dp, glyph: Dp, modifier: Modifier = Modifier) {
    val icon = source?.let { SourceCustom.looks[it.encode()]?.icon }
    val colors = COUITheme.colorScheme
    val image: Any? = when {
        icon == null -> null
        icon.startsWith("file:") -> File(icon.removePrefix("file:"))
        icon.startsWith("url:") -> icon.removePrefix("url:")
        else -> null
    }
    if (image != null) {
        AsyncImage(image, null, contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(CircleShape).background(colors.container4))
        return
    }
    val vector = icon?.takeIf { it.startsWith("builtin:") }?.removePrefix("builtin:")
        ?.let { k -> SourceBuiltinIcons.firstOrNull { it.first == k }?.second } ?: kind.icon()
    Box(modifier.size(size).clip(CircleShape).background(colors.primary), contentAlignment = Alignment.Center) {
        Icon(vector, null, tint = colors.onPrimary, modifier = Modifier.size(glyph))
    }
}

/** 这个源最近看过的一部的海报（「用最近观看的海报」作图标）；没有记录为 null。 */
@Composable
private fun rememberRecentPoster(source: HomeSource?, model: HongguoViewModel): String? {
    val context = LocalContext.current
    val plugins = remember(context) { PluginRepository.get(context) }
    val vod = remember(context) { VodRepository.get(context) }
    val anime by plugins.animeHistory.collectAsStateWithLifecycle()
    val vodHistory by vod.history.collectAsStateWithLifecycle()
    val meta by vod.bangumi.meta.collectAsStateWithLifecycle()
    val state by model.state.collectAsStateWithLifecycle()
    return when (source?.kind) {
        null, HomeSourceKind.RECOMMEND -> null
        HomeSourceKind.DRAMA -> state.history.firstOrNull { it.card.cover.isNotBlank() }?.card?.cover
        HomeSourceKind.VOD -> vodHistory.firstOrNull { it.siteId == source.id && it.pic.isNotBlank() }?.pic
        HomeSourceKind.ANIME -> {
            val titles = anime.filter { it.ruleName == source.id }.map { it.title.trim() }
            LaunchedEffect(titles.firstOrNull()) { titles.firstOrNull()?.let { vod.bangumi.ensure(it) } }
            titles.firstNotNullOfOrNull { meta[it]?.cover?.takeIf(String::isNotBlank) }
        }
    }
}

/**
 * d15「自定义资源」面板（从页面管理每行的编辑钮打开）：预览、名称（COUI 输入框）、图标（相册选图 / 最近观看的海报 /
 * 内置图标）、恢复默认。改完立即生效、持久化。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SourceLookSheet(entry: HomeSourceEntry?, model: HongguoViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // 关闭动画期间保留最后一次的内容，不闪空。
    var last by remember { mutableStateOf<HomeSourceEntry?>(null) }
    if (entry != null) last = entry
    val shown = entry ?: last
    val key = shown?.source?.encode().orEmpty()
    val look = SourceCustom.lookOf(key)
    var nameDraft by remember(key, entry != null) { mutableStateOf(look.name ?: shown?.defaultName.orEmpty()) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && key.isNotEmpty()) SourceCustom.importImage(context, key, uri)?.let { SourceCustom.setIcon(key, it) }
    }
    val recent = rememberRecentPoster(shown?.source, model)
    val commitName = { if (key.isNotEmpty()) SourceCustom.rename(key, if (nameDraft.trim() == shown?.defaultName) "" else nameDraft) }
    OverlayBottomSheet(
        enablePullUp = false,
        show = entry != null,
        title = "自定义资源",
        onDismissRequest = { commitName(); onDismiss() },
        enableNestedScroll = false,
    ) {
        if (shown == null) return@OverlayBottomSheet
        Column(
            Modifier.fillMaxWidth().padding(horizontal = DiemuMaterial.PageMargin).padding(bottom = 16.dp)
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)).testTag("source_look_sheet"),
            verticalArrangement = Arrangement.spacedBy(DiemuMaterial.HeaderGap),
        ) {
            // 预览：和源胶囊、页面管理里显示的一样。
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center) {
                SourceIcon(shown.source, shown.source.kind, 56.dp, 28.dp)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(nameDraft.trim().ifBlank { shown.defaultName }, style = COUITheme.textStyles.headlineXS,
                        color = COUITheme.colorScheme.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${shown.typeLabel} · 原名 ${shown.defaultName}", style = DiemuMaterial.CardSub,
                        color = COUITheme.colorScheme.labelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            SheetHeader("名称")
            TextField(
                value = nameDraft,
                onValueChange = { nameDraft = it.take(20) },
                label = shown.defaultName,
                backgroundMode = TextFieldMode.Rectangle,
                showClearButton = true,
                singleLine = true,
                maxCount = 20,
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { commitName() }),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                modifier = Modifier.fillMaxWidth().testTag("source_look_name"),
            )
            SheetHeader("图标")
            Card(Modifier.fillMaxWidth()) {
                CardListGroup {
                    item {
                        BasicComponent(title = "从相册选择", summary = "选一张图，裁成圆形显示",
                            onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            modifier = Modifier.testTag("source_look_gallery"))
                    }
                    if (recent != null) item {
                        BasicComponent(title = "用最近观看的海报", summary = "这个源里最近看过的一部",
                            startAction = {
                                AsyncImage(recent, null, contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(28.dp).clip(CircleShape).background(COUITheme.colorScheme.container4))
                            },
                            onClick = { SourceCustom.setIcon(key, "url:$recent") },
                            modifier = Modifier.testTag("source_look_poster"))
                    }
                }
            }
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), maxItemsInEachRow = 6) {
                SourceBuiltinIcons.forEach { (k, vector) ->
                    val selected = look.icon == "builtin:$k" || (look.icon == null && vector == shown.source.kind.icon())
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .then(if (selected) Modifier.border(2.dp, COUITheme.colorScheme.primary, CircleShape) else Modifier)
                            .couiClickable { SourceCustom.setIcon(key, if (vector == shown.source.kind.icon()) null else "builtin:$k") }
                            .testTag("source_look_icon_$k"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(36.dp).clip(CircleShape).background(COUITheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                            Icon(vector, null, tint = COUITheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
            if (!look.isDefault || nameDraft.trim() != shown.defaultName) Card(Modifier.fillMaxWidth()) {
                CardListGroup {
                    item {
                        BasicComponent(title = "恢复默认", summary = "用源自己的名称和类型图标",
                            onClick = { SourceCustom.reset(key); nameDraft = shown.defaultName },
                            modifier = Modifier.testTag("source_look_reset"))
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetHeader(title: String) {
    Text(title, Modifier.padding(top = 4.dp, start = DiemuMaterial.CardPadding),
        style = COUITheme.textStyles.bodyS.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
        color = COUITheme.colorScheme.labelSecondary)
}
