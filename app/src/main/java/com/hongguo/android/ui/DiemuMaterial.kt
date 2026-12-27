package com.hongguo.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.theme.COUITheme

/*
 * d10「材质表」——叠幕所有页面、卡片、按钮、胶囊、面板只能从这里取表面。
 *
 * 用户 2026-12-27 11:37：「材质不统一 不只是颜色」。d9 时同一屏有七八种表面：玻璃胶囊底栏、糊成一团的顶栏、
 * 白色实底带阴影的入口卡、半透明浅蓝频道卡、海报 + 黑遮罩的选中频道卡、带描边的热度小卡、粉色实底剧评条、
 * 灰色实底小圆角播放源卡、描边选集卡、线路小胶囊、浅色实底压在黑画面上的播放器面板……
 *
 * 规则（数值照 coui-src：Card 默认 cardBackground / cardPressed、PressFeedbackType.Tint、无阴影；
 * example 里内容卡一律 cornerRadius = 16.dp；分区标题 headlineXS Bold；列表左右 16dp）：
 *
 *  1. 页面底（Page）      ：整页取色底 tone（关取色时 COUI backgroundWithCard）。只此一种页面底。
 *  2. 浮层（Floating）    ：COUI 玻璃 / 模糊材质（TopAppBarGlow、FloatingAccessoryNavigationBar、couiMaterialBlur）。
 *                           只用于底栏、顶栏、播放器面板这类悬浮层；内容卡不准用模糊或半透明。
 *  3. 内容卡（Content）   ：COUI Card 实底 cardBackground，圆角 [CardRadius]，无阴影、无描边，按压 = COUI Tint。
 *                           入口卡、频道卡（无图时）、热度/收藏、剧评条、播放源卡、选集卡、设置卡都用它。
 *  4. 图片卡（Image）     ：同一个 COUI Card，圆角 [CardRadius]，
 *                           图未到时就是内容卡实底；有文字压图时用同一条底部渐变 [ImageScrim]。海报、继续观看、有图的频道卡都用它。
 *  5. 选中态（Selected）  ：表面不变，加 [SelectedStroke] 主题色描边 + 文字改 primaryText。所有可选卡片 / 胶囊同一写法。
 *  6. 胶囊（Chip）        ：内容卡材质的胶囊形（线路、筛选、来源）；选中态同 5。
 *  7. 圆形操作（Action）  ：COUI IconButton，底 cardBackground，圆形，48dp。
 *  8. 主按钮（Primary）   ：COUI Button 胶囊（详情「播放 / 续播」）。
 *  9. 播放器面板（Player）：深色浮层，固定深色玻璃，不随应用深浅色变（压在画面上）。
 *
 * 文字层级：分区标题 [SectionTitle]、卡片标题 [CardTitle]、卡片副标 [CardSub]、元信息 [Meta]。
 * 间距：全局水平边距 [PageMargin]，横向行首尾同 [PageMargin]，卡间 [ItemGap]，分区间 [SectionGap]。
 */
internal object DiemuMaterial {
    val PageMargin: Dp = 16.dp
    val ItemGap: Dp = 12.dp
    val SectionGap: Dp = 22.dp
    val HeaderGap: Dp = 8.dp
    val CardRadius: Dp = 16.dp
    val CardPadding: Dp = 14.dp
    // d12：录屏 7e883a 00:26–00:48 播放源卡 / 选集卡描边太重——细到 1dp、主题色 60% 透明度。
    val SelectedStroke: Dp = 1.dp
    val ActionSize: Dp = 48.dp

    /** 播放器面板（深色玻璃之上的实底兜底色，SurfaceView 上无法取背景模糊）。 */
    val PlayerPanel = Color(0xE61C1C1E)
    val PlayerPanelItem = Color(0x1FFFFFFF)
    val PlayerPanelItemSelected = Color(0x33FFFFFF)

    val SectionTitle: TextStyle @Composable get() = COUITheme.textStyles.headlineXS.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold)
    val CardTitle: TextStyle @Composable get() = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.SemiBold)
    val CardSub: TextStyle @Composable get() = COUITheme.textStyles.bodyXS
    val Meta: TextStyle @Composable get() = COUITheme.textStyles.bodyS
}

/** 图片卡统一的底部压字渐变（透明 → 黑 0.5）。 */
internal val ImageScrim: Brush = Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.5f))

/** 选中描边（材质表第 5 条）。 */
@Composable
internal fun Modifier.diemuSelected(selected: Boolean, radius: Dp = DiemuMaterial.CardRadius): Modifier =
    if (selected) this.border(DiemuMaterial.SelectedStroke, COUITheme.colorScheme.primary.copy(alpha = 0.6f), SquircleShape(radius)) else this

/** 内容卡（材质表第 3 条）。 */
@Composable
internal fun DiemuCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    selected: Boolean = false,
    padding: PaddingValues = PaddingValues(DiemuMaterial.CardPadding),
    radius: Dp = DiemuMaterial.CardRadius,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        onClick = onClick,
        cornerRadius = radius,
        insideMargin = padding,
        colors = CardDefaults.defaultColors(),
        modifier = modifier.diemuSelected(selected, radius),
        content = content,
    )
}

/** 图片卡（材质表第 4 条）：图片未到时就是内容卡的实底（不再是半透明灰块），图按 COUI 淡入盖上。 */
@Composable
internal fun DiemuImageCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    selected: Boolean = false,
    /** d13：长按（继续观看删除）。COUI Card 自带的长按回调与按压反馈。 */
    onLongPress: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        onClick = onClick,
        onLongPress = onLongPress,
        cornerRadius = DiemuMaterial.CardRadius,
        insideMargin = PaddingValues(0.dp),
        colors = CardDefaults.defaultColors(),
        modifier = modifier.diemuSelected(selected),
        content = content,
    )
}

/** 胶囊（材质表第 6 条）。 */
@Composable
internal fun DiemuChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = COUITheme.colorScheme
    Card(
        onClick = onClick,
        cornerRadius = 18.dp,
        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        colors = CardDefaults.defaultColors(),
        modifier = modifier.diemuSelected(selected, 18.dp),
    ) {
        Text(text, color = if (selected) colors.primaryText else colors.labelPrimary,
            style = COUITheme.textStyles.bodyS.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 播放器面板里的胶囊（材质表第 9 条，深色固定）。 */
@Composable
internal fun DiemuPlayerChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        cornerRadius = 12.dp,
        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        colors = CardDefaults.defaultColors(
            color = if (selected) DiemuMaterial.PlayerPanelItemSelected else DiemuMaterial.PlayerPanelItem,
            contentColor = Color.White, pressedColor = DiemuMaterial.PlayerPanelItemSelected),
        modifier = modifier.then(if (selected) Modifier.border(DiemuMaterial.SelectedStroke, Color.White.copy(alpha = 0.85f), SquircleShape(12.dp)) else Modifier),
    ) {
        Text(text, color = Color.White, style = COUITheme.textStyles.bodyS.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 压在图上的底部渐变层。 */
@Composable
internal fun BoxScope.DiemuImageScrim() {
    Box(Modifier.matchParentSize().background(ImageScrim))
}
