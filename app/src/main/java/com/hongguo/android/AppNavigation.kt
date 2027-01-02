package com.hongguo.android

import com.hongguo.android.ui.AppHaptic
import com.hongguo.android.ui.rememberAppHaptics
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.FloatingAccessoryNavigationBar
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarAccessory
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarItem
import io.github.suqi8.coui.kmp.basic.NavigationRail
import io.github.suqi8.coui.kmp.basic.NavigationRailItem
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Contacts
import io.github.suqi8.coui.kmp.icon.extended.GridView
import io.github.suqi8.coui.kmp.icon.extended.Home
import io.github.suqi8.coui.kmp.icon.extended.Playlist
import io.github.suqi8.coui.kmp.icon.extended.Recent
import io.github.suqi8.coui.kmp.icon.extended.Search
import java.util.Locale

@Composable
internal fun AppNavigation(
    selected: AppTab,
    onSelect: (AppTab) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    searchVisible: Boolean = true,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val active = when (selected) {
        AppTab.ACCOUNT, AppTab.SETTINGS, AppTab.THEME_STYLE, AppTab.PLAYBACK_SETTINGS, AppTab.ACCOUNT_SETTINGS, AppTab.STORAGE_SETTINGS, AppTab.PLAY_HISTORY, AppTab.LOCAL_FAVORITES, AppTab.WATCH_STATS,
        AppTab.DOWNLOADS, AppTab.DOWNLOAD_SETTINGS, AppTab.DIEMU_AUTH, AppTab.BACKUP_SYNC,
        AppTab.ANNUAL_REPORT, AppTab.PRIVACY_POLICY, AppTab.OPEN_SOURCE_LICENSES -> AppTab.MINE
        else -> selected
    }
    val navHaptics = rememberAppHaptics()
    fun select(tab: AppTab) {
        keyboard?.hide()
        focus.clearFocus()
        navHaptics(AppHaptic.Tap)
        onSelect(tab)
    }
    // sync17：底栏换成 COUI 17 带附件的悬浮底栏（FloatingAccessoryNavigationBar，COUIBottomFloatingAccessoryNavigationBar），
    // 照官方示例 FloatingAccessoryNavigationBarDemo（example/shared/.../demo/navigation，74–107 行）：胶囊里是同样的
    // FloatingNavigationBarItem，endAccessory 是 FloatingNavigationBarAccessory（COUIIcons.Search）作搜索入口。
    // 参数全用库默认（material / 阴影 / 圆角 / 侧边距），模糊仍由外层 LocalMaterialBackdrop 提供，与原胶囊同一条路。
    // visible：只收放胶囊（COUI 17 菜单显示 / 隐藏弹簧），搜索圆钮按自己的 endAccessoryVisible 留着。
    FloatingAccessoryNavigationBar(
        modifier = modifier,
        visible = visible,
        endAccessoryVisible = searchVisible,
        endAccessory = {
            FloatingNavigationBarAccessory(
                onClick = {
                    keyboard?.hide()
                    focus.clearFocus()
                    navHaptics(AppHaptic.Tap)
                    onSearch()
                },
                icon = COUIIcons.Search,
                contentDescription = "搜索",
                modifier = Modifier.testTag("nav_search"),
            )
        },
    ) {
        appNavTabs.forEach { item ->
            val isSelected = active == item.tab
            FloatingNavigationBarItem(
                selected = isSelected,
                onClick = { select(item.tab) },
                icon = if (isSelected) item.selectedIcon else item.icon,
                label = item.label,
                modifier = Modifier.testTag("nav_${item.tab.name.lowercase(Locale.ROOT)}"),
            )
        }
    }
}

private val appNavTabs = listOf(
    AppNavTab(AppTab.HOME, "首页", COUIIcons.Home, COUIIcons.Home),
    // d19（用户 16:47「那个发现栏没啥用改成观看栏」）：叠幕第二个 tab 是「观看」（继续观看 / 收藏 / 追更 / 统计），位置不变。
    if (BuildConfig.DIEMU_BRAND) AppNavTab(AppTab.CATEGORY, "观看", COUIIcons.Recent, COUIIcons.Recent)
    else AppNavTab(AppTab.CATEGORY, "发现", COUIIcons.GridView, COUIIcons.GridView),
    // 2027-01-01 用户拍板：底栏极简 3 个 tab（首页 · 观看 · 设置）。独立「片单」壳页已清理，
    // 收藏 / 历史底层数据与观看页内的收藏 / 历史功能保留。
    // 最后一个 tab 显示「设置」，与页内大标题和 Capy 设置页统一（不再叫「我的」）。
    AppNavTab(AppTab.MINE, "设置", COUIIcons.Contacts, COUIIcons.Contacts),
)

/** Wide screens use COUI's side rail with the same destinations as the floating bar. */
@Composable
internal fun AppNavigationRail(selected: AppTab, onSelect: (AppTab) -> Unit, style: AppThemeStyle,
                               modifier: Modifier = Modifier) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val active = when (selected) {
        AppTab.ACCOUNT, AppTab.SETTINGS, AppTab.THEME_STYLE, AppTab.PLAYBACK_SETTINGS, AppTab.ACCOUNT_SETTINGS,
        AppTab.STORAGE_SETTINGS, AppTab.PLAY_HISTORY, AppTab.LOCAL_FAVORITES, AppTab.WATCH_STATS,
        AppTab.DOWNLOADS, AppTab.DOWNLOAD_SETTINGS, AppTab.DIEMU_AUTH, AppTab.BACKUP_SYNC,
        AppTab.ANNUAL_REPORT, AppTab.PRIVACY_POLICY, AppTab.OPEN_SOURCE_LICENSES -> AppTab.MINE
        else -> selected
    }
    val railHaptics = rememberAppHaptics()
    NavigationRail(
        modifier = modifier.fillMaxHeight(),
        color = if (style == AppThemeStyle.CARDS) COUITheme.colorScheme.cardBackground else COUITheme.colorScheme.backgroundWithCard,
        showDivider = false,
        minWidth = 84.dp,
    ) {
        appNavTabs.forEach { item ->
            val isSelected = active == item.tab
            NavigationRailItem(
                selected = isSelected,
                onClick = {
                    keyboard?.hide()
                    focus.clearFocus()
                    railHaptics(AppHaptic.Tap)
                    onSelect(item.tab)
                },
                icon = if (isSelected) item.selectedIcon else item.icon,
                label = item.label,
                modifier = Modifier.testTag("nav_rail_${item.tab.name.lowercase(Locale.ROOT)}"),
            )
        }
    }
}

private data class AppNavTab(val tab: AppTab, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

/**
 * sync17：底栏胶囊此刻该不该显示。评论抽屉开着一律收；沉浸首页的竖向视频流不跟滚动收（每一屏都是一次竖滑）；
 * 其余主列表跟 COUI 滚动显隐状态（FloatingActionButtonScrollState.visible）。
 */
internal fun navCapsuleVisible(feedCommentsOpen: Boolean, feedDark: Boolean, scrollVisible: Boolean): Boolean =
    !feedCommentsOpen && (feedDark || scrollVisible)
