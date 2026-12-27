package com.hongguo.android

import android.graphics.BlurMaskFilter
import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.withFrameNanos
import kotlin.math.PI
import kotlin.math.exp

/**
 * 叠幕开屏动画（rebrand1，用户 2026-12-27 01:33 选定 splash3）：一比一还原
 * ~/workspace/repos/rebrand/splash3.html 的 draw()。所有曲线都是临界阻尼弹簧（无过冲），
 * 坐标沿用图标的 108 单位。红果桥接版不播（BuildConfig.LAUNCH_SPLASH=false）。
 */
internal object LaunchSplash {
    @Volatile private var consumed = false

    /** 只有冷启动后第一个 MainActivity 播；配置变更重建、从后台回来、同进程再次打开都不播。 */
    fun shouldPlay(savedInstanceState: Bundle?): Boolean {
        if (!BuildConfig.LAUNCH_SPLASH || consumed) return false
        consumed = true
        return savedInstanceState == null
    }
}

internal object SplashMotion {
    /** p(t)=1-(1+ωx)e^{-ωx}，ω=2π/response，x=t-delay；x≤0 时为 0。 */
    fun spring(t: Float, delay: Float, response: Float): Float {
        val x = t - delay
        if (x <= 0f) return 0f
        val w = 2f * PI.toFloat() / response
        return (1f - (1f + w * x) * exp(-w * x)).coerceIn(0f, 1f)
    }

    fun lerp(p: Float, a: Float, b: Float) = a + (b - a) * p

    /** 文字（最后一段）到 1.3s 时已 >0.99，视为播完。 */
    const val DURATION = 1.3f
    /** 播完后首页数据迟迟不来时，最多再等这么久就淡出（首页自己有加载态）。 */
    const val MAX_WAIT_AFTER = 1.5f
    /** 淡出：同一族临界阻尼弹簧。rebrand2 放慢（用户：开屏太快）。 */
    const val EXIT_RESPONSE = 0.5f
    /** rebrand2：整段按 1/PACE 放慢（1.3s → 约 2.1s），曲线形状不变。 */
    const val PACE = 0.62f
    /** rebrand2：成形后图标与「叠幕」静止停留这么久（真实秒）再淡出。 */
    const val HOLD = 0.45f
    /** rebrand2：冷启动头几帧常掉帧，跳过它们再起表，免得动画前半段被吞掉。 */
    const val WARMUP_FRAMES = 3

    /** SVG/CSS 的高斯 σ → Android 模糊半径（Skia：σ = 0.57735·r + 0.5）。 */
    fun sigmaToRadius(sigmaPx: Float): Float = if (sigmaPx <= 0.5f) 0f else (sigmaPx - 0.5f) / 0.57735f

    // 齿孔：splash3 里 for(y=19;y<=86;y+=9.6)，浮点累加到 86.2 越界，所以实际是 7 对。
    val HOLE_ROWS: List<Float> = buildList { var y = 19.0; while (y <= 86.0) { add(y.toFloat()); y += 9.6 } }
}

internal val SplashLightBackground = Color(0xFFF3F4F8)
internal val SplashDarkBackground = Color(0xFF111318)
private val SplashLightText = Color(0xFF2B2F3A)
private val SplashDarkText = Color(0xFFE7E9F0)

/**
 * 全屏开屏层，盖在主界面上面。[contentReady] 为 true（首页数据就绪或不在首页）且动画播完后淡出，
 * 淡出结束回调 [onFinished]。动画只在绘制阶段读时间，不触发重组，不阻塞主线程。
 */
@Composable
internal fun LaunchSplashOverlay(dark: Boolean, contentReady: Boolean, onFinished: () -> Unit) {
    val time = remember { mutableFloatStateOf(0f) }
    val exit = remember { mutableFloatStateOf(0f) }
    val ready by rememberUpdatedState(contentReady)
    val finish by rememberUpdatedState(onFinished)
    LaunchedEffect(Unit) {
        repeat(SplashMotion.WARMUP_FRAMES) { withFrameNanos { } }
        val start = withFrameNanos { it }
        val realDuration = SplashMotion.DURATION / SplashMotion.PACE + SplashMotion.HOLD
        var exitStart = -1f
        while (true) {
            val now = withFrameNanos { it }
            val real = (now - start) / 1e9f
            time.floatValue = (real * SplashMotion.PACE).coerceAtMost(SplashMotion.DURATION)
            if (exitStart < 0f && real >= realDuration &&
                (ready || real >= realDuration + SplashMotion.MAX_WAIT_AFTER)) exitStart = real
            if (exitStart >= 0f) {
                val p = SplashMotion.spring(real, exitStart, SplashMotion.EXIT_RESPONSE)
                exit.floatValue = p
                if (p >= 0.995f) break
            }
        }
        finish()
    }
    val background = if (dark) SplashDarkBackground else SplashLightBackground
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = 1f - exit.floatValue }
            .background(background)
            // 开屏期间吞掉触摸，免得点到下面正在加载的首页。
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }
            .testTag("launch_splash"),
        contentAlignment = Alignment.Center,
    ) {
        // splash3：390 宽的画面里图标 180。
        val iconSize = maxWidth * (180f / 390f)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            SplashIcon(iconSize) { time.floatValue }
            Spacer(Modifier.height(26.dp))
            val density = LocalDensity.current
            BasicText(
                text = "叠幕",
                style = TextStyle(fontSize = 22.sp, letterSpacing = 8.sp, fontWeight = FontWeight.Normal,
                    color = if (dark) SplashDarkText else SplashLightText),
                modifier = Modifier.graphicsLayer {
                    val nm = SplashMotion.spring(time.floatValue, 0.7f, 0.55f)
                    alpha = nm
                    translationY = (1f - nm) * 8.dp.toPx()
                    val r = SplashMotion.sigmaToRadius((1f - nm) * with(density) { 4.dp.toPx() })
                    renderEffect = if (r > 0f) BlurEffect(r, r) else null
                },
            )
        }
    }
}

@Composable
private fun SplashIcon(size: androidx.compose.ui.unit.Dp, time: () -> Float) {
    val density = LocalDensity.current
    val iconPx = with(density) { size.toPx() }
    val unit = iconPx / 108f
    // 底板模糊最大 σ=10 单位：外层画布四周留 30 单位，模糊不被层边界截断。
    val pad = 30f * unit
    val padDp = with(density) { pad.toDp() }
    // 雾底 + 两团 σ=12 的光晕是静态的：后台线程画一次成位图，每帧只贴图。
    val tileBitmap by produceState<ImageBitmap?>(null, iconPx) {
        value = withContext(Dispatchers.Default) { renderTile(iconPx.toInt().coerceAtLeast(1)) }
    }
    val framePaints = remember { FramePaints() }
    val glassPaints = remember { GlassPaints() }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            Modifier.requiredSize(size + padDp * 2)
                .graphicsLayer {
                    val tile = SplashMotion.spring(time(), 0f, 0.6f)
                    val s = SplashMotion.lerp(tile, 0.86f, 1f)
                    scaleX = s; scaleY = s
                    alpha = tile
                    val r = SplashMotion.sigmaToRadius((1f - tile) * 10f * unit)
                    renderEffect = if (r > 0f) BlurEffect(r, r) else null
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val t = time()
                translate(pad, pad) {
                    tileBitmap?.let { drawImage(it) }
                    clipTile(unit) { drawFrames(t, unit, framePaints) }
                }
            }
            Canvas(
                Modifier.fillMaxSize().graphicsLayer {
                    val g = SplashMotion.spring(time(), 0.22f, 0.6f)
                    alpha = g
                    translationY = (1f - g) * 8f * unit
                    val r = SplashMotion.sigmaToRadius((1f - g) * 6f * unit)
                    renderEffect = if (r > 0f) BlurEffect(r, r) else null
                },
            ) {
                val t = time()
                val g = SplashMotion.spring(t, 0.22f, 0.6f)
                translate(pad, pad) {
                    val c = Offset(54f * unit, 54f * unit)
                    rotate(-12f, c) { scale(SplashMotion.lerp(g, 0.94f, 1f), c) { drawGlass(t, unit, glassPaints) } }
                }
            }
        }
    }
}

private fun DrawScope.clipTile(unit: Float, block: DrawScope.() -> Unit) {
    drawIntoCanvas { canvas ->
        val nc = canvas.nativeCanvas
        val save = nc.save()
        val path = android.graphics.Path().apply {
            addRoundRect(RectF(0f, 0f, 108f * unit, 108f * unit), 27f * unit, 27f * unit, android.graphics.Path.Direction.CW)
        }
        nc.clipPath(path)
        block()
        nc.restoreToCount(save)
    }
}

/** 雾底（#EEF0F7→#E7E2EC 对角渐变）+ 左上蓝雾 / 右下桃雾（σ=12 单位），裁成 27/108 圆角。 */
private fun renderTile(px: Int): ImageBitmap {
    val u = px / 108f
    val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bitmap)
    val clip = android.graphics.Path().apply {
        addRoundRect(RectF(0f, 0f, px.toFloat(), px.toFloat()), 27f * u, 27f * u, android.graphics.Path.Direction.CW)
    }
    c.clipPath(clip)
    c.drawRect(0f, 0f, px.toFloat(), px.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, px.toFloat(), px.toFloat(), 0xFFEEF0F7.toInt(), 0xFFE7E2EC.toInt(), Shader.TileMode.CLAMP)
    })
    val blur = SplashMotion.sigmaToRadius(12f * u)
    fun blob(cx: Float, cy: Float, rx: Float, ry: Float, color: Int, opacity: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            alpha = (opacity * 255).toInt()
            if (blur > 0f) maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        }
        c.drawOval(RectF((cx - rx) * u, (cy - ry) * u, (cx + rx) * u, (cy + ry) * u), paint)
    }
    blob(18f, 16f, 44f, 32f, 0xFFC3CEFF.toInt(), 0.9f)
    blob(96f, 100f, 46f, 32f, 0xFFFFD2C0.toInt(), 0.8f)
    return bitmap.asImageBitmap()
}

private class FramePaints {
    val blue = Paint(Paint.ANTI_ALIAS_FLAG)
    val peach = Paint(Paint.ANTI_ALIAS_FLAG)
    var unit = -1f
    var lastBlur = -1f
    val matrix = Matrix()
}

/** objectBoundingBox 的径向渐变：圆心 (cx,cy)、半径 r 都按矩形宽高各自缩放（非方形时是椭圆）。 */
private fun boxRadial(paint: Paint, rect: RectF, cx: Float, cy: Float, r: Float, from: Int, to: Int, m: Matrix) {
    val gradient = RadialGradient(0f, 0f, 1f, from, to, Shader.TileMode.CLAMP)
    m.reset()
    m.setScale(r * rect.width(), r * rect.height())
    m.postTranslate(rect.left + cx * rect.width(), rect.top + cy * rect.height())
    gradient.setLocalMatrix(m)
    paint.shader = gradient
}

/** 两格光：-12° 坐标系里蓝从上方 10 单位、桃从下方 10 单位沿胶片方向靠拢；σ 8→2（终态保留 2 的虚光）。 */
private fun DrawScope.drawFrames(t: Float, u: Float, p: FramePaints) {
    val f = SplashMotion.spring(t, 0.12f, 0.65f)
    if (f <= 0f) return
    val blur = SplashMotion.sigmaToRadius((2f + (1f - f) * 6f) * u)
    if (blur != p.lastBlur) {
        val filter = if (blur > 0f) BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL) else null
        p.blue.maskFilter = filter; p.peach.maskFilter = filter
        p.lastBlur = blur
    }
    val blueRect = RectF(43.5f * u, (22f - (1f - f) * 10f) * u, (43.5f + 21f) * u, (22f - (1f - f) * 10f + 27f) * u)
    val peachRect = RectF(43.5f * u, (59f + (1f - f) * 10f) * u, (43.5f + 21f) * u, (59f + (1f - f) * 10f + 27f) * u)
    boxRadial(p.blue, blueRect, 0.45f, 0.4f, 0.7f, 0xFF9AABFF.toInt(), 0xFF5A70F0.toInt(), p.matrix)
    p.blue.alpha = (0.9f * f * 255).toInt()
    boxRadial(p.peach, peachRect, 0.5f, 0.45f, 0.7f, 0xFFFFD3BE.toInt(), 0xFFF59E86.toInt(), p.matrix)
    p.peach.alpha = (0.85f * f * 255).toInt()
    rotate(-12f, Offset(54f * u, 54f * u)) {
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRoundRect(blueRect, 4.5f * u, 4.5f * u, p.blue)
            canvas.nativeCanvas.drawRoundRect(peachRect, 4.5f * u, 4.5f * u, p.peach)
        }
    }
}

private class GlassPaints {
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = android.graphics.Color.WHITE }
    val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
    var unit = -1f
}

/** 玻璃胶片：白 .6→.2 对角渐变、0.85 白描边、齿孔每对 delay 0.45+k·0.03 / response 0.35 淡入到 0.92。 */
private fun DrawScope.drawGlass(t: Float, u: Float, p: GlassPaints) {
    if (p.unit != u) {
        p.fill.shader = LinearGradient(32f * u, 12f * u, 76f * u, 96f * u,
            android.graphics.Color.argb(153, 255, 255, 255), android.graphics.Color.argb(51, 255, 255, 255), Shader.TileMode.CLAMP)
        p.stroke.strokeWidth = 1f * u
        p.stroke.alpha = (0.85f * 255).toInt()
        p.unit = u
    }
    drawIntoCanvas { canvas ->
        val nc = canvas.nativeCanvas
        nc.drawRoundRect(RectF(32f * u, 12f * u, 76f * u, 96f * u), 9f * u, 9f * u, p.fill)
        nc.drawRoundRect(RectF(32.45f * u, 12.45f * u, 75.55f * u, 95.55f * u), 8.55f * u, 8.55f * u, p.stroke)
        SplashMotion.HOLE_ROWS.forEachIndexed { k, y ->
            val o = SplashMotion.spring(t, 0.45f + k * 0.03f, 0.35f)
            if (o <= 0f) return@forEachIndexed
            p.hole.alpha = (0.92f * o * 255).toInt()
            for (x in floatArrayOf(36.2f, 68.6f)) {
                nc.drawRoundRect(RectF(x * u, y * u, (x + 3.2f) * u, (y + 4.6f) * u), 1.1f * u, 1.1f * u, p.hole)
            }
        }
    }
}
