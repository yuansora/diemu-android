package com.hongguo.android

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.hongguo.android.ui.coui.panelBlur
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.theme.COUITheme

/** 叠幕：从旧红果导入记录后提示一次（和 AccountDialogs 同一套 COUI OverlayDialog 写法），可直接去卸载红果。 */
@Composable
internal fun LegacyImportNotice() {
    val notice by LegacyLibraryImport.notice
    val current = notice ?: return
    val context = LocalContext.current
    val dismiss = { LegacyLibraryImport.consumeNotice(context) }
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    OverlayDialog(
        show = true,
        title = "已从红果导入记录",
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        onDismissRequest = dismiss,
        customContent = {
            Text(
                if (current.keys > 0) "观看记录、追剧进度、收藏 / 历史和设置已搬到${BuildConfig.APP_DISPLAY_NAME}。登录状态不会迁移，需要时请重新登录。确认记录都在后，可以卸载红果。"
                else "红果里没有需要搬过来的记录。可以卸载红果了。",
                modifier = Modifier.padding(horizontal = 24.dp).testTag("legacy_import_notice"),
                style = COUITheme.textStyles.bodyM,
            )
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(text = "以后再说", onClick = dismiss),
            positive = DialogButtonBarAction(text = "卸载红果", onClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${current.sourcePackage}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                dismiss()
            }),
            neutral = null,
        )
    }
}
