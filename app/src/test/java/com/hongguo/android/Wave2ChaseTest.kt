package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 第 2 波：追更提醒（后台查新集逻辑 + 设置开关 + 通知点开直达详情页接线）。 */
class Wave2ChaseTest {
    @Test fun newEpisodesOnlyReportsIncreasesForKnownFavorites() {
        val known = mapOf("vod:1" to 12, "anime:2" to 3, "drama:3" to 24)
        val latest = mapOf("vod:1" to 13, "anime:2" to 3, "drama:3" to 24, "vod:new" to 99)
        val updates = ChaseReminder.newEpisodes(known, latest)
        assertEquals(listOf("vod:1" to 13), updates)
        // 首次见到的收藏不算「更新」（调用方记为基线），没有收藏时列表为空。
        assertTrue(ChaseReminder.newEpisodes(emptyMap(), latest).isEmpty())
        assertTrue(ChaseReminder.newEpisodes(known, emptyMap()).isEmpty())
    }

    @Test fun schedulerIsA12HourPersistedJobWithNoHeavyDependency() {
        assertEquals(12L * 60L * 60L * 1000L, ChaseReminder.PERIOD_MS)
        val text = src("ChaseReminder.kt")
        assertTrue(text.contains("JobInfo.Builder(JOB_ID, component)"))
        assertTrue(text.contains("setPeriodic(PERIOD_MS)"))
        assertTrue(text.contains("setPersisted(true)"))
        assertTrue(text.contains("setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)"))
        assertTrue("不引入 WorkManager", !text.contains("androidx.work"))
        val gradle = listOf(File("build.gradle.kts"), File("app/build.gradle.kts")).first { it.exists() }.readText()
        assertFalse("build.gradle 不引入 WorkManager", gradle.contains("androidx.work"))
        assertTrue(text.contains("newEpisodes(stored, latest)"))
        assertTrue(text.contains("CHANNEL_ID"))
        assertTrue(text.contains("EXTRA_KIND"))
    }

    @Test fun manifestDeclaresJobServiceAndBootPermission() {
        val manifest = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).first { it.exists() }.readText()
        assertTrue(manifest.contains("android.permission.RECEIVE_BOOT_COMPLETED"))
        assertTrue(manifest.contains("android:name=\".ChaseCheckJobService\""))
        assertTrue(manifest.contains("android:permission=\"android.permission.BIND_JOB_SERVICE\""))
        assertTrue(manifest.contains("android.permission.POST_NOTIFICATIONS"))
    }

    @Test fun settingsToggleRequestsNotificationPermissionAndWiresScheduler() {
        val my = src("MyScreen.kt")
        assertTrue(my.contains("my_chase_reminder"))
        assertTrue(my.contains("ChaseReminder.setEnabled(context, true)"))
        assertTrue(my.contains("ChaseReminder.setEnabled(context, false)"))
        assertTrue(my.contains("POST_NOTIFICATIONS"))
        assertTrue(my.contains("ActivityResultContracts.RequestPermission()"))
    }

    @Test fun notificationTapOpensVodAnimeOrDramaDetail() {
        val main = src("MainActivity.kt")
        assertTrue(main.contains("pendingChase"))
        assertTrue(main.contains("ChaseReminder.EXTRA_KIND"))
        assertTrue(main.contains("VodRepository.get(this@MainActivity).openVod("))
        assertTrue(main.contains("PluginRepository.get(this@MainActivity).openAnimeSubject("))
        assertTrue(main.contains("model.openLibrary(entry)"))
        assertTrue(main.contains("AppTab.VOD_DETAIL") && main.contains("AppTab.ANIME_DETAIL"))
    }

    @Test fun pluginFavoriteEntriesCarryChaseTargetFields() {
        val src = src("plugin/DetailCapy.kt")
        assertTrue(src.contains("data class PluginFavorite"))
        assertTrue(src.contains("siteId") && src.contains("vodId") && src.contains("ruleName") && src.contains("src"))
        assertTrue(src.contains("toggleFavorite") && src.contains("isFavorite"))
        assertTrue(src.contains("toggleWatched"))
    }

    private fun src(rel: String): String =
        listOf(File("src/main/java/com/hongguo/android/$rel"), File("app/src/main/java/com/hongguo/android/$rel"))
            .firstOrNull { it.exists() }?.readText()
            ?: error("missing $rel")
}
