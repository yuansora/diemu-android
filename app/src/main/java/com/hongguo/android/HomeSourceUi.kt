package com.hongguo.android

import com.hongguo.android.ui.coui.couiVerticalScroll
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.android.plugin.ClipboardImportBanner
import com.hongguo.android.plugin.HomeSource
import com.hongguo.android.plugin.HomeSourceEntry
import com.hongguo.android.plugin.HomeSourceKind
import com.hongguo.android.plugin.PluginRepository
import com.hongguo.android.plugin.VodRepository
import com.hongguo.android.plugin.formatLastVisit
import com.hongguo.android.plugin.homeSourceEntries
import com.hongguo.android.plugin.resolveHomeSource
import com.hongguo.android.ui.AppMotion
import com.hongguo.android.ui.DiemuCard
import com.hongguo.android.ui.DiemuMaterial
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.DropdownImpl
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.ListPopupColumn
import io.github.suqi8.coui.kmp.basic.PopupPositionProvider
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Add
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.Close
import io.github.suqi8.coui.kmp.icon.extended.More
import io.github.suqi8.coui.kmp.icon.extended.ExpandMore
import io.github.suqi8.coui.kmp.icon.extended.Layers
import io.github.suqi8.coui.kmp.icon.extended.Playlist
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Promotions
import io.github.suqi8.coui.kmp.icon.extended.Edit
import io.github.suqi8.coui.kmp.icon.extended.Tune
import io.github.suqi8.coui.kmp.overlay.OverlayListPopup
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.theme.COUITheme

/*
 * d11 统一首页（照 CapyPlayer 录屏 21/214c9441… 00:00–00:07）：
 *  - 首页只有一个，显示「当前主页源」；左上角源胶囊（图标 + 源名 + 展开箭头）代替原来的「首页 / 动漫 / 影视」标题与三张入口卡。
 *  - 点胶囊 → COUI OverlayBottomSheet「页面管理」：资源（每个源一行：图标、名称、类型 · 最近访问；当前主页源选中描边 + 编辑），
 *    自定义组件（首页模块开关排序），添加资源（去源管理）。
 *  - 点一行：首页原地交叉淡变换成那个源（同一个页面、同一个导航栈，不推新页），并记住，下次冷启动直接用它。
 */

/** 首页顶栏左上角的源胶囊（只在首页提供；其余页面为 null，顶栏照旧显示标题）。 */
internal val LocalHomeSourceChip = compositionLocalOf<(@Composable () -> Unit)?> { null }

internal fun HomeSourceKind.icon(): ImageVector = when (this) {
    HomeSourceKind.DRAMA -> COUIIcons.Promotions
    // d15（截图 1000026010：影视源胶囊是「图片」占位图标）：影视默认用 COUI 播放图标。
    HomeSourceKind.VOD -> COUIIcons.Play
    HomeSourceKind.ANIME -> COUIIcons.Playlist
    HomeSourceKind.RECOMMEND -> COUIIcons.Favorites
}

/** 主页源的当前状态（资源列表 + 解析后的当前源）。 */
internal data class HomeSourceState(val current: HomeSource, val entries: List<HomeSourceEntry>,
                                    val recommend: List<HomeSourceEntry> = emptyList()) {
    val currentEntry: HomeSourceEntry? get() = entries.firstOrNull { it.source == current } ?: recommend.firstOrNull { it.source == current }
    val currentName: String get() = currentEntry?.name ?: current.kind.label
}

@Composable
internal fun rememberHomeSourceState(): HomeSourceState {
    val context = LocalContext.current
    val plugins = remember(context) { PluginRepository.get(context) }
    val vod = remember(context) { VodRepository.get(context) }
    val stored by plugins.homeSource.collectAsStateWithLifecycle()
    val visits by plugins.homeVisits.collectAsStateWithLifecycle()
    val rules by plugins.rules.collectAsStateWithLifecycle()
    val pluginsLoaded by plugins.loaded.collectAsStateWithLifecycle()
    val sites by vod.sites.collectAsStateWithLifecycle()
    val vodLoaded by vod.loaded.collectAsStateWithLifecycle()
    val looks = SourceCustom.looks
    // d15：页面管理里自定义的名称在这里统一套上（源胶囊、页面管理、主页源设置、搜索框占位文字都读 entry.name）。
    val entries = remember(sites, rules, visits, looks) {
        homeSourceEntries(sites, rules, visits).map { e -> looks[e.source.encode()]?.name?.let { e.copy(name = it) } ?: e }
    }
    val blocked by vod.recommend.blocked.collectAsStateWithLifecycle()
    // d16：「推荐」组（Bangumi / 豆瓣 / TVmaze），与资源分开；被限流的本次启动内静默隐藏。
    val recommend = remember(blocked, visits, looks) {
        com.hongguo.android.plugin.recommendEntries(blocked, visits).map { e -> looks[e.source.encode()]?.name?.let { e.copy(name = it) } ?: e }
    }
    val current = remember(stored, entries, pluginsLoaded, vodLoaded, blocked) {
        resolveHomeSource(stored, entries, loaded = pluginsLoaded && vodLoaded)
    }
    return HomeSourceState(current, entries, recommend)
}

/** 切主页源：影视接口还要让影视仓库换站点（首页按它读）。 */
internal fun switchHomeSource(context: android.content.Context, source: HomeSource) {
    if (source.kind == HomeSourceKind.VOD && source.id.isNotBlank()) VodRepository.get(context).selectSite(source.id)
    PluginRepository.get(context).setHomeSource(source)
}

/**
 * 首页宿主：按当前主页源渲染，换源时同一位置交叉淡变（COUI 淡化档），不推新页、不重建导航栈。
 * 每个源各自的滚动位置等状态用 SaveableStateHolder 留着，切回来还在原处。
 */
@Composable
internal fun HomeSourceHost(model: HongguoViewModel, content: @Composable (HomeSource) -> Unit) {
    val state = rememberHomeSourceState()
    var sheet by remember { mutableStateOf(false) }
    val holder = rememberSaveableStateHolder()
    val chip: @Composable () -> Unit = { HomeSourceChip(state.currentName, state.current.kind, state.current) { sheet = true } }
    val notice = LocalAppNotice.current
    CompositionLocalProvider(LocalHomeSourceChip provides chip) {
        Box(Modifier.fillMaxSize()) {
            Crossfade(targetState = state.current, animationSpec = AppMotion.fadeSpec(), label = "homeSource",
                modifier = Modifier.fillMaxSize().testTag("home_source_host")) { source ->
                holder.SaveableStateProvider(source.encode()) { content(source) }
            }
            // 第 3 波：首页检测到剪贴板里的配置时，底部轻量提示条一键导入（避开底栏胶囊）。
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = LocalNavClearance.current + 8.dp)) {
                ClipboardImportBanner(onNotice = notice)
            }
        }
    }
    androidx.compose.runtime.SideEffect { HomeSheetState.open = sheet }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { HomeSheetState.open = false } }
    HomePageManagerSheet(sheet, state, model) { sheet = false }
}

/** COUI 的次级按钮用主题前景色和同一套材质；无模糊时仍有实色衬底，亮海报上也能读清。 */
@Composable
internal fun HomeSourceChip(name: String, kind: HomeSourceKind, source: HomeSource? = null, onClick: () -> Unit) {
    val tint = HomeInk.primary()
    Button(
        onClick = onClick,
        modifier = Modifier.testTag("home_source_chip"),
        colors = ButtonDefaults.buttonColors(color = COUITheme.colorScheme.cardBackground, contentColor = tint),
        minWidth = ButtonDefaults.MinWidthSmall,
        minHeight = 40.dp,
        insideMargin = PaddingValues(start = 6.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
    ) {
        SourceIcon(source, kind, 28.dp, 16.dp)
        Spacer(Modifier.width(8.dp))
        Text(name, color = tint, style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.SemiBold), maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Icon(COUIIcons.ExpandMore, "切换主页源", tint = tint, modifier = Modifier.padding(start = 2.dp).size(18.dp))
    }
}

/** 「页面管理」底部面板。 */
@Composable
internal fun HomePageManagerSheet(show: Boolean, state: HomeSourceState, model: HongguoViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var editing by remember { mutableStateOf<HomeSourceEntry?>(null) }
    var deleting by remember { mutableStateOf<HomeSourceEntry?>(null) }
    io.github.suqi8.coui.kmp.overlay.OverlayDialog(
        show = deleting != null,
        title = deleting?.let { "删除「${it.name}」？" },
        summary = "只删除这个资源（及它的设置），观看记录保留。",
        onDismissRequest = { deleting = null },
    ) {
        io.github.suqi8.coui.kmp.layout.DialogButtonBar(
            negative = io.github.suqi8.coui.kmp.layout.DialogButtonBarAction("取消") { deleting = null },
            positive = io.github.suqi8.coui.kmp.layout.DialogButtonBarAction("删除") {
                deleting?.let { e ->
                    when (e.source.kind) {
                        HomeSourceKind.VOD -> com.hongguo.android.plugin.VodRepository.get(context).deleteSite(e.source.id)
                        HomeSourceKind.ANIME -> com.hongguo.android.plugin.PluginRepository.get(context).deleteRule(e.source.id)
                        else -> Unit
                    }
                }
                deleting = null
            },
        )
    }
    OverlayBottomSheet(
        enablePullUp = false,
        show = show,
        title = "页面管理",
        onDismissRequest = onDismiss,
        enableNestedScroll = true,
        showDragHandle = true,
        endAction = {
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("page_manager_close")) {
                Icon(COUIIcons.Close, "关闭", tint = COUITheme.colorScheme.labelSecondary)
            }
        },
    ) {
        val now = remember(show) { System.currentTimeMillis() }
        Column(
            // d12（用户截图 1000025950：行卡片和分组标题贴着面板左右边缘）：COUI 面板自己不加内边距，内容按示例
            // BottomSheetDemo 的 SheetRowsContent 自己留左右 16dp，底部让出导航条。
            Modifier.fillMaxWidth().couiVerticalScroll(rememberScrollState()).padding(horizontal = DiemuMaterial.PageMargin)
                .padding(bottom = 16.dp).windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)).testTag("page_manager"),
            verticalArrangement = Arrangement.spacedBy(DiemuMaterial.HeaderGap),
        ) {
            val sourceRow: @Composable (HomeSourceEntry) -> Unit = { entry ->
                val selected = entry.source == state.current
                DiemuCard(
                    onClick = {
                        if (!selected) switchHomeSource(context, entry.source)
                        onDismiss()
                    },
                    selected = selected,
                    padding = PaddingValues(horizontal = DiemuMaterial.CardPadding, vertical = 10.dp),
                    modifier = Modifier.fillMaxWidth().testTag("page_manager_source"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SourceIcon(entry.source, entry.source.kind, 36.dp, 20.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(entry.name, style = DiemuMaterial.CardTitle, color = if (selected) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${entry.typeLabel} · ${if (selected) "当前主页" else formatLastVisit(entry.lastVisit, now)}",
                                style = DiemuMaterial.CardSub, color = COUITheme.colorScheme.labelSecondary, maxLines = 1)
                        }
                        // 点击整行即可切换。仅有一个可用操作时直接打开编辑面板。
                        val deletable = !selected && (entry.source.kind == HomeSourceKind.VOD || entry.source.kind == HomeSourceKind.ANIME)
                        if (!deletable) {
                            IconButton(onClick = { editing = entry }, modifier = Modifier.testTag("page_manager_source_edit")) {
                                Icon(COUIIcons.Edit, "编辑名称和图标", tint = COUITheme.colorScheme.labelSecondary)
                            }
                        } else Box {
                            var menuOpen by remember { mutableStateOf(false) }
                            IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("page_manager_source_edit")) {
                                Icon(COUIIcons.More, "更多", tint = COUITheme.colorScheme.labelSecondary)
                            }
                            OverlayListPopup(show = menuOpen, alignment = PopupPositionProvider.Align.TopEnd,
                                onDismissRequest = { menuOpen = false }) {
                                ListPopupColumn {
                                    val labels = listOf("编辑名称和图标", "删除")
                                    labels.forEachIndexed { index, label ->
                                        DropdownImpl(
                                            item = DropdownItem(text = label),
                                            optionSize = labels.size, isSelected = false, index = index,
                                            onSelectedIndexChange = { i ->
                                                menuOpen = false
                                                if (i == 0) editing = entry else deleting = entry
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            PreferenceCategory(title = "资源 · ${state.entries.size}")
            state.entries.forEach { entry -> key(entry.source) { sourceRow(entry) } }
            if (state.recommend.isNotEmpty()) {
                PreferenceCategory(title = "推荐")
                state.recommend.forEach { entry -> key(entry.source) { sourceRow(entry) } }
            }
            PreferenceCategory(title = "管理")
            Card(Modifier.fillMaxWidth()) {
                CardListGroup {
                    item {
                        ArrowPreference(
                            title = "编辑页面",
                            summary = "「${state.currentName}」的组件、顺序和视图",
                            startAction = { Icon(COUIIcons.Tune, null, Modifier.size(24.dp), tint = COUITheme.colorScheme.primary) },
                            modifier = Modifier.testTag("page_manager_modules"),
                            onClick = { onDismiss(); openPageEditor(model, state.current.encode()) },
                        )
                    }
                    item {
                        ArrowPreference(
                            title = "源管理",
                            summary = "添加或管理影视接口和动漫规则",
                            startAction = { Icon(COUIIcons.Add, null, Modifier.size(24.dp), tint = COUITheme.colorScheme.primary) },
                            modifier = Modifier.testTag("page_manager_add"),
                            onClick = { onDismiss(); model.selectTab(AppTab.SOURCE_MANAGER) },
                        )
                    }
                }
            }
        }
    }
    SourceLookSheet(editing?.let { e -> (state.entries + state.recommend).firstOrNull { it.source == e.source } ?: e }, model) { editing = null }
}

/** 设置里的「主页源」行（替代 d7–d10 的「内容模式」与「默认启动页」）：显示当前主页源，点开同一个「页面管理」。 */
@Composable
internal fun HomeSourceSetting(model: HongguoViewModel) {
    val state = rememberHomeSourceState()
    var sheet by remember { mutableStateOf(false) }
    ArrowPreference(
        title = "主页源",
        summary = "首页显示哪个源的内容；冷启动直接打开它",
        endActions = { SettingsValueText(state.currentName) },
        modifier = Modifier.testTag("settings_home_source"),
        onClick = { sheet = true },
    )
    HomePageManagerSheet(sheet, state, model) { sheet = false }
}
