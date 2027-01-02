package com.hongguo.android

import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.hongguo.android.ui.DiemuMaterial
import com.hongguo.android.ui.couiClickable
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.LinearProgressIndicator
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Edit
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlin.math.absoluteValue

/*
 * d21 页面编辑引擎（见 PageConfig.kt）。卡片视图照卡皮巴拉 17:22 录屏逐帧（~/workspace/repos/capyplayer-2026-12-31-recommend-cards-notes.md）：
 * 内容卡没有卡底、没有描边——图片单独圆角 14dp，标题直接写在页面底色上（15sp 常规），下一行灰色年份；
 * 只有「片单视图」有自己的卡底（24dp 圆角，剧照取色）。图片表面用 COUI Card（按压 = COUI Tint），不手搓按压。
 */

/** 组件里的一张卡（所有视图共用的数据）。 */
internal data class PageCard(
    val key: String,
    val title: String,
    val year: String = "",
    val score: Double = 0.0,
    val poster: String = "",
    val backdrop: String = "",
    val summary: String = "",
    val subtitle: String = "",
    val progress: Float? = null,
    val onClick: () -> Unit,
) {
    val wide: String get() = backdrop.ifBlank { poster }
    val tall: String get() = poster.ifBlank { backdrop }
}

/**
 * 页面的一个数据块。[default] = 这一块原来的渲染（只在视图为「原样式」时用）；参数是本组件的唯一前缀，
 * 用来拼 LazyColumn 的 key（同一块加两次也不撞 key）。
 */
internal class PageSlot(
    val id: String,
    val title: String,
    val source: String,
    val cards: List<PageCard>,
    val onMore: (() -> Unit)? = null,
    val inDefault: Boolean = true,
    val kind: String = "内容",
    val default: (LazyListScope.(prefix: String) -> Unit)? = null,
) {
    val hasProgress: Boolean get() = cards.any { it.progress != null }
    val views: List<PageView> get() = PageView.choicesFor(default != null, hasProgress)
    val info: PageSlotInfo get() = PageSlotInfo(id, title, source, inDefault)
}

/** 编辑页读的页面目录（页面组合时登记自己当前的数据块）。 */
internal object PageCatalog {
    class Entry(val key: String, val title: String, val slots: List<PageSlot>)
    private val entries = HashMap<String, Entry>()
    var editing by mutableStateOf<String?>(null)
    fun register(key: String, title: String, slots: List<PageSlot>) { entries[key] = Entry(key, title, slots) }
    fun get(key: String): Entry? = entries[key]
}

/** 页面当前生效的配置：保存过的（去掉已不存在的块）或按当前数据块动态生成的默认配置。 */
internal fun pageConfigOf(key: String, slots: List<PageSlot>): PageConfig =
    DiemuPrefs.pageConfig(key)?.existing(slots.map { it.id }.toSet()) ?: PageConfig.defaultFor(slots.map { it.info })

@Composable
internal fun RegisterPage(key: String, title: String, slots: List<PageSlot>) {
    SideEffect { PageCatalog.register(key, title, slots) }
}

/** 页面主体：按配置依次渲染组件，最后是居中「编辑页面」。 */
internal fun LazyListScope.pageEngine(config: PageConfig, slots: List<PageSlot>, onEdit: () -> Unit) {
    val byId = slots.associateBy { it.id }
    config.components.forEach { c ->
        val slot = byId[c.slot] ?: return@forEach
        val prefix = "pe_${c.uid}"
        val default = slot.default
        if (c.view == PageView.DEFAULT && default != null) default(this, prefix)
        else if (slot.cards.isNotEmpty()) item(key = prefix) {
            PageComponentBlock(slot, if (c.view == PageView.DEFAULT) PageView.PORTRAIT else c.view)
        }
    }
    item(key = "pe_edit") { PageEditButton(onEdit) }
}

@Composable
internal fun PageComponentBlock(slot: PageSlot, view: PageView, preview: Boolean = false) {
    if (view == PageView.PLAYLIST) { PagePlaylist(slot, preview); return }
    Column(verticalArrangement = Arrangement.spacedBy(if (preview) 8.dp else 10.dp), modifier = Modifier.testTag("pe_${view.key}")) {
        if (!preview) CinemaSectionHeader(slot.title, onMore = slot.onMore, modifier = Modifier.offset(x = PeMargin - DiemuMaterial.PageMargin))
        PageCardsView(slot.cards, view, preview)
    }
}

@Composable
internal fun PageCardsView(cards: List<PageCard>, view: PageView, preview: Boolean = false) {
    val screen = LocalConfiguration.current.screenWidthDp.dp
    val shown = if (preview) cards.take(6) else cards
    when (view) {
        PageView.DEFAULT -> PeRow(shown) { PePortrait(it, DiemuPrefs.posterSize.rowWidth) }
        // 卡皮巴拉竖向卡片：一屏约 3.3 张（参考帧 202px/720px ≈ 101dp）。
        // d22 实测（卡皮巴拉 720px 帧 = 360dp）：左边距 14dp；竖卡 101dp 间距 9dp；横卡 188dp、信息卡 163dp、媒体库 235dp，间距 10dp。
        PageView.PORTRAIT -> PeRow(shown, 9.dp) { PePortrait(it, 101.dp) }
        PageView.LANDSCAPE -> PeRow(shown) { PeLandscape(it, 188.dp) }
        PageView.CONTINUE -> PeRow(shown) { PeContinue(it, 188.dp) }
        PageView.LIBRARY -> PeRow(shown) { PeLandscape(it, 235.dp, withYear = false) }
        PageView.TOP_INFO -> PeRow(shown) { PeTopInfo(it, 163.dp) }
        PageView.SIDE_INFO -> PeRow(shown) { PeSideInfo(it, screen - PeMargin * 2 - 6.dp) }
        PageView.STACK -> PeStack(shown, 16f / 9f, 0.68f, sideScale = 0.876f, spacing = 15.dp, titleGap = 23.dp, showMeta = true)
        PageView.POSTER_STACK -> PeStack(shown, 2f / 3f, 0.617f, sideScale = 0.9f, spacing = 31.dp, titleGap = 11.dp, showMeta = false)
        PageView.PLAYLIST -> Unit
    }
}

// ---------------- 视图 ----------------

private val ImageRadius = 12.dp
// 卡皮巴拉参考帧实测（720px 帧 = 360dp）：卡间 11dp、标题 12sp、年份 11sp、信息卡粗标题 13sp、简介 11sp。
private val CardGap = 10.dp
internal val PeMargin = 14.dp
private const val InfoRatio = 1.63f

@Composable
private fun PeRow(cards: List<PageCard>, gap: Dp = CardGap, content: @Composable (PageCard) -> Unit) {
    LazyRow(flingBehavior = rememberCOUIFlingBehavior(), modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = PeMargin),
        horizontalArrangement = Arrangement.spacedBy(gap)) {
        itemsIndexed(cards, key = { i, c -> "${c.key}_$i" }) { _, c -> content(c) }
    }
}

/** 图片表面：COUI Card（圆角 14dp、按压 Tint），图未到时是卡片实底。 */
@Composable
private fun PeImage(url: String, ratio: Float, onClick: () -> Unit, modifier: Modifier = Modifier, radius: Dp = ImageRadius,
                    rim: Boolean = false,
                    overlay: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {}) {
    Card(onClick = onClick, cornerRadius = radius, insideMargin = PaddingValues(0.dp), colors = CardDefaults.defaultColors(),
        modifier = modifier.then(if (rim) Modifier.border(1.dp, Color.White.copy(alpha = .14f), SquircleShape(radius)) else Modifier)) {
        Box(Modifier.fillMaxWidth().aspectRatio(ratio)) {
            val request = rememberCrossfadeRequest(url)
            if (request != null) AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            overlay()
        }
    }
}

@Composable
private fun PeTitle(text: String, modifier: Modifier = Modifier, bold: Boolean = false, center: Boolean = false, size: Float = 12f) {
    Text(text, modifier, color = COUITheme.colorScheme.labelPrimary, fontSize = size.sp, lineHeight = (size + 2.5f).sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        textAlign = if (center) TextAlign.Center else null)
}

/** 年份或副标题过长时优先保留评分。 */
@Composable
private fun PeMeta(card: PageCard, withScore: Boolean, center: Boolean = false) {
    val year = card.year.ifBlank { card.subtitle }
    val showScore = withScore && card.score > 0
    if (year.isBlank() && !showScore) return
    val colors = COUITheme.colorScheme
    val style = COUITheme.textStyles.description.copy(fontSize = if (center) 12.sp else 11.sp, lineHeight = 15.sp)
    Row(Modifier.then(if (center) Modifier.fillMaxWidth() else Modifier), horizontalArrangement = if (center) Arrangement.Center else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically) {
        if (year.isNotBlank()) {
            Text(year, modifier = Modifier.weight(1f, fill = false), color = colors.labelSecondary, style = style,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (showScore) {
            if (year.isNotBlank()) Text(" · ", color = colors.labelSecondary, style = style, maxLines = 1)
            // 亮底压深橙色，暗底略微提亮，保持小字号评分清晰。
            val scoreColor = lerp(colors.orange, colors.labelPrimary.copy(alpha = 1f), if (colors.isDark) .20f else .45f)
            Text("★ %.1f".format(card.score), color = scoreColor, style = style, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

@Composable
private fun PePortrait(card: PageCard, width: Dp) {
    Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        PeImage(card.tall, 2f / 3f, card.onClick)
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) { PeTitle(card.title); PeMeta(card, withScore = false) }
    }
}

@Composable
private fun PeLandscape(card: PageCard, width: Dp, withYear: Boolean = true) {
    Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        PeImage(card.wide, 16f / 9f, card.onClick)
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) { PeTitle(card.title); if (withYear) PeMeta(card, withScore = false) }
    }
}

@Composable
private fun PeContinue(card: PageCard, width: Dp) {
    Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        PeImage(card.wide, 16f / 9f, card.onClick, rim = true) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = .5f))))
            Row(Modifier.align(Alignment.BottomStart).padding(start = 13.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Icon(COUIIcons.Play, null, tint = Color.White, modifier = Modifier.size(11.dp))
                // 参考帧：约 45dp 长、3dp 高的半透明白短进度条，已看部分实白。
                Box(Modifier.width(45.dp).height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = .35f))) {
                    Box(Modifier.fillMaxWidth((card.progress ?: 0f).coerceIn(0f, 1f)).height(3.dp).background(Color.White))
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) { PeTitle(card.title); PeMeta(card, withScore = false) }
    }
}

@Composable
private fun PeSideInfo(card: PageCard, width: Dp) {
    Row(Modifier.width(width), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PeImage(card.wide, InfoRatio, card.onClick, Modifier.width(136.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PeTitle(card.title, bold = true, size = 13f)
            PeMeta(card, withScore = true)
            if (card.summary.isNotBlank()) Text(card.summary, color = COUITheme.colorScheme.labelSecondary,
                style = COUITheme.textStyles.description.copy(fontSize = 11.sp, lineHeight = 14.sp),
                maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PeTopInfo(card: PageCard, width: Dp) {
    Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PeImage(card.wide, InfoRatio, card.onClick)
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            PeTitle(card.title, bold = true, size = 13f)
            PeMeta(card, withScore = true)
            if (card.summary.isNotBlank()) Text(card.summary, color = COUITheme.colorScheme.labelSecondary,
                style = COUITheme.textStyles.description.copy(fontSize = 11.sp, lineHeight = 14.sp),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * 堆叠轮播：中间一张大、左右邻居缩小垂直居中只露窄边，横滑按偏移连续缩放；下方居中当前那张的粗体标题（标准堆叠再加年份★）。
 * 参考帧：标准堆叠中卡 68% 屏宽、邻卡 0.876 倍、间距 15dp、标题距图 16dp；竖向海报堆叠 61%、0.9 倍、31dp、7dp。
 */
@Composable
private fun PeStack(cards: List<PageCard>, ratio: Float, widthFraction: Float, sideScale: Float, spacing: Dp, titleGap: Dp, showMeta: Boolean) {
    if (cards.isEmpty()) return
    val screen = LocalConfiguration.current.screenWidthDp.dp
    val itemWidth = screen * widthFraction
    val pager = rememberPagerState(initialPage = if (cards.size > 1) 1 else 0) { cards.size }
    Column(verticalArrangement = Arrangement.spacedBy(titleGap)) {
        HorizontalPager(pager, Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = (screen - itemWidth) / 2),
            pageSpacing = spacing, key = { "${cards[it].key}_$it" }) { page ->
            val offset = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
            val scale = 1f - (1f - sideScale) * offset
            Box(Modifier.width(itemWidth).graphicsLayer { scaleX = scale; scaleY = scale }) {
                PeImage(cards[page].let { if (ratio < 1f) it.tall else it.wide }, ratio, cards[page].onClick, radius = 14.dp)
            }
        }
        val current = cards.getOrNull(pager.currentPage) ?: cards.first()
        Column(Modifier.fillMaxWidth().padding(horizontal = PeMargin), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PeTitle(current.title, Modifier.fillMaxWidth(), bold = true, center = true, size = 15f)
            if (showMeta) PeMeta(current, withScore = true, center = true)
        }
    }
}

/**
 * 片单视图（全网热播发现）—— 推荐首页「片单列表」聚合大卡与页面引擎共用。
 * 按 Capy 录屏（96e395b t=09~14s、片单视图预览帧）与参考图 1000026868：24dp 圆角大卡，上半是全幅横版剧照
 * 多段柔渐变融进下方同系淡彩磨砂卡底（卡底跟着页面淡彩洗色走，不再是生硬灰底）；左下半透大标题「✦ 标题 ✦」
 * 24sp 半粗 + 左右对齐一行灰字「精选…」／「共 N 部」；卡内底部 16:9 横版预览卡（125dp、圆角 12dp）横滑，
 * 预览图无卡片容器 / 无描边（只留图本身的圆角），片名与年份用主文字色（浅色主题深字浅底；深色自动反色）。
 * 整张卡后面垫一层模糊的同图（高斯磨砂质感）。
 */
@Composable
internal fun PlaylistBigCard(title: String, kind: String, cards: List<PageCard>, preview: Boolean = false) {
    val head = cards.firstOrNull { it.backdrop.isNotBlank() }?.backdrop ?: cards.firstOrNull()?.wide.orEmpty()
    val context = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val revision = PosterColors.revision.intValue
    if (head.isNotBlank()) LaunchedEffect(head) { PosterColors.ensure(context, head) }
    val colors = COUITheme.colorScheme
    val dark = colors.isDark
    val avg = PosterColors.palette(head)?.average?.let { Color(it) } ?: colors.backgroundWithCard
    // 卡底：海报主色往页面淡彩底（backgroundWithCard = 搭色后的底）靠——浅色主题是同系淡彩磨砂，深色主题压暗。
    val base = if (dark) lerp(avg, Color.Black, .82f) else lerp(avg, colors.backgroundWithCard, .72f)
    val bottom = if (dark) lerp(avg, Color.Black, .92f) else lerp(avg, colors.backgroundWithCard, .84f)
    val headHeight = if (preview) 142.dp else 210.dp
    val titleColor = colors.labelPrimary
    val detailColor = lerp(colors.labelSecondary, colors.labelPrimary, .4f)
    // 推荐页减负：磨砂底和头图分别按自己的实际显示尺寸解码——磨砂底 28dp 模糊后细节看不出来，
    // 只要 64dp 小图就够；头图按卡片宽度 × 头图高度解码，不按原图全尺寸解码。
    val headWidth = LocalConfiguration.current.screenWidthDp.dp - PeMargin * 2
    val blurReq = rememberSizedRequest(head, 64.dp, 64.dp)
    val headRequest = rememberSizedRequest(head, headWidth, headHeight)
    Box(Modifier.padding(horizontal = PeMargin).fillMaxWidth().clip(SquircleShape(24.dp))
        .background(Brush.verticalGradient(0f to base, 1f to bottom)).testTag("pe_playlist")) {
        // 半透明高斯底：整张卡后面垫一张模糊的同图，质感像录屏里的磨砂玻璃。
        if (blurReq != null) {
            AsyncImage(blurReq, null, Modifier.matchParentSize().blur(28.dp), contentScale = ContentScale.Crop,
                alpha = if (dark) .35f else .30f)
        }
        Column {
            Box(Modifier.fillMaxWidth().height(headHeight)) {
                if (headRequest != null) AsyncImage(headRequest, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                // 柔雾融底：全幅剧照从 30% 处开始多段缓入地溶进卡底（不再是 42% 处突变的硬边），到标题处已完全融进。
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    0f to Color.Transparent, 0.26f to Color.Transparent, 0.46f to base.copy(alpha = .18f),
                    0.62f to base.copy(alpha = .46f), 0.76f to base.copy(alpha = .74f),
                    0.88f to base.copy(alpha = .92f), 1f to base)))
                Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 18.dp)
                    .padding(bottom = if (preview) 8.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("✦", color = titleColor.copy(alpha = .88f), fontSize = 13.sp)
                    Text(title, color = titleColor, fontSize = if (preview) 20.sp else 24.sp, lineHeight = if (preview) 26.sp else 30.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text("✦", color = titleColor.copy(alpha = .88f), fontSize = 13.sp)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(top = 4.dp)) {
                Text("精选$kind", color = detailColor, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Text("共 ${cards.size} 部", color = detailColor, fontSize = 12.sp)
            }
            LazyRow(flingBehavior = rememberCOUIFlingBehavior(), modifier = Modifier.padding(top = if (preview) 8.dp else 12.dp), contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                itemsIndexed(if (preview) cards.take(6) else cards, key = { i, c -> "${c.key}_$i" }) { _, c ->
                    val img = rememberSizedRequest(c.wide, 125.dp, 70.dp)
                    Column(Modifier.width(125.dp)) {
                        // 无卡片容器 / 无描边的纯图圆角预览卡（不叠 COUI Card 的底与边，避免生硬框线）。
                        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(SquircleShape(ImageRadius))
                            .background(colors.container4).couiClickable(onClick = c.onClick)) {
                            if (img != null) AsyncImage(img, c.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(c.title, color = colors.labelPrimary, fontSize = 12.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (c.year.isNotBlank()) Text(c.year, color = detailColor,
                            style = COUITheme.textStyles.description.copy(fontSize = 11.sp, lineHeight = 14.sp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.height(if (preview) 12.dp else 18.dp))
        }
    }
}

@Composable
private fun PagePlaylist(slot: PageSlot, preview: Boolean) {
    PlaylistBigCard(slot.title, slot.kind, slot.cards, preview)
}

/** 页面底部居中「编辑页面」（图标 + 文字）。 */
@Composable
internal fun PageEditButton(onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.clip(CircleShape).couiClickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp).testTag("page_edit"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(COUIIcons.Edit, null, tint = COUITheme.colorScheme.labelSecondary, modifier = Modifier.size(16.dp))
            Text("编辑页面", color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyS)
        }
    }
}
