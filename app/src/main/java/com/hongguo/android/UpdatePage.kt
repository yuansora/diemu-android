package com.hongguo.android

import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.offset
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import io.github.suqi8.coui.kmp.nav.gesture.PredictiveBackHandler
import android.net.Uri
import android.content.Intent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.zIndex
import io.github.suqi8.coui.kmp.basic.TopAppBarDefaults
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.coroutineScope
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.MutableTransitionState
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import io.github.suqi8.coui.kmp.anim.COUIEaseEasing
import io.github.suqi8.coui.kmp.anim.COUIMoveEaseEasing
import io.github.suqi8.coui.kmp.anim.COUIOutEaseEasing
import io.github.suqi8.coui.kmp.anim.couiSpring
import io.github.suqi8.coui.kmp.utils.SinkFeedback
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.hongguo.android.ui.AppHaptic
import com.hongguo.android.ui.AppMotion
import com.hongguo.android.ui.AppearFade
import com.hongguo.android.ui.rememberAppHaptics
import com.hongguo.android.ui.coui.CouiBackButton
import com.hongguo.android.ui.coui.couiVerticalScroll
import com.hongguo.android.ui.coui.topBarGlow
import com.hongguo.android.ui.coui.updateBarGlow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.graphics.Matrix
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.runtime.Stable
import androidx.compose.animation.core.spring
import androidx.compose.ui.platform.LocalContext
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.flow.first
import kotlin.math.max
import kotlin.math.roundToInt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hongguo.android.ui.coui.rememberMaterialBackdropProvider
import com.hongguo.android.ui.coui.rememberPageBackdrop
import com.hongguo.android.ui.coui.rememberPopupMaterialBlur
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.RollingNumber
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.DropdownImpl
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.HorizontalDivider
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.LinearProgressIndicator
import io.github.suqi8.coui.kmp.basic.ListPopupColumn
import io.github.suqi8.coui.kmp.basic.PopupPositionProvider
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.TopAppBar
import io.github.suqi8.coui.kmp.basic.SnackbarHost
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.Switch
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.blur.ViewBlurStyle
import io.github.suqi8.coui.kmp.blur.couiViewBlur
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.effect.LocalPopupMaterialBlur
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.ExpandLess
import io.github.suqi8.coui.kmp.icon.extended.More
import io.github.suqi8.coui.kmp.overlay.OverlayListPopup
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.ThemeController
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.utils.CouiHapticEffect
import com.hongguo.android.ui.rememberThrottledCouiHaptic
import java.util.Locale
import kotlinx.coroutines.delay

/** One inline run of note text; [bold] comes from a `**…**` span in the source. */
internal data class ReleaseNoteSpan(val text: String, val bold: Boolean = false)

/** A structural block of a changelog section, parsed from the manifest's Markdown notes. */
internal sealed interface ReleaseNoteBlock {
    data class Paragraph(val spans: List<ReleaseNoteSpan>) : ReleaseNoteBlock
    data class Bullet(val spans: List<ReleaseNoteSpan>) : ReleaseNoteBlock

    /** A `---` rule in the source: rendered as a real divider, never as literal text. */
    data object Divider : ReleaseNoteBlock
}

internal data class ReleaseNoteSection(
    val title: String?,
    val blocks: List<ReleaseNoteBlock>,
)

/** Splits one line of note text into plain / bold runs at `**` markers. An unmatched marker stays literal. */
internal fun parseNoteSpans(text: String): List<ReleaseNoteSpan> {
    if (!text.contains("**")) return listOf(ReleaseNoteSpan(text))
    val spans = mutableListOf<ReleaseNoteSpan>()
    var index = 0
    var bold = false
    while (index < text.length) {
        val marker = text.indexOf("**", index)
        if (marker < 0) {
            spans += ReleaseNoteSpan(text.substring(index), bold)
            break
        }
        if (marker > index) spans += ReleaseNoteSpan(text.substring(index, marker), bold)
        bold = !bold
        index = marker + 2
    }
    // A trailing unmatched "**" opened a span that never closes: fold it back to plain text.
    if (bold && spans.isNotEmpty()) {
        val last = spans.last()
        spans[spans.lastIndex] = ReleaseNoteSpan("**" + last.text, bold = false)
    }
    return spans.filter { it.text.isNotEmpty() }.ifEmpty { listOf(ReleaseNoteSpan(text)) }
}

/**
 * Parses the manifest's Markdown changelog into structured sections: `#`/`##`/`###`
 * headings open sections (a heading with no blocks under it — the document's own
 * `# 标题` line — is dropped), `-`/`*`/`•` lines become bullets, a `---` rule becomes
 * a [ReleaseNoteBlock.Divider] instead of leaking into the page as literal dashes,
 * `**bold**` becomes bold runs, and every other line is a paragraph. Plain notes
 * without any Markdown still parse: one untitled section of paragraphs.
 */
internal fun parseUpdateNotes(raw: String): List<ReleaseNoteSection> {
    if (raw.isBlank()) return emptyList()
    val sections = mutableListOf<ReleaseNoteSection>()
    var currentTitle: String? = null
    val currentBlocks = mutableListOf<ReleaseNoteBlock>()

    fun flush() {
        if (currentBlocks.isNotEmpty()) {
            sections += ReleaseNoteSection(currentTitle, currentBlocks.toList())
            currentBlocks.clear()
        }
    }

    raw.lineSequence().forEach { line ->
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return@forEach
        when {
            trimmed.startsWith("#") -> {
                flush()
                currentTitle = trimmed.trimStart('#').trim().ifEmpty { null }
            }
            trimmed.length >= 3 && (trimmed.all { it == '-' } || trimmed.all { it == '*' } || trimmed.all { it == '_' }) ->
                currentBlocks += ReleaseNoteBlock.Divider
            trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") ->
                currentBlocks += ReleaseNoteBlock.Bullet(parseNoteSpans(trimmed.substring(2).trim()))
            else -> currentBlocks += ReleaseNoteBlock.Paragraph(parseNoteSpans(trimmed))
        }
    }
    flush()
    return sections
}

/** sync16：顶栏按钮在夜色页上用 COUI 深色配色作用域（同一个 IconButton 的深色材质）。 */
@Composable
private fun UpdateBarButtons(controller: ThemeController, content: @Composable () -> Unit) {
    // 始终同一层 COUITheme（只换 controller），切换时按钮节点与按压状态不重建。
    COUITheme(controller) { content() }
}

/** A background transfer can ask for installation even when the update page is closed. */
@Composable
internal fun UpdateInstallLifecycle(state: UpdateUiState, model: UpdateViewModel, activity: Activity, deferred: Boolean = false) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, model, activity, deferred) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !deferred) model.onResume(activity)
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !deferred) model.onResume(activity)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(state.pendingAutoInstall, state.downloadedFile, deferred) {
        if (!deferred && state.pendingAutoInstall && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            model.deliverPendingAutoInstall(activity)
        }
    }
}

// The updater artwork is deliberately dark in both themes. These colors belong to that artwork,
// its glass tint, its treatments and its blue download capsule; the rest of the page — including
// the 关于软件 content merged into it — keeps the app's usual COUI palette.
private val UpdateNight = Color(0xFF101023)
private val UpdatePanelTint = Color(0xFF161523)
private val UpdateButtonBlue = Color(0xFF0B77DF)
private val UpdateDigitWarm = Color(0xFFFFEFC9)
private val UpdatePanelShape = RoundedCornerShape(28.dp)
private val UpdatePanelBlur = ViewBlurStyle(
    blurRadiusPx = 30f,
    layer1 = UpdatePanelTint.copy(alpha = .53f), mode1 = BlendMode.SrcOver,
    layer2 = Color.Transparent, mode2 = BlendMode.SrcOver,
)
private val UpdateWidth = 540.dp
/** 收起态卡片高度与卡片顶边距（sync9：资料区与面板按它们钉在最终位置）。 */
private val HeroRestingHeight = 300.dp
private val HeroTopPadding = 6.dp

@Composable
internal fun UpdatePage(
    state: UpdateUiState,
    model: UpdateViewModel,
    activity: Activity,
    snackbarHostState: SnackbarHostState? = null,
    active: Boolean = true,
) {
    UpdatePageContent(state, model, activity, snackbarHostState, active, model::dismiss)
}

@Composable
private fun UpdatePageContent(
    state: UpdateUiState,
    model: UpdateViewModel,
    activity: Activity,
    snackbarHostState: SnackbarHostState?,
    active: Boolean,
    onDismiss: () -> Unit,
) {
    val colors = COUITheme.colorScheme
    // 成败触感（第十三轮，触感表 Success / Failure 两档）：检查结束且发现新版本、
    // 或下载完成 → Success；检查以错误收尾 → Failure。只在状态沿上触发一次，
    // 页面打开时若已在检查中不补震。
    val outcomeHaptics = rememberAppHaptics()
    var wasChecking by remember { mutableStateOf(false) }
    LaunchedEffect(state.checking) {
        if (wasChecking && !state.checking) {
            when {
                state.error != null -> outcomeHaptics(AppHaptic.Failure)
                state.update != null -> outcomeHaptics(AppHaptic.Success)
            }
        }
        wasChecking = state.checking
    }
    var wasDownloading by remember { mutableStateOf(false) }
    LaunchedEffect(state.downloading) {
        if (wasDownloading && !state.downloading && state.downloadedFile != null) {
            outcomeHaptics(AppHaptic.Success)
        }
        wasDownloading = state.downloading
    }
    val readOnlyRelease = state.publishedRelease?.takeUnless { state.canInstallOfficialUpdates }
    // sync8（需求 C）：没有新版本时卡片也能展开，展开后显示当前版本与本版更新说明。说明取自
    // 更新清单里与已安装版本同一发布的条目（正式包：versionCode 相同；预览包：同一基础版本号）。
    val currentRelease = state.publishedRelease?.takeIf {
        it.versionCode == BuildConfig.VERSION_CODE.toLong() ||
            (!state.canInstallOfficialUpdates && updateHeroVersion(it.versionName) == updateHeroVersion())
    }
    // The release State 2 presents: an installable update, or — for preview builds that
    // cannot install — a newer published release shown read-only. Every value the morph
    // animates between comes from this state or from BuildConfig, never from a constant.
    val target = state.update ?: readOnlyRelease?.takeIf { it.isNewerThan(BuildConfig.VERSION_CODE.toLong()) }
    // The release the expanded panel presents: the found one, or — up to date — this build's own.
    val displayedRelease = target ?: state.update ?: currentRelease
    val upToDate = target == null
    // 预览包发现了更新的正式版：按钮照样出现（需求 A），行为是打开发布页、提示另装。
    val previewNewer = !state.canInstallOfficialUpdates && target != null && state.update == null
    val sections = remember(displayedRelease?.notes) { parseUpdateNotes(displayedRelease?.notes.orEmpty()) }
    val scroll = rememberScrollState()
    // One COUIScrollBehavior, created the way the COUI example app creates it
    // (example/shared/src/commonMain/kotlin/ui/AppPage.kt: AppPageScaffold makes a
    // plain COUIScrollBehavior(), hands it to the bar and connects the scrolling
    // content to it). Since round 15 the bar is the collapsible large-title
    // TopAppBar (see the topBar slot below), which drives the behavior's
    // heightOffset for real: the title collapses as the page scrolls, and the
    // behavior still reports the scrolled distance the bar's glow reads. (The
    // SmallTopAppBar this page used before clamps heightOffsetLimit to 0, which
    // is exactly why its title never moved on scroll while every sibling
    // subpage's title did.)
    val scrollBehavior = COUIScrollBehavior()
    var footerHeight by remember { mutableStateOf(0) }
    var showMenu by rememberSaveable { mutableStateOf(false) }
    var showRoutes by rememberSaveable { mutableStateOf(false) }
    val artwork = rememberPageBackdrop()
    val page = rememberPageBackdrop()
    val popupMaterial = rememberPopupMaterialBlur(page)
    // COUI 第二十四轮：卡片的极光图 + 代码扫光换成一段 4s 视频（res/raw/update_hero.mp4），每次进入页面静音播一次。
    // 首帧 / 尾帧图只解码一次，卡片里的占位、播完后的定格和全屏背景共用同一份。
    val heroVideo = remember { HeroVideoState() }
    val firstFrame = painterResource(R.drawable.update_hero_first_frame)
    val lastFrame = painterResource(R.drawable.update_hero_last_frame)
    // 卡片里的视频层放大到整页时要知道“整页”在哪：记下页面容器的坐标（非状态，只在放置阶段读）。
    val pageCoords = remember { arrayOfNulls<LayoutCoordinates>(1) }

    // sync9：展开 / 收起改成声明式、并行、可打断（见 UpdateExpansion.kt）。唯一的状态是“是否请求展开”，
    // 点卡片 / 返回立刻翻转它；其余一切都从它派生，各自在可中断的动画上追目标。
    // 进页时已在下载 / 已下载：初值就是展开，animate*AsState 以初值起步，不播动画，直接是展开态。
    var expandRequested by remember { mutableStateOf(state.downloading || state.downloadedFile != null) }
    LaunchedEffect(state.checking) { if (state.checking) expandRequested = false }
    LaunchedEffect(Unit) {
        if (state.downloading || state.downloadedFile != null) heroVideo.finish()
    }
    val expandedTarget = UpdateExpansion.expandedTarget(expandRequested, state.checking)
    val phase = UpdateExpansion.phase(expandedTarget, target != null)
    // sync10：展开进度是一个 Animatable（sync9 的 animateFloatAsState 底层同样是 Animatable.animateTo + 同一弹簧，
    // 目标中途翻转时从当前值、带当前速度转向）。换成显式 Animatable 是为了让预测性返回跟手 snapTo
    // （COUI coui-nav 的 PredictiveBackHandler，见下方）。卡片高度 / 边距 / 圆角 / 位移全由它插值，且只在
    // 布局 / 绘制阶段读取——sync9 在组合阶段读这些值，动画的每一帧整页（含面板、资料区）都要重组，是卡顿主因。
    recomposeProbe("UpdatePage")
    val expansionAnim = remember { Animatable(if (expandedTarget) 1f else 0f) }
    val expansion: () -> Float = remember(expansionAnim) { { expansionAnim.value } }
    val backGesture = remember { UpdateBackGesture() }
    val gestureScope = rememberCoroutineScope()
    LaunchedEffect(expandedTarget) {
        if (backGesture.active) return@LaunchedEffect
        // 预测性返回提交后的收起走 COUI NavDisplay 的提交弹簧（临界阻尼 400）；其余（点卡片、返回键）照旧主弹簧。
        val spec = if (backGesture.commitPending && !expandedTarget) CouiBackMotion.commitSpring else AppMotion.springSpec()
        backGesture.commitPending = false
        expansionAnim.animateTo(if (expandedTarget) 1f else 0f, spec)
    }
    val videoDone = heroVideo.status == HeroVideoStatus.Done
    // 回顶与展开同时进行（sync8 是先回顶、等结束再放大）：用 COUI 顶栏自己的吸附弹簧
    // （TopAppBarDefaults.SnapAnimationSpec）。目标再翻转时 LaunchedEffect 取消、从当前滚动位置重新出发。
    LaunchedEffect(expandedTarget) {
        if (scroll.value == 0 && scrollBehavior.state.heightOffset == 0f) return@LaunchedEffect
        coroutineScope {
            launch { scroll.animateScrollTo(0, TopAppBarDefaults.SnapAnimationSpec) }
            launch {
                val from = scrollBehavior.state.heightOffset
                if (from != 0f) animate(from, 0f, animationSpec = TopAppBarDefaults.SnapAnimationSpec) { v, _ ->
                    scrollBehavior.state.heightOffset = v
                }
            }
        }
        scrollBehavior.state.contentOffset = 0f
    }
    val expanded = expandedTarget
    // The morph's motion language: every size/position value the expansion drives — the
    // full-bleed settle, the hero's height, inset, radius and shift — runs on one spring
    // family (AppMotion.springSpec = COUI couiSpring(0.3, 0), critically damped). Since sync9
    // they all chase the same target at the same time, and a reversal mid-flight continues
    // each one from its current value and velocity.
    // 只有“到没到位”这类布尔边界在组合阶段读（derivedStateOf：整个动画里只翻转一次，不逐帧重组）。
    val fullBleedStillState = remember(expandedTarget, videoDone) {
        derivedStateOf { UpdateExpansion.fullBleedStill(expandedTarget, expansionAnim.value, videoDone) }
    }
    val scrollEnabled by remember(expandedTarget) {
        derivedStateOf { UpdateExpansion.scrollEnabled(expandedTarget, expansionAnim.value) }
    }
    val fadeEdge by remember(expandedTarget) {
        derivedStateOf { UpdateExpansion.fadeEdge(expandedTarget, expansionAnim.value) }
    }
    val clipActiveState = remember(expandedTarget) {
        derivedStateOf { UpdateExpansion.panelClipActive(expandedTarget, expansionAnim.value) }
    }
    val heroClip = remember { HeroMediaClip() }
    val panelClipSelf = remember { ClipSelf() }
    val footerClipSelf = remember { ClipSelf() }
    val showFooter = !state.checking && (state.error != null || state.downloading || state.downloadedFile != null ||
        state.installPermissionRequired || (expandedTarget && (state.update != null || previewNewer)))
    val topInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout)
    val bottomInsets = WindowInsets.navigationBars.union(WindowInsets.displayCutout)
    val horizontalInsets = topInsets.union(bottomInsets).only(WindowInsetsSides.Horizontal)
    val density = LocalDensity.current

    fun closeMenu() {
        showMenu = false
        showRoutes = false
    }
    // Back is staged (round 10): an open menu closes first, then the expanded
    // presentation collapses back to State 1, and only State 1's back leaves
    // the page. The system back gesture and the toolbar's back button share
    // this one handler, so both affordances behave identically.
    // sync16：返回的判定在执行那一刻读实时状态（expandRequested / checking 的当前值 + 屏幕上的展开进度），
    // 不用组合时捕获的 expandedTarget；页面在屏幕上仍是展开态时，返回只会收起（UpdateExpansion.onBack）。
    val liveChecking by rememberUpdatedState(state.checking)
    val liveDismiss by rememberUpdatedState(onDismiss)
    fun liveBackAction(): UpdateExpansion.BackAction = UpdateExpansion.onBack(
        showMenu, UpdateExpansion.expandedTarget(expandRequested, liveChecking), expansionAnim.value,
    )
    fun handleBack() {
        val action = liveBackAction()
        perfLog { "update back: $action menu=$showMenu requested=$expandRequested checking=$liveChecking e=${expansionAnim.value}" }
        when (action) {
            UpdateExpansion.BackAction.CloseMenu -> closeMenu()
            UpdateExpansion.BackAction.Collapse -> if (expandRequested) {
                expandRequested = false
            } else {
                // 目标已是收起、但画面还停在展开态（例如上一次收起被手势状态挡住）：直接把进度弹回卡片。
                backGesture.active = false
                gestureScope.launch { expansionAnim.animateTo(0f, AppMotion.springSpec()) }
            }
            UpdateExpansion.BackAction.Leave -> liveDismiss()
        }
    }
    // sync10：返回改用 COUI 自带的预测性返回桥（coui-nav gesture/PredictiveBackHandler.kt:81，挂在 androidx.navigationevent
    // 分发器上，与 coui-navigation3-ui NavDisplay 同一分发器、按“后组合先处理”仲裁）。只有“收起”这一步有手势预览：
    // 手势中卡片按 COUI 抓取锚点模型 1:1 线性跟手（coui-nav NavPredictiveBackDriver.kt drivePredictiveBack /
    // NavDriver.kt anchoredProgress，上限 0.999），松手提交 / 取消用 COUI NavDisplay 的临界阻尼弹簧 400 / 450
    // （coui-navigation3-ui NavDisplay.kt 650–690、COUIPageTransition.GESTURE_*_STIFFNESS）。关菜单、离开页面没有
    // 中间态，只在提交时执行。返回键（无手势流）直接 onCommit。
    PredictiveBackHandler(
        enabled = active,
        onProgress = { events ->
            if (liveBackAction() == UpdateExpansion.BackAction.Collapse) {
                backGesture.active = true
                // 先停下在跑的弹簧再取锚点（COUI drivePredictiveBack 的原子抓取），中途抓住也零跳变。
                expansionAnim.stop()
                val anchor = 1f - expansionAnim.value
                events.collect { e -> expansionAnim.snapTo(UpdateExpansion.gestureExpansion(anchor, e.progress)) }
            } else {
                events.collect { }
            }
        },
        onCommit = {
            if (backGesture.active) {
                backGesture.active = false
                backGesture.commitPending = true
                expandRequested = false
            } else {
                handleBack()
            }
        },
        onCancel = {
            if (backGesture.active) {
                backGesture.active = false
                gestureScope.launch { expansionAnim.animateTo(1f, CouiBackMotion.cancelSpring) }
            }
        },
    )
    // sync16 顶栏（用户 16:24 录屏 0:02–0:51：展开页顶栏折叠后是一条浅灰模糊带、白字看不清、下沿一道暗色硬边，
    // 返回 / 菜单按钮是发白的圆底）。顶栏的所有颜色改为跟展开进度走，而不是在目标翻转那一帧跳：
    // - 标题 / 图标色：labelPrimary → 白，按进度插值（量化到 1/24，只让顶栏这个槽在动画中重组，页面主体不重组）；
    // - 标题字符串：进度过半才切（UpdateExpansion.titleExpanded），切换时两个标题已同色；
    // - 模糊：两层 COUI TopAppBarGlow（页面配色参数 / 夜色深色参数）按进度在图层阶段交叉淡变（见 glow 槽）；
    // - 按钮材质：进度过半换 COUI 深色主题下的同一个 IconButton 材质（见 navigationIcon / actions）。
    val barProgressState = remember { derivedStateOf { (UpdateExpansion.barProgress(expansionAnim.value) * 24f).roundToInt() / 24f } }
    val titleExpandedState = remember(expandedTarget) { derivedStateOf { UpdateExpansion.titleExpanded(expandedTarget, expansionAnim.value) } }
    val pageDark = colors.isDark
    val accentForBar = LocalThemeAccent.current
    val darkBarController = remember(accentForBar) { ThemeController(colorSchemeMode = ColorSchemeMode.Dark, themeColor = accentForBar) }
    // 与 HongguoTheme 相同的构造（AppTheme.kt 464：ThemeController(mode, themeColor = accent)）。
    val lightBarController = remember(accentForBar) { ThemeController(colorSchemeMode = ColorSchemeMode.Light, themeColor = accentForBar) }
    // The chrome is the COUI example app's architecture, not a hand-rolled toolbar:
    // a real TopAppBar in the Scaffold's topBar slot — since round 15 the
    // collapsible large-title variant with the exact SettingsHome parameters
    // AppPageTopBar gives every sibling subpage (settings home, appearance,
    // playback, storage…), so this page's title scrolls and collapses with the
    // content like theirs instead of sitting pinned — hosting TopAppBarGlow in
    // its glow slot through the shared topBarGlow wiring. The Scaffold keeps
    // its default containerColor
    // (backgroundWithCard — the color the backdrop is cleared with and the glow's
    // base), so the bar band and the page are one color in both themes; the earlier
    // hand-rolled bar sat over a Scaffold painted `background` (pure white in the
    // light scheme) while its glow painted backgroundWithCard (0xFFF0F1F2), which
    // is the gray band the page showed at the top. State 2's bar floats over the
    // night artwork, so its glow base and no-backdrop fallback are UpdateNight.
    Scaffold(
        modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }.testTag("update_page"),
        topBar = {
            // No LocalMaterialBackdrop around the bar: the COUI example app
            // (AppPageScaffold) provides that only to its bottom chrome, never to
            // the top bar, and the IconButton material panel never reads it (it
            // blends its two filter layers with the canvas beneath the button).
            // The bar's buttons run the panel like the example's
            // BackNavigationIcon — on by default, at the library-default
            // 40dp size whose 20dp radius makes the panel a true circle — so
            // the artwork scrolling beneath the transparent bar shows through
            // the glass and the touch spotlight answers the finger.
            // sync16：进度只在这个槽里读（量化后的 derivedStateOf），展开 / 收起动画中重组的只有顶栏。
            val barP = barProgressState.value
            val barTint = androidx.compose.ui.graphics.lerp(colors.labelPrimary, Color.White, barP)
            val buttonsDark = UpdateExpansion.barButtonsDark(barP, pageDark)
            // 顶栏按钮：COUI IconButton 的材质面板按 COUITheme.colorScheme.isDark 取浅 / 深两套参数
            // （coui-ui effect/COUIMaterialEffect.kt materialPanel：isDark、bar、topBarFillLuminance(backgroundWithCard)）。
            // 浅色主题下页面变成夜色时，用 COUI 自己的深色配色作用域包住按钮，材质就是 COUI 深色模式下的同一个按钮，
            // 不再是浅色玻璃的白圆底。菜单弹窗不在作用域里，仍跟 App 主题。
            TopAppBar(
                // sync9 需求 5：展开后是一个完整的「软件更新」页（ColorOS 17 设置 → 关于本机 → 软件更新 页的标题），
                // 收起回「关于软件」。只换字符串：COUI TopAppBar 换标题时自己交叉淡变（basic/TopAppBar.kt
                // TopAppBarTitleCrossfade）。sync16：进度过半才换（UpdateExpansion.titleExpanded），见上。
                title = stringResource(if (titleExpandedState.value || (BuildConfig.DIEMU_BRAND && !state.aboutOnly)) R.string.update_expanded_title else R.string.update_title),
                color = if (page != null) Color.Transparent
                    else androidx.compose.ui.graphics.lerp(colors.backgroundWithCard, UpdateNight, barP),
                titleColor = barTint,
                largeTitleColor = barTint,
                // CouiTopBarStyle.SettingsHome's numbers, copied from
                // CouiPageTopBar: expanded height 116dp, 40sp large title,
                // 24dp title padding, 18dp large-title bottom margin.
                expandedHeight = 116.dp,
                largeTitleFontSize = 40.sp,
                titlePadding = 24.dp,
                largeTitleBottomMargin = 18.dp,
                // sync16：两层 COUI TopAppBarGlow——页面配色（示例 AppPage.kt 的参数：isDark = colors.isDark、
                // baseColor = backgroundWithCard）与夜色配色（isDark = true、baseColor = UpdateNight，COUI 深色渐变）——
                // 按展开进度在图层阶段交叉淡变（graphicsLayer alpha 读 Animatable，不重组）。模糊半径、渐变、淡入规则
                // 全是 TopAppBarGlow 自己的，不改不降。
                glow = updateBarGlow(scrollBehavior, page, colors.backgroundWithCard, pageDark, UpdateNight) { UpdateExpansion.barProgress(expansion()) },
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    UpdateBarButtons(if (buttonsDark) darkBarController else lightBarController) {
                        CouiBackButton(
                            onClick = ::handleBack,
                            modifier = Modifier.testTag("coui_back"),
                            tint = barTint,
                            description = stringResource(R.string.update_back),
                        )
                    }
                },
                actions = {
                    if (!BuildConfig.DIEMU_BRAND) Box {
                        // Open-only, like the COUI demo's popup anchors and this
                        // app's account menu: closing is the popup's own job (its
                        // full-screen outside-tap catcher, item selection, back).
                        // A toggle here races the popup's dismiss on the same tap
                        // and reopens the menu the tap was meant to close.
                        UpdateBarButtons(if (buttonsDark) darkBarController else lightBarController) {
                            IconButton(
                                onClick = { showMenu = true },
                                modifier = Modifier.testTag("update_more"),
                            ) {
                                Icon(COUIIcons.More, stringResource(R.string.update_more), Modifier.size(24.dp), tint = barTint)
                            }
                        }
                        CompositionLocalProvider(LocalPopupMaterialBlur provides popupMaterial) {
                            UpdateMenu(state, model, showMenu, showRoutes, { showRoutes = true }, ::closeMenu)
                        }
                    }
                },
            )
        },
        snackbarHost = { snackbarHostState?.let { SnackbarHost(it) } },
    ) { innerPadding ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // The Scaffold's own measure of the bar band (status inset + bar height):
            // the scrolling column starts below it, while the recorded backdrop and
            // the full-bleed aurora still extend underneath the transparent bar.
            recomposeProbe("UpdatePageBody")
            val headerSpace = innerPadding.calculateTopPadding()
            val heroExpandedHeight = (maxHeight * .44f).coerceIn(250.dp, 430.dp)
            val pageSize = IntSize(constraints.maxWidth, constraints.maxHeight)
            // sync10：四个值由同一个展开进度插值（sync9 是四个同弹簧、同时起步的 animateDpAsState——线性弹簧下
            // 归一化轨迹与进度完全相同，含中途转向），以 lambda 交给布局 / 绘制阶段读取，动画中不重组。
            val heroHeight: () -> Dp = { lerp(HeroRestingHeight, heroExpandedHeight, expansion()) }
            val heroInset: () -> Dp = { lerp(16.dp, 0.dp, expansion()) }
            val heroRadius: () -> Dp = { lerp(28.dp, 0.dp, expansion()).coerceAtLeast(0.dp) }
            val heroShift: () -> Dp = { lerp(0.dp, (-16).dp, expansion()) }
            val blurHeightLimit = with(density) { maxHeight.roundToPx() }
            // Round 15: the floor must cover the footer's own composed height by
            // construction, not just when footerHeight has been measured. The
            // single-button footer (UpdateActions) composes to 93dp — 20dp top
            // pad + 48dp button + 25dp bottom pad — before any nav inset, but
            // the old 84dp floor sat BELOW that: in the frames where the
            // measured height was still 0/stale (footer just appeared, branch
            // changed), the guaranteed clearance was 84+14=98dp against a 93dp
            // footer plus its full-height gradient scrim, and the round-13
            // recording shows the scrim swallowing half the 开源信息 title with
            // the last section never fully clearing the footer even scrolled
            // to the bottom. Floor 100dp guarantees ≥114dp of bottom padding
            // for that footer; the measured height still wins when larger.
            // Footer style and behavior are untouched — padding only.
            val bottomSpace = if (showFooter) with(density) { footerHeight.toDp() }.coerceAtLeast(100.dp)
                else bottomInsets.asPaddingValues().calculateBottomPadding()

            // The page backdrop records from the first frame, not only once the page is
            // scrolled or the menu opens: the toolbar glow and the menu's popup blur both
            // sample it, and a layer that starts recording late shows an empty first frame.
            Box(Modifier.fillMaxSize().onPlaced { pageCoords[0] = it }.then(if (page != null) Modifier.layerBackdrop(page) else Modifier)) {
                // Round 24: once the video has played out at full screen (phase 3), its last
                // frame takes over as the page's static full-bleed background — the same
                // crop the card's video layer ends on, so the handover is invisible. It also
                // feeds the frosted changelog card's view blur. Kept composed (alpha 0) so the
                // switch never waits on a decode.
                // sync16 顶栏灰带的根因：页面底色（Scaffold containerColor 与 backdrop 的清屏色）是浅色 backgroundWithCard。
                // 展开且滚动后，滚动列的 COUI fading edge（DstIn）把卡片视频层在顶栏下淡成透明，露出的是这层浅色底——
                // 屏幕上和顶栏模糊采样到的都是浅灰，于是深色页顶部出现一条灰白带，模糊的 24dp 延伸带下沿与真实内容
                // 对不上成了一道硬边；整页拖动的回弹（COUI overScrollVertical 平移内容）露出的底部白边也是它。
                // 改法：页面最底层画一层随展开进度从 backgroundWithCard 过渡到夜色的底（只在绘制阶段读进度），
                // 它在 layerBackdrop 里被录制，所以屏幕和模糊看到的是同一个颜色：淡出处是夜色，没有灰带、没有硬边。
                Spacer(Modifier.fillMaxSize().drawBehind {
                    drawRect(androidx.compose.ui.graphics.lerp(colors.backgroundWithCard, UpdateNight, UpdateExpansion.barProgress(expansion())))
                })
                val fullBleedStill by fullBleedStillState
                Image(
                    lastFrame, contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(if (fullBleedStill) 1f else 0f)
                        .then(if (artwork != null && fullBleedStill) Modifier.layerBackdrop(artwork) else Modifier),
                )
                // sync8 问题 1/6：展开 / 收起进行中（含中途被打断转向）页面不接收拖动、不回弹、不带动顶栏折叠——
                // 全屏视频层的位置是按“页面不动”算的。sync9：只看是否停在目标端（UpdateExpansion.scrollEnabled）。
                // sync8 问题 2/3：夜色展开态下，内容滚到顶栏下沿时按 COUI 滚动视图的 fading edge 淡出
                // （照 coui-ui layout/DialogScrollFadingEdge.kt：DstIn 渐隐，长度随已滚距离增长，32dp 同 FullPageStatement）。
                Column(
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxSize().windowInsetsPadding(horizontalInsets)
                        .then(if (fadeEdge) Modifier.barFadingEdge(scroll, { headerSpace.toPx() }, 32.dp) else Modifier)
                        // The nested-scroll variant also receives drags when the page fits entirely.
                        .then(if (scrollEnabled) Modifier.nestedScroll(scrollBehavior.nestedScrollConnection) else Modifier)
                        .couiVerticalScroll(scroll, enabled = scrollEnabled)
                        .padding(top = headerSpace, bottom = bottomSpace + 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // sync9：卡片、资料区、更新面板叠在同一个 Box 里，各自钉在自己的最终位置（静态 padding，不随动画重排）：
                    // 资料区在收起态卡片（300dp）之下，面板在展开态卡片（heroExpandedHeight）之下。卡片长大 / 缩回时，
                    // 两块内容原地交叉淡变，没有位移飞入（需求 4），也不用等对方结束（需求 1/3）。
                    // 绘制顺序即层级：资料区在卡片之下（卡片放大时盖住正在淡出的资料区——sync8 问题 5 的底层重影不会回来），
                    // 面板在卡片之上（它本来就压住卡片底边 16dp）。
                    // d13（用户截图「关于软件 布局有点不太合理」）：叠幕没有更新渠道——不画 d 轮次 hero 卡、孤立的「软件版本」行与
                    // 底部重复的 logo 区；整页就是 COUI 关于页结构：顶部 AppInfoPreference（logo + 名称 + 版本一处）+ 分组列表。
                    // d14：叠幕的「关于软件」仍是 d13 这一页；独立的「软件更新」页（设置首页入口）走下面 d12 原样的更新卡。
                    if (BuildConfig.DIEMU_BRAND && state.aboutOnly) {
                        AboutSoftwareSection(Modifier.widthIn(max = UpdateWidth).fillMaxWidth())
                    } else
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        // sync10：两块内容都常驻组合（sync9 用 AnimatedVisibility，每次翻转都要现组合 / 销毁整块面板，
                        // 翻转那一帧主线程卡 100–150ms，就是快速连点时的停帧）。淡入淡出仍是 fadeIn()/fadeOut() 的库默认
                        // 弹簧 spring(stiffness = StiffnessMediumLow)，只是在图层阶段读透明度；隐藏态不接收点按、不进无障碍树，
                        // 淡完后不占高度。
                        val restShown = UpdateExpansion.restVisible(expandedTarget) || backGesture.active
                        val panelShown = UpdateExpansion.panelVisible(expandedTarget)
                        val restAlpha = animateFloatAsState(if (restShown) 1f else 0f, CrossfadeSpring, label = "update rest alpha")
                        val panelAlpha = animateFloatAsState(if (panelShown) 1f else 0f, CrossfadeSpring, label = "update panel alpha")
                        Column(
                            Modifier.padding(top = HeroTopPadding + HeroRestingHeight)
                                // 全屏定格图接管时卡片视频层隐藏，资料区（画在卡片之下）此时必须已不可见。
                                .crossfadeLayer(restShown) { if (fullBleedStillState.value) 0f else restAlpha.value },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            // d14：叠幕「软件更新」页主体只有更新卡（关于内容在「关于软件」），只保留出错时的错误卡。
                            if (!BuildConfig.DIEMU_BRAND) UpdateStateOneDetails(state, target, phase, readOnlyRelease, model)
                            if (!BuildConfig.DIEMU_BRAND) Box(
                                Modifier.fillMaxWidth().padding(top = 26.dp),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                AboutSoftwareSection(Modifier.widthIn(max = UpdateWidth).fillMaxWidth())
                            }
                        }
                        UpdateHeroCard(
                            state, target, phase, expansion, heroHeight, heroInset, heroRadius, heroShift,
                            heroVideo, firstFrame, lastFrame, active,
                            { pageCoords[0] }, pageSize,
                            // 放置阶段读取滚动与顶栏偏移：任何一个变了，全屏视频层都重新对齐到整页。
                            { scroll.value; scrollBehavior.state.heightOffset; scrollBehavior.state.displayedHeightOffset },
                            model::checkForUpdates, { if (UpdateExpansion.onCardTap(expandedTarget, state.checking) == true) expandRequested = true },
                            fullBleedStill = fullBleedStill,
                            heroClip = heroClip,
                        )
                        Box(
                            Modifier.padding(top = HeroTopPadding + heroExpandedHeight)
                                .crossfadeLayer(panelShown) { panelAlpha.value }
                                // sync10（sync8 问题 5 复发的修法）：面板画在卡片之上，但只画在卡片视频层当前的圆角矩形之内——
                                // 卡片缩小时面板跟着被裁小，资料区（画在卡片之下、被不透明的视频层盖住）只会出现在卡片之外，
                                // 任何时刻两层文字都不会叠在一起；展开起步时面板也透不出底下的资料区。
                                .clipToHeroMedia(heroClip, panelClipSelf, heroRadius, expansion) { clipActiveState.value },
                        ) {
                            Box(Modifier.offset(y = (-16).dp)) {
                                UpdateInfoPanel(
                                    state, displayedRelease, sections, model, artwork, blurHeightLimit, upToDate,
                                    // 视频还在播时 TextureView 录不进背景层，面板先用夜色半透明底；定格图接管后再淡到毛玻璃。
                                    blurReady = fullBleedStill,
                                )
                            }
                        }
                    }
                }
            }

            // 只因“展开”才出现的底部按钮（找到新版 / 已是最新）同样只画在卡片视频层之内，收起时不会压在资料区文字上；
            // 出错、下载中、已下载、需授权这些与展开无关的底栏照旧整条显示。
            val persistentFooter = state.error != null || state.downloading || state.downloadedFile != null || state.installPermissionRequired
            AnimatedVisibility(
                visible = showFooter,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .clipToHeroMedia(heroClip, footerClipSelf, heroRadius, expansion) { !persistentFooter && clipActiveState.value },
                // sync9 需求 4：底部按钮也原位淡入，不再从底边滑上来（COUI 示例同类写法：fadeIn() / fadeOut()）。
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                UpdateActions(
                    state, model, activity, previewNewer,
                    Modifier.onSizeChanged { footerHeight = it.height }
                        .windowInsetsPadding(bottomInsets.only(WindowInsetsSides.Bottom))
                        .windowInsetsPadding(horizontalInsets),
                )
            }
        }
    }
}

/**
 * The hero number is the app's own base version, derived from the version name it is
 * given: "0.8.7-COUI-ui-preview.7" -> "0.8.7". Callers pass the installed build's
 * [BuildConfig.VERSION_NAME] or the manifest's version name; the page never carries a
 * version number of its own, so the next real release morphs to whatever it is.
 */
internal fun updateHeroVersion(versionName: String = BuildConfig.VERSION_NAME): String =
    // d11：叠幕不再显示红果的「0.9.3」——大号版本用叠幕自己的预览轮次（versionName 末段，如 d11）。
    if (!BuildConfig.HONGGUO_UPDATES && versionName == BuildConfig.VERSION_NAME) versionName.substringAfterLast('-')
    else versionName.takeWhile { it.isDigit() || it == '.' }.trimEnd('.').ifEmpty { versionName }

@Composable
private fun UpdateHeroCard(
    state: UpdateUiState,
    target: AppUpdate?,
    phase: Int,
    // sync10：以下五个都是 lambda，只在布局 / 图层 / 绘制阶段读取，展开动画的每一帧不重组这张卡。
    expansion: () -> Float,
    height: () -> Dp,
    inset: () -> Dp,
    radius: () -> Dp,
    shift: () -> Dp,
    video: HeroVideoState,
    firstFrame: Painter,
    lastFrame: Painter,
    pageActive: Boolean,
    pageCoords: () -> LayoutCoordinates?,
    pageSize: IntSize,
    trackPagePosition: () -> Unit,
    onCheck: () -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    fullBleedStill: Boolean = false,
    heroClip: HeroMediaClip? = null,
) {
    // The morph's two ends are both data: the installed version while State 1 rests, the
    // found release's version from phase 1 on — flipped inside the still-inset card.
    recomposeProbe("UpdateHeroCard")
    val heroVersion = if (phase >= 1 && target != null) updateHeroVersion(target.versionName) else updateHeroVersion()
    val treatment = animateFloatAsState(
        if (phase >= 1) 1f else 0f,
        AppMotion.springSpec(), label = "update artwork treatment",
    )
    // sync10：数字颜色 / 字号的动画只让 HeroDigits 这一小块重组（sync9 在本函数体里读，整张卡逐帧重组）。
    val digitColor = animateColorAsState(
        if (phase >= 1) Color.White else UpdateDigitWarm,
        tween(460, easing = COUIEaseEasing), label = "update digit color",
    )
    val digitSize = animateFloatAsState(
        if (phase >= 2) 56f else 64f,
        AppMotion.springSpec(), label = "update digit size",
    )
    // In State 1 the inset card is the page's check-for-updates surface: tapping it
    // runs the same check as the menu's 重新检查更新 item, with COUI haptic feedback.
    // Round 24: once a release is found the card rests (phase 1) and a tap opens the
    // full-screen presentation instead — never on its own. While checking, or once the
    // card has started expanding, it is inert.
    // sync8（需求 C）：已是最新版本时点卡片同样一镜到底展开（当前版本 + 本版说明）；检查失败时点卡片仍是重试。
    // 状态胶囊保持原来的“点按重新检查”，两个入口各司其职。
    val cardAction: (() -> Unit)? = when {
        state.checking -> null
        phase == 0 && state.error != null -> onCheck
        phase == 0 -> onExpand
        phase == 1 && target != null -> onExpand
        else -> null
    }
    val pillAction: (() -> Unit)? = when {
        state.checking -> null
        phase == 0 -> onCheck
        else -> cardAction
    }
    val haptic = rememberThrottledCouiHaptic()
    val pressSource = remember { MutableInteractionSource() }
    val pressed by pressSource.collectIsPressedAsState()
    // The press response is motion, never a flash: the whole card settles a breath
    // smaller on a spring, and the aurora's light swells once under the finger and
    // dies back down on the bloom layer below. (Round 4's flat white wash at 0.14
    // alpha read as a cheap blink; nothing in this path paints a flat overlay.)
    // COUI 第二十二轮：按压下沉不再自写 animateFloatAsState，直接用 COUI 的 SinkFeedback 指示（同一 spring(0.8, 600)，
    // 下沉深度保持原来的 0.985，见下方 clickable）；缩放在放置层里读取，按压过程不触发重组。
    val pressBloom by animateFloatAsState(
        if (pressed) 1f else 0f,
        // 光晕弹簧改写成 COUI 弹簧参数（response 0.45 / bounce 0.4，≈ 原 dampingRatio 0.58、StiffnessLow 的手感）。
        couiSpring(response = .45f, bounce = .4f), label = "update hero press bloom",
    )
    // The video layer follows the card's press sink (SinkFeedback's own spring(0.8, 600) and
    // depth), since it now sits behind the card instead of inside its scaled clip.
    val mediaSink by animateFloatAsState(if (pressed) .985f else 1f, spring(.8f, 600f), label = "update hero media sink")
    Box(
        modifier.widthIn(max = UpdateWidth).fillMaxWidth().horizontalInset(inset).padding(top = HeroTopPadding),
    ) {
        // Round 24: the card's picture is the hero video. It is laid out as a sibling BEHIND
        // the card (outside the card's clip) so that, when the card is tapped, the very same
        // TextureView simply grows from the card's bounds to the whole page — no second
        // player, no new Surface, no jump back to the first frame.
        HeroMedia(
            video = video,
            firstFrame = firstFrame,
            lastFrame = lastFrame,
            canPlay = pageActive,
            // sync9：展开到位且视频播完时，页面的全屏定格图已接管（UpdateExpansion.fullBleedStill）。
            hidden = fullBleedStill,
            modifier = Modifier
                .heroMediaBounds(height, expansion, pageCoords, pageSize, trackPagePosition)
                // 面板 / 底栏按这个矩形裁切（见 clipToHeroMedia）。
                .then(if (heroClip != null) Modifier.onPlaced { heroClip.media = it } else Modifier)
                .graphicsLayer {
                    scaleX = mediaSink
                    scaleY = mediaSink
                    shape = RoundedCornerShape(radius())
                    clip = true
                },
        )
        Box(
            Modifier.fillMaxWidth().animatedHeight(height)
                // clickable 放在 clip 之前：SinkFeedback 缩放的是它之后的整张卡（含圆角裁剪），与原 graphicsLayer 位置一致。
                .clickable(
                    interactionSource = pressSource,
                    indication = HeroSinkFeedback,
                    role = Role.Button,
                    enabled = cardAction != null,
                ) {
                    haptic(CouiHapticEffect.Switch)
                    cardAction?.invoke()
                }
                .graphicsLayer {
                    shape = RoundedCornerShape(radius())
                    clip = true
                },
        ) {
            // Readability washes over the video: the installed version's warm wash at the
            // top crossfades into the found release's night wash at the bottom (behind the
            // digits and the pill). Both fade out as the card reaches full screen.
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = 1f - expansion() }.drawBehind {
                    drawRect(Brush.verticalGradient(
                        listOf(UpdateDigitWarm.copy(alpha = .16f * (1f - treatment.value)), Color.Transparent),
                    ))
                },
            )
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = 1f - expansion() }.drawBehind {
                    drawRect(Brush.verticalGradient(
                        listOf(Color.Transparent, UpdateNight.copy(alpha = .34f * treatment.value)),
                    ))
                },
            )
            // The press bloom: a warm swell of light that grows out of the artwork
            // while the finger is down and settles back as it lifts — the second
            // half of the press response, paired with the card's spring scale. The
            // bloom value is read only inside the graphicsLayer block (layer phase),
            // so the press animation never recomposes the card.
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    alpha = (1f - expansion()) * pressBloom
                    val swell = 1f + .18f * pressBloom
                    scaleX = swell
                    scaleY = swell
                }.background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, UpdateDigitWarm.copy(alpha = .30f), Color.Transparent),
                    ),
                ),
            )
            HeroDigits(
                heroVersion, digitSize, digitColor,
                Modifier.fillMaxSize().offset { IntOffset(0, shift().roundToPx()) },
            )
            AnimatedVisibility(
                visible = phase <= 1,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
                enter = fadeIn(tween(200, easing = COUIEaseEasing)), exit = fadeOut(tween(180, easing = COUIEaseEasing)),
            ) {
                // The pill is its own component with its own tap target (see
                // UpdateStatusPill): it acts on the state it displays, and its
                // taps are consumed there, never reaching the card's tap-to-check
                // underneath. The action follows the displayed state: a found
                // release starts the download flow (the same call the State 2
                // bottom button makes); every other resting state re-checks;
                // while checking, or once the morph has started, it is inert.
                // Round 24: the pill acts like the card (check, or open the found release).
                // The picture under it is now a TextureView, which a Compose backdrop
                // recording cannot sample, so the pill runs COUI's own non-blur
                // transparent fill instead of the backdrop glass (provider cleared
                // explicitly so no outer recording is picked up).
                CompositionLocalProvider(LocalMaterialBackdrop provides null) {
                    UpdateStatusPill(state, target != null, pillAction)
                }
            }
        }
    }
}

internal enum class HeroVideoStatus { Waiting, Playing, Done }

/**
 * Round 24: the update card's hero video, played once per visit to the page. [status] goes
 * Waiting → Playing → Done and never back; Done covers played out, paused / left mid-play,
 * and failed — every one of them rests on the last frame.
 */
@Stable
internal class HeroVideoState {
    var status by mutableStateOf(HeroVideoStatus.Waiting)
    /** True from the player's first rendered frame (MEDIA_INFO_VIDEO_RENDERING_START). */
    var renderingStarted by mutableStateOf(false)

    fun finish() {
        status = HeroVideoStatus.Done
    }
}

/**
 * Sizes and places the hero media between the card's own bounds (expansion 0) and the whole
 * page (expansion 1). The node itself still reports the card's size to the column, so
 * nothing around the card moves; the child is measured larger and placed back by the card's
 * offset inside the page, read from the placement scope's coordinates.
 */
private fun Modifier.heroMediaBounds(
    cardHeight: () -> Dp,
    expansion: () -> Float,
    pageCoords: () -> LayoutCoordinates?,
    pageSize: IntSize,
    trackPagePosition: () -> Unit,
): Modifier = layout { measurable, constraints ->
    val cardW = constraints.maxWidth
    val cardH = cardHeight().roundToPx()
    val e = expansion().coerceIn(0f, 1f)
    val w = (cardW + (pageSize.width - cardW) * e).roundToInt().coerceAtLeast(1)
    val h = (cardH + (pageSize.height - cardH) * e).roundToInt().coerceAtLeast(1)
    val placeable = measurable.measure(Constraints.fixed(w, h))
    layout(cardW, cardH) {
        // sync8 问题 1：只有祖先在动（大标题折叠改了顶部留白、页面滚动、回弹）时，这个放置块原本不会重跑，
        // 全屏视频层就停在旧位置、跟着内容走，底部露出黑带。在这里读取这些状态，让它们变化时重新放置。
        if (e > 0f) trackPagePosition()
        val page = pageCoords()
        val self = coordinates
        val origin = if (e > 0f && page != null && self != null && page.isAttached && self.isAttached) {
            page.localPositionOf(self, Offset.Zero)
        } else Offset.Zero
        placeable.place((-origin.x * e).roundToInt(), (-origin.y * e).roundToInt())
    }
}

/**
 * The hero picture: first frame until the video's first frame renders, the playing video,
 * then its last frame. Played muted, once, only while the page is active and RESUMED.
 */
@Composable
private fun HeroMedia(
    video: HeroVideoState,
    firstFrame: Painter,
    lastFrame: Painter,
    canPlay: Boolean,
    hidden: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier.alpha(if (hidden) 0f else 1f).background(UpdateNight)) {
        if (video.status != HeroVideoStatus.Done) {
            HeroVideoSurface(video, canPlay, Modifier.fillMaxSize())
            if (!video.renderingStarted) {
                Image(firstFrame, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        } else {
            Image(lastFrame, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun HeroVideoSurface(video: HeroVideoState, canPlay: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { owner, _ ->
            resumed = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var surface by remember { mutableStateOf<Surface?>(null) }
    val play = surface != null && resumed && canPlay && video.status != HeroVideoStatus.Done
    // One player for the whole visit. It is created when the surface, the RESUMED state and
    // the page's activity all line up, and released when any of them goes away: paused,
    // leaving the page or a lost surface all end the play on the last frame (no replay).
    DisposableEffect(play) {
        if (!play || video.status != HeroVideoStatus.Waiting) return@DisposableEffect onDispose { }
        val target = surface!!
        val player = MediaPlayer()
        var released = false
        fun release() {
            if (released) return
            released = true
            runCatching { player.release() }
        }
        try {
            context.resources.openRawResourceFd(R.raw.update_hero).use { afd ->
                player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            player.setSurface(target)
            player.setVolume(0f, 0f)
            player.isLooping = false
            player.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) video.renderingStarted = true
                false
            }
            player.setOnCompletionListener {
                video.finish()
                release()
            }
            player.setOnErrorListener { _, _, _ ->
                video.finish()
                release()
                true
            }
            player.setOnPreparedListener { if (!released) it.start() }
            video.status = HeroVideoStatus.Playing
            player.prepareAsync()
        } catch (_: Exception) {
            video.finish()
            release()
        }
        onDispose {
            if (video.status == HeroVideoStatus.Playing) video.finish()
            release()
        }
    }
    AndroidView(
        factory = { ctx ->
            TextureView(ctx).apply {
                isOpaque = false
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                        applyHeroCrop(this@apply, width, height)
                        surface = Surface(texture)
                    }

                    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
                        applyHeroCrop(this@apply, width, height)
                    }

                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                        surface?.release()
                        surface = null
                        return true
                    }

                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                }
            }
        },
        modifier = modifier,
    )
}

/** Centre-crop the square 1080² video into the view, matching ContentScale.Crop on the stills. */
private fun applyHeroCrop(view: TextureView, width: Int, height: Int) {
    if (width <= 0 || height <= 0) return
    val videoW = HeroVideoSize
    val videoH = HeroVideoSize
    val scale = max(width / videoW, height / videoH)
    val matrix = Matrix()
    matrix.setScale(videoW * scale / width, videoH * scale / height, width / 2f, height / 2f)
    view.setTransform(matrix)
}

private const val HeroVideoSize = 1080f

/**
 * The glass pill inside the hero card: checking, found, up-to-date — the State 1
 * status, and the page's single source of it (no second status line exists under
 * the card). The pill is COUI's own Button, built exactly like the COUI example
 * app's About hero action (a COUI button with the transparent factory over
 * artwork), and it is a two-layer glass capsule:
 *
 * - Base layer: the Button's backdrop blur. The caller provides a
 *   [LocalMaterialBackdrop] fed by a recording of the card's artwork stack
 *   alone, and the transparent preset (25px blur, overlay + luminosity tints)
 *   replaces the fill — the glass IS the picture beneath the pill, in the
 *   artwork's current Ken Burns frame, so the capsule looks carved into the
 *   artwork at rest, mid-scroll, mid-press and mid-morph. With no provider
 *   (blur off / no runtime shaders) the Button keeps the transparent factory's
 *   translucent white fill — COUI's own non-blur fallback.
 * - Sheen layer: the library material layer over the base — edge lighting and
 *   inner shadow, plus the touch spotlight that glows up under the finger,
 *   follows it while it drags across the pill, and spreads and fades as it
 *   lifts (the same `COUISpotLightEffect` the example's capsule runs).
 *
 * The pill has exactly ONE outline: the Button's own capsule. The pre-round-6
 * hand-rolled pill's border ring (`Modifier.border` with a RoundedCornerShape)
 * is deleted: it sat OUTSIDE the Button's touch-motion layer, so the Button's
 * capsule slid inside a static ring on every press/drag — the doubled border
 * at rest and the detached pale twin in the user's recording.
 *
 * It is its own tap target, separate from the card underneath: the Button's
 * click consumes the tap, so a press on the pill never falls through to the
 * card's tap-to-check. [onAction] is the primary action for the state the pill
 * displays (the caller maps: found → download, resting states → check), or
 * null while a check is running or the morph has started, when the pill is
 * disabled — the transparent factory's disabled colors equal its enabled ones,
 * so the inert pill looks exactly like the live one.
 */
@Composable
private fun UpdateStatusPill(state: UpdateUiState, hasTarget: Boolean, onAction: (() -> Unit)?) {
    val text = when {
        state.checking -> stringResource(R.string.update_detecting)
        hasTarget -> stringResource(R.string.update_found_tap)
        state.error != null -> stringResource(R.string.update_failed)
        state.publishedRelease != null -> stringResource(R.string.update_latest)
        else -> stringResource(R.string.update_not_checked)
    }
    val haptic = rememberThrottledCouiHaptic()
    Button(
        onClick = {
            haptic(CouiHapticEffect.Switch)
            onAction?.invoke()
        },
        enabled = onAction != null,
        minWidth = 0.dp,
        minHeight = 32.dp,
        cornerRadius = 16.dp,
        colors = ButtonDefaults.buttonColorsTransparent(),
        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (state.checking) {
                CircularProgressIndicator(
                    size = 13.dp, strokeWidth = 2.dp,
                    colors = ProgressIndicatorDefaults.loadingViewColors(foregroundColor = Color.White),
                )
            }
            AnimatedContent(
                targetState = text,
                transitionSpec = { fadeIn(tween(240, easing = COUIEaseEasing)) togetherWith fadeOut(tween(160, easing = COUIEaseEasing)) },
                label = "update pill text",
            ) { value ->
                Text(value, color = Color.White, style = COUITheme.textStyles.bodyS, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/**
 * 主卡上的版本号。COUI 第二十二轮：原来逐位自绘的「翻牌」（rotationX ±86°）+ 整体液态脉动（放大 + 模糊）
 * 换成 COUI 的 RollingNumber（相机连拍计数 RollingNumView 的移植：变化的数位 200ms 滚动、倾斜 45° 淡出淡入，
 * 每位等宽不跳宽）。版本号按「.」分段，每段一个 RollingNumber，点号是静态文字；段数变化（如 0.9 → 0.9.1）时
 * 新段直接出现。解析不出纯数字段（理论上 updateHeroVersion 已只留数字和点）时退回普通文字。
 */
@Composable
private fun MorphVersionText(version: String, fontSize: TextUnit, color: Color, modifier: Modifier = Modifier) {
    val style = COUITheme.textStyles.headlineL.copy(
        fontSize = fontSize, lineHeight = fontSize * 1.12f, fontWeight = FontWeight.Bold,
    )
    val segments = remember(version) { version.split('.').map { it.length to it.toIntOrNull() } }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (segments.any { it.second == null }) {
            Text(version, style = style, color = color, maxLines = 1)
        } else {
            segments.forEachIndexed { index, (digits, value) ->
                if (index > 0) Text(".", style = style, color = color)
                RollingNumber(value = value!!, rollOnesDigit = true, minDigits = digits, color = color, style = style)
            }
        }
    }
}

/** State 1's below-card block: the 软件版本 line, the status caption, and the error / read-only cards. */
@Composable
private fun UpdateStateOneDetails(
    state: UpdateUiState,
    target: AppUpdate?,
    phase: Int,
    readOnlyRelease: AppUpdate?,
    model: UpdateViewModel,
) {
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    // The full version string turns over in step with the digits (same tween family,
    // synchronized to the in-card morph): the installed build's string at rest, the
    // manifest's string once a release is found. No shortening — the full strings.
    val versionValue = if (phase >= 1 && target != null) target.versionName else BuildConfig.VERSION_NAME
    Column(
        Modifier.widthIn(max = UpdateWidth).fillMaxWidth().padding(horizontal = 30.dp, vertical = 18.dp),
    ) {
        Text(stringResource(R.string.update_software_version), style = styles.bodyS, color = colors.labelSecondary)
        AnimatedContent(
            targetState = versionValue,
            transitionSpec = {
                (fadeIn(tween(300, easing = COUIEaseEasing)) + slideInVertically(tween(300, easing = COUIMoveEaseEasing)) { it / 3 }) togetherWith
                    (fadeOut(tween(180, easing = COUIEaseEasing)) + slideOutVertically(tween(180, easing = COUIOutEaseEasing)) { -it / 3 })
            },
            label = "update version string",
        ) { value ->
            Text(
                value, Modifier.padding(top = 3.dp).testTag("update_version"),
                style = styles.bodyM, color = colors.labelPrimary,
            )
        }
        // No status line under the version string: the glass pill inside the hero
        // card is the single source of update status on this page (checking /
        // found / up-to-date / failed). This block used to repeat state.status
        // here, so the same state showed twice on one screen.
        if (state.error != null) {
            // The error card follows the page theme (round 10): it used to keep
            // its night styling unconditionally, which in the light theme put a
            // solid black block on State 1's plain background. The dark theme
            // keeps the night tint; the light theme gets the theme's card
            // surface with themed text and buttons. (The copy of this block in
            // State 2's panel floats over the aurora and stays night — see
            // UpdateInfoPanel, which passes dark = true explicitly.)
            val darkCard = colors.isDark
            AppearFade {
                Box(
                    Modifier.fillMaxWidth().padding(top = 16.dp).clip(UpdatePanelShape)
                        .background(if (darkCard) UpdatePanelTint else colors.cardBackground)
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                ) { UpdateError(state, model, dark = darkCard) }
            }
        } else if (readOnlyRelease != null && target == null) {
            Text(
                stringResource(R.string.update_published_version) + "：" + readOnlyRelease.versionName,
                Modifier.padding(top = 12.dp), style = styles.bodyS, color = colors.labelPrimary,
            )
            Text(
                stringResource(R.string.update_published_preview_notice, BuildConfig.VERSION_NAME),
                Modifier.padding(top = 6.dp), style = styles.description, color = colors.labelSecondary,
            )
        }
    }
}

@Composable
private fun UpdateInfoPanel(
    state: UpdateUiState,
    release: AppUpdate?,
    sections: List<ReleaseNoteSection>,
    model: UpdateViewModel,
    artwork: LayerBackdrop?,
    blurHeightLimit: Int,
    upToDate: Boolean = false,
    blurReady: Boolean = true,
) {
    var panelHeight by remember { mutableStateOf(0) }
    // A long changelog must not allocate a blur layer taller than the window.
    val canBlur = artwork != null && panelHeight in 1..blurHeightLimit
    // sync9：面板与全屏化同时出现，此时视频还在 TextureView 里播、录不进 artwork，毛玻璃没有可模糊的东西；
    // 先用与旧版无模糊回退相同的夜色半透明底，定格图接管后毛玻璃在其上淡入（同一 fadeSpec），模糊效果本身不变。
    val blurAlpha by animateFloatAsState(if (canBlur && blurReady) 1f else 0f, AppMotion.fadeSpec(), label = "update panel blur")
    val styles = COUITheme.textStyles
    Box(
        Modifier.widthIn(max = UpdateWidth).fillMaxWidth().padding(horizontal = 18.dp)
            .onSizeChanged { panelHeight = it.height }.clip(UpdatePanelShape),
    ) {
    Box(Modifier.matchParentSize().graphicsLayer { alpha = 1f - blurAlpha }.background(UpdatePanelTint.copy(alpha = .72f), UpdatePanelShape))
    if (canBlur && artwork != null) {
        Box(Modifier.matchParentSize().graphicsLayer { alpha = blurAlpha }.couiViewBlur(artwork, UpdatePanelBlur, UpdatePanelShape))
    }
    Column(
        Modifier.fillMaxWidth()
            .border(1.dp, Color.White.copy(alpha = .11f), UpdatePanelShape)
            .padding(horizontal = 18.dp, vertical = 18.dp),
    ) {
        Text(stringResource(if (upToDate || state.canInstallOfficialUpdates || release == null) R.string.update_software_version else R.string.update_published_version),
            style = styles.bodyL.copy(fontSize = 20.sp), color = Color.White,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
        val size = release?.sizeBytes?.takeIf { it > 0 }?.let(::updateSize)
        val versionLine = if (upToDate) BuildConfig.VERSION_NAME
            else listOfNotNull(release?.versionName ?: BuildConfig.VERSION_NAME, size).joinToString(" | ")
        AnimatedContent(
            targetState = versionLine,
            transitionSpec = {
                (fadeIn(tween(300, easing = COUIEaseEasing)) + slideInVertically(tween(300, easing = COUIMoveEaseEasing)) { it / 3 }) togetherWith
                    (fadeOut(tween(180, easing = COUIEaseEasing)) + slideOutVertically(tween(180, easing = COUIOutEaseEasing)) { -it / 3 })
            },
            label = "update panel version",
            modifier = Modifier.padding(top = 4.dp).testTag("update_version"),
        ) { value ->
            Text(value, style = styles.bodyS.copy(fontSize = 16.sp), color = Color.White.copy(alpha = .9f))
        }
        if (upToDate) {
            Text(stringResource(R.string.update_latest), modifier = Modifier.padding(top = 8.dp).testTag("update_up_to_date"),
                style = styles.description, color = Color.White.copy(alpha = .78f))
        } else if (!state.canInstallOfficialUpdates && release != null) {
            Text(stringResource(R.string.update_published_preview_notice, BuildConfig.VERSION_NAME),
                modifier = Modifier.padding(top = 8.dp), style = styles.description,
                color = Color.White.copy(alpha = .78f))
        }
        if (state.installPermissionRequired || state.downloadedFile != null || state.error != null) {
            Spacer(Modifier.height(14.dp))
            when {
                state.installPermissionRequired -> Text(stringResource(R.string.update_permission_hint), style = styles.bodyS, color = Color.White)
                state.error != null -> AppearFade { UpdateError(state, model, dark = true) }
                else -> Text(state.status, style = styles.bodyS, color = Color.White)
            }
        }
        if (release != null && sections.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = Color.White.copy(alpha = .12f))
            Text(
                stringResource(if (upToDate) R.string.update_current_notes else R.string.update_notes), style = styles.bodyL.copy(fontSize = 20.sp),
                color = Color.White, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 12.dp).semantics { heading() },
            )
            Column(
                Modifier.fillMaxWidth().padding(top = 6.dp).testTag("update_notes"),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                sections.forEachIndexed { index, section ->
                    UpdateNoteSection(section, initiallyExpanded = index == 0)
                }
            }
        }
    }
    }
}

/**
 * One changelog section in the reference's structure: a collapsible header (title +
 * chevron), a bold headline (the section's first line) and full body paragraphs. The
 * notes' own order is preserved, so a closing 注意事项 section stays last.
 */
@Composable
private fun UpdateNoteSection(section: ReleaseNoteSection, initiallyExpanded: Boolean) {
    val styles = COUITheme.textStyles
    var expanded by rememberSaveable(section.title, initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    Column(Modifier.fillMaxWidth()) {
        if (section.title != null) {
            val notesState = stringResource(if (expanded) R.string.update_expanded else R.string.update_collapsed)
            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    section.title, style = styles.bodyM.copy(fontSize = 17.sp),
                    color = Color.White, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                IconButton(
                    onClick = { expanded = !expanded }, modifier = Modifier.size(40.dp)
                        .semantics { stateDescription = notesState },
                    material = false,
                ) {
                    Box(Modifier.size(34.dp).background(Color.White.copy(alpha = .08f), CircleShape), contentAlignment = Alignment.Center) {
                        UpdateChevron(if (expanded) stringResource(R.string.update_collapse_notes) else stringResource(R.string.update_expand_notes), expanded)
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = section.title == null || expanded,
            // 动画第六轮：照 COUI ExpandableGroup 的展开/收起（coui-ui basic/ExpandableGroup.kt:197/252/258：
            // 400ms、MoveEase 0.3,0,0.1,1 = 公开的 COUIMoveEaseEasing）；淡化时长保留、曲线换 COUIEase。
            enter = expandVertically(tween(400, easing = COUIMoveEaseEasing)) + fadeIn(tween(180, easing = COUIEaseEasing)),
            exit = shrinkVertically(tween(400, easing = COUIMoveEaseEasing)) + fadeOut(tween(110, easing = COUIEaseEasing)),
        ) {
            Column(Modifier.padding(top = 4.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                section.blocks.forEachIndexed { index, block ->
                    when (block) {
                        // The notes' own first line keeps the headline treatment the
                        // plain-text format was designed around; in Markdown sections
                        // the first block is a bullet, so nothing changes there —
                        // emphasis inside Markdown comes from its **bold** runs.
                        is ReleaseNoteBlock.Paragraph -> Text(
                            annotatedNoteText(block.spans, headline = index == 0),
                            style = if (index == 0) styles.bodyM.copy(fontSize = 16.sp, lineHeight = 24.sp)
                                else styles.bodyS.copy(fontSize = 15.sp, lineHeight = 23.sp),
                            color = if (index == 0) Color.White else Color.White.copy(alpha = .86f),
                            fontWeight = if (index == 0) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        is ReleaseNoteBlock.Bullet -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("•", style = styles.bodyS.copy(fontSize = 15.sp, lineHeight = 23.sp),
                                color = Color.White.copy(alpha = .6f))
                            Text(
                                annotatedNoteText(block.spans, headline = false),
                                style = styles.bodyS.copy(fontSize = 15.sp, lineHeight = 23.sp),
                                color = Color.White.copy(alpha = .86f),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        ReleaseNoteBlock.Divider -> HorizontalDivider(
                            color = Color.White.copy(alpha = .12f),
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Builds the annotated string for one note block: bold runs (and a headline block's whole text) get the semibold span. */
private fun annotatedNoteText(spans: List<ReleaseNoteSpan>, headline: Boolean): AnnotatedString =
    buildAnnotatedString {
        spans.forEach { span ->
            if (span.bold || headline) {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(span.text) }
            } else {
                append(span.text)
            }
        }
    }

/** COUI ExpandableGroup 的箭头旋转曲线（coui-ui basic/ExpandableGroup.kt:261 `RotateEase`，库内 private）。 */
/** 更新页主卡的 COUI 按压下沉：库默认 spring(0.8, 600)，深度沿用原来的 0.985（大卡片沉 6% 太重）。 */
private val HeroSinkFeedback = SinkFeedback(sinkAmount = .985f)

private val CouiRotateEase = CubicBezierEasing(0.133f, 0f, 0.3f, 1f)

@Composable
private fun UpdateChevron(label: String, expanded: Boolean) {
    // 动画第六轮：照 COUI ExpandableGroup 箭头（basic/ExpandableGroup.kt:151/252/261：400ms、RotateEase 0.133,0,0.3,1；
    // 该曲线在库里是 private，这里按同值写出）。
    val rotation by animateFloatAsState(if (expanded) 0f else 180f, tween(400, easing = CouiRotateEase), label = "release notes chevron")
    Icon(
        COUIIcons.ExpandLess, contentDescription = label, tint = Color.White,
        modifier = Modifier.size(18.dp).rotate(rotation),
    )
}

@Composable
private fun UpdateMenu(
    state: UpdateUiState,
    model: UpdateViewModel,
    show: Boolean,
    routes: Boolean,
    onOpenRoutes: () -> Unit,
    onClose: () -> Unit,
) {
    val menuHaptics = rememberAppHaptics()
    // Dismissal follows the COUI demo / this app's account menu exactly: default
    // renderInRootScaffold (the popup registers in the root Scaffold's host) and
    // NO popupModifier. ListPopupLayout applies popupModifier to the popup's
    // full-screen outside-tap catcher Box before fillMaxSize, so the previous
    // widthIn(max = 260.dp) shrank the catcher to a 260dp strip — taps on the
    // right side of the screen, the ⋮ anchor included, never reached the dismiss
    // detector and the menu felt impossible to close. The menu's own width is
    // governed by minWidth and the layout's available-width measurement.
    OverlayListPopup(
        show = show, alignment = PopupPositionProvider.Align.End, onDismissRequest = onClose,
        minWidth = 176.dp,
    ) {
        // Content-switch transition (twelfth round): the main menu and the route
        // list used to swap instantly. The transition lives on this wrapper
        // OUTSIDE ListPopupColumn — animateContentSize springs the panel to the
        // new content size while the graphicsLayer replays a short fade plus a
        // directional slide (AppMotion.MenuSwapSlide) on every switch, forward
        // into the route list and mirrored on the way back. The rows inside the
        // column are untouched and stay its direct children; wrapping THEM was
        // the round-11 bug (see the note on the rows below). The popup's own
        // open/close animation is the library's — ListPopupLayout drives it
        // with its internal spring waves and this call site passes no
        // animation overrides, exactly like the account menu.
        val swapProgress = remember { Animatable(1f) }
        var swapArmed by remember { mutableStateOf(false) }
        val swapSign = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
        LaunchedEffect(routes) {
            if (!swapArmed) {
                // First composition is the opening itself; the library's enter
                // animation covers it, so only arm the swap transition here.
                swapArmed = true
                return@LaunchedEffect
            }
            swapProgress.snapTo(0f)
            swapProgress.animateTo(1f, AppMotion.springSpec())
        }
        Box(
            Modifier
                .animateContentSize(AppMotion.sizeSpring())
                .clipToBounds()
                .graphicsLayer {
                    val progress = swapProgress.value
                    alpha = 0.3f + 0.7f * progress.coerceIn(0f, 1f)
                    translationX = (1f - progress) * swapSign * (if (routes) 1f else -1f) *
                        AppMotion.MenuSwapSlide.toPx()
                },
        ) {
        ListPopupColumn {
            // The rows are the popup's own row component — DropdownImpl, the row
            // the COUI example app builds its ListPopupColumn menus from
            // (demo/menus/ListPopupDemo.kt, ListPopupRows) — not a hand-rolled
            // Surface row. Each DropdownImpl MUST stay a direct child of
            // ListPopupColumn: the column is a custom Layout whose measure
            // policy reads each direct child's PopupListItemParentData (the
            // parent data Modifier.popupListItem attaches inside DropdownImpl)
            // to build the gesture host's selectable-row table, and the
            // column's single pointer handler is the only path from a physical
            // tap to a row's onClick (the row's own semantics onClick serves
            // accessibility actions only). Any wrapper in between — this code
            // used to wrap every row in a Box carrying its test tag — leaves
            // the direct child's parent data null, so the row is registered as
            // a neutral band: it renders, but gets no press mask and taps on it
            // select nothing. That is the round-11 device bug: the text rows
            // were dead to touch while the switch row below, which carries its
            // own toggleable, kept working. DropdownImpl takes no modifier, so
            // the rows carry no test tags; tests address them by text + the
            // RadioButton role and click them with real touch input.
            if (routes) {
                val entries = UpdateSource.entries
                entries.forEachIndexed { index, source ->
                    DropdownImpl(
                        item = DropdownItem(text = source.label),
                        optionSize = entries.size,
                        isSelected = state.source == source,
                        index = index,
                        enabled = !state.downloading,
                        onSelectedIndexChange = {
                            menuHaptics(AppHaptic.Tap)
                            model.selectSource(source)
                            onClose()
                        },
                    )
                }
            } else {
                val menuActions = buildList {
                    if (!state.downloading) {
                        add(stringResource(R.string.update_routes) to { onOpenRoutes() })
                        if (!state.checking) {
                            add(stringResource(R.string.update_check) to {
                                onClose()
                                model.checkForUpdates()
                            })
                        }
                        if (!state.checking && state.update != null && state.downloadedFile == null) {
                            add(stringResource(R.string.update_background) to {
                                onClose()
                                model.downloadUpdateInBackground()
                            })
                        }
                    } else {
                        add(stringResource(R.string.update_background) to {
                            onClose()
                            model.minimizeToBackground()
                        })
                        add(stringResource(R.string.update_cancel) to {
                            onClose()
                            model.cancelDownload()
                        })
                    }
                }
                menuActions.forEachIndexed { index, (label, action) ->
                    DropdownImpl(
                        text = label,
                        optionSize = menuActions.size,
                        isSelected = false,
                        index = index,
                        onSelectedIndexChange = { menuHaptics(AppHaptic.Tap); action() },
                    )
                }
                // The automatic-checks row is a layout row, not a menu action:
                // DropdownItem has no trailing-control slot, and the control it
                // carries is COUI's own Switch.
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.update_automatic), Modifier.weight(1f), style = COUITheme.textStyles.bodyS)
                    Switch(state.automaticChecksEnabled, { menuHaptics(AppHaptic.Toggle); model.setAutomaticChecksEnabled(it) }, Modifier.testTag("settings_auto_update"))
                }
                // 上游 v0.9.3：参与 Beta 版本更新（检查更新时把预发布版也算进来）。
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("参与 Beta 版本更新", Modifier.weight(1f), style = COUITheme.textStyles.bodyS)
                    Switch(state.betaUpdatesEnabled, { menuHaptics(AppHaptic.Toggle); model.setBetaUpdatesEnabled(it) }, Modifier.testTag("settings_beta_updates"))
                }
            }
        }
        }
    }
}

@Composable
private fun UpdateError(state: UpdateUiState, model: UpdateViewModel, dark: Boolean = true) {
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    val message = state.error ?: return
    var showDetails by rememberSaveable(message) { mutableStateOf(false) }
    val fallback = UpdateSources.nextProxy(state.source)
    // Text colors are parameterized by the surface the block sits on (round 10):
    // white on the night surfaces (State 2's aurora panel, State 1 in dark
    // theme), theme labels on State 1's light card. Nothing here is hard-coded
    // white any more, so the light card never renders white-on-white.
    val titleColor = if (dark) Color.White else colors.labelPrimary
    val detailColor = if (dark) Color.White.copy(alpha = .85f) else colors.labelSecondary
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(state.status.ifBlank { stringResource(R.string.update_failed) }, style = styles.bodyS, color = titleColor)
        if (showDetails) Text(message, style = styles.bodyS, color = detailColor)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // The label is the user's chosen short form ("更新线路", round 10) so
            // it sits evenly next to 查看详情 instead of wrapping to two lines.
            // The behaviour is unchanged: selectSource switches the route and —
            // because an error state has no update yet — immediately re-runs
            // the check on the new route (see UpdateViewModel.selectSource);
            // with an update already found it retries the download instead.
            UpdateButton(stringResource(R.string.update_fallback), "update_switch_route", Modifier.weight(1f), primary = false, dark = dark) {
                model.selectSource(fallback)
                if (state.update != null) model.downloadUpdate()
            }
            UpdateButton(stringResource(if (showDetails) R.string.update_hide_details else R.string.update_view_details),
                "update_error_details", Modifier.weight(1f), primary = false, dark = dark) { showDetails = !showDetails }
        }
    }
}

@Composable
private fun UpdateActions(state: UpdateUiState, model: UpdateViewModel, activity: Activity, previewNewer: Boolean, modifier: Modifier) {
    Box(
        Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .91f))))
            .then(modifier),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = UpdateWidth).fillMaxWidth().padding(horizontal = 35.dp)
                .padding(top = 20.dp, bottom = 25.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 底部操作区按状态分支互换（下载按钮 ↔ 进度行 ↔ 安装/重试）：第十三轮起走
            // 共享状态切换规格——同档淡化 + 主弹簧尺寸过渡，不再整行硬换；分支与文案不变。
            AnimatedContent(
                targetState = when {
                    state.downloading -> 0
                    state.installPermissionRequired -> 1
                    state.downloadedFile != null -> 2
                    state.error != null -> 3
                    state.update != null -> 4
                    previewNewer -> 6
                    else -> 5
                },
                transitionSpec = {
                    fadeIn(AppMotion.stateFadeSpec()) togetherWith fadeOut(AppMotion.stateFadeSpec()) using
                        SizeTransform(clip = false) { _, _ -> AppMotion.springSpec() }
                },
                label = "updateActions",
            ) { branch ->
                when (branch) {
                    0 -> UpdateDownloadActions(state, model)
                    1 -> UpdateButton(stringResource(R.string.update_allow_install), "update_permission") { model.openInstaller(activity) }
                    2 -> UpdateButton(stringResource(R.string.update_install), "update_install") { model.openInstaller(activity) }
                    3 -> UpdateButton(stringResource(if (state.update != null) R.string.update_redownload else R.string.update_retry), "update_retry") {
                        if (state.update != null) model.downloadUpdate() else model.checkForUpdates()
                    }
                    4 -> UpdateButton(stringResource(R.string.update_download_install), "update_download") {
                        model.downloadUpdate()
                    }
                    // sync8（需求 A）：预览包（.uipreview）发现更新的正式版时，原来 state.update 为空 → 底部按钮整块不出，
                    // 用户看到的就是“按钮没了”。现在照样给出 COUI 主按钮：打开 GitHub 发布页下载正式版，并写明会另装、不覆盖预览版。
                    6 -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.update_preview_install_hint), style = COUITheme.textStyles.description,
                            color = Color.White.copy(alpha = .78f), textAlign = TextAlign.Center)
                        UpdateButton(stringResource(R.string.update_open_release_page), "update_open_release") {
                            runCatching {
                                activity.startActivity(Intent(Intent.ACTION_VIEW,
                                    Uri.parse("https://github.com/${BuildConfig.UPDATE_REPOSITORY}/releases/latest")))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateDownloadActions(state: UpdateUiState, model: UpdateViewModel) {
    val styles = COUITheme.textStyles
    // 下载进度平滑（第十三轮）：网络分片回来的进度是跳格的，百分比文字、已下载大小
    // 与进度条共用同一份 AppMotion.progressSpec 补间值，读数与条长始终一致；
    // 进度未知（null）时维持原来的不确定态，不参与补间。
    val rawProgress = state.downloadProgress?.coerceIn(0f, 1f)
    val smoothProgress by animateFloatAsState(
        targetValue = rawProgress ?: 0f,
        animationSpec = AppMotion.progressSpec(),
        label = "downloadProgressSmooth",
    )
    val progress = if (rawProgress == null) null else smoothProgress.coerceIn(0f, 1f)
    val size = state.update?.sizeBytes?.takeIf { it > 0 }
    val progressLabel = if (progress == null) stringResource(R.string.update_downloading)
        else stringResource(R.string.update_downloading_percent, (progress * 100).toInt())
    val sizeLabel = if (size != null && progress != null) "${updateSize((size * progress).toLong())} / ${updateSize(size)}" else null
    Text(listOfNotNull(progressLabel, sizeLabel).joinToString(" · "), style = styles.bodyS, color = Color.White, textAlign = TextAlign.Center)
    LinearProgressIndicator(progress = progress, modifier = Modifier.fillMaxWidth().testTag("update_progress"))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        UpdateButton(stringResource(R.string.update_background), "update_background", Modifier.weight(1f), onClick = model::minimizeToBackground)
        UpdateButton(stringResource(R.string.update_cancel), "update_cancel", Modifier.weight(1f), primary = false, onClick = model::cancelDownload)
    }
}

@Composable
private fun UpdateButton(label: String, tag: String, modifier: Modifier = Modifier, primary: Boolean = true, dark: Boolean = true, onClick: () -> Unit) {
    // The capsule is COUI's own Button end to end (the library component for the
    // ColorOS control): the primary keeps the update page's blue through the primary
    // color factory, the secondary is COUI's transparent button — the variant COUI
    // defines for buttons laid over dark backdrops. The hand-painted gradient fill,
    // border and the material opt-out that used to fake the capsule are gone; the
    // COUI press scale / material layer now provide the press feedback.
    // On a light surface (dark = false, State 1's themed error card) the
    // transparent-over-dark variant would be invisible, so the secondary takes
    // the theme's neutral container fill and label color instead (round 10).
    val colors = COUITheme.colorScheme
    Button(
        onClick = onClick,
        minHeight = 48.dp,
        colors = if (primary) {
            // 第二十七轮：默认蓝时保持原来的更新按钮蓝；选了别的主题色就跟主题色走。
            ButtonDefaults.buttonColorsPrimary(color = if (LocalThemeAccent.current == null) UpdateButtonBlue else colors.primary, contentColor = Color.White)
        } else if (dark) {
            ButtonDefaults.buttonColorsTransparent()
        } else {
            ButtonDefaults.buttonColors(color = colors.container4, contentColor = colors.labelPrimary)
        },
        modifier = modifier.fillMaxWidth().testTag(tag),
    ) {
        Text(label, style = COUITheme.textStyles.bodyM.copy(fontSize = if (primary) 17.sp else 14.sp),
            color = if (primary || dark) Color.White else colors.labelPrimary,
            fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}

private fun updateSize(size: Long): String = when {
    size >= 1024L * 1024 * 1024 -> String.format(Locale.ROOT, "%.2f GB", size / (1024.0 * 1024 * 1024))
    size >= 1024L * 1024 -> String.format(Locale.ROOT, "%.1f MB", size / (1024.0 * 1024))
    else -> "${size / 1024} KB"
}

/**
 * sync8：顶栏下沿的滚动淡出，移植自 COUI 的 `dialogFadingEdges`（coui-ui layout/DialogScrollFadingEdge.kt，
 * 库内 internal）：DstIn 渐隐，淡出长度随已滚距离增长、滚满 [fadeLength] 才到全长；区别只在淡出边放在
 * 顶栏下沿（[edgePx]）而不是视口顶，边以上（钻到顶栏下的部分）完全隐去。
 */
private fun Modifier.barFadingEdge(scrollState: ScrollState, edgePx: Density.() -> Float, fadeLength: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fadePx = fadeLength.toPx()
        val length = fadePx * (scrollState.value / fadePx).coerceIn(0f, 1f)
        if (length <= 0f) return@drawWithContent
        val edge = edgePx()
        drawRect(Color.Transparent, size = Size(size.width, edge), blendMode = BlendMode.Clear)
        drawRect(
            brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = edge, endY = edge + length),
            topLeft = Offset(0f, edge),
            size = Size(size.width, length),
            blendMode = BlendMode.DstIn,
        )
    }

// ---------------------------------------------------------------------------------------------
// sync10：卡顿 / 双层文字 / 预测性返回的支撑代码
// ---------------------------------------------------------------------------------------------

/** 卡片里的版本数字与“红果独立版”：颜色 / 字号动画只让这一小块重组。 */
@Composable
private fun HeroDigits(
    version: String,
    size: androidx.compose.runtime.State<Float>,
    color: androidx.compose.runtime.State<Color>,
    modifier: Modifier,
) {
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val c = color.value
        // d14：叠幕的版本是「0.01 beta 2」这种带字母的全称，按数字版的 0.62 倍排一行，不撑出卡片。
        val scale = if (version.any { it.isLetter() }) .62f else 1f
        MorphVersionText(version, (size.value * scale).sp, c, Modifier.testTag("update_hero"))
        Text(
            stringResource(R.string.update_hero_app),
            style = COUITheme.textStyles.description.copy(fontSize = 12.sp, lineHeight = 16.sp),
            color = c.copy(alpha = .92f),
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** 卡片视频层的布局坐标（放置阶段写入，绘制阶段读取；不是状态，不触发重组）。 */
internal class HeroMediaClip {
    var media: LayoutCoordinates? = null
}

/**
 * 被裁切一方自己的布局坐标。必须 remember 在调用处：修饰符链在翻转时会重组重建，若坐标容器跟着重建，
 * 静止不动的面板不会再触发 onPlaced，容器一直为空，裁切就失效了（恰好是收起时）。
 */
internal class ClipSelf {
    var coords: LayoutCoordinates? = null
    val path = androidx.compose.ui.graphics.Path()
}

/** 预测性返回手势是否正在驱动展开进度；提交后的收起要用 COUI 的提交弹簧。 */
@Stable
internal class UpdateBackGesture {
    var active by mutableStateOf(false)
    var commitPending = false
}

/** fadeIn() / fadeOut() 的库默认动画参数（androidx.compose.animation EnterExitTransition.kt）。 */
private val CrossfadeSpring = spring<Float>(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow)

/** padding(horizontal = inset) 的布局阶段版本：inset 每帧变时只重新测量 / 放置，不重组。 */
private fun Modifier.horizontalInset(inset: () -> Dp): Modifier = layout { measurable, constraints ->
    val px = inset().roundToPx().coerceAtLeast(0)
    val placeable = measurable.measure(constraints.offset(horizontal = -2 * px))
    layout(constraints.constrainWidth(placeable.width + 2 * px), constraints.constrainHeight(placeable.height)) {
        placeable.place(px, 0)
    }
}

/** height(h) 的布局阶段版本。 */
private fun Modifier.animatedHeight(height: () -> Dp): Modifier = layout { measurable, constraints ->
    val h = constraints.constrainHeight(height().roundToPx().coerceAtLeast(0))
    val placeable = measurable.measure(constraints.copy(minHeight = h, maxHeight = h))
    layout(placeable.width, h) { placeable.place(0, 0) }
}

/**
 * 常驻组合的淡入淡出层：透明度在图层阶段读；[shown] 为假时不接收按下、不进无障碍树，
 * 淡到 0 后报告 0 高度（不撑大滚动范围）。拖动不拦截，页面照常可滚。
 */
private fun Modifier.crossfadeLayer(shown: Boolean, alpha: () -> Float): Modifier =
    (if (shown) this else this.clearAndSetSemantics { }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { if (it.changedToDown()) it.consume() }
            }
        }
    }).layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val h = if (!shown && alpha() <= 0f) 0 else placeable.height
        layout(placeable.width, h) { placeable.placeWithLayer(0, 0) { this.alpha = alpha() } }
    }

/**
 * 只在卡片视频层当前的圆角矩形之内绘制（[active] 为真时）。卡片矩形取自 [HeroMediaClip]，
 * 在绘制阶段换算到本节点坐标；读取 [expansion] 让动画的每一帧都重绘这一层（只重绘，不重组、不重排）。
 */
private fun Modifier.clipToHeroMedia(
    clip: HeroMediaClip,
    self: ClipSelf,
    radius: () -> Dp,
    expansion: () -> Float,
    active: () -> Boolean,
): Modifier {
    val path = self.path
    return onPlaced { self.coords = it }.drawWithContent {
        expansion()
        val media = clip.media
        val me = self.coords
        if (!active() || media == null || me == null || !media.isAttached || !me.isAttached) {
            drawContent()
            return@drawWithContent
        }
        val topLeft = me.localPositionOf(media, Offset.Zero)
        val r = radius().toPx().coerceAtLeast(0f)
        path.reset()
        path.addRoundRect(
            androidx.compose.ui.geometry.RoundRect(
                androidx.compose.ui.geometry.Rect(topLeft, Size(media.size.width.toFloat(), media.size.height.toFloat())),
                androidx.compose.ui.geometry.CornerRadius(r, r),
            ),
        )
        clipPath(path) { this@drawWithContent.drawContent() }
    }
}
