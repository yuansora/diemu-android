package com.hongguo.android

import okhttp3.Interceptor
import okhttp3.Response

/**
 * d20（用户 beta 7 真机：推荐页豆瓣来源的海报 / 剧照全是灰块）：豆瓣图床 doubanio.com 防盗链——不带 Referer 返回 418，
 * 带 `Referer: https://movie.douban.com/` 才给图（VM 上实测：同一张图 418 → 200 image/jpeg）。
 * 给图片加载器的请求按域名补上 Referer 与普通浏览器 UA；其他域名原样不动。
 */
internal object ImageHotlink {
    private const val BrowserUa = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

    /** 某个图片域名需要补的请求头（不需要就空）。纯函数，单测见 D20ImageHotlinkTest。 */
    fun headersFor(host: String): Map<String, String> {
        val h = host.lowercase()
        return when {
            h == "doubanio.com" || h.endsWith(".doubanio.com") -> mapOf("Referer" to "https://movie.douban.com/", "User-Agent" to BrowserUa)
            h == "hdslb.com" || h.endsWith(".hdslb.com") -> mapOf("Referer" to "https://www.bilibili.com/", "User-Agent" to BrowserUa)
            else -> emptyMap()
        }
    }

    val interceptor = Interceptor { chain ->
        val request = chain.request()
        val extra = headersFor(request.url.host)
        if (extra.isEmpty()) return@Interceptor chain.proceed(request)
        val b = request.newBuilder()
        extra.forEach { (k, v) -> if (k != "User-Agent" || request.header("User-Agent").isNullOrBlank() || request.header("User-Agent")!!.startsWith("okhttp")) b.header(k, v) }
        val resp: Response = chain.proceed(b.build())
        resp
    }
}
