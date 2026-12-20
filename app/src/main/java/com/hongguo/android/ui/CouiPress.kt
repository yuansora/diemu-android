package com.hongguo.android.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.semantics.Role
import io.github.suqi8.coui.kmp.utils.COUITouchInteraction
import io.github.suqi8.coui.kmp.utils.couiTouchFeedback

/**
 * sync15：COUI 列表行 / 卡片的「按下即反馈」。
 *
 * Compose 的 `clickable` 在可滚动容器里会先等 tap timeout（约 100ms）才发出 PressInteraction，
 * 所以 App 里直接写 `.clickable` 的海报、列表行，按压遮罩要晚约 100ms 才出现，快点时甚至只在松手那一下闪。
 * COUI 自己的行和卡片不是这样：BasicComponent（coui-ui basic/Component.kt 263–279）与 Card（basic/Card.kt 152–207）
 * 都在 clickable 旁边挂 [couiTouchFeedback]（utils/COUIIndication.kt 152–186，对应 ColorOS
 * ListSelectedItemLayout.handlePressAnimationInternal 在 ACTION_DOWN 进入按压遮罩），手指一落下 COUIIndication
 * 就开始进入按压层，列表接管滚动时退出。这里把同一写法收成一个修饰符，替换 App 里的裸 `.clickable`：
 * 指示仍是主题的 COUIIndication（LocalIndication.current），颜色、弹簧、最小可见进度都不变，只是起点提前到按下那一帧。
 */
fun Modifier.couiClickable(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val indication = LocalIndication.current
    this.clickable(
        interactionSource = source,
        indication = indication,
        enabled = enabled,
        onClickLabel = onClickLabel,
        role = role,
        onClick = onClick,
    ).couiTouchFeedback(source, enabled = enabled)
}

/**
 * 与 COUI Card 的 `pressActive = isPressed || isTouched`（basic/Card.kt 152–158）同口径的按压状态：
 * clickable 的（可能被延迟的）PressInteraction 加上 [couiTouchFeedback] 报告的按下 / 抬起 / 被滚动接管。
 * 给自己读按压态画反馈的地方（holdDownState、tab 按压）用，让它们也从按下那一帧开始。
 */
@Composable
fun InteractionSource.collectCouiPressedAsState(): State<Boolean> {
    val pressed = remember { mutableStateOf(false) }
    LaunchedEffect(this) {
        val presses = mutableListOf<PressInteraction.Press>()
        val touches = mutableListOf<COUITouchInteraction.Enter>()
        interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> presses.add(interaction)
                is PressInteraction.Release -> presses.remove(interaction.press)
                is PressInteraction.Cancel -> presses.remove(interaction.press)
                is COUITouchInteraction.Enter -> touches.add(interaction)
                is COUITouchInteraction.Exit -> touches.remove(interaction.enter)
                else -> return@collect
            }
            pressed.value = presses.isNotEmpty() || touches.isNotEmpty()
        }
    }
    return pressed
}

/** 纯函数版本，便于单测：给定交互序列，返回每一步之后是否处于按压态。 */
internal fun couiPressedTimeline(events: List<Any>): List<Boolean> {
    val presses = mutableListOf<Any>()
    val touches = mutableListOf<Any>()
    return events.map { e ->
        when (e) {
            is PressInteraction.Press -> presses.add(e)
            is PressInteraction.Release -> presses.remove(e.press)
            is PressInteraction.Cancel -> presses.remove(e.press)
            is COUITouchInteraction.Enter -> touches.add(e)
            is COUITouchInteraction.Exit -> touches.remove(e.enter)
        }
        presses.isNotEmpty() || touches.isNotEmpty()
    }
}
