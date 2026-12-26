package com.hongguo.android

import androidx.compose.foundation.layout.Box
import com.hongguo.account.AccountViewModel
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.delay

/**
 * sync10：首页剧集卡 → 详情第一次打开没有一镜到底的根因与修法。
 *
 * 录屏（sync9，00:00.218 → 00:00.702）点卡片后有 484ms 一帧都没出；之后直接是完整详情页。原因是详情页
 * 第一次组合（类加载 / 校验、首次执行的组合代码——侧载安装的包在系统后台 dexopt 之前按解释执行）全落在
 * 转场的第一帧里：NavDisplay 的 Transition 在这一帧开头记下起始时间，组合花了 484ms，下一帧的播放时间已经
 * 超过 350ms 的总时长，动画一帧就“播完”了。第二次打开类都已加载、组合只要几十毫秒，所以有动画。
 *
 * 修法（效果不变、只是把一次性成本挪走）：首页出现后空闲片刻，用一份本地假数据把详情页（三种布局共用的
 * CinemaDetailScreen）在屏幕外只组合 + 测量一次（不放置、不绘制、不进无障碍树、页面非激活——不发请求、
 * 不预载评论），几帧后移除。之后真正点卡片时，详情页首帧组合已是热路径，转场从第一帧正常开始。
 * 每个进程只做一次；用户已经点开过剧集就跳过。
 */
internal object DetailWarmupState {
    var done = false
}

private val WarmupCard = DramaCard(id = "__detail_warmup__", title = " ", cover = "", episodeCount = 80, summary = " ")
private val WarmupDetail = DramaDetail(
    id = WarmupCard.id, title = " ", cover = "", summary = " ",
    episodes = List(80) { Episode(id = "__warmup_$it", index = it + 1, title = "第${it + 1}集") },
)

@Composable
internal fun DetailWarmup(state: HongguoUiState, model: HongguoViewModel, accountModel: AccountViewModel) {
    var running by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(state)
    LaunchedEffect(Unit) {
        if (DetailWarmupState.done) return@LaunchedEffect
        // 等首页自己的首屏、首批图片解码过去，再占用主线程。
        delay(WarmupDelayMillis)
        if (DetailWarmupState.done || latest.selectedCard != null) {
            DetailWarmupState.done = true
            return@LaunchedEffect
        }
        running = true
        // 组合 + 测量发生在接下来的一帧里；多留两帧让列表首屏的条目也组合完。
        repeat(3) { withFrameNanos { } }
        DetailWarmupState.done = true
        running = false
    }
    if (!running) return
    val warmState = remember(state.chaseFavorites) {
        state.copy(
            selectedCard = WarmupCard, detail = WarmupDetail, loadingDetail = false, detailError = null,
            related = emptyList(), reviewFirstPage = null, episodePosition = 0,
        )
    }
    // sync17：带一个固定种子预热海报取色主题（COUI colorsFromSeed 首次调用的类加载 / 计算不落在第一次点开的转场里）。
    CompositionLocalProvider(LocalPageActive provides false, LocalPosterSeedOverride provides WarmupSeed) {
        Box(
            Modifier.clearAndSetSemantics { }.layout { measurable, constraints ->
                // 只测量（LazyColumn 在测量时组合首屏条目），不放置：不绘制、不参与点按。
                measurable.measure(constraints)
                layout(0, 0) { }
            },
        ) {
            CinemaDetailScreen(warmState, model, accountModel, rootTag = "detail_warmup")
        }
    }
}

private const val WarmupDelayMillis = 1200L
private val WarmupSeed = androidx.compose.ui.graphics.Color(0xFF7A5A48)
