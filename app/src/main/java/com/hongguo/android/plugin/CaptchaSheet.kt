package com.hongguo.android.plugin

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * 规则开了 antiCrawlerConfig 且搜索页被判为验证页时：在 COUI 底部弹窗里打开一个可见的 WebView，
 * 由用户自己完成验证（App 不自动识别、不自动点击、不自动填写）。验证页的 Cookie 由 WebView 的
 * CookieManager 保存，规则请求共用它，点「完成」后重新搜索该规则。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun CaptchaSheet(ruleName: String?, keyword: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val rule = ruleName?.let(repo::ruleOf)
    val url = remember(rule, keyword) {
        rule?.let { runCatching { KazumiRuleEngine.searchRequest(it, keyword.ifBlank { "a" }).url }.getOrNull() ?: it.baseUrl }
    }
    val height = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * 0.6f).toDp() }
    OverlayBottomSheet(
        show = rule != null && url != null,
        title = "完成验证",
        onDismissRequest = onDismiss,
        draggable = false,
        enableNestedScroll = false,
    ) {
        if (rule == null || url == null) return@OverlayBottomSheet
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("「${rule.name}」要求先通过站点验证。请在下面的页面里自己完成验证，然后点「验证完成」。",
                style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString = rule.userAgent.ifBlank { KazumiRuleEngine.DEFAULT_USER_AGENT }
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val scheme = request?.url?.scheme?.lowercase()
                                return scheme != "http" && scheme != "https"
                            }
                        }
                        loadUrl(url, buildMap { if (rule.referer.isNotBlank()) put("Referer", rule.referer) })
                    }
                },
                onRelease = { it.destroy() },
                modifier = Modifier.fillMaxWidth().height(height).testTag("captcha_webview"),
            )
            Button(onClick = { CookieManager.getInstance().flush(); onDone(rule.name) },
                colors = ButtonDefaults.buttonColorsPrimary(), modifier = Modifier.fillMaxWidth().testTag("captcha_done")) {
                Text("验证完成，重新搜索", color = COUITheme.colorScheme.onPrimary, style = COUITheme.textStyles.buttonM)
            }
        }
    }
}
