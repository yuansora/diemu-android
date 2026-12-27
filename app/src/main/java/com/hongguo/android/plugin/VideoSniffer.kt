package com.hongguo.android.plugin

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

/**
 * 剧集页视频地址嗅探，做法照 Kazumi（Predidit/Kazumi，GPL-3.0，lib/webview/video/impl/video_webview_android_impl.dart）：
 * 用一个不可见的 WebView 打开剧集页，拦截页面（含 iframe）发出的第一个媒体请求（m3u8 / mp4 / flv）；
 * 另外注入脚本，监听 XHR / fetch 返回 `#EXTM3U` 内容的地址和 <video> 的 src。旧解析器（useLegacyParser）模式下
 * 再看 iframe 地址里 `url=` 参数带的媒体地址。找到即回调一次；[timeoutMs] 内没找到回调 [onTimeout]。
 *
 * WebView 1dp、透明，挂在播放页里（不脱离窗口，避免后台节流），不显示给用户。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun VideoSourceSniffer(
    pageUrl: String,
    rule: KazumiRule,
    onFound: (String) -> Unit,
    onTimeout: () -> Unit,
    modifier: Modifier = Modifier,
    timeoutMs: Long = 30_000L,
) {
    val found by rememberUpdatedState(onFound)
    val timeout by rememberUpdatedState(onTimeout)
    LaunchedEffect(pageUrl) {
        delay(timeoutMs)
        timeout()
    }
    AndroidView(
        modifier = modifier.size(1.dp).alpha(0f),
        factory = { context ->
            val main = Handler(Looper.getMainLooper())
            var done = false
            fun report(url: String) {
                main.post {
                    if (done) return@post
                    done = true
                    found(url)
                }
            }
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                settings.userAgentString = rule.userAgent.ifBlank { KazumiRuleEngine.DEFAULT_USER_AGENT }
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                addJavascriptInterface(object {
                    @JavascriptInterface
                    fun found(url: String?) {
                        val value = url?.trim().orEmpty()
                        if (value.startsWith("http") && !isAdUrl(value)) report(value)
                    }
                }, "HarkSniffer")
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                        val url = request?.url?.toString() ?: return null
                        mediaUrlIn(url, rule.useLegacyParser)?.let(::report)
                        return null
                    }

                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val scheme = request?.url?.scheme?.lowercase()
                        return scheme != "http" && scheme != "https"
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        view?.evaluateJavascript(SniffScript, null)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        view?.evaluateJavascript(SniffScript, null)
                    }
                }
                val headers = buildMap { if (rule.referer.isNotBlank()) put("Referer", rule.referer) }
                loadUrl(pageUrl, headers)
            }
        },
        onRelease = { view ->
            view.stopLoading()
            view.loadUrl("about:blank")
            view.destroy()
        },
    )
}

private val AdHosts = listOf("googleads", "googlesyndication.com", "prestrain.html", "prestrain%2Ehtml", "adtrafficquality", "doubleclick")

internal fun isAdUrl(url: String): Boolean = AdHosts.any { url.contains(it, ignoreCase = true) }

/** 请求地址本身是媒体，或（旧解析器）其 url= 参数是媒体时，返回媒体地址。 */
internal fun mediaUrlIn(url: String, legacy: Boolean): String? {
    if (isAdUrl(url)) return null
    if (looksLikeMedia(url)) return url
    if (legacy || url.contains("url=")) {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        val embedded = runCatching { uri.getQueryParameter("url") }.getOrNull()?.trim().orEmpty()
        if (embedded.startsWith("http") && looksLikeMedia(embedded) && !isAdUrl(embedded)) return embedded
    }
    return null
}

internal fun looksLikeMedia(url: String): Boolean {
    val path = url.substringBefore('?').substringBefore('#').lowercase()
    return path.endsWith(".m3u8") || path.endsWith(".mp4") || path.endsWith(".flv") || path.contains(".m3u8/")
}

private const val SniffScript = """
(function(){
  if (window.__harkSniff) return; window.__harkSniff = true;
  function send(u){ try { if (u && String(u).indexOf('http') === 0) HarkSniffer.found(String(u)); } catch(e){} }
  try {
    var _fetch = window.fetch;
    if (_fetch) window.fetch = function(input, init){
      return _fetch.apply(window, arguments).then(function(r){
        try { r.clone().text().then(function(t){ if (t && t.trim().indexOf('#EXTM3U') === 0) send(r.url); }); } catch(e){}
        return r;
      });
    };
    var _open = XMLHttpRequest.prototype.open;
    XMLHttpRequest.prototype.open = function(m, u){
      this.addEventListener('load', function(){
        try { var c = this.responseText; if (c && c.trim().indexOf('#EXTM3U') === 0) send(this.responseURL || u); } catch(e){}
      });
      return _open.apply(this, arguments);
    };
  } catch(e){}
  function scan(){
    var vs = document.querySelectorAll('video');
    for (var i = 0; i < vs.length; i++) {
      var s = vs[i].currentSrc || vs[i].src;
      if (s && s.indexOf('blob:') !== 0) { send(s); return; }
      var ss = vs[i].getElementsByTagName('source');
      for (var j = 0; j < ss.length; j++) { if (ss[j].src && ss[j].src.indexOf('blob:') !== 0) { send(ss[j].src); return; } }
    }
  }
  try {
    new MutationObserver(scan).observe(document.documentElement, {childList:true, subtree:true, attributes:true, attributeFilter:['src']});
  } catch(e){}
  scan();
})();
"""
