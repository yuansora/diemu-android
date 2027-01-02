package com.hongguo.android

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import com.hongguo.account.AccountRepository
import com.hongguo.api.playback.AndroidPlaybackProfile
import com.hongguo.api.service.AppSource
import com.hongguo.api.service.PlaybackDevice
import com.hongguo.api.util.Config
import coil.ImageLoader
import coil.ImageLoaderFactory
import java.security.SecureRandom

class HongguoApplication : Application(), ImageLoaderFactory {
    /** The media and account requesters share lifecycle, never credentials or device identity. */
    val accountRepository: AccountRepository by lazy { AccountRepository(this) }

    // Phone and TV activities hand off the same device-level viewing session.
    internal val watchStats by lazy { WatchStatsStore(this) }
    internal val watchTimeTracker by lazy { WatchTimeTracker(watchStats) }

    /**
     * sync17：和 Coil 默认单例同一个构建（ImageLoader.Builder(context).build()，其余配置全默认），只多挂一个
     * 加载监听，给详情页海报取色在后台预取（PosterColor.kt）。不改任何解码 / 缓存 / 过渡行为。
     */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .eventListener(PosterColorPrefetch(this))
        // d20：豆瓣图床防盗链（无 Referer 返回 418），按域名补 Referer / UA，见 ImageHotlink。
        .okHttpClient { okhttp3.OkHttpClient.Builder().addInterceptor(ImageHotlink.interceptor).build() }
        .build()

    override fun onCreate() {
        super.onCreate()
        // d17：爬虫插件进程只跑插件，不初始化叠幕自己的账号 / 播放身份 / 记录导入（这些数据不进那个进程的内存）。
        if (getProcessName().endsWith(com.hongguo.android.plugin.spider.SpiderService.PROCESS_SUFFIX)) return
        // 叠幕：首次启动在后台从同签名的旧红果导入记录，和开屏动画并行（红果桥接版里这一步什么也不做）。
        // beta 10：Sentry（DSN 为空时不初始化；正式包可在设置里关）。
        Telemetry.init(this)
        LegacyLibraryImport.start(this)
        if (getProcessName() == packageName) RemoteAdminRuntime.init(this)
        DeviceTier.init(this)
        val preferences = getSharedPreferences("installation", MODE_PRIVATE)
        val deviceId = preferences.getString("device_id", null) ?: run {
            val random = SecureRandom()
            val number = (random.nextLong().ushr(1) % 9_000_000_000_000_000L) + 1_000_000_000_000_000L
            number.toString().also { preferences.edit().putString("device_id", it).apply() }
        }
        val hardware = AndroidPlaybackProfile.Hardware(Build.MODEL, Build.BRAND, Build.MANUFACTURER)
        AndroidPlaybackProfile.setCurrentHardware(hardware)
        val config = assets.open("upstream.json").bufferedReader().use { it.readText() }
        Config.initialize(config, cacheDir.resolve("media").absolutePath, deviceId, hardware)
        AppSource.initializePlaybackIdentityStorage(noBackupFilesDir, hardware)
        PlaybackDevice.initializeRecommendationIdentityStorage(noBackupFilesDir, hardware)
        registerActivityLifecycleCallbacks(RecommendationVisibility())
    }

    private class RecommendationVisibility : Application.ActivityLifecycleCallbacks {
        private val visibleActivities = mutableSetOf<Activity>()

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            // Allow initial recommendation loading before the first Activity reaches onStart.
            markVisible(activity)
        }

        override fun onActivityStarted(activity: Activity) = markVisible(activity)
        override fun onActivityStopped(activity: Activity) = markHidden(activity)
        override fun onActivityDestroyed(activity: Activity) = markHidden(activity)
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        private fun markVisible(activity: Activity) {
            // The isolated login process only hosts its WebView.
            if (activity is OfficialLoginActivity) return
            if (visibleActivities.add(activity) && visibleActivities.size == 1) {
                PlaybackDevice.setRecommendationForeground(true)
            }
        }

        private fun markHidden(activity: Activity) {
            if (visibleActivities.remove(activity) && visibleActivities.isEmpty()) {
                PlaybackDevice.setRecommendationForeground(false)
            }
        }
    }
}
