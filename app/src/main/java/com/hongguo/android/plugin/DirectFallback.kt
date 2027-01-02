// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.ConcurrentHashMap

/**
 * 系统代理（VPN / 代理）下国内直连域名常常直接「连接失败」。这里提供轻量兜底：
 *  - 先用调用方给的 client（跟随系统代理）发请求；
 *  - 只有网络层抛 IOException（连接失败 / 重置 / 超时）时才用 Proxy.NO_PROXY 的同一配置 client 直连重试一次；
 *  - HTTP 状态码 / 解析错误不走重试（那是源站真的回了内容）。
 * 直连 client 按原 client 缓存复用（共享连接池与 DNS 缓存）。
 */
internal object DirectFallback {
    private val directClients = ConcurrentHashMap<OkHttpClient, OkHttpClient>()

    fun directOf(client: OkHttpClient): OkHttpClient {
        if (client.proxy == Proxy.NO_PROXY) return client
        return directClients.getOrPut(client) { client.newBuilder().proxy(Proxy.NO_PROXY).build() }
    }

    /** 直连请求是否该对这次异常重试：仅网络层异常（且当前 client 不是已直连的）。 */
    fun canRetry(client: OkHttpClient, error: Throwable): Boolean =
        client.proxy != Proxy.NO_PROXY && error is IOException && !(error.message.orEmpty().startsWith("HTTP "))

    /**
     * 执行请求：先走 [primary]，网络层 IOException 时改走 NO_PROXY 直连重试一次。
     * [block] 抛出的异常（含非 2xx 的 HTTP 错误）不会被当作网络失败重试。
     */
    fun <T> execute(primary: OkHttpClient, request: Request, block: (Response) -> T): T {
        val response = try {
            primary.newCall(request).execute()
        } catch (e: IOException) {
            if (!canRetry(primary, e)) throw e
            directOf(primary).newCall(request).execute()
        }
        return response.use(block)
    }
}
