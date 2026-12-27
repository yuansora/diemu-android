package com.hongguo.android

import io.github.suqi8.coui.kmp.squircle.SquircleShape
import com.hongguo.android.ui.DiemuMaterial
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Switch
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.preference.PagerFooterPreference
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * d10「软件设置 → 外观」里新增的两组（照 COUI 示例 SettingsPage 的 SettingsGroup + SwitchPreference /
 * OverlayDropdownPreference 写法，ColorOS 17 设置页样式）。全部持久化（[DiemuPrefs]），改完立即生效。
 */
@Composable
internal fun DiemuTintSettings(state: HongguoUiState, model: HongguoViewModel) {
    SettingsGroup(title = "海报取色", footer = "关掉后回到「主题色」。详情页取色只影响详情页本身。") {
        item {
            SwitchPreference(
                title = "界面跟随海报取色",
                summary = "首页轮播当前海报的颜色带到发现、片单、我的和设置，随轮播翻页平滑变化",
                checked = DiemuPrefs.appTint,
                modifier = Modifier.testTag("app_poster_tint"),
                onCheckedChange = DiemuPrefs::updateAppTint,
            )
        }
        item {
            SwitchPreference(
                title = "详情页跟随海报取色",
                summary = "详情页按自己的海报取色",
                checked = state.detailPosterTint,
                modifier = Modifier.testTag("detail_poster_tint"),
                onCheckedChange = model::setDetailPosterTint,
            )
        }
        item {
            OverlayDropdownPreference(
                items = TintStrength.entries.map { it.label },
                selectedIndex = DiemuPrefs.tintStrength.ordinal,
                title = "取色强度",
                enabled = DiemuPrefs.appTint || state.detailPosterTint,
                modifier = Modifier.testTag("tint_strength"),
                onSelectedIndexChange = { DiemuPrefs.updateTintStrength(TintStrength.entries[it]) },
            )
        }
    }
}

@Composable
internal fun DiemuHomeSettings(model: HongguoViewModel) {
    var showModules by remember { mutableStateOf(false) }
    SettingsGroup(title = "首页") {
        item {
            ArrowPreference(
                title = "首页模块",
                summary = "显示哪些、按什么顺序",
                endActions = { SettingsValueText("${DiemuPrefs.homeLayout.visible.size} / ${HomeModule.entries.size}") },
                modifier = Modifier.testTag("home_modules"),
                onClick = { showModules = true },
            )
        }
        // d11：「默认启动页」与「内容模式」合成「主页源」——首页只有一个，显示主页源的内容，冷启动直接打开它。
        item { HomeSourceSetting(model) }
        item {
            SwitchPreference(
                title = "轮播自动翻页",
                checked = DiemuPrefs.carouselAuto,
                modifier = Modifier.testTag("carousel_auto"),
                onCheckedChange = DiemuPrefs::updateCarouselAuto,
            )
        }
        item {
            OverlayDropdownPreference(
                items = DiemuPrefs.CarouselChoices.map { "$it 秒" },
                selectedIndex = DiemuPrefs.CarouselChoices.indexOf(DiemuPrefs.carouselSeconds).coerceAtLeast(0),
                title = "翻页间隔",
                enabled = DiemuPrefs.carouselAuto,
                modifier = Modifier.testTag("carousel_interval"),
                onSelectedIndexChange = { DiemuPrefs.updateCarouselSeconds(DiemuPrefs.CarouselChoices[it]) },
            )
        }
        item {
            OverlayDropdownPreference(
                items = PosterSize.entries.map { it.label },
                selectedIndex = DiemuPrefs.posterSize.ordinal,
                title = "海报卡尺寸",
                summary = "横滑行的海报宽度与「全部剧集」每行几张",
                modifier = Modifier.testTag("poster_size"),
                onSelectedIndexChange = { DiemuPrefs.updatePosterSize(PosterSize.entries[it]) },
            )
        }
        item {
            SwitchPreference(
                title = "下滑时隐藏底栏",
                summary = "往下滚收起底栏，往回滚再出来",
                checked = DiemuPrefs.navHideOnScroll,
                modifier = Modifier.testTag("nav_hide_scroll"),
                onCheckedChange = DiemuPrefs::updateNavHideOnScroll,
            )
        }
    }
    HomeModulesSheet(showModules) { showModules = false }
}

/** 首页模块：每行一个开关，长按右侧把手上下拖动排序（ColorOS 设置里「拖动排序」的手势）。 */
@Composable
internal fun HomeModulesSheet(show: Boolean, onDismiss: () -> Unit) {
    OverlayBottomSheet(show = show, title = "首页模块", onDismissRequest = onDismiss, enableNestedScroll = false) {
        val layout = DiemuPrefs.homeLayout
        val rowHeight = 64.dp
        val rowPx = with(LocalDensity.current) { rowHeight.toPx() }
        var dragging by remember { mutableStateOf<HomeModule?>(null) }
        var dragOffset by remember { mutableFloatStateOf(0f) }
        val haptic = LocalHapticFeedback.current
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            Card(Modifier.fillMaxWidth()) {
                Column {
                    layout.order.forEach { module -> androidx.compose.runtime.key(module) {
                        val isDragging = dragging == module
                        val current by rememberUpdatedState(DiemuPrefs.homeLayout)
                        Box(
                            Modifier.fillMaxWidth().height(rowHeight)
                                .zIndex(if (isDragging) 1f else 0f)
                                .graphicsLayer {
                                    translationY = if (isDragging) dragOffset else 0f
                                    // d11 录屏 59/593cc4… 00:27–00:39：拖起的行原来没有底，文字透过去和下面的行叠在一起，阴影画在
                                    // 透明矩形上成了白条。拖起时给它卡片实底 + 同圆角的阴影，轻微放大，像 COUI 列表的抬起态。
                                    shadowElevation = if (isDragging) 6.dp.toPx() else 0f
                                    shape = SquircleShape(DiemuMaterial.CardRadius)
                                    scaleX = if (isDragging) 1.02f else 1f
                                    scaleY = if (isDragging) 1.02f else 1f
                                }
                                .then(if (isDragging) Modifier.background(COUITheme.colorScheme.cardBackground, SquircleShape(DiemuMaterial.CardRadius)) else Modifier)
                                .testTag("home_module_${module.key}"),
                        ) {
                            BasicComponent(
                                title = module.label,
                                cardListPosition = io.github.suqi8.coui.kmp.basic.CardListPosition.Middle,
                                endActions = {
                                    Switch(
                                        checked = layout.isShown(module),
                                        onCheckedChange = { DiemuPrefs.updateHomeLayout(current.toggled(module, it)) },
                                    )
                                    Box(
                                        Modifier.padding(start = 12.dp).size(32.dp)
                                            .pointerInput(module) {
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = {
                                                        dragging = module; dragOffset = 0f
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    },
                                                    onDragEnd = { dragging = null; dragOffset = 0f },
                                                    onDragCancel = { dragging = null; dragOffset = 0f },
                                                    onDrag = { change, amount ->
                                                        change.consume()
                                                        dragOffset += amount.y
                                                        val steps = (dragOffset / rowPx).toInt()
                                                        if (steps != 0) {
                                                            // 读实时布局（不是上一次重组时的快照）：快速连拖时多次事件在一次重组之间到来，
                                                            // 用旧快照会把行算回原位，松手后跳到第一位（录屏 00:35）。
                                                            val live = DiemuPrefs.homeLayout
                                                            val before = live.order.indexOf(module)
                                                            val moved = live.moved(module, steps)
                                                            val after = moved.order.indexOf(module)
                                                            if (after != before) {
                                                                DiemuPrefs.updateHomeLayout(moved)
                                                                dragOffset -= (after - before) * rowPx
                                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            }
                                                        }
                                                    },
                                                )
                                            },
                                    ) { DragHandleGlyph() }
                                },
                            )
                        }
                    } }
                }
            }
            PagerFooterPreference(summary = "长按右侧把手上下拖动可调整顺序，改完立即生效。", withExtraMarginBottom = false)
        }
    }
}

@Composable
private fun DragHandleGlyph() {
    val color = COUITheme.colorScheme.labelTertiary
    Canvas(Modifier.size(32.dp)) {
        val w = size.width * .5f
        val x0 = (size.width - w) / 2
        val gap = 5.dp.toPx()
        val cy = size.height / 2
        for (i in -1..1) {
            val y = cy + i * gap
            drawLine(color, Offset(x0, y), Offset(x0 + w, y), strokeWidth = 1.6.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}
