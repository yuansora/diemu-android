package com.hongguo.android

import com.hongguo.android.ui.couiClickable
import com.hongguo.android.ui.AppMotion
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import com.hongguo.android.ui.coui.CouiLazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hongguo.android.ui.coui.mergedWith
import com.hongguo.android.ui.coui.panelBlur
import io.github.suqi8.coui.kmp.basic.Checkbox
import io.github.suqi8.coui.kmp.basic.FloatingEditToolbar
import io.github.suqi8.coui.kmp.basic.FloatingEditToolbarDefaults
import io.github.suqi8.coui.kmp.basic.FloatingEditToolbarItem
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.SelectAll
import io.github.suqi8.coui.kmp.icon.extended.Edit
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.theme.COUITheme
import java.util.Locale

/** 个人收藏 / 历史列表右上角的「管理」按钮（观看页的本机播放历史与收藏共用）。 */
@Composable
internal fun LibraryManageButton(managing: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.testTag("library_manage")) {
        Icon(
            imageVector = if (managing) COUIIcons.Ok else COUIIcons.Edit,
            contentDescription = if (managing) "完成管理" else "管理收藏 / 历史",
            tint = COUITheme.colorScheme.labelPrimary,
        )
    }
}

internal val LibraryEntry.completedCaption: String?
    get() = when {
        seriesCompleted -> "已看完"
        completed && episodeIndex in 1 until card.episodeCount -> "接着看第 ${episodeIndex + 1} 集"
        completed && episodeIndex > 0 -> "第 $episodeIndex 集已看完"
        else -> null
    }

private fun entryCaption(entry: LibraryEntry) = entry.completedCaption ?: when {
    entry.episodeIndex > 0 -> "第${entry.episodeIndex}集 · ${libraryPositionLabel(entry.positionMs)}"
    entry.card.episodeCount > 0 -> "${entry.card.episodeCount} 集"
    else -> "查看剧集"
}

/** One poster of the three-across library grid, shared by cloud lists and sub-pages. */
@Composable
internal fun LibraryPosterCell(
    entry: LibraryEntry,
    caption: String?,
    tag: String,
    modifier: Modifier,
    enabled: Boolean = true,
    showProgress: Boolean = false,
    selecting: Boolean = false,
    onOpen: () -> Unit,
    badge: @Composable BoxScope.() -> Unit = {},
    footer: @Composable ColumnScope.() -> Unit = {},
) {
    val anchor = rememberLaunchAnchor()
    Column(
        modifier
            .sharedContainerSource(dramaSharedKey(entry.card.id), cornerRadius = 8.dp, squircle = false)
            .launchAnchor(anchor)
            .couiClickable(enabled = enabled, role = Role.Button) {
                if (!selecting) PlayerLaunchOrigin.offer(entry.card, anchor, 8.dp, squircle = false)
                onOpen()
            }
            .testTag(tag),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Cover(entry.card.cover, Modifier.sharedPosterSource(dramaSharedKey(entry.card.id)).fillMaxWidth().aspectRatio(DramaPosterRatio)) {
            // 海报底部进度条：轨道是海报上的白色半透明，填充用 COUI primary。
            if (showProgress) WatchProgress(entry, track = Color.White.copy(alpha = .3f),
                fill = COUITheme.colorScheme.primary, modifier = Modifier.align(Alignment.BottomCenter))
            badge()
        }
        Text(entry.card.title, color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.bodyS,
            fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (caption != null) Text(caption, color = COUITheme.colorScheme.labelSecondary,
            style = COUITheme.textStyles.bodyXS, maxLines = 1, overflow = TextOverflow.Ellipsis)
        footer()
    }
}

internal fun libraryPositionLabel(positionMs: Long): String {
    val seconds = positionMs.coerceAtLeast(0) / 1000
    return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
}

// 相同的原始 ID 可能同时出现在短剧、动漫和影视中。选择跟随条目，不跟随排序或列数。
internal val LibraryEntry.selectionKey get() = "drama:${card.id}"
internal val PluginWatch.selectionKey get() = "plugin:$kind:$id"

internal class LibrarySelection(val keys: Set<String>) {
    var selected by mutableStateOf(emptySet<String>())
        private set
    var confirming by mutableStateOf(false)

    fun toggle(key: String) {
        selected = if (key in selected) selected - key else selected + key
    }

    fun toggleAll() {
        selected = if (selected == keys) emptySet() else keys
    }
}

@Composable
internal fun rememberLibrarySelection(
    managing: Boolean,
    owner: String?,
    entries: List<LibraryEntry>,
    plugins: List<PluginWatch> = emptyList(),
): LibrarySelection? {
    if (!managing) return null
    val keys = remember(entries, plugins) {
        buildSet {
            entries.forEach { add(it.selectionKey) }
            plugins.forEach { add(it.selectionKey) }
        }
    }
    // 若账号或可移除的范围变更，旧的选择和确认框随之失效。
    return remember(owner, keys) { if (keys.isEmpty()) null else LibrarySelection(keys) }
}

@Composable
internal fun LibrarySelectionBar(selection: LibrarySelection) {
    val count = selection.selected.size
    FloatingEditToolbar(modifier = Modifier.navigationBarsPadding()) {
        FloatingEditToolbarItem(
            onClick = selection::toggleAll,
            icon = COUIIcons.SelectAll,
            label = if (selection.selected == selection.keys) "取消全选" else "全选",
            modifier = Modifier.testTag("library_select_all"),
        )
        FloatingEditToolbarItem(
            onClick = { selection.confirming = true },
            icon = COUIIcons.Delete,
            label = if (count > 0) "移除 $count 项" else "移除",
            enabled = count > 0,
            colors = FloatingEditToolbarDefaults.itemColors(contentColor = COUITheme.colorScheme.error),
            modifier = Modifier.testTag("library_remove_selected"),
        )
    }
}

/** The unified history and local favorites pages share this three-column grid. */
@Composable
internal fun LocalLibraryList(
    entries: List<LibraryEntry>,
    history: Boolean,
    managing: Boolean,
    model: HongguoViewModel,
    modifier: Modifier,
    error: String?,
    hostPadding: PaddingValues,
    pluginItems: List<PluginWatch> = emptyList(),
    selection: LibrarySelection? = null,
) {
    val kind = if (history) "history" else "favorites"
    val itemPrefix = if (history) "history" else "favorite"
    // 横屏一行 6 个，竖屏仍是 3 个。
    val columns = if (isWideLayout()) 6 else 3
    CouiLazyColumn(
        modifier.testTag("${kind}_list"),
        contentPadding = hostPadding.mergedWith(PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp)),
    ) {
        if (error != null) item { FailurePanel(error, model::reloadLibrary, "${kind}_storage_retry") }
        if (selection != null) item {
            Text(when {
                history -> "点按选择，从本设备移除"
                selection.keys.size < entries.size -> "仅本机独有的收藏可多选，账号收藏请逐项移除"
                else -> "点按选择要移除的本机收藏"
            }, color = COUITheme.colorScheme.labelSecondary,
                style = COUITheme.textStyles.bodyXS, modifier = Modifier.padding(bottom = 8.dp))
        }
        if (entries.isEmpty() && pluginItems.isEmpty() && error == null) item {
            EmptyPrompt(
                if (history) "还没有观看记录" else "还没有收藏的剧集",
                if (history) "开始播放后，这里会记住集数和进度。" else "在剧集详情或播放器中收藏，喜欢的故事就会留在这里。",
            )
        }
        // d15（「这里不要只展示短剧」）：观看历史聚合影视 / 动漫记录，按最近观看时间混排；每格注明来源。
        val mixed: List<Any> = if (pluginItems.isEmpty()) entries else {
            (entries.map { it.updatedAt to it } + pluginItems.map { it.updatedAt to it })
                .sortedByDescending { it.first }.map { it.second }
        }
        itemsIndexed(mixed.chunked(columns), key = { _, row -> row.first().libraryKey() }) { rowIndex, row ->
            Row(
                Modifier.fillMaxWidth().animateItem(fadeInSpec = AppMotion.fadeSpec(),
                    placementSpec = AppMotion.offsetSpring(), fadeOutSpec = AppMotion.fadeSpec()).padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEachIndexed { column, item ->
                    val index = rowIndex * columns + column
                    val key = item.libraryKey()
                    val picker = selection?.takeIf { key in it.keys }
                    val checked = picker != null && key in picker.selected
                    val tile = Modifier.weight(1f).then(if (picker == null) Modifier else Modifier.semantics { selected = checked })
                    val tag = "${itemPrefix}_item_$index"
                    val badge: @Composable BoxScope.() -> Unit = {
                        if (picker != null) {
                            Box(Modifier.align(Alignment.TopStart).padding(8.dp)
                                .background(COUITheme.colorScheme.background, CircleShape)) {
                                Checkbox(state = if (checked) ToggleableState.On else ToggleableState.Off, onClick = null)
                            }
                        }
                        if (managing && selection?.selected.isNullOrEmpty()) {
                            val title = if (item is PluginWatch) item.title else (item as LibraryEntry).card.title
                            RemoveBadge(
                                if (history) "从本设备移除《$title》的观看记录" else "取消收藏$title",
                                Modifier.align(Alignment.TopEnd).testTag("${itemPrefix}_remove_$index"),
                            ) {
                                when {
                                    item is PluginWatch -> item.remove()
                                    history -> model.removeHistory((item as LibraryEntry).card.id)
                                    else -> model.removeFavorite((item as LibraryEntry).card)
                                }
                            }
                        }
                    }
                    if (item is PluginWatch) {
                        val watch = if (picker == null) item else item.copy(open = { picker.toggle(key) })
                        PluginWatchCell(watch, tag, tile, badge = badge)
                    } else {
                        val entry = item as LibraryEntry
                        val caption = entryCaption(entry)
                        LibraryPosterCell(
                            entry = entry,
                            caption = if (pluginItems.isEmpty()) caption else "短剧 · $caption",
                            tag = tag,
                            modifier = tile,
                            enabled = picker != null || selection?.selected.isNullOrEmpty(),
                            showProgress = history,
                            selecting = picker != null,
                            onOpen = { if (picker != null) picker.toggle(key) else model.openLibraryShared(entry) },
                            badge = badge,
                        )
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private fun Any.libraryKey() = if (this is PluginWatch) selectionKey else (this as LibraryEntry).selectionKey

@Composable
internal fun LocalRemovalDialog(
    history: Boolean,
    selectedCount: Int? = null,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val kind = if (history) "history" else "favorites"
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    OverlayDialog(
        show = true,
        title = when {
            selectedCount != null -> "移除所选的 $selectedCount 项？"
            history -> "清空观看历史？"
            else -> "清空全部收藏？"
        },
        summary = when {
            history && selectedCount != null -> "仅从本设备移除所选观看记录，账号云端记录仍会保留。"
            selectedCount != null -> "将移除所选的本机收藏。"
            history -> "从本设备移除当前列表中的全部观看记录，账号云端记录仍会保留。"
            else -> "将移除当前列表中的全部收藏。"
        },
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        onDismissRequest = onDismiss,
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction("取消", onClick = onDismiss),
            positive = null,
            // COUI 第二十轮（B9）：清空是破坏性操作，按 COUI 规范放 neutral 槽（库画成错误红色），
            // 不再用主色实心的 recommended 按钮。两个按钮仍并排。
            neutral = DialogButtonBarAction(if (selectedCount == null) "确认清空" else "确认移除") {
                onDismiss()
                onConfirm()
            },
            // DialogButtonBar 没有单按钮 testTag，确认按钮的 tag 落在按钮栏上。
            modifier = Modifier.testTag(if (selectedCount == null) "confirm_clear_$kind" else "confirm_remove_$kind"),
        )
    }
}
