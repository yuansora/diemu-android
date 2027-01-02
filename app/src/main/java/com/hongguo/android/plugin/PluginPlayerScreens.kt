package com.hongguo.android.plugin

import io.github.suqi8.coui.kmp.icon.extended.Playlist
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.android.AppTab
import com.hongguo.android.HongguoViewModel
import com.hongguo.android.PlayerSeekBar
import com.hongguo.android.rememberPlayerPictureInPicture
import com.hongguo.android.ui.coui.CouiLazyColumn
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.ExpandLess
import io.github.suqi8.coui.kmp.icon.extended.ExpandMore
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.FavoritesFill
import io.github.suqi8.coui.kmp.icon.extended.Forward
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private val White = Color.White

@Composable
internal fun OverlayButton(text: String, onClick: () -> Unit) {
    TextButton(text, onClick = onClick, colors = ButtonDefaults.textButtonColorsTransparent(), minWidth = 0.dp)
}

@Composable
internal fun BufferingSpinner() {
    CircularProgressIndicator(size = 28.dp, strokeWidth = 2.dp,
        colors = ProgressIndicatorDefaults.loadingViewColors(foregroundColor = White, backgroundColor = Color.Transparent))
}

/** 嗅探等待上限（动漫 / 影视网页源）。d11 删掉了电视直播播放页。 */
internal const val SniffTimeoutMs = 20_000L

@Composable
internal fun BoxScope.SniffingOverlay(key: String, attempt: Int) {
    var seconds by remember(key, attempt) { mutableIntStateOf(0) }
    LaunchedEffect(key, attempt) { while (true) { delay(1_000); seconds++ } }
    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
        BufferingSpinner()
        Text(if (seconds < 6) "正在解析视频地址…" else "仍在解析（${seconds}s / ${SniffTimeoutMs / 1000}s）", color = White.copy(alpha = .9f),
            style = COUITheme.textStyles.bodyS)
    }
}

/**
 * 动漫播放页：先用不可见 WebView 嗅探剧集页的视频地址（同 Kazumi），再交给 Media3 播放（带规则的 UA / Referer）。
 * 每 5 秒、换集与离开时记一次进度（独立的动漫观看记录）；播完自动下一集。
 */
@Composable
internal fun AnimePlayerScreen(model: HongguoViewModel) {
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val request by repo.animePlay.collectAsStateWithLifecycle()
    // 播放器 Phase 2：动漫超清锐化（设置 → 播放里开关，默认关；关时 ExoPlayer 不创建任何 GL 后期）。
    val sharpen = remember(context) { PluginPlayerPrefs.readSharpen(context) }
    // 第 3 波：优先软解开关（rememberPluginPlayer 内部读）+ 夜间音量。
    val (player, playback) = rememberPluginPlayer(sharpen = sharpen)
    val nightVolume = remember(context) { PluginPlayerPrefs.readNightVolume(context) }
    LaunchedEffect(nightVolume) { player.volume = PluginNightVolume.effectiveVolume(nightVolume) }
    // 播放器 Phase 2：系统画中画（自动进入开关 + 顶栏 PiP 按钮）。
    val autoPip = rememberPluginAutoPip(model)
    val fullScreen = rememberFullScreenController(forceLandscape = true)
    val close = { fullScreen.exitToPortraitThen { model.closePluginPage(AppTab.ANIME_PLAYER) } }
    val req = request
    val rule = req?.let { repo.ruleOf(it.item.ruleName) }
    val episode = req?.roads?.getOrNull(req.road)?.episodes?.getOrNull(req.episode)
    if (req != null && episode != null) EpisodeFrameCapture(player, req.artwork, episode.name, req.item.name)
    if (req == null || rule == null || episode == null) {
        Box(Modifier.fillMaxSize()) { PromptText("没有正在播放的剧集") }
        return
    }
    // d19：以「这次播放请求」为键（换集 / 重新播放才变）；自动换线路改的是 req.road，不让整页重来。
    val episodeKey = "${req.item.src}#${req.token}"
    var attempt by remember { mutableIntStateOf(0) }
    var panelOpen by remember { mutableStateOf(false) }
    val memoryKey = "a:" + animeHistoryId(req.item.ruleName, req.item.src)
    val race = remember(episodeKey, attempt) {
        RoadRace(roadCandidates(req.roads, req.road, req.episode, RoadMemory.get(context, memoryKey, req.roads), req.pinned))
    }
    var hint by remember { mutableStateOf<String?>(null) }
    val sniffing = race.winner == null && !race.exhausted
    val single = race.candidates.size <= 1
    val sniffError = if (race.exhausted) (if (race.candidates.size > 1) "所有线路都没有解析到视频地址（规则可能已失效）"
        else "没有解析到视频地址（规则可能已失效）") else null
    val roadName = { r: Int -> req.roads.getOrNull(r)?.name ?: "线路${r + 1}" }
    // 播放器重做包：倍速（长按 2.0× 不改写保存的默认倍速）、横屏手势设置。第 3 波：每部作品记住倍速 / 画面比例。
    val workName = req.item.name
    val speedState = remember(context, workName) { PluginSpeedState(PluginPlayerPrefs.readSpeed(context, workName)) { PluginPlayerPrefs.writeSpeed(context, workName, it) } }
    val aspectState = remember(context, workName) { PluginAspectState(PluginPlayerPrefs.readAspect(context, workName)) { PluginPlayerPrefs.writeAspect(context, workName, it) } }
    val gestureSettings = rememberPluginGestureSettings(model)
    val autoPlayNext = rememberPluginAutoPlayNext(model)
    val backgroundAudio = rememberPluginBackgroundPlayback(model)
    val subtitleStyle = remember(context) { PluginPlayerPrefs.readSubtitleStyle(context) }
    var subtitle by remember(context, workName) { mutableStateOf(PluginPlayerPrefs.readSubtitle(context, workName)) }
    val latestSubtitle by rememberUpdatedState(subtitle)
    // 第 3 波：睡眠定时（到点暂停并提示）。
    val sleepTimer = rememberPluginSleepTimer(player) { hint = it }
    val pip = rememberPlayerPictureInPicture(
        autoEnterEnabled = autoPip && race.winner != null && !panelOpen,
        playing = playback.playing,
        videoWidth = playback.videoWidth,
        videoHeight = playback.videoHeight,
        onTogglePlay = { if (player.isPlaying) player.pause() else player.play() },
    )
    val appNotice = com.hongguo.android.LocalAppNotice.current
    val enterPip: () -> Unit = { if (!pip.enter()) appNotice("当前无法进入画中画") }
    val scope = rememberCoroutineScope()
    val activeRace by rememberUpdatedState(race)
    // 第 3 波：当前起播媒体（选 / 清外挂字幕时按当前进度重开）；截当前视频帧存相册。
    var currentMedia by remember(episodeKey) { mutableStateOf<PluginCurrentMedia?>(null) }
    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            PluginSubtitles.takePermission(context, uri)
            val name = PluginSubtitles.displayName(context, uri)
            val format = PluginSubtitleFormat.fromFileName(name)
            if (format == null) appNotice("只支持 .srt / .vtt / .ass 字幕")
            else {
                val sub = PluginSubtitle(uri.toString(), format, name)
                subtitle = sub
                PluginPlayerPrefs.writeSubtitle(context, workName, sub)
                currentMedia?.let { m -> player.playUrl(context, m.url, m.userAgent, m.referer, player.currentPosition.coerceAtLeast(0), m.headers, listOf(sub), startPlaying = player.playWhenReady) }
            }
        }
    }
    // 线路胜出（嗅探到地址，多线路时还通过了首分片探测）：记下线路记忆 / 优选项，从「作品 + 集」的续播位置起播。
    // [alreadyWon] = 这条路是 promoteUnverified 已经判胜出的（它自己已把 winner 设好，不能再调 win）。
    val playResolved: (Int, Int, String, Boolean) -> Unit = { road, ep, url, alreadyWon ->
        if (alreadyWon || race.win(road)) {
            race.switchedFrom?.let { hint = "已自动切换至${roadName(road)}" }
            // beta 10：续播位置取最新请求里的（自动换线时是切换那一刻的进度）；没有就按「作品 + 集」从跨源进度表取（回退 3 秒）。
            val latest = repo.animePlay.value ?: req
            val epObj = req.roads.getOrNull(road)?.episodes?.getOrNull(ep)
            val resume = if (latest.fromStart || req.fromStart) 0L else latest.resumeMs.takeIf { it > 0 }
                ?: epObj?.let { EpisodeProgress.resumeAt(req.item.name, it.name, req.roads[road].episodes.size) } ?: 0L
            if (road != req.road || ep != req.episode) repo.setAnimeRoadSilently(road, ep, resume)
            RoadMemory.put(context, memoryKey, req.roads[road].name)
            // beta 11：这条规则真的播通了，记下 (作品 -> 规则)，下次搜索 / 详情优先展示它。
            PreferredSources.remember(req.item.name, "a:${req.item.ruleName}")
            currentMedia = PluginCurrentMedia(url, rule.userAgent, rule.referer)
            player.playUrl(context, url, rule.userAgent, rule.referer, resume, subtitles = listOfNotNull(latestSubtitle))
        }
    }
    // 嗅探到的地址先过首分片探测（仅多线路；只有一条线路直接播）：m3u8 验 #EXTM3U 文本 + 首个媒体分片可达。
    // 通不过的记 unverified（CDN 对探测请求回 403 但播放器带 UA 能放的情况保留），等别的线路都没胜出时直接试播。
    val softUrls = remember(episodeKey, attempt) { androidx.compose.runtime.mutableStateMapOf<Int, String>() }
    // 第 3 波（真机反馈「减少死等黑屏」）：任一线路拿到可用地址立即起播，其余线路后台继续解析备选；
    // 起播后若报错 / 卡顿，failOver 照旧自动换下一条并从 (pos − 3s) 续播。
    // 首分片探测放在后台记录可达性，不再阻塞起播。
    val submitFound: (Int, Int, String) -> Unit = { road, ep, url ->
        scope.launch { runCatching { StreamProbe.probe(repo.http, url, if (rule.referer.isNotBlank()) mapOf("Referer" to rule.referer) else emptyMap()) } }
        playResolved(road, ep, url, false)
    }
    LaunchedEffect(episodeKey, attempt) {
        playback.error = null
        player.stop()
        player.clearMediaItems()
    }
    // 播放出错（HTTP 403 / 404 / 断连等），或缓冲连续卡住 8 秒没前进：换下一条线路，严格从 (当前进度 − 3 秒) 接着播；
    // 观看记录仍按当前真实位置 pos 记（不回退记录）。
    val failOver = {
        val pos = player.currentPosition.coerceAtLeast(0)
        if (pos > 0) repo.recordAnimeProgress(req, pos, player.duration.coerceAtLeast(0))
        if (race.dropWinner()) {
            playback.error = null
            player.stop(); player.clearMediaItems()
            repo.setAnimeRoadSilently(req.road, req.episode, failoverResumeMs(pos))
        }
    }
    LaunchedEffect(playback.error, race.winner) { if (playback.error != null && race.winner != null && race.hasMore) failOver() }
    LaunchedEffect(playback.buffering, race.winner) {
        if (playback.buffering && race.winner != null) {
            val at = player.currentPosition
            delay(PluginStallFailoverMs)
            if (playback.buffering && player.currentPosition == at && race.hasMore) failOver()
        }
    }
    LaunchedEffect(hint) { if (hint != null) { delay(2_600); hint = null } }
    // beta 10（用户 20:49「观看页没有记录」）：d19 重写线路竞速时把动漫播放页的进度记录整段删掉了，补回：
    // 播放中每 5 秒记一次；换集 / 离开时再记一次（写动漫观看记录 + 跨源进度表）。
    val currentReq by androidx.compose.runtime.rememberUpdatedState(req)
    LaunchedEffect(episodeKey) {
        while (true) {
            delay(5_000)
            if (player.isPlaying) repo.recordAnimeProgress(currentReq, player.currentPosition, player.duration.coerceAtLeast(0))
        }
    }
    androidx.compose.runtime.DisposableEffect(episodeKey) {
        onDispose {
            val r = repo.animePlay.value?.takeIf { it.token == req.token } ?: req
            if (player.currentMediaItem != null && player.currentPosition > 0) repo.recordAnimeProgress(r, player.currentPosition, player.duration.coerceAtLeast(0))
        }
    }
    WatchTimeEffect(model, player)
    PlaybackTelemetry("$episodeKey#$attempt", "anime_rule", rule.baseUrl, playback.playing, race.exhausted,
        playback.error?.takeIf { !race.hasMore })
    // 手动换线路：先记下当前进度，再换到新线路上的同一集（续播由上面的跨源进度表接上，回退 3 秒）。
    val switchRoadKeep = { road: Int -> switchAnimeRoadKeepingProgress(repo, player, req, road) }
    // d21 的 unverified 线路：别的线路都没胜出时按候选顺序拿来试播。
    val probingNow = race.probing()
    LaunchedEffect(probingNow.isEmpty(), race.winner, race.unverified) {
        if (probingNow.isEmpty() && race.winner == null) race.promoteUnverified()?.let { (road, url) ->
            val ep = race.candidates.firstOrNull { it.first == road }?.second ?: req.episode
            playResolved(road, ep, url, true)
        }
    }
    // 2027-01-01 紧急修复：预检没过的地址记下后短暂宽限，仍没人胜出就直接让播放器试播，不傻等其余线路嗅探超时。
    LaunchedEffect(race.winner, race.unverified) {
        if (race.winner == null && race.unverified.isNotEmpty()) {
            delay(220)
            if (race.winner == null) race.promoteUnverified(force = true)?.let { (road, url) ->
                val ep = race.candidates.firstOrNull { it.first == road }?.second ?: req.episode
                playResolved(road, ep, url, true)
            }
        }
    }
    val roadEpisodes = req.roads[req.road].episodes
    val hasNextEpisode = req.episode + 1 < roadEpisodes.size
    // 第 4 波：底部无边框选集剧照带的每集封面（本地截帧 / 远端单集图，拿不到显示集名占位）。
    val episodeCovers = rememberEpisodeCovers(req.artwork, roadEpisodes.map { it.name }, roadEpisodes.map { it.cover })
    // 第 3 波：自动连播 + 片尾 5 秒倒计时（可取消 / 立即下一集）；「播完本集」睡眠定时优先，本集播完直接暂停。
    var nextCountdown by remember(episodeKey) { mutableStateOf<Int?>(null) }
    var autoNextCancelled by remember(episodeKey) { mutableStateOf(false) }
    LaunchedEffect(episodeKey, playback.ended, hasNextEpisode, autoPlayNext, sleepTimer.option, sniffing) {
        nextCountdown = null
        if (sniffing || race.winner == null) return@LaunchedEffect
        if (playback.ended && sleepTimer.blocksAutoAdvance) {
            // 清空定时会重启这个 effect；先阻止同一集的自动连播。
            autoNextCancelled = true
            player.pause(); sleepTimer.clear(); hint = "本集播完，已暂停"
            return@LaunchedEffect
        }
        if (!PluginAutoNext.shouldCountdown(playback.ended, hasNextEpisode, autoPlayNext, autoNextCancelled, sleepTimer.blocksAutoAdvance)) return@LaunchedEffect
        nextCountdown = PluginAutoNext.Seconds
        while ((nextCountdown ?: 0) > 0) {
            delay(1_000)
            val remaining = nextCountdown ?: return@LaunchedEffect
            nextCountdown = remaining - 1
        }
        nextCountdown = null
        if (!autoNextCancelled) repo.switchEpisode(req.episode + 1)
    }
    PluginBackgroundAudioEffect(backgroundAudio, req.item.name, "${episode.name} · ${rule.name}", playback.playing,
        hasPrev = req.episode > 0, hasNext = hasNextEpisode,
        onTogglePlay = { if (player.isPlaying) player.pause() else player.play() },
        onPrev = { if (req.episode > 0) repo.switchEpisode(req.episode - 1) },
        onNext = { if (hasNextEpisode) repo.switchEpisode(req.episode + 1) },
        onStop = { player.pause(); close() })
    PluginPlayerFrame(
        title = req.item.name,
        subtitle = "${episode.name} · ${rule.name}",
        player = player,
        playback = playback,
        fullScreen = fullScreen,
        onBack = close,
        modifier = Modifier.testTag("anime_player"),
        hidden = {
            // d19：同一集在前几条线路上并发嗅探（每条一个隐藏 WebView，以线路为键），先拿到地址的胜出，其余随之撤掉；
            // 某条超时就记失败、补上下一条。换集 / 重试时以集与重试次数为键整组重建。
            val timeout = roadWebSniffTimeoutMs(race.candidates.size)
            probingNow.forEach { (road, ep) ->
                val page = req.roads.getOrNull(road)?.episodes?.getOrNull(ep)?.url
                if (page != null) androidx.compose.runtime.key(episodeKey, attempt, road) {
                    VideoSourceSniffer(
                        pageUrl = page,
                        rule = rule,
                        onFound = { url -> submitFound(road, ep, url) },
                        onTimeout = { if (race.winner == null) race.fail(road) },
                        timeoutMs = timeout,
                    )
                }
            }
        },
        centerOverlay = {
            // d19：失败页只在所有线路都试过之后出现；线路由程序自动换，不再放「换线路」按钮。
            when {
                sniffing -> Unit // d10：转圈由横屏播放器统一画
                sniffError != null -> PlayerCenterMessage(sniffError) {
                    OverlayButton("重试") { attempt++ }
                    OverlayButton("返回详情") { close() }
                }
                playback.error != null && !race.hasMore -> PlayerCenterMessage(playback.error!!) {
                    OverlayButton("重试") { attempt++ }
                    OverlayButton("返回详情") { close() }
                }
                playback.buffering -> Unit
            }
        },
        landscapeOnly = true,
        loading = sniffing,
        loadingText = if (sniffing) (if (race.switchedFrom != null) "正在切换线路…" else "正在选择最优线路…") else null,
        hint = hint,
        panelVisible = panelOpen,
        onDismissPanel = { panelOpen = false },
        onOpenPanel = { panelOpen = true },
        onNext = if (req.episode + 1 < roadEpisodes.size) ({ repo.switchEpisode(req.episode + 1) }) else null,
        roads = req.roads.map { it.name },
        selectedRoad = req.road,
        onSelectRoad = { road -> switchRoadKeep(road) },
        speedState = speedState,
        gestureSettings = gestureSettings,
        episodes = roadEpisodes.map { it.name },
        currentEpisode = req.episode,
        onSelectEpisode = { repo.switchEpisode(it); panelOpen = false },
        episodeImage = episodeCovers,
        pipSupported = pip.supported && race.winner != null && !panelOpen,
        onEnterPiP = enterPip,
        aspectState = aspectState,
        subtitleStyle = subtitleStyle,
        subtitleLabel = subtitle?.name,
        onPickSubtitle = { subtitlePicker.launch(arrayOf("*/*")) },
        onClearSubtitle = {
            subtitle = null; PluginPlayerPrefs.writeSubtitle(context, workName, null)
            currentMedia?.let { m -> player.playUrl(context, m.url, m.userAgent, m.referer, player.currentPosition.coerceAtLeast(0), m.headers, emptyList(), startPlaying = player.playWhenReady) }
        },
        sleepState = sleepTimer,
        nextCountdown = nextCountdown,
        onCancelAutoNext = { autoNextCancelled = true; nextCountdown = null },
        onNextNow = { autoNextCancelled = true; nextCountdown = null; if (hasNextEpisode) repo.switchEpisode(req.episode + 1) },
    )
}

/** beta 10：手动换线路前先记下当前进度，新线路上的同一集按跨源进度表（回退 3 秒）接着播。 */
private fun switchAnimeRoadKeepingProgress(repo: PluginRepository, player: androidx.media3.exoplayer.ExoPlayer, req: AnimePlayRequest, road: Int) {
    if (road == req.road || road !in req.roads.indices) return
    val pos = player.currentPosition
    if (player.currentMediaItem != null && pos > 0) repo.recordAnimeProgress(req, pos, player.duration.coerceAtLeast(0))
    repo.playAnime(req.item, req.roads, road, matchEpisodeIndex(req.roads, req.road, req.episode, road) ?: 0,
        pinned = true, artwork = req.artwork)
}


/** beta 10：插件播放器（动漫 / 影视）也计入「观看 → 统计」的观看时长（原来只有短剧播放器接了 WatchTimeTracker）。 */
@Composable
internal fun WatchTimeEffect(model: HongguoViewModel, player: androidx.media3.common.Player) {
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(player, lifecycle) {
        val binding = com.hongguo.android.WatchTimeBinding(model.watchTimeTracker, player, lifecycle)
        onDispose { binding.close() }
    }
}

/**
 * beta 10：起播耗时 span（从这一集开始解析到首次开始播放）；所有线路都没解析出地址记「解析失败」，
 * 解析出了但播放器报错且没有下一条线路记「起播失败」。只带源类型 / 阶段 / 耗时 / 域名。
 */
@Composable
internal fun PlaybackTelemetry(key: Any, sourceType: String, pageUrl: String?, playing: Boolean, parseFailed: Boolean, startError: String?) {
    val started = remember(key) { System.currentTimeMillis() }
    val span = remember(key) { com.hongguo.android.Telemetry.startSpan("起播", "playback.start", sourceType, pageUrl) }
    var done by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key, playing, parseFailed, startError) {
        if (done) return@LaunchedEffect
        val elapsed = System.currentTimeMillis() - started
        when {
            playing -> { done = true; com.hongguo.android.Telemetry.finish(span, true) }
            parseFailed -> { done = true; com.hongguo.android.Telemetry.finish(span, false)
                com.hongguo.android.Telemetry.failure("parse", sourceType, "resolve", elapsed, pageUrl) }
            startError != null -> { done = true; com.hongguo.android.Telemetry.finish(span, false)
                com.hongguo.android.Telemetry.failure("start", sourceType, "player", elapsed, pageUrl, startError.take(60)) }
        }
    }
    androidx.compose.runtime.DisposableEffect(key) { onDispose { if (!done) span?.finish(io.sentry.SpanStatus.CANCELLED) } }
}
