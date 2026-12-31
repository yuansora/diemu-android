package com.hongguo.android.plugin

import io.github.suqi8.coui.kmp.icon.extended.Playlist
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
    val (player, playback) = rememberPluginPlayer()
    val fullScreen = rememberFullScreenController(forceLandscape = true)
    val close = { fullScreen.exitToPortraitThen { model.closePluginPage(AppTab.ANIME_PLAYER) } }
    val req = request
    val rule = req?.let { repo.ruleOf(it.item.ruleName) }
    val episode = req?.roads?.getOrNull(req.road)?.episodes?.getOrNull(req.episode)
    // d19：看到 10% / 30 秒时截一帧作这一集的封面（详情页选集用；详情标题可能是 Bangumi 名或搜索名，都记上）。
    if (req != null && episode != null) EpisodeFrameCapture(player,
        listOf(req.item.name) + repo.animeSubject.value.takeIf { su -> su.sources.any { it.item?.ruleName == req.item.ruleName && it.item?.src == req.item.src } }
            ?.let { listOf(it.title, it.subject?.title.orEmpty()) }.orEmpty(), episode.name)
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
    var resolved by remember(episodeKey, attempt) { mutableStateOf<String?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    val sniffing = race.winner == null && !race.exhausted
    val sniffError = if (race.exhausted) (if (race.candidates.size > 1) "所有线路都没有解析到视频地址（规则可能已失效）"
        else "没有解析到视频地址（规则可能已失效）") else null
    val roadName = { r: Int -> req.roads.getOrNull(r)?.name ?: "线路${r + 1}" }
    LaunchedEffect(episodeKey, attempt) {
        playback.error = null
        player.stop()
        player.clearMediaItems()
    }
    // 播放出错，或缓冲卡住 12 秒没前进：换下一条线路（从当前进度接着播）。
    val failOver = {
        val pos = player.currentPosition.coerceAtLeast(0)
        if (pos > 0) repo.recordAnimeProgress(req, pos, player.duration.coerceAtLeast(0))
        if (race.dropWinner()) {
            playback.error = null
            player.stop(); player.clearMediaItems()
            resolved = null
            repo.setAnimeRoadSilently(req.road, req.episode, pos)
        }
    }
    LaunchedEffect(playback.error, race.winner) { if (playback.error != null && race.winner != null && race.hasMore) failOver() }
    LaunchedEffect(playback.buffering, race.winner) {
        if (playback.buffering && race.winner != null) {
            val at = player.currentPosition
            delay(12_000)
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
    // 手动换线路：先记下当前进度，再换到新线路上的同一集（续播由上面的跨源进度表接上）。
    val switchRoadKeep = { road: Int ->
        val pos = player.currentPosition
        if (player.currentMediaItem != null && pos > 0) repo.recordAnimeProgress(req, pos, player.duration.coerceAtLeast(0))
        repo.playAnime(req.item, req.roads, road, matchEpisodeIndex(req.roads, req.road, req.episode, road) ?: 0, pinned = true)
    }
    val onRoadFound = { road: Int, ep: Int, url: String ->
        if (race.win(road)) {
            resolved = url
            val from = race.switchedFrom
            if (from != null) hint = "${roadName(from)} 不可用，已切到${roadName(road)}"
            // beta 10：续播位置取最新请求里的（自动换线时是切换那一刻的进度）；没有就按「作品 + 集」从跨源进度表取（回退 3 秒）。
            val latest = repo.animePlay.value ?: req
            val epObj = req.roads.getOrNull(road)?.episodes?.getOrNull(ep)
            val resume = latest.resumeMs.takeIf { it > 0 }
                ?: epObj?.let { EpisodeProgress.resumeAt(req.item.name, it.name, req.roads[road].episodes.size) } ?: 0L
            if (road != req.road || ep != req.episode) repo.setAnimeRoadSilently(road, ep, resume)
            RoadMemory.put(context, memoryKey, req.roads[road].name)
            player.playUrl(context, url, rule.userAgent, rule.referer, resume)
        }
    }
    val roadEpisodes = req.roads[req.road].episodes
    LaunchedEffect(playback.ended) {
        if (playback.ended && req.episode + 1 < roadEpisodes.size) repo.switchEpisode(req.episode + 1)
    }
    // 进度条：只在控件里读，每 500ms 更新一次。
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            duration = player.duration.takeIf { it > 0 } ?: 0L
            delay(500)
        }
    }
    var buffered by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(position) { buffered = if (duration > 0) player.bufferedPosition.toFloat() / duration else 0f }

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
            race.probing().forEach { (road, ep) ->
                val page = req.roads.getOrNull(road)?.episodes?.getOrNull(ep)?.url
                if (page != null) androidx.compose.runtime.key(episodeKey, attempt, road) {
                    VideoSourceSniffer(
                        pageUrl = page,
                        rule = rule,
                        onFound = { url -> onRoadFound(road, ep, url) },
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
        panel = {
            AnimeEpisodeHeader(req.roads, req.road) { road -> switchRoadKeep(road) }
            CouiLazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
                animeEpisodeItems(req.roads, req.road, highlight = req.episode, header = false,
                    onRoad = { road -> switchRoadKeep(road) }) { index -> repo.switchEpisode(index); panelOpen = false }
            }
        },
        topActions = {
            IconButton(onClick = { panelOpen = true }, material = false) { Icon(COUIIcons.Playlist, "选集", tint = White) }
            if (req.episode + 1 < roadEpisodes.size) {
                IconButton(onClick = { repo.switchEpisode(req.episode + 1) }, material = false) { Icon(COUIIcons.Forward, "下一集", tint = White) }
            }
        },
        bottomBar = {
            val shownPosition = dragging?.let { (it * duration).toLong() } ?: position
            PlayerSeekBar(
                value = { dragging ?: if (duration > 0) position.toFloat() / duration else 0f },
                onValueChange = { dragging = it },
                onValueChangeFinished = { dragging?.let { player.seekTo((it * duration).toLong()) }; dragging = null },
                enabled = resolved != null && duration > 0,
                bufferedFraction = { buffered },
            )
            Text("${formatDuration(shownPosition)} / ${formatDuration(duration)}", color = White.copy(alpha = .85f),
                style = COUITheme.textStyles.bodyXS)
        },
        below = {
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            CouiLazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(top = 12.dp, bottom = 16.dp + navBottom)) {
                item(key = "info") {
                    Card(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                        CardListGroup {
                            item { BasicComponent(title = req.item.name, summary = "${req.roads[req.road].name} · ${episode.name} · ${rule.name}") }
                        }
                    }
                }
                animeEpisodeItems(req.roads, req.road, highlight = req.episode,
                    onRoad = { road -> switchRoadKeep(road) }) { index -> repo.switchEpisode(index) }
            }
        },
    )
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
