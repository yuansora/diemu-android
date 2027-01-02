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
                summary = "首页轮播当前海报的颜色带到观看页和设置，随轮播翻页平滑变化",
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

/** d21（用户 2026-12-31 18:16，录发布视频要干净画面）：外观 → 显示，文字项。 */
@Composable
internal fun DiemuDisplaySettings() {
    SettingsGroup(title = "显示", footer = "开启后整个 App 不显示状态栏，从屏幕顶部下滑可临时呼出。") {
        item {
            SwitchPreference(
                title = "隐藏状态栏",
                checked = DiemuPrefs.hideStatusBar,
                modifier = Modifier.testTag("hide_status_bar"),
                onCheckedChange = DiemuPrefs::updateHideStatusBar,
            )
        }
        // 第 3 波：OLED 纯黑（深色模式下背景 #000000）。
        item {
            SwitchPreference(
                title = "OLED 纯黑",
                checked = DiemuPrefs.oledBlack,
                modifier = Modifier.testTag("oled_black"),
                onCheckedChange = DiemuPrefs::updateOledBlack,
            )
        }
    }
}

/**
 * beta 10（用户 20:52「正式包也可以要」）：正式包的「发送崩溃报告」开关（默认开）。预览包始终上报、不显示这一项；
 * 没配置 Sentry 的构建也不显示。
 */
@Composable
internal fun DiemuCrashReportSettings() {
    if (Telemetry.isPreview || !Telemetry.available) return
    val context = androidx.compose.ui.platform.LocalContext.current
    var on by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(Telemetry.isEnabledPref(context)) }
    SettingsGroup(title = "隐私", footer = "开启后，App 崩溃、无响应，以及视频解析 / 起播 / 搜索失败时，会把错误信息、源类型、耗时和站点域名发给开发者用于修复问题；不含完整网址、搜索词、账号或其他个人数据。") {
        item {
            SwitchPreference(
                title = "发送崩溃报告",
                checked = on,
                modifier = Modifier.testTag("crash_reports"),
                onCheckedChange = { on = it; Telemetry.setEnabled(context, it) },
            )
        }
    }
}

@Composable
internal fun DiemuHomeSettings(model: HongguoViewModel) {
    // d21（用户「首页模块不要改成这种 要的是capy那种」）：开关列表 sheet 删掉，入口直接进当前主页的「编辑页面」。
    val homeState = rememberHomeSourceState()
    val pageKey = homeState.current.encode()
    SettingsGroup(title = "首页") {
        item {
            ArrowPreference(
                title = "首页模块",
                summary = "编辑当前主页的组件、顺序和视图",
                endActions = { SettingsValueText(homeState.currentName) },
                modifier = Modifier.testTag("home_modules"),
                onClick = { openPageEditor(model, pageKey) },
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


/** d21：「隐藏状态栏」开着时，任何页面切换 / 播放器开关 / 回到前台之后都把状态栏收起（下滑临时呼出）。 */
@Composable
internal fun HideStatusBarEffect(vararg keys: Any?) {
    val view = androidx.compose.ui.platform.LocalView.current
    val hide = DiemuPrefs.hideStatusBar
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    fun apply() {
        val window = (view.context as? android.app.Activity)?.window ?: return
        val c = androidx.core.view.WindowCompat.getInsetsController(window, view)
        if (hide) {
            c.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        }
    }
    // 关掉时只在「刚从开切到关」那一次放出状态栏，不干扰播放器自己隐藏系统栏。
    val wasHidden = androidx.compose.runtime.remember { booleanArrayOf(false) }
    androidx.compose.runtime.LaunchedEffect(hide) {
        if (!hide && wasHidden[0]) (view.context as? android.app.Activity)?.window?.let {
            androidx.core.view.WindowCompat.getInsetsController(it, view).show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        }
        wasHidden[0] = hide
    }
    androidx.compose.runtime.LaunchedEffect(hide, *keys) {
        if (!hide) return@LaunchedEffect
        apply()
        // 主题的 LaunchedEffect 同一帧也会改系统栏，稍后再收一次。
        kotlinx.coroutines.delay(350); if (hide) apply()
    }
    androidx.compose.runtime.DisposableEffect(lifecycle, hide) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME && hide) apply() }
        lifecycle.addObserver(o)
        onDispose { lifecycle.removeObserver(o) }
    }
}
