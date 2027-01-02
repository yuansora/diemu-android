package com.hongguo.android.plugin.spider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** d17：隔离的源码断言（从 app/ 目录运行）。 */
class D17SpiderIsolationSourceTest {
    private val manifest = File("src/main/AndroidManifest.xml").readText()
    private val main = File("src/main/java")

    @Test fun spiderServiceRunsInItsOwnPrivateProcess() {
        val block = Regex("""<service\s+android:name="\.plugin\.spider\.SpiderService"[^>]*/>""").find(manifest)!!.value
        assertTrue(block.contains("android:process=\":spider\""))
        assertTrue(block.contains("android:exported=\"false\""))
        assertFalse(block.contains("permission"))
    }

    @Test fun noNewPermissions() {
        val perms = Regex("""<uses-permission[^>]*android:name="([^"]+)"""").findAll(manifest).map { it.groupValues[1] }.toSet()
        // d16 的权限集合，d17 不加任何权限。
        val d16 = setOf(
            "android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE", "android.permission.POST_NOTIFICATIONS",
            "android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_DATA_SYNC", "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK", "android.permission.WAKE_LOCK", "android.permission.RECEIVE_BOOT_COMPLETED",
            "android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE",
        )
        assertTrue("新增了权限：${perms - d16}", (perms - d16).isEmpty())
    }

    @Test fun pluginCodeIsOnlyLoadedInsideTheSpiderProcess() {
        val loaders = main.walk().filter { it.isFile && it.readText().contains("DexClassLoader(") }.map { it.name }.toList()
        assertEquals(listOf("SpiderService.kt"), loaders)
        val app = File(main, "com/hongguo/android/HongguoApplication.kt").readText()
        assertTrue(app.contains("SpiderService.PROCESS_SUFFIX)) return"))
    }

    @Test fun hostDoesNotShadowPluginClassesAndHidesAppClasses() {
        assertFalse(File(main, "com/github/catvod/spider").exists())
        assertTrue(HostFilterClassLoader.allowed("okhttp3.OkHttpClient"))
        assertTrue(HostFilterClassLoader.allowed("com.github.catvod.crawler.Spider"))
        assertFalse(HostFilterClassLoader.allowed("com.github.catvod.spider.Init"))
        assertFalse(HostFilterClassLoader.allowed("com.hongguo.account.AccountRepository"))
        assertFalse(HostFilterClassLoader.allowed("com.hongguo.android.plugin.VodRepository"))
    }
}
