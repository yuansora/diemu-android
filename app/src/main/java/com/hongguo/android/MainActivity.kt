@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.hongguo.android

import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.navigation3.ui.NavDisplayTransitionEffects
import com.hongguo.android.ui.rememberMainPagerState
import androidx.compose.foundation.isSystemInDarkTheme
import android.content.res.Configuration
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.derivedStateOf
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.rememberFloatingActionButtonScrollState
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.basic.SnackbarHost
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.SnackbarDuration
import io.github.suqi8.coui.kmp.basic.SnackbarResult
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.animation.togetherWith
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.clickable
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hongguo.account.AccountSection
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountViewModel
import com.hongguo.android.auth.DiemuAuth
import com.hongguo.android.auth.DiemuAuthScreen
import com.hongguo.android.ui.AppMotion
import com.hongguo.android.ui.coui.rememberPageBackdrop
import com.hongguo.android.ui.coui.LocalPageBackdrop
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarScrim
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import com.hongguo.android.ui.coui.rememberMaterialBackdropProvider
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import com.hongguo.tv.TvMode
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    /** 第 4.1 刀：自定义非触摸胶囊提示（替代原生 Toast，独立窗口 + FLAG_NOT_TOUCHABLE）。 */
    private val noticeCapsule by lazy { AppNoticeCapsule(this) }
    private val pendingOpenDownloads = mutableStateOf(false)
    /** 追更提醒通知点击进来：等组合树就绪后直达对应作品详情页。 */
    private val pendingChase = mutableStateOf<Intent?>(null)
    /** 第 3 波：桌面图标快捷方式（继续观看 / 搜索）与桌面小部件点进来。 */
    private val pendingShortcut = mutableStateOf<String?>(null)
    /** 下一包：叠幕账号 OAuth 回调深链 `diemu://auth/callback?...`（等组合树就绪后处理）。 */
    private val pendingDiemuAuthUri = mutableStateOf<String?>(null)
    /** 叠幕开屏动画（LaunchSplash.kt）是否还盖在上面；首页数据是否就绪（开屏据此淡出）。 */
    private val splashActive = mutableStateOf(false)
    private val homeReady = mutableStateOf(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(OfflineDownloadService.EXTRA_OPEN_DOWNLOADS, false)) {
            pendingOpenDownloads.value = true
        }
        if (intent.hasExtra(ChaseReminder.EXTRA_KIND)) pendingChase.value = intent
        intent.action?.let { action -> if (action == ACTION_SHORTCUT_CONTINUE || action == ACTION_SHORTCUT_SEARCH) pendingShortcut.value = action }
        intent.data?.let { uri -> if (uri.scheme == "diemu") pendingDiemuAuthUri.value = uri.toString() }
    }

    override fun onDestroy() {
        noticeCapsule.dismiss()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Hongguo)
        super.onCreate(savedInstanceState)
        PerfLog.install(window) // sync10：卡顿 / 重组日志，默认关闭（见 PerfLog.kt）
        if (BuildConfig.TV_UI && TvMode.redirectFromPhoneIfNeeded(this)) return
        OfflineDownloadManager.get(this)
        DiemuPrefs.init(this)
        SourceCustom.init(this)
        SearchRecents.init(this)
        if (intent?.getBooleanExtra(OfflineDownloadService.EXTRA_OPEN_DOWNLOADS, false) == true) {
            pendingOpenDownloads.value = true
        }
        if (intent?.hasExtra(ChaseReminder.EXTRA_KIND) == true) pendingChase.value = intent
        intent?.action?.let { action -> if (action == ACTION_SHORTCUT_CONTINUE || action == ACTION_SHORTCUT_SEARCH) pendingShortcut.value = action }
        intent?.data?.let { uri -> if (uri.scheme == "diemu") pendingDiemuAuthUri.value = uri.toString() }
        applyThemeWindow(storedThemePalette())
        val startupPreferences = StartupLoginPreferences(this)
        // sync8 E：与启动登录标志同一个偏好文件（已在读），不增加冷启动磁盘读取。
        val onboardingFlow = OnboardingFlow(OnboardingPreferences(getSharedPreferences(StartupLoginPreferences.FILE, MODE_PRIVATE)))
        splashActive.value = LaunchSplash.shouldPlay(savedInstanceState)
        val splashDark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        setContent {
          // 第 3 波：应用锁（生物识别 / 锁屏凭据），锁定时盖住整个界面，验证通过才显示内容。
          AppLockGate(DiemuPrefs.appLock) {
            // 叠幕首启：记录导入在后台跑（和开屏并行）；导入结束前只画开屏，不建 ViewModel、不读片单 / 设置。
            val importReady by LegacyLibraryImport.ready
            Box(Modifier.fillMaxSize()) {
            if (importReady) {
            LaunchedEffect(Unit) { if (LegacyLibraryImport.notice.value != null) applyThemeWindow(storedThemePalette()) }
            val model: HongguoViewModel = viewModel()
            // 第 3 波：图标快捷方式 / 小部件 -> 继续观看（观看 tab）或搜索页。
            LaunchedEffect(pendingShortcut.value) {
                val action = pendingShortcut.value ?: return@LaunchedEffect
                pendingShortcut.value = null
                model.selectTab(if (action == ACTION_SHORTCUT_SEARCH) AppTab.SEARCH else AppTab.CATEGORY)
            }
            LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
                model.clearRecommendationPreloads(includeSelected = true)
            }
            LaunchedEffect(pendingOpenDownloads.value) {
                if (pendingOpenDownloads.value) {
                    pendingOpenDownloads.value = false
                    model.openDownloadManagerFromNotification()
                }
            }
            LaunchedEffect(pendingChase.value) {
                val chase = pendingChase.value ?: return@LaunchedEffect
                pendingChase.value = null
                val kind = chase.getStringExtra(ChaseReminder.EXTRA_KIND).orEmpty()
                val title = chase.getStringExtra(ChaseReminder.EXTRA_TITLE).orEmpty()
                val cover = chase.getStringExtra(ChaseReminder.EXTRA_COVER).orEmpty()
                when (kind) {
                    "vod" -> {
                        val siteId = chase.getStringExtra(ChaseReminder.EXTRA_SITE).orEmpty()
                        val vodId = chase.getStringExtra(ChaseReminder.EXTRA_VOD).orEmpty()
                        if (siteId.isNotBlank() && vodId.isNotBlank()) {
                            com.hongguo.android.plugin.VodRepository.get(this@MainActivity).openVod(
                                com.hongguo.android.plugin.VodItem(siteId, vodId, title, cover))
                            model.openPluginShared(AppTab.VOD_DETAIL, cover)
                        }
                    }
                    "anime" -> {
                        val rule = chase.getStringExtra(ChaseReminder.EXTRA_RULE).orEmpty()
                        val src = chase.getStringExtra(ChaseReminder.EXTRA_SRC).orEmpty()
                        if (rule.isNotBlank() && src.isNotBlank()) {
                            com.hongguo.android.plugin.PluginRepository.get(this@MainActivity).openAnimeSubject(
                                title, null, com.hongguo.android.plugin.AnimeSearchItem(rule, title, src))
                            model.openPluginShared(AppTab.ANIME_DETAIL, cover.ifBlank { null })
                        }
                    }
                    "drama" -> {
                        val key = chase.getStringExtra(ChaseReminder.EXTRA_KEY).orEmpty()
                        val entry = LibraryStore(this@MainActivity).state.value.favorites.firstOrNull { "drama:${it.card.id}" == key }
                        if (entry != null) model.openLibrary(entry)
                    }
                }
            }
            val state by model.state.collectAsStateWithLifecycle()
            val accountModel: AccountViewModel = viewModel()
            val accountState by accountModel.state.collectAsStateWithLifecycle()
            var startupCompleted by remember { mutableStateOf(startupPreferences.completed) }
            val startupRoute = if (BuildConfig.DIEMU_BRAND && !startupCompleted) {
                val auth = remember { DiemuAuth.get(applicationContext) }
                val authState by auth.state.collectAsStateWithLifecycle()
                diemuStartupRoute(startupCompleted, authState.configured, authState.session != null)
            } else {
                startupLoginRoute(startupCompleted, accountState.sessionStatus, accountState.profile != null)
            }
            // 回调在首启页内完成时直接进首页；从设置发起时才回到账号页。
            val authUri = pendingDiemuAuthUri.value
            LaunchedEffect(authUri) {
                if (authUri == null) return@LaunchedEffect
                val fromWelcome = startupRoute == StartupLoginRoute.LOGIN
                DiemuAuth.get(applicationContext).handleCallback(authUri)
                if (pendingDiemuAuthUri.value == authUri) {
                    pendingDiemuAuthUri.value = null
                    if (!fromWelcome && state.tab != AppTab.DIEMU_AUTH) model.selectTab(AppTab.DIEMU_AUTH)
                }
            }
            val completeStartup = {
                startupPreferences.complete()
                startupCompleted = true
            }
            LaunchedEffect(startupRoute, startupCompleted) {
                if (startupRoute == StartupLoginRoute.HOME && !startupCompleted) completeStartup()
            }
            val showMain = startupRoute == StartupLoginRoute.HOME
            if (splashActive.value) LaunchedEffect(showMain, state.tab, state.home.loaded, state.home.items.isNotEmpty()) {
                if (!showMain || state.tab != AppTab.HOME || state.home.loaded || state.home.items.isNotEmpty()) homeReady.value = true
            }
            val updateModel: UpdateViewModel = viewModel()
            val updateState by updateModel.state.collectAsStateWithLifecycle()
            // Software update is a full page; defer it rather than recreating a running player.
            val showUpdate = showMain && !state.playerOpen && updateState.visible
            val updateTransition = updateTransition(showUpdate, label = "software_update")
            val updateCoversPage = showUpdate || updateTransition.currentState || updateTransition.isRunning
            // The merged update page paints the window dark only while it presents a release
            // (State 2's full-bleed aurora, a running download, or a downloaded package). Its
            // plain State 1 — and the 关于软件 content merged into it — keeps the app's window theme.
            val updateDarkWindow = updateCoversPage && (updateState.update != null || updateState.downloading ||
                updateState.downloadedFile != null ||
                updateState.publishedRelease?.isNewerThan(BuildConfig.VERSION_CODE.toLong()) == true)
            val snackbar = remember { SnackbarHostState() }
            // 播放器内（剧集页）自己的 Snackbar 宿主状态（剧集页内部使用）。
            val playerSnackbar = remember { SnackbarHostState() }
            val appNoticeScope = rememberCoroutineScope()
            val noticeGuard = remember { NoticeGuard() }
            // 第 4.1 刀（用户明确「不要用原生的」）：轻提示走自定义非触摸毛玻璃胶囊 PopupWindow——
            // FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE，单实例顶掉旧提示，物理上不可能吞点击 / 滑动。
            val appNotice: (String) -> Unit = remember { { msg ->
                if (noticeGuard.accept(msg)) noticeCapsule.show(this@MainActivity, msg)
            } }
            // d13：可撤销的提示（继续观看删除后「撤销」）：独立非聚焦小胶囊 Popup，只占自身大小、不吞底部点击。
            var undoNotice by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
            var undoToken by remember { mutableIntStateOf(0) }
            val appUndoNotice: (String, () -> Unit) -> Unit = remember { { msg, undo ->
                undoNotice = msg to undo
                undoToken++
            } }
            LaunchedEffect(undoToken) {
                if (undoNotice != null) { delay(3_200); undoNotice = null }
            }
            // The style picks each page's layout; the mode picks light or dark colors for it.
            val layout = state.themeStyle
            val dark = resolveDark(state.themeMode, layout, isSystemInDarkTheme())
            // sync17-d7：内容模式（短剧 = 原样）。动漫 / 电视模式下首页、发现、搜索换成插件源页面，底栏不变。
            val pluginRepo = remember { com.hongguo.android.plugin.PluginRepository.get(this@MainActivity) }
            val contentMode by pluginRepo.contentMode.collectAsStateWithLifecycle()
            val currentHomeSource = rememberHomeSourceState().current
            val dramaContent = contentMode.showsDrama
            // d11：去掉 d10 的「默认启动页」冷启动跳转（像重新打开一页的原因）。首页直接按主页源渲染（PluginRepository 构造时同步读出）。
            // 沉浸暗场's video feed stays dark in every mode, with its status bar and bottom bar.
            // Upstream direct play: tapping a card can open the player without a detail page underneath it.
            val showDetailPage = state.selectedCard != null &&
                (state.playerReturnsToDetail || state.detailReturnsToPlayer || state.detailError != null)
            val feedDark = showMain && layout == AppThemeStyle.IMMERSIVE && state.tab == AppTab.HOME && !showDetailPage && dramaContent
            // A detail page's blurred header and the account page's cinema hero run behind the transparent status bar.
            var detailPictureUnderBar by remember(state.selectedCard?.id) { mutableStateOf(true) }
            var detailPictureLight by remember(state.selectedCard?.id) { mutableStateOf(false) }
            var accountHeroUnderBar by remember(startupRoute, state.tab, state.accountPageVisit) { mutableStateOf(true) }
            val statusBarOverPicture = updateDarkWindow || (!isWideLayout() && when (startupRoute) {
                StartupLoginRoute.LOADING -> false
                StartupLoginRoute.LOGIN -> !BuildConfig.DIEMU_BRAND && accountHeroUnderBar
                StartupLoginRoute.HOME -> if (showDetailPage) detailPictureUnderBar
                    else (state.tab == AppTab.ACCOUNT && accountHeroUnderBar) || state.tab == AppTab.NEW_DRAMA_CALENDAR
            })
            // The player owns the system bars while open; the theme re-applies them when it closes.
            // 第二十七轮：主题色在最外层提供一次，嵌套的 HongguoTheme（播放器、沉浸暗场、宽屏）都继承。
            val themeAccentFamily = rememberThemeAccentFamily(state.themeAccent)
            CompositionLocalProvider(LocalThemeAccent provides themeAccentFamily, LocalPosterTintEnabled provides state.detailPosterTint) {
            // d21「隐藏状态栏」：主题 / 播放器每次改系统栏后再收一次（播放器关闭时会整体 show 回来）。
            HideStatusBarEffect(state.tab, state.playerOpen, showDetailPage)
            val statusBarPictureLight = !updateDarkWindow && !isWideLayout() && startupRoute == StartupLoginRoute.HOME &&
                showDetailPage && detailPictureUnderBar && detailPictureLight
            HongguoTheme(layout, dark = dark, windowDark = dark || feedDark || updateDarkWindow, statusBarOverPicture = statusBarOverPicture,
                applyToWindow = !state.playerOpen, statusBarPictureLight = statusBarPictureLight) {
                // d10 取色全局化：首页当前频道首图取色带到观看、设置和影视 / 动漫 / 电视页（底栏 / 顶栏凝光随之变）。
                // 「软件设置 → 外观 → 界面跟随海报取色」关掉时回到主题色。详情页仍套自己的 PosterTintedTheme（按自身海报）。
                // continuous：种子换了颜色连续补间，不跳色。播放器开着时不参与（播放器自有深色）。
                PosterTintedTheme(AppTintSeed.url.orEmpty(), enabled = DiemuPrefs.appTint && !feedDark, continuous = true, drive = true) {
                CompositionLocalProvider(
                    LocalDetailPictureUnderBar provides { detailPictureUnderBar = it },
                    LocalDetailPictureLight provides { detailPictureLight = it },
                    LocalAccountHeroUnderBar provides { accountHeroUnderBar = it },
                    LocalAppNotice provides appNotice,
                    LocalAppUndoNotice provides appUndoNotice,
                    // d11：首页入口卡去掉（LocalPluginHomeEntries 恒为 null）；搜索只有一个入口，短剧结果后按源分组接影视 / 动漫结果。
                    com.hongguo.android.plugin.LocalPluginSearchSection provides { query ->
                        com.hongguo.android.plugin.PluginSearchSection(query, model)
                    },
                ) {
                val pageStates = rememberSaveableStateHolder()
                UpdateInstallLifecycle(updateState, updateModel, this@MainActivity, deferred = !showMain)
                val signedIn = accountState.sessionStatus == AccountSessionStatus.LOGGED_IN
                var immersiveCommentsOpen by remember { mutableStateOf(false) }
                var commentLoginVisible by rememberSaveable { mutableStateOf(false) }
                val openCommentLogin: () -> Unit = { commentLoginVisible = true }
                val feedCommentsOpen = feedDark && immersiveCommentsOpen && !state.playerOpen
                LaunchedEffect(signedIn, commentLoginVisible) {
                    if (signedIn && commentLoginVisible) commentLoginVisible = false
                }
                // Account favorite/sync feedback on pages without an inline AccountNotice (upstream).
                val accountMessageInline = state.selectedCard == null && !state.playerOpen &&
                    state.tab in setOf(AppTab.ACCOUNT, AppTab.ACCOUNT_SETTINGS)
                LaunchedEffect(accountState.message, accountMessageInline, state.playerOpen, showMain) {
                    val msg = accountState.message ?: return@LaunchedEffect
                    if (showMain && !state.playerOpen && !accountMessageInline) {
                        accountModel.consumeMessage()
                        appNotice(msg)
                    }
                }
                // One back mapping for the whole app. The page stack's NavDisplay calls it for every pushed page
                // (sub-pages, details — with COUI's predictive-back preview); this handler covers the rest:
                // the player and the main shell's top-level tabs (round 24).
                fun handleAppBack() {
                when {
                    state.playerOpen -> model.closePlayer()
                    state.selectedCard != null -> model.closeDetail()
                    state.tab == AppTab.SEARCH -> model.closeSearch()
                    state.tab == AppTab.RANK -> model.closeRank()
                    state.tab == AppTab.NEW_DRAMA_CALENDAR -> model.closeNewDramaCalendar()
                    state.tab == AppTab.ACCOUNT -> { accountModel.cancelLogin(); model.closeAccount() }
                    state.tab == AppTab.SETTINGS -> model.closeSettings()
                    state.tab == AppTab.THEME_STYLE -> model.closeThemeStyle()
                    state.tab == AppTab.PLAYBACK_SETTINGS -> model.closePlaybackSettings()
                    state.tab == AppTab.ACCOUNT_SETTINGS -> model.closeAccountSettings()
                    state.tab == AppTab.STORAGE_SETTINGS -> model.closeStorageSettings()
                    state.tab == AppTab.DOWNLOAD_SETTINGS -> model.closeDownloadSettings()
                    state.tab == AppTab.DOWNLOADS -> model.closeDownloadManager()
                    state.tab == AppTab.WATCH_STATS -> model.closeWatchStats()
                    state.tab == AppTab.BACKUP_SYNC -> model.closeBackupSync()
                    state.tab == AppTab.ANNUAL_REPORT -> model.closeAnnualReport()
                    state.tab == AppTab.PRIVACY_POLICY -> model.closePrivacyPolicy()
                    state.tab == AppTab.OPEN_SOURCE_LICENSES -> model.closeOpenSourceLicenses()
                    state.tab == AppTab.DIEMU_AUTH -> model.closeDiemuAuth()
                    state.tab in setOf(AppTab.PLAY_HISTORY, AppTab.LOCAL_FAVORITES) -> model.closeMyLibrary()
                    state.tab.isPluginPage() -> model.closePluginPage(state.tab)
                    else -> model.selectTab(AppTab.HOME)
                }
                }
                val pageStackDeep = showDetailPage || model.subPageChain(state.tab).isNotEmpty()
                // sync17-d3：首页（根页面、没有可返回的页）返回不直接退出：第一次提示「再滑一次退出」，2 秒内再返回才退到后台
                // （moveTaskToBack 保留状态，不 finish）。先注册、优先级最低：有可返回页时其余处理器照旧接管。
                var lastRootBack by remember { mutableLongStateOf(0L) }
                BackHandler(enabled = showMain && !updateCoversPage && !state.playerOpen && !pageStackDeep &&
                    state.selectedCard == null && state.tab == AppTab.HOME) {
                    val now = android.os.SystemClock.uptimeMillis()
                    if (now - lastRootBack <= 2000L) {
                        lastRootBack = 0L
                        moveTaskToBack(true)
                    } else {
                        lastRootBack = now
                        appNotice("再滑一次退出")
                    }
                }
                BackHandler(enabled = showMain && !updateCoversPage && (state.playerOpen ||
                    (!pageStackDeep && (state.selectedCard != null || state.tab != AppTab.HOME)))) {
                    handleAppBack()
                }
                // This host outlives page/player transitions, and draws global dialogs above app navigation.
                AppOverlayHost {
                // 首次启动的声明/引导弹窗需要背后的画面来做 COUI 17 模糊：只在弹窗期间录制根内容，
                // 平时不挂录制层，零额外开销。
                val onboardingBackdrop = rememberPageBackdrop()
                val recordRoot = showMain && onboardingFlow.active && onboardingBackdrop != null
                Box(Modifier.fillMaxSize().then(if (recordRoot) Modifier.layerBackdrop(onboardingBackdrop!!) else Modifier)) {
                AnimatedContent(
                    targetState = startupRoute,
                    label = "startup_route",
                    transitionSpec = {
                        // The three startup states used to swap by conditional composition —
                        // a hard cut for the app's very first impression. They swap on the
                        // shared route tier (AppMotion), opaque-first since round 15: the
                        // incoming state stays fully opaque and only settles in with the
                        // slight scale; the outgoing one fades underneath it, visible
                        // only in the ~1% rim the scale leaves uncovered — never two
                        // translucent pages at once (the old fadeIn+fadeOut doubled).
                        scaleIn(AppMotion.routeSpec(), initialScale = AppMotion.RouteScaleFrom)
                            .togetherWith(fadeOut(AppMotion.routeSpec()))
                    },
                ) { route ->
                    when (route) {
                        StartupLoginRoute.LOGIN -> {
                            BackHandler(enabled = !showMain) { completeStartup() }
                            DiemuAuthScreen(startup = true, onBack = completeStartup)
                        }
                        StartupLoginRoute.LOADING -> Box(
                            Modifier.fillMaxSize().background(COUITheme.colorScheme.backgroundWithCard),
                            contentAlignment = Alignment.Center,
                        ) { CircularProgressIndicator(size = 24.dp) }
                        StartupLoginRoute.HOME -> {
                            Box(Modifier.fillMaxSize().clipToBounds()) {
                            // sync10：首开详情无一镜到底的修法——空闲时把详情页在屏幕外预组合一次（见 DetailWarmup.kt）。
                            DetailWarmup(state, model, accountModel)
                            Box(if (updateCoversPage) Modifier.fillMaxSize().clearAndSetSemantics { hideFromAccessibility() }
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                                    }
                                }
                                else Modifier.fillMaxSize()) {
                            // Upstream keeps the navigation tree mounted while the player overlays it, so returning to
                            // 沉浸暗场's feed resumes on the same card, and the feed's video surface can hand over to the
                            // player (ImmersiveVideoHost). The overlay keeps the fork's COUI motion: the player rises
                            // fully opaque on the shared full-screen spring and sinks away the same way.
                            val playerShown = state.playerOpen && state.detail != null
                            val directPlayLoading = state.selectedCard != null && !playerShown && !showDetailPage && state.loadingDetail
                            val immersivePlayback = model.immersivePlayback
                            val sharedPlayerShown = playerShown && state.detail?.id?.let(immersivePlayback::isSurfaceRoute) == true
                            val sharedFeedPicture = feedDark && immersivePlayback.surfacePlayer != null
                            val playerVisibility = remember { MutableTransitionState(false) }
                            playerVisibility.targetState = playerShown
                            // Once an opaque player fully covers the app, the tree underneath stays composed but stops
                            // drawing — no overdraw (and no backdrop recording) behind the video.
                            // sync9（方案 a）：有续播点的片库条目 → 播放页走黑容器带海报的一镜到底（PlayerLaunch.kt）。
                            val playerLaunch = rememberPlayerLaunchState()
                            val playerLaunchScope = rememberCoroutineScope()
                            val launchCardId = PlayerLaunchOrigin.cardId
                            val launchOpen = launchCardId != null && launchCardId == state.selectedCard?.id &&
                                (playerShown || (state.loadingDetail && !showDetailPage))
                            val launchManaged = launchCardId != null
                            val launchRevealed by remember { derivedStateOf { playerLaunch.reveal.value >= 1f } }
                            // 容器变换期间（播放器还透明）底下的页面必须照常绘制；播放器完全不透明后才停画（同 sync8 的省电逻辑）。
                            val playerCovers = playerVisibility.currentState && playerVisibility.isIdle &&
                                PlayerLaunchMotion.playerCovers(launchManaged, if (launchRevealed) 1f else 0f)
                            ImmersiveVideoHost(immersivePlayback) {
                            // sync8（D 项）：卡片 → 详情页的一镜到底共用一个 SharedTransitionLayout（见 SharedContainer.kt）。
                            SharedTransitionScope { sharedModifier ->
                            CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                            Box(Modifier.fillMaxSize().then(sharedModifier)) {
                            val playerActive = !playerShown
                            Box(Modifier.fillMaxSize().then(
                                if (sharedPlayerShown || playerCovers) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier)) {
                                val showNav = !showDetailPage && !feedCommentsOpen && state.tab.showsAppNavigation()
                                val wide = isWideLayout()
                                val floatingNav = showNav && !wide
                                val density = LocalDensity.current
                                val bottomSafe = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
                                var capsuleHeight by remember(density) { mutableStateOf(0.dp) }
                                val navClearance = capsuleHeight.takeIf { it > 0.dp } ?: (72.dp + bottomSafe)
                                // COUI 第二十四轮：页面栈照搬 COUI 官方示例 app（example/shared/.../app/AppNavHost.kt:100–117）：
                                // coui-navigation3-ui 的 NavDisplay，栈底是主壳（底栏 + 顶层 tab Pager，同 Route.Main → MainShell），
                                // 上面依次是子页、详情页。转场一律用库默认（推入/返回 350ms COUI 曲线、被盖页移 30%、
                                // 0.5 压暗、移动页屏幕圆角、转场中挡触摸、预测性返回跟手），红果不再自己拼。
                                // 栈由 ViewModel 状态推出：子页链取自各页的来源（HongguoViewModel.subPageChain）。
                                val navStack = remember(state.tab, showDetailPage, state.selectedCard?.id) {
                                    buildList {
                                        add(MainShellKey)
                                        model.subPageChain(state.tab).forEach { add("tab_${it.name}") }
                                        if (showDetailPage) add("detail_${state.selectedCard!!.id}")
                                    }
                                }
                                val mainOnTop = navStack.size == 1
                                val rootPage = mainPageOf(model.rootTab(state.tab))
                                // 顶层 tab：示例 app MainShell 的 HorizontalPager + MainPagerState（app/MainShell.kt:85–160）。
                                val mainPagerState = rememberMainPagerState(initialPage = rootPage, pageCount = MainTabs.size)
                                LaunchedEffect(rootPage, mainOnTop) {
                                    if (mainOnTop) mainPagerState.animateToPage(rootPage) else mainPagerState.snapToPage(rootPage)
                                }
                                // 示例 app：LaunchedEffect(currentPage) { syncPage() }（app/MainShell.kt:73–75）。
                                LaunchedEffect(mainPagerState.pagerState.currentPage) { mainPagerState.syncPage() }
                                val selectNavTab: (AppTab) -> Unit = { tab -> model.selectTab(tab) }
                                val currentSelectNavTab by rememberUpdatedState(selectNavTab)
                                val currentRootPage by rememberUpdatedState(rootPage)
                                val currentMainOnTop by rememberUpdatedState(mainOnTop)
                                // 手指横滑翻到另一个 tab 并停稳后，把它同步回 ViewModel（示例 app 的 tab 只活在 Pager 里，
                                // 红果的 tab 还驱动数据加载与返回逻辑，所以停稳时补一次 selectTab）。
                                LaunchedEffect(mainPagerState) {
                                    snapshotFlow { mainPagerState.pagerState.settledPage to mainPagerState.isNavigating }
                                        .collect { (page, navigating) ->
                                            if (!navigating && currentMainOnTop && page != currentRootPage) currentSelectNavTab(MainTabs[page])
                                        }
                                }
                                val selectMainTab: (AppTab) -> Unit = { tab ->
                                    mainPagerState.animateToPage(mainPageOf(tab))
                                    selectNavTab(tab)
                                }
                                // sync17：主列表往下滚收起底栏胶囊、往回滚再出来，用 COUI 自己的滚动显隐状态
                                // （coui-ui basic/FloatingActionButton.kt FloatingActionButtonScrollState = COUIFloatingButton.ScrollViewBehavior：
                                // 单步超过 10px 判方向；示例 FloatingActionButtonDemo 144/220 的接法）。autoShowDelayMillis = 0：
                                // 不自动弹回，等内容往回滚（setAutoSlideInDisable）。只在方向翻转时改一次 visible，不逐帧读滚动值。
                                // 显隐本身是胶囊的 COUI 17 显示 / 隐藏弹簧（FloatingAccessoryNavigationBar `visible`），搜索圆钮不动。
                                val navScroll = rememberFloatingActionButtonScrollState(autoShowDelayMillis = 0L)
                                // 换 tab（点底栏或横滑停稳）、沉浸首页的竖向视频流：胶囊一律显示。
                                LaunchedEffect(mainPagerState.selectedPage, feedDark) { navScroll.show() }
                                // d10：列表在顶部时胶囊一定显示（d9 录屏首屏只有搜索圆钮、胶囊 12 秒后才出来）。
                                LaunchedEffect(NavReveal.tick) { navScroll.show() }
                                val sheetOpen = HomeSheetState.open
                                val capsuleShown = !sheetOpen && navCapsuleVisible(
                                    feedCommentsOpen, feedDark, navScroll.visible || !DiemuPrefs.navHideOnScroll,
                                )
                                // The floating bar's backdrop is ONE shell-level recording (round 18, 6df3b98) — now exactly
                                // where the COUI example records it: around the main shell's pager (MainShell.kt:88/104),
                                // with the bar a sibling outside the recording (no self-sampling).
                                val navBackdrop = rememberPageBackdrop()
                                val keyboard = LocalSoftwareKeyboardController.current
                                val navBack: () -> Unit = { keyboard?.hide(); handleAppBack() }
                                Box(Modifier.fillMaxSize()) {
                                Scaffold(
                                    // The shared feed video sits underneath the whole shell; let it show through.
                                    containerColor = if (sharedFeedPicture) Color.Transparent else COUITheme.colorScheme.backgroundWithCard,
                                ) { insets ->
                                    val direction = LocalLayoutDirection.current
                                    // d10：插件横屏播放器铺满整屏（含刘海一侧），不再留出约 72px 浅灰条（逐帧复核 00:58–01:13）。
                                    val pluginPlayerTab = state.tab == AppTab.ANIME_PLAYER || state.tab == AppTab.VOD_PLAYER
                                    val pagePadding = if (pluginPlayerTab) PaddingValues(0.dp) else PaddingValues(
                                        start = insets.calculateStartPadding(direction),
                                        end = insets.calculateEndPadding(direction),
                                    )

                                    Box(Modifier.fillMaxSize().padding(pagePadding).consumeWindowInsets(pagePadding).semantics { testTagsAsResourceId = true }) {
                                    // One page of the app, by key: "tab_<AppTab>" or "detail_<id>".
                                    val pageBody: @Composable (String) -> Unit = { key ->
                                    val keyTab = if (key.startsWith("detail_")) null else AppTab.valueOf(key.removePrefix("tab_"))
                                    val pageHasFloatingNav = !wide && keyTab?.isTopLevelTab() == true
                                    // COUI scaffolds own their insets. Full-bleed pages reserve only the bottom controls area here.
                                    val fullBleed = keyTab == null || keyTab == AppTab.ACCOUNT ||
                                        (layout == AppThemeStyle.IMMERSIVE && keyTab == AppTab.HOME && dramaContent)
                                    Box(Modifier.fillMaxSize()
                                        .then(if (keyTab == null) Modifier.sharedContainerTarget(dramaSharedKey(key.removePrefix("detail_")))
                                            // d13：动漫 / 影视详情页同样是一镜到底的落点（按页的共享键）。
                                            else if (keyTab in PluginSharedTabs) Modifier.sharedContainerTarget(pluginSharedKey(keyTab!!)) else Modifier)
                                        .then(if (fullBleed && !pageHasFloatingNav) {
                                        Modifier.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Bottom))
                                    } else Modifier)) {
                                    val immersiveHomeKey = layout == AppThemeStyle.IMMERSIVE && keyTab == AppTab.HOME && dramaContent
                                    Column(Modifier.fillMaxSize().background(
                                        if (immersiveHomeKey && sharedFeedPicture) Color.Transparent else COUITheme.colorScheme.backgroundWithCard)) {
                                        // NavDisplay keeps an outgoing detail composed until its pop finishes.
                                        val detailState = if (keyTab == null) {
                                            val snapshot = remember(key) { DetailSnapshot() }
                                            val current = state.takeIf { key == navStack.last() && showDetailPage }
                                            if (current != null) SideEffect { snapshot.state = current }
                                            current ?: snapshot.state
                                        } else null
                                        if (detailState != null) when (layout) {
                                            AppThemeStyle.IMMERSIVE -> ImmersiveDetail(detailState, model, accountModel)
                                            AppThemeStyle.CARDS -> CardsDetail(detailState, model, accountModel)
                                            AppThemeStyle.WARM -> DetailScreen(detailState, model, accountModel)
                                        }
                                        else if (keyTab != null) {
                                        val tabState = if (state.tab == keyTab) state else state.copy(tab = keyTab)
                                        when (keyTab) {
                                            // d11：只有一个首页，显示当前主页源；换源在同一位置交叉淡变（HomeSourceHost），不推新页。
                                            AppTab.HOME -> HomeSourceHost(model) { source ->
                                                when (source.kind) {
                                                    com.hongguo.android.plugin.HomeSourceKind.VOD ->
                                                        com.hongguo.android.plugin.VodBrowseScreen(model, com.hongguo.android.plugin.PluginPageKind.Home)
                                                    com.hongguo.android.plugin.HomeSourceKind.ANIME ->
                                                        com.hongguo.android.plugin.AnimeCinemaHome(model, com.hongguo.android.plugin.PluginPageKind.Home)
                                                    com.hongguo.android.plugin.HomeSourceKind.RECOMMEND ->
                                                        com.hongguo.android.plugin.RecommendHome(model, source.id)
                                                    com.hongguo.android.plugin.HomeSourceKind.DRAMA -> when (layout) {
                                                        AppThemeStyle.IMMERSIVE -> HongguoTheme(layout, dark = true, applyToWindow = false) {
                                                            ImmersiveHome(state, model, accountModel,
                                                                onCommentsVisibilityChanged = { immersiveCommentsOpen = it },
                                                                onCommentsLogin = openCommentLogin)
                                                        }
                                                        AppThemeStyle.CARDS -> CardsHome(state, model)
                                                        AppThemeStyle.WARM -> HomeScreen(state, model)
                                                    }
                                                }
                                            }
                                            // d19：叠幕的这个 tab 换成「观看」页，原「发现」页不再有入口。
                                            AppTab.CATEGORY -> if (BuildConfig.DIEMU_BRAND) {
                                                WatchTabScreen(state, model)
                                            } else if (currentHomeSource.kind == com.hongguo.android.plugin.HomeSourceKind.RECOMMEND) {
                                                com.hongguo.android.plugin.RecommendDiscover(model, currentHomeSource.id)
                                            } else if (contentMode == com.hongguo.android.plugin.ContentMode.VOD) {
                                                com.hongguo.android.plugin.VodDiscoverScreen(model)
                                            } else if (contentMode == com.hongguo.android.plugin.ContentMode.ANIME) {
                                                com.hongguo.android.plugin.AnimeDiscoverScreen(model)
                                            } else when (layout) {
                                                AppThemeStyle.IMMERSIVE -> ImmersiveTheater(state, model)
                                                AppThemeStyle.CARDS -> CardsDiscover(state, model)
                                                AppThemeStyle.WARM -> CategoryScreen(state, model)
                                            }
                                            AppTab.RANK -> RankScreen(state, model)
                                            AppTab.NEW_DRAMA_CALENDAR -> NewDramaCalendarScreen(model, accountModel)
                                            // 换关键词时重建输入和结果，普通返回保留当前源的输入与滚动位置。
                                            AppTab.SEARCH -> androidx.compose.runtime.key(state.searchVisit) {
                                                SearchScreen(state, model,
                                                    trending = if (layout == AppThemeStyle.CARDS) state.home.items.ifEmpty { state.category.items }.take(10) else emptyList())
                                            }
                                            // 第二十八轮：账号入口统一到「我的」顶栏右上角头像（未登录直接进叠幕登录页，已登录弹气泡菜单）。
                                            // 短剧账号（红果 flavor 文案「红果账号」）退居 设置 → 源管理，不再在「我的」首页抢位置。
                                            AppTab.MINE -> MyScreen(state, model, updateModel, onDiemuAuth = model::openDiemuAuth)
                                            AppTab.ACCOUNT -> AccountScreen(accountModel, onBack = model::closeAccount, accountPageVisit = state.accountPageVisit,
                                                handleSystemBack = false,
                                                onOpenHistory = model::openPlayHistory,
                                                onOpenLibrary = model::openLibrary,
                                                onRemoveFavorite = model::removeFavorite,
                                                onAccountSettings = { model.selectTab(AppTab.ACCOUNT_SETTINGS) },
                                                latestHistory = state.history.firstOrNull(),
                                                historyCount = state.history.size)
                                            AppTab.SETTINGS -> SystemSettingsScreen(tabState,
                                                accountState = accountState,
                                                onAppearance = { model.selectTab(AppTab.THEME_STYLE) },
                                                onPlayback = { model.selectTab(AppTab.PLAYBACK_SETTINGS) },
                                                onAccount = { model.selectTab(AppTab.ACCOUNT_SETTINGS) },
                                                onStorage = { model.selectTab(AppTab.STORAGE_SETTINGS) },
                                                onDownloads = model::openDownloadSettings,
                                                onSources = { model.selectTab(AppTab.SOURCE_MANAGER) },
                                                onUpdate = { updateModel.showUpdateDialog() },
                                                onBack = model::closeSettings)
                                            AppTab.THEME_STYLE -> ThemeStyleScreen(tabState, model, model::closeThemeStyle)
                                            AppTab.PLAYBACK_SETTINGS -> PlaybackSettingsScreen(tabState, model, model::closePlaybackSettings)
                                            AppTab.ACCOUNT_SETTINGS -> AccountSettingsScreen(accountModel,
                                                historyCount = state.history.size,
                                                favoriteCount = state.chaseFavorites.size,
                                                onOpenHistory = model::openPlayHistory,
                                                onOpenAccount = { model.selectTab(AppTab.ACCOUNT) },
                                                onBack = model::closeAccountSettings)
                                            AppTab.STORAGE_SETTINGS -> StorageSettingsScreen(updateState, updateModel, model, model::closeStorageSettings)
                                            // 下载两页已是 COUI 页面（自带 Scaffold 与状态栏内边距），不再由外壳垫状态栏。
                                            AppTab.DOWNLOADS -> DownloadManagerScreen(
                                                manager = model.downloadManager,
                                                activeDownloadId = state.activeDownloadId,
                                                onPlay = model::playDownload,
                                                onOpenSettings = model::openDownloadSettings,
                                                onBack = model::closeDownloadManager,
                                            )
                                            AppTab.DOWNLOAD_SETTINGS -> DownloadSettingsScreen(model.downloadManager, model::closeDownloadSettings)
                                            // COUI 第二十一轮：观看统计已改用 CouiPageScaffold，自管状态栏 inset，顶栏模糊延伸到状态栏后。
                                            AppTab.WATCH_STATS -> WatchStatsScreen(model.watchStats, model::closeWatchStats)
                                            AppTab.ANNUAL_REPORT -> AnnualReportScreen(state, model, model::closeAnnualReport)
                                            AppTab.PRIVACY_POLICY -> PrivacyPolicyScreen(model::closePrivacyPolicy)
                                            AppTab.OPEN_SOURCE_LICENSES -> OpenSourceLicensesScreen(model::closeOpenSourceLicenses)
                                            AppTab.DIEMU_AUTH -> DiemuAuthScreen { model.closeDiemuAuth() }
                                            AppTab.BACKUP_SYNC -> BackupSyncScreen(onBack = model::closeBackupSync)
                                            AppTab.PLAY_HISTORY -> PlayHistoryScreen(tabState, model)
                                            AppTab.LOCAL_FAVORITES -> LocalFavoritesScreen(tabState, model)
                                            // sync17-d7：插件源页面。
                                            AppTab.SOURCE_MANAGER -> com.hongguo.android.plugin.SourceManagerScreen(
                                                onBack = { model.closePluginPage(AppTab.SOURCE_MANAGER) },
                                                hongguoAccountName = if (accountState.sessionStatus == AccountSessionStatus.WEBSITE_ONLY)
                                                    accountState.websiteProfile?.nickname ?: "官网登录已保存" else accountState.profile?.nickname,
                                                hongguoAccountAvatar = if (accountState.sessionStatus == AccountSessionStatus.WEBSITE_ONLY)
                                                    accountState.websiteProfile?.avatarUrl else accountState.profile?.avatarUrl,
                                                hongguoAccountStatus = when (accountState.sessionStatus) {
                                                    AccountSessionStatus.WEBSITE_ONLY -> "官网已登录，手机云账号未接通"
                                                    AccountSessionStatus.LOGGED_IN -> if (accountState.syncEnabled) "观看进度同步已开启" else "观看进度同步已关闭"
                                                    AccountSessionStatus.NEEDS_VERIFICATION -> "已保存账号，等待重新验证"
                                                    else -> "登录后查看收藏、历史与预约"
                                                },
                                                hongguoAccountSignedIn = signedIn,
                                                onOpenHongguoAccount = { model.openAccountSection(AccountSection.FAVORITES) },
                                                onOpenHongguoReservations = { model.openAccountSection(AccountSection.RESERVATIONS) },
                                            )
                                            AppTab.ANIME_HUB -> com.hongguo.android.plugin.AnimeCinemaHome(model, com.hongguo.android.plugin.PluginPageKind.Hub)
                                            AppTab.ANIME_DETAIL -> com.hongguo.android.plugin.AnimeDetailScreen(model)
                                            AppTab.ANIME_PLAYER -> com.hongguo.android.plugin.AnimePlayerScreen(model)
                                            AppTab.VOD_HUB -> com.hongguo.android.plugin.VodBrowseScreen(model, com.hongguo.android.plugin.PluginPageKind.Hub)
                                            AppTab.VOD_CATEGORY -> com.hongguo.android.plugin.VodCategoryScreen(model)
                                            AppTab.VOD_DETAIL -> com.hongguo.android.plugin.VodDetailScreen(model)
                                            AppTab.REC_DETAIL -> com.hongguo.android.plugin.RecommendDetailScreen(model)
                                            AppTab.REC_LIST -> com.hongguo.android.plugin.RecommendListScreen(model)
                                            AppTab.PAGE_EDITOR -> PageEditorScreen(model)
                                            AppTab.VOD_PLAYER -> com.hongguo.android.plugin.VodPlayerScreen(model)
                                            AppTab.ANIME_SEARCH -> com.hongguo.android.plugin.AnimeBrowseScreen(model, com.hongguo.android.plugin.PluginPageKind.Results)
                                            // 独立「片单」顶层壳页已清理：手机端不再有 FAVORITES / HISTORY 路由（TV 端仍走 TvLibrary）。
                                            else -> Unit
                                        }
                                        }
                                    }
                                    }
                                    }
                                    val mainShell: @Composable (Boolean) -> Unit = { entryActive ->
                                        Row(Modifier.fillMaxSize()) {
                                            // Wide screens: the example's WideShell — NavigationRail beside the same pager (MainShell.kt:122–140).
                                            if (wide) HongguoTheme(layout, dark = dark || feedDark, applyToWindow = false) {
                                                AppNavigationRail(MainTabs[mainPagerState.selectedPage], selectMainTab, layout)
                                            }
                                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                                Box(Modifier.fillMaxSize().nestedScroll(navScroll.nestedScrollConnection).then(if (navBackdrop != null && !wide) Modifier.layerBackdrop(navBackdrop) else Modifier)) {
                                                    HorizontalPager(
                                                        state = mainPagerState.pagerState,
                                                        modifier = Modifier.fillMaxSize(),
                                                        verticalAlignment = Alignment.Top,
                                                        // Example MainPager (MainShell.kt:149–154): keep the neighbours composed for a smooth swipe.
                                                        beyondViewportPageCount = 1,
                                                    ) { page ->
                                                        val key = "tab_${MainTabs[page].name}"
                                                        CompositionLocalProvider(
                                                            LocalPageActive provides (entryActive && page == rootPage && playerActive && !updateCoversPage),
                                                            LocalNavClearance provides if (!wide && !feedCommentsOpen) navClearance else 0.dp,
                                                        ) {
                                                            pageStates.SaveableStateProvider(key) { pageBody(key) }
                                                        }
                                                    }
                                                    // 把渐隐层一起录进底栏取样背景，胶囊本身留在录制层外。
                                                    if (!wide && !feedDark) {
                                                        val fadeAlpha by androidx.compose.animation.core.animateFloatAsState(
                                                            if (capsuleShown) 1f else 0f, AppMotion.fadeSpec(), label = "navFade",
                                                        )
                                                        FloatingNavigationBarScrim(
                                                            Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = fadeAlpha },
                                                        )
                                                    }
                                                }
                                                if (!wide) Box(Modifier.align(Alignment.BottomCenter)) {
                                                    HongguoTheme(layout, dark = dark || feedDark, applyToWindow = false) {
                                                    // d10：底栏选中色 / 凝光跟全局海报取色走（同页面底色）。
                                                    PosterTintedTheme(AppTintSeed.url.orEmpty(), enabled = DiemuPrefs.appTint && !feedDark, continuous = true) {
                                                        val material = rememberMaterialBackdropProvider(navBackdrop.takeIf { playerActive })
                                                        CompositionLocalProvider(LocalMaterialBackdrop provides material) {
                                                            AppNavigation(MainTabs[mainPagerState.selectedPage], selectMainTab,
                                                                onSearch = { model.selectTab(AppTab.SEARCH) },
                                                                modifier = Modifier.onSizeChanged {
                                                                    capsuleHeight = with(density) { it.height.toDp() }
                                                                },
                                                                visible = capsuleShown,
                                                                searchVisible = !feedCommentsOpen && !sheetOpen,
                                                            )
                                                        }
                                                    }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    val navPage: @Composable (String) -> Unit = { key ->
                                        // False while this entry is animating out, so its back handlers and taps stand down.
                                        val entryActive = LocalNavAnimatedContentScope.current.transition.targetState == EnterExitState.Visible
                                        if (key == MainShellKey) mainShell(entryActive)
                                        else CompositionLocalProvider(
                                            LocalPageActive provides (entryActive && playerActive && !updateCoversPage),
                                            LocalNavClearance provides 0.dp,
                                        ) { pageBody(key) }
                                    }
                                    val currentNavPage by rememberUpdatedState(navPage)
                                    val navEntries = rememberDecoratedNavEntries(
                                        backStack = navStack,
                                        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
                                        entryProvider = { key ->
                                            val shared = (key.startsWith("detail_") &&
                                                SharedContainerOrigin.armedKey == dramaSharedKey(key.removePrefix("detail_"))) ||
                                                PluginSharedTabs.any { key == "tab_${it.name}" && SharedContainerOrigin.armedKey == pluginSharedKey(it) }
                                            NavEntry(key, metadata = if (shared) containerTransformMetadata(key) else emptyMap()) { currentNavPage(key) }
                                        },
                                    )
                                    NavDisplay(
                                        entries = navEntries,
                                        onBack = navBack,
                                        // sync17-d2：一镜到底返回途中不拦截整页触摸（命中区收成可见容器），其余转场保持 COUI 默认。
                                        transitionEffects = NavDisplayTransitionEffects(
                                            blockInputDuringTransition = !SharedContainerOrigin.exitPassThrough,
                                            // sync17-d4（CapyPlayer 参照）：一镜到底时首页不变暗；其余转场保持 COUI 默认 0.5。
                                            dimAmount = if (SharedContainerOrigin.armedKey != null) 0f else 0.5f,
                                        ),
                                    )
                                    }
                                }
                                }
                            }
                            if (launchManaged) {
                                PlayerLaunchContainer(playerLaunch, launchOpen, playerShown) { PlayerLaunchOrigin.disarm() }
                            }
                            AnimatedVisibility(
                                visible = directPlayLoading,
                                enter = fadeIn(AppMotion.fadeSpec()),
                                exit = fadeOut(AppMotion.fadeSpec()),
                                modifier = Modifier.align(Alignment.Center),
                            ) {
                                // Direct play (upstream): a small scrim pill while the drama resolves, over the page it was opened from.
                                Row(Modifier.clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.72f))
                                    .padding(horizontal = 18.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    CircularProgressIndicator(strokeWidth = 2.dp, size = 18.dp,
                                        colors = ProgressIndicatorDefaults.loadingViewColors(foregroundColor = Color.White, backgroundColor = Color.Transparent))
                                    Text("正在打开剧集…", color = Color.White, style = COUITheme.textStyles.bodyS)
                                }
                            }
                            AnimatedVisibility(
                                visibleState = playerVisibility,
                                modifier = Modifier.fillMaxSize(),
                                // Full-screen tier of the shared spec (AppMotion), opaque-first: the player rises over the
                                // page, which stays put underneath; closing mirrors it.
                                // sync9：容器变换接管时播放器不再从底部升起：立即组合（准备 / 起播不等动画），透明度跟
                                // playerLaunch.reveal 走；退出时由 reveal 淡出，这里只把它多留一个淡出时长（.99 不可见）。
                                enter = if (launchManaged) EnterTransition.None
                                    else slideInVertically(AppMotion.offsetSpring()) { it / AppMotion.OverlayRiseDivisor },
                                // sync17-c：退出时播放器一边下沉一边按 COUI 淡化时长淡出，露出下面早已画好的详情页。原来只下沉 1/8 屏、
                                // 全程不透明——视频画面一关只剩黑底 + 控件，下沉弹簧走完（约 0.6s）才整块撤掉，看起来是“黑一下再硬切”。
                                exit = if (launchManaged) fadeOut(tween(AppMotion.FadeMillis), targetAlpha = .99f)
                                    else slideOutVertically(AppMotion.offsetSpring()) { it / AppMotion.OverlayRiseDivisor } + fadeOut(AppMotion.fadeSpec()),
                            ) {
                                // False as soon as the player starts closing, not when the exit animation ends.
                                val playerOpenActive = transition.targetState == EnterExitState.Visible
                                // Registered after the page stack's NavDisplay, so Back on the player closes the player
                                // instead of driving the (covered) page stack's predictive back underneath it.
                                BackHandler(enabled = !launchManaged && playerOpenActive && state.playerOpen) { model.closePlayer() }
                                // sync9：容器变换接管时用预测性返回：手势中播放器淡出、容器带海报跟手缩向卡片，松手提交 / 取消
                                // 用 COUI NavDisplay 同款临界阻尼弹簧（400 / 450）。
                                // sync10：换成 COUI 自带的预测性返回桥（coui-nav gesture/PredictiveBackHandler.kt:81），跟手 / 收敛见
                                // CouiBackMotion（COUI 抓取锚点模型 + NavDisplay 的 400 / 450 临界阻尼弹簧）。
                                io.github.suqi8.coui.kmp.nav.gesture.PredictiveBackHandler(
                                    enabled = launchManaged && playerOpenActive && state.playerOpen,
                                    onProgress = { events -> playerLaunch.followBack(events) },
                                    onCommit = { playerLaunch.commitBack(); model.closePlayer() },
                                    onCancel = { playerLaunch.cancelBack(playerLaunchScope) },
                                )
                                Box(Modifier.fillMaxSize().graphicsLayer { if (launchManaged) alpha = playerLaunch.reveal.value }) {
                                HongguoTheme(layout, dark = true, applyToWindow = false) {
                                    EpisodePlayerScreen(state, model, accountModel, active = playerOpenActive,
                                        onCommentsLogin = openCommentLogin, snackbarHostState = playerSnackbar)
                                }
                                }
                            }
                            }
                            }
                            }
                            }
                            }
                            val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
                            // Keep a quick second Back from falling through to the Activity while the page exits.
                            BackHandler(enabled = updateCoversPage && !showUpdate) { }
                            updateTransition.AnimatedVisibility(
                                visible = { it },
                                // The COUI page switch, same as a pushed sub-page (round 16,
                                // NavTransitions.COUIDefault): full-width slide on the 350ms
                                // COUI tween, fully opaque, no fade on either side. Rounds 12–15
                                // ran this host on a 1/6-width StiffnessMediumLow spring slide,
                                // which took over a second each way with the two pages side by
                                // side on screen — the About page's "drawn twice" window in the
                                // round-15 acceptance recording.
                                enter = slideInHorizontally(AppMotion.pageSpec()) { direction * it },
                                exit = slideOutHorizontally(AppMotion.pageSpec()) { direction * it },
                            ) {
                                Box(Modifier.fillMaxSize()) {
                                    UpdatePage(updateState, updateModel, this@MainActivity,
                                        snackbarHostState = snackbar, active = transition.targetState == EnterExitState.Visible)
                                }
                            }
                            }
                        }
                    }
                } // onboarding backdrop Box
                CompositionLocalProvider(LocalPageBackdrop provides onboardingBackdrop.takeIf { recordRoot }) {
                    OnboardingHost(onboardingFlow, ready = showMain && !splashActive.value)
                }
                if (showMain && !onboardingFlow.active && !splashActive.value) {
                    LegacyImportNotice()
                    RemoteNoticeHost()
                }
                }
                val updateNotice = updateState.notice.takeIf { showMain }
                LaunchedEffect(updateNotice) {
                    if (updateNotice == null) return@LaunchedEffect
                    val failed = updateState.error != null && !updateState.downloading
                    noticeCapsule.show(this@MainActivity, updateNotice, long = failed)
                    updateModel.consumeNotice()
                    if (failed) updateModel.showUpdateDialog()
                }
                // 第 4 波：可撤销提示胶囊（独立 Popup，只占自身大小、不遮挡底部点击）。
                undoNotice?.let { (msg, undo) ->
                    Popup(
                        alignment = Alignment.BottomCenter,
                        offset = IntOffset(0, -220),
                        properties = PopupProperties(focusable = false, dismissOnClickOutside = false),
                    ) {
                        Row(
                            Modifier.clip(RoundedCornerShape(50)).background(Color(0xE61C2430))
                                .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp).testTag("app_undo_pill"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(msg, color = Color.White, style = COUITheme.textStyles.bodyS)
                            Text("撤销", color = Color(0xFF7DB7FF), style = COUITheme.textStyles.bodyS.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                                modifier = Modifier.clip(RoundedCornerShape(50))
                                    .then(Modifier.clickable { undo(); undoNotice = null })
                                    .padding(horizontal = 10.dp, vertical = 4.dp).testTag("app_undo_action"))
                        }
                    }
                }
                if (showMain && commentLoginVisible && !signedIn) Dialog(onDismissRequest = { commentLoginVisible = false },
                    properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
                    CompositionLocalProvider(LocalAccountHeroUnderBar provides {}) {
                        Box(Modifier.fillMaxSize().background(COUITheme.colorScheme.backgroundWithCard)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
                            AccountScreen(accountModel, onBack = { commentLoginVisible = false },
                                onOpenLibrary = {}, onOpenHistory = {})
                        }
                    }
                }
                if (showMain && !updateCoversPage) ReservationResultDialog(accountState.reservationResult, accountModel::consumeReservationResult)
                }
                }
            } // AppTint
                }
            } // LocalThemeAccent
            } // importReady
            if (splashActive.value) LaunchSplashOverlay(dark = splashDark, contentReady = importReady && homeReady.value,
                onFinished = { splashActive.value = false })
            } // splash Box
          } // AppLockGate
        }
    }

    companion object {
        const val ACTION_SHORTCUT_CONTINUE = "com.hongguo.android.shortcut.CONTINUE"
        const val ACTION_SHORTCUT_SEARCH = "com.hongguo.android.shortcut.SEARCH"
    }
}

/** A stable host for overlays even when every page and the player are replaced. */
@Composable
internal fun AppOverlayHost(content: @Composable () -> Unit) {
    Scaffold(modifier = Modifier.fillMaxSize(), contentWindowInsets = WindowInsets(0, 0, 0, 0)) { content() }
}

/**
 * The saved theme, read before composition so the window and system bars match it from the first Compose frame.
 * The system's starting window (themes.xml) is drawn earlier and stays light; a dark splash would need a
 * separate starting theme.
 */
private fun ComponentActivity.storedThemePalette(): HongguoPalette {
    val preferences = getSharedPreferences(ThemePreferences.FILE, android.content.Context.MODE_PRIVATE)
    val systemDark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val mode = ThemeMode.stored(preferences.getString(ThemePreferences.MODE, null),
        preferences.getBoolean(ThemePreferences.DARK_FOLLOWS_SYSTEM, false))
    // COUI (phase9): the pre-Compose window paint uses the stored COUI palette. The layout no
    // longer forces dark — 沉浸暗场 opens on its always-dark feed through HongguoTheme instead.
    return storedCouiPalette(resolveDark(mode, systemDark))
}

private fun AppTab.showsAppNavigation(): Boolean = when (this) {
    AppTab.HOME, AppTab.CATEGORY, AppTab.MINE -> true
    else -> false
}

/** COUI 第二十四轮：页面栈栈底（主壳）的 key，同示例 app 的 Route.Main。 */
internal const val MainShellKey = "main"

/** 主壳 Pager 的页序 = 底栏 / 侧栏顺序：首页、观看（发现）、设置。独立的「片单」顶层页面已清理。 */
internal val MainTabs = listOf(AppTab.HOME, AppTab.CATEGORY, AppTab.MINE)

internal fun mainPageOf(tab: AppTab): Int = when (tab) {
    AppTab.CATEGORY -> 1
    AppTab.MINE -> 2
    else -> 0
}

/** False while a page is animating out, so its back handlers and taps stand down. */
internal val LocalPageActive = compositionLocalOf { true }

/**
 * COUI 第二十轮（B7 延伸）：页面里的一次性短提示交给所在宿主的 COUI Snackbar（原为系统 Toast）。
 * App 根部提供主页宿主，播放器内覆盖为播放器自己的宿主。值是 remember 过的稳定 lambda。
 */
internal val LocalAppNotice = staticCompositionLocalOf<(String) -> Unit> { {} }
internal val LocalAppUndoNotice = staticCompositionLocalOf<(String, () -> Unit) -> Unit> { { _, _ -> } }

/** Holds the last successfully composed state of a single detail destination during its exit. */
private class DetailSnapshot {
    var state: HongguoUiState? = null
}
