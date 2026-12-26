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
internal object PosterColors {
    private const val SampleSize = 16
    private val cache = object : LinkedHashMap<String, Int>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?): Boolean = size > 400
    }
    private val pending = HashSet<String>()

    /** 后台单线程、THREAD_PRIORITY_BACKGROUND：取色永远不和主线程 / 渲染线程抢时间。 */
    private val worker = Executors.newSingleThreadExecutor(ThreadFactory { runnable ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            runnable.run()
        }, "poster-color").apply { isDaemon = true }
    })

    fun cached(url: String): Int? = if (url.isBlank()) null else synchronized(cache) { cache[url] }

    /** 测试用：直接放一个结果。 */
    internal fun put(url: String, argb: Int) {
        synchronized(cache) { cache[url] = argb }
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

    private fun fromDiskCache(context: Context, url: String): Int? {
        val diskCache = context.imageLoader.diskCache ?: return null
        val snapshot = diskCache.openSnapshot(url) ?: return null
        return snapshot.use { decodeAverage(it.data.toFile().absolutePath) }
    }

    private fun decodeAverage(path: String): Int? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = PosterColorMath.sampleSizeFor(bounds.outWidth, bounds.outHeight, SampleSize * 4)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(path, options) ?: return null
        val small = Bitmap.createScaledBitmap(decoded, SampleSize, SampleSize, true)
        if (small !== decoded) decoded.recycle()
        val pixels = IntArray(SampleSize * SampleSize)
        small.getPixels(pixels, 0, SampleSize, 0, 0, SampleSize, SampleSize)
        small.recycle()
        return PosterColorMath.averageArgb(pixels)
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
    val seed = remember(coverUrl, enabled, override) {
        override ?: if (enabled) PosterColors.cached(coverUrl)?.let(::Color) else null
    }
    if (enabled && seed == null && coverUrl.isNotBlank()) {
        val context = LocalContext.current
        LaunchedEffect(coverUrl) { PosterColors.ensure(context, coverUrl) }
    }
    if (seed == null) {
        content()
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
        CompositionLocalProvider(LocalHongguoPalette provides palette) {
            MaterialTheme(colorScheme = bridged, content = content)
        }
    }
}
