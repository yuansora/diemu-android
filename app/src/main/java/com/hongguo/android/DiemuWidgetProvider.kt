// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * 第 3 波 / 第 4 波：轻量桌面小部件「继续观看」——展示最近观看的真实作品（插件影视 / 动漫 + 短剧三者取最新 updatedAt）：
 * 真实片名 + 「第 X 集 · mm:ss」+ 进度条 + 海报封面（本地缓存 / 异步下载成小 Bitmap 塞进 RemoteViews）。
 * 没有任何记录时显示简洁克制的「暂无观看记录 / 打开叠幕」。只读本机记录，不请求权限。
 */
class DiemuWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id -> appWidgetManager.updateAppWidget(id, buildViews(context)) }
    }

    companion object {
        private val mainHandler = Handler(Looper.getMainLooper())
        private val coverIo = Executors.newSingleThreadExecutor()
        private val coverInFlight = ConcurrentHashMap<String, Long>()
        private const val CoverRetryMs = 10L * 60L * 1000L

        /** 每次保存观看记录（退出播放器 / 每 5s / 换集）时刷新小部件。 */
        fun refresh(context: Context) = updateAll(context)

        fun updateAll(context: Context) {
            val app = context.applicationContext
            mainHandler.post {
                runCatching {
                    val manager = AppWidgetManager.getInstance(app) ?: return@post
                    val ids = manager.getAppWidgetIds(ComponentName(app, DiemuWidgetProvider::class.java))
                    if (ids == null || ids.isEmpty()) return@post
                    val views = buildViews(app)
                    ids.forEach { manager.updateAppWidget(it, views) }
                }
            }
        }

        internal fun buildViews(context: Context): RemoteViews {
            val app = context.applicationContext
            val views = RemoteViews(app.packageName, R.layout.widget_diemu)
            val recent = RecentContinueStore.read(app)
            if (recent == null) {
                views.setTextViewText(R.id.widget_title, "暂无观看记录")
                views.setTextViewText(R.id.widget_subtitle, "打开叠幕")
                views.setViewVisibility(R.id.widget_poster_box, View.GONE)
                views.setViewVisibility(R.id.widget_progress, View.GONE)
            } else {
                views.setTextViewText(R.id.widget_title, recent.title)
                views.setTextViewText(R.id.widget_subtitle, RecentContinueStore.subtitleLine(recent))
                val bitmap = cachedCoverBitmap(app, recent.cover)
                if (bitmap != null) {
                    views.setViewVisibility(R.id.widget_poster_box, View.VISIBLE)
                    views.setImageViewBitmap(R.id.widget_poster, bitmap)
                } else {
                    views.setViewVisibility(R.id.widget_poster_box, View.GONE)
                    if (recent.cover.startsWith("http://") || recent.cover.startsWith("https://")) fetchCoverAsync(app, recent.cover)
                }
                val permille = RecentContinueStore.progressPermille(recent.positionMs, recent.durationMs)
                if (permille != null) {
                    views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
                    views.setProgressBar(R.id.widget_progress, 1000, permille, false)
                } else {
                    views.setViewVisibility(R.id.widget_progress, View.GONE)
                }
            }
            val launch = Intent(app, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                action = MainActivity.ACTION_SHORTCUT_CONTINUE
            }
            val pending = PendingIntent.getActivity(app, 4101, launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.widget_root, pending)
            return views
        }

        // ---------------- 海报封面：本地缓存同步解码 + 网络异步拉取 ----------------

        private fun cacheFile(context: Context, url: String): File {
            val dir = File(context.filesDir, "widget").apply { mkdirs() }
            val md5 = MessageDigest.getInstance("MD5").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
            return File(dir, "$md5.jpg")
        }

        /** 已缓存的封面（或本地 file:// 截帧）同步解码成小 Bitmap；没有返回 null。 */
        internal fun cachedCoverBitmap(context: Context, url: String): Bitmap? {
            val clean = url.trim()
            if (clean.isEmpty()) return null
            return runCatching {
                val f = cacheFile(context, clean)
                if (f.exists() && f.length() > 0) return@runCatching decodeScaled(f.readBytes())
                if (clean.startsWith("file://")) {
                    val local = File(clean.removePrefix("file://").substringBefore('?'))
                    if (local.exists()) return@runCatching decodeScaled(local.readBytes())
                } else if (clean.startsWith("/")) {
                    val local = File(clean)
                    if (local.exists()) return@runCatching decodeScaled(local.readBytes())
                }
                null
            }.getOrNull()
        }

        private fun decodeScaled(bytes: ByteArray): Bitmap? {
            if (bytes.isEmpty()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 160 && bounds.outHeight / (sample * 2) >= 240) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            val maxW = 180; val maxH = 260
            val scale = minOf(maxW.toFloat() / raw.width, maxH.toFloat() / raw.height, 1f)
            if (scale >= 1f) return raw
            val scaled = Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(1), (raw.height * scale).toInt().coerceAtLeast(1), true)
            if (scaled !== raw) raw.recycle()
            return scaled
        }

        private fun fetchCoverAsync(context: Context, url: String) {
            val now = System.currentTimeMillis()
            val last = coverInFlight[url]
            if (last != null && now - last < CoverRetryMs) return
            coverInFlight[url] = now
            coverIo.execute {
                runCatching {
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 4_000
                        readTimeout = 5_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) DiemuWidget/1.0")
                        setRequestProperty("Accept", "image/*,*/*;q=0.8")
                    }
                    conn.inputStream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        var total = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n); total += n
                            if (total > 2 * 1024 * 1024) break
                        }
                        val bytes = out.toByteArray()
                        if (bytes.isNotEmpty() && decodeScaled(bytes) != null) {
                            cacheFile(context, url).writeBytes(bytes)
                        }
                    }
                    conn.disconnect()
                }.onFailure { coverInFlight.remove(url) }
                updateAll(context)
            }
        }
    }
}
