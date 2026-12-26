package com.hongguo.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Process
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import coil.EventListener
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.ThemeController
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory

/**
 * sync17：详情页海报取色（思路借鉴 CovePlayer 的 artwork average color，Kotlin 自写）。
 *
 * 海报缩到 16×16，按 alpha 加权求平均色，作为 COUI `ThemeController(keyColor = …)` 的种子，
 * 由 COUI 自己的 colorsFromSeed（Monet TonalSpot / Spec2021）生成整套配色，只包住详情页子树。
 *
 * 不闪、不跳色的做法：取色全部在后台低优先级线程上、结果进进程级缓存；详情页在**第一次组合时**
 * 只读一次缓存——有就直接用这套配色出第一帧，没有就整页保持 App 主题色，这一次打开中途不换色
 * （COUI 的主题切换没有过渡动画，中途换会整页跳色）。为了让第一次打开就有色：
 *  - 图片加载监听 [PosterColorPrefetch]：Coil 每成功加载一张网络图，就在后台从 Coil 磁盘缓存里
 *    以缩采样解码一次算平均色（不碰硬件位图、不占 RenderThread、不影响列表滚动），所以卡片露出来时
 *    颜色基本就已经算好了；
 *  - 详情页没取到时补一次（[PosterColors.ensure]），供下次打开用。
 */
/**
 * sync17 一张海报取出的三种颜色：[average] 16×16 alpha 加权平均（ThemeController 种子）；[topMedian] 顶部约 15% 行、
 * 水平中间 50% 的中位色（决定状态栏图标深浅）；[bottomMedian] 下部约 28% 的中位色（大图接页面的过渡色）。
 * 中位色按亮度排序取中间那个像素，比平均值更不受字幕条、高光等少量极端像素影响。
 */
internal data class PosterPalette(val average: Int, val topMedian: Int, val bottomMedian: Int)

internal object PosterColors {
    private const val SampleSize = 16
    private val cache = object : LinkedHashMap<String, PosterPalette>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PosterPalette>?): Boolean = size > 400
    }
    private val pending = HashSet<String>()

    /** 后台单线程、THREAD_PRIORITY_BACKGROUND：取色永远不和主线程 / 渲染线程抢时间。 */
    private val worker = Executors.newSingleThreadExecutor(ThreadFactory { runnable ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            runnable.run()
        }, "poster-color").apply { isDaemon = true }
    })

    fun cached(url: String): Int? = palette(url)?.average

    fun palette(url: String): PosterPalette? = if (url.isBlank()) null else synchronized(cache) { cache[url] }

    /** 测试用：直接放一个结果。 */
    internal fun put(url: String, argb: Int) {
        synchronized(cache) { cache[url] = PosterPalette(argb, argb, argb) }
    }

    /** 已有结果或正在算就跳过；否则在后台从 Coil 磁盘缓存解码取色。 */
    fun ensure(context: Context, url: String) {
        if (url.isBlank() || !url.startsWith("http")) return
        synchronized(cache) {
            if (cache[url] != null || !pending.add(url)) return
        }
        val app = context.applicationContext
        worker.execute {
            try {
                val color = runCatching { fromDiskCache(app, url) }.getOrNull()
                if (color != null) synchronized(cache) { cache[url] = color }
            } finally {
                synchronized(cache) { pending.remove(url) }
            }
        }
    }

    private fun fromDiskCache(context: Context, url: String): PosterPalette? {
        val diskCache = context.imageLoader.diskCache ?: return null
        val snapshot = diskCache.openSnapshot(url) ?: return null
        return snapshot.use { decodeAverage(it.data.toFile().absolutePath) }
    }

    private fun decodeAverage(path: String): PosterPalette? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = PosterColorMath.sampleSizeFor(bounds.outWidth, bounds.outHeight, SampleSize * 4)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(path, options) ?: return null
        val w = decoded.width
        val h = decoded.height
        val all = IntArray(w * h)
        decoded.getPixels(all, 0, w, 0, 0, w, h)
        val top = PosterColorMath.region(all, w, h, .25f, .75f, 0f, .15f)
        val bottom = PosterColorMath.region(all, w, h, 0f, 1f, .72f, 1f)
        val small = Bitmap.createScaledBitmap(decoded, SampleSize, SampleSize, true)
        if (small !== decoded) decoded.recycle()
        val pixels = IntArray(SampleSize * SampleSize)
        small.getPixels(pixels, 0, SampleSize, 0, 0, SampleSize, SampleSize)
        small.recycle()
        val average = PosterColorMath.averageArgb(pixels) ?: return null
        return PosterPalette(
            average = average,
            topMedian = PosterColorMath.medianByLuma(top) ?: average,
            bottomMedian = PosterColorMath.medianByLuma(bottom) ?: average,
        )
    }
}

/** 取色的纯计算部分（无 Android 依赖，单测直接调用）。 */
internal object PosterColorMath {
    /** 最大的 2 的幂采样率，使解码后短边仍不小于 [minSide]。 */
    internal fun sampleSizeFor(width: Int, height: Int, minSide: Int): Int {
        var sample = 1
        while (minOf(width, height) / (sample * 2) >= minSide) sample *= 2
        return sample
    }

    /**
     * 按 alpha 加权的平均色（不透明 ARGB）。完全透明（总权重为 0）或空数组返回 null。
     */
    internal fun averageArgb(pixels: IntArray): Int? {
        var red = 0L
        var green = 0L
        var blue = 0L
        var weight = 0L
        for (pixel in pixels) {
            val alpha = (pixel ushr 24) and 0xFF
            if (alpha == 0) continue
            red += ((pixel shr 16) and 0xFF).toLong() * alpha
            green += ((pixel shr 8) and 0xFF).toLong() * alpha
            blue += (pixel and 0xFF).toLong() * alpha
            weight += alpha
        }
        if (weight == 0L) return null
        return (0xFF shl 24) or ((red / weight).toInt() shl 16) or ((green / weight).toInt() shl 8) or (blue / weight).toInt()
    }
}

/** sync17：海报中位色 / 状态栏判断 / 底色收敛（纯函数）。 */
internal fun PosterColorMath.region(pixels: IntArray, width: Int, height: Int,
                                    x0: Float, x1: Float, y0: Float, y1: Float): IntArray {
    if (width <= 0 || height <= 0 || pixels.size < width * height) return IntArray(0)
    val left = (width * x0).toInt().coerceIn(0, width - 1)
    val right = (width * x1).toInt().coerceIn(left + 1, width)
    val top = (height * y0).toInt().coerceIn(0, height - 1)
    val bottom = (height * y1).toInt().coerceIn(top + 1, height)
    val out = IntArray((right - left) * (bottom - top))
    var i = 0
    for (y in top until bottom) for (x in left until right) out[i++] = pixels[y * width + x]
    return out
}

/** Perceived lightness 0..1 (Rec. 709 weights on sRGB components). */
internal fun PosterColorMath.luma(argb: Int): Float =
    (.2126f * ((argb shr 16) and 0xFF) + .7152f * ((argb shr 8) and 0xFF) + .0722f * (argb and 0xFF)) / 255f

/** The pixel with the median lightness among the non-transparent ones (opaque), or null. */
internal fun PosterColorMath.medianByLuma(pixels: IntArray): Int? {
    val visible = pixels.filter { (it ushr 24) and 0xFF != 0 }
    if (visible.isEmpty()) return null
    val sorted = visible.sortedBy { luma(it) }
    return sorted[sorted.size / 2] or (0xFF shl 24)
}

private fun channelLinear(c: Int): Double {
    val v = c / 255.0
    return if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
}

/** WCAG relative luminance. */
internal fun PosterColorMath.relativeLuminance(argb: Int): Double =
    .2126 * channelLinear((argb shr 16) and 0xFF) + .7152 * channelLinear((argb shr 8) and 0xFF) +
        .0722 * channelLinear(argb and 0xFF)

/**
 * 状态栏图标用深色吗：海报顶部中位色先叠上详情页大图顶部那层 [scrimAlpha] 黑色暗角（DetailAmbientBackdrop 顶部 .36），
 * 再按 WCAG 对比度比较白图标和黑图标，哪个对比高用哪个。
 */
internal fun PosterColorMath.prefersDarkStatusIcons(topArgb: Int, scrimAlpha: Float = .36f): Boolean {
    val keep = 1f - scrimAlpha
    val r = (((topArgb shr 16) and 0xFF) * keep).toInt()
    val g = (((topArgb shr 8) and 0xFF) * keep).toInt()
    val b = ((topArgb and 0xFF) * keep).toInt()
    val l = relativeLuminance((0xFF shl 24) or (r shl 16) or (g shl 8) or b)
    val whiteContrast = 1.05 / (l + .05)
    val blackContrast = (l + .05) / .05
    return blackContrast > whiteContrast
}

/**
 * 底色收敛：限制饱和度和亮度区间，保证上面文字的对比度——深色模式亮度 10–22%、饱和度 ≤0.48；
 * 浅色模式亮度 76–88%、饱和度 ≤0.25。色相保留海报的。
 */
internal fun PosterColorMath.clampPageTone(argb: Int, dark: Boolean): Int {
    val hsl = rgbToHsl(argb)
    val sat = hsl[1].coerceAtMost(if (dark) .48f else .25f)
    val light = if (dark) hsl[2].coerceIn(.10f, .22f) else hsl[2].coerceIn(.76f, .88f)
    return hslToRgb(hsl[0], sat, light)
}

/** HSL in [0,360) / 0..1 / 0..1 (plain Kotlin so unit tests need no Android classes). */
internal fun PosterColorMath.rgbToHsl(argb: Int): FloatArray {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val l = (max + min) / 2f
    val d = max - min
    if (d == 0f) return floatArrayOf(0f, 0f, l)
    val s = d / (1f - kotlin.math.abs(2f * l - 1f))
    var h = when (max) {
        r -> ((g - b) / d) % 6f
        g -> (b - r) / d + 2f
        else -> (r - g) / d + 4f
    } * 60f
    if (h < 0f) h += 360f
    return floatArrayOf(h, s.coerceIn(0f, 1f), l)
}

internal fun PosterColorMath.hslToRgb(h: Float, s: Float, l: Float): Int {
    val c = (1f - kotlin.math.abs(2f * l - 1f)) * s
    val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
    val m = l - c / 2f
    val (r, g, b) = when ((h / 60f).toInt().coerceIn(0, 5)) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    fun ch(v: Float) = ((v + m) * 255f).roundToIntSafe().coerceIn(0, 255)
    return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
}

private fun Float.roundToIntSafe(): Int = kotlin.math.round(this).toInt()

/** 详情页当前海报的取色结果（关掉取色或还没取到时为 null）。 */
internal val LocalPosterPalette = staticCompositionLocalOf<PosterPalette?> { null }

/** Coil 加载监听：每张成功的网络图都在后台预取色（见 [PosterColors]）。 */
internal class PosterColorPrefetch(private val context: Context) : EventListener {
    override fun onSuccess(request: ImageRequest, result: SuccessResult) {
        val url = request.data as? String ?: return
        PosterColors.ensure(context, url)
    }
}

/** 「软件设置 → 外观 → 详情页跟随海报取色」，在 MainActivity 顶层提供。 */
internal val LocalPosterTintEnabled = staticCompositionLocalOf { false }

/** 详情页预热（DetailWarmup）用一个固定种子走一遍取色主题的组合路径。 */
internal val LocalPosterSeedOverride = staticCompositionLocalOf<Color?> { null }

/**
 * 详情页的海报取色主题。种子在第一次组合时按 [coverUrl] 读一次缓存并记住：之后到达的取色结果不会让
 * 这一次打开中途换色。深浅色跟随 App（当前 COUI 配色的 isDark）。
 */
@Composable
internal fun PosterTintedTheme(coverUrl: String, content: @Composable () -> Unit) {
    val enabled = LocalPosterTintEnabled.current
    val override = LocalPosterSeedOverride.current
    // 同一次读缓存：种子、状态栏顶部色、底部过渡色一起定下，这一次打开中途不变。
    val posterPalette = remember(coverUrl, enabled) { if (enabled) PosterColors.palette(coverUrl) else null }
    val seed = remember(coverUrl, enabled, override, posterPalette) {
        override ?: posterPalette?.average?.let(::Color)
    }
    if (enabled && seed == null && coverUrl.isNotBlank()) {
        val context = LocalContext.current
        LaunchedEffect(coverUrl) { PosterColors.ensure(context, coverUrl) }
    }
    if (seed == null) {
        CompositionLocalProvider(LocalPosterPalette provides null, content = content)
        return
    }
    val dark = COUITheme.colorScheme.isDark
    val controller = remember(seed, dark) {
        ThemeController(colorSchemeMode = if (dark) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight, keyColor = seed)
    }
    COUITheme(controller) {
        val colors = COUITheme.colorScheme
        val palette = remember(colors) { couiHongguoPalette(colors) }
        val bridged = remember(palette, colors) { palette.couiBridgedColorScheme(colors) }
        CompositionLocalProvider(LocalHongguoPalette provides palette, LocalPosterPalette provides posterPalette) {
            MaterialTheme(colorScheme = bridged, content = content)
        }
    }
}
