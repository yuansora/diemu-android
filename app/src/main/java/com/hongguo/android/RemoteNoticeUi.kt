package com.hongguo.android

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.android.ui.coui.panelBlur
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.theme.COUITheme

@Composable
internal fun RemoteNoticeHost() {
    val context = LocalContext.current
    val state by RemoteAdminRuntime.state.collectAsStateWithLifecycle()
    var dismissed by remember(context) { mutableStateOf(RemoteAdminRuntime.dismissedNoticeId(context)) }
    val card = RemoteAdminCodec.visibleNotice(state.config, dismissed) ?: return
    val dismiss: () -> Unit = {
        if (card.dismissible) {
            RemoteAdminRuntime.dismissNotice(context, card.id)
            dismissed = card.id
        }
    }
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    OverlayDialog(
        show = true,
        modifier = Modifier.testTag("remote_notice_dialog"),
        title = card.title,
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        onDismissRequest = dismiss,
        customContent = {
            Text(
                card.message,
                modifier = Modifier.padding(horizontal = 24.dp).testTag("remote_notice_message"),
                style = COUITheme.textStyles.bodyM,
            )
        },
    ) {
        val hasLink = card.ctaUrl.isNotEmpty()
        DialogButtonBar(
            negative = if (hasLink && card.dismissible) {
                DialogButtonBarAction(text = "知道了", onClick = dismiss)
            } else null,
            positive = when {
                hasLink -> DialogButtonBarAction(
                    text = card.ctaLabel.ifBlank { "查看详情" },
                    recommended = true,
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(card.ctaUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                        dismiss()
                    },
                )
                card.dismissible -> DialogButtonBarAction(text = "知道了", recommended = true, onClick = dismiss)
                else -> null
            },
            neutral = null,
        )
    }
}
