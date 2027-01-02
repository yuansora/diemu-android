package com.hongguo.android

import com.hongguo.android.plugin.DirectFallback
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy

/** 紧急修复回归：内置规则空列表路径、主线程网络异常、代理回退、Toast 去重/不挡点击、UI 去啰嗦。 */
class Wave2SteeringTest {
    private fun src(rel: String): String =
        listOf(File("src/main/java/com/hongguo/android/$rel"), File("app/src/main/java/com/hongguo/android/$rel"))
            .firstOrNull { it.exists() }?.readText() ?: error("missing $rel")

    @Test fun noticeGuardDedupesIdenticalMessageWithinWindowAndAllowsLater() {
        var now = 1_000L
        val guard = NoticeGuard(windowMs = 1_200L) { now }
        assertTrue(guard.accept("体检完成：0/3 可用"))
        assertFalse("窗口内同一句只放一条", guard.accept("体检完成：0/3 可用"))
        assertTrue("不同文案正常放行", guard.accept("其他提示"))
        now += 1_201L
        assertTrue("窗口外可以再显示", guard.accept("体检完成：0/3 可用"))
    }

    @Test fun mainSnackbarDismissesPreviousAndDoesNotBlockTouches() {
        val main = src("MainActivity.kt")
        assertTrue(main.contains("NoticeGuard()"))
        // 第 4.1 刀（用户明确「不要用原生的」）：轻提示走自定义非触摸胶囊 AppNoticeCapsule，
        // 可撤销提示走独立小胶囊 Popup；绝不铺全宽 SnackbarHost，全仓零原生 Toast。
        assertFalse("不再用原生 Toast", main.contains("Toast.makeText"))
        assertTrue("轻提示走自定义非触摸胶囊", main.contains("AppNoticeCapsule(this)") && main.contains("noticeCapsule.show(this@MainActivity, msg"))
        val capsule = src("AppNotice.kt")
        assertTrue("胶囊是独立 PopupWindow 且不可触摸 / 不可聚焦", capsule.contains("PopupWindow") &&
            capsule.contains("isTouchable = false") && capsule.contains("isFocusable = false") &&
            capsule.contains("FLAG_NOT_TOUCHABLE") && capsule.contains("FLAG_NOT_FOCUSABLE"))
        assertFalse("不再渲染全宽 app_snackbar 宿主", main.contains("app_snackbar"))
        assertTrue("可撤销提示走独立小胶囊", main.contains("app_undo_pill"))
        val source = src("NoticeGuard.kt")
        assertTrue(source.contains("class NoticeGuard"))
    }

    @Test fun healthCheckRunsOnIoAndShowsRealExceptionClass() {
        val vh = src("plugin/VodHealthManager.kt")
        assertTrue("fetch 在 IO 线程执行", vh.contains("runInterruptible(Dispatchers.IO)"))
        assertTrue("checkAll 在 IO 线程执行", vh.contains("suspend fun checkAll(") && vh.contains("withContext(Dispatchers.IO)"))
        assertTrue("真实异常类名兜底", vh.contains("e::class.java.simpleName"))
        assertFalse("不再吞成无信息的连接失败", vh.contains("?: \"连接失败\""))
        val repo = src("plugin/VodRepository.kt")
        assertTrue("checkVodHealthNow 包 withContext(Dispatchers.IO)", repo.contains("suspend fun checkVodHealthNow(): Int = withContext(Dispatchers.IO)"))
        val sh = src("plugin/SourceHealth.kt")
        assertTrue(sh.contains("runInterruptible(Dispatchers.IO)"))
        val pr = src("plugin/PluginRepository.kt")
        assertTrue(pr.contains("runInterruptible(Dispatchers.IO) { requestSearch(rule, keyword) }"))
        // 全仓不允许再出现没写 Dispatcher 的 runInterruptible {。
        val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.exists() }
        val offenders = root.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().contains("runInterruptible {") }.map { it.name }.toList()
        assertTrue("仍有缺少 Dispatcher 的 runInterruptible：$offenders", offenders.isEmpty())
    }

    @Test fun directFallbackOnlyRetriesNetworkFailuresAndUsesNoProxyClient() {
        val proxied = OkHttpClient.Builder().proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 9))).build()
        assertTrue(DirectFallback.canRetry(proxied, IOException("connection reset")))
        assertFalse("HTTP 状态错误不重试", DirectFallback.canRetry(proxied, IOException("HTTP 500")))
        assertFalse("已经直连的 client 不重复重试", DirectFallback.canRetry(DirectFallback.directOf(proxied), IOException("reset")))
        assertEquals(Proxy.NO_PROXY, DirectFallback.directOf(proxied).proxy)

        val repo = src("plugin/PluginRepository.kt")
        assertTrue("搜索 / 影视 / 章节请求走网络失败直连回退", repo.contains("DirectFallback.execute(client, request)"))
        val vh = src("plugin/VodHealthManager.kt")
        assertTrue("体检请求走直连回退", vh.contains("DirectFallback.execute(client, request)"))
        val sh = src("plugin/SourceHealth.kt")
        assertTrue("源体检请求走直连回退", sh.contains("DirectFallback.execute(client(http), request)"))
        val probe = src("plugin/StreamProbe.kt")
        assertTrue("播放探测走直连回退", probe.contains("DirectFallback.directOf(client)"))
        // 规则自带 directConnection（囧次元等）时使用 NO_PROXY 直连 client；播放探测（首分片可达性）已覆盖直连回退。
        val models = src("plugin/PluginModels.kt")
        assertTrue("规则级 directConnection 策略保留", models.contains("val directConnection: Boolean = false"))
    }

    @Test fun sourceManagerCopyIsConciseAndToastIsShort() {
        val manager = src("plugin/SourceManagerScreen.kt")
        listOf(
            "抽样 m3u8 检查 #EXTM3U；异常/超时只排队尾，不删源",
            "支持苹果CMS、TVBox 配置与 jar 爬虫，暂不支持 Python / JS 爬虫。",
            "只追加新站点，不碰你自建的源和启停开关",
            "订阅公开 TVBox 配置或苹果CMS JSON 列表；每 24 小时静默拉新合并一次。",
            "兼容 Kazumi 规则（XPath 模式），可粘贴 JSON 或填规则地址。",
            "可选数据源",
            "只影响首页的短剧源，是可选的账号；叠幕主账号是「我的」右上角头像，两者互不干扰。",
            "确定播放不了的会自动移除，检查完告诉你",
            "每天首次打开 App 时会在后台检查一次已导入规则的更新。",
        ).forEach { assertFalse("源管理仍有啰嗦文案：$it", manager.contains(it)) }
        assertTrue("体检 Toast 文案精简为 0/3 可用", manager.contains("notice(\"体检完成：\$passed/\$total 可用\")"))
        assertTrue("短剧账号标题精简", manager.contains("title = BrandText.account"))
    }

    @Test fun otherSettingsPagesDropVerboseFootersAndSubtitles() {
        val my = src("MyScreen.kt")
        listOf(
            "全局默认；在播放器选集面板里可给当前作品单独设置。",
            "轻量 Anime4K Restore/Clamp 风格 3×3 可分离锐化",
            "所选清晰度不可用时自动匹配相近档位。",
            "弹幕显示样式可在播放页调整。",
            "长按画面可临时加速；长按后下滑锁定倍速，再次长按下滑解除。",
            "settings_storage_privacy",
        ).forEach { assertFalse("设置页仍有啰嗦 footer：$it", my.contains(it)) }
        val editor = src("PageEditor.kt")
        assertFalse(editor.contains("长按左侧 ≡ 上下拖动排序"))
    }

    @Test fun offlineDownloadCoversWifiConcurrencyFormatsAndControls() {
        assertEquals(1, MIN_CONCURRENT_DOWNLOADS)
        assertEquals(2, DEFAULT_MAX_CONCURRENT)
        assertEquals(3, MAX_CONCURRENT_DOWNLOADS)
        val defaults = DownloadSettings()
        assertTrue("默认仅 Wi-Fi 下载", defaults.wifiOnly)
        assertEquals(2, defaults.maxConcurrent)
        assertEquals(DownloadFormat.MP4, defaults.format)
        assertEquals(listOf(DownloadFormat.MP4, DownloadFormat.THREE_GP), DownloadFormat.entries.toList())
        val screens = src("DownloadScreens.kt")
        assertTrue(screens.contains("download_wifi_only"))
        assertTrue(screens.contains("download_concurrent_1") || screens.contains("download_concurrent_\$count"))
        assertTrue(screens.contains("listOf(1 to \"1 集\"") && screens.contains("3 to \"3 集\""))
        val manager = src("OfflineDownloadManager.kt")
        assertTrue(manager.contains("fun pause(id: String)") && manager.contains("fun resume(id: String)"))
        assertTrue(manager.contains("fun retry(id: String)") && manager.contains("fun delete(id: String)"))
        assertTrue(manager.contains("MAX_CONCURRENT_DOWNLOADS = 3"))
        assertTrue("支持 m3u8 / mp4 源准备", manager.contains("prepareSource"))
        val downloadScreens = src("DownloadScreens.kt")
        assertTrue(downloadScreens.contains("progress") || downloadScreens.contains("LinearProgressIndicator"))
    }
}
