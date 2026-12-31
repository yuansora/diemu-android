package com.hongguo.android

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.hongguo.android.ui.couiClickable
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Add
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.Close
import io.github.suqi8.coui.kmp.icon.extended.Edit
import io.github.suqi8.coui.kmp.icon.extended.More
import io.github.suqi8.coui.kmp.icon.extended.ExpandMore
import io.github.suqi8.coui.kmp.icon.extended.Image
import io.github.suqi8.coui.kmp.icon.extended.Layers
import io.github.suqi8.coui.kmp.icon.extended.Playlist
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Promotions
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.icon.extended.Tune
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.theme.COUITheme

/*
 * d11 统一首页（照 CapyPlayer 录屏 21/214c9441… 00:00–00:07）：
 *  - 首页只有一个，显示「当前主页源」；左上角源胶囊（图标 + 源名 + 展开箭头）代替原来的「首页 / 动漫 / 影视」标题与三张入口卡。
 *  - 点胶囊 → COUI OverlayBottomSheet「页面管理」：资源（每个源一行：图标、名称、类型 · 最近访问；当前主页源选中描边 + 设置），
 *    自定义组件（首页模块开关排序），添加资源（去源管理）。
 *  - 点一行：首页原地交叉淡变换成那个源（同一个页面、同一个导航栈，不推新页），并记住，下次冷启动直接用它。
 */

/** 首页顶栏左上角的源胶囊（只在首页提供；其余页面为 null，顶栏照旧显示标题）。参数 = 当前图标 / 文字色（压在大图上为白）。 */
internal val LocalHomeSourceChip = compositionLocalOf<(@Composable (Color) -> Unit)?> { null }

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
    val chip: @Composable (Color) -> Unit = { tint -> HomeSourceChip(state.currentName, state.current.kind, tint, state.current) { sheet = true } }
    CompositionLocalProvider(LocalHomeSourceChip provides chip) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        Crossfade(targetState = state.current, animationSpec = AppMotion.fadeSpec(), label = "homeSource",
            modifier = Modifier.fillMaxSize().testTag("home_source_host")) { source ->
            holder.SaveableStateProvider(source.encode()) { content(source) }
        }
        // d22 元旦彩蛋：0:00 时轮播区域（首页上半）升起柔光粒子；只画不收触摸。
        if (BuildConfig.DIEMU_BRAND) NewYearParticles(Modifier.fillMaxWidth().fillMaxHeight(.56f))
        }
    }
    androidx.compose.runtime.SideEffect { HomeSheetState.open = sheet }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { HomeSheetState.open = false } }
    HomePageManagerSheet(sheet, state, model) { sheet = false }
}

/** 左上角源胶囊（CapyPlayer：头像 + 源名；这里 = 类型图标圆 + 源名 + 展开箭头，按压用 COUI 反馈）。 */
@Composable
internal fun HomeSourceChip(name: String, kind: HomeSourceKind, tint: Color, source: HomeSource? = null, onClick: () -> Unit) {
    val colors = COUITheme.colorScheme
    Row(
        Modifier.clip(CircleShape).couiClickable(onClick = onClick).padding(start = 2.dp, end = 6.dp).heightIn(min = 40.dp)
            .testTag("home_source_chip"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SourceIcon(source, kind, 28.dp, 16.dp)
        Spacer(Modifier.width(8.dp))
        // d22 元旦彩蛋：12-31 23:59:50 起胶囊里的源名换成倒计时。
        val countdown = if (BuildConfig.DIEMU_BRAND) NewYearEgg.countdown.value else null
        Text(if (countdown != null) "新年倒计时 $countdown" else name, color = tint, style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.SemiBold), maxLines = 1,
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
        show = show,
        title = "页面管理",
        onDismissRequest = onDismiss,
        enableNestedScroll = false,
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
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = DiemuMaterial.PageMargin)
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
                    padding = androidx.compose.foundation.layout.PaddingValues(horizontal = DiemuMaterial.CardPadding, vertical = 10.dp),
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
                        // d19（照卡皮巴拉录屏资源卡「…」菜单，只放已有能力）：编辑（名称）、更换图标（同一张「自定义资源」面板）、
                        // 设为首页、删除（只有用户自己加的影视接口 / 动漫规则可删，先确认）。原来的编辑钮并进这里。
                        Box {
                            var menuOpen by remember { mutableStateOf(false) }
                            IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("page_manager_source_edit")) {
                                Icon(COUIIcons.More, "更多", tint = COUITheme.colorScheme.labelSecondary)
                            }
                            val deletable = !selected && (entry.source.kind == HomeSourceKind.VOD || entry.source.kind == HomeSourceKind.ANIME)
                            val labels = listOfNotNull("编辑", "更换图标", if (!selected) "设为首页" else null, if (deletable) "删除" else null)
                            io.github.suqi8.coui.kmp.overlay.OverlayListPopup(show = menuOpen, alignment = io.github.suqi8.coui.kmp.basic.PopupPositionProvider.Align.TopEnd,
                                onDismissRequest = { menuOpen = false }) {
                                io.github.suqi8.coui.kmp.basic.ListPopupColumn {
                                    labels.forEachIndexed { index, label ->
                                        io.github.suqi8.coui.kmp.basic.DropdownImpl(
                                            item = io.github.suqi8.coui.kmp.basic.DropdownItem(text = label),
                                            optionSize = labels.size, isSelected = false, index = index,
                                            onSelectedIndexChange = { i ->
                                                menuOpen = false
                                                when (labels[i]) {
                                                    "编辑", "更换图标" -> editing = entry
                                                    "设为首页" -> { switchHomeSource(context, entry.source); onDismiss() }
                                                    "删除" -> deleting = entry
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        if (selected && entry.source.kind != HomeSourceKind.RECOMMEND) IconButton(
                            onClick = {
                                onDismiss()
                                model.selectTab(if (entry.source.kind == HomeSourceKind.DRAMA) AppTab.THEME_STYLE else AppTab.SOURCE_MANAGER)
                            },
                            modifier = Modifier.testTag("page_manager_source_settings"),
                        ) { Icon(COUIIcons.Settings, "设置", tint = COUITheme.colorScheme.labelSecondary) }
                    }
                }
            }
            PageManagerHeader("资源", state.entries.size)
            state.entries.forEach { entry -> sourceRow(entry) }
            // d16：独立的「推荐」组（只推荐、不播放），与用户自己的资源分开。
            if (state.recommend.isNotEmpty()) {
                Spacer(Modifier.size(DiemuMaterial.HeaderGap))
                PageManagerHeader("推荐", null)
                state.recommend.forEach { entry -> sourceRow(entry) }
            }
            Spacer(Modifier.size(DiemuMaterial.HeaderGap))
            PageManagerHeader("自定义组件", null)
            PageManagerAction(COUIIcons.Tune, "编辑页面", "「${state.currentName}」的组件、顺序和视图", Modifier.testTag("page_manager_modules")) {
                onDismiss(); openPageEditor(model, state.current.encode())
            }
            Spacer(Modifier.size(DiemuMaterial.HeaderGap))
            PageManagerHeader("添加资源", null)
            PageManagerAction(COUIIcons.Add, "源管理", "添加你自己的影视接口或动漫规则", Modifier.testTag("page_manager_add")) {
                onDismiss(); model.selectTab(AppTab.SOURCE_MANAGER)
            }
        }
    }
    SourceLookSheet(editing?.let { e -> (state.entries + state.recommend).firstOrNull { it.source == e.source } ?: e }, model) { editing = null }
}

@Composable
private fun PageManagerHeader(title: String, count: Int?) {
    Row(Modifier.padding(top = 4.dp, start = DiemuMaterial.CardPadding), verticalAlignment = Alignment.Bottom) {
        Text(title, style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.SemiBold), color = COUITheme.colorScheme.labelSecondary)
        if (count != null) Text(" $count", style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelTertiary)
    }
}

@Composable
private fun PageManagerAction(icon: ImageVector, title: String, summary: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    DiemuCard(onClick = onClick, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = DiemuMaterial.CardPadding, vertical = 12.dp),
        modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = COUITheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = DiemuMaterial.CardTitle, color = COUITheme.colorScheme.labelPrimary)
                Text(summary, style = DiemuMaterial.CardSub, color = COUITheme.colorScheme.labelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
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
