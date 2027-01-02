package com.hongguo.android

import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import com.hongguo.android.ui.coui.couiHorizontalScroll
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.hongguo.android.ui.AppMotion
import com.hongguo.android.ui.couiClickable
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.LinearProgressIndicator
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.ChevronForward
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Image
import io.github.suqi8.coui.kmp.theme.COUITheme
import com.hongguo.android.ui.DiemuMaterial
import com.hongguo.android.ui.DiemuCard
import com.hongguo.android.ui.DiemuImageCard
import com.hongguo.android.ui.DiemuImageScrim
import kotlin.math.max
import kotlin.math.min

/*
 * d8：照 CapyPlayer 录屏（~/workspace/repos/capyplayer-home-detail-notes.md）做的「影院」式首页与详情的共用件，
 * 短剧（红果）、影视（苹果CMS / TVBox）、动漫（Kazumi 规则 + Bangumi）三套页面共用，全部是 COUI 组件：
 * Button / IconButton / Card / LinearProgressIndicator / Text，颜色只读 COUITheme（随 PosterTintedTheme 取色），
 * 图片淡入统一 AppMotion.ImageCrossfadeMillis，尺寸变化走 AppMotion 主弹簧。
 */

/** 详情页大海报的几何：铺满宽度的海报帧、可见槽位与渐隐带。纯函数，便于单测。 */
internal object CinemaHeroGeometry {
    /** 可见槽位占屏高的比例（录屏：海报约 45% 屏高处开始渐隐，到 55–60% 融进底色）。 */
    const val SlotFraction = 0.58f
    /** 槽位底部用于渐隐的比例。 */
    const val FadeFraction = 0.38f

    fun frameHeight(width: Dp, posterRatio: Float): Dp = width / posterRatio

    fun slotHeight(width: Dp, screenHeight: Dp, posterRatio: Float): Dp =
        minOf(frameHeight(width, posterRatio), screenHeight * SlotFraction)

    /** 渐隐带（层内坐标，px）：下拉 [heroTopPx] > 0 时整条带跟内容一起下移、露出更多海报，但不超出海报帧。 */
    fun fadeBand(slotPx: Float, framePx: Float, heroTopPx: Float): Pair<Float, Float> {
        val end = min(slotPx + max(heroTopPx, 0f), framePx)
        val start = end - slotPx * FadeFraction
        return start to end
    }

    /** 图层跟随正常上滚（负值）；下拉（正值）时图层固定不动。 */
    fun layerTranslation(heroTopPx: Float): Float = min(heroTopPx, 0f)

    /** 第 4 波：下拉时海报等比微放大（最多 1.12×），配合深色底无缝融色不露白雾断层。纯函数。 */
    fun pullScale(heroTopPx: Float, slotPx: Float): Float =
        if (heroTopPx <= 0f || slotPx <= 0f) 1f else (1f + (heroTopPx / slotPx) * 0.12f).coerceAtMost(1.12f)
}

/**
 * 固定在列表背后的大海报（清晰原图，铺满宽度、顶对齐裁切），底部渐隐成透明、露出页面的取色底色。
 * [heroTopPx] 是 hero 条目顶边相对页面的位置（只在绘制阶段读，滚动不重组）；[visible] 为 false（hero 已滚出）时整层不画。
 */
@Composable
internal fun CinemaHeroBackdrop(
    request: Any?,
    slotHeight: Dp,
    frameHeight: Dp,
    heroTopPx: () -> Float,
    visible: () -> Boolean,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    onSuccess: () -> Unit = {},
    onError: () -> Unit = {},
) {
    val density = LocalDensity.current
    val slotPx = with(density) { slotHeight.toPx() }
    Box(
        modifier
            .fillMaxWidth()
            .height(frameHeight)
            .graphicsLayer {
                alpha = if (visible()) 1f else 0f
                translationY = CinemaHeroGeometry.layerTranslation(heroTopPx())
                val scale = CinemaHeroGeometry.pullScale(heroTopPx(), slotPx)
                scaleX = scale
                scaleY = scale
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                val (start, end) = CinemaHeroGeometry.fadeBand(slotPx, size.height, heroTopPx())
                drawRect(
                    Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = start, endY = end),
                    blendMode = BlendMode.DstIn,
                )
            }
            .testTag("cinema_hero_backdrop"),
    ) {
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                onSuccess = { onSuccess() },
                onError = { onError() },
                modifier = Modifier.fillMaxSize(),
            )
        }
        // 顶部压暗：状态栏与返回钮落在照片上，两种主题都是黑色 scrim（同旧版 0.36 → 0）。
        Box(Modifier.fillMaxWidth().height(slotHeight * 0.3f).background(
            Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.36f), 1f to Color.Transparent)))
    }
}

/** hero 槽位里压在海报渐隐带上的大号片名与元信息。 */
@Composable
internal fun BoxScope.CinemaTitleBlock(
    title: String,
    meta: List<String>,
    secondary: String? = null,
    statusTag: String? = null,
    /** 第 4.1 刀：透明剧名 Logo（TMDB images.logos）。加载成功时只显示 Logo，绝不再叠白色大字标题。 */
    logoUrl: String? = null,
) {
    val colors = COUITheme.colorScheme
    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = DiemuMaterial.PageMargin).padding(bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val logo = logoUrl?.trim().orEmpty()
        if (logo.isNotEmpty()) {
            var logoFailed by remember(logo) { mutableStateOf(false) }
            if (!logoFailed) {
                val request = rememberCrossfadeRequest(logo)
                if (request != null) {
                    AsyncImage(
                        model = request,
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        onError = { logoFailed = true },
                        modifier = Modifier.fillMaxWidth(0.72f).height(64.dp).testTag("cinema_title_logo"),
                    )
                }
            }
            // 只有 Logo 加载失败才退回文字标题（同一时刻只存在一种标题，不会叠影）。
            if (logoFailed) CinemaTitleText(title, colors)
        } else {
            CinemaTitleText(title, colors)
        }
        val line = meta.filter { it.isNotBlank() }.joinToString(" · ")
        if (line.isNotEmpty()) Text(line, color = HomeInk.secondary(), style = COUITheme.textStyles.bodyS,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!secondary.isNullOrBlank()) Text(secondary, color = HomeInk.secondary(), style = COUITheme.textStyles.bodyXS,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!statusTag.isNullOrBlank()) {
            Text(
                statusTag,
                color = colors.primaryText,
                style = COUITheme.textStyles.bodyXS.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.primary.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("cinema_status_tag"),
            )
        }
    }
}

/** 文字标题（仅在没有 Logo 或 Logo 加载失败时渲染）。 */
@Composable
private fun CinemaTitleText(title: String, colors: io.github.suqi8.coui.kmp.theme.Colors) {
    Text(
        title,
        color = HomeInk.primary(),
        style = COUITheme.textStyles.headlineM.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Black),
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.testTag("cinema_title"),
    )
}

/**
 * 主按钮「▶ 续播 / 播放」（材质表第 8 条：COUI Button 胶囊）。
 * d12（用户截图 1000025945：白胶囊右侧和底边一圈不均匀的深色描边）：根因是白色自定义填充让 COUI 走了 Secondary
 * 材质层（边缘光），外面又叠了一圈 CircleShape 描边——描边是正圆角、按钮是 COUI 超椭圆，两条轮廓错开。
 * 现在就是 COUI 自己的主色按钮：buttonColorsPrimary（取色后的主色 + onPrimary），材质 Auto → Primary 预设，不加任何描边阴影。
 */
/** 第 4.1 刀：不可播白胶囊的禁用态配色（浅灰半透明底 + 亮白字，深色海报底上也清晰可读）。 */
internal val WhitePillDisabledBg = Color(0x40FFFFFF)
internal val WhitePillDisabledText = Color(0xFFF2F5F9)

@Composable
internal fun CinemaPlayPill(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false,
                            whitePill: Boolean = false) {
    // 第 4.1 刀（真机录屏：详情页「暂无可播放资源」禁用胶囊变成黑底黑字完全看不清）：
    // 白胶囊禁用态改清晰高对比的浅灰半透明胶囊 + 亮白字；绝不深字压深底。
    val disabled = !enabled && !loading
    val content = when {
        whitePill && disabled -> WhitePillDisabledText
        whitePill -> Color(0xFF10151C)
        enabled || loading -> COUITheme.colorScheme.onPrimary
        else -> COUITheme.colorScheme.disabledOnPrimaryButton
    }
    Button(
        onClick = onClick,
        // 加载中仍用主色实底（不是禁用灰），只是点不动。
        enabled = enabled,
        cornerRadius = 26.dp,
        minHeight = 52.dp,
        colors = if (whitePill) ButtonDefaults.buttonColors(
            color = Color.White,
            disabledColor = WhitePillDisabledBg,
            contentColor = Color(0xFF10151C),
            disabledContentColor = WhitePillDisabledText,
        ) else if (loading) ButtonDefaults.buttonColorsPrimary(disabledColor = COUITheme.colorScheme.primary,
                disabledContentColor = COUITheme.colorScheme.onPrimary) else ButtonDefaults.buttonColorsPrimary(),
        // d12 边距统一：主按钮左右与页面同为 16dp（原来 86% 宽，左右各 ~28dp，和下面卡片对不齐）。
        modifier = modifier
            .padding(horizontal = DiemuMaterial.PageMargin)
            .fillMaxWidth()
            .testTag("cinema_play"),
    ) {
        com.hongguo.android.ui.AnimatedLoadingSwap(loading, spinner = {
            CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp,
                colors = ProgressIndicatorDefaults.loadingViewColors(foregroundColor = content, backgroundColor = Color.Transparent))
        }) {
            Icon(COUIIcons.Play, null, tint = content, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(6.dp))
        androidx.compose.animation.AnimatedContent(
            targetState = label,
            transitionSpec = {
                (androidx.compose.animation.fadeIn(com.hongguo.android.ui.AppMotion.fadeSpec()) togetherWith
                    androidx.compose.animation.fadeOut(com.hongguo.android.ui.AppMotion.fadeSpec()))
                    .using(androidx.compose.animation.SizeTransform(clip = false))
            },
            label = "cinemaPlayLabel",
        ) { text ->
            Text(text, color = content, style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.Bold),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 圆形图标操作 + 下方小字（录屏：收藏 / 从头播放 / 已观看 / 视频 / 字幕）。 */
@Composable
internal fun CinemaRoundAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    iconContent: (@Composable () -> Unit)? = null,
) {
    val colors = COUITheme.colorScheme
    Column(modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            backgroundColor = if (colors.isDark) colors.backgroundWithCard.copy(alpha = .42f) else colors.cardBackground,
            cornerRadius = DiemuMaterial.ActionSize / 2,
            minWidth = DiemuMaterial.ActionSize,
            minHeight = DiemuMaterial.ActionSize,
        ) {
            if (iconContent != null) iconContent()
            else Icon(icon, label, tint = if (active) colors.primaryText else HomeInk.primary(), modifier = Modifier.size(22.dp))
        }
        Text(label, color = if (active) colors.primaryText else HomeInk.secondary(), style = COUITheme.textStyles.bodyXS,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun CinemaActionRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    // 横滑：快捷圆钮多了也不会挤出屏幕（5 个钮在 360dp 屏上可滑）。
    Row(modifier.fillMaxWidth().couiHorizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.Top) { content() }
}

/** 简介：两行居中折叠，点按展开 / 收起（尺寸变化走 COUI 主弹簧）。 */
@Composable
internal fun CinemaSummary(text: String, expanded: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        text,
        color = HomeInk.secondary(),
        style = COUITheme.textStyles.bodyM.copy(lineHeight = 21.sp),
        textAlign = TextAlign.Center,
        maxLines = if (expanded) Int.MAX_VALUE else if (text.any { it.code in 0x4E00..0x9FFF }) 2 else 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(AppMotion.sizeSpring())
            .clip(io.github.suqi8.coui.kmp.squircle.SquircleShape(12.dp))
            .couiClickable(onClickLabel = if (expanded) "收起简介" else "展开简介", onClick = onToggle)
            // d12 边距统一：页面左右 16dp（材质表 PageMargin），与主按钮、播放源卡同一条边。
            .padding(horizontal = DiemuMaterial.PageMargin, vertical = 4.dp)
            .testTag("cinema_summary"),
    )
}

/**
 * 轮播评分行里的一枚（Capy 录屏 t=06~09s 的紧凑横向评分行）：左侧小品牌徽标盖 + 右侧分数（TMDB 72% / Bangumi 8.3）。
 * 只显示真实读到的评分，没有就不画，不造假分数。
 */
@Composable
internal fun CinemaRatingChip(name: String, value: String, modifier: Modifier = Modifier) {
    val colors = COUITheme.colorScheme
    val label: String; val bg: Color
    when {
        name.startsWith("TMDB", true) -> { label = "TMDB"; bg = Color(0xFF01B4E4) }
        name.startsWith("Bangumi", true) -> { label = "BGM"; bg = Color(0xFFF09199) }
        name.contains("豆瓣") -> { label = "豆瓣"; bg = Color(0xFF2E9B4F) }
        name.startsWith("TVmaze", true) -> { label = "TVm"; bg = Color(0xFF3B5BA9) }
        name.startsWith("AniList", true) -> { label = "AL"; bg = Color(0xFF02A9FF) }
        name.contains("哔哩") || name.contains("B站") -> { label = "BILI"; bg = Color(0xFFFB7299) }
        else -> { label = name.take(4); bg = HomeInk.tertiary() }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.clip(RoundedCornerShape(4.dp)).background(bg).padding(horizontal = 4.dp, vertical = 1.5.dp), contentAlignment = Alignment.Center) {
            Text(label, color = Color.White, fontSize = 8.sp, lineHeight = 10.sp, fontWeight = FontWeight.Black, maxLines = 1)
        }
        Text(value, color = HomeInk.primary(), fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** 分区标题：「热门电影 129 ›」。[onMore] 为空时不显示箭头、不可点。 */
@Composable
internal fun CinemaSectionHeader(title: String, count: Int? = null, onMore: (() -> Unit)? = null, modifier: Modifier = Modifier,
                                 trailing: @Composable () -> Unit = {}) {
    val colors = COUITheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = DiemuMaterial.PageMargin - 4.dp)
            .then(if (onMore != null) Modifier.clip(io.github.suqi8.coui.kmp.squircle.SquircleShape(10.dp)).couiClickable(onClick = onMore) else Modifier)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, color = HomeInk.primary(), style = DiemuMaterial.SectionTitle,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (count != null && count > 0) Text("$count", color = HomeInk.secondary(), style = COUITheme.textStyles.bodyS)
        if (onMore != null) Icon(COUIIcons.ChevronForward, null, tint = HomeInk.secondary(), modifier = Modifier.size(16.dp))
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

@Composable
internal fun rememberCrossfadeRequest(url: String): ImageRequest? {
    val context = LocalContext.current
    val dataSaver = DiemuPrefs.dataSaver
    return remember(context, url, dataSaver) {
        // d10：同一地址的小图（卡片上已显示的那张）在内存缓存里就先垫上，详情大图不再从空容器等起；没有缓存时照常淡入。
        url.trim().takeIf { it.isNotEmpty() }?.let {
            ImageRequest.Builder(context).data(it).placeholderMemoryCacheKey(it).crossfade(AppMotion.ImageCrossfadeMillis)
                .apply { if (dataSaver) size(200) }.build()
        }
    }
}

/**
 * 指定显示尺寸的图片请求：明确告诉 Coil 解码尺寸（dp → px），小卡片 / 叠图不再按原图或全屏尺寸解码。
 * 尺寸不同会各占一条 Coil 内存缓存键，所以只在推荐页这类固定尺寸的大图复用场景使用。
 */
@Composable
internal fun rememberSizedRequest(url: String, width: Dp, height: Dp): ImageRequest? {
    val context = LocalContext.current
    val density = LocalDensity.current
    val dataSaver = DiemuPrefs.dataSaver
    return remember(context, url, width, height, density.density, dataSaver) {
        val scale = if (dataSaver) .55f else 1f
        val w = with(density) { width.roundToPx() }.let { (it * scale).toInt() }.coerceAtLeast(1)
        val h = with(density) { height.roundToPx() }.let { (it * scale).toInt() }.coerceAtLeast(1)
        url.trim().takeIf { it.isNotEmpty() }?.let {
            ImageRequest.Builder(context).data(it).size(w, h).crossfade(AppMotion.ImageCrossfadeMillis).build()
        }
    }
}

/** 竖版海报卡（2:3 / 7:10）：COUI Card + 海报 + 片名 + 副标题。 */
@Composable
internal fun CinemaPosterCard(
    title: String,
    subtitle: String?,
    cover: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = DiemuPrefs.posterSize.rowWidth,
    ratio: Float = 2f / 3f,
    badge: String? = null,
    posterModifier: Modifier = Modifier,
    cardModifier: Modifier = Modifier,
) {
    val colors = COUITheme.colorScheme
    // d13：动漫 / 影视页里的海报卡是一镜到底的源（键由所在页面提供，见 LocalPluginSharedKey）。
    val shareKey = LocalPluginSharedKey.current
    Column(modifier.width(width), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        DiemuImageCard(onClick = onClick, modifier = (if (shareKey != null) Modifier.sharedContainerSource(shareKey, DiemuMaterial.CardRadius) else Modifier).then(cardModifier)) {
            Box((if (shareKey != null) Modifier.sharedPosterSource(shareKey, 0.dp) else Modifier).then(posterModifier).fillMaxWidth().aspectRatio(ratio)) {
                val request = rememberCrossfadeRequest(cover)
                if (request != null) AsyncImage(request, title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (!badge.isNullOrBlank()) CinemaBadge(badge, Modifier.align(Alignment.TopEnd).padding(6.dp))
            }
        }
        Column(Modifier.padding(horizontal = 2.dp)) {
            Text(title, color = HomeInk.primary(), style = DiemuMaterial.CardTitle,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) Text(subtitle, color = HomeInk.secondary(), style = DiemuMaterial.CardSub,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 海报角标（黑色半透明胶囊 + 白字，照片上两种主题一致）。 */
@Composable
internal fun CinemaBadge(text: String, modifier: Modifier = Modifier, leadingPlay: Boolean = false) {
    Row(
        modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.56f)).padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (leadingPlay) Icon(COUIIcons.Play, null, tint = Color.White, modifier = Modifier.size(10.dp))
        Text(text, color = Color.White, style = COUITheme.textStyles.tag, maxLines = 1)
    }
}

/** 「继续观看」横版卡：封面裁成 16:9、底部细进度条、右下角「▶ 剩余」角标，卡下片名与集数。 */
@Composable
internal fun CinemaContinueCard(
    title: String,
    subtitle: String?,
    cover: String,
    progress: Float?,
    badge: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 220.dp,
    cardModifier: Modifier = Modifier,
    posterModifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
) {
    val colors = COUITheme.colorScheme
    val shareKey = LocalPluginSharedKey.current
    Column(modifier.width(width), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        DiemuImageCard(onClick = onClick, modifier = (if (shareKey != null) Modifier.sharedContainerSource(shareKey, DiemuMaterial.CardRadius) else Modifier).then(cardModifier),
            onLongPress = onLongPress) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                val request = rememberCrossfadeRequest(cover)
                if (request != null) AsyncImage(request, title, (if (shareKey != null) Modifier.sharedPosterSource(shareKey, 0.dp) else Modifier).then(posterModifier).fillMaxSize(), contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter)
                DiemuImageScrim()
                if (!badge.isNullOrBlank()) CinemaBadge(badge, Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 10.dp), leadingPlay = true)
                if (progress != null) LinearProgressIndicator(
                    progress = progress.coerceIn(0f, 1f),
                    height = 3.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = Color.White,
                        backgroundColor = Color.White.copy(alpha = 0.28f)),
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                )
            }
        }
        Column(Modifier.padding(horizontal = 2.dp)) {
            Text(title, color = HomeInk.primary(), style = DiemuMaterial.CardTitle,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) Text(subtitle, color = HomeInk.secondary(), style = DiemuMaterial.CardSub,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 横向海报行的统一外框（左右 16dp、卡间 12dp，COUI 列表惯性）。 */
@Composable
internal fun <T> CinemaRow(
    items: List<T>,
    key: (T) -> Any,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    itemContent: @Composable (Int, T) -> Unit,
) {
    // d12（录屏 7e883a 00:21–00:24「继续观看」第一张卡片名被左边裁掉）：LazyRow 按 key 保持位置，新看的一部插到最前面时
    // 行停在原来那张上，新卡只露出右半截。首项变了就回到行首。
    val firstKey = items.firstOrNull()?.let(key)
    androidx.compose.runtime.LaunchedEffect(firstKey) { if (state.firstVisibleItemIndex <= 1) state.scrollToItem(0) }
    LazyRow(flingBehavior = rememberCOUIFlingBehavior(),
        modifier = modifier.fillMaxWidth(),
        state = state,
        contentPadding = PaddingValues(horizontal = DiemuMaterial.PageMargin),
        horizontalArrangement = Arrangement.spacedBy(DiemuMaterial.ItemGap),
    ) {
        itemsIndexed(items, key = { _, item -> key(item) }) { index, item -> itemContent(index, item) }
    }
}

/**
 * 横向选集（录屏 0:44：「第 1 季 ▾ … 查看全部」下面横滑的剧集块）。短剧与插件源都没有剧集缩略图，
 * 块用 COUI 卡片底色 + 大号集号（参考 CovePlayer 无图时的写法）；当前集用主色描边与主色字。
 * 打开时自动滚到当前集附近（不动画，首帧就在位）。
 */
@Composable
internal fun CinemaEpisodeStrip(
    labels: List<String>,
    titles: List<String?>,
    current: Int?,
    onClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    tagPrefix: String = "cinema_episode",
    downloaded: (Int) -> Boolean = { false },
    /** 集卡已看态（当前集以外）。 */
    watched: (Int) -> Boolean = { false },
    /** 当前集的播放进度（0..1），画底部细进度条。 */
    progress: (Int) -> Float? = { null },
    /** 仅使用对应集的剧照；整组无图时显示文字卡，单集缺图时保留占位。 */
    image: (Int) -> String? = { null },
) {
    val colors = COUITheme.colorScheme
    if (labels.indices.any { !image(it).isNullOrBlank() }) {
        CinemaEpisodeImageStrip(labels, titles, current, onClick, modifier, tagPrefix, downloaded, image, watched, progress)
        return
    }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = ((current ?: 0) - 1).coerceAtLeast(0))
    LaunchedEffect(labels.size) {
        if (current != null && current in labels.indices) state.scrollToItem((current - 1).coerceAtLeast(0))
    }
    LazyRow(flingBehavior = rememberCOUIFlingBehavior(),
        modifier = modifier.fillMaxWidth().testTag("${tagPrefix}_strip"),
        state = state,
        contentPadding = PaddingValues(horizontal = DiemuMaterial.PageMargin),
        horizontalArrangement = Arrangement.spacedBy(DiemuMaterial.ItemGap),
    ) {
        itemsIndexed(labels, key = { index, _ -> index }) { index, label ->
            val selected = index == current
            DiemuCard(
                onClick = { onClick(index) },
                selected = selected,
                padding = PaddingValues(0.dp),
                modifier = Modifier
                    .width(136.dp)
                    .testTag("${tagPrefix}_$index"),
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).padding(12.dp)) {
                    Text(label, color = if (selected) colors.primaryText else HomeInk.primary(),
                        style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold),
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.TopStart))
                    val sub = titles.getOrNull(index)
                    Row(Modifier.align(Alignment.BottomStart), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (selected) Icon(COUIIcons.Play, null, tint = colors.primaryText, modifier = Modifier.size(12.dp))
                        Text(
                            when {
                                selected -> "正在看"
                                watched(index) -> "已看"
                                downloaded(index) -> "已下载"
                                else -> sub.orEmpty()
                            },
                            color = if (selected) colors.primaryText else HomeInk.secondary(),
                            style = COUITheme.textStyles.bodyXS, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                val p = progress(index)
                if (p != null && p > 0f) LinearProgressIndicator(
                    progress = p.coerceIn(0f, 1f),
                    height = 3.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = colors.primary,
                        backgroundColor = colors.container4),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** d13：图片选集卡（16:9 图 + 集名，正在看 = 图上「▶ 正在看」角标 + 选中描边；同继续观看卡材质）。 */
@Composable
private fun CinemaEpisodeImageStrip(
    labels: List<String>,
    titles: List<String?>,
    current: Int?,
    onClick: (Int) -> Unit,
    modifier: Modifier,
    tagPrefix: String,
    downloaded: (Int) -> Boolean,
    image: (Int) -> String?,
    watched: (Int) -> Boolean = { false },
    progress: (Int) -> Float? = { null },
) {
    val colors = COUITheme.colorScheme
    val state = rememberLazyListState(initialFirstVisibleItemIndex = ((current ?: 0) - 1).coerceAtLeast(0))
    LaunchedEffect(labels.size) {
        if (current != null && current in labels.indices) state.scrollToItem((current - 1).coerceAtLeast(0))
    }
    LazyRow(flingBehavior = rememberCOUIFlingBehavior(),
        modifier = modifier.fillMaxWidth().testTag("${tagPrefix}_strip"),
        state = state,
        contentPadding = PaddingValues(horizontal = DiemuMaterial.PageMargin),
        horizontalArrangement = Arrangement.spacedBy(DiemuMaterial.ItemGap),
    ) {
        itemsIndexed(labels, key = { index, _ -> index }) { index, label ->
            val selected = index == current
            Column(Modifier.width(168.dp).testTag("${tagPrefix}_$index"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DiemuImageCard(onClick = { onClick(index) }, selected = selected) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(colors.cardBackground)) {
                        val request = image(index)?.takeIf { it.isNotBlank() }?.let { rememberCrossfadeRequest(it) }
                        var failed by remember(request) { mutableStateOf(false) }
                        if (request == null || failed) {
                            Icon(COUIIcons.Image, null, Modifier.align(Alignment.Center).size(28.dp), tint = colors.labelTertiary)
                        } else {
                            AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                                onError = { failed = true })
                        }
                        DiemuImageScrim()
                        if (selected) CinemaBadge("正在看", Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 8.dp), leadingPlay = true)
                        else if (watched(index)) CinemaBadge("已看", Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 8.dp))
                        else if (downloaded(index)) CinemaBadge("已下载", Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 8.dp))
                        val p = progress(index)
                        if (p != null && p > 0f) LinearProgressIndicator(
                            progress = p.coerceIn(0f, 1f),
                            height = 3.dp,
                            colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = Color.White,
                                backgroundColor = Color.White.copy(alpha = 0.28f)),
                            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                        )
                    }
                }
                Column(Modifier.padding(horizontal = 2.dp)) {
                    Text(label, color = if (selected) colors.primaryText else HomeInk.primary(), style = DiemuMaterial.CardTitle,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = titles.getOrNull(index)
                    if (!sub.isNullOrBlank()) Text(sub, color = HomeInk.secondary(), style = DiemuMaterial.CardSub,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** 顶栏小标题的显隐：hero 槽位滚过 [thresholdPx] 后显示。纯函数，便于单测。 */
internal fun cinemaTitleVisible(firstIndex: Int, firstOffsetPx: Int, thresholdPx: Float): Boolean =
    firstIndex > 0 || firstOffsetPx > thresholdPx

/** 进度格式：剩余时长「1:41」或「12:03」。 */
internal fun cinemaClock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600; val m = total % 3600 / 60; val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
internal fun SetContainerBase(color: Color) {
    SideEffect { SharedContainerOrigin.containerBase = color }
}
