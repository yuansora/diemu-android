package com.hongguo.android

import androidx.compose.foundation.isSystemInDarkTheme
import android.content.res.Configuration
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Scaffold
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
import kotlinx.coroutines.launch
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountViewModel
import com.hongguo.android.ui.AppMotion
import com.hongguo.android.ui.coui.rememberPageBackdrop
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import com.hongguo.android.ui.coui.rememberMaterialBackdropProvider
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import com.hongguo.tv.TvMode
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val pendingOpenDownloads = mutableStateOf(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(OfflineDownloadService.EXTRA_OPEN_DOWNLOADS, false)) {
            pendingOpenDownloads.value = true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Hongguo)
        super.onCreate(savedInstanceState)
        if (TvMode.redirectFromPhoneIfNeeded(this)) return
        OfflineDownloadManager.get(this)
        if (intent?.getBooleanExtra(OfflineDownloadService.EXTRA_OPEN_DOWNLOADS, false) == true) {
            pendingOpenDownloads.value = true
        }
        applyThemeWindow(storedThemePalette())
        val startupPreferences = StartupLoginPreferences(this)
        setContent {
            val model: HongguoViewModel = viewModel()
            LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
                model.clearRecommendationPreloads(includeSelected = true)
            }
            LaunchedEffect(pendingOpenDownloads.value) {
                if (pendingOpenDownloads.value) {
                    pendingOpenDownloads.value = false
                    model.openDownloadManagerFromNotification()
                }
            }
            val state by model.state.collectAsStateWithLifecycle()
            val accountModel: AccountViewModel = viewModel()
            val accountState by accountModel.state.collectAsStateWithLifecycle()
            var startupCompleted by remember { mutableStateOf(startupPreferences.completed) }
            val startupRoute = startupLoginRoute(startupCompleted, accountState.sessionStatus, accountState.profile != null)
            val completeStartup = {
                startupPreferences.complete()
                startupCompleted = true
            }
            LaunchedEffect(startupRoute, startupCompleted) {
                if (startupRoute == StartupLoginRoute.HOME && !startupCompleted) completeStartup()
            }
            val showMain = startupRoute == StartupLoginRoute.HOME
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
            // COUI 第二十轮（B7）：播放器打开时主页的 Snackbar 宿主被播放器盖住，提示改走播放器里的 COUI
            // Snackbar 宿主（原为系统 Toast）。
            val playerSnackbar = remember { SnackbarHostState() }
            // 上游新功能里的短提示（如离线缓存加入队列）同样走 COUI Snackbar；播放器内再覆盖为播放器宿主。
            val appNoticeScope = rememberCoroutineScope()
            val appNotice: (String) -> Unit = remember { { msg -> appNoticeScope.launch { snackbar.showSnackbar(msg) } } }
            // The style picks each page's layout; the mode picks light or dark colors for it.
            val layout = state.themeStyle
            val dark = resolveDark(state.themeMode, layout, isSystemInDarkTheme())
            // 沉浸暗场's video feed stays dark in every mode, with its status bar and bottom bar.
            // Upstream direct play: tapping a card can open the player without a detail page underneath it.
            val showDetailPage = state.selectedCard != null &&
                (state.playerReturnsToDetail || state.detailReturnsToPlayer || state.detailError != null)
            val feedDark = showMain && layout == AppThemeStyle.IMMERSIVE && state.tab == AppTab.HOME && !showDetailPage
            // A detail page's blurred header and the account page's cinema hero run behind the transparent status bar.
            var detailPictureUnderBar by remember(state.selectedCard?.id) { mutableStateOf(true) }
            var accountHeroUnderBar by remember(startupRoute, state.tab, state.accountPageVisit) { mutableStateOf(true) }
            val statusBarOverPicture = updateDarkWindow || (!isWideLayout() && when (startupRoute) {
                StartupLoginRoute.LOADING -> false
                StartupLoginRoute.LOGIN -> accountHeroUnderBar
                StartupLoginRoute.HOME -> if (showDetailPage) detailPictureUnderBar
                    else (state.tab == AppTab.ACCOUNT && accountHeroUnderBar) || state.tab == AppTab.NEW_DRAMA_CALENDAR
            })
            // The player owns the system bars while open; the theme re-applies them when it closes.
            HongguoTheme(layout, dark = dark, windowDark = dark || feedDark || updateDarkWindow, statusBarOverPicture = statusBarOverPicture, applyToWindow = !state.playerOpen) {
                CompositionLocalProvider(
                    LocalDetailPictureUnderBar provides { detailPictureUnderBar = it },
                    LocalAccountHeroUnderBar provides { accountHeroUnderBar = it },
                    LocalAppNotice provides appNotice,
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
                    state.tab in setOf(AppTab.ACCOUNT, AppTab.ACCOUNT_SETTINGS, AppTab.FAVORITES)
                LaunchedEffect(accountState.message, accountMessageInline, state.playerOpen, showMain) {
                    val msg = accountState.message ?: return@LaunchedEffect
                    if (showMain && !state.playerOpen && !accountMessageInline) {
                        accountModel.consumeMessage()
                        snackbar.showSnackbar(msg, duration = SnackbarDuration.Short)
                    }
                }
                BackHandler(enabled = showMain && !updateCoversPage && (state.playerOpen || state.selectedCard != null || state.tab != AppTab.HOME)) {
                    when {
                        state.playerOpen -> model.closePlayer()
                        state.selectedCard != null -> model.closeDetail()
                        state.tab == AppTab.SEARCH -> model.closeSearch()
                        state.tab == AppTab.RANK -> model.closeRank()
                        state.tab == AppTab.NEW_DRAMA_CALENDAR -> model.closeNewDramaCalendar()
                        state.tab == AppTab.ACCOUNT -> model.closeAccount()
                        state.tab == AppTab.SETTINGS -> model.closeSettings()
                        state.tab == AppTab.THEME_STYLE -> model.closeThemeStyle()
                        state.tab == AppTab.PLAYBACK_SETTINGS -> model.closePlaybackSettings()
                        state.tab == AppTab.ACCOUNT_SETTINGS -> model.closeAccountSettings()
                        state.tab == AppTab.STORAGE_SETTINGS -> model.closeStorageSettings()
                        state.tab == AppTab.DOWNLOAD_SETTINGS -> model.closeDownloadSettings()
                        state.tab == AppTab.DOWNLOADS -> model.closeDownloadManager()
                        state.tab == AppTab.WATCH_STATS -> model.closeWatchStats()
                        state.tab in setOf(AppTab.HISTORY, AppTab.FAVORITES) -> model.closeLibrary()
                        state.tab in setOf(AppTab.PLAY_HISTORY, AppTab.LOCAL_FAVORITES) -> model.closeMyLibrary()
                        else -> model.selectTab(AppTab.HOME)
                    }
                }
                // This host outlives page/player transitions, and draws global dialogs above app navigation.
                AppOverlayHost {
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
                        StartupLoginRoute.LOGIN -> AccountScreen(
                            accountModel = accountModel,
                            onBack = completeStartup,
                            onOpenLibrary = {},
                            onOpenHistory = {},
                            startup = true,
                        )
                        StartupLoginRoute.LOADING -> Box(
                            Modifier.fillMaxSize().background(COUITheme.colorScheme.backgroundWithCard),
                            contentAlignment = Alignment.Center,
                        ) { CircularProgressIndicator(size = 24.dp) }
                        StartupLoginRoute.HOME -> {
                            Box(Modifier.fillMaxSize().clipToBounds()) {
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
                            val playerCovers = playerVisibility.currentState && playerVisibility.isIdle
                            ImmersiveVideoHost(immersivePlayback) {
                            Box(Modifier.fillMaxSize()) {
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
                                // Favorites and History share one page host (upstream), so switching them stays inside the library page.
                                var lastLibraryTab by remember { mutableStateOf(state.libraryTabOrder.defaultTab) }
                                SideEffect { if (state.tab == AppTab.FAVORITES || state.tab == AppTab.HISTORY) lastLibraryTab = state.tab }
                                val screenKey = when {
                                    showDetailPage -> "detail_${state.selectedCard!!.id}"
                                    state.tab == AppTab.HISTORY -> "tab_${AppTab.FAVORITES.name}"
                                    else -> "tab_${state.tab.name}"
                                }
                                // The floating bar's backdrop is ONE shell-level recording of the whole
                                // page container (round 18), the COUI example shell's construction: its
                                // MainBottomBar samples a single backdrop recorded around the pager, not
                                // a per-page layer handed over on every switch. Round 17 kept sampling
                                // the outgoing page's own layer until the entering page published — which
                                // still (a) left the capsule sampling only the one sliding page, so the
                                // part of the capsule past that page's moving edge showed the cleared
                                // surface (the hard vertical seam in the capsule mid-switch), (b) kept a
                                // disposed page's GraphicsLayer referenced, and (c) never got a publish
                                // from pages that don't go through CouiPage / CouiScreenHost (the
                                // immersive home), so the capsule froze on the previous tab's picture.
                                // Recording the AnimatedContent container instead covers both pages of
                                // every transition, never goes null while the shell lives, and the bar
                                // sits outside the recording (no self-sampling). Recorded on every narrow
                                // layout (not only while the bar shows) so the bar keeps its material
                                // through its own exit/enter slide into a detail page and back. Each page's own layer
                                // is drawn into it as a layer reference, so this costs no re-render of
                                // page content.
                                val navBackdrop = rememberPageBackdrop()
                                val selectNavTab: (AppTab) -> Unit = { tab ->
                                    if (tab == AppTab.FAVORITES) model.openLibraryTab() else model.selectTab(tab)
                                }
                                Row(Modifier.fillMaxSize()) {
                                // The rail used to pop in and out with the page state; it now slides from
                                // the start edge on the shared spring, so the content column breathes
                                // with it instead of jumping (twelfth round, AppMotion).
                                val railSlideSign = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
                                AnimatedVisibility(
                                    visible = wide && showNav,
                                    enter = slideInHorizontally(AppMotion.offsetSpring()) { -railSlideSign * it } + fadeIn(AppMotion.fadeSpec()),
                                    exit = slideOutHorizontally(AppMotion.offsetSpring()) { -railSlideSign * it } + fadeOut(AppMotion.fadeSpec()),
                                ) {
                                    HongguoTheme(layout, dark = dark || feedDark, applyToWindow = false) {
                                        AppNavigationRail(state.tab, selectNavTab, layout)
                                    }
                                }
                                Box(Modifier.weight(1f).fillMaxHeight()) {
                                Scaffold(
                                    // The shared feed video sits underneath the whole shell; let it show through.
                                    containerColor = if (sharedFeedPicture) Color.Transparent else COUITheme.colorScheme.backgroundWithCard,
                                    // Snackbar's own Scaffold offset already includes the system navigation bar.
                                    snackbarHost = { if (!updateCoversPage) SnackbarHost(snackbar, Modifier.testTag("app_snackbar")
                                        .padding(bottom = if (floatingNav) (navClearance - bottomSafe).coerceAtLeast(0.dp) else 0.dp)) },
                                ) { insets ->
                                    val direction = LocalLayoutDirection.current
                                    val pagePadding = PaddingValues(
                                        start = insets.calculateStartPadding(direction),
                                        end = insets.calculateEndPadding(direction),
                                    )

                                    Box(Modifier.fillMaxSize().padding(pagePadding).consumeWindowInsets(pagePadding).semantics { testTagsAsResourceId = true }) {
                                    AnimatedContent(targetState = screenKey, label = "page_transition", modifier = Modifier.fillMaxSize().clipToBounds()
                                        .then(if (navBackdrop != null && !wide) Modifier.layerBackdrop(navBackdrop) else Modifier),
                                        transitionSpec = { pageTransition(initialState, targetState, direction) }) { key ->
                                    val pageActive = playerActive && transition.targetState == EnterExitState.Visible
                                    val keyTab = if (key.startsWith("detail_")) null else AppTab.valueOf(key.removePrefix("tab_"))
                                    // Keep the leaving page's inset until its transition finishes.
                                    val pageHasFloatingNav = !wide && keyTab?.showsAppNavigation() == true
                                    CompositionLocalProvider(
                                        LocalPageActive provides (pageActive && !updateCoversPage),
                                        LocalNavClearance provides if (pageHasFloatingNav && !feedCommentsOpen) navClearance else 0.dp,
                                    ) {
                                    pageStates.SaveableStateProvider(key) {
                                    // COUI scaffolds own their insets. Full-bleed pages reserve only the bottom controls area here.
                                    val fullBleed = keyTab == null || keyTab == AppTab.ACCOUNT ||
                                        (layout == AppThemeStyle.IMMERSIVE && keyTab == AppTab.HOME)
                                    Box(Modifier.fillMaxSize().then(if (fullBleed && !pageHasFloatingNav) {
                                        Modifier.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Bottom))
                                    } else Modifier)) {
                                    val immersiveHomeKey = layout == AppThemeStyle.IMMERSIVE && keyTab == AppTab.HOME
                                    Column(Modifier.fillMaxSize().background(
                                        if (immersiveHomeKey && sharedFeedPicture) Color.Transparent else COUITheme.colorScheme.backgroundWithCard)) {
                                        // AnimatedContent can keep several outgoing details alive at once.
                                        val detailState = if (keyTab == null) {
                                            val snapshot = remember(key) { DetailSnapshot() }
                                            val current = state.takeIf { key == screenKey && showDetailPage }
                                            if (current != null) SideEffect { snapshot.state = current }
                                            current ?: snapshot.state
                                        } else null
                                        if (detailState != null) when (layout) {
                                            AppThemeStyle.IMMERSIVE -> ImmersiveDetail(detailState, model, accountModel)
                                            AppThemeStyle.CARDS -> CardsDetail(detailState, model, accountModel)
                                            AppThemeStyle.WARM -> DetailScreen(detailState, model, accountModel)
                                        }
                                        else if (keyTab != null) {
                                        val resolvedTab = if (keyTab == AppTab.FAVORITES) {
                                            if (state.tab == AppTab.FAVORITES || state.tab == AppTab.HISTORY) state.tab else lastLibraryTab
                                        } else keyTab
                                        val tabState = if (state.tab == resolvedTab) state else state.copy(tab = resolvedTab)
                                        when (keyTab) {
                                            AppTab.HOME -> when (layout) {
                                                AppThemeStyle.IMMERSIVE -> HongguoTheme(layout, dark = true, applyToWindow = false) {
                                                    ImmersiveHome(state, model, accountModel,
                                                        onCommentsVisibilityChanged = { immersiveCommentsOpen = it },
                                                        onCommentsLogin = openCommentLogin)
                                                }
                                                AppThemeStyle.CARDS -> CardsHome(state, model)
                                                AppThemeStyle.WARM -> {
                                                    // 首页不再画品牌头：大标题就是 CouiPageScaffold 的“首页”
                                                    // 大标题，搜索胶囊挂在顶栏下方，导航/搜索功能都在 HomeScreen 里。
                                                    HomeScreen(state, model)
                                                }
                                            }
                                            AppTab.CATEGORY -> when (layout) {
                                                AppThemeStyle.IMMERSIVE -> ImmersiveTheater(state, model)
                                                AppThemeStyle.CARDS -> CardsDiscover(state, model)
                                                AppThemeStyle.WARM -> CategoryScreen(state, model)
                                            }
                                            AppTab.RANK -> RankScreen(state, model)
                                            AppTab.NEW_DRAMA_CALENDAR -> NewDramaCalendarScreen(model, accountModel)
                                            AppTab.SEARCH -> SearchScreen(state, model,
                                                trending = if (layout == AppThemeStyle.CARDS) state.home.items.ifEmpty { state.category.items }.take(10) else emptyList())
                                            AppTab.FAVORITES, AppTab.HISTORY -> when (layout) {
                                                AppThemeStyle.IMMERSIVE -> ImmersiveLibrary(tabState, model, accountModel)
                                                AppThemeStyle.CARDS -> CardsLibrary(tabState, model, accountModel)
                                                AppThemeStyle.WARM -> LibraryScreen(tabState, model, accountModel)
                                            }
                                            AppTab.MINE -> MyScreen(state, model, updateModel,
                                                accountName = if (accountState.sessionStatus == AccountSessionStatus.WEBSITE_ONLY)
                                                    accountState.websiteProfile?.nickname ?: "官网登录已保存" else accountState.profile?.nickname,
                                                accountAvatar = if (accountState.sessionStatus == AccountSessionStatus.WEBSITE_ONLY)
                                                    accountState.websiteProfile?.avatarUrl else accountState.profile?.avatarUrl,
                                                accountStatus = when (accountState.sessionStatus) {
                                                    AccountSessionStatus.WEBSITE_ONLY -> "官网已登录，手机云账号未接通"
                                                    AccountSessionStatus.LOGGED_IN -> if (accountState.syncEnabled) "观看进度同步已开启" else "观看进度同步已关闭"
                                                    AccountSessionStatus.NEEDS_VERIFICATION -> "已保存账号，等待重新验证"
                                                    else -> "登录后查看收藏、历史与预约"
                                                },
                                                accountSignedIn = signedIn,
                                                onOpenAccountSection = model::openAccountSection)
                                            AppTab.ACCOUNT -> AccountScreen(accountModel, onBack = model::closeAccount, accountPageVisit = state.accountPageVisit,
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
                                            // Upstream's download and stats pages (still Material3) expect the shell to clear the status bar.
                                            AppTab.DOWNLOADS -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                                                DownloadManagerScreen(
                                                    manager = model.downloadManager,
                                                    activeDownloadId = state.activeDownloadId,
                                                    onPlay = model::playDownload,
                                                    onOpenSettings = model::openDownloadSettings,
                                                    onBack = model::closeDownloadManager,
                                                )
                                            }
                                            AppTab.DOWNLOAD_SETTINGS -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                                                DownloadSettingsScreen(model.downloadManager, model::closeDownloadSettings)
                                            }
                                            AppTab.WATCH_STATS -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                                                WatchStatsScreen(model.watchStats, model::closeWatchStats)
                                            }
                                            AppTab.PLAY_HISTORY -> PlayHistoryScreen(tabState, model)
                                            AppTab.LOCAL_FAVORITES -> LocalFavoritesScreen(tabState, model)
                                        }
                                        }
                                    }
                                    // A leaving page still shows for a moment; block its outgoing overlay from taking taps.
                                    if (!pageActive) Box(Modifier.matchParentSize().pointerInput(Unit) {
                                        awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
                                    })
                                    }
                                    }
                                    }
                                    }
                                    // The floating bar used to vanish the instant a page started sliding
                                    // (audit: "the page is still sliding, the bar is already gone"). It now
                                    // sinks/rises over its own height on the shared spring + fade, in step
                                    // with the page transition it accompanies (twelfth round, AppMotion).
                                    // Fully qualified: this call sits deep inside the wide-layout Row's lambda,
                                    // so the plain name resolves to the RowScope overload whose implicit
                                    // receiver is out of scope here; the top-level function is the one meant.
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = floatingNav,
                                        modifier = Modifier.align(Alignment.BottomCenter),
                                        enter = slideInVertically(AppMotion.offsetSpring()) { it } + fadeIn(AppMotion.fadeSpec()),
                                        exit = slideOutVertically(AppMotion.offsetSpring()) { it } + fadeOut(AppMotion.fadeSpec()),
                                    ) {
                                        HongguoTheme(layout, dark = dark || feedDark, applyToWindow = false) {
                                            val material = rememberMaterialBackdropProvider(navBackdrop.takeIf { playerActive })
                                            CompositionLocalProvider(LocalMaterialBackdrop provides material) {
                                                AppNavigation(state.tab, selectNavTab,
                                                    Modifier.onSizeChanged {
                                                        capsuleHeight = with(density) { it.height.toDp() }
                                                    })
                                            }
                                        }
                                    }
                                    }
                                }
                                }
                                }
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
                                enter = slideInVertically(AppMotion.offsetSpring()) { it / AppMotion.OverlayRiseDivisor },
                                exit = slideOutVertically(AppMotion.offsetSpring()) { it / AppMotion.OverlayRiseDivisor },
                            ) {
                                // False as soon as the player starts closing, not when the exit animation ends.
                                val playerOpenActive = transition.targetState == EnterExitState.Visible
                                HongguoTheme(layout, dark = true, applyToWindow = false) {
                                    EpisodePlayerScreen(state, model, accountModel, active = playerOpenActive,
                                        onCommentsLogin = openCommentLogin, snackbarHostState = playerSnackbar)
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
                }
                val updateNotice = updateState.notice.takeIf { showMain }
                LaunchedEffect(updateNotice, state.playerOpen) {
                    if (updateNotice == null) return@LaunchedEffect
                    val failed = updateState.error != null && !updateState.downloading
                    if (state.playerOpen) {
                        updateModel.consumeNotice()
                        playerSnackbar.showSnackbar(updateNotice)
                        return@LaunchedEffect
                    }
                    val result = snackbar.showSnackbar(
                        message = updateNotice,
                        actionLabel = if (failed) "查看" else null,
                        duration = if (failed) SnackbarDuration.Long else SnackbarDuration.Short,
                    )
                    updateModel.consumeNotice()
                    if (result == SnackbarResult.ActionPerformed) updateModel.showUpdateDialog()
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
            }
        }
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
    AppTab.HOME, AppTab.CATEGORY, AppTab.FAVORITES, AppTab.HISTORY, AppTab.MINE -> true
    else -> false
}

/**
 * The one page-transition language of the app: COUI's own page switch, adopted
 * wholesale in round 16 (the self-invented compositions of rounds 12–15 — fade
 * cross-dissolves, then 1/6-travel spring slides with a 0.98 scale settle and a
 * 90ms quick-fade — were rejected on device as double-exposure disasters).
 *
 * The reference is the COUI library itself: `NavTransitions.COUIDefault` in
 * coui-nav, whose geometry and timing are transcribed from `Animation.COUI.
 * Activity` (`coui_open_slide_*` / `coui_close_slide_*`), and the official
 * example app, which switches pages with exactly that preset (AppNavHost's
 * NavDisplay) and top-level tabs with a HorizontalPager (MainShell). Mapped
 * onto this AnimatedContent host:
 * - Push: the entering page slides the FULL width in from the trailing edge on
 *   [AppMotion.pageSpec] (350ms, the COUI curve); the covered page shifts
 *   [AppMotion.CoveredShiftFraction] (30%) toward the leading edge. Neither
 *   page ever changes alpha. (COUI additionally dims the covered page with a
 *   black scrim from its nav effects layer; this host has no scrim slot, so
 *   the covered page simply stays opaque — no substitute fade is introduced.)
 * - Pop: the exact mirror — the revealed page returns from the 30% shift
 *   underneath (zIndex -1) while the leaving page slides the full width out.
 * - Tab switch: the pager's geometry — the two pages sit side by side and
 *   slide a full width together in the direction of the tab order, both fully
 *   opaque, no scale, no fade.
 * Depth only decides which of the three shapes applies, never private numbers.
 */
internal fun pageTransition(from: String, to: String, direction: LayoutDirection): ContentTransform {
    fun depth(key: String) = when {
        key.startsWith("detail_") -> 3
        key == "tab_${AppTab.THEME_STYLE.name}" || key == "tab_${AppTab.PLAYBACK_SETTINGS.name}" ||
            key == "tab_${AppTab.ACCOUNT_SETTINGS.name}" || key == "tab_${AppTab.STORAGE_SETTINGS.name}" ||
            key == "tab_${AppTab.ACCOUNT.name}" || key == "tab_${AppTab.DOWNLOAD_SETTINGS.name}" -> 2
        key == "tab_${AppTab.SEARCH.name}" || key == "tab_${AppTab.RANK.name}" ||
            key == "tab_${AppTab.SETTINGS.name}" || key == "tab_${AppTab.NEW_DRAMA_CALENDAR.name}" ||
            key == "tab_${AppTab.DOWNLOADS.name}" || key == "tab_${AppTab.WATCH_STATS.name}" ||
            key == "tab_${AppTab.PLAY_HISTORY.name}" || key == "tab_${AppTab.LOCAL_FAVORITES.name}" -> 1
        else -> 0
    }
    // Bottom-bar order (AppNavigation's AppNavTabs); HISTORY shares FAVORITES'
    // bar slot, exactly as the bar itself maps it.
    fun tabOrder(key: String) = when (key.removePrefix("tab_")) {
        AppTab.HOME.name -> 0
        AppTab.CATEGORY.name -> 1
        AppTab.FAVORITES.name, AppTab.HISTORY.name -> 2
        AppTab.MINE.name -> 3
        else -> 0
    }
    val depthChange = depth(to) - depth(from)
    val end = if (direction == LayoutDirection.Ltr) 1 else -1
    val spec = AppMotion.pageSpec()
    return when {
        // Push (COUI coui_open_slide_*): full-width opaque slide-in; the covered
        // page only parallax-shifts 30% underneath, equally opaque.
        depthChange > 0 -> slideInHorizontally(spec) { end * it }
            .togetherWith(slideOutHorizontally(spec) { -end * (it * AppMotion.CoveredShiftFraction).roundToInt() })
        // Pop (COUI coui_close_slide_*), the exact mirror: the revealed page
        // slides back from the 30% covered shift underneath (zIndex -1) while
        // the leaving page slides the full width out over it.
        depthChange < 0 -> slideInHorizontally(spec) { -end * (it * AppMotion.CoveredShiftFraction).roundToInt() }
            .togetherWith(slideOutHorizontally(spec) { end * it })
            .apply { targetContentZIndex = -1f }
        // Tab switch: the COUI example shell's pager geometry — adjacent pages,
        // one full-width slide in the tab-order direction, both pages opaque
        // from the first frame to the last, no scale settle, no fade.
        else -> {
            val side = if (tabOrder(to) >= tabOrder(from)) end else -end
            slideInHorizontally(spec) { side * it }
                .togetherWith(slideOutHorizontally(spec) { -side * it })
        }
    }
}

/** False while a page is animating out, so its back handlers and taps stand down. */
internal val LocalPageActive = compositionLocalOf { true }

/**
 * COUI 第二十轮（B7 延伸）：页面里的一次性短提示交给所在宿主的 COUI Snackbar（原为系统 Toast）。
 * App 根部提供主页宿主，播放器内覆盖为播放器自己的宿主。值是 remember 过的稳定 lambda。
 */
internal val LocalAppNotice = staticCompositionLocalOf<(String) -> Unit> { {} }

/** Holds the last successfully composed state of a single detail destination during its exit. */
private class DetailSnapshot {
    var state: HongguoUiState? = null
}
