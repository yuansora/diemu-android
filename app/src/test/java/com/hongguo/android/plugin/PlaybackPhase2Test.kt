package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 播放器重做包 Phase 2：跳过片头片尾 + 画中画（PiP）+ 动漫超清锐化（Anime4K Restore/Clamp 风格轻量 GLSL）。
 */
class PlaybackPhase2Test {
    private fun src(path: String): String =
        listOf(File("src/main/java/com/hongguo/android/$path"), File("app/src/main/java/com/hongguo/android/$path"))
            .first { it.exists() }.readText()

    // ---------------- 跳过片头片尾（纯逻辑） ----------------

    @Test fun skipOptionsAreZero60_85_90_120AndCycleAround() {
        assertEquals(listOf(0, 60, 85, 90, 120), PlaybackSkipPolicy.Options)
        assertEquals(60, PlaybackSkipPolicy.next(0))
        assertEquals(0, PlaybackSkipPolicy.next(120))
        assertEquals(85, PlaybackSkipPolicy.next(60))
        assertEquals(90, PlaybackSkipPolicy.next(85))
        assertEquals(120, PlaybackSkipPolicy.next(90))
        assertEquals("关闭", PlaybackSkipPolicy.label(0))
        assertEquals("85 秒", PlaybackSkipPolicy.label(85))
        assertEquals("非法档位按关闭处理", 0, PlaybackSkipPolicy.normalize(33))
        assertEquals("关闭", PlaybackSkipPolicy.label(33))
    }

    @Test fun introSkipButtonOnlyWithinIntroAndNotOnTinyVideos() {
        // 85 秒片头：进度 5 秒 → 显示跳过按钮；已到 84 秒 → 不再显示；片头 85 秒但视频只有 60 秒 → 不显示。
        assertTrue(PlaybackSkipPolicy.canSkipIntro(positionMs = 5_000, durationMs = 1_440_000, introSeconds = 85))
        assertTrue(PlaybackSkipPolicy.canSkipIntro(positionMs = 0, durationMs = 0, introSeconds = 60))
        assertFalse(PlaybackSkipPolicy.canSkipIntro(positionMs = 84_000, durationMs = 1_440_000, introSeconds = 85))
        assertFalse(PlaybackSkipPolicy.canSkipIntro(positionMs = 10_000, durationMs = 60_000, introSeconds = 85))
        assertFalse("关掉片头跳过不显示按钮", PlaybackSkipPolicy.canSkipIntro(positionMs = 1_000, durationMs = 1_440_000, introSeconds = 0))
        assertEquals(85_000L, PlaybackSkipPolicy.introTargetMs(85))
        assertEquals(0L, PlaybackSkipPolicy.introTargetMs(0))
        // 点击跳过片头后 seek 到 85 秒的位置，按钮随之消失。
        assertFalse(PlaybackSkipPolicy.canSkipIntro(positionMs = 85_000, durationMs = 1_440_000, introSeconds = 85))
    }

    @Test fun outroAutoNextTriggersAtDurationMinusOutroWithGuards() {
        val duration = 1_440_000L
        val outro = 90
        // 剩 91 秒还没到；剩 90 秒及以后触发自动下一集。
        assertFalse(PlaybackSkipPolicy.shouldAutoNextAtOutro(duration - 91_000, duration, outro, hasNext = true))
        assertTrue(PlaybackSkipPolicy.shouldAutoNextAtOutro(duration - 90_000, duration, outro, hasNext = true))
        assertTrue(PlaybackSkipPolicy.shouldAutoNextAtOutro(duration - 30_000, duration, outro, hasNext = true))
        // 没有下一集不切；没设片尾不切；时长未知不切；太短的视频（<= 片尾 + 5 秒）不切，避免刚播就跳。
        assertFalse(PlaybackSkipPolicy.shouldAutoNextAtOutro(duration - 30_000, duration, outro, hasNext = false))
        assertFalse(PlaybackSkipPolicy.shouldAutoNextAtOutro(duration - 30_000, duration, 0, hasNext = true))
        assertFalse(PlaybackSkipPolicy.shouldAutoNextAtOutro(10_000, 0, outro, hasNext = true))
        assertFalse(PlaybackSkipPolicy.shouldAutoNextAtOutro(60_000, 95_000, outro, hasNext = true))
        assertFalse(PlaybackSkipPolicy.shouldAutoNextAtOutro(95_000, 95_000, outro, hasNext = true))
    }

    @Test fun perWorkOverrideFallsBackToGlobalDefault() {
        assertEquals(85, PlaybackSkipPolicy.effective(globalSeconds = 85, workOverride = -1))
        assertEquals(120, PlaybackSkipPolicy.effective(globalSeconds = 85, workOverride = 120))
        assertEquals("单剧设了关闭(0)优先于全局 85", 0, PlaybackSkipPolicy.effective(globalSeconds = 85, workOverride = 0))
        assertEquals(0, PlaybackSkipPolicy.effective(globalSeconds = 0, workOverride = -1))
    }

    // ---------------- 跳过片头片尾 / PiP / 锐化接线 ----------------

    @Test fun skipIntroAndOutroUiIsRemovedFromBothPlayersAndSettings() {
        // 第 5 波（settings-polish）：用户明确不要跳过片头片尾——UI 与播放器接线全部移除，底层偏好保留兼容读空。
        for (file in listOf("plugin/PluginPlayerScreens.kt", "plugin/VodScreens.kt")) {
            val text = src(file)
            for (gone in listOf("readIntroSkip", "readOutroSkip", "readSkipMode", "writeSkipMode",
                "PlaybackSkipPolicy", "introSkipSeconds", "outroSkipSeconds", "skipMode")) {
                assertFalse("$file 仍有跳过接线 $gone", text.contains(gone))
            }
        }
        val player = src("plugin/PluginLandscapePlayer.kt")
        for (gone in listOf("plugin_player_skip_intro", "plugin_player_skip_outro", "plugin_player_skip_window",
            "plugin_player_skip_intro_setting", "plugin_player_skip_outro_setting", "introSkipSeconds", "skipMode")) {
            assertFalse("播放器仍有跳过 UI $gone", player.contains(gone))
        }
        val settings = src("MyScreen.kt")
        assertFalse("设置页不再有片头跳过选项", settings.contains("settings_intro_skip") || settings.contains("settings_outro_skip"))
        assertFalse("设置页不再读写全局跳过", settings.contains("writeGlobalIntroSkip") || settings.contains("writeGlobalOutroSkip"))
        assertFalse("详情页不再有跳过弹窗", src("plugin/DetailCapyUi.kt").contains("DetailSkipDialog"))
        // 兼容层仍在（旧偏好读空不崩）
        val policy = src("plugin/PluginPlayerPolicy.kt")
        assertTrue(policy.contains("fun readIntroSkip") && policy.contains("fun readOutroSkip") && policy.contains("fun readSkipMode"))
    }

    @Test fun pipIsWiredForPluginPlayersWithAutoEnterAndTopBarButton() {
        for (file in listOf("plugin/PluginPlayerScreens.kt", "plugin/VodScreens.kt")) {
            val text = src(file)
            assertTrue("$file 用系统画中画助手", text.contains("rememberPlayerPictureInPicture("))
            assertTrue("$file 自动进入画中画开关接线", text.contains("autoEnterEnabled = autoPip && race.winner != null && !panelOpen"))
            assertTrue("$file 画中画比例用画面尺寸", text.contains("videoWidth = playback.videoWidth"))
            assertTrue("$file 顶栏 PiP 按钮可用条件", text.contains("pipSupported = pip.supported && race.winner != null && !panelOpen"))
            assertTrue("$file 接上进入 PiP 动作", text.contains("onEnterPiP = enterPip"))
        }
        val player = src("plugin/PluginPlayer.kt")
        assertTrue("播放状态记录画面尺寸", player.contains("onVideoSizeChanged") && player.contains("state.videoWidth = videoSize.width"))
        assertTrue("只订阅自动画中画相关开关", player.contains("autoPictureInPicture && !s.backgroundPlayback"))
        val landscape = src("plugin/PluginLandscapePlayer.kt")
        assertTrue("顶栏 PiP 按钮", landscape.contains("\"plugin_player_pip\""))
        assertTrue("PiP 图标", landscape.contains("AppIcons.PictureInPicture"))
        assertTrue("设置页自动进入画中画开关仍在", src("MyScreen.kt").contains("settings_auto_pip"))
    }

    // ---------------- Anime4K 风格轻量锐化 ----------------

    @Test fun animeSharpenKernelIsNormalizedEdgeEnhancement() {
        val effect = AnimeSharpenEffect()
        val conv = effect.getConvolution(0L)
        assertEquals(-1.5f, conv.domainStart())
        assertEquals(1.5f, conv.domainEnd())
        // 3 个采样偏移 -1 / 0 / +1 的权重：中心 > 1，两侧为负，总和 = 1（不改变整体亮度）。
        val left = conv.value(-1f)
        val center = conv.value(0f)
        val right = conv.value(1f)
        assertTrue("中心增强 $center", center > 1f)
        assertTrue("邻域负权反锐化 $left", left < 0f && right < 0f)
        assertEquals("核权重和必须为 1", 1f, left + center + right, 1e-4f)
        assertTrue("轻度强度：邻域不超过中心的一半", kotlin.math.abs(left) < center / 2f)
        assertEquals("域外权重为 0", 0f, conv.value(2f), 0f)
        assertEquals(effect, AnimeSharpenEffect(AnimeSharpenEffect.DefaultAmount))
    }

    @Test fun sharpenToggleIsWiredIntoPlayerAndSettingsDefaultOff() {
        val player = src("plugin/PluginPlayer.kt")
        assertTrue("ExoPlayer 挂视频效果", player.contains("player.setVideoEffects("))
        assertTrue("开关打开才用轻量锐化", player.contains("if (sharpen) listOf(AnimeSharpenEffect()) else emptyList()"))
        for (file in listOf("plugin/PluginPlayerScreens.kt", "plugin/VodScreens.kt")) {
            val text = src(file)
            assertTrue("$file 读动漫锐化开关", text.contains("PluginPlayerPrefs.readSharpen(context)"))
            assertTrue("$file 把开关传给播放器", text.contains("rememberPluginPlayer(sharpen = sharpen)"))
        }
        val settings = src("MyScreen.kt")
        assertTrue("设置页动漫超清锐化开关", settings.contains("settings_anime_sharpen"))
        assertTrue("设置页写入锐化开关", settings.contains("PluginPlayerPrefs.writeSharpen(context, it)"))
        val policy = src("plugin/PluginPlayerPolicy.kt")
        assertTrue("锐化开关默认关", policy.contains("getBoolean(KEY_SHARPEN, false)"))
        // media3-effect 依赖（SeparableConvolution）在依赖清单里。
        val gradle = listOf(File("build.gradle.kts"), File("app/build.gradle.kts")).first { it.exists() && it.readText().contains("media3-exoplayer") }.readText()
        assertTrue("需要 media3-effect 依赖", gradle.contains("androidx.media3:media3-effect:1.8.0"))
    }
}
