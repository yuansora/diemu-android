// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.lang.ref.WeakReference
import java.security.MessageDigest

/*
 * d19（用户 17:12「下方选集展示的是我真实的每集的封面而不是一个固定封面 如果无法获取到就展示固定的那个」）：
 * 每集卡片取图顺序：
 *  1. 源本身的单集图——Kazumi 规则、苹果CMS play_url、TVBox jar 的选集格式里都没有单集图字段，所以这一步目前永远为空；
 *  2. TVmaze 单集图：只在能确认是同一部作品时用（推荐里来自 TVmaze 的条目直接用它的 id；否则按片名精确匹配 + 年份一致），
 *     按「第N季」+ 集号对应，对不上就不用；Bangumi 的 episodes 接口没有图，豆瓣没有单集数据，跳过；
 *  3. 用户看过的集：播放到 10% 或稳定播放 30 秒（先到为准）时从画面截一帧存本地，之后一直用；
 *  4. 都没有：作品海报（原样）。
 * 没看过的集不去拉视频截帧。
 */
internal object EpisodeCovers {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** key = 作品键 → (集号键 → 图地址)。 */
    val remote = MutableStateFlow<Map<String, Map<String, String>>>(emptyMap())
    val frames = MutableStateFlow<Map<String, String>>(emptyMap())
    private val requested = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var framesLoaded = false

    fun workKey(title: String): String = title.trim().lowercase().replace(Regex("\\s+"), "")

    fun frameKey(title: String, episodeName: String): String = workKey(title) + "#" + episodeMatchKey(episodeName)

    /** 片名里的季号：「第二季」「第2季」「Season 2」「S2」；没有就是 1。纯函数。 */
    fun seasonOf(title: String): Int {
        Regex("第([0-9一二三四五六七八九十]+)季").find(title)?.let { return cnNumber(it.groupValues[1]) ?: 1 }
        Regex("(?i)season\\s*(\\d+)").find(title)?.let { return it.groupValues[1].toInt() }
        Regex("(?i)\\bS(\\d{1,2})\\b").find(title)?.let { return it.groupValues[1].toInt() }
        return 1
    }

    private fun cnNumber(s: String): Int? = s.toIntOrNull() ?: run {
        val digits = "零一二三四五六七八九"
        when {
            s == "十" -> 10
            s.length == 1 -> digits.indexOf(s[0]).takeIf { it > 0 }
            s.startsWith("十") -> 10 + digits.indexOf(s[1]).coerceAtLeast(0)
            s.length == 2 && s.endsWith("十") -> digits.indexOf(s[0]) * 10
            s.length == 3 && s[1] == '十' -> digits.indexOf(s[0]) * 10 + digits.indexOf(s[2])
            else -> null
        }
    }

    /** 片名去掉季号后的比对键（「名侦探 第二季」→「名侦探」）。 */
    fun baseTitle(title: String): String = workKey(title
        .replace(Regex("第[0-9一二三四五六七八九十]+季"), "")
        .replace(Regex("(?i)season\\s*\\d+"), ""))

    /**
     * TVmaze episodes JSON → 集号键 → 图。只取 [season] 这一季、有 number 和 image 的集。纯函数（单测覆盖）。
     */
    fun parseTvmazeEpisodes(json: String, season: Int): Map<String, String> {
        val arr = runCatching { org.json.JSONArray(json) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (i in 0 until arr.length()) {
            val ep = arr.optJSONObject(i) ?: continue
            if (ep.optInt("season") != season) continue
            val number = ep.optInt("number", -1).takeIf { it > 0 } ?: continue
            val img = ep.optJSONObject("image")?.let { it.optString("medium").ifBlank { it.optString("original") } }.orEmpty()
            if (img.isNotBlank()) out[number.toString()] = img.replace("http://", "https://")
        }
        return out
    }

    /** TVmaze singlesearch 返回的 show 是否就是这部作品：名字（去季号）完全一致，有年份时首播年份也要一致。纯函数。 */
    fun sameShow(show: JSONObject, title: String, year: String): Boolean {
        val name = baseTitle(show.optString("name"))
        if (name.isEmpty() || name != baseTitle(title)) return false
        val premiered = show.optString("premiered").take(4)
        return year.isBlank() || premiered.isBlank() || premiered == year.take(4)
    }

    /** 读一部作品的 TVmaze 单集图（每部作品一次会话只查一次）。 */
    fun ensureRemote(context: Context, title: String, year: String, tvmazeId: String?) {
        val key = workKey(title)
        if (key.isEmpty() || !requested.add(key)) return
        scope.launch {
            val http = PluginRepository.get(context).http
            fun get(url: String): String? = runCatching {
                http.newCall(Request.Builder().url(url).header("User-Agent", "Diemu/1.0 (Android)").build()).execute().use {
                    if (it.isSuccessful) it.body?.string() else null
                }
            }.getOrNull()
            val id = tvmazeId?.takeIf { it.isNotBlank() } ?: run {
                val text = get("https://api.tvmaze.com/singlesearch/shows?q=" + java.net.URLEncoder.encode(baseTitle(title).ifEmpty { title }, "UTF-8"))
                    ?: return@launch
                val show = runCatching { JSONObject(text) }.getOrNull() ?: return@launch
                if (!sameShow(show, title, year)) return@launch
                show.optInt("id").takeIf { it > 0 }?.toString()
            } ?: return@launch
            val json = get("https://api.tvmaze.com/shows/$id/episodes") ?: return@launch
            val map = parseTvmazeEpisodes(json, seasonOf(title))
            if (map.isNotEmpty()) remote.update { it + (key to map) }
        }
    }

    // ---------------- 看过的集：本地截帧 ----------------

    private fun dir(context: Context) = File(context.filesDir, "episode_frames").apply { mkdirs() }

    private fun fileOf(context: Context, key: String): File {
        val md5 = MessageDigest.getInstance("MD5").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(dir(context), "$md5.jpg")
    }

    fun loadFrames(context: Context) {
        if (framesLoaded) return
        framesLoaded = true
        scope.launch {
            val index = File(dir(context), "index.json")
            val obj = runCatching { JSONObject(index.readText()) }.getOrNull() ?: return@launch
            val map = HashMap<String, String>()
            obj.keys().forEach { k -> val f = File(obj.optString(k)); if (f.exists()) map[k] = "file://" + f.absolutePath }
            frames.update { map + it }
        }
    }

    private fun saveIndex(context: Context) {
        val obj = JSONObject()
        frames.value.forEach { (k, v) -> obj.put(k, v.removePrefix("file://").substringBefore('?')) }
        runCatching { File(dir(context), "index.json").writeText(obj.toString()) }
    }

    /** 当前播放画面（PluginVideoSurface 登记）。 */
    @Volatile var surface: WeakReference<View>? = null

    @UnstableApi
    suspend fun capture(context: Context, keys: List<String>): Boolean {
        val key = keys.first()
        val view = (surface?.get() as? PlayerView)?.videoSurfaceView as? SurfaceView ?: return false
        if (view.width <= 0 || view.height <= 0 || !view.holder.surface.isValid) return false
        val w = 480
        val h = (w * view.height.toFloat() / view.width).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val ok = withContext(Dispatchers.Main) {
            kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                runCatching {
                    PixelCopy.request(view, bmp, { result -> if (cont.isActive) cont.resumeWith(Result.success(result == PixelCopy.SUCCESS)) },
                        Handler(Looper.getMainLooper()))
                }.onFailure { if (cont.isActive) cont.resumeWith(Result.success(false)) }
            }
        }
        if (!ok || isBlack(bmp)) { bmp.recycle(); return false }
        withContext(Dispatchers.IO) {
            val file = fileOf(context, key)
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            bmp.recycle()
            val uri = "file://" + file.absolutePath + "?t=" + file.lastModified()
            frames.update { it + keys.associateWith { uri } }
            saveIndex(context)
        }
        return true
    }

    /** 全黑 / 几乎全黑的帧（片头黑场、解码未出画）不要。 */
    private fun isBlack(bmp: Bitmap): Boolean {
        var bright = 0
        val stepX = (bmp.width / 16).coerceAtLeast(1); val stepY = (bmp.height / 9).coerceAtLeast(1)
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                val c = bmp.getPixel(x, y)
                if (((c shr 16 and 0xff) + (c shr 8 and 0xff) + (c and 0xff)) > 60) bright++
                x += stepX
            }
            y += stepY
        }
        return bright < 8
    }

    /** 截帧时机：10% 或稳定播放 30 秒，先到为准。纯函数。 */
    fun shouldCapture(positionMs: Long, durationMs: Long): Boolean =
        positionMs >= 30_000L || (durationMs > 0 && positionMs >= durationMs / 10 && positionMs >= 5_000L)
}

/** 详情页 / 播放器选集用：第 i 集的图（单集图 → 本地截帧 → null，调用方再退回作品海报）。 */
@Composable
internal fun rememberEpisodeCovers(title: String, year: String, episodes: List<String>, tvmazeId: String? = null): (Int) -> String? {
    val context = LocalContext.current
    LaunchedEffect(title) {
        EpisodeCovers.loadFrames(context)
        if (title.isNotBlank() && episodes.isNotEmpty()) EpisodeCovers.ensureRemote(context, title, year, tvmazeId)
    }
    val remote by EpisodeCovers.remote.collectAsState()
    val frames by EpisodeCovers.frames.collectAsState()
    val key = EpisodeCovers.workKey(title)
    val work = remote[key]
    return remember(work, frames, episodes, key) {
        { i: Int ->
            val name = episodes.getOrNull(i)
            if (name == null) null
            else {
                val n = episodeMatchKey(name)
                work?.get(n) ?: frames[EpisodeCovers.frameKey(title, name)]
            }
        }
    }
}

/** 播放中：到 10% / 30 秒时截一帧作为这一集的封面（每集只截一次，已有就不截）。 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun EpisodeFrameCapture(player: ExoPlayer, titles: List<String>, episodeName: String) {
    val context = LocalContext.current
    val names = titles.filter { it.isNotBlank() }.distinctBy { EpisodeCovers.workKey(it) }
    LaunchedEffect(player, names, episodeName) {
        if (names.isEmpty() || episodeName.isBlank()) return@LaunchedEffect
        EpisodeCovers.loadFrames(context)
        val keys = names.map { EpisodeCovers.frameKey(it, episodeName) }
        val key = keys.first()
        delay(3_000)
        var tries = 0
        while (EpisodeCovers.frames.value[key] == null && tries < 5) {
            delay(2_000)
            if (!player.isPlaying) continue
            if (!EpisodeCovers.shouldCapture(player.currentPosition, player.duration.coerceAtLeast(0))) continue
            if (EpisodeCovers.capture(context, keys)) break
            tries++
        }
    }
}
