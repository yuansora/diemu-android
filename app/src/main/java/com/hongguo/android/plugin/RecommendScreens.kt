package com.hongguo.android.plugin

import com.hongguo.android.ui.couiClickable
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import com.hongguo.android.pageEngine
import com.hongguo.android.openPageEditor
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.hongguo.android.PosterColorMath
import com.hongguo.android.homeWash
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.android.AppTab
import com.hongguo.android.CinemaCarousel
import com.hongguo.android.CinemaHomePage
import com.hongguo.android.CinemaPosterCard
import com.hongguo.android.CinemaRow
import com.hongguo.android.CinemaSectionHeader
import com.hongguo.android.CinemaSlide
import com.hongguo.android.HongguoViewModel
import com.hongguo.android.LocalAppNotice
import com.hongguo.android.LocalPluginSharedKey
import com.hongguo.android.PageCard
import com.hongguo.android.PageCardsView
import com.hongguo.android.PageSlot
import com.hongguo.android.PageView
import com.hongguo.android.PlaylistBigCard
import com.hongguo.android.PluginResultCard
import com.hongguo.android.cinemaPageTone
import com.hongguo.android.openPluginShared
import com.hongguo.android.pluginSharedKey
import com.hongguo.android.rememberCinemaCarouselHeight
import com.hongguo.android.ui.coui.CouiLazyColumn
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.CouiTopBarStyle
import com.hongguo.android.ui.coui.mergedWith
import com.hongguo.android.plusNavClearance
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.FavoritesFill
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.icon.extended.Recent
import io.github.suqi8.coui.kmp.icon.extended.Search
import io.github.suqi8.coui.kmp.theme.COUITheme

/*
 * d16「推荐」分组（Bangumi / 豆瓣 / TVmaze）。推荐源只做推荐：可以浏览、可以搜索，但它本身不能播放——
 * 详情的主按钮是「在我的源里查找」，在用户自己加的规则和影视接口里搜同名作品让用户选。
 * 推荐源出错 / 被限流时整页只给一句说明，不重试轰炸（被限流的推荐源在页面管理里本次启动内隐藏）。
 */

private fun RecItem.metaLine(): String = listOfNotNull(
    year.ifBlank { null },
    score.takeIf { it > 0 }?.let { "★ %.1f".format(it) },
).joinToString(" · ")

/** 推荐源首页：第一行做轮播，其余按行展示；底部是数据来源署名。 */
@Composable
internal fun RecommendHome(model: HongguoViewModel, providerId: String) {
    val context = LocalContext.current
    val vod = remember(context) { VodRepository.get(context) }
    val rec = vod.recommend
    val provider = remember(providerId) { recommendProvider(providerId) }
    val homes by rec.home.collectAsStateWithLifecycle()
    val blocked by rec.blocked.collectAsStateWithLifecycle()
    // 猜你喜欢：只看本地观看历史 & 收藏（短剧 / 影视 / 动漫）；没有任何记录时整块不显示。
    val appState by model.state.collectAsStateWithLifecycle()
    val vodHistory by vod.history.collectAsStateWithLifecycle()
    val pluginRepo = remember(context) { PluginRepository.get(context) }
    val animeHistory by pluginRepo.animeHistory.collectAsStateWithLifecycle()
    val favoriteTitles = remember(appState.chaseFavorites) { appState.chaseFavorites.map { it.entry.card.title }.filter { it.isNotBlank() } }
    val historyTitles = remember(appState.history, vodHistory, animeHistory) {
        appState.history.map { it.card.title }.filter { it.isNotBlank() } +
            vodHistory.map { it.title }.filter { it.isNotBlank() } +
            animeHistory.map { it.title }.filter { it.isNotBlank() }
    }
    val guessSeeds = remember(favoriteTitles, historyTitles) { GuessYouLike.seeds(favoriteTitles, historyTitles) }
    LaunchedEffect(guessSeeds) { if (guessSeeds.isEmpty()) rec.clearGuess() else rec.loadGuess(favoriteTitles, historyTitles) }
    val guessItems by rec.guess.collectAsStateWithLifecycle()
    val showGuess = GuessYouLike.shouldShow(guessSeeds, guessItems)
    // d18：「推荐」= 三家数据混排；各家并发读取，某家失败 / 限流静默不出它的行。
    val sources = remember(providerId, blocked) { recommendSourcesOf(providerId, blocked) }
    LaunchedEffect(sources) { sources.forEach { rec.loadHome(it.id) } }
    // 各家都回来（或最多等 10 秒）再一次铺出轮播和各行，避免后到的一家把页面往下顶。
    var waitedOut by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(10_000); waitedOut = true }
    val merged = remember(homes, sources) { mergeRecHomes(homes, sources) }
    val ready = !merged.loading || waitedOut
    val ui = if (ready) merged.copy(loading = merged.loading && merged.rows.isEmpty()) else RecHomeUi(loading = true)
    val credit = remember(homes, sources) { mergedRecCredit(homes, sources) }
    // 轮播只在各家到齐后定一次（按热度 + 横版剧照质量排序，本次冷启动内不变），之后不再跟着数据跳。
    val first = remember(ready) { if (ready) mergedRecSlides(homes, sources) else emptyList() }
    // 首页提质：轮播按质量顺序出（带横版剧照 + 高热度在前），不再随机打乱。
    val slideItems = remember(first, providerId) {
        first.filter { it.cover.isNotBlank() || it.backdrop.isNotBlank() }.take(8)
    }
    val details by rec.details.collectAsStateWithLifecycle()
    val sections = remember(homes, sources, ready) { if (ready) recSections(homes, sources) else emptyList() }
    // d19：轮播下方「年份 · 类型」、各家真实评分（TMDB 百分比 / Bangumi 8.3）、两行简介（简介按当前页懒取一次详情，取不到就不显示）。
    // 首页提质：TMDB 详情的透明剧名 Logo 也带进轮播页（有 Logo 只显示 Logo，不叠文字）。
    val slides = remember(slideItems, details, homes) {
        slideItems.map { item ->
            val d = details["${item.providerId}:${item.id}"]
            CinemaSlide("${item.providerId}:${item.id}", item.title,
                listOfNotNull(item.year.ifBlank { null }, (d?.genres?.takeIf { it.isNotEmpty() } ?: item.genres).take(3).joinToString(", ").ifBlank { null }).joinToString(" · "),
                item.backdrop.ifBlank { item.cover },
                ratings = recRatingList(item, homes).map { r -> r.name to recRatingText(r.providerId, r.score) },
                summary = d?.summary?.ifBlank { null } ?: item.summary,
                logo = d?.logo.orEmpty())
        }
    }
    val list = rememberLazyListState()
    val pager = rememberPagerState { slides.size }
    val tone = cinemaPageTone(slides.getOrNull(pager.settledPage)?.image)
    // 首页提质（Capy 参考图 1000026868「浅薄荷冰蓝底」）：整页随当前 settledPage Hero 主色做低饱和淡彩渐变，
    // 顶色浅、底色略深；浅色模式优雅通透（深字对比 ≥ 7:1），深色 / OLED 模式保持深底不刺眼。
    val darkTheme = COUITheme.colorScheme.isDark
    val wash = remember(tone, darkTheme) { PosterColorMath.homeWash(tone.toArgb(), darkTheme) }
    val washTop by androidx.compose.animation.animateColorAsState(Color(wash[0]), com.hongguo.android.ui.AppMotion.selectColorSpec(), label = "recWashTop")
    val washBottom by androidx.compose.animation.animateColorAsState(Color(wash[1]), com.hongguo.android.ui.AppMotion.selectColorSpec(), label = "recWashBottom")
    val height = rememberCinemaCarouselHeight()
    val screenHeight = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
    // 轮播图底部渐隐落到整页渐变在该高度的颜色上，图与淡彩底无缝衔接。
    val carouselTone = lerp(washTop, washBottom, (height / screenHeight).coerceIn(0f, 1f))
    // 首页提质：轮播条里 TMDB 的详情 / 透明剧名 Logo 一次排队预取（翻页即有 Logo）；其他源仍只在落定页懒取。
    LaunchedEffect(slideItems) { slideItems.filter { it.providerId == TmdbProvider.id }.forEach(rec::ensureDetail) }
    LaunchedEffect(pager.settledPage, slideItems) { slideItems.getOrNull(pager.settledPage)?.let(rec::ensureDetail) }
    com.hongguo.android.CarouselTintSeed(slides, pager)
    val open: (RecItem) -> Unit = { rec.selected = it; model.openPluginShared(AppTab.REC_DETAIL, it.cover) }
    // 下一包：流媒体平台分类入口（TMDB discover）；点一张卡 → 读片单 → 进完整列表（宽搜严配选源在详情页）。
    val scope = rememberCoroutineScope()
    val notice = LocalAppNotice.current
    var streamingLoading by remember { mutableStateOf<String?>(null) }
    val openPlatform: (TmdbPlatform) -> Unit = { platform ->
        if (streamingLoading == null) {
            streamingLoading = platform.id
            scope.launch {
                val source = RecSectionSource.TmdbPlatformSource(platform, "tv")
                val page = runCatching { rec.sourcePage(source, 1) }.getOrNull()
                streamingLoading = null
                if (page != null && page.items.isNotEmpty()) {
                    rec.selectedSection = RecSection("tmdb_stream_${platform.id}", "${platform.name} 热门", RecSectionStyle.WIDE, page.items, source = source)
                    model.selectTab(AppTab.REC_LIST)
                } else notice("未能读取 ${platform.name} 的列表，稍后再试")
            }
        }
    }
    // 流媒体平台叠放卡背景：每个平台前 3 部真实热门剧集海报（异步预取、24h 缓存，没有也能牌面降级）。
    LaunchedEffect(TmdbProvider.isConfigured) { if (TmdbProvider.isConfigured) rec.loadPlatformPreviews() }
    val pageKey = RecommendHomeSource.encode()
    val pageSlots = remember(sections, guessItems, showGuess) {
        // Capy 录屏（t=09~14s）首页顺序：轮播 → 「片单列表」聚合大卡 → 流媒体平台 → 猜你喜欢 → 各内容分区。
        val guessCards = guessItems.map { item ->
            PageCard("guess_${item.providerId}_${item.id}", item.title, item.year, item.score, item.cover, item.backdrop,
                item.summary, item.subtitle, onClick = { open(item) })
        }
        val guessSlot = if (!showGuess || guessCards.isEmpty()) null else {
            PageSlot("rec_guess", "猜你喜欢", "根据观看记录", guessCards, kind = "推荐") { prefix ->
                item(key = prefix) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.testTag("rec_guess")) {
                        CinemaSectionHeader("猜你喜欢")
                        PageCardsView(guessCards, PageView.LANDSCAPE)
                    }
                }
            }
        }
        val playlist = recPlaylistItems(sections)
        val playlistSlot = if (playlist.size < 4) null else {
            val cards = playlist.map { item ->
                PageCard("${item.providerId}_${item.id}", item.title, item.year, item.score, item.cover, item.backdrop,
                    item.summary, item.subtitle, onClick = { open(item) })
            }
            val kind = recPlaylistKind(playlist)
            PageSlot("rec_playlist", REC_PLAYLIST_TITLE, "TMDB · 全网热播", cards, kind = kind) { prefix ->
                item(key = prefix) { PlaylistBigCard(REC_PLAYLIST_TITLE, kind, cards, preview = false) }
            }
        }
        val streamingSlot = if (!TmdbProvider.isConfigured) null else PageSlot(
            "rec_streaming", "流媒体平台", "TMDB · 流媒体平台",
            TmdbProvider.STREAMING.map { p -> PageCard(p.id, p.name, subtitle = p.subtitle, onClick = { openPlatform(p) }) }, kind = "平台",
        ) { prefix ->
            item(key = prefix) {
                val now by rec.platformPreviews.collectAsStateWithLifecycle()
                TmdbPlatformRow(loadingId = streamingLoading, previews = now, onPick = openPlatform)
            }
        }
        listOfNotNull(playlistSlot, streamingSlot, guessSlot) + sections.map { section ->
            recSectionSlot(section, open) { rec.selectedSection = it; model.selectTab(AppTab.REC_LIST) }
        }
    }
    com.hongguo.android.RegisterPage(pageKey, provider?.name ?: "推荐", pageSlots)
    val pageConfig = com.hongguo.android.pageConfigOf(pageKey, pageSlots)
    val showCarousel = pageConfig.carousel && slides.isNotEmpty()
    androidx.compose.runtime.CompositionLocalProvider(LocalPluginSharedKey provides pluginSharedKey(AppTab.REC_DETAIL)) { CinemaHomePage(
        list = list,
        tone = washTop,
        bottomTone = washBottom,
        title = provider?.name ?: "推荐",
        pill = null,
        fadeDistance = height,
        overImage = showCarousel,
        modifier = Modifier.testTag("rec_home"),
        actions = { tint ->
            IconButton(onClick = { model.openPlayHistory() }, modifier = Modifier.testTag("rec_history")) {
                Icon(COUIIcons.Recent, "观看历史", tint = tint)
            }
        },
    ) {
        if (!showCarousel) item(key = "spacer") { Spacer(Modifier.statusBarsPadding().height(56.dp)) }
        else item(key = "carousel") {
            CinemaCarousel(slides, pager, list, height, carouselTone, onClick = { i -> slideItems.getOrNull(i)?.let(open) },
                slideModifier = { com.hongguo.android.sharedContainerSourceModifier(pluginSharedKey(AppTab.REC_DETAIL)) })
        }
        when {
            ui.loading && ui.rows.isEmpty() -> item(key = "skeleton") { RecSkeleton() }
            ui.error != null && ui.rows.isEmpty() -> item(key = "error") {
                Box(Modifier.fillParentMaxHeight(0.6f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    PromptText("推荐暂时不可用，稍后再来看看。")
                }
            }
        }
        // d19（照卡皮巴拉播放器录屏的分区顺序）：趋势排名 → 热门剧集 / 电影 / 动画 / 国产剧 → 全球口碑 → 追番日历 → 综艺 → 按分类浏览。
        // 取不到数据的分区整块不出。d21：分区交给页面编辑引擎（默认 = 原样式、原顺序；用户可换视图、排序、增删）。
        if (sections.isNotEmpty()) pageEngine(pageConfig, pageSlots) { openPageEditor(model, pageKey) }
        if (credit.isNotBlank() && sections.isNotEmpty()) item(key = "credit") {
            Text(credit, Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin), style = COUITheme.textStyles.bodyXS,
                color = com.hongguo.android.HomeInk.tertiary())
        }
    } }
}

@Composable
private fun RecLoading(text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
        Text(text, style = COUITheme.textStyles.bodyS, color = com.hongguo.android.HomeInk.secondary())
    }
}

/** 推荐源的「发现」：provider 的每一行展开成三列海报网格。 */
@Composable
internal fun RecommendDiscover(model: HongguoViewModel, providerId: String) {
    val context = LocalContext.current
    val rec = remember(context) { VodRepository.get(context).recommend }
    val homes by rec.home.collectAsStateWithLifecycle()
    val blocked by rec.blocked.collectAsStateWithLifecycle()
    val sources = remember(providerId, blocked) { recommendSourcesOf(providerId, blocked) }
    LaunchedEffect(sources) { sources.forEach { rec.loadHome(it.id) } }
    val ui = remember(homes, sources) { mergeRecHomes(homes, sources) }
    val credit = remember(homes, sources) { mergedRecCredit(homes, sources) }
    androidx.compose.runtime.CompositionLocalProvider(LocalPluginSharedKey provides pluginSharedKey(AppTab.REC_DETAIL)) {
        CouiPageScaffold(title = "发现", modifier = Modifier.fillMaxSize().testTag("rec_discover"), topBarStyle = CouiTopBarStyle.Section) { scope ->
            CouiLazyColumn(Modifier.fillMaxSize(), contentPadding = scope.contentPadding.mergedWith(PaddingValues(start = com.hongguo.android.ui.DiemuMaterial.PageMargin,
                end = com.hongguo.android.ui.DiemuMaterial.PageMargin, bottom = 16.dp)).plusNavClearance(),
                verticalArrangement = Arrangement.spacedBy(com.hongguo.android.ui.DiemuMaterial.ItemGap)) {
                if (ui.loading && ui.rows.isEmpty()) item(key = "loading") { RecLoading("正在读取…") }
                else if (ui.rows.isEmpty()) item(key = "empty") { PromptText("推荐暂时不可用，稍后再来看看。") }
                ui.rows.forEach { row ->
                    if (row.items.isEmpty()) return@forEach
                    item(key = "h_${row.key}") {
                        Text(row.title, Modifier.padding(top = 8.dp), style = COUITheme.textStyles.headlineS, fontWeight = FontWeight.Bold,
                            color = com.hongguo.android.HomeInk.primary())
                    }
                    row.items.chunked(3).forEachIndexed { i, chunk ->
                        item(key = "g_${row.key}_$i") {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                chunk.forEach { item ->
                                    Box(Modifier.weight(1f)) {
                                        CinemaPosterCard(item.title, item.metaLine().ifBlank { item.subtitle }, item.cover,
                                            onClick = { rec.selected = item; model.openPluginShared(AppTab.REC_DETAIL, item.cover) },
                                            width = androidx.compose.ui.unit.Dp.Unspecified, modifier = Modifier.fillMaxWidth().testTag("rec_grid_item"))
                                    }
                                }
                                repeat(3 - chunk.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                if (credit.isNotBlank() && ui.rows.isNotEmpty()) item(key = "credit") {
                    Text(credit, style = COUITheme.textStyles.bodyXS, color = com.hongguo.android.HomeInk.tertiary())
                }
            }
        }
    }
}

/** d18：「推荐」搜索结果里的一条原始命中（资源里的可播条目，或只有推荐数据的条目）。 */
internal data class RecSearchHit(
    val title: String,
    val year: String,
    val sourceId: String,
    val itemId: String,
    val anime: AnimeSearchItem? = null,
    val vod: VodItem? = null,
    val rec: RecItem? = null,
) {
    val playable: Boolean get() = anime != null || vod != null
}

/**
 * 合并：资源命中在前、推荐命中在后，一起按归一化片名 + 年份分组（复用 d16 [TitleDedup]）；
 * 组里只要有一条来自用户资源就是「可播放」组，排在前面；只有推荐数据的组排在后面。纯函数，单测见 RecommendMergeTest。
 */
internal fun groupRecSearch(resource: List<RecSearchHit>, recommend: List<RecSearchHit>): List<List<RecSearchHit>> {
    val groups = TitleDedup.group(resource + recommend, { it.title }, { it.year }, { it.sourceId }, { it.itemId })
    return groups.filter { g -> g.any { it.playable } } + groups.filter { g -> g.none { it.playable } }
}

/*
 * 2027-01-01 用户截图「这个搜索源是啥太杂了」：搜「电锯人」时推荐 · Bangumi 把「动画【电锯人】手机游戏 OP Movie」
 * 和「电锯惊魂：重生」(2005) 排在真正的「链锯人」「剧场版 链锯人 蕾塞篇」(8.3) 前面，正片被杂项挤下去。
 * 这里只做重排、不删除任何条目：
 *  - 非正片杂项（OP Movie / PV / CM / MV / 预告 / 宣传片 / 特典 / 番外 / 手游 …）大幅降权置底；
 *  - 正片按相关性（完全匹配 > 前缀 > 包含 > 最长公共子串 / 查询长度）+ 评分（高分优先）排序；
 *  - 原有「可播放的资源组在前、只有推荐数据的组在后」契约不变，只在两组内部分别重排。
 */

/** 杂项 / 非正片词条判定：标题含 OP Movie、PV、CM、MV、宣传片、游戏、预告、特典、番外等。纯函数。 */
internal fun recJunkTitle(title: String): Boolean {
    val t = TitleDedup.toHalfWidth(title).lowercase()
    // 独立英文缩写 / 英文杂项词（按词边界，避免误伤英文片名里的普通单词）。
    val ascii = Regex("""(?i)(?:^|[^a-z0-9])(op\s*movie|op\d*|pv\d*|cm\d*|mv|tv\s*spot|teaser|trailer|making|special|clip)\d*(?:$|[^a-z0-9])""")
    if (ascii.containsMatchIn(t)) return true
    // 中文杂项词：宣传片 / 预告（片）/ 特典 / 番外 / 花絮 / 混剪 / 片段 / 解说 / 手游 / 手机游戏。
    if (Regex("""宣传片|预告片|预告|特典|番外|花絮|混剪|片段|解说|手机游戏|手游|游戏实况|实机演示""").containsMatchIn(t)) return true
    // 括号里的「游戏」或「游戏」跟 OP / PV / 宣传 / 预告 一起出现才算杂项（不误伤「游戏人生」这类正片名）。
    if (Regex("""[【\[\(（]\s*游戏\s*[】\]\)）]""").containsMatchIn(t)) return true
    if (t.contains("游戏") && Regex("""(?:^|[^a-z0-9])(op|pv|cm|mv)(?:$|[^a-z0-9])|宣传|预告""").containsMatchIn(t)) return true
    return false
}

/** 归一化片名：全角转半角、繁转简、小写、去掉空白与常见标点。纯函数。 */
internal fun recSearchNorm(text: String): String =
    TitleDedup.toSimplified(TitleDedup.toHalfWidth(text)).lowercase()
        .filter { it.isLetterOrDigit() }

/** 最长公共子串长度（小输入逐字符 DP，够快）。纯函数。 */
internal fun longestCommonSubstring(a: String, b: String): Int {
    if (a.isEmpty() || b.isEmpty()) return 0
    var best = 0
    var prev = IntArray(b.length + 1)
    var cur = IntArray(b.length + 1)
    for (i in 1..a.length) {
        for (j in 1..b.length) {
            cur[j] = if (a[i - 1] == b[j - 1]) prev[j - 1] + 1 else 0
            if (cur[j] > best) best = cur[j]
        }
        val tmp = prev; prev = cur; cur = tmp
        cur.fill(0)
    }
    return best
}

/** 一条片名相对查询词的相关性分（0–100）。完全匹配 > 前缀 > 包含 > 部分重合（最长公共子串）。纯函数。 */
internal fun recTitleRelevance(title: String, keyword: String): Double {
    val q = recSearchNorm(keyword)
    val t = recSearchNorm(title)
    if (q.isEmpty() || t.isEmpty()) return 0.0
    if (t == q) return 100.0
    if (t.startsWith(q)) return 75.0 + 15.0 * q.length / t.length
    if (t.contains(q)) return 60.0 + 10.0 * q.length / t.length
    val lcs = longestCommonSubstring(t, q)
    if (lcs <= 0) return 0.0
    return 55.0 * lcs / q.length * (lcs.toDouble() / t.length).coerceAtLeast(0.25).let { it.coerceAtMost(1.0) }
}

/** 一组搜索结果（同一部作品）的排序分：相关性与别名取最高、加评分（8.3 分 ≈ +25）、杂项重罚。纯函数。 */
internal fun recSearchGroupScore(group: List<RecSearchHit>, keyword: String): Double {
    val titles = group.flatMap { h -> listOf(h.title) + (h.rec?.aliases.orEmpty()) }
    val junk = titles.any { recJunkTitle(it) }
    val relevance = titles.maxOf { recTitleRelevance(it, keyword) }
    val rating = group.mapNotNull { it.rec?.score }.filter { it > 0 }.maxOrNull() ?: 0.0
    return (if (junk) -1000.0 else 0.0) + relevance + rating * 3.0
}

/**
 * 推荐统一搜索的排序净化：保留「可播放资源组在前、纯推荐组在后」的原契约，两组内部按
 * 杂项降权 + 相关性 + 评分排序（稳定排序，同分保持原顺序）。纯函数。
 */
internal fun rankRecSearchGroups(groups: List<List<RecSearchHit>>, keyword: String): List<List<RecSearchHit>> {
    fun ranked(list: List<List<RecSearchHit>>) = list
        .withIndex().sortedWith(compareByDescending<IndexedValue<List<RecSearchHit>>> { recSearchGroupScore(it.value, keyword) }
            .thenBy { it.index }).map { it.value }
    val (playable, recommendations) = groups.partition { g -> g.any { it.playable } }
    return ranked(playable) + ranked(recommendations)
}

// d19：单源 6s（jar 8s）超时后静默跳过，整体加载状态最多 9 秒。
private const val UnifiedSearchTimeoutMs = 9_000L

/**
 * d18（用户「推荐要只有一个 然后里面啥都可以搜到」）：在「推荐」里搜索 = Bangumi / 豆瓣 / TVmaze 三家推荐数据
 * + 用户自己加的全部资源（动漫规则、影视接口、聚合里的各接口、jar 爬虫）一起并发搜，到一家合并一家，
 * 同一部作品只出一张卡（片名 + 年份归一化去重）。超过统一等待时间或出错的源静默跳过。
 * 来自用户资源的卡直接进详情播放；只有推荐数据的卡标明「推荐」，点开是推荐详情（主按钮「在我的源里查找」）。
 * 选中具体资源时的搜索不经过这里（仍只搜该资源）。
 */
@Composable
internal fun UnifiedRecommendSearch(query: String, model: HongguoViewModel, sourceKey: String) {
    val context = LocalContext.current
    val vod = remember(context) { VodRepository.get(context) }
    val plugins = remember(context) { PluginRepository.get(context) }
    val rec = vod.recommend
    val recAll by rec.search.collectAsStateWithLifecycle()
    val blocked by rec.blocked.collectAsStateWithLifecycle()
    val animeSearch by plugins.animeSearch.collectAsStateWithLifecycle()
    val vodSearch by vod.search.collectAsStateWithLifecycle()
    val rules by plugins.rules.collectAsStateWithLifecycle()
    val sites by vod.sites.collectAsStateWithLifecycle()
    val bangumi = rememberBangumi()
    val meta by bangumi.meta.collectAsStateWithLifecycle()
    val keyword = query.trim()
    val recSources = remember(blocked) {
        RecommendProviders.filter { it.id !in blocked && it.id != BilibiliRecommend.id && it.id != AniListRecommend.id &&
            it.id != AniListProvider.id && it.isAvailable() }
    }
    val hasRules = rules.any { it.enabled }
    val hasSites = sites.any { it.enabled && !it.isAggregate && it.searchable }
    // 返回搜索页时保留已完成和进行中的请求，整次搜索共用一个截止时间。
    var deadline by rememberSaveable(sourceKey, keyword) { mutableStateOf(0L) }
    var timedOut by remember(sourceKey, keyword) {
        mutableStateOf(deadline != 0L && android.os.SystemClock.elapsedRealtime() >= deadline)
    }
    LaunchedEffect(sourceKey, keyword, hasRules, hasSites, recSources) {
        if (keyword.isBlank()) return@LaunchedEffect
        val fresh = deadline == 0L
        if (fresh) {
            deadline = android.os.SystemClock.elapsedRealtime() + UnifiedSearchTimeoutMs
            vod.prewarmSpiders()
        }
        recSources.forEach { provider ->
            if (fresh || rec.search.value[provider.id]?.query != keyword) rec.search(provider.id, keyword)
        }
        if (hasRules && (fresh || plugins.animeSearch.value.query != keyword)) plugins.searchAnime(keyword)
        if (hasSites && (fresh || vod.search.value.query != keyword)) vod.searchVod(keyword)
        kotlinx.coroutines.delay(deadline - android.os.SystemClock.elapsedRealtime())
        timedOut = true
    }
    val animeRows = if (animeSearch.query == keyword) animeSearch.results else emptyMap()
    val vodRows = if (vodSearch.query == keyword) vodSearch.results else emptyMap()
    val recRows = recSources.associateWith { p -> recAll[p.id]?.takeIf { it.query == keyword } }
    LaunchedEffect(animeRows) { animeRows.values.flatMap { it.items }.take(30).forEach { bangumi.ensure(it.name) } }
    val pending = !timedOut && (
        recRows.values.any { it == null || it.loading } ||
            (hasRules && (animeSearch.query != keyword || animeRows.values.any { it.loading })) ||
            (hasSites && (vodSearch.query != keyword || vodRows.values.any { it.loading })))
    val siteNames = remember(sites) { sites.associate { it.id to it.name } }
    val resourceHits = buildList {
        vodRows.forEach { (_, row) -> if (row.error == null) row.items.forEach { v ->
            add(RecSearchHit(v.name, v.year, "vod:${v.siteId}", v.id, vod = v)) } }
        animeRows.forEach { (_, row) -> if (row.error == null && !row.captcha) row.items.forEach { a ->
            add(RecSearchHit(a.name, meta[a.name.trim()]?.airDate.orEmpty(), "rule:${a.ruleName}", a.src, anime = a)) } }
    }
    val recHits = recRows.values.filterNotNull().filter { it.error == null }.flatMap { ui ->
        ui.items.map { r -> RecSearchHit(r.title, r.year, "rec:${r.providerId}", r.id, rec = r) }
    }
    val groups = remember(resourceHits, recHits, keyword) { rankRecSearchGroups(groupRecSearch(resourceHits, recHits), keyword) }
    Column(Modifier.fillMaxWidth().testTag("rec_search_section"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (pending && groups.isEmpty()) { RecLoading("正在推荐和你的全部资源里搜索…"); return@Column }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("“$keyword”的结果", Modifier.weight(1f), fontWeight = FontWeight.Bold, style = COUITheme.textStyles.headlineS,
                color = com.hongguo.android.HomeInk.primary(), maxLines = 2)
            Text("${groups.size} 部", color = com.hongguo.android.HomeInk.secondary(), style = COUITheme.textStyles.bodyM)
        }
        if (pending) RecLoading("还有源在搜索，结果会陆续加进来…")
        if (!pending && groups.isEmpty()) {
            PromptText(if (hasRules || hasSites) "推荐和你的资源里都没有找到“$keyword”，试试缩短关键词。"
                else "推荐里没有找到“$keyword”。在源管理里添加你自己的源后，这里也会一起搜索它们。")
        }
        groups.forEachIndexed { index, group ->
            val main = group.firstOrNull { it.playable } ?: group.first()
            val recItem = group.firstNotNullOfOrNull { it.rec }
            val subject = main.anime?.let { meta[it.name.trim()] }
            val cover = main.vod?.pic.orEmpty().ifBlank { main.anime?.cover.orEmpty() }.ifBlank { subject?.cover.orEmpty() }
                .ifBlank { group.firstNotNullOfOrNull { h -> h.vod?.pic?.takeIf { it.isNotBlank() } }.orEmpty() }
                .ifBlank { recItem?.cover.orEmpty() }
            val coverLoading = cover.isBlank() && main.anime != null && !meta.containsKey(main.anime.name.trim())
            val score = recItem?.score?.takeIf { it > 0 } ?: subject?.score?.takeIf { it > 0 }
            val year = TitleDedup.yearOf(main.year).ifBlank { group.firstNotNullOfOrNull { TitleDedup.yearOf(it.year).ifBlank { null } }.orEmpty() }
            val playableHits = group.filter { it.playable }.distinctBy { it.sourceId }
            val whereLine = if (main.playable) {
                val names = playableHits.map { h -> h.vod?.let { siteNames[it.siteId] ?: "影视" } ?: "动漫 · ${h.anime!!.ruleName}" }
                "可播放 · " + names.take(2).joinToString("、") + if (names.size > 2) " 等 ${names.size} 个源" else ""
            } else {
                val names = group.mapNotNull { it.rec?.providerId }.distinct().mapNotNull { recommendProvider(it)?.name }
                "推荐 · ${names.joinToString("、")} · 点开在你的源里查找"
            }
            com.hongguo.android.PluginResultCard(
                title = main.title,
                cover = cover,
                coverLoading = coverLoading,
                lines = listOfNotNull(listOfNotNull(year.ifBlank { null }, score?.let { "★ %.1f".format(it) }).joinToString(" · ").ifBlank { null },
                    main.vod?.let { listOf(it.typeName, it.remarks).filter(String::isNotBlank).joinToString(" · ") }?.ifBlank { null }, whereLine),
                summary = recItem?.summary?.ifBlank { null } ?: main.vod?.content?.ifBlank { null } ?: subject?.summary,
                tag = "rec_unified_$index",
                onClick = {
                    val v = main.vod; val a = main.anime
                    when {
                        v != null -> {
                            com.hongguo.android.SearchRecents.record(com.hongguo.android.SearchRecent(sourceKey, v.name, cover, v.id, "vod:${v.siteId}"))
                            val vods = group.mapNotNull { it.vod }
                            vod.openVod(v, sources = vods.takeIf { it.size > 1 })
                            model.openPluginShared(AppTab.VOD_DETAIL, cover.ifBlank { null })
                        }
                        a != null -> {
                            com.hongguo.android.SearchRecents.record(com.hongguo.android.SearchRecent(sourceKey, a.name, cover, a.src, "anime:${a.ruleName}"))
                            plugins.openAnimeSubject(a.name, subject, a)
                            model.openPluginShared(AppTab.ANIME_DETAIL, cover.ifBlank { null })
                        }
                        recItem != null -> {
                            com.hongguo.android.SearchRecents.record(com.hongguo.android.SearchRecent(sourceKey, recItem.title, recItem.cover, recItem.id, recItem.providerId,
                                summary = recItem.summary))
                            rec.selected = recItem
                            model.openPluginShared(AppTab.REC_DETAIL, recItem.cover.ifBlank { null })
                        }
                    }
                },
            )
        }
        if (groups.any { g -> g.any { it.rec != null } }) {
            Text(recSources.joinToString("；") { it.credit }, style = COUITheme.textStyles.bodyXS, color = com.hongguo.android.HomeInk.tertiary())
        }
    }
}

/**
 * 推荐详情。d18（用户录屏 16:26「点开海报后还要点击查找 然后再跳转再查找源」）：一步到位——
 * 一打开就在用户全部资源（已启用的动漫规则 + 影视接口）里后台找同一部作品，结果原地出在这一页：
 * 找到了主按钮直接是「播放 第01集」，下面「播放源」列出所有找到的源（可切换），线路与选集也在这页，点了直接进播放器；
 * 不再跳第二个详情页、不再二次查找。查找中主按钮是进行中状态、播放源位是骨架；都没找到主按钮置灰「我的源里没有」+「换关键词」。
 * 按钮文字由 [com.hongguo.android.CinemaPlayPill] 淡入淡出切换，源卡片状态在卡内 Crossfade，不跳布局。
 */
@Composable
internal fun RecommendDetailScreen(model: HongguoViewModel) {
    val context = LocalContext.current
    val vod = remember(context) { VodRepository.get(context) }
    val plugins = remember(context) { PluginRepository.get(context) }
    val item = remember { vod.recommend.selected }
    if (item == null) { Box(Modifier.fillMaxSize()) { PromptText("没有打开的作品") }; return }
    val provider = remember(item.providerId) { recommendProvider(item.providerId) }
    val rules by plugins.rules.collectAsStateWithLifecycle()
    val sites by vod.sites.collectAsStateWithLifecycle()
    val animeUi by plugins.animeSubject.collectAsStateWithLifecycle()
    val vodUi by vod.lookup.collectAsStateWithLifecycle()
    val animeHistory by plugins.animeHistory.collectAsStateWithLifecycle()
    val keyword = item.title.trim()
    // d19：简介 / 类型 / 演员阵容来自对应推荐源的详情接口（取不到就不显示）；评分行 = 已读到的各家评分。
    val details by vod.recommend.details.collectAsStateWithLifecycle()
    val recHomes by vod.recommend.home.collectAsStateWithLifecycle()
    LaunchedEffect(item) { vod.recommend.ensureDetail(item) }
    val detail = details["${item.providerId}:${item.id}"]
    // 下一包：TMDB 详情返回的 aliases（original_title / original_name 等）也交给宽搜严配。
    val allAliases = remember(item, detail) {
        (item.aliases + detail?.aliases.orEmpty()).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }
    var aliasesInUse by remember(item) { mutableStateOf(item.aliases.toSet()) }
    val ratings = remember(item, recHomes) { recRatings(item, recHomes) }
    val hasSources = rules.any { it.enabled } || sites.any { it.enabled && !it.isAggregate && it.searchable }
    // 一打开就查（同一部作品回到这页不重查）。
    LaunchedEffect(item) {
        if (!hasSources) return@LaunchedEffect
        if (plugins.animeSubject.value.title != keyword) plugins.openAnimeSubject(keyword, null, null, 0, aliases = allAliases)
        if (vod.lookup.value.query != keyword) vod.lookupVod(keyword, item.year, allAliases)
    }
    // 详情晚到、带来更多原名 / 别名时，用更全的 aliases 重查一次（同一部作品，宽搜严配更准）。
    LaunchedEffect(item, allAliases) {
        if (!hasSources || allAliases.isEmpty()) return@LaunchedEffect
        val added = allAliases.filter { it !in aliasesInUse }
        if (added.isNotEmpty() && vod.lookup.value.query == keyword) {
            aliasesInUse = allAliases.toSet()
            vod.lookupVod(keyword, item.year, allAliases)
        }
    }
    var timedOut by remember(item) { mutableStateOf(false) }
    var refreshId by remember(item) { mutableStateOf(0) }
    LaunchedEffect(item, refreshId) { timedOut = false; vod.prewarmSpiders(); kotlinx.coroutines.delay(12_000); timedOut = true }
    val animeSources = if (animeUi.title == keyword) animeUi.sources else emptyList()
    val vodSources = if (vodUi.query == keyword) vodUi.sources else emptyList()
    // 找到了的源（曾播通的源置前，其余动漫规则在前、影视接口在后）；没找到 / 失败的静默不列。
    val foundAll: List<Pair<String, AnimeSourceState>> = animeSources.filter { it.item != null }.map { "a:${it.ruleName}" to it } +
        vodSources.filter { it.item != null }.map { s ->
            "v:${s.siteId}" to AnimeSourceState(s.siteName, loading = s.loading,
                item = AnimeSearchItem(s.siteId, s.item!!.name, s.item.id, s.item.pic), roads = s.item.roads)
        }
    val found = PreferredSources.order(keyword, foundAll, PreferredSources.preferred(keyword)) { it.first }
    val searching = hasSources && !timedOut && (animeSources.any { it.loading } || vodSources.any { it.loading } ||
        (rules.any { it.enabled } && animeUi.title != keyword) || (sites.any { it.enabled && !it.isAggregate && it.searchable } && vodUi.query != keyword))
    // 自动选中第一个读好选集的源，之后不跟着后到的结果跳；用户点了哪张就是哪张。
    var picked by remember(item) { mutableStateOf<String?>(null) }
    val firstReady = found.firstOrNull { it.second.ready }?.first
    LaunchedEffect(firstReady, picked, found.map { it.first to it.second.ready }) {
        if (found.none { it.first == picked && it.second.ready }) picked = firstReady
    }
    val current = found.firstOrNull { it.first == picked }
    var road by remember(picked) { mutableStateOf(0) }
    val roads = current?.second?.roads.orEmpty()
    val safeRoad = road.coerceIn(0, (roads.size - 1).coerceAtLeast(0))
    val episodes = roads.getOrNull(safeRoad)?.episodes.orEmpty()
    val vodPick = current?.first?.takeIf { it.startsWith("v:") }?.let { key -> vodSources.firstOrNull { "v:${it.siteId}" == key }?.item }
    val animeResume = current?.second?.item?.takeIf { current.first.startsWith("a:") }?.let { i ->
        animeHistory.firstOrNull { it.id == animeHistoryId(i.ruleName, i.src) }?.takeIf { it.road == safeRoad }
    }
    val vodHistory by vod.history.collectAsStateWithLifecycle()
    val vodResume = vodPick?.let { selected -> vodHistory.firstOrNull { it.id == selected.key && it.road == safeRoad } }
    val resumeEpisode = (animeResume?.episode ?: vodResume?.episode)?.takeIf { it in episodes.indices }
    val resumePosition = animeResume?.positionMs ?: vodResume?.positionMs ?: 0L
    val resumeDuration = animeResume?.durationMs ?: vodResume?.durationMs ?: 0L
    val resumeProgress = if (resumeEpisode == null || resumeDuration <= 0) null else
        (resumePosition.toFloat() / resumeDuration).coerceIn(0f, 1f)
    val chaseTarget = if (vodPick != null) PluginFavorite(vodPick.key, "vod", item.title, item.cover,
        siteId = vodPick.siteId, vodId = vodPick.id) else current?.second?.item?.let { source ->
        PluginFavorite("anime:${source.ruleName}:${source.src}", "anime", item.title, item.cover,
            ruleName = source.ruleName, src = source.src)
    }
    var chasing by remember(chaseTarget?.key) { mutableStateOf(chaseTarget?.let { PluginDetailPrefs.isFavorite(context, it.key) } == true) }
    val favKey = "rec:${item.providerId}:${item.id}"
    var favorite by remember(favKey) { mutableStateOf(PluginDetailPrefs.isFavorite(context, favKey)) }
    var markedWatched by remember(favKey) { mutableStateOf(PluginDetailPrefs.isWatched(context, favKey)) }
    var allUnwatched by remember(favKey) { mutableStateOf(false) }
    val healthRecords by VodHealthManager.records.collectAsStateWithLifecycle()
    val artwork = item.episodeArtwork()
    fun play(ep: Int, fromStart: Boolean = false) {
        if (current == null || ep !in episodes.indices) return
        if (vodPick != null) {
            vod.playVod(vodPick, safeRoad, ep, fromStart = fromStart, artwork = artwork)
            model.selectTab(AppTab.VOD_PLAYER)
        } else {
            val source = current.second.item ?: return
            plugins.playAnime(source, roads, safeRoad, ep, fromStart = fromStart, artwork = artwork)
            model.selectTab(AppTab.ANIME_PLAYER)
        }
    }
    val noneFound = hasSources && !searching && found.none { it.second.ready }
    val changeKeyword = { model.openSearchForEditing(keyword) }
    PluginCinemaDetail(
        title = item.title,
        // 第 4.1 刀：有透明剧名 Logo（TMDB images.logos）时，hero 用干净横版剧照（没有就海报），标题位只渲染 Logo，不再叠白色大字。
        image = detail?.logo?.takeIf { it.isNotBlank() }?.let { detail?.backdrop?.takeIf { b -> b.isNotBlank() } ?: item.cover } ?: item.cover,
        logoUrl = detail?.logo.orEmpty(),
        meta = listOf(item.year, (detail?.genres?.takeIf { it.isNotEmpty() } ?: item.genres).take(3).joinToString(" "),
            current?.second?.takeIf { it.ready }?.let { "全 ${it.episodeCount} 集" }.orEmpty()),
        secondary = ratings.joinToString("   ") { (name, score) -> "$name ★ %.1f".format(score) }.ifBlank { null },
        playLabel = when {
            !hasSources -> "先去源管理添加你的源"
            episodes.isNotEmpty() -> DetailCapy.playLabel(episodes.size, resumeEpisode, resumePosition, false, null, EpisodeCovers.seasonOf(item.title))
            searching -> "搜索中…"
            else -> "未找到资源 · 换关键词搜索"
        },
        playEnabled = episodes.isNotEmpty() || !hasSources || noneFound,
        playLoading = episodes.isEmpty() && searching,
        onPlay = {
            when {
                !hasSources -> model.selectTab(AppTab.SOURCE_MANAGER)
                noneFound -> changeKeyword()
                else -> play(resumeEpisode ?: 0)
            }
        },
        onBack = { model.closePluginPage(AppTab.REC_DETAIL) },
        summary = DetailCapy.preferChineseSummary(detail?.summary, item.summary),
        roads = roads.map { it.name },
        selectedRoad = safeRoad,
        onRoad = { road = it },
        episodes = episodes.map { it.name },
        sourceCovers = episodes.map { it.cover },
        currentEpisode = resumeEpisode,
        onEpisode = { play(it) },
        episodeWatched = { i -> markedWatched || DetailCapy.episodeState(i, resumeEpisode, if (i == resumeEpisode) resumeProgress else null, resumeEpisode, markedAllWatched = markedWatched, markedAllUnwatched = allUnwatched).watched },
        episodeProgress = { i -> if (i == resumeEpisode) resumeProgress else null },
        onPlayFromStart = { play(0, fromStart = true) },
        onSetAllWatched = { all ->
            if (all) { allUnwatched = false; markedWatched = PluginDetailPrefs.markWatched(context, favKey, true) }
            else { markedWatched = false; allUnwatched = true; PluginDetailPrefs.markWatched(context, favKey, false) }
        },
        externalLinks = DetailCapy.externalLinks(detail?.tmdbId.orEmpty(), detail?.imdbId.orEmpty(), item.mediaType),
        schedule = if (item.providerId == BangumiRecommend.id) DetailSchedule.bangumi(item.id.toLongOrNull())
            else DetailSchedule.tmdb(detail?.nextAirDate, detail?.nextEpisode),
        onAddChase = if (chaseTarget == null || episodes.isEmpty()) null else ({
            chasing = PluginDetailPrefs.isFavorite(context, chaseTarget.key) || PluginDetailPrefs.toggleFavorite(context, chaseTarget)
        }),
        chaseAdded = chasing,
        statusTag = DetailCapy.followTag(detail?.seasonCount ?: 0, detail?.nextEpisode),
        modifier = Modifier.testTag("rec_detail"),
        artwork = artwork,
        // 第 3 波：推荐详情的简介优先中文；页面统一为海报主色沉浸深底。
        plainPage = false,
        onRefresh = if (!hasSources || searching) null else ({
            refreshId++
            plugins.openAnimeSubject(keyword, null, null, 0, aliases = allAliases)
            vod.lookupVod(keyword, item.year, allAliases)
        }),
        actions = {
            com.hongguo.android.CinemaRoundAction(if (favorite) COUIIcons.FavoritesFill else COUIIcons.Favorites,
                if (favorite) "已收藏" else "收藏", active = favorite,
                onClick = {
                    favorite = PluginDetailPrefs.toggleFavorite(context, PluginFavorite(favKey, "rec", item.title, item.cover, mediaType = item.mediaType))
                }, modifier = Modifier.testTag("detail_favorite"))
            com.hongguo.android.CinemaRoundAction(COUIIcons.Ok, if (markedWatched) "已观看" else "标为已看", active = markedWatched,
                onClick = { markedWatched = PluginDetailPrefs.toggleWatched(context, favKey); allUnwatched = !markedWatched }, modifier = Modifier.testTag("detail_watched"))
        },
        beforeEpisodes = {
            if (hasSources) item(key = "sources") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // d19（照卡皮巴拉录屏）：「资源」区块——一打开就自动搜，搜索中 → 结果卡 / 暂无可播放资源。
                    CinemaSectionHeader("资源", count = found.size.takeIf { !searching && it > 0 })
                    when {
                        found.isEmpty() && searching -> Row(Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin).testTag("rec_res_searching"),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(COUIIcons.Search, null, tint = COUITheme.colorScheme.labelSecondary, modifier = Modifier.size(18.dp))
                            Text("搜索中…", style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
                            CircularProgressIndicator(size = 14.dp, strokeWidth = 2.dp)
                        }
                        found.isEmpty() -> Column(Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            DetailEmptyResourceNotice(keyword)
                            SmallAction("换关键词", changeKeyword)
                        }
                        found.size == 1 -> Box(Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin)) {
                            val (key, s) = found.first()
                            AnimeSourceCard(s, selected = key == picked, fill = true, onClick = if (!s.ready || key == picked) null else ({ picked = key }))
                        }
                        else -> CinemaRow(found, key = { it.first }) { _, (key, s) ->
                            AnimeSourceCard(s, selected = key == picked, onClick = if (!s.ready || key == picked) null else ({ picked = key }))
                        }
                    }
                }
            }
        },
        extra = {
            val vodSite = vodPick?.siteId?.let { id -> sites.firstOrNull { it.id == id } }
            if (vodSite != null) item(key = "resource_line") {
                val rec = healthRecords[vodSite.id]
                DetailResourceLine(vodSite.name, DetailCapy.resourceStatus(rec?.abnormal == true, rec?.lastOk == true,
                    rec?.avgLatencyMs ?: 0L, rec?.checked == true))
            }
            // d19：演员阵容（豆瓣演职员 / TVmaze 演员 / Bangumi 角色与声优），有数据才显示。
            val cast = detail?.cast.orEmpty()
            if (cast.isNotEmpty()) item(key = "cast") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CinemaSectionHeader("演员阵容", count = cast.size)
                    CinemaRow(cast, key = { "cast_${it.name}_${it.role}" }) { _, p ->
                        Column(Modifier.width(76.dp).testTag("rec_cast"), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.size(64.dp).clip(androidx.compose.foundation.shape.CircleShape).background(COUITheme.colorScheme.container4)) {
                                val request = com.hongguo.android.rememberCrossfadeRequest(p.avatar)
                                if (request != null) coil.compose.AsyncImage(request, p.name, Modifier.fillMaxSize(),
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                            }
                            Text(p.name, style = com.hongguo.android.ui.DiemuMaterial.CardSub, color = COUITheme.colorScheme.labelPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            if (p.role.isNotBlank()) Text(p.role, style = COUITheme.textStyles.bodyXS.copy(fontSize = 10.sp), color = COUITheme.colorScheme.labelSecondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
            if (noneFound && found.isNotEmpty()) item(key = "none_ready") {
                Box(Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin)) { SmallAction("换关键词", changeKeyword) }
            }
            // 第 3 波（真机反馈）：去掉了详情页底部「动画趋势来自 AniList」灰字署名。
        },
    )
}


// ---------------- d19 推荐页卡片 ----------------

private const val REC_PLAYLIST_TITLE = "全网热播发现"

private fun RecItem.wideImage(): String = backdrop.ifBlank { cover }

/** 16:9 横图（有剧照用剧照，否则竖版海报居中裁切）—— 12dp 圆角（录屏「热映」卡）。图晚到淡入，不阻塞文字。 */
@Composable
private fun RecWideImage(item: RecItem, onClick: () -> Unit) {
    val shape = io.github.suqi8.coui.kmp.squircle.SquircleShape(12.dp)
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(COUITheme.colorScheme.container4).couiClickable(onClick = onClick)) {
        val request = com.hongguo.android.rememberCrossfadeRequest(item.wideImage())
        if (request != null) coil.compose.AsyncImage(request, item.title, Modifier.fillMaxSize(),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop, alignment = Alignment.Center)
    }
}

/** 「热门剧集趋势 / 热门电影趋势」：16:9 横图 + 卡下左侧大号排名数字 + 标题 / 年份。 */
@Composable
private fun RecRankedCard(rank: Int, item: RecItem, onClick: () -> Unit) {
    Column(Modifier.width(240.dp).testTag("rec_ranked"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RecWideImage(item, onClick)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("$rank", style = COUITheme.textStyles.headlineL.copy(fontSize = 34.sp, lineHeight = 36.sp, fontWeight = FontWeight.Black),
                color = com.hongguo.android.HomeInk.primary())
            Column(Modifier.weight(1f)) {
                Text(item.title, style = com.hongguo.android.ui.DiemuMaterial.CardTitle, color = com.hongguo.android.HomeInk.primary(),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.year.isNotBlank()) Text(item.year, style = com.hongguo.android.ui.DiemuMaterial.CardSub, color = com.hongguo.android.HomeInk.secondary())
            }
        }
    }
}

/**
 * 「热映 / 热门剧集 / 电影 / 动画 / 国产剧 / 全球口碑」：按 Capy 录屏（t=14~16s「热映」行）的 16:9 横封面卡——
 * 12dp 大圆角剧照 + 下方紧贴左对齐简洁片名 + 灰字年份，不乱塞简介 / 标签（188dp 宽，一屏正好露 2 张半）。
 */
@Composable
private fun RecLandscapeCard(item: RecItem, onClick: () -> Unit, width: androidx.compose.ui.unit.Dp = 188.dp) {
    val colors = COUITheme.colorScheme
    Column(Modifier.width(width).testTag("rec_item"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        RecWideImage(item, onClick)
        Text(item.title, Modifier.padding(horizontal = 2.dp, vertical = 0.dp), color = com.hongguo.android.HomeInk.primary(),
            fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (item.year.isNotBlank()) Text(item.year, Modifier.padding(horizontal = 2.dp), color = com.hongguo.android.HomeInk.secondary(),
            fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1)
    }
}

/** 追番日历：周几胶囊（今天在前）+ 当天的番（左侧小海报 + 名称 + 评分）横滑。 */
@Composable
private fun RecCalendar(section: RecSection, open: (RecItem) -> Unit) {
    var day by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    val safe = day.coerceIn(0, (section.days.size - 1).coerceAtLeast(0))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        io.github.suqi8.coui.kmp.basic.ChipTabRow(tabs = section.days.map { it.title.substringAfter(" · ").ifBlank { it.title } },
            selectedTabIndex = safe, onTabSelected = { day = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin).testTag("rec_calendar_days"),
            horizontalPadding = 0.dp)
        val items = section.days.getOrNull(safe)?.items.orEmpty()
        CinemaRow(items, key = { "cal_${safe}_${it.id}" }) { _, item ->
            com.hongguo.android.ui.DiemuCard(onClick = { open(item) }, padding = PaddingValues(8.dp),
                modifier = Modifier.width(220.dp).testTag("rec_calendar_item")) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    com.hongguo.android.Cover(item.cover, Modifier.width(44.dp).aspectRatio(2f / 3f), androidx.compose.ui.layout.ContentScale.Crop)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.title, style = com.hongguo.android.ui.DiemuMaterial.CardTitle, color = com.hongguo.android.HomeInk.primary(),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val meta = item.metaLine()
                        if (meta.isNotBlank()) Text(meta, style = com.hongguo.android.ui.DiemuMaterial.CardSub, color = com.hongguo.android.HomeInk.secondary())
                    }
                }
            }
        }
    }
}

/** 推荐数据读取中的骨架：两行 16:9 灰块（同卡片尺寸，数据到了原地换成真卡）。 */
@Composable
private fun RecSkeleton() {
    Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
        repeat(2) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.padding(horizontal = com.hongguo.android.ui.DiemuMaterial.PageMargin).width(120.dp).height(18.dp)
                    .clip(RoundedCornerShape(6.dp)).background(COUITheme.colorScheme.container4))
                CinemaRow(listOf(0, 1, 2), key = { it }) { _, _ ->
                    Column(Modifier.width(240.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(com.hongguo.android.ui.DiemuMaterial.CardRadius))
                            .background(COUITheme.colorScheme.container4))
                        Box(Modifier.width(140.dp).height(12.dp).clip(RoundedCornerShape(4.dp)).background(COUITheme.colorScheme.container4))
                    }
                }
            }
        }
    }
}

private const val REC_LIST_COLUMNS = 3

/** LazyColumn 按行计数。最后 5 部中任一部可见（或已滑到页脚）时预取下一页。 */
internal fun recListNearEnd(itemCount: Int, lastVisibleIndex: Int, hasMediaTabs: Boolean): Boolean {
    val lastVisibleRow = lastVisibleIndex - if (hasMediaTabs) 1 else 0
    return itemCount > 0 && lastVisibleRow >= (itemCount - 5).coerceAtLeast(0) / REC_LIST_COLUMNS
}

/** 每次切换类型独立持有列表与请求；首页已有的那一页可以直接复用。 */
internal class RecListPager(section: RecSection?, mediaType: String) {
    val source = when (val initial = section?.source) {
        is RecSectionSource.TmdbPlatformSource -> initial.copy(mediaType = mediaType)
        else -> initial
    }
    private val initialItems = if (source == section?.source) section?.items.orEmpty() else emptyList()
    private val known = HashSet<Triple<String, String, String>>()
    private fun isNew(item: RecItem) = known.add(Triple(item.providerId, item.mediaType, item.id))

    val items = androidx.compose.runtime.mutableStateListOf<RecItem>().apply { addAll(initialItems.filter(::isNew)) }
    private var page = if (items.isEmpty()) 0 else 1
    var hasMore by mutableStateOf(source != null)
        private set
    var failed by mutableStateOf(false)
        private set
    var requestedPage by mutableStateOf(if (hasMore) page + 1 else null)
        private set

    fun requestMore(retry: Boolean = false) {
        if (!hasMore || requestedPage != null || (failed && !retry)) return
        failed = false
        requestedPage = page + 1
    }

    fun receive(result: RecPage) {
        val target = requestedPage ?: return
        requestedPage = null
        if (result.failed || result.page != target) {
            failed = true
            return
        }
        items.addAll(result.items.filter(::isNew))
        page = target
        hasMore = page < result.totalPages.coerceAtMost(500)
        if (page == 1) requestMore()
    }
}

/**
 * 分区标题「>」进的完整列表：三列竖版海报网格。TMDB 来源（热映 / 高分 / 热门剧集 / 本周热门 / 流媒体平台）支持分页：
 * 进页自动预取第 2 页，滑到底自动加载下一页（page+1，直到 TMDB 真实 total_pages 上限）；流媒体平台顶部可切「剧集 / 电影」。
 */
@Composable
internal fun RecommendListScreen(model: HongguoViewModel) {
    val context = LocalContext.current
    val rec = remember(context) { VodRepository.get(context).recommend }
    val section = remember { rec.selectedSection }
    val platform = section?.source as? RecSectionSource.TmdbPlatformSource
    var mediaType by androidx.compose.runtime.saveable.rememberSaveable(section?.key) {
        mutableStateOf(platform?.mediaType ?: "tv")
    }
    val pager = remember(section, mediaType) { RecListPager(section, mediaType) }
    val items = pager.items
    val listState = rememberLazyListState()
    val active = com.hongguo.android.LocalPageActive.current
    val target = pager.requestedPage
    // 首屏、预取和重试共用一个请求，离页或切换分类时取消。即使切回原分类，也不会复用旧请求的状态。
    LaunchedEffect(pager, active, target) {
        val source = pager.source ?: return@LaunchedEffect
        if (active && target != null) pager.receive(rec.sourcePage(source, target))
    }

    // 观察去重后的数量，短页追加后重新判断。内容未增加或加载失败时留给用户手动继续。
    LaunchedEffect(listState, pager, active) {
        if (!active || pager.source == null) return@LaunchedEffect
        snapshotFlow {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            val count = items.size
            if (recListNearEnd(count, last, platform != null)) count else 0
        }.collect { count ->
            if (count > 0) pager.requestMore()
        }
    }

    fun switchMedia(mt: String) {
        if (mt == mediaType) return
        mediaType = mt
        listState.requestScrollToItem(0)
    }

    androidx.compose.runtime.CompositionLocalProvider(LocalPluginSharedKey provides pluginSharedKey(AppTab.REC_DETAIL)) {
        CouiPageScaffold(title = section?.title ?: "推荐", modifier = Modifier.fillMaxSize().testTag("rec_list"),
            onBack = { model.closePluginPage(AppTab.REC_LIST) }) { scope ->
            CouiLazyColumn(Modifier.fillMaxSize(), state = listState,
                contentPadding = scope.contentPadding.mergedWith(PaddingValues(start = com.hongguo.android.ui.DiemuMaterial.PageMargin,
                    end = com.hongguo.android.ui.DiemuMaterial.PageMargin, bottom = 16.dp)).plusNavClearance(),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (platform != null) item(key = "media_${platform.platform.id}") {
                    io.github.suqi8.coui.kmp.basic.ChipTabRow(tabs = listOf("剧集", "电影"),
                        selectedTabIndex = if (mediaType == "movie") 1 else 0,
                        onTabSelected = { idx -> switchMedia(if (idx == 0) "tv" else "movie") },
                        modifier = Modifier.fillMaxWidth().testTag("rec_list_media"), horizontalPadding = 0.dp)
                }
                if (items.isEmpty() && !pager.hasMore) item(key = "empty") {
                    PromptText("暂无内容")
                }
                items(count = (items.size + REC_LIST_COLUMNS - 1) / REC_LIST_COLUMNS, key = { "g_${mediaType}_$it" }) { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        repeat(REC_LIST_COLUMNS) { column ->
                            val item = items.getOrNull(row * REC_LIST_COLUMNS + column)
                            if (item == null) Spacer(Modifier.weight(1f))
                            else {
                                Box(Modifier.weight(1f)) {
                                    CinemaPosterCard(item.title, item.metaLine().ifBlank { item.subtitle }, item.cover,
                                        onClick = { rec.selected = item; model.openPluginShared(AppTab.REC_DETAIL, item.cover) },
                                        width = androidx.compose.ui.unit.Dp.Unspecified, modifier = Modifier.fillMaxWidth().testTag("rec_list_item"))
                                }
                            }
                        }
                    }
                }
                if (pager.source != null && (items.isNotEmpty() || pager.hasMore)) item(key = "paging_footer") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                        when {
                            target != null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp)
                                if (target > 1) Text("正在加载下一页…", style = COUITheme.textStyles.bodyS, color = com.hongguo.android.HomeInk.secondary())
                            }
                            pager.failed -> SmallAction("加载失败，点这里重试") { pager.requestMore(retry = true) }
                            pager.hasMore -> SmallAction("加载更多") { pager.requestMore() }
                            else -> Text("已全部加载 · 共 ${items.size} 部", style = COUITheme.textStyles.bodyXS, color = com.hongguo.android.HomeInk.tertiary())
                        }
                    }
                }
            }
        }
    }
}


/** d21：推荐分区 → 页面编辑引擎的数据块（默认渲染 = d19 的原样式）。 */
private fun recSectionSlot(section: RecSection, open: (RecItem) -> Unit, openList: (RecSection) -> Unit): com.hongguo.android.PageSlot {
    val providers = (section.items + section.categories.flatMap { it.second }).map { it.providerId }.distinct()
        .mapNotNull { recommendProvider(it)?.name }.joinToString(" / ")
    val cards = section.items.map { item ->
        com.hongguo.android.PageCard("${item.providerId}_${item.id}", item.title, item.year, item.score, item.cover, item.backdrop,
            item.summary, item.subtitle, onClick = { open(item) })
    }
    val onMore = if (section.style == RecSectionStyle.CATEGORIES) null else ({ openList(section) })
    val kind = when {
        section.items.isNotEmpty() && section.items.all { it.anime } -> "动画"
        section.key.contains("movie") -> "电影"
        else -> "剧集"
    }
    return com.hongguo.android.PageSlot(section.key, section.title, listOf(providers, section.title).filter { it.isNotBlank() }.joinToString(" · "),
        cards, onMore = onMore, kind = kind) { prefix ->
        item(key = prefix) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("rec_row")) {
                CinemaSectionHeader(section.title, onMore = onMore)
                when (section.style) {
                    RecSectionStyle.RANKED -> CinemaRow(section.items, key = { "${section.key}_${it.providerId}_${it.id}" }) { i, item ->
                        RecRankedCard(i + 1, item, onClick = { open(item) })
                    }
                    RecSectionStyle.WIDE -> CinemaRow(section.items, key = { "${section.key}_${it.providerId}_${it.id}" }) { _, item ->
                        RecLandscapeCard(item, onClick = { open(item) })
                    }
                    RecSectionStyle.FEATURE -> CinemaRow(section.items, key = { "${section.key}_${it.providerId}_${it.id}" }) { _, item ->
                        RecLandscapeCard(item, onClick = { open(item) }, width = 300.dp)
                    }
                    // 「高分」：Capy 录屏 t=16~18s 的 2:3 竖向海报堆叠轮播（中卡 61% 屏宽、两侧露边、下方居中粗体片名）。
                    RecSectionStyle.POSTER_STACK -> PageCardsView(cards, PageView.POSTER_STACK)
                    RecSectionStyle.CALENDAR -> RecCalendar(section, open)
                    RecSectionStyle.CATEGORIES -> CinemaRow(section.categories, key = { "cat_${it.first}" }) { _, (genre, items) ->
                        RecGenreCard(genre, "${items.size} 部", items.firstOrNull { it.backdrop.isNotBlank() }?.backdrop ?: items.first().cover,
                            onClick = { openList(RecSection("cat_$genre", genre, RecSectionStyle.WIDE, items)) })
                    }
                }
            }
        }
    }
}


/**
 * 推荐首页「流媒体平台」（参考图 1000026868 / 1000026869）：竖版 2:3 大圆角海报卡（100×143dp、间距 14dp）。
 * 上半部一张清晰的热门剧集剧照铺满（不再斜叠堆砌）；底部一层柔和半透明毛玻璃品牌底条展示字标；
 * 没有海报时用品牌色渐变 + 字标优雅降级。
 */
@Composable
private fun TmdbPlatformRow(loadingId: String?, previews: Map<String, List<RecItem>>, onPick: (TmdbPlatform) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("rec_streaming")) {
        CinemaSectionHeader("流媒体平台")
        LazyRow(Modifier.fillMaxWidth(), flingBehavior = io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior(), contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(TmdbProvider.STREAMING, key = { it.id }) { platform ->
                TmdbPlatformCard(platform, previews[platform.id].orEmpty(), loadingId == platform.id) { onPick(platform) }
            }
        }
    }
}

@Composable
private fun TmdbPlatformCard(platform: TmdbPlatform, previews: List<RecItem>, loading: Boolean, onClick: () -> Unit) {
    val shape = io.github.suqi8.coui.kmp.squircle.SquircleShape(16.dp)
    // 首页提质：一张清晰热门剧照铺满（质量已由 TMDB 源重排保证，取第一张有封面的）。
    val poster = remember(previews) { previews.firstOrNull { it.cover.isNotBlank() }?.cover.orEmpty() }
    val brand = platformBrand(platform.id)
    val lightBar = platformGlassIsLight(platform.id)
    // 100×143dp 的小卡：明确按实际显示尺寸解码（~120×172dp），不按原图解码。
    val posterWidth = 120.dp
    val posterHeight = 172.dp
    Box(Modifier.width(100.dp).aspectRatio(0.70f).clip(shape).background(Brush.verticalGradient(brand))
        .couiClickable(onClick = onClick).testTag("rec_stream_${platform.id}")) {
        if (poster.isNotEmpty()) {
            val request = com.hongguo.android.rememberSizedRequest(poster, posterWidth, posterHeight)
            if (request != null) coil.compose.AsyncImage(request, platform.name, Modifier.matchParentSize(),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        }
        // 底部毛玻璃品牌底条（占卡高 ~36%）：同一张剧照小图模糊垫底 + 半透明磨砂色 + 顶边一道细高光，字标居中。
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(52.dp).testTag("rec_stream_glass_${platform.id}")) {
            if (poster.isNotEmpty()) {
                val blurReq = com.hongguo.android.rememberSizedRequest(poster, 48.dp, 48.dp)
                if (blurReq != null) coil.compose.AsyncImage(blurReq, null,
                    Modifier.matchParentSize().blur(14.dp), contentScale = androidx.compose.ui.layout.ContentScale.Crop, alpha = .90f)
            }
            Box(Modifier.matchParentSize().background(
                if (lightBar) Color.White.copy(alpha = .58f) else Color.Black.copy(alpha = .52f)))
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(0.75.dp)
                .background(Color.White.copy(alpha = if (lightBar) .65f else .30f)))
            Box(Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                PlatformWordmark(platform.id)
            }
        }
        if (loading) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .35f)), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(size = 22.dp, strokeWidth = 2.dp)
        }
    }
}

private val PrimeBlue = Color(0xFF3BA9FF)
private val PrimeInk = Color(0xFF0D57C2)

/** 毛玻璃品牌条是浅色（白磨砂）还是深色（黑磨砂）：Disney+ / Apple tv+ / Prime Video 的字标需要浅底。 */
internal fun platformGlassIsLight(platformId: String): Boolean = when (platformId) {
    "disney", "appletv", "prime" -> true
    else -> false
}

/** 平台品牌降级底色（还没有海报 / 离线时也是品牌色渐变 + 字标，不是灰块）。 */
private fun platformBrand(platformId: String): List<Color> = when (platformId) {
    "netflix" -> listOf(Color(0xFF3A0A0C), Color(0xFF0E0E10))
    "disney" -> listOf(Color(0xFF1B2A6B), Color(0xFF0B1230))
    "appletv" -> listOf(Color(0xFF2A2A2E), Color(0xFF0C0C0E))
    "hbomax" -> listOf(Color(0xFF4B1A8A), Color(0xFF160A2C))
    "prime" -> listOf(Color(0xFF123C66), Color(0xFF081A2E))
    "hulu" -> listOf(Color(0xFF124A3B), Color(0xFF071C16))
    "paramount" -> listOf(Color(0xFF1E3FA8), Color(0xFF0C1A4A))
    else -> listOf(Color(0xFF3A3A3E), Color(0xFF161618))
}

/**
 * 平台排版字标（不用外部 Logo 图）：Netflix 红字、Disney+ 蓝字（浅磨砂上）、tv+ 黑字（浅磨砂上）、
 * HBO max、prime video（蓝色字标 + 微笑弧）、hulu 绿字、Paramount 斜体。
 */
@Composable
private fun PlatformWordmark(platformId: String, modifier: Modifier = Modifier) {
    when (platformId) {
        "netflix" -> Text("NETFLIX", modifier, color = Color(0xFFE50914), fontSize = 21.sp, lineHeight = 24.sp, fontWeight = FontWeight.Black,
            letterSpacing = (-0.6).sp, fontFamily = FontFamily.SansSerif, maxLines = 1)
        "disney" -> Text("Disney+", modifier, color = Color(0xFF1B3FC4), fontSize = 19.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold,
            letterSpacing = 0.2.sp, fontFamily = FontFamily.Serif, maxLines = 1)
        "appletv" -> Text("tv+", modifier, color = Color(0xFF101014), fontSize = 23.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp, maxLines = 1)
        "hbomax" -> Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            Text("HBO", color = Color.White, fontSize = 16.sp, lineHeight = 19.sp, fontWeight = FontWeight.Black, letterSpacing = 0.6.sp, maxLines = 1)
            Text("max", color = Color.White, fontSize = 16.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        "prime" -> Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("prime", color = PrimeInk, fontSize = 14.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(" video", color = PrimeInk, fontSize = 14.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
            // 录屏里 prime video 字标下面有一道蓝色微笑箭头。
            androidx.compose.foundation.Canvas(Modifier.width(42.dp).height(8.dp)) {
                drawArc(color = PrimeInk, startAngle = 22f, sweepAngle = 136f, useCenter = false,
                    topLeft = androidx.compose.ui.geometry.Offset(size.width * 0.10f, -size.height * 0.5f),
                    size = androidx.compose.ui.geometry.Size(size.width * 0.80f, size.height * 1.5f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }
        }
        "hulu" -> Text("hulu", modifier, color = Color(0xFF1CE783), fontSize = 24.sp, lineHeight = 27.sp, fontWeight = FontWeight.Black,
            letterSpacing = (-1.2).sp, maxLines = 1)
        "paramount" -> Text("Paramount", modifier, color = Color(0xFFEDEDF0), fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold,
            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, fontFamily = FontFamily.Serif, maxLines = 1)
        else -> Text(platformId, modifier, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * beta 10（用户 20:45「字的位置不太满意」）：按分类浏览改成卡皮巴拉「分类横向卡片」——16:9 图（宽同横卡 188dp），
 * 中央一枚毛玻璃胶囊压类型名 + 部数。胶囊里是同一张图的高斯模糊 + 28% 黑，浅色图上也看得清（Android 12 以下无模糊时靠暗层保证对比）。
 */
@Composable
internal fun RecGenreCard(name: String, count: String, image: String, onClick: () -> Unit) {
    val shape = io.github.suqi8.coui.kmp.squircle.SquircleShape(16.dp)
    Box(Modifier.width(188.dp).aspectRatio(16f / 9f).clip(shape).background(COUITheme.colorScheme.backgroundWithCard)
        .then(Modifier.couiClickable(onClick = onClick)).testTag("rec_category"), contentAlignment = Alignment.Center) {
        val request = image.takeIf { it.isNotBlank() }?.let { com.hongguo.android.rememberCrossfadeRequest(it) }
        if (request != null) {
            coil.compose.AsyncImage(request, null, Modifier.matchParentSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.12f)))
        }
        Box(Modifier.clip(CircleShape)) {
            if (request != null) coil.compose.AsyncImage(request, null, Modifier.matchParentSize().blur(18.dp),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.28f)).border(0.5.dp, Color.White.copy(alpha = 0.22f), CircleShape))
            Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.Bottom) {
                Text(name, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
                Text(count, Modifier.padding(start = 6.dp, bottom = 1.dp), fontSize = 11.sp, lineHeight = 14.sp, color = Color.White.copy(alpha = 0.78f), maxLines = 1)
            }
        }
    }
}
