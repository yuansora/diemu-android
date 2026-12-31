package com.hongguo.android

import android.content.SharedPreferences
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hongguo.android.ui.coui.panelBlur
import io.github.suqi8.coui.kmp.basic.FullPageStatement
import io.github.suqi8.coui.kmp.basic.FullPageStatementDefaults
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.layout.GuideDialogPage
import io.github.suqi8.coui.kmp.overlay.OverlayGuideDialog
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/*
 * sync8 E：首次启动的新手引导（OverlayGuideDialog），照 COUI 2.3.0 示例 GuideDialogDemo.kt 接线，
 * 只在首次（或引导修订号升高后的首次）启动弹一次。rebrand1 起不再有首启声明弹窗；声明全文在
 * 「关于软件 → 使用帮助 → 用户声明」里用 FullPageStatement 整页查看（StatementCommon.kt 的链接写法）。
 */

/** 引导修订号：引导内容换代时 +1。 */
internal const val GUIDE_REVISION = 1

/**
 * rebrand1（用户 2026-12-27 拍板）：删掉首启用户声明弹窗，首启只剩新手引导。
 * 声明正文改放「关于软件 → 使用帮助 → 用户声明」（FullStatementPage）。
 * 老的 statement_revision_accepted 键不迁移也不再读。
 */
internal enum class OnboardingStep { GUIDE, DONE }

/** 纯逻辑：根据已持久化的修订号决定启动时该弹什么。 */
internal fun onboardingStep(seenGuide: Int): OnboardingStep =
    if (seenGuide < GUIDE_REVISION) OnboardingStep.GUIDE else OnboardingStep.DONE

internal interface OnboardingStore {
    var seenGuide: Int
}

/**
 * 与 [StartupLoginPreferences] 共用同一个 SharedPreferences 文件：启动时本来就要读它，
 * 不为声明/引导多一次磁盘读取，冷启动不受影响。
 */
internal class OnboardingPreferences(private val preferences: SharedPreferences) : OnboardingStore {
    override var seenGuide: Int
        get() = preferences.getInt(GUIDE_KEY, 0)
        set(value) { preferences.edit().putInt(GUIDE_KEY, value).apply() }

    companion object {
        const val GUIDE_KEY = "guide_revision_seen"
    }
}

/** 启动流程状态机：引导 → 完成。 */
internal class OnboardingFlow(private val store: OnboardingStore) {
    var step by mutableStateOf(onboardingStep(store.seenGuide))
        private set

    /** 看完或跳过都记为已看，不再弹。 */
    fun guideDone() {
        store.seenGuide = GUIDE_REVISION
        step = onboardingStep(store.seenGuide)
    }

    val active: Boolean get() = step != OnboardingStep.DONE
}

internal const val OPEN_SOURCE_URL = "https://github.com/NHXXHNWAN/hongguo-android-COUI"

internal object StatementCopy {
    val APP_NAME: String = BuildConfig.APP_DISPLAY_NAME
    val BODY: String =
        "${BuildConfig.APP_DISPLAY_NAME}是第三方开源客户端（GPL-3.0，基于 OOIUa/hongguo-android 修改），" +
            "非官方应用，与红果短剧平台及其运营方无关。" +
            "剧集、封面、评论等内容均来自平台公开接口，版权归原平台及权利人所有。" +
            "观看记录、收藏、下载等数据只保存在本机，开发者不收集任何数据；" +
            "只有你主动登录红果账号时，收藏与预约才会和该账号同步到平台。" +
            "加载与播放内容需要网络权限，检查更新会访问 GitHub。"
    const val LINK_LEAD = "开源地址："
    const val FULL_TITLE = "用户声明"
    const val FULL_CLOSE = "我知道了"
}

/** 引导四页：标题 ≤10 字、描述 ≤40 字，写清入口和操作（见单元测试）。 */
internal data class GuideCopy(val title: String, val description: String, val clip: String)

internal val GuidePagesCopy = listOf(
    GuideCopy("长按加速，左右调速", "播放时长按画面2倍速，按住左右滑换倍速；往下滑锁定，再下滑解除。", "guide_page_1"),
    GuideCopy("离线缓存，没网也能看", "播放页「更多」→离线缓存剧集，选集下载；在「我的→下载管理」离线看。", "guide_page_2"),
    GuideCopy("后台听剧，定时关闭", "播放页「更多」开后台播放，锁屏也能听；定时关闭可选播完本集或按时长。", "guide_page_3"),
    GuideCopy("弹幕开关和密度可调", "播放页「更多」→弹幕设置：开关弹幕，调密度、屏幕占比与不透明度。", "guide_page_4"),
)

/** 声明正文 + 可点的开源地址，链接样式照 StatementCommon.rememberAgreementLinks 用 FullPageStatementDefaults.linkStyles()。 */
@Composable
internal fun rememberStatementText(): AnnotatedString {
    val linkStyles = FullPageStatementDefaults.linkStyles()
    val uriHandler = LocalUriHandler.current
    val currentHandler by rememberUpdatedState(uriHandler)
    return remember(linkStyles) {
        buildAnnotatedString {
            append(StatementCopy.BODY)
            append(" ")
            append(StatementCopy.LINK_LEAD)
            withLink(LinkAnnotation.Clickable(tag = "open_source", styles = linkStyles) {
                runCatching { currentHandler.openUri(OPEN_SOURCE_URL) }
            }) {
                append(OPEN_SOURCE_URL.removePrefix("https://"))
            }
        }
    }
}

/**
 * 启动时的新手引导。放在 AppOverlayHost（根 Scaffold）里，覆盖登录页和主页；
 * 主页在下面照常加载。[ready] 为 false（叠幕开屏动画还没播完）时先不弹。
 */
@Composable
internal fun OnboardingHost(flow: OnboardingFlow, ready: Boolean = true) {
    val show = ready && flow.step == OnboardingStep.GUIDE
    var guideComposed by remember { mutableStateOf(show) }
    if (show) guideComposed = true
    // d21：引导结束后问一次要不要开「外文标题翻译」（ML Kit 本机翻译，默认关；设置里随时可改）。
    var offerTranslate by remember { mutableStateOf(false) }
    if (guideComposed) {
        AppGuideDialog(
            show = show,
            onDone = { flow.guideDone(); if (!DiemuPrefs.translate) offerTranslate = true },
            onDismissFinished = { if (!show) guideComposed = false },
        )
    }
    io.github.suqi8.coui.kmp.overlay.OverlayDialog(
        show = offerTranslate,
        title = "外文标题翻译成中文？",
        summary = "推荐里有些作品没有中文名。开启后用本机翻译显示中文标题和简介，首次需要下载英译中、日译中离线模型（每个约 30 MB，仅 Wi‑Fi）。之后可在「软件设置 → 外观 → 翻译」里改。",
        onDismissRequest = { offerTranslate = false },
        modifier = Modifier.testTag("translate_offer"),
    ) {
        io.github.suqi8.coui.kmp.layout.DialogButtonBar(
            negative = io.github.suqi8.coui.kmp.layout.DialogButtonBarAction("暂不") { offerTranslate = false },
            positive = io.github.suqi8.coui.kmp.layout.DialogButtonBarAction("开启") { DiemuPrefs.updateTranslate(true); offerTranslate = false },
        )
    }
}

/**
 * 新手引导，照 GuideDialogDemo.GuideDialog 的 Overlay 分支接线（dialog 模糊样式、materialStroke /
 * materialBlur 跟随模糊是否可用）。每页的图优先用循环动画 WebP（res/raw/guide_page_N.webp，用户录屏），
 * 素材不存在时用自绘动态插画（sync16，GuideIllustrationPainter）。
 */
@Composable
internal fun AppGuideDialog(show: Boolean, onDone: () -> Unit, onDismissFinished: (() -> Unit)? = null) {
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    // sync16：没有录屏素材时用自绘动态插画（GuideScenes / GuideIllustrationPainter）代替示例的色块。
    // 帧时钟只在对话框显示时走，插画在绘制阶段读它，不重组。
    val palette = GuidePalette.from(COUITheme.colorScheme)
    val clock = remember { mutableLongStateOf(0L) }
    LaunchedEffect(show) {
        if (!show) return@LaunchedEffect
        val start = withFrameMillis { it }
        while (true) withFrameMillis { clock.longValue = it - start }
    }
    val clips = GuidePagesCopy.mapIndexed { index, copy ->
        val fallback = remember(palette, index) { GuideIllustrationPainter(index, palette, clock) }
        rememberGuideClip(copy.clip, fallback)
    }
    // 只让屏幕上画着的那一页（翻页时最多两页）播放；离开视野、对话框关闭即停。
    LaunchedEffect(show, clips) {
        while (show) {
            val now = SystemClock.uptimeMillis()
            clips.forEach { (it as? GuideAnimationPainter)?.stopIfHidden(now) }
            delay(250)
        }
        clips.forEach { (it as? GuideAnimationPainter)?.stop() }
    }
    DisposableEffect(clips) { onDispose { clips.forEach { (it as? GuideAnimationPainter)?.stop() } } }
    // d14（用户截图：引导第 4/4 页「点击下一步无反应」）：COUI OverlayGuideDialog 的按钮文字只在「从倒数第二页出发、
    // 偏移 > 0」的滚动帧里切换，翻到最后一页那一帧 settledPage 已是末页、不再更新，按钮停在「下一步」，点它只会
    // animateScrollToPage(末页) 原地不动。这里用每页插画的绘制时间判断当前确实停在末页（倒数第二页已不在屏幕上），
    // 此时「下一步」等同「知道了」。
    val tracked = remember(clips) { clips.map(::GuideDrawTracker) }
    val pages = remember(tracked) {
        GuidePagesCopy.mapIndexed { index, copy ->
            GuideDialogPage(title = copy.title, description = copy.description, image = tracked[index], imageContentDescription = copy.title)
        }
    }
    val last = GuidePagesCopy.lastIndex
    val onNext: (Int) -> Unit = { target ->
        val now = SystemClock.uptimeMillis()
        if (target == last && last > 0 && now - tracked[last].lastDrawn < 200 && now - tracked[last - 1].lastDrawn > 200) onDone()
    }
    // d15（用户「最后一页按钮文字改为完成」）：停在末页时按钮写「完成」。COUI 只在翻页滚动帧里换按钮文字，翻到末页那一帧
    // 可能仍是 nextText，所以按插画绘制时间每 100ms 判断一次是否停在末页，nextText 跟着变；startText 也写「完成」。
    var onLast by remember { mutableStateOf(false) }
    LaunchedEffect(show, tracked) {
        while (show) {
            val now = SystemClock.uptimeMillis()
            onLast = last > 0 && now - tracked[last].lastDrawn < 200 && now - tracked[last - 1].lastDrawn > 200
            delay(100)
        }
        onLast = false
    }
    OverlayGuideDialog(
        show = show,
        pages = pages,
        onStart = onDone,
        modifier = Modifier.testTag("onboarding_guide"),
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        onSkip = onDone,
        onNext = onNext,
        onDismissRequest = onDone,
        skipText = "跳过",
        nextText = if (onLast) "完成" else "下一步",
        startText = "完成",
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        materialBlur = blur != null,
        onDismissFinished = onDismissFinished,
    )
}

/** d14：记录引导插画最后一次绘制的时间（判断对话框当前停在哪一页）。 */
internal class GuideDrawTracker(private val inner: Painter) : Painter() {
    var lastDrawn = 0L
        private set
    override val intrinsicSize get() = inner.intrinsicSize
    override fun androidx.compose.ui.graphics.drawscope.DrawScope.onDraw() {
        lastDrawn = SystemClock.uptimeMillis()
        with(inner) { draw(size) }
    }
}

/** 异步解码动画 WebP（只在引导打开时、在 IO 线程），解码前/缺素材时返回自绘插画。 */
@Composable
private fun rememberGuideClip(name: String, placeholder: Painter): Painter {
    val context = LocalContext.current
    val decoded by produceState<GuideAnimationPainter?>(null, name) {
        value = withContext(Dispatchers.IO) {
            @Suppress("DiscouragedApi")
            val id = context.resources.getIdentifier(name, "raw", context.packageName)
            if (id == 0) null else runCatching {
                (ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.resources, id)) as? AnimatedImageDrawable)
                    ?.let(::GuideAnimationPainter)
            }.getOrNull()
        }
    }
    return decoded ?: placeholder
}

/**
 * 把 [AnimatedImageDrawable] 包成 Compose [Painter]（DrawablePainter 式），使 COUI GuideDialogPage
 * 的 image 槽能放动画，版式与翻页动画仍是库原样。被画时开始播放，[stopIfHidden] 在一段时间没被画时停止。
 */
internal class GuideAnimationPainter(private val drawable: AnimatedImageDrawable) : Painter() {
    private var tick by mutableIntStateOf(0)
    private var lastDrawn = 0L
    private val handler = Handler(Looper.getMainLooper())

    init {
        drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
        drawable.callback = object : Drawable.Callback {
            override fun invalidateDrawable(who: Drawable) { tick++ }
            override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) { handler.postAtTime(what, `when`) }
            override fun unscheduleDrawable(who: Drawable, what: Runnable) { handler.removeCallbacks(what) }
        }
    }

    override val intrinsicSize: Size
        get() = Size(drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat())

    override fun DrawScope.onDraw() {
        tick // 订阅帧失效
        lastDrawn = SystemClock.uptimeMillis()
        if (!drawable.isRunning) drawable.start()
        drawable.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
        drawIntoCanvas { drawable.draw(it.nativeCanvas) }
    }

    fun stopIfHidden(now: Long) { if (drawable.isRunning && now - lastDrawn > 200) drawable.stop() }
    fun stop() { if (drawable.isRunning) drawable.stop() }
}

/** 「关于软件」里重新查看声明：COUI FullPageStatement 整页（示例 FullPageStatementDemo）。 */
@Composable
internal fun FullStatementPage(onClose: () -> Unit) {
    val content = rememberStatementText()
    Dialog(onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(COUITheme.colorScheme.backgroundWithCard)
            .windowInsetsPadding(WindowInsets.safeDrawing).testTag("about_full_statement")) {
            FullPageStatement(
                title = StatementCopy.FULL_TITLE,
                content = content,
                primaryButtonText = StatementCopy.FULL_CLOSE,
                onPrimaryButtonClick = onClose,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
