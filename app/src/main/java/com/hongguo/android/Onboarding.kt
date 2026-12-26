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
import io.github.suqi8.coui.kmp.layout.BottomSheetDefaults
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.layout.GuideDialogPage
import io.github.suqi8.coui.kmp.overlay.OverlayGuideDialog
import io.github.suqi8.coui.kmp.overlay.OverlayUserStatementDialog
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/*
 * sync8 E：首次启动的用户声明（OverlayUserStatementDialog）与新手引导（OverlayGuideDialog），
 * 照 COUI 2.3.0 示例 example/shared/.../demo/dialogs/StatementDialogDemo.kt、GuideDialogDemo.kt、
 * StatementCommon.kt 的写法接线。只在首次（或声明/引导修订号升高后的首次）启动弹一次。
 */

/** 声明修订号：文案实质变更时 +1，已同意旧版的用户会在升级后的首次启动再看一次。 */
internal const val STATEMENT_REVISION = 1

/** 引导修订号：引导内容换代时 +1。 */
internal const val GUIDE_REVISION = 1

internal enum class OnboardingStep { STATEMENT, GUIDE, DONE }

/** 纯逻辑：根据已持久化的修订号决定启动时该弹什么。 */
internal fun onboardingStep(acceptedStatement: Int, seenGuide: Int): OnboardingStep = when {
    acceptedStatement < STATEMENT_REVISION -> OnboardingStep.STATEMENT
    seenGuide < GUIDE_REVISION -> OnboardingStep.GUIDE
    else -> OnboardingStep.DONE
}

internal interface OnboardingStore {
    var acceptedStatement: Int
    var seenGuide: Int
}

/**
 * 与 [StartupLoginPreferences] 共用同一个 SharedPreferences 文件：启动时本来就要读它，
 * 不为声明/引导多一次磁盘读取，冷启动不受影响。
 */
internal class OnboardingPreferences(private val preferences: SharedPreferences) : OnboardingStore {
    override var acceptedStatement: Int
        get() = preferences.getInt(STATEMENT_KEY, 0)
        set(value) { preferences.edit().putInt(STATEMENT_KEY, value).putInt(STATEMENT_APP_KEY, BuildConfig.VERSION_CODE).apply() }
    override var seenGuide: Int
        get() = preferences.getInt(GUIDE_KEY, 0)
        set(value) { preferences.edit().putInt(GUIDE_KEY, value).apply() }

    companion object {
        const val STATEMENT_KEY = "statement_revision_accepted"
        const val STATEMENT_APP_KEY = "statement_accepted_version_code"
        const val GUIDE_KEY = "guide_revision_seen"
    }
}

/** 启动流程状态机：声明 → 引导 → 完成。 */
internal class OnboardingFlow(private val store: OnboardingStore) {
    var step by mutableStateOf(onboardingStep(store.acceptedStatement, store.seenGuide))
        private set

    fun agree() {
        store.acceptedStatement = STATEMENT_REVISION
        step = onboardingStep(store.acceptedStatement, store.seenGuide)
    }

    /** 看完或跳过都记为已看，不再弹。 */
    fun guideDone() {
        store.seenGuide = GUIDE_REVISION
        step = onboardingStep(store.acceptedStatement, store.seenGuide)
    }

    val active: Boolean get() = step != OnboardingStep.DONE
}

internal const val OPEN_SOURCE_URL = "https://github.com/NHXXHNWAN/hongguo-android-COUI"

internal object StatementCopy {
    const val WELCOME = "欢迎使用"
    const val APP_NAME = "红果独立版"
    const val APP_MESSAGE = "第三方开源短剧客户端"
    const val BODY =
        "红果独立版是第三方开源客户端（GPL-3.0，fork 自 OOIUa/hongguo-android），" +
            "非官方应用，与红果短剧平台及其运营方无关。" +
            "剧集、封面、评论等内容均来自平台公开接口，版权归原平台及权利人所有。" +
            "观看记录、收藏、下载等数据只保存在本机，开发者不收集任何数据；" +
            "只有你主动登录红果账号时，收藏与预约才会和该账号同步到平台。" +
            "加载与播放内容需要网络权限，检查更新会访问 GitHub。"
    const val LINK_LEAD = "开源地址："
    const val CONFIRM = "同意并继续"
    const val EXIT = "不同意"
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
 * 启动时的声明 + 引导。放在 AppOverlayHost（根 Scaffold）里，覆盖登录页和主页；
 * 主页在下面照常加载，不等声明，冷启动与起播不受影响。
 */
@Composable
internal fun OnboardingHost(flow: OnboardingFlow, onExit: () -> Unit) {
    // StatementDialogDemo：OverlayUserStatementDialog 用底部弹窗的 COUI 17 模糊样式。
    val sheetBlur = panelBlur(MaterialBlurDefaults::bottomSheet)
    val statementText = rememberStatementText()
    OverlayUserStatementDialog(
        show = flow.step == OnboardingStep.STATEMENT,
        onConfirm = flow::agree,
        onExit = onExit,
        modifier = Modifier.testTag("onboarding_statement"),
        backgroundModifier = sheetBlur?.backgroundModifier ?: Modifier,
        title = StatementCopy.WELCOME,
        appName = StatementCopy.APP_NAME,
        appMessage = StatementCopy.APP_MESSAGE,
        statement = statementText,
        confirmText = StatementCopy.CONFIRM,
        exitText = StatementCopy.EXIT,
        backgroundColor = sheetBlur?.backgroundColor ?: BottomSheetDefaults.backgroundColor(),
        // 返回键等同「不同意」：声明必须先同意才能使用。
        onDismissRequest = onExit,
        materialStroke = sheetBlur != null,
    )
    var guideComposed by remember { mutableStateOf(flow.step == OnboardingStep.GUIDE) }
    if (flow.step == OnboardingStep.GUIDE) guideComposed = true
    if (guideComposed) {
        AppGuideDialog(
            show = flow.step == OnboardingStep.GUIDE,
            onDone = flow::guideDone,
            onDismissFinished = { guideComposed = false },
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
    val pages = remember(clips) {
        GuidePagesCopy.mapIndexed { index, copy ->
            GuideDialogPage(title = copy.title, description = copy.description, image = clips[index], imageContentDescription = copy.title)
        }
    }
    OverlayGuideDialog(
        show = show,
        pages = pages,
        onStart = onDone,
        modifier = Modifier.testTag("onboarding_guide"),
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        onSkip = onDone,
        onDismissRequest = onDone,
        skipText = "跳过",
        nextText = "下一步",
        startText = "知道了",
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        materialBlur = blur != null,
        onDismissFinished = onDismissFinished,
    )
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
