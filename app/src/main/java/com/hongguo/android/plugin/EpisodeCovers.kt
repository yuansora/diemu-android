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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.File
import java.lang.ref.WeakReference
import java.security.MessageDigest

/** 由详情页传给播放请求。换集和换线时不再根据源站别名重新猜测作品。 */
data class EpisodeArtwork(
    val title: String,
    val year: String = "",
    val tvmazeId: String? = null,
    val tmdbId: String? = null,
) {
    internal val remoteKey get() = EpisodeCovers.remoteKey(title, year, tvmazeId, tmdbId)

    internal fun frameKeys(episode: String, sourceTitle: String): List<String> = buildList {
        if (title.isNotBlank()) add(EpisodeCovers.frameKey(title, episode, year))
        if (sourceTitle.isNotBlank() && EpisodeCovers.seasonOf(sourceTitle) == EpisodeCovers.seasonOf(title)) {
            val alias = EpisodeCovers.frameKey(sourceTitle, episode, year)
            if (alias !in this) add(alias)
        }
    }
}

internal fun RecItem.episodeArtwork() = EpisodeArtwork(
    title, year,
    tvmazeId = id.takeIf { providerId == "tvmaze" },
    tmdbId = id.takeIf { providerId == "tmdb" && mediaType == "tv" },
)

/** 取图顺序：源站单集图、整季元数据、已看集的小封面。缺图留空，不为选集预拉视频。 */
internal object EpisodeCovers {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** key = 作品键 → (集号键 → 图地址)。 */
    val remote = MutableStateFlow<Map<String, Map<String, String>>>(emptyMap())
    val frames = MutableStateFlow<Map<String, String>>(emptyMap())
    private val requested = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var framesLoaded = false

    fun workKey(title: String): String = title.trim().lowercase().replace(Regex("\\s+"), "")

    private val Season = Regex("""(?i)第\s*([0-9一二三四五六七八九十百零〇两]+)\s*季|\bseason\s*(\d+)|\bS(\d{1,2})(?=\b|E\d)""")
    private val NonEpisode = Regex("""(?i)预告|預告|花絮|特别篇|特別篇|番外|彩蛋|幕后|幕後|先导|先導|(?:^|\W)(?:SP|OVA|OAD|PV|TRAILER)(?=\d|\W|$)""")

    private fun explicitSeason(text: String): Int? = Season.find(text)?.groupValues?.drop(1)
        ?.firstOrNull { it.isNotEmpty() }?.let(EpisodeProgress::chineseNumber)

    fun seasonOf(title: String): Int = explicitSeason(title) ?: 1

    private fun searchTitle(title: String): String = title.replace(Season, "").trim()
    fun baseTitle(title: String): String = workKey(searchTitle(title))

    fun coverNumber(name: String, season: Int): String? {
        if (NonEpisode.containsMatchIn(name) || (explicitSeason(name) ?: season) != season) return null
        return EpisodeProgress.episodeNumber(name)?.takeIf { it > 0 }?.toString()
    }

    fun frameKey(title: String, episodeName: String, year: String = ""): String {
        val key = workKey(title) + year.takeIf { it.isNotBlank() }?.let { "@$it" }.orEmpty()
        return key + "#" + (coverNumber(episodeName, seasonOf(title)) ?: workKey(episodeName))
    }

    /** 多集指向同一张图片时，通常是固定海报或占位图，留给下一级数据源填补。 */
    fun uniqueStills(urls: List<String>): List<String?> {
        val images = urls.map { it.trim().takeIf(String::isNotEmpty)?.toHttpUrlOrNull()?.toString() }
        val counts = images.groupingBy { it }.eachCount()
        return images.map { it?.takeIf { url -> counts[url] == 1 } }
    }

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
            val image = ep.optJSONObject("image") ?: continue
            val img = sequenceOf("medium", "original").mapNotNull { image.optString(it).toHttpUrlOrNull() }.firstOrNull() ?: continue
            out[number.toString()] = img.toString().replaceFirst("http://", "https://")
        }
        return out
    }

    /** TVmaze singlesearch 返回的 show 是否就是这部作品：名字（去季号）完全一致，有年份时首播年份也要一致。纯函数。 */
    fun sameShow(show: JSONObject, title: String, year: String): Boolean {
        val name = baseTitle(show.optString("name"))
        if (name.isEmpty() || name != baseTitle(title)) return false
        val premiered = show.optString("premiered").take(4)
        return year.isBlank() || premiered == year.take(4)
    }

    fun remoteKey(title: String, year: String, tvmazeId: String?, tmdbId: String?): String =
        listOf(workKey(title), year.trim(), tvmazeId.orEmpty(), tmdbId.orEmpty()).joinToString("\u0001")

    /** 一次只请求作品级数据。显式 ID 优先，否则片名、年份都要吻合且只命中一部剧。 */
    fun ensureRemote(context: Context, title: String, year: String, tvmazeId: String?, tmdbId: String?) {
        val key = remoteKey(title, year, tvmazeId, tmdbId)
        if (title.isBlank() || key in remote.value || !requested.add(key)) return
        scope.launch {
            val http = PluginRepository.get(context).http
            val season = seasonOf(title)
            val query = searchTitle(title)
            fun get(url: String): String? = runCatching {
                http.newCall(Request.Builder().url(url).header("User-Agent", "Diemu/1.0 (Android)").build()).execute().use {
                    if (it.isSuccessful) it.body?.string() else null
                }
            }.getOrNull()
            fun fromMaze(): Map<String, String> {
                val id = tvmazeId?.toIntOrNull()?.takeIf { it > 0 } ?: run {
                    if (query.isBlank()) return emptyMap()
                    val text = get("https://api.tvmaze.com/singlesearch/shows?q=" + java.net.URLEncoder.encode(query, "UTF-8")) ?: return emptyMap()
                    val show = runCatching { JSONObject(text) }.getOrNull() ?: return emptyMap()
                    if (!sameShow(show, title, year)) return emptyMap()
                    show.optInt("id").takeIf { it > 0 } ?: return emptyMap()
                }
                return parseTvmazeEpisodes(get("https://api.tvmaze.com/shows/$id/episodes") ?: return emptyMap(), season)
            }
            fun fromTmdb(): Map<String, String> {
                if (!TmdbProvider.isConfigured) return emptyMap()
                val id = tmdbId ?: run {
                    if (query.isBlank()) return emptyMap()
                    TmdbProvider.search(http, query).singleOrNull { item ->
                        item.mediaType == "tv" && (year.isBlank() || item.year == year.take(4)) &&
                            (listOf(item.title) + item.aliases).any { baseTitle(it) == baseTitle(title) }
                    }?.id ?: return emptyMap()
                }
                return TmdbProvider.seasonStills(http, id, season)
            }
            try {
                val stills = if (!tvmazeId.isNullOrBlank()) fromMaze() else
                    runCatching { fromTmdb() }.getOrDefault(emptyMap()).ifEmpty { fromMaze() }
                val distinct = uniqueStills(stills.values.toList()).filterNotNull().toSet()
                if (distinct.isNotEmpty()) remote.update { it + (key to stills.filterValues { url -> url in distinct }) }
            } finally {
                // 短时网络失败后，重新打开页面可以重试。
                requested.remove(key)
            }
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
            try {
                file.outputStream().use {
                    if (!bmp.compress(Bitmap.CompressFormat.JPEG, 82, it)) throw java.io.IOException("无法写入剧集缩略图")
                }
            } finally {
                bmp.recycle()
            }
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

/** 详情页和播放器共用同一套以实际集号为键的剧照，缺失返回 null。 */
@Composable
internal fun rememberEpisodeCovers(
    artwork: EpisodeArtwork, episodes: List<String>, sourceCovers: List<String> = emptyList(),
): (Int) -> String? {
    val (title, year, tvmazeId, tmdbId) = artwork
    val context = LocalContext.current.applicationContext
    val source = remember(sourceCovers) { EpisodeCovers.uniqueStills(sourceCovers) }
    val key = remember(artwork) { artwork.remoteKey }
    val season = remember(title) { EpisodeCovers.seasonOf(title) }
    LaunchedEffect(key, episodes, source) {
        EpisodeCovers.loadFrames(context)
        if (episodes.indices.any { source.getOrNull(it) == null && EpisodeCovers.coverNumber(episodes[it], season) != null }) {
            EpisodeCovers.ensureRemote(context, title, year, tvmazeId, tmdbId)
        }
    }
    val remote by EpisodeCovers.remote.collectAsState()
    val frames by EpisodeCovers.frames.collectAsState()
    val work = remote[key]
    return remember(work, frames, episodes, key, source) {
        { i: Int ->
            episodes.getOrNull(i)?.let { name ->
                source.getOrNull(i) ?: EpisodeCovers.coverNumber(name, season)?.let { work?.get(it) }
                    ?: frames[EpisodeCovers.frameKey(title, name, year)]
            }
        }
    }
}

/** 播放中：到 10% / 30 秒时截一帧作为这一集的封面（每集只截一次，已有就不截）。 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun EpisodeFrameCapture(player: ExoPlayer, artwork: EpisodeArtwork, episodeName: String, sourceTitle: String) {
    val context = LocalContext.current
    if (com.hongguo.android.DiemuPrefs.incognito) return
    LaunchedEffect(player, artwork, episodeName, sourceTitle) {
        if (episodeName.isBlank()) return@LaunchedEffect
        val keys = artwork.frameKeys(episodeName, sourceTitle)
        val key = keys.firstOrNull() ?: return@LaunchedEffect
        EpisodeCovers.loadFrames(context)
        delay(3_000)
        var tries = 0
        while (EpisodeCovers.frames.value[key] == null && tries < 5) {
            delay(2_000)
            if (!player.isPlaying) continue
            if (!EpisodeCovers.shouldCapture(player.currentPosition, player.duration.coerceAtLeast(0))) continue
            // 磁盘已满等情况只跳过缩略图，不中断播放。
            val saved = try { EpisodeCovers.capture(context, keys) } catch (_: java.io.IOException) { false }
            if (saved) break
            tries++
        }
    }
}
