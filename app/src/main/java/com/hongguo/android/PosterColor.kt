package com.hongguo.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Process
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import io.github.suqi8.coui.kmp.theme.Colors
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.ThemeController
import io.github.suqi8.coui.kmp.theme.ThemePaletteStyle
import androidx.compose.animation.Animatable
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.hongguo.android.ui.AppMotion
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

    /**
     * sync17-b：每存进一个结果加一。详情页读它，所以颜色晚到时详情页能收到并平滑过渡（不再只在首帧读一次）。
     * 后台线程写 snapshot 状态是安全的，下一帧生效。
     */
    val revision = androidx.compose.runtime.mutableIntStateOf(0)

    /** 详情页正在等的海报；图片加载监听看到它就走加急队列。 */
    @Volatile var wanted: Set<String> = emptySet()

    /** 加急单线程（普通优先级）：点开详情时那一张不排在列表预取的长队后面。 */
    private val urgent = Executors.newSingleThreadExecutor(ThreadFactory { runnable ->
        Thread(runnable, "poster-color-urgent").apply { isDaemon = true }
    })
    private val pendingUrgent = HashSet<String>()

    /** 缓存键一律去掉首尾空白：列表用原样的 card.cover，详情用 trim 过的，以前两边可能对不上。 */
    internal fun keyOf(url: String): String = url.trim()

    fun cached(url: String): Int? = palette(url)?.average

    fun palette(url: String): PosterPalette? {
        val key = keyOf(url)
        return if (key.isBlank()) null else synchronized(cache) { cache[key] }
    }

    private fun store(url: String, palette: PosterPalette) {
        synchronized(cache) { cache[keyOf(url)] = palette }
        revision.intValue++
    }

    /** 测试用：直接放一个结果。 */
    internal fun put(url: String, argb: Int) = store(url, PosterPalette(argb, argb, argb))

    /** 已有结果或正在算就跳过；否则在后台从 Coil 磁盘缓存解码取色。 */
    fun ensure(context: Context, url: String) {
        val key = keyOf(url)
        if (key.isNotEmpty() && key in wanted) return ensureUrgent(context, url)
        if (key.isBlank() || !key.startsWith("http")) return
        synchronized(cache) {
            if (cache[key] != null || !pending.add(key)) return
        }
        val app = context.applicationContext
        worker.execute {
            try {
                val color = runCatching { fromDiskCache(app, url) }.getOrNull()
                if (color != null) store(url, color)
            } finally {
                synchronized(cache) { pending.remove(key) }
            }
        }
    }

    /** 同 [ensure]，但走加急队列，不管普通队列里是否已排着它。 */
    fun ensureUrgent(context: Context, url: String) {
        val key = keyOf(url)
        if (key.isBlank() || !key.startsWith("http")) return
        synchronized(cache) {
            if (cache[key] != null || !pendingUrgent.add(key)) return
        }
        val app = context.applicationContext
        urgent.execute {
            try {
                val color = runCatching { fromMemoryCache(app, url) ?: fromDiskCache(app, url) }.getOrNull()
                if (color != null) store(url, color)
            } finally {
                synchronized(cache) { pendingUrgent.remove(key) }
            }
        }
    }

    /**
     * 点卡片那一刻调用（主线程同步）：卡片上那张图多半就在 Coil 内存缓存里，直接拿它的位图算（缩到 16×16，
     * 几毫秒），结果随这次打开带进详情页首帧。内存里没有就交给加急队列从磁盘缓存算。
     */
    fun captureAtTap(context: Context, url: String) {
        val key = keyOf(url)
        if (key.isBlank()) return
        wanted = setOf(key)
        if (palette(key) != null) return
        val now = runCatching { fromMemoryCache(context.applicationContext, url) }.getOrNull()
        if (now != null) store(url, now) else ensureUrgent(context, url)
    }

    /** Coil 内存缓存里这张图（键的 data 部分等于地址的任一条，取最大的那张）。 */
    private fun fromMemoryCache(context: Context, url: String): PosterPalette? {
        val memory = context.imageLoader.memoryCache ?: return null
        val wantedKeys = setOf(url, keyOf(url))
        val bitmap = memory.keys.filter { it.key in wantedKeys }
            .mapNotNull { memory[it]?.bitmap }
            .maxByOrNull { it.width * it.height } ?: return null
        return paletteOf(bitmap)
    }

    /**
     * sync17-c：卡片上正显示着的那张海报位图（Coil 内存缓存，同步取，取最大的那张），给一镜到底的海报层用。
     * 只读不改、不拷贝（硬件位图直接画在硬件加速画布上）。
     */
    fun memoryBitmap(context: Context, url: String): Bitmap? {
        val key = keyOf(url)
        if (key.isBlank()) return null
        val memory = context.imageLoader.memoryCache ?: return null
        val wantedKeys = setOf(url, key)
        return memory.keys.filter { it.key in wantedKeys }
            .mapNotNull { memory[it]?.bitmap }
            .maxByOrNull { it.width * it.height }
    }

    private fun fromDiskCache(context: Context, url: String): PosterPalette? {
        val diskCache = context.imageLoader.diskCache ?: return null
        val snapshot = diskCache.openSnapshot(url) ?: diskCache.openSnapshot(keyOf(url)) ?: return null
        return snapshot.use { decodeAverage(it.data.toFile().absolutePath) }
    }

    /** 从一张已解码的位图取色。硬件位图先拷成软件位图（只读不改原图）。 */
    internal fun paletteOf(source: Bitmap): PosterPalette? {
        if (source.width <= 0 || source.height <= 0) return null
        val soft = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            else source
        try {
            // 中位色用一张短边约 64px 的小图，平均色用 16×16。
            val scale = (64f / minOf(soft.width, soft.height)).coerceAtMost(1f)
            val mw = (soft.width * scale).toInt().coerceAtLeast(1)
            val mh = (soft.height * scale).toInt().coerceAtLeast(1)
            val mid = Bitmap.createScaledBitmap(soft, mw, mh, true)
            return paletteOfDecoded(mid, recycle = mid !== soft)
        } finally {
            if (soft !== source) soft.recycle()
        }
    }

    private fun paletteOfDecoded(decoded: Bitmap, recycle: Boolean): PosterPalette? {
        val w = decoded.width
        val h = decoded.height
        val all = IntArray(w * h)
        decoded.getPixels(all, 0, w, 0, 0, w, h)
        val top = PosterColorMath.region(all, w, h, .25f, .75f, 0f, .15f)
        val bottom = PosterColorMath.region(all, w, h, 0f, 1f, .72f, 1f)
        val small = Bitmap.createScaledBitmap(decoded, SampleSize, SampleSize, true)
        if (recycle && small !== decoded) decoded.recycle()
        val pixels = IntArray(SampleSize * SampleSize)
        small.getPixels(pixels, 0, SampleSize, 0, 0, SampleSize, SampleSize)
        if (small !== decoded) small.recycle()
        val average = PosterColorMath.averageArgb(pixels) ?: return null
        return PosterPalette(
            average = average,
            topMedian = PosterColorMath.medianByLuma(top) ?: average,
            bottomMedian = PosterColorMath.medianByLuma(bottom) ?: average,
        )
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
        return paletteOfDecoded(decoded, recycle = true)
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
 * sync17-b 影院底色（参照用户 19:06 的 CapyPlayer 深色录屏取样：吞噬星空 #414A51、SWAPPED #5B5A37、迷雾镇 #262B38，
 * 即 HSL 亮度约 0.18–0.30、饱和度约 0.10–0.25）。色相保留海报的；饱和度 <0.08 的灰海报保持灰，
 * 否则夹到 0.12–0.25（深色）/ 0.15–0.35（浅色）；亮度深色夹到 0.18–0.30，浅色夹到 0.88–0.93。
 * 白字（深色）/ 黑字（浅色）对比度 ≥ 4.5 由单测锁住。
 */
internal fun PosterColorMath.cinemaBackdrop(argb: Int, dark: Boolean, strength: TintStrength = TintStrength.STANDARD): Int {
    val hsl = rgbToHsl(argb)
    // d10「取色强度」：柔和 = 饱和度区间整体 ×0.55、浅色更亮；浓郁 = 区间上移（仍守住文字对比度的亮度区间）。
    val (dMin, dMax, lMin, lMax) = when (strength) {
        TintStrength.SOFT -> floatArrayOf(.07f, .14f, .08f, .19f)
        TintStrength.STANDARD -> floatArrayOf(.12f, .25f, .15f, .35f)
        TintStrength.RICH -> floatArrayOf(.20f, .38f, .28f, .55f)
    }.let { listOf(it[0], it[1], it[2], it[3]) }
    val sat = if (hsl[1] < .08f) hsl[1] else if (dark) hsl[1].coerceIn(dMin, dMax) else hsl[1].coerceIn(lMin, lMax)
    val light = when {
        // d14（用户「深色模式下颜色有问题」）：深色底以前夹在 HSL 0.18–0.30（L* 约 20–32），比 COUI 深色页面底（黑 /
        // 系统深色风格抬到 L* 8–20）亮一大截，整页像蒙了一层灰色调的浅底。降到 0.10–0.17，只留色相和少量饱和度。
        dark -> hsl[2].coerceIn(.10f, .17f)
        strength == TintStrength.SOFT -> hsl[2].coerceIn(.91f, .95f)
        strength == TintStrength.RICH -> hsl[2].coerceIn(.85f, .90f)
        else -> hsl[2].coerceIn(.88f, .93f)
    }
    if (!dark) return hslToRgb(hsl[0], sat, light)
    // d16 补测：黄、青这类高明度色相在 HSL 0.17 时 L* 会到 21，超出 d14 定的深色带（L* < 20）；沿色相往下压到带内。
    var l = light
    var out = hslToRgb(hsl[0], sat, l)
    while (l > .06f && lstar(out) >= 19.5f) { l -= .005f; out = hslToRgb(hsl[0], sat, l) }
    return out
}

/**
 * 推荐首页淡彩洗色（Capy 参考图 1000026868 的浅薄荷冰蓝底）：在影院底色 [tone] 上再收一道，返回
 * [顶色, 底色] 两端做垂直渐变。纯函数：
 *  - 浅色模式：低饱和淡彩（饱和度 0.10–0.40，灰海报仍近灰），顶亮 0.91–0.96、底略深 0.84–0.93，
 *    深色文字对比度 ≥ 7:1；
 *  - 深色 / OLED 模式：保持深底，顶略亮一点、底略暗一点；L* 留在 [tone 亮度 + 1.5, 19.5] 以内，不刺眼。
 */
internal fun PosterColorMath.homeWash(tone: Int, dark: Boolean): IntArray {
    val hsl = rgbToHsl(tone)
    val h = hsl[0]
    val s = hsl[1]
    val l = hsl[2]
    if (!dark) {
        val ws = if (s < .05f) s else s.coerceIn(.10f, .40f)
        val top = hslToRgb(h, ws, (l + .030f).coerceIn(.91f, .96f))
        val bot = hslToRgb(h, (ws * 1.04f).coerceAtMost(.42f), (l - .045f).coerceIn(.84f, .93f))
        return intArrayOf(top, bot)
    }
    val ceiling = maxOf(lstar(tone) + 1.5f, 19.5f)
    fun capped(targetL: Float): Int {
        var ll = targetL
        var out = hslToRgb(h, s, ll)
        while (ll > .05f && lstar(out) > ceiling) { ll -= .004f; out = hslToRgb(h, s, ll) }
        return out
    }
    return intArrayOf(capped((l + .030f).coerceAtMost(.20f)), capped((l - .035f).coerceAtLeast(.07f)))
}

/** 第 5 波（settings-polish）：详情页按海报亮度自适应明暗的阈值（Rec.709 sRGB luma）。 */
internal const val DetailDarkLumaThreshold = 0.52f

/** 第 5 波：海报平均色是浅海报还是深海报（null = 还没取到色，跟随应用明暗）。纯函数。 */
internal fun PosterColorMath.detailIsDark(avgArgb: Int?): Boolean? =
    avgArgb?.let { luma(it) < DetailDarkLumaThreshold }

/** RGB 线性混合（t=0 → a，t=1 → b）。 */
internal fun blendArgb(a: Int, b: Int, t: Float): Int {
    val k = t.coerceIn(0f, 1f)
    fun mix(shift: Int): Int {
        val ca = (a shr shift) and 0xFF
        val cb = (b shr shift) and 0xFF
        return (ca + (cb - ca) * k).toInt().coerceIn(0, 255)
    }
    return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
}

/**
 * 第 5 波：详情页自适应底色（纯函数）。
 *  - 深海报 / 深色模式：沿用影院深炭底（[cinemaBackdrop] dark），亮字对比 ≥ 4.5；
 *  - 浅海报 / 浅色模式：柔和浅米底——海报淡彩向暖米 [0xFFF6F0E6] 收 38%，深字对比 ≥ 7。
 * 底色永远和成对的字色（[lightColorScheme] / [darkColorScheme]）一起走，绝不出现深底黑字。
 */
internal fun PosterColorMath.detailBackdrop(argb: Int, dark: Boolean, strength: TintStrength = TintStrength.STANDARD): Int {
    val tone = cinemaBackdrop(argb, dark, strength)
    if (dark) return tone
    val beige = 0xFFF6F0E6.toInt()
    val mixed = blendArgb(tone, beige, .38f)
    // 守住浅底可读性：相对亮度不低于 0.72（深字 WCAG 对比 ≥ 7）。
    return if (relativeLuminance(mixed) < .72) beige else mixed
}

/**
 * COUITheme 在深色下会把 L* 低于系统深色风格（增强 0 / 适中 8 / 柔和 20）的页面底色换成中性灰
 * （PlatformDarkStyle.kt applyDarkBackgroundLightness，嵌套主题继承外层值）。海报底色若低于外层 App 底色的 L*，
 * 就沿海报色相把 HSL 亮度抬到刚好高过它，免得被换成灰、看不出取色。
 */
internal fun PosterColorMath.liftAboveLstar(argb: Int, minLstar: Float): Int {
    if (lstar(argb) > minLstar + .5f) return argb
    val hsl = rgbToHsl(argb)
    var l = hsl[2]
    var out = argb
    while (l < .6f && lstar(out) <= minLstar + .5f) {
        l += .005f
        out = hslToRgb(hsl[0], hsl[1], l)
    }
    return out
}

/** CIE L* of an opaque color. */
internal fun PosterColorMath.lstar(argb: Int): Float {
    val y = relativeLuminance(argb).toFloat()
    return if (y > 216f / 24389f) 116f * Math.cbrt(y.toDouble()).toFloat() - 16f else y * 24389f / 27f
}

/** 旧名保留给大图底边过渡色：同一套影院底色收敛。 */
internal fun PosterColorMath.clampPageTone(argb: Int, dark: Boolean): Int = cinemaBackdrop(argb, dark)

/** WCAG contrast ratio of two opaque colors. */
internal fun PosterColorMath.contrast(a: Int, b: Int): Double {
    val la = relativeLuminance(a)
    val lb = relativeLuminance(b)
    return (maxOf(la, lb) + .05) / (minOf(la, lb) + .05)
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

/** 第 5 波：详情页整棵子树（含根弹窗层里的 BottomSheet / Dialog / 吸顶栏）成对使用的明暗色。 */
@Immutable
internal data class DetailTone(
    val dark: Boolean,
    val background: Color,
    val card: Color,
    val ink: Color,
    val inkSecondary: Color,
    val inkTertiary: Color,
    val colors: Colors,
)

internal val LocalDetailTone = staticCompositionLocalOf<DetailTone?> { null }

/**
 * 详情页的海报取色主题（sync17-b 返工）。
 *  - 颜色来源：点卡片时 [PosterColors.captureAtTap] 已从卡片位图同步算好（首帧就有）；没算好的在后台加急算，
 *    这里通过 [PosterColors.revision] 收到后继续生效，不再「首帧没有就整页不变色」。
 *  - 配色：COUI ThemeController 的 Monet + `ThemePaletteStyle.Fidelity`（保持海报原色相，CovePlayer 也用 fidelity）。
 *  - 整页底色：海报色本身做的影院底色（[cinemaBackdrop]），卡片是底色上的半透明浅色叠加，跟着底色变。
 *  - 过渡：底色 / 卡片 / 主色用 Animatable 按 COUI 300ms COUIMoveEase 补间；Animatable 按这次打开的海报地址
 *    新建，起点是这次打开首帧的颜色（有色就是海报色，没色就是中性 App 底色），绝不沿用上一页的颜色。
 *  - 子树结构不随有没有颜色变化（始终包同一个 COUITheme），一镜到底 / 预热 / 状态不受影响。
 */
@Composable
internal fun PosterTintedTheme(
    coverUrl: String,
    fallbackUrl: String? = null,
    enabled: Boolean = LocalPosterTintEnabled.current,
    /** d10 全局取色：颜色在种子之间连续补间（不按地址新建 Animatable），换频道时整页平滑过渡。 */
    continuous: Boolean = false,
    /** d13：continuous 时由哪个实例推进全局补间（只有 MainActivity 顶层那个为 true）。 */
    drive: Boolean = false,
    /** d21（推荐详情照卡皮巴拉白底）：不取色，浅色模式页面纯白、深色模式用应用底色。 */
    plainPage: Boolean = false,
    /** 第 3 波（Capy 真机）：详情页强制「海报主色沉浸深底」，即使应用是浅色模式。 */
    forceDark: Boolean = false,
    content: @Composable () -> Unit,
) {
    if (plainPage) {
        val app = COUITheme.colorScheme
        val page = if (app.isDark) app.backgroundWithCard else Color.White
        val colors = app.copy(backgroundWithCard = page, background = page, cardBackground = if (app.isDark) app.cardBackground else app.backgroundWithCard)
        COUITheme(colors = colors) {
            val themed = COUITheme.colorScheme
            val palette = remember(themed) { couiHongguoPalette(themed) }
            CompositionLocalProvider(LocalHongguoPalette provides palette) {
                MaterialTheme(colorScheme = remember(palette, themed) { palette.couiBridgedColorScheme(themed) }, content = content)
            }
        }
        return
    }
    val override = LocalPosterSeedOverride.current
    val themeColors = COUITheme.colorScheme
    // 卡片封面优先（详情显示的也是它），空或没取到时用详情数据里的封面。
    val candidates = listOfNotNull(coverUrl, fallbackUrl).map(PosterColors::keyOf).filter(String::isNotEmpty).distinct()
    val key = candidates.firstOrNull().orEmpty()
    val context = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val revision = PosterColors.revision.intValue
    val posterPalette = if (enabled) candidates.firstNotNullOfOrNull(PosterColors::palette) else null
    if (enabled && candidates.isNotEmpty()) {
        LaunchedEffect(candidates) {
            PosterColors.wanted = candidates.toSet()
            if (candidates.none { PosterColors.palette(it) != null }) candidates.forEach { PosterColors.ensureUrgent(context, it) }
        }
    }
    // 第 5 波（settings-polish）：forceDark 现在是「详情页按海报亮度自适应」——
    // 浅海报 → 柔和浅米底 + 深字（lightColorScheme），深海报 → 深炭底 + 亮字（darkColorScheme）。
    // 底色、字色、弹窗永远从同一套 COUI Colors 成对派生，不再出现浅色 App 里深底黑字 / 白糊条。
    // OLED 模式比海报色优先；保留海报派生的强调色，不让浅色海报把暗色界面翻回浅色。
    val oled = themeColors.isDark && DiemuPrefs.oledBlack
    val adaptiveDark = if (forceDark && !oled) {
        PosterColorMath.detailIsDark(posterPalette?.average) ?: themeColors.isDark
    } else themeColors.isDark
    val appColors = if (forceDark) {
        if (adaptiveDark) io.github.suqi8.coui.kmp.theme.darkColorScheme()
        else io.github.suqi8.coui.kmp.theme.lightColorScheme()
    } else themeColors
    val dark = adaptiveDark
    val rawSeed = override ?: posterPalette?.average?.let(::Color)
    // d11：全局取色跟轮播翻页时，新一张海报的颜色还没算出来的那几帧保留上一张的颜色，不先闪回主题色再补间过去。
    val heldSeed = remember { androidx.compose.runtime.mutableStateOf<Color?>(null) }
    val seed = if (continuous && enabled && rawSeed == null && candidates.isNotEmpty()) heldSeed.value else rawSeed
    if (continuous && rawSeed != null) androidx.compose.runtime.SideEffect { heldSeed.value = rawSeed }
    val seedColors = seed?.let {
        val controller = remember(it, dark) {
            ThemeController(
                colorSchemeMode = if (dark) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight,
                keyColor = it,
                paletteStyle = ThemePaletteStyle.Fidelity,
            )
        }
        controller.currentColors()
    }
    val base = seedColors ?: appColors
    val baselineBg = if (forceDark) Color(if (dark) 0xFF14181F else 0xFFF6F0E6) else appColors.backgroundWithCard
    val pageTarget = if (oled) Color.Black else if (forceDark) {
        posterPalette?.let { Color(PosterColorMath.detailBackdrop(it.average, dark, DiemuPrefs.tintStrength)) } ?: baselineBg
    } else seed?.let {
        val tone = PosterColorMath.cinemaBackdrop(it.toArgb(), dark, DiemuPrefs.tintStrength)
        Color(if (dark) PosterColorMath.liftAboveLstar(tone, PosterColorMath.lstar(baselineBg.toArgb())) else tone)
    } ?: appColors.backgroundWithCard
    val cardTarget = if (seed != null || (forceDark && posterPalette != null)) PosterCardOverlay(dark).compositeOver(pageTarget) else appColors.cardBackground
    val primaryTarget = base.primary
    val spec = AppMotion.selectColorSpec()
    // d13（用户「背景色还是没做到实时取色 只有首页会实时取色 其他页面会慢一会」）：以前全局取色有三份各自的 Animatable
    // （MainActivity 顶层、底栏、首页自己的 animateColorAsState），各自起步、各自补间，首页翻页后别的页面晚一拍。
    // 现在 continuous 实例全部读同一组全局 Animatable（GlobalTint），只由 [drive] 的那个实例（MainActivity 顶层）推进；
    // 首页底色也直接读它（cinemaPageTone），翻页时所有页面同一帧同一条补间；新进来的页面直接拿当前值，不再从旧值补间。
    val page: androidx.compose.animation.core.Animatable<Color, androidx.compose.animation.core.AnimationVector4D>
    val card: androidx.compose.animation.core.Animatable<Color, androidx.compose.animation.core.AnimationVector4D>
    val primary: androidx.compose.animation.core.Animatable<Color, androidx.compose.animation.core.AnimationVector4D>
    if (continuous && enabled) {
        page = GlobalTint.page(pageTarget)
        card = GlobalTint.card(cardTarget)
        primary = GlobalTint.primary(primaryTarget)
        if (drive) {
            LaunchedEffect(pageTarget) { if (page.targetValue != pageTarget) page.animateTo(pageTarget, spec) }
            LaunchedEffect(cardTarget) { if (card.targetValue != cardTarget) card.animateTo(cardTarget, spec) }
            LaunchedEffect(primaryTarget) { if (primary.targetValue != primaryTarget) primary.animateTo(primaryTarget, spec) }
        }
    } else {
        page = remember(key) { Animatable(pageTarget) }
        card = remember(key) { Animatable(cardTarget) }
        primary = remember(key) { Animatable(primaryTarget) }
        LaunchedEffect(page, pageTarget) { page.animateTo(pageTarget, spec) }
        LaunchedEffect(card, cardTarget) { card.animateTo(cardTarget, spec) }
        LaunchedEffect(primary, primaryTarget) { primary.animateTo(primaryTarget, spec) }
    }
    val colors = (if (oled) oledBlackColors(base) else base).copy(
        backgroundWithCard = page.value,
        background = page.value,
        cardBackground = card.value,
        surface = page.value,
        primary = primary.value,
    )
    COUITheme(colors = colors) {
        val themed = COUITheme.colorScheme
        val palette = remember(themed.primary, themed.backgroundWithCard, themed.cardBackground, base) { couiHongguoPalette(themed) }
        val bridged = remember(palette, themed.primary, themed.backgroundWithCard, base) { palette.couiBridgedColorScheme(themed) }
        val detailTone = if (forceDark) DetailTone(
            dark = dark,
            background = page.value,
            card = card.value,
            ink = themed.labelPrimary,
            inkSecondary = themed.labelSecondary,
            inkTertiary = themed.labelTertiary,
            colors = themed,
        ) else null
        CompositionLocalProvider(LocalHongguoPalette provides palette, LocalPosterPalette provides posterPalette,
            LocalDetailTone provides detailTone) {
            MaterialTheme(colorScheme = bridged, content = content)
        }
    }
}

/** d13：全局取色的唯一一组补间（见 [PosterTintedTheme] continuous）。第一次读时用当时的目标色建，之后只补间。 */
internal object GlobalTint {
    private var pageAnim: androidx.compose.animation.core.Animatable<Color, androidx.compose.animation.core.AnimationVector4D>? = null
    private var cardAnim: androidx.compose.animation.core.Animatable<Color, androidx.compose.animation.core.AnimationVector4D>? = null
    private var primaryAnim: androidx.compose.animation.core.Animatable<Color, androidx.compose.animation.core.AnimationVector4D>? = null
    fun page(initial: Color) = pageAnim ?: Animatable(initial).also { pageAnim = it }
    fun card(initial: Color) = cardAnim ?: Animatable(initial).also { cardAnim = it }
    fun primary(initial: Color) = primaryAnim ?: Animatable(initial).also { primaryAnim = it }
    /** 首页底色：同一条补间的当前值（没建起来时为 null）。 */
    val pageNow: Color? get() = pageAnim?.value
}

/** 影院底色上的卡片：半透明浅色叠加（深色白 8%，浅色白 55%），跟着底色变。 */
internal fun PosterCardOverlay(dark: Boolean): Color = if (dark) Color.White.copy(alpha = .08f) else Color.White.copy(alpha = .55f)
