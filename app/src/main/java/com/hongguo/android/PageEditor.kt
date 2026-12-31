package com.hongguo.android

import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.hongguo.android.ui.DiemuMaterial
import com.hongguo.android.ui.couiClickable
import com.hongguo.android.ui.coui.CouiLazyColumn
import com.hongguo.android.ui.coui.CouiPageScaffold
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Add
import io.github.suqi8.coui.kmp.icon.extended.More
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.preference.PagerFooterPreference
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.theme.COUITheme

/*
 * d21「编辑页面」（照卡皮巴拉 17:22 录屏 0:20–0:45）：顶栏 返回 / 页面名 +「N 个组件」/ ✓ 保存；「轮播图」开关（固定最上，不排序）；
 * 每个组件一张 24dp 圆角分组卡：≡ 手柄（长按拖动排序）、组件名、灰色「数据源 · 榜单」、视图 chip（点开「选择视图」）、•••（移除）；
 * 卡内是实时预览；底部悬浮圆形「+」添加组件。返回不保存。
 */

internal fun openPageEditor(model: HongguoViewModel, key: String) {
    PageCatalog.editing = key
    model.selectTab(AppTab.PAGE_EDITOR)
}

@Composable
internal fun PageEditorScreen(model: HongguoViewModel) {
    val key = PageCatalog.editing
    val entry = key?.let { PageCatalog.get(it) }
    val close = { model.closePluginPage(AppTab.PAGE_EDITOR) }
    if (key == null || entry == null) {
        CouiPageScaffold(title = "编辑页面", onBack = close) { scope ->
            Box(Modifier.fillMaxSize().padding(scope.contentPadding), contentAlignment = Alignment.Center) {
                Text("先打开这个页面，再来编辑。", color = COUITheme.colorScheme.labelSecondary)
            }
        }
        return
    }
    val slots = entry.slots
    val byId = slots.associateBy { it.id }
    var draft by remember(key) { mutableStateOf(pageConfigOf(key, slots)) }
    var picking by remember { mutableStateOf<PageComponent?>(null) }
    var menu by remember { mutableStateOf<PageComponent?>(null) }
    var adding by remember { mutableStateOf(false) }
    val heights = remember { mutableStateMapOf<String, Int>() }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val haptic = LocalHapticFeedback.current
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // beta 10（用户 20:45「按钮撑爆了」）：「+」缩到 48dp、阴影减半；往下滚时淡出缩小，不再压住组件卡的 ••• 和内容，停下/往上滚回来。
    var lastScroll by remember { mutableStateOf(0 to 0) }
    var fabShown by remember { mutableStateOf(true) }
    androidx.compose.runtime.LaunchedEffect(listState) {
        androidx.compose.runtime.snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }.collect { now ->
            val down = now.first > lastScroll.first || (now.first == lastScroll.first && now.second > lastScroll.second + 4)
            val up = now.first < lastScroll.first || (now.first == lastScroll.first && now.second < lastScroll.second - 4)
            if (down) fabShown = false else if (up) fabShown = true
            lastScroll = now
        }
    }
    val fabProgress by androidx.compose.animation.core.animateFloatAsState(if (fabShown || !listState.canScrollForward) 1f else 0f,
        androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 500f), label = "fab")
    CouiPageScaffold(
        title = entry.title,
        subtitle = "${draft.components.size} 个组件",
        onBack = close,
        modifier = Modifier.testTag("page_editor"),
        actions = {
            IconButton(onClick = { DiemuPrefs.savePageConfig(key, draft); close() }, modifier = Modifier.testTag("page_editor_save")) {
                Icon(COUIIcons.Ok, "保存", tint = COUITheme.colorScheme.labelPrimary)
            }
        },
        floatingActionButton = {
            Box(Modifier.navigationBarsPadding().padding(end = 4.dp, bottom = 8.dp)
                .graphicsLayer { alpha = fabProgress; val k = 0.8f + 0.2f * fabProgress; scaleX = k; scaleY = k }
                .size(48.dp).shadow(4.dp, CircleShape).clip(CircleShape)
                .background(COUITheme.colorScheme.cardBackground).couiClickable(enabled = fabProgress > 0.5f) { adding = true }.testTag("page_editor_add"),
                contentAlignment = Alignment.Center) {
                Icon(COUIIcons.Add, "添加组件", tint = COUITheme.colorScheme.labelPrimary, modifier = Modifier.size(22.dp))
            }
        },
    ) { scope ->
        CouiLazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(
            top = scope.contentPadding.calculateTopPadding(), bottom = scope.contentPadding.calculateBottomPadding() + 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "carousel") {
                Card(Modifier.fillMaxWidth().padding(horizontal = DiemuMaterial.PageMargin), cornerRadius = 24.dp) {
                    SwitchPreference(title = "启用轮播图", summary = "轮播固定在页面最上方，不参与排序",
                        checked = draft.carousel, modifier = Modifier.testTag("page_editor_carousel"),
                        onCheckedChange = { draft = draft.copy(carousel = it) })
                }
            }
            item(key = "header") {
                Text("组件", Modifier.padding(horizontal = DiemuMaterial.PageMargin + 8.dp, vertical = 4.dp), style = COUITheme.textStyles.bodyS,
                    color = COUITheme.colorScheme.labelSecondary)
            }
            itemsIndexed(draft.components, key = { _, c -> c.uid }) { _, comp ->
                val slot = byId[comp.slot] ?: return@itemsIndexed
                val isDragging = dragging == comp.uid
                Box(Modifier.zIndex(if (isDragging) 1f else 0f).graphicsLayer {
                    translationY = if (isDragging) dragOffset else 0f
                    scaleX = if (isDragging) 1.02f else 1f; scaleY = if (isDragging) 1.02f else 1f
                    shadowElevation = if (isDragging) 8.dp.toPx() else 0f
                    shape = SquircleShape(24.dp)
                }.onSizeChanged { heights[comp.uid] = it.height }.then(if (isDragging) Modifier else Modifier.animateItem())) {
                    EditorComponentCard(slot, comp,
                        onView = { picking = comp }, onMenu = { menu = comp },
                        handle = Modifier.pointerInput(comp.uid) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { dragging = comp.uid; dragOffset = 0f; haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                onDragEnd = { dragging = null; dragOffset = 0f },
                                onDragCancel = { dragging = null; dragOffset = 0f },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset += amount.y
                                    val list = draft.components
                                    val i = list.indexOfFirst { it.uid == comp.uid }
                                    if (dragOffset > 0 && i < list.lastIndex) {
                                        val h = (heights[list[i + 1].uid] ?: 0) + 12.dp.toPx()
                                        if (dragOffset > h / 2) { draft = draft.move(i, i + 1); dragOffset -= h; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                    } else if (dragOffset < 0 && i > 0) {
                                        val h = (heights[list[i - 1].uid] ?: 0) + 12.dp.toPx()
                                        if (-dragOffset > h / 2) { draft = draft.move(i, i - 1); dragOffset += h; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                    }
                                },
                            )
                        })
                }
            }
            item(key = "footer") {
                Column {
                    PagerFooterPreference(summary = "长按左侧 ≡ 上下拖动排序；点视图名换样式；改完点右上角 ✓ 保存，返回不保存。", withExtraMarginBottom = false)
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextButton("恢复默认布局", onClick = { DiemuPrefs.resetPageConfig(key); close() }, modifier = Modifier.testTag("page_editor_reset"))
                    }
                }
            }
        }
    }
    // 选择视图
    val pick = picking
    val pickSlot = pick?.let { byId[it.slot] }
    OverlayBottomSheet(show = pick != null && pickSlot != null, title = "选择视图", onDismissRequest = { picking = null },
        startAction = { SheetCancel { picking = null } }, enableNestedScroll = false) {
        if (pick != null && pickSlot != null) Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp)) {
            pickSlot.views.forEach { view ->
                ViewChoiceItem(pickSlot, view, selected = view == pick.view) { draft = draft.setView(pick.uid, view); picking = null }
            }
        }
    }
    // ••• 菜单
    val m = menu
    OverlayBottomSheet(show = m != null, title = m?.let { byId[it.slot]?.title }, onDismissRequest = { menu = null },
        startAction = { SheetCancel { menu = null } }) {
        if (m != null) Card(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            val i = draft.components.indexOfFirst { it.uid == m.uid }
            Column {
                if (i > 0) EditorMenuRow("上移") { draft = draft.move(i, i - 1); menu = null }
                if (i in 0 until draft.components.lastIndex) EditorMenuRow("下移") { draft = draft.move(i, i + 1); menu = null }
                EditorMenuRow("移除组件", danger = true) { draft = draft.remove(m.uid); menu = null }
            }
        }
    }
    // + 添加组件
    OverlayBottomSheet(show = adding, title = "添加组件", onDismissRequest = { adding = false },
        startAction = { SheetCancel { adding = false } }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Card(Modifier.fillMaxWidth()) {
                Column {
                    slots.forEach { slot ->
                        Column(Modifier.fillMaxWidth().couiClickable {
                            draft = draft.add(slot.id, if (slot.default != null) PageView.DEFAULT else PageView.PORTRAIT); adding = false
                        }.padding(horizontal = 16.dp, vertical = 12.dp).testTag("add_${slot.id}")) {
                            Text(slot.title, fontSize = 16.sp, color = COUITheme.colorScheme.labelPrimary)
                            Text(slot.source, style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorMenuRow(text: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(text, Modifier.fillMaxWidth().couiClickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp), fontSize = 16.sp,
        color = if (danger) COUITheme.colorScheme.error else COUITheme.colorScheme.labelPrimary)
}

@Composable
internal fun EditorComponentCard(slot: PageSlot, comp: PageComponent, onView: () -> Unit, onMenu: () -> Unit, handle: Modifier) {
    val colors = COUITheme.colorScheme
    Card(Modifier.fillMaxWidth().padding(horizontal = DiemuMaterial.PageMargin).testTag("editor_${comp.uid}"), cornerRadius = 24.dp) {
        Column(Modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.padding(start = 6.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(handle.size(40.dp), contentAlignment = Alignment.Center) { Text("≡", fontSize = 20.sp, color = colors.labelTertiary) }
                Column(Modifier.weight(1f)) {
                    Text(slot.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(slot.source, style = COUITheme.textStyles.bodyXS, color = colors.labelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // beta 10：chip 高 28dp、左右 12dp；与 ••• 之间留 6dp；••• 改成 32dp 无阴影的轻量圆钮（原来是带阴影的大 IconButton，顶出卡边）。
                Spacer(Modifier.width(8.dp))
                Box(Modifier.height(28.dp).clip(CircleShape).background(colors.backgroundWithCard).couiClickable(onClick = onView).padding(horizontal = 12.dp)
                    .testTag("editor_view_${comp.uid}"), contentAlignment = Alignment.Center) {
                    Text(comp.view.label, fontSize = 12.sp, color = colors.labelPrimary, maxLines = 1)
                }
                Spacer(Modifier.width(6.dp))
                Box(Modifier.size(32.dp).clip(CircleShape).couiClickable(onClick = onMenu).testTag("editor_menu_${comp.uid}"), contentAlignment = Alignment.Center) {
                    Icon(COUIIcons.More, "更多", tint = colors.labelSecondary, modifier = Modifier.size(20.dp))
                }
            }
            EditorPreview(slot, comp.view, scale = 0.8f)
        }
    }
}

/** 弹层左上角「取消」：照卡皮巴拉 / COUI 面板——灰色纯文字，不做填充胶囊（标题由 COUI 面板居中）。 */
@Composable
private fun SheetCancel(onClick: () -> Unit) {
    Text("取消", Modifier.clip(CircleShape).couiClickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        fontSize = 16.sp, color = COUITheme.colorScheme.labelSecondary)
}

/** 卡内实时预览：同一套视图，最多 6 张，点卡不跳转。「原样式」用竖向卡片示意。 */
/**
 * 「选择视图」里的一项（照卡皮巴拉 19:20 长截图）：不套卡片，直接写在 sheet 底上——名称（白）→ 灰色一行说明 → 实时预览一行，
 * 项与项之间约 28dp；整项可点（COUI 按压），当前选中的名称用主题色 + 右侧 ✓。
 */
@Composable
internal fun ViewChoiceItem(slot: PageSlot, view: PageView, selected: Boolean, onClick: () -> Unit) {
    // d22 实测：名称与说明间 1.5dp、说明到预览 8dp、左 14dp。
    Column(Modifier.fillMaxWidth().couiClickable(onClick = onClick).testTag("view_${view.key}"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.padding(horizontal = PeMargin), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.5.dp)) {
                // 参考帧：名称 13sp 常规白，说明 11sp 灰。
                Text(view.label, fontSize = 13.5.sp, color = if (selected) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelPrimary,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal)
                Text(view.desc, fontSize = 10.5.sp, color = COUITheme.colorScheme.labelSecondary)
            }
            if (selected) Icon(COUIIcons.Ok, null, tint = COUITheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        EditorPreview(slot, view)
    }
}

@Composable
private fun EditorPreview(slot: PageSlot, view: PageView, scale: Float = 1f) {
    val inert = remember(slot.cards) {
        PageSlot(slot.id, slot.title, slot.source, slot.cards.take(6).map { it.copy(onClick = {}) }, kind = slot.kind)
    }
    if (inert.cards.isEmpty()) {
        Text("暂时没有内容（来自这个源的真实数据，读到后显示）", Modifier.padding(horizontal = 16.dp), style = COUITheme.textStyles.bodyS,
            color = COUITheme.colorScheme.labelTertiary)
        return
    }
    // beta 10（用户 20:45「撑爆了」）：组件卡里的预览按 0.8 等比缩小（整块按 360dp 排好再缩），左右留出卡内边距，
    // 片单内卡 / 竖向海报堆叠的片名完整显示，不再用最大高度硬切。
    Box(Modifier.fillMaxWidth().scaledLayout(scale)) {
        PageComponentBlock(inert, if (view == PageView.DEFAULT) PageView.PORTRAIT else view, preview = true)
    }
    Spacer(Modifier.height(2.dp))
}


/** 按 [scale] 等比缩小子内容：子项按 宽/scale 排版，再从左上角缩放，占位 = 缩放后的尺寸。 */
private fun Modifier.scaledLayout(scale: Float): Modifier = if (scale == 1f) this else layout { measurable, constraints ->
    val w = constraints.maxWidth
    val inner = measurable.measure(androidx.compose.ui.unit.Constraints(maxWidth = (w / scale).toInt(), minWidth = (w / scale).toInt()))
    layout(w, (inner.height * scale).toInt()) {
        inner.placeWithLayer(0, 0) { scaleX = scale; scaleY = scale; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f) }
    }
}.clipToBounds()
