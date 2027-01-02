package com.hongguo.android

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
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
import com.hongguo.android.ui.coui.couiVerticalScroll
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Chip
import io.github.suqi8.coui.kmp.basic.FloatingActionButton
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Add
import io.github.suqi8.coui.kmp.icon.extended.More
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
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

private class EditorDrag(val uid: String, var pointerY: Float) {
    var offset by mutableFloatStateOf(0f)
    var moved = false
}

private val EditorBottomSpace = 96.dp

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
    var draft by rememberSaveable(key, stateSaver = Saver<PageConfig, String>(
        save = { it.encode() }, restore = { PageConfig.decode(it)?.existing(byId.keys) },
    )) { mutableStateOf(pageConfigOf(key, slots)) }
    var picking by remember { mutableStateOf<PageComponent?>(null) }
    var menu by remember { mutableStateOf<PageComponent?>(null) }
    var adding by remember { mutableStateOf(false) }
    var dragging by remember(key) { mutableStateOf<EditorDrag?>(null) }
    var listTop by remember { mutableFloatStateOf(0f) }
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val density = LocalDensity.current

    // 手指位移和列表实际滚动量共用一套换位逻辑。只按已测量的邻卡高度换位，避免不同预览高度造成跳动。
    fun moveCard(drag: EditorDrag, delta: Float) {
        drag.offset += delta
        val list = draft.components
        val from = list.indexOfFirst { it.uid == drag.uid }
        if (from < 0) return
        val direction = if (drag.offset > 0f) 1 else -1
        val layout = listState.layoutInfo
        val first = listState.firstVisibleItemIndex
        var to = from
        var anchorMoved = false
        while (true) {
            val neighbor = list.getOrNull(to + direction) ?: break
            val item = layout.visibleItemsInfo.firstOrNull { it.key == neighbor.uid } ?: break
            val distance = item.size + layout.mainAxisItemSpacing
            if (direction * drag.offset <= distance / 2f) break
            if (item.index == first || item.index - direction == first) anchorMoved = true
            drag.offset -= direction * distance
            to += direction
        }
        if (from == to) return
        // 换位涉及首个可见项时固定当前视口，防止 LazyColumn 按 key 跟随该项一起跳动。
        if (anchorMoved) listState.requestScrollToItem(first, listState.firstVisibleItemScrollOffset)
        draft = draft.move(from, to)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    LaunchedEffect(dragging, listState, density) {
        val drag = dragging ?: return@LaunchedEffect
        val edge = with(density) { 64.dp.toPx() }
        val maxSpeed = with(density) { 720.dp.toPx() }
        val extraBottom = with(density) { EditorBottomSpace.roundToPx() }
        var previous = withFrameNanos { it }
        while (dragging === drag) {
            val now = withFrameNanos { it }
            if (dragging !== drag) break
            val seconds = (now - previous).coerceAtMost(32_000_000L) / 1_000_000_000f
            previous = now
            if (!drag.moved) continue
            val layout = listState.layoutInfo
            val top = layout.beforeContentPadding
            val bottom = layout.viewportSize.height - (layout.afterContentPadding - extraBottom).coerceAtLeast(0)
            val band = minOf(edge, (bottom - top) / 2f)
            if (band <= 0f) continue
            val speed = when {
                drag.pointerY < top + band && listState.canScrollBackward -> (drag.pointerY - top - band) / band
                drag.pointerY > bottom - band && listState.canScrollForward -> (drag.pointerY - bottom + band) / band
                else -> continue
            }.coerceIn(-1f, 1f)
            val consumed = listState.scrollBy(speed * maxSpeed * seconds)
            if (dragging === drag && consumed != 0f) moveCard(drag, consumed)
        }
    }
    // 下滑浏览时让出空间；滚动停下立即恢复，避免按钮停在屏幕中段后消失。
    val fabShown = dragging == null && (!listState.isScrollInProgress || !listState.lastScrolledForward)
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
            FloatingActionButton(
                onClick = { adding = true }, visible = fabShown, enabled = fabShown,
                minHeight = 48.dp, minWidth = 48.dp, shadowElevation = 4.dp,
                modifier = Modifier.navigationBarsPadding().padding(end = 4.dp, bottom = 8.dp).testTag("page_editor_add"),
            ) {
                Icon(COUIIcons.Add, "添加组件", tint = COUITheme.colorScheme.onPrimary, modifier = Modifier.size(22.dp))
            }
        },
    ) { scope ->
        CouiLazyColumn(
            modifier = Modifier.fillMaxSize().onGloballyPositioned { listTop = it.positionInRoot().y },
            state = listState,
            contentPadding = PaddingValues(
                top = scope.contentPadding.calculateTopPadding(),
                bottom = scope.contentPadding.calculateBottomPadding() + EditorBottomSpace,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
                val active = dragging?.takeIf { it.uid == comp.uid }
                val isDragging = active != null
                var handleTop by remember { mutableFloatStateOf(0f) }
                if (isDragging) {
                    // 拖动中的原始列表项可能滑出视口，保留手柄直到手势结束。
                    val container = LocalPinnableContainer.current
                    DisposableEffect(container) {
                        val pin = container?.pin()
                        onDispose { pin?.release() }
                    }
                }
                Box(Modifier.zIndex(if (isDragging) 1f else 0f).graphicsLayer {
                    translationY = active?.offset ?: 0f
                    scaleX = if (isDragging) 1.02f else 1f; scaleY = if (isDragging) 1.02f else 1f
                    shadowElevation = if (isDragging) 8.dp.toPx() else 0f
                    shape = SquircleShape(24.dp)
                }.then(if (isDragging) Modifier else Modifier.animateItem())) {
                    EditorComponentCard(slot, comp,
                        onView = { picking = comp }, onMenu = { menu = comp },
                        handle = Modifier.onGloballyPositioned { handleTop = it.positionInRoot().y }.pointerInput(key, comp.uid) {
                            fun finishDrag() {
                                if (dragging?.uid == comp.uid) dragging = null
                            }
                            detectDragGesturesAfterLongPress(
                                onDragStart = { start ->
                                    dragging = EditorDrag(comp.uid, handleTop - listTop + start.y)
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                onDragEnd = ::finishDrag,
                                onDragCancel = ::finishDrag,
                                onDrag = { change, amount ->
                                    val drag = dragging?.takeIf { it.uid == comp.uid } ?: return@detectDragGesturesAfterLongPress
                                    change.consume()
                                    drag.moved = true
                                    drag.pointerY += amount.y
                                    moveCard(drag, amount.y)
                                },
                            )
                        })
                }
            }
            item(key = "footer") {
                Column {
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
        enablePullUp = false,
        startAction = { SheetCancel { picking = null } }) {
        if (pick != null && pickSlot != null) Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).couiVerticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp)) {
            pickSlot.views.forEach { view ->
                ViewChoiceItem(pickSlot, view, selected = view == pick.view) { draft = draft.setView(pick.uid, view); picking = null }
            }
        }
    }
    // ••• 菜单
    val m = menu
    OverlayBottomSheet(show = m != null, title = m?.let { byId[it.slot]?.title }, onDismissRequest = { menu = null },
        enablePullUp = false,
        startAction = { SheetCancel { menu = null } }) {
        if (m != null) Card(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            val i = draft.components.indexOfFirst { it.uid == m.uid }
            CardListGroup {
                if (i > 0) item { BasicComponent(title = "上移", onClick = { draft = draft.move(i, i - 1); menu = null }) }
                if (i in 0 until draft.components.lastIndex) item {
                    BasicComponent(title = "下移", onClick = { draft = draft.move(i, i + 1); menu = null })
                }
                item {
                    BasicComponent(title = "移除组件", titleColor = BasicComponentDefaults.titleColor(color = COUITheme.colorScheme.error),
                        onClick = { draft = draft.remove(m.uid); menu = null })
                }
            }
        }
    }
    // + 添加组件
    OverlayBottomSheet(show = adding, title = "添加组件", onDismissRequest = { adding = false },
        enablePullUp = false,
        startAction = { SheetCancel { adding = false } }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).couiVerticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Card(Modifier.fillMaxWidth()) {
                CardListGroup {
                    slots.forEach { slot ->
                        item {
                            BasicComponent(title = slot.title, summary = slot.source, modifier = Modifier.testTag("add_${slot.id}"),
                                onClick = {
                                    draft = draft.add(slot.id, if (slot.default != null) PageView.DEFAULT else PageView.PORTRAIT)
                                    adding = false
                                })
                        }
                    }
                }
            }
        }
    }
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
                Spacer(Modifier.width(8.dp))
                Chip(selected = false, onClick = onView, label = comp.view.label, minHeight = 32.dp,
                    insideMargin = PaddingValues(horizontal = 10.dp), modifier = Modifier.testTag("editor_view_${comp.uid}"))
                Spacer(Modifier.width(4.dp))
                IconButton(onClick = onMenu, material = false, minHeight = 40.dp, minWidth = 40.dp,
                    modifier = Modifier.testTag("editor_menu_${comp.uid}")) {
                    Icon(COUIIcons.More, "更多", tint = colors.labelSecondary, modifier = Modifier.size(20.dp))
                }
            }
            EditorPreview(slot, comp.view, scale = 0.8f, onClick = onView)
        }
    }
}

/** 弹层左上角「取消」：照卡皮巴拉 / COUI 面板——灰色纯文字，不做填充胶囊（标题由 COUI 面板居中）。 */
@Composable
private fun SheetCancel(onClick: () -> Unit) {
    TextButton("取消", onClick = onClick, minWidth = 0.dp, insideMargin = PaddingValues(horizontal = 12.dp))
}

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
        EditorPreview(slot, view, onClick = onClick)
    }
}

@Composable
private fun EditorPreview(slot: PageSlot, view: PageView, scale: Float = 1f, onClick: () -> Unit) {
    // 海报本身会消费点击；预览中的子卡必须执行外层的选视图动作，而不是吞掉点击。
    val select by rememberUpdatedState(onClick)
    val preview = remember(slot) {
        PageSlot(slot.id, slot.title, slot.source, slot.cards.take(6).map { it.copy(onClick = { select() }) }, kind = slot.kind)
    }
    if (preview.cards.isEmpty()) {
        Text("暂时没有内容（来自这个源的真实数据，读到后显示）", Modifier.padding(horizontal = 16.dp), style = COUITheme.textStyles.bodyS,
            color = COUITheme.colorScheme.labelTertiary)
        return
    }
    // beta 10（用户 20:45「撑爆了」）：组件卡里的预览按 0.8 等比缩小（整块按 360dp 排好再缩），左右留出卡内边距，
    // 片单内卡 / 竖向海报堆叠的片名完整显示，不再用最大高度硬切。
    Box(Modifier.fillMaxWidth().scaledLayout(scale)) {
        PageComponentBlock(preview, if (view == PageView.DEFAULT) PageView.PORTRAIT else view, preview = true)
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
