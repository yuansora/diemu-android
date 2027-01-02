package com.hongguo.android

import com.hongguo.android.plugin.PluginPlayerPrefs
import com.hongguo.android.plugin.PluginSubtitleBackground
import com.hongguo.android.plugin.PluginSubtitleSize

import com.hongguo.android.ui.couiClickable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import com.hongguo.android.ui.AppHaptic
import com.hongguo.android.ui.AppMotion
import com.hongguo.android.ui.DiemuCard
import com.hongguo.android.ui.DiemuMaterial
import com.hongguo.android.ui.rememberAppHaptics
import com.hongguo.android.ui.coui.couiVerticalScroll
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.icon.extended.Months
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CardListGroupScope
import io.github.suqi8.coui.kmp.basic.DropdownGroupDivider
import io.github.suqi8.coui.kmp.basic.DropdownImpl
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.ListPopupColumn
import io.github.suqi8.coui.kmp.basic.PopupPositionProvider
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.ChevronForward
import io.github.suqi8.coui.kmp.icon.extended.Contacts
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.icon.extended.VolumeUp
import io.github.suqi8.coui.kmp.icon.extended.Notes
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.Download
import io.github.suqi8.coui.kmp.icon.extended.Lock
import io.github.suqi8.coui.kmp.icon.extended.Phone
import io.github.suqi8.coui.kmp.icon.extended.RemoveContact
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.overlay.OverlayListPopup
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import com.hongguo.android.ui.coui.panelBlur
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.icon.extended.Folder
import io.github.suqi8.coui.kmp.icon.extended.Info
import io.github.suqi8.coui.kmp.icon.extended.Update
import io.github.suqi8.coui.kmp.icon.extended.Layers
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Theme
import io.github.suqi8.coui.kmp.icon.extended.Tune
import io.github.suqi8.coui.kmp.icon.extended.UploadCloud
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PagerFooterPreference
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.preference.ButtonPreference
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.COUIThemeColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.suqi8.coui.kmp.basic.IconButton
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.hongguo.account.AccountState
import com.hongguo.android.auth.DiemuAuth
import com.hongguo.android.auth.DiemuSession
import com.hongguo.android.auth.diemuProviderLabel
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.CouiTopBarStyle
import com.hongguo.android.ui.coui.isWideWindow
import com.hongguo.tv.DisplayMode
import com.hongguo.tv.TvMode
import com.hongguo.tv.findActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class SettingsSection { NONE, GENERAL, PRIVACY, SUBTITLE, AUDIO, ABOUT }

@Composable
internal fun MyScreen(
    state: HongguoUiState,
    model: HongguoViewModel,
    updateModel: UpdateViewModel,
    onDiemuAuth: () -> Unit = {},
    diemuSession: DiemuSession? = null,
) {
    val context = LocalContext.current
    val authManager = remember(context) { DiemuAuth.get(context) }
    val authState by authManager.state.collectAsStateWithLifecycle()
    // 测试 / 预览可显式给一个已登录会话；正常运行跟随 DiemuAuth 的实时状态。
    val session = diemuSession ?: authState.session
    val notice = LocalAppNotice.current
    val coroutineScope = rememberCoroutineScope()
    var accountMenuOpen by remember { mutableStateOf(false) }
    var deviceDialogOpen by remember { mutableStateOf(false) }
    var securityDialogOpen by remember { mutableStateOf(false) }
    var deleteConfirmOpen by remember { mutableStateOf(false) }
    var incognito by remember { mutableStateOf(DiemuPrefs.incognito) }
    var appLock by remember { mutableStateOf(DiemuPrefs.appLock) }
    var section by rememberSaveable { mutableStateOf(SettingsSection.NONE) }
    // 第 3 波：应用锁用系统锁屏验证（返回 RESULT_OK 才开启）。
    val appLockLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            appLock = true; DiemuPrefs.updateAppLock(true); notice("已开启应用锁")
        } else notice("未验证，应用锁未开启")
    }
    val navClearance = LocalNavClearance.current

    // 数据组右侧状态值：都是真实已有数据（下载进度 / 缓存占用 / 已装源数 / 版本号）。
    val downloadSummary by model.downloadManager.summary.collectAsStateWithLifecycle()
    val downloadStatus = when {
        downloadSummary.inProgressCount > 0 -> "下载中 ${downloadSummary.inProgressCount}"
        downloadSummary.pausedCount > 0 -> "已暂停 ${downloadSummary.pausedCount}"
        downloadSummary.completedCount > 0 -> "已下 ${downloadSummary.completedCount} 集"
        else -> null
    }
    var cacheBytes by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) { cacheBytes = CacheStorage.measure(context).totalBytes }
    val pluginRepo = remember(context) { com.hongguo.android.plugin.PluginRepository.get(context) }
    val sourceRules by pluginRepo.rules.collectAsStateWithLifecycle()
    val vodSites by remember(context) { com.hongguo.android.plugin.VodRepository.get(context) }.sites.collectAsStateWithLifecycle()
    val sourceCount = (sourceRules.size + vodSites.size).takeIf { it > 0 }
    val themeModeLabel = state.themeMode.orDefaultFor(state.themeStyle).label
    // 旧版已保存的 session 没有 avatarUrl：进入「我的」页时向 /auth/v1/user 静默补拉一次。
    LaunchedEffect(session?.userId, session?.avatarUrl) {
        if (session != null && session.avatarUrl.isBlank()) authManager.fetchMissingAvatar()
    }
    val changeIncognito: (Boolean) -> Unit = { incognito = it; DiemuPrefs.updateIncognito(it); notice(if (it) "无痕模式已开启" else "无痕模式已关闭") }
    val changeAppLock: (Boolean) -> Unit = { on ->
        if (!on) {
            appLock = false; DiemuPrefs.updateAppLock(false); notice("已关闭应用锁")
        } else if (!AppLock.isAvailable(context)) {
            appLock = false; notice("设备未设置锁屏，无法开启应用锁")
        } else {
            val intent = AppLock.confirmIntent(context, "开启应用锁")
            if (intent == null) { appLock = false; notice("设备未设置锁屏，无法开启应用锁") }
            else runCatching { appLockLauncher.launch(intent) }.onFailure { appLock = false; notice("无法调起验证") }
        }
    }

    // 与外层页面共用 COUI 导航库，保留首页滚动位置并支持预测返回。
    // Pager 缓存的相邻标签不能拦截当前标签的系统返回。
    val stack = remember(section, state.tab) {
        buildList {
            add(SettingsSection.NONE)
            if (section != SettingsSection.NONE && state.tab != AppTab.HOME && state.tab != AppTab.CATEGORY) add(section)
        }
    }
    val homePage: @Composable () -> Unit = {
        CouiPageScaffold(
            title = "设置",
            topBarStyle = if (isWideWindow()) CouiTopBarStyle.Small else CouiTopBarStyle.SettingsHome,
            modifier = Modifier.testTag("my_screen"),
            actions = {
                Box {
                    MyAccountAvatarButton(
                        session = session,
                        onClick = {
                            if (session == null) onDiemuAuth() else accountMenuOpen = true
                        },
                    )
                    if (session != null) {
                        DiemuAccountBubbleMenu(
                            show = accountMenuOpen,
                            onDismiss = { accountMenuOpen = false },
                            onDeviceManagement = { accountMenuOpen = false; deviceDialogOpen = true },
                            onAccountSecurity = { accountMenuOpen = false; securityDialogOpen = true },
                            onSignOut = {
                                accountMenuOpen = false
                                deviceDialogOpen = false
                                securityDialogOpen = false
                                deleteConfirmOpen = false
                                coroutineScope.launch {
                                    authManager.signOut()
                                    notice("已退出叠幕账号")
                                }
                            },
                        )
                    }
                }
            },
        ) { contentScope ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxSize()
                        .couiVerticalScroll(rememberScrollState())
                        .padding(contentScope.contentPadding)
                        .padding(bottom = 24.dp + navClearance),
                ) {
                    val remoteState by RemoteAdminRuntime.state.collectAsStateWithLifecycle()
                    if (RemoteAdminCodec.maintenanceActive(remoteState.config)) {
                        DiemuCard(
                            Modifier.fillMaxWidth().padding(horizontal = DiemuMaterial.PageMargin).testTag("maintenance_banner"),
                        ) {
                            Text(
                                "维护模式",
                                color = COUITheme.colorScheme.labelPrimary,
                                style = COUITheme.textStyles.bodyM,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "在线服务维护中，部分功能可能暂时不可用。",
                                color = COUITheme.colorScheme.labelSecondary,
                                style = COUITheme.textStyles.bodyXS,
                            )
                        }
                        Spacer(Modifier.height(DiemuMaterial.ItemGap))
                    }
                    SettingsGroup(title = "常规") {
                        item {
                            SettingsEntry(
                                title = "外观",
                                icon = COUIIcons.Theme,
                                tag = "my_theme",
                                value = themeModeLabel,
                                onClick = { model.selectTab(AppTab.THEME_STYLE) },
                            )
                        }
                        item {
                            SettingsEntry(
                                title = "通用",
                                icon = COUIIcons.Tune,
                                tag = "my_general",
                                onClick = { section = SettingsSection.GENERAL },
                            )
                        }
                        item {
                            SettingsEntry(
                                title = "隐私与安全",
                                icon = COUIIcons.Lock,
                                tag = "my_privacy_security",
                                onClick = { section = SettingsSection.PRIVACY },
                            )
                        }
                    }
                    SettingsGroup(title = "播放") {
                        item {
                            SettingsEntry(
                                title = "字幕",
                                icon = COUIIcons.Notes,
                                tag = "my_subtitle",
                                onClick = { section = SettingsSection.SUBTITLE },
                            )
                        }
                        item {
                            SettingsEntry(
                                title = "音频",
                                icon = COUIIcons.VolumeUp,
                                tag = "my_audio",
                                onClick = { section = SettingsSection.AUDIO },
                            )
                        }
                        item {
                            SettingsEntry(
                                title = "播放",
                                icon = COUIIcons.Play,
                                tag = "my_playback",
                                value = playbackSpeedLabel(state.playbackSpeed),
                                onClick = { model.selectTab(AppTab.PLAYBACK_SETTINGS) },
                            )
                        }
                    }
                    SettingsGroup(title = "数据") {
                        item {
                            SettingsEntry(
                                title = "缓存",
                                icon = COUIIcons.Folder,
                                tag = "my_cache",
                                value = cacheBytes?.let(CacheStorage::formatBytes) ?: "计算中…",
                                onClick = { model.selectTab(AppTab.STORAGE_SETTINGS) },
                            )
                        }
                        item {
                            SettingsEntry(
                                title = "下载",
                                icon = COUIIcons.Download,
                                tag = "my_downloads",
                                value = downloadStatus,
                                onClick = model::openDownloadManager,
                            )
                        }
                        item {
                            SettingsEntry(
                                title = "源与订阅",
                                icon = COUIIcons.Layers,
                                tag = "my_sources",
                                value = sourceCount?.let { "$it 个" },
                                onClick = { model.selectTab(AppTab.SOURCE_MANAGER) },
                            )
                        }
                        item {
                            SettingsEntry(
                                title = "备份与还原",
                                icon = COUIIcons.UploadCloud,
                                tag = "my_backup_sync",
                                onClick = { model.selectTab(AppTab.BACKUP_SYNC) },
                            )
                        }
                        item {
                            SettingsEntry(
                                title = "年度报告",
                                icon = COUIIcons.Months,
                                tag = "my_annual_report",
                                onClick = { model.selectTab(AppTab.ANNUAL_REPORT) },
                            )
                        }
                    }
                    SettingsGroup(title = "其它") {
                        item {
                            SettingsEntry(
                                title = "检查更新",
                                icon = COUIIcons.Update,
                                tag = "my_update",
                                value = "v${BuildConfig.VERSION_NAME}",
                                onClick = { updateModel.showUpdateDialog(about = false) },
                            )
                        }
                        item {
                            SettingsEntry(
                                title = "关于",
                                icon = COUIIcons.Info,
                                tag = "my_about",
                                onClick = { section = SettingsSection.ABOUT },
                            )
                        }
                    }
                }
                val activeSession = session
                if (deviceDialogOpen && activeSession != null) {
                    DiemuDeviceManagementDialog(session = activeSession, onDismiss = { deviceDialogOpen = false })
                }
                if (securityDialogOpen && activeSession != null) {
                    DiemuAccountSecurityDialog(
                        session = activeSession,
                        onDismiss = { securityDialogOpen = false },
                        onDeleteAccount = { deleteConfirmOpen = true },
                    )
                }
                if (deleteConfirmOpen && activeSession != null) {
                    DiemuDeleteAccountDialog(
                        onDismiss = { deleteConfirmOpen = false },
                        onConfirm = {
                            deleteConfirmOpen = false
                            securityDialogOpen = false
                            notice(authManager.requestAccountDeletion())
                        },
                    )
                }
            }
        }
    }
    val renderPage: @Composable (SettingsSection) -> Unit = { page ->
        when (page) {
            SettingsSection.GENERAL -> GeneralSettingsPage(model, onBack = { section = SettingsSection.NONE })
            SettingsSection.PRIVACY -> PrivacySettingsPage(
                incognito = incognito, appLock = appLock, hiddenCount = DiemuPrefs.hiddenWorks.size,
                onIncognito = changeIncognito, onAppLock = changeAppLock,
                onBack = { section = SettingsSection.NONE },
            )
            SettingsSection.SUBTITLE -> SubtitleSettingsPage(onBack = { section = SettingsSection.NONE })
            SettingsSection.AUDIO -> AudioSettingsPage(
                backgroundPlayback = state.backgroundPlayback, onBackgroundPlayback = model::setBackgroundPlayback,
                onBack = { section = SettingsSection.NONE },
            )
            SettingsSection.ABOUT -> AboutSettingsPage(model, onBack = { section = SettingsSection.NONE })
            SettingsSection.NONE -> homePage()
        }
    }
    val currentPage by rememberUpdatedState(renderPage)
    val entries = rememberDecoratedNavEntries(
        backStack = stack,
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
        entryProvider = { page -> NavEntry(page) { currentPage(page) } },
    )
    NavDisplay(entries = entries, onBack = { section = SettingsSection.NONE })
}

@Composable
private fun GeneralSettingsPage(model: HongguoViewModel, onBack: () -> Unit) {
    SettingsPage(title = "通用", onBack = onBack, tag = "settings_general_page") {
        DiemuHomeSettings(model)
        SettingsGroup(title = "显示") {
            item {
                SettingSwitch(
                    title = "隐藏状态栏",
                    subtitle = "",
                    checked = DiemuPrefs.hideStatusBar,
                    tag = "hide_status_bar",
                    onChange = DiemuPrefs::updateHideStatusBar,
                )
            }
        }
        SettingsGroup(title = "通知") { item { ChaseReminderRow() } }
    }
}

@Composable
private fun PrivacySettingsPage(
    incognito: Boolean,
    appLock: Boolean,
    hiddenCount: Int,
    onIncognito: (Boolean) -> Unit,
    onAppLock: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    var hiddenDialogOpen by remember { mutableStateOf(false) }
    SettingsPage(title = "隐私与安全", onBack = onBack, tag = "settings_privacy_page") {
        SettingsGroup {
            item {
                SettingSwitch(
                    title = "无痕模式",
                    subtitle = "",
                    checked = incognito,
                    tag = "incognito_mode",
                    onChange = onIncognito,
                )
            }
            item {
                SettingSwitch(
                    title = "应用锁",
                    subtitle = "",
                    checked = appLock,
                    tag = "app_lock",
                    onChange = onAppLock,
                )
            }
            item {
                BasicComponent(
                    title = "隐藏的作品",
                    modifier = Modifier.testTag("my_hidden_works"),
                    endActions = { if (hiddenCount > 0) SettingsValueText("$hiddenCount 部") },
                    onClick = { hiddenDialogOpen = true },
                )
            }
        }
        DiemuCrashReportSettings()
        if (hiddenDialogOpen) HiddenWorksDialog(onDismiss = { hiddenDialogOpen = false })
    }
}

/** 第 5 波：设置 → 播放 → 字幕（字号 / 描边 / 底色，播放器外挂字幕按这套样式渲染）。 */
@Composable
private fun SubtitleSettingsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    var subtitleStyle by remember(context) { mutableStateOf(PluginPlayerPrefs.readSubtitleStyle(context)) }
    SettingsPage(title = "字幕", onBack = onBack, tag = "settings_subtitle_page") {
        SettingsGroup(title = "字幕样式") {
            item {
                OverlayDropdownPreference(
                    items = PluginSubtitleSize.entries.map { it.label },
                    selectedIndex = subtitleStyle.size.ordinal,
                    title = "字幕字号",
                    modifier = Modifier.testTag("settings_subtitle_size"),
                    onSelectedIndexChange = {
                        subtitleStyle = subtitleStyle.copy(size = PluginSubtitleSize.entries[it])
                        PluginPlayerPrefs.writeSubtitleStyle(context, subtitleStyle)
                    },
                )
            }
            item {
                SettingSwitch(
                    title = "字幕描边",
                    subtitle = "",
                    checked = subtitleStyle.outline,
                    tag = "settings_subtitle_outline",
                    onChange = {
                        subtitleStyle = subtitleStyle.copy(outline = it)
                        PluginPlayerPrefs.writeSubtitleStyle(context, subtitleStyle)
                    },
                )
            }
            item {
                OverlayDropdownPreference(
                    items = PluginSubtitleBackground.entries.map { it.label },
                    selectedIndex = subtitleStyle.background.ordinal,
                    title = "字幕底色",
                    modifier = Modifier.testTag("settings_subtitle_background"),
                    onSelectedIndexChange = {
                        subtitleStyle = subtitleStyle.copy(background = PluginSubtitleBackground.entries[it])
                        PluginPlayerPrefs.writeSubtitleStyle(context, subtitleStyle)
                    },
                )
            }
        }
    }
}

/** 第 5 波：设置 → 播放 → 音频（夜间音量 / 后台播放）。 */
@Composable
private fun AudioSettingsPage(backgroundPlayback: Boolean, onBackgroundPlayback: (Boolean) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var nightVolume by remember(context) { mutableStateOf(PluginPlayerPrefs.readNightVolume(context)) }
    SettingsPage(title = "音频", onBack = onBack, tag = "settings_audio_page") {
        SettingsGroup {
            item {
                SettingSwitch(
                    title = "夜间音量",
                    subtitle = "",
                    checked = nightVolume,
                    tag = "settings_night_volume",
                    onChange = {
                        nightVolume = it
                        PluginPlayerPrefs.writeNightVolume(context, it)
                    },
                )
            }
            item {
                SettingSwitch(
                    title = "后台播放",
                    subtitle = "",
                    checked = backgroundPlayback,
                    tag = "settings_background_playback",
                    onChange = onBackgroundPlayback,
                )
            }
        }
    }
}

@Composable
private fun AboutSettingsPage(model: HongguoViewModel, onBack: () -> Unit) {
    SettingsPage(title = stringResource(R.string.policy_about), onBack = onBack, tag = "settings_about_page") {
        AboutIdentity(Modifier.testTag("about_app_info"))
        SettingsGroup {
            item { AboutGuideEntry() }
            item {
                ArrowPreference(
                    title = stringResource(R.string.policy_privacy),
                    modifier = Modifier.testTag("my_privacy_about"),
                    onClick = { model.selectTab(AppTab.PRIVACY_POLICY) },
                )
            }
            item {
                ArrowPreference(
                    title = stringResource(R.string.policy_credits),
                    modifier = Modifier.testTag("my_licenses_about"),
                    onClick = { model.selectTab(AppTab.OPEN_SOURCE_LICENSES) },
                )
            }
            item { ProjectHomeEntry() }
        }
    }
}

/** 第 3 波：隐藏列表（继续观看里被隐藏的作品，可一键恢复）。 */
@Composable
private fun HiddenWorksDialog(onDismiss: () -> Unit) {
    val hidden = DiemuPrefs.hiddenWorks
    // 第 4.1 刀：弹窗内容显式沿用当前页面配色（深色模式下绝不出现深字压深底）。
    val scheme = COUITheme.colorScheme
    COUITheme(colors = scheme, textStyles = COUITheme.textStyles) {
        OverlayDialog(show = true, title = "隐藏的作品", onDismissRequest = onDismiss, customContent = {
            COUITheme(colors = scheme, textStyles = COUITheme.textStyles) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (hidden.isEmpty()) {
                        Text("还没有隐藏的作品", style = COUITheme.textStyles.bodyM, color = scheme.labelSecondary,
                            modifier = Modifier.padding(vertical = 12.dp).testTag("hidden_works_empty"))
                    } else {
                        hidden.sorted().forEach { key ->
                            BasicComponent(
                                title = key,
                                modifier = Modifier.testTag("hidden_work_$key"),
                                endActions = {
                                    TextButton("恢复", onClick = { DiemuPrefs.unhideWork(key) },
                                        modifier = Modifier.testTag("hidden_work_restore"), minWidth = 0.dp, materialBackdrop = false)
                                },
                            )
                        }
                    }
                }
            }
        }) {
            COUITheme(colors = scheme, textStyles = COUITheme.textStyles) {
                DialogButtonBar(negative = null, positive = null, neutral = DialogButtonBarAction("完成") { onDismiss() })
            }
        }
    }
}

@Composable
private fun MyAccountAvatarButton(
    session: DiemuSession?,
    onClick: () -> Unit,
) {
    val colors = COUITheme.colorScheme
    val context = LocalContext.current
    val avatarUrl = session?.avatarUrl.orEmpty()
    var avatarFailed by remember(avatarUrl) { mutableStateOf(false) }
    IconButton(
        onClick = onClick,
        backgroundColor = if (session != null) colors.primary else Color.Unspecified,
        modifier = Modifier.size(40.dp).testTag("my_account_avatar")
            .semantics { contentDescription = if (session != null) "账号菜单" else "登录叠幕账号" },
    ) {
        if (session != null) {
            // 首字母兜底：加载中 / 头像地址为空 / 加载失败时都显示它，不出现空白圆。
            Text(
                text = session.displayName.trim().take(1).uppercase().ifEmpty { "叠" },
                color = colors.onPrimary,
                style = COUITheme.textStyles.headlineXS,
                fontWeight = FontWeight.Bold,
            )
            if (avatarUrl.isNotBlank() && !avatarFailed) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(avatarUrl)
                        .crossfade(AppMotion.ImageCrossfadeMillis)
                        .build(),
                    contentDescription = "账号头像",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                    onError = { avatarFailed = true },
                )
            }
        } else {
            Icon(COUIIcons.Contacts, null, modifier = Modifier.size(22.dp), tint = colors.labelSecondary)
        }
    }
}

/** 头像下方的轻量气泡菜单（对齐录屏 t=08s / t=10s）：设备管理 / 账号与安全 > / 分割线 / 红色退出登录。 */
@Composable
private fun DiemuAccountBubbleMenu(
    show: Boolean,
    onDismiss: () -> Unit,
    onDeviceManagement: () -> Unit,
    onAccountSecurity: () -> Unit,
    onSignOut: () -> Unit,
) {
    val menuHaptics = rememberAppHaptics()
    val items = listOf(
        DropdownItem(
            text = "设备管理",
            icon = { iconModifier -> Icon(COUIIcons.Phone, null, iconModifier) },
        ),
        DropdownItem(
            text = "账号与安全",
            icon = { iconModifier -> Icon(COUIIcons.Lock, null, iconModifier) },
            trailingContent = {
                Icon(COUIIcons.ChevronForward, null, Modifier.size(16.dp), tint = COUITheme.colorScheme.labelSecondary)
            },
        ),
        DropdownItem(
            text = "退出登录",
            alert = true,
            icon = { iconModifier -> Icon(COUIIcons.RemoveContact, null, iconModifier) },
        ),
    )
    OverlayListPopup(
        show = show,
        alignment = PopupPositionProvider.Align.TopEnd,
        onDismissRequest = onDismiss,
        minWidth = 176.dp,
    ) {
        ListPopupColumn {
            items.forEachIndexed { index, item ->
                // 分割线在「退出登录」之前（录屏 t=08s / t=10s）：渲染成中性带，不占选项序号。
                if (index == 2) DropdownGroupDivider()
                DropdownImpl(
                    item = item,
                    optionSize = items.size,
                    isSelected = false,
                    index = index,
                    reserveIconSlot = true,
                    onSelectedIndexChange = { selected ->
                        menuHaptics(AppHaptic.Tap)
                        when (selected) {
                            0 -> onDeviceManagement()
                            1 -> onAccountSecurity()
                            2 -> onSignOut()
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun DiemuAccountInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyS, modifier = Modifier.width(72.dp))
        Text(value, color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.bodyM, modifier = Modifier.weight(1f))
    }
}

/** 设备管理：本机设备名 / 平台 / 当前叠幕账号会话状态提示。 */
@Composable
private fun DiemuDeviceManagementDialog(session: DiemuSession, onDismiss: () -> Unit) {
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    val deviceName = listOf(Build.MANUFACTURER, Build.MODEL)
        .map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ").ifBlank { "本机设备" }
    OverlayDialog(
        show = true,
        modifier = Modifier.testTag("diemu_device_dialog"),
        title = "设备管理",
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        onDismissRequest = onDismiss,
        customContent = {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DiemuAccountInfoRow("当前设备", deviceName)
                DiemuAccountInfoRow("系统平台", "Android ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）")
                DiemuAccountInfoRow("会话状态", "已登录 · ${diemuProviderLabel(session.provider)}")
                Text(
                    "本机是当前登录设备；多设备列表与远程下线将在叠幕云端同步开通后可用。",
                    style = COUITheme.textStyles.bodyXS,
                    color = COUITheme.colorScheme.labelSecondary,
                )
            }
        },
    ) {
        DialogButtonBar(
            negative = null,
            positive = DialogButtonBarAction(text = "知道了", recommended = true, onClick = onDismiss),
            neutral = null,
        )
    }
}

/** 账号与安全（二级菜单）：当前账号邮箱 / 登录方式 + 红色「删除账号」入口。 */
@Composable
private fun DiemuAccountSecurityDialog(
    session: DiemuSession,
    onDismiss: () -> Unit,
    onDeleteAccount: () -> Unit,
) {
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    OverlayDialog(
        show = true,
        modifier = Modifier.testTag("diemu_security_dialog"),
        title = "账号与安全",
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        onDismissRequest = onDismiss,
        customContent = {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DiemuAccountInfoRow("当前账号", session.email.ifBlank { session.displayName })
                DiemuAccountInfoRow("登录方式", diemuProviderLabel(session.provider))
                DiemuAccountInfoRow("会话存储", "仅本机（Keystore 加密）")
                Text(
                    "删除账号后，叠幕账号与云端同步数据将无法恢复。",
                    style = COUITheme.textStyles.bodyXS,
                    color = COUITheme.colorScheme.labelSecondary,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .clip(SquircleShape(12.dp))
                        .testTag("diemu_account_delete")
                        .couiClickable(role = Role.Button, onClick = onDeleteAccount)
                        .padding(horizontal = 4.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(COUIIcons.Delete, null, modifier = Modifier.size(20.dp), tint = COUITheme.colorScheme.error)
                    Text("删除账号", color = COUITheme.colorScheme.error, style = COUITheme.textStyles.bodyM, fontWeight = FontWeight.Medium)
                }
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(text = "关闭", onClick = onDismiss),
            positive = null,
            neutral = null,
        )
    }
}

/** 「删除账号」二次确认：破坏性操作用 COUI neutral 槽（错误红色）。 */
@Composable
private fun DiemuDeleteAccountDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    OverlayDialog(
        show = true,
        modifier = Modifier.testTag("diemu_delete_confirm"),
        title = "删除账号？",
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        onDismissRequest = onDismiss,
        customContent = {
            Text(
                "删除后叠幕账号及云端同步数据将无法恢复。",
                modifier = Modifier.padding(horizontal = 24.dp),
                style = COUITheme.textStyles.bodyM,
            )
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(text = "取消", onClick = onDismiss),
            positive = null,
            neutral = DialogButtonBarAction(text = "确认删除", onClick = onConfirm),
        )
    }
}

@Composable
internal fun AccountStatGrid(
    count: Int,
    minCellWidth: Dp,
    modifier: Modifier = Modifier,
    content: @Composable (index: Int, modifier: Modifier) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val widthPerStat = minCellWidth * LocalDensity.current.fontScale
        val columns = when {
            maxWidth >= widthPerStat * count -> count
            maxWidth >= widthPerStat * 2 -> 2
            else -> 1
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            (0 until count).chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    row.forEach { index -> content(index, Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun AccountQuickStat(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    valueColor: Color = COUITheme.colorScheme.labelPrimary,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(SquircleShape(12.dp))
            .couiClickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Text(value, color = valueColor, style = COUITheme.textStyles.bodyXL, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(label, color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyXS, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun SettingsPage(
    title: String,
    onBack: () -> Unit,
    tag: String,
    topBarStyle: CouiTopBarStyle = CouiTopBarStyle.Large,
    topBarScrim: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scrollState = rememberScrollState()
    val navClearance = LocalNavClearance.current
    CouiPageScaffold(
        title = title,
        onBack = onBack,
        wide = isWideWindow(),
        topBarStyle = topBarStyle,
        topBarScrim = topBarScrim,
        modifier = Modifier.testTag(tag),
    ) { scope ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                // The safe area belongs to the scroll content so the header can blur it as it passes underneath.
                modifier = Modifier.widthIn(max = 680.dp).fillMaxSize()
                    .couiVerticalScroll(scrollState)
                    .padding(scope.contentPadding)
                    .padding(bottom = 24.dp + navClearance),
            ) { content() }
        }
    }
}

@Composable
/**
 * 设置分组：COUI example 设置页的分组写法（example/shared/.../page/SettingsPage.kt:115–128）——
 * 可选 [PreferenceCategory] 标题 + 左右 16dp、组间 16dp 的 [Card] + [CardListGroup]。
 * 第二十三轮：组间距 12→16dp，与 example（SettingsPage.kt:123）和 ColorOS 16/17 实拍（卡片间 16dp）一致。
 * [footer] 是 ColorOS 卡片下方的灰色说明，用 COUI [PagerFooterPreference]（不带页底额外边距）。
 */
internal fun SettingsGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    footer: String? = null,
    rows: CardListGroupScope.() -> Unit,
) {
    if (title != null) PreferenceCategory(title = title)
    Card(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = if (footer != null) 0.dp else 16.dp)) {
        CardListGroup(content = rows)
    }
    if (footer != null) PagerFooterPreference(summary = footer, withExtraMarginBottom = false)
}

/**
 * 设置行右侧的值文本。字号照 COUI example `PreferenceEndText`（PreferenceDemoParts.kt:216–226，bodyM 14sp）；
 * 颜色以 ColorOS 16/17 实拍为准（值文本 #666–#727272 ≈ labelSecondary），example 用的是更浅的 labelTertiary。
 */
@Composable
internal fun SettingsValueText(text: String, enabled: Boolean = true) {
    Text(
        text = text,
        style = COUITheme.textStyles.bodyM,
        color = if (enabled) COUITheme.colorScheme.labelSecondary else COUITheme.colorScheme.disabledNeutral,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun SettingsFooter(summary: String) {
    PagerFooterPreference(summary = summary)
}

@Composable
internal fun SystemSettingsScreen(
    state: HongguoUiState,
    accountState: AccountState = AccountState(),
    onAppearance: () -> Unit,
    onPlayback: () -> Unit,
    onAccount: () -> Unit,
    onStorage: () -> Unit,
    onDownloads: () -> Unit = {},
    onSources: () -> Unit = {},
    onUpdate: () -> Unit = {},
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var cacheBytes by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) { cacheBytes = CacheStorage.measure(context).totalBytes }

    SettingsPage(
        title = stringResource(R.string.settings_title),
        onBack = onBack,
        tag = "settings_screen",
        topBarStyle = CouiTopBarStyle.SettingsHome,
    ) {
        // 第二十三轮：ColorOS 16/17 设置首页不用分组标题，只靠卡片分组（实拍见
        // repos/coloros17-settings-ref），账号单独一张卡放最上面。分组：账号 / 外观·播放 / 下载·存储。
        SettingsGroup {
            item {
                SettingsEntry(
                    title = stringResource(R.string.settings_account),
                    summary = stringResource(R.string.settings_account_summary),
                    value = accountSettingsStatusPill(accountState),
                    icon = COUIIcons.UploadCloud,
                    tag = "settings_account",
                    onClick = onAccount,
                )
            }
        }
        SettingsGroup {
            item {
                SettingsEntry(
                    title = stringResource(R.string.settings_appearance),
                    summary = stringResource(R.string.settings_appearance_summary),
                    value = state.themeMode.orDefaultFor(state.themeStyle).label,
                    icon = COUIIcons.Theme,
                    tag = "settings_theme",
                    onClick = onAppearance,
                )
            }
            item {
                SettingsEntry(
                    title = stringResource(R.string.settings_playback),
                    summary = stringResource(R.string.settings_playback_summary),
                    value = playbackSpeedLabel(state.playbackSpeed),
                    icon = COUIIcons.Tune,
                    tag = "settings_playback",
                    onClick = onPlayback,
                )
            }
        }
        SettingsGroup {
            // sync17-d7：插件视频源（d8 影视接口、动漫 Kazumi 规则；d11 删掉了电视直播源）。
            item {
                val pluginRepo = remember(context) { com.hongguo.android.plugin.PluginRepository.get(context) }
                val sourceRules by pluginRepo.rules.collectAsStateWithLifecycle()
                val vodSites by remember(context) { com.hongguo.android.plugin.VodRepository.get(context) }.sites.collectAsStateWithLifecycle()
                SettingsEntry(
                    title = "源管理",
                    summary = "影视接口与动漫规则",
                    value = (sourceRules.size + vodSites.size).takeIf { it > 0 }?.let { "$it 个" },
                    icon = COUIIcons.Layers,
                    tag = "settings_sources",
                    onClick = onSources,
                )
            }
            item {
                SettingsEntry(
                    title = "下载设置",
                    summary = "仅 Wi-Fi、并发数、默认画质与保存目录",
                    icon = COUIIcons.Download,
                    tag = "settings_downloads",
                    onClick = onDownloads,
                )
            }
            item {
                SettingsEntry(
                    title = stringResource(R.string.settings_storage),
                    summary = stringResource(R.string.settings_storage_summary),
                    value = cacheBytes?.let(CacheStorage::formatBytes) ?: stringResource(R.string.settings_measure_pending),
                    icon = COUIIcons.Folder,
                    tag = "settings_storage",
                    onClick = onStorage,
                )
            }
        }
    }
}

@Composable
private fun SettingsEntry(
    title: String,
    icon: ImageVector,
    tag: String,
    summary: String? = null,
    value: String? = null,
    onClick: () -> Unit,
) {
    ArrowPreference(
        title = title,
        summary = summary,
        modifier = Modifier.testTag(tag),
        startAction = { Icon(icon, contentDescription = null, tint = COUITheme.colorScheme.primary, modifier = Modifier.size(24.dp)) },
        endActions = { if (value != null) SettingsValueText(value) },
        onClick = onClick,
    )
}

/** 第 5 波：外观主题弹窗——三张小预览卡片（跟随系统 / 浅色模式 / 深色模式）+ 8 颗圆形主题色球 + OLED 纯黑开关。 */
@Composable
private fun ThemePickerDialog(state: HongguoUiState, model: HongguoViewModel, onDismiss: () -> Unit) {
    val colors = COUITheme.colorScheme
    val systemDark = isSystemInDarkTheme()
    val systemAccent = rememberThemeAccentFamily(ThemeAccent.DYNAMIC) ?: COUIThemeColors.Blue
    OverlayDialog(
        show = true,
        title = "外观主题",
        onDismissRequest = onDismiss,
        customContent = {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // 三张预览卡片
                Row(Modifier.fillMaxWidth().testTag("theme_preview_cards"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        val selected = state.themeMode.orDefaultFor(state.themeStyle) == mode
                        val previewDark = resolveDark(mode, systemDark)
                        val label = when (mode) {
                            ThemeMode.SYSTEM -> "跟随系统"
                            ThemeMode.LIGHT -> "浅色模式"
                            ThemeMode.DARK -> "深色模式"
                        }
                        Column(
                            modifier = Modifier.weight(1f)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                                .background(if (selected) colors.containerTheme else colors.container4)
                                .border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.divider,
                                    androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                                .semantics { this.selected = selected }
                                .couiClickable(role = Role.RadioButton) { if (!selected) model.setThemeMode(mode) }
                                .padding(8.dp)
                                .testTag("theme_preview_${mode.key}"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                Modifier.fillMaxWidth().height(56.dp)
                                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                                    .background(if (previewDark) Color(0xFF17191E) else Color(0xFFF7F5F0)),
                            ) {
                                Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Box(Modifier.fillMaxWidth(.72f).height(6.dp)
                                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp))
                                        .background(if (previewDark) Color.White.copy(alpha = .78f) else Color(0xFF14181F)))
                                    Box(Modifier.fillMaxWidth(.48f).height(5.dp)
                                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp))
                                        .background(if (previewDark) Color.White.copy(alpha = .38f) else Color(0xFF5F646C).copy(alpha = .7f)))
                                    Box(Modifier.width(24.dp).height(11.dp)
                                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                                        .background(colors.primary))
                                }
                            }
                            Text(label, style = COUITheme.textStyles.bodyXS,
                                color = if (selected) colors.primaryText else colors.labelPrimary,
                                maxLines = 1, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
                // 8 颗圆形主题色球
                Column(Modifier.fillMaxWidth().testTag("theme_color_balls"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ThemeAccent.entries.chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            row.forEach { accent ->
                                val selected = state.themeAccent == accent
                                val family = accent.family ?: systemAccent
                                val swatch = if (colors.isDark) family.dark.primary else family.light.primary
                                Box(
                                    modifier = Modifier.size(38.dp)
                                        .clip(CircleShape)
                                        .background(swatch)
                                        .border(if (selected) 2.5.dp else 1.dp, if (selected) colors.labelPrimary else colors.divider, CircleShape)
                                        .semantics {
                                            contentDescription = accent.label
                                            this.selected = selected
                                        }
                                        .couiClickable(role = Role.RadioButton) { if (!selected) model.setThemeAccent(accent) }
                                        .testTag("theme_accent_${accent.key}"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        val argb = swatch.toArgb()
                                        val blackContrast = PosterColorMath.contrast(argb, Color.Black.toArgb())
                                        val whiteContrast = PosterColorMath.contrast(argb, Color.White.toArgb())
                                        Icon(
                                            COUIIcons.Ok, null,
                                            tint = if (blackContrast > whiteContrast) Color.Black else Color.White,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                // OLED 纯黑开关（放在主题弹窗里，选深色后压到 #000000）
                SettingSwitch(
                    title = "OLED 纯黑",
                    subtitle = "",
                    checked = DiemuPrefs.oledBlack,
                    tag = "oled_black",
                    onChange = DiemuPrefs::updateOledBlack,
                )
            }
        },
    ) {
        DialogButtonBar(negative = null, positive = DialogButtonBarAction("完成") { onDismiss() }, neutral = null)
    }
}

@Composable
internal fun ThemeStyleScreen(state: HongguoUiState, model: HongguoViewModel, onBack: () -> Unit) {
    var themeDialog by remember { mutableStateOf(false) }
    SettingsPage(stringResource(R.string.settings_appearance), onBack, "theme_screen") {
        SettingsGroup(title = "主题") {
            item {
                BasicComponent(
                    title = "外观主题",
                    modifier = Modifier.testTag("theme_mode"),
                    endActions = { SettingsValueText("${state.themeMode.orDefaultFor(state.themeStyle).label} · ${state.themeAccent.label}") },
                    onClick = { themeDialog = true },
                )
            }
        }
        // d10：取色开关在「海报取色」一组（界面跟随 / 详情页跟随 / 取色强度）。
        DiemuTintSettings(state, model)
        if (!BuildConfig.DIEMU_BRAND) SettingsGroup(title = stringResource(R.string.settings_display_appearance)) {
            item {
                OverlayDropdownPreference(
                    items = AppThemeStyle.entries.map { it.label },
                    selectedIndex = state.themeStyle.ordinal,
                    title = stringResource(R.string.settings_page_layout),
                    modifier = Modifier.testTag("settings_theme_style"),
                    onSelectedIndexChange = { model.setThemeStyle(AppThemeStyle.entries[it]) },
                )
            }
        }
        if (BuildConfig.TV_UI) SettingsGroup(title = stringResource(R.string.settings_display_device)) {
            item { DisplayModeSetting() }
        }
        if (themeDialog) ThemePickerDialog(state, model) { themeDialog = false }
    }
}

@Composable
private fun DisplayModeSetting() {
    val context = LocalContext.current
    var mode by remember(context) { mutableStateOf(TvMode.read(context)) }
    OverlayDropdownPreference(
        items = DisplayMode.entries.map { it.label },
        selectedIndex = mode.ordinal,
        title = "界面模式",
        modifier = Modifier.testTag("settings_display_mode"),
        summary = "自动识别电视与机顶盒",
        onSelectedIndexChange = { index ->
            val option = DisplayMode.entries[index]
            if (option != mode) {
                mode = option
                val activity = context.findActivity()
                if (activity != null) TvMode.applySelectionFromPhone(activity, option)
                else TvMode.write(context, option)
            }
        },
    )
}

@Composable
internal fun PlaybackSettingsScreen(state: HongguoUiState, model: HongguoViewModel, onBack: () -> Unit) {
    // 第 5 波：播放页只留播放相关（字幕 / 音频 / 夜间音量 / 字幕样式已收进各自二级子页）。
    val context = androidx.compose.ui.platform.LocalContext.current
    var animeSharpen by remember(context) { mutableStateOf(PluginPlayerPrefs.readSharpen(context)) }
    var preferSoftware by remember(context) { mutableStateOf(PluginPlayerPrefs.readPreferSoftwareDecode(context)) }
    var dataSaver by remember(context) { mutableStateOf(DiemuPrefs.dataSaver) }
    SettingsPage(
        title = stringResource(R.string.settings_playback),
        onBack = onBack,
        tag = "playback_screen",
    ) {
        SettingsGroup(title = "连播与预加载") {
            item {
                SettingSwitch(
                    title = "自动连播下一集",
                    subtitle = "",
                    checked = state.autoPlayNext,
                    tag = "settings_autoplay",
                    onChange = model::setAutoPlayNext,
                )
            }
            item {
                SettingSwitch(
                    title = "下一集预加载",
                    subtitle = "",
                    checked = state.preloadNext,
                    tag = "settings_preload",
                    onChange = model::setPreloadNext,
                )
            }
            item {
                SettingSwitch(
                    title = "推荐预加载",
                    subtitle = "",
                    checked = state.preloadRecommend,
                    tag = "settings_preload_recommend",
                    onChange = model::setPreloadRecommend,
                )
            }
            item {
                SettingSwitch(
                    title = "省流量模式",
                    subtitle = "",
                    checked = dataSaver,
                    tag = "settings_data_saver",
                    onChange = { dataSaver = it; DiemuPrefs.updateDataSaver(it) },
                )
            }
        }
        SettingsGroup(title = "画质增强") {
            item {
                SettingSwitch(
                    title = "动漫超清锐化",
                    subtitle = "",
                    checked = animeSharpen,
                    tag = "settings_anime_sharpen",
                    onChange = {
                        animeSharpen = it
                        PluginPlayerPrefs.writeSharpen(context, it)
                    },
                )
            }
        }
        // 第 3 波：硬解 / 软解切换（自动 = 系统硬解优先；优先软解 = Media3 PREFER_SOFTWARE）。
        SettingsGroup(title = "解码") {
            item {
                SettingSwitch(
                    title = "优先软件解码",
                    subtitle = "",
                    checked = preferSoftware,
                    tag = "settings_software_decode",
                    onChange = {
                        preferSoftware = it
                        PluginPlayerPrefs.writePreferSoftwareDecode(context, it)
                    },
                )
            }
        }
        SettingsGroup(title = "默认画质与倍速") {
            item {
                OverlayDropdownPreference(
                    items = PlaybackQualities.map(::playbackQualityLabel),
                    selectedIndex = PlaybackQualities.indexOf(state.playbackQuality).coerceAtLeast(0),
                    title = "默认播放清晰度",
                    modifier = Modifier.testTag("settings_quality"),
                    onSelectedIndexChange = { model.setDefaultPlaybackQuality(PlaybackQualities[it]) },
                )
            }
            item {
                OverlayDropdownPreference(
                    items = PlaybackSpeeds.map(::playbackSpeedLabel),
                    selectedIndex = PlaybackSpeeds.indexOf(state.playbackSpeed).coerceAtLeast(0),
                    title = "默认播放倍速",
                    modifier = Modifier.testTag("settings_speed"),
                    onSelectedIndexChange = { model.setPlaybackSpeed(PlaybackSpeeds[it]) },
                )
            }
        }
        SettingsGroup(title = "画中画") {
            item {
                SettingSwitch(
                    title = "自动进入画中画",
                    subtitle = "",
                    checked = state.autoPictureInPicture,
                    tag = "settings_auto_pip",
                    onChange = model::setAutoPictureInPicture,
                )
            }
        }
        SettingsGroup(title = "播放界面") {
            item {
                SettingSwitch(
                    title = "竖屏默认隐藏状态栏",
                    subtitle = "",
                    checked = state.portraitHideStatusBar,
                    tag = "settings_portrait_hide_status_bar",
                    onChange = model::setPortraitHideStatusBar,
                )
            }
            item {
                SettingSwitch(
                    title = "默认开启官方弹幕",
                    subtitle = "",
                    checked = state.danmaku.enabled,
                    tag = "settings_danmaku",
                    onChange = model::setDanmakuEnabled,
                )
            }
        }
        SettingsGroup(
            modifier = Modifier.testTag("settings_gestures_card"),
            title = "横屏手势",
        ) {
            item {
                OverlayDropdownPreference(
                    items = LandscapeVerticalGesture.entries.map { it.label },
                    selectedIndex = state.playerGestures.leftVertical.ordinal,
                    title = "左侧上下滑动",
                    modifier = Modifier.testTag("settings_gesture_left"),
                    onSelectedIndexChange = { model.setLandscapeLeftGesture(LandscapeVerticalGesture.entries[it]) },
                )
            }
            item {
                OverlayDropdownPreference(
                    items = LandscapeVerticalGesture.entries.map { it.label },
                    selectedIndex = state.playerGestures.middleVertical.ordinal,
                    title = "中间上下滑动",
                    modifier = Modifier.testTag("settings_gesture_middle"),
                    onSelectedIndexChange = { model.setLandscapeMiddleGesture(LandscapeVerticalGesture.entries[it]) },
                )
            }
            item {
                OverlayDropdownPreference(
                    items = LandscapeVerticalGesture.entries.map { it.label },
                    selectedIndex = state.playerGestures.rightVertical.ordinal,
                    title = "右侧上下滑动",
                    modifier = Modifier.testTag("settings_gesture_right"),
                    onSelectedIndexChange = { model.setLandscapeRightGesture(LandscapeVerticalGesture.entries[it]) },
                )
            }
            item {
                OverlayDropdownPreference(
                    items = LandscapeHorizontalGesture.entries.map { it.label },
                    selectedIndex = state.playerGestures.horizontal.ordinal,
                    title = "左右滑动",
                    modifier = Modifier.testTag("settings_gesture_horizontal"),
                    onSelectedIndexChange = { model.setLandscapeHorizontalGesture(LandscapeHorizontalGesture.entries[it]) },
                )
            }
        }
    }
}

/** 第 5 波：缓存管理——顶部横向彩色占用比例条 + 分类明细（图片 / 接口 / 下载 / 其他）+ 一键清除全部缓存。 */
@Composable
internal fun StorageSettingsScreen(
    updateState: UpdateUiState,
    updateModel: UpdateViewModel,
    model: HongguoViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    SettingsPage(
        title = stringResource(R.string.storage_title),
        onBack = onBack,
        tag = "storage_screen",
    ) {
        CacheUsageGroups(
            downloading = updateState.downloading,
            measure = { CacheStorage.measure(context) },
            clear = { category, allowUpdates ->
                val after = if (category == null) {
                    CacheStorage.clearAll(context, allowUpdatesCleanup = allowUpdates)
                } else {
                    CacheStorage.clear(context, category, allowUpdatesCleanup = allowUpdates)
                }
                if (allowUpdates && category.includesUpdates() && after.updatesBytes == 0L) {
                    updateModel.clearDownloadedFile()
                }
                after
            },
        )
        val watchStatsState by model.watchStats.state.collectAsStateWithLifecycle()
        SettingsGroup(title = "观看统计") {
            item { ClearWatchStatsRow(enabled = watchStatsState.dayMillis.isNotEmpty()) { model.watchTimeTracker.clear() } }
        }
    }
}

/** null 表示全部分类。更新下载期间只保护安装包，「其他」中的视频缓冲仍可清理。 */
private fun CacheCategory?.includesUpdates() =
    this == null || this == CacheCategory.OTHER || this == CacheCategory.UPDATES

private fun CacheSnapshot.bytesFor(category: CacheCategory?, includeUpdates: Boolean = true): Long {
    val bytes = when (category) {
        null -> totalBytes
        CacheCategory.MEDIA -> mediaBytes
        CacheCategory.IMAGE -> imageBytes
        CacheCategory.UPDATES -> updatesBytes
        CacheCategory.API -> apiBytes
        CacheCategory.DOWNLOAD -> downloadBytes
        CacheCategory.OTHER -> otherBytes
    }
    return if (includeUpdates || !category.includesUpdates()) bytes else bytes - updatesBytes
}

private data class CacheSection(
    val category: CacheCategory,
    val label: Int,
    val title: Int,
    val subtitle: Int,
    val color: Color,
    val tag: String,
)

private data class CacheRelease(val bytes: Long, val skippedUpdate: Boolean)

@Composable
internal fun CacheUsageGroups(
    downloading: Boolean,
    measure: suspend () -> CacheSnapshot,
    clear: suspend (CacheCategory?, Boolean) -> CacheSnapshot,
) {
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<CacheSnapshot?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<Int?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var release by remember { mutableStateOf<CacheRelease?>(null) }

    LaunchedEffect(attempt, downloading) {
        // 清理操作本身会重新统计，不在并行测量结束时覆盖它的结果。
        if (clearing) return@LaunchedEffect
        snapshot = null
        error = null
        release = null
        try {
            snapshot = measure()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = R.string.storage_measure_failed
        }
    }

    fun clearCache(category: CacheCategory?) {
        val allowUpdates = !downloading
        val before = snapshot?.bytesFor(category, allowUpdates) ?: return
        if (clearing || before <= 0L) return
        clearing = true
        release = null
        scope.launch {
            try {
                val after = clear(category, allowUpdates)
                snapshot = after
                release = CacheRelease(
                    bytes = (before - after.bytesFor(category, allowUpdates)).coerceAtLeast(0L),
                    skippedUpdate = !allowUpdates && category.includesUpdates(),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 删除可能只完成了一部分，旧快照不能再当成当前占用。
                snapshot = null
                error = R.string.storage_clear_failed
            } finally {
                clearing = false
            }
        }
    }

    val colors = COUITheme.colorScheme
    val usage = snapshot
    val canClearAll = !clearing && (usage?.bytesFor(null, !downloading) ?: 0L) > 0L
    val sections = listOf(
        CacheSection(CacheCategory.IMAGE, R.string.storage_image, R.string.storage_image_title,
            R.string.storage_image_summary, colors.primary, "storage_clear_image"),
        CacheSection(CacheCategory.API, R.string.storage_api, R.string.storage_api_title,
            R.string.storage_api_summary, colors.labelPrimary, "storage_clear_api"),
        CacheSection(CacheCategory.DOWNLOAD, R.string.storage_download, R.string.storage_download_title,
            R.string.storage_download_summary, colors.labelSecondary, "storage_clear_download"),
        CacheSection(CacheCategory.OTHER, R.string.storage_other, R.string.storage_other_title,
            if (downloading) R.string.storage_other_downloading else R.string.storage_other_summary,
            colors.labelTertiary, "storage_clear_other"),
    )
    val feedback = error?.let { stringResource(it) } ?: release?.let {
        val message = when {
            it.skippedUpdate -> R.string.storage_released_except_update
            it.bytes == 0L -> R.string.storage_no_release
            else -> R.string.storage_released
        }
        stringResource(message, CacheStorage.formatBytes(it.bytes))
    }
    SettingsGroup(title = stringResource(R.string.storage_usage), footer = feedback) {
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Text(stringResource(R.string.storage_usage_total), style = COUITheme.textStyles.bodyM,
                        color = colors.labelSecondary, modifier = Modifier.weight(1f))
                    Text(
                        usage?.let { CacheStorage.formatBytes(it.totalBytes) }
                            ?: stringResource(if (error == null) R.string.storage_measuring else R.string.storage_unknown),
                        style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold),
                        color = colors.labelPrimary, modifier = Modifier.testTag("storage_total"),
                    )
                }
                Row(Modifier.fillMaxWidth().height(12.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                    .background(colors.container4).testTag("storage_ratio_bar")) {
                    if (usage != null) {
                        sections.forEach { section ->
                            val bytes = usage.bytesFor(section.category)
                            if (bytes > 0L) Box(Modifier.weight(bytes.toFloat()).fillMaxHeight().background(section.color))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    sections.forEach { section ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(section.color))
                            val label = stringResource(section.label)
                            Text(
                                if (usage == null) label else "$label ${CacheStorage.formatBytes(usage.bytesFor(section.category))}",
                                style = COUITheme.textStyles.bodyXS, color = colors.labelSecondary, maxLines = 1,
                            )
                        }
                    }
                }
                val retry = error != null
                BasicComponent(
                    title = stringResource(when {
                        retry -> R.string.storage_retry
                        clearing -> R.string.storage_clearing
                        usage?.totalBytes == 0L -> R.string.storage_empty
                        downloading && usage != null && !canClearAll -> R.string.storage_update_in_progress
                        downloading -> R.string.storage_clear_available
                        else -> R.string.storage_clear_all
                    }),
                    titleColor = BasicComponentDefaults.titleColor(color = colors.primaryText),
                    modifier = Modifier.testTag(if (retry) "storage_retry" else "storage_clear_all")
                        .semantics { if (!retry && !canClearAll) disabled() },
                    enabled = retry || canClearAll,
                    role = Role.Button,
                    onClick = { if (retry) attempt++ else clearCache(null) },
                )
            }
        }
    }
    SettingsGroup(title = stringResource(R.string.storage_categories)) {
        sections.forEach { section ->
            item {
                CacheItemRow(
                    title = stringResource(section.title),
                    subtitle = stringResource(section.subtitle),
                    bytes = usage?.bytesFor(section.category),
                    enabled = !clearing && (usage?.bytesFor(section.category, !downloading) ?: 0L) > 0L,
                    tag = section.tag,
                    onClear = { clearCache(section.category) },
                )
            }
        }
    }
}

/** 清空本机观看统计（上游 #94）；观看历史和续播进度不受影响。 */
@Composable
internal fun ClearWatchStatsRow(enabled: Boolean, onClear: () -> Unit) {
    var confirming by remember { mutableStateOf(false) }
    ArrowPreference(
        title = "清空观看统计",
        summary = if (enabled) "删除本机观看时长与热力图数据" else "暂无记录",
        enabled = enabled,
        modifier = Modifier.testTag("storage_clear_watch_stats"),
        onClick = { confirming = true },
    )
    if (confirming) {
        val blur = panelBlur(MaterialBlurDefaults::dialog)
        OverlayDialog(
            show = true,
            title = "清空观看统计？",
            backgroundModifier = blur?.backgroundModifier ?: Modifier,
            backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
            materialStroke = blur != null,
            onDismissRequest = { confirming = false },
            customContent = {
                Text(
                    "将永久删除本机所有观看时长和热力图数据。观看历史和续播进度会保留。",
                    modifier = Modifier.padding(horizontal = 24.dp),
                    style = COUITheme.textStyles.bodyM,
                )
            },
        ) {
            DialogButtonBar(
                negative = DialogButtonBarAction(text = "取消", onClick = { confirming = false }),
                positive = null,
                neutral = DialogButtonBarAction(text = "确认清空", onClick = { confirming = false; onClear() }),
            )
        }
    }
}

/** 分项清理行：COUI ButtonPreference，摘要带占用大小，行尾官方小按钮（参数全默认）。 */
@Composable
private fun CacheItemRow(
    title: String,
    subtitle: String,
    bytes: Long?,
    enabled: Boolean,
    tag: String,
    onClear: () -> Unit,
) {
    ButtonPreference(
        title = title,
        summary = if (bytes == null) subtitle else "$subtitle · ${CacheStorage.formatBytes(bytes)}",
        buttonText = stringResource(if (bytes == 0L) R.string.storage_none else R.string.storage_clear),
        onButtonClick = onClear,
        modifier = Modifier.testTag(tag),
        enabled = enabled,
    )
}

/** 更新宿主中的关于区与设置页共用同一套应用信息、引导和项目链接。 */
@Composable
internal fun AboutSoftwareSection(modifier: Modifier = Modifier) {
    Column(modifier = modifier.testTag("about_screen")) {
        AboutIdentity(Modifier.testTag("about_app_info"))
        SettingsGroup {
            item { AboutGuideEntry() }
            item { ProjectHomeEntry() }
        }
        LicenseGroups(showProject = false)
    }
}

@Composable
private fun ChaseReminderRow() {
    val context = LocalContext.current
    var enabled by remember(context) { mutableStateOf(ChaseReminder.enabled(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            enabled = true
            ChaseReminder.setEnabled(context, true)
        }
    }
    SettingSwitch(
        title = "追更提醒",
        subtitle = "",
        checked = enabled,
        tag = "my_chase_reminder",
        onChange = { on ->
            if (on) {
                if (Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    enabled = true
                    ChaseReminder.setEnabled(context, true)
                }
            } else {
                enabled = false
                ChaseReminder.setEnabled(context, false)
            }
        },
    )
}

@Composable
internal fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    SwitchPreference(
        checked = checked,
        onCheckedChange = onChange,
        title = title,
        summary = subtitle.takeIf { it.isNotBlank() },
        modifier = Modifier.testTag(tag),
        enabled = enabled,
    )
}

/** Account avatar over its placeholder; the placeholder stays while loading, without an avatar, or when the image fails. */
@Composable
internal fun AccountAvatarImage(url: String?) {
    if (url.isNullOrBlank()) return
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(AppMotion.ImageCrossfadeMillis).build(),
        contentDescription = "账号头像",
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
    )
}
