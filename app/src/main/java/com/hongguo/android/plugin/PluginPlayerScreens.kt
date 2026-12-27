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
    if (req == null || rule == null || episode == null) {
        Box(Modifier.fillMaxSize()) { PromptText("没有正在播放的剧集") }
        return
    }
    val episodeKey = "${req.item.src}#${req.road}#${req.episode}"
    var attempt by remember { mutableIntStateOf(0) }
    var panelOpen by remember { mutableStateOf(false) }
    var sniffing by remember(episodeKey, attempt) { mutableStateOf(true) }
    var resolved by remember(episodeKey, attempt) { mutableStateOf<String?>(null) }
    var sniffError by remember(episodeKey, attempt) { mutableStateOf<String?>(null) }
    LaunchedEffect(episodeKey, attempt) {
        playback.error = null
        player.stop()
        player.clearMediaItems()
    }
    // 进度：播放中每 5 秒记一次；换集 / 离开时再记一次。
    val currentReq by rememberUpdatedState(req)
    LaunchedEffect(episodeKey) {
        while (true) {
            delay(5_000)
            if (player.isPlaying) repo.recordAnimeProgress(currentReq, player.currentPosition, player.duration.coerceAtLeast(0))
        }
    }
    DisposableEffect(episodeKey) {
        onDispose {
            if (player.currentMediaItem != null && player.currentPosition > 0) {
                repo.recordAnimeProgress(req, player.currentPosition, player.duration.coerceAtLeast(0))
            }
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
            // 换集 / 重试时整个 WebView 重建（以集与重试次数为键），工厂里才会加载新的剧集页。
            if (sniffing) androidx.compose.runtime.key(episodeKey, attempt) {
                VideoSourceSniffer(
                    pageUrl = episode.url,
                    rule = rule,
                    onFound = { url ->
                        if (sniffing) {
                            sniffing = false
                            resolved = url
                            player.playUrl(context, url, rule.userAgent, rule.referer, req.resumeMs)
                        }
                    },
                    onTimeout = { if (sniffing) { sniffing = false; sniffError = "没有解析到视频地址（规则可能已失效，或需要换线路）" } },
                    timeoutMs = SniffTimeoutMs,
                )
            }
        },
        centerOverlay = {
            val nextRoad = (req.road + 1).takeIf { it < req.roads.size }
            val switchRoad = { r: Int -> repo.playAnime(req.item, req.roads, r, req.episode.coerceAtMost(req.roads[r].episodes.size - 1)) }
            when {
                sniffing -> Unit // d10：转圈由横屏播放器统一画
                sniffError != null -> PlayerCenterMessage(sniffError!!) {
                    OverlayButton("重试") { attempt++ }
                    if (nextRoad != null) OverlayButton("换线路") { switchRoad(nextRoad) }
                    OverlayButton("返回详情") { close() }
                }
                playback.error != null -> PlayerCenterMessage(playback.error!!) {
                    OverlayButton("重新解析") { attempt++ }
                    if (nextRoad != null) OverlayButton("换线路") { switchRoad(nextRoad) }
                    OverlayButton("返回详情") { close() }
                }
                playback.buffering -> Unit
            }
        },
        landscapeOnly = true,
        loading = sniffing,
        loadingText = if (sniffing) "正在解析视频地址…" else null,
        panelVisible = panelOpen,
        onDismissPanel = { panelOpen = false },
        panel = {
            CouiLazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
                animeEpisodeItems(req.roads, req.road, highlight = req.episode,
                    onRoad = { road -> repo.playAnime(req.item, req.roads, road, 0) }) { index -> repo.switchEpisode(index); panelOpen = false }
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
                    onRoad = { road -> repo.playAnime(req.item, req.roads, road, 0) }) { index -> repo.switchEpisode(index) }
            }
        },
    )
}

