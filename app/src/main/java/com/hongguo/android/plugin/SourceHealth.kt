// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import android.content.Context
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/*
 * d19（用户 17:11「还有一些本来就播放不了的源在添加的时候自动删除」「并告知」）：添加 / 导入源后的后台体检。
 * 只看这次新加的源，不动已添加的。判定：
 *  - 确定不能用（移除）：不支持的类型（Python / JS 爬虫等）；jar 下载失败、md5 不符、类加载 / 初始化失败；
 *    域名解析失败、HTTP 404 / 410、返回的既不是列表也不是分类；Kazumi 规则页面可达但两次测试搜索 XPath 完全无结果。
 *  - 暂时连不上（保留并提示）：超时、5xx、连接被拒等，先重试一次仍失败。
 *  - 其余（403、验证页、体检超出整体时限、说不准的）一律保留，不提。
 */
sealed class Health {
    data object Ok : Health()
    data class Dead(val reason: String) : Health()
    data class Flaky(val reason: String) : Health()
}

data class HealthLine(val name: String, val reason: String)

/** 一次添加的体检结果。[imported] = 最终留下的个数。 */
data class HealthReport(val imported: Int, val removed: List<HealthLine>, val flaky: List<HealthLine>) {
    val title: String get() = "已导入 $imported 个，自动移除 ${removed.size} 个"
}

data class HealthProgress(val done: Int, val total: Int)

object SourceHealth {
    const val OverallMs = 15_000L
    /** 测试搜索用的通用片名（只用来判断规则的 XPath 是否还能匹配，不保存任何结果）。 */
    private val ProbeKeywords = listOf("海贼王", "进击的巨人")

    private val _progress = MutableStateFlow<HealthProgress?>(null)
    val progress: StateFlow<HealthProgress?> = _progress.asStateFlow()
    private val _report = MutableStateFlow<HealthReport?>(null)
    val report: StateFlow<HealthReport?> = _report.asStateFlow()

    fun dismissReport() { _report.value = null }

    internal fun publish(report: HealthReport) {
        if (report.removed.isEmpty() && report.flaky.isEmpty()) return
        _report.value = report
    }

    private fun client(base: OkHttpClient) = base.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).callTimeout(7, TimeUnit.SECONDS).build()

    /** 一次 HTTP：返回 (状态码, 正文)；网络层失败抛出原异常。 */
    private fun fetch(http: OkHttpClient, url: String, headers: Map<String, String> = emptyMap(), form: FormBody? = null, jsonBody: String? = null): Pair<Int, String> {
        val b = Request.Builder().url(url)
        if (headers.keys.none { it.equals("User-Agent", true) }) b.header("User-Agent", KazumiRuleEngine.DEFAULT_USER_AGENT)
        headers.forEach { (k, v) -> b.header(k, v) }
        if (jsonBody != null) b.post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
        else if (form != null) b.post(form)
        val request = b.build()
        // 系统代理下连接失败时自动回退 Proxy.NO_PROXY 直连重试一次。
        return DirectFallback.execute(client(http), request) { r -> r.code to (r.body?.string().orEmpty()) }
    }

    /** 网络层失败的归类（纯函数，单测覆盖）：域名解析失败 = 失效；其余 = 暂时连不上。 */
    fun classifyNetwork(e: Throwable): Health = when {
        e is UnknownHostException -> Health.Dead("地址已失效（域名解析失败）")
        e is SocketTimeoutException || e.message.orEmpty().contains("timeout", true) -> Health.Flaky("连接超时")
        else -> Health.Flaky("网络错误")
    }

    /** HTTP 状态码归类（纯函数）：404 / 410 失效；5xx 暂时连不上；其余（含 403）说不准，保留。 */
    fun classifyStatus(code: Int): Health? = when {
        code == 404 || code == 410 -> Health.Dead("地址已失效（HTTP $code）")
        code >= 500 -> Health.Flaky("服务器错误（HTTP $code）")
        code !in 200..299 -> Health.Ok
        else -> null
    }

    /** 页面像验证 / 防护页（Cloudflare 等）：说不准，保留。纯函数。 */
    fun looksChallenge(body: String): Boolean {
        val head = body.take(4000).lowercase()
        return listOf("cloudflare", "cf-chl", "challenge", "captcha", "验证", "安全检查", "just a moment").any { it in head }
    }

    /** 带一次重试：网络 / 5xx 失败重试一次，仍失败返回 Flaky。 */
    private suspend fun withRetry(block: suspend () -> Health): Health {
        val first = runCatching { block() }.getOrElse { classifyNetwork(it) }
        if (first !is Health.Flaky) return first
        delay(400)
        return runCatching { block() }.getOrElse { classifyNetwork(it) }
    }

    /** 苹果CMS 接口（JSON / XML）。 */
    suspend fun checkVod(http: OkHttpClient, site: VodSite): Health = withRetry {
        val (code, body) = runInterruptible(Dispatchers.IO) { fetch(http, VodParser.listUrl(site.api)) }
        classifyStatus(code)?.let { return@withRetry it }
        val text = body.trim().removePrefix("\uFEFF")
        val ok = runCatching { if (SourceImport.isXml(text)) VodXmlParser.parseClasses(text) else VodParser.parseClasses(text) }.getOrNull() != null ||
            runCatching { val p = if (SourceImport.isXml(text)) VodXmlParser.parsePage(text, "") else VodParser.parsePage(text, ""); p.items.isNotEmpty() }.getOrDefault(false)
        when {
            ok -> Health.Ok
            looksChallenge(text) -> Health.Ok
            text.isEmpty() -> Health.Dead("接口返回空内容")
            else -> Health.Dead("返回的不是苹果CMS 数据")
        }
    }

    /** jar 爬虫：拉起插件进程初始化一次；初始化即失败的按原因移除，超时算暂时连不上。 */
    suspend fun checkSpider(context: Context, site: VodSite): Health = try {
        com.hongguo.android.plugin.spider.SpiderClient.prepare(context, site.spiderSpec)
        Health.Ok
    } catch (e: com.hongguo.android.plugin.spider.SpiderLoadException) {
        spiderVerdict(e.message.orEmpty())
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Health.Ok }

    /** 爬虫初始化失败原因归类（纯函数）。 */
    fun spiderVerdict(message: String): Health = when {
        message.contains("超时") || message.contains("无响应") || message.contains("无法启动") -> Health.Flaky("插件加载超时")
        message.contains("下载失败") -> if (message.contains("timeout", true) || message.contains("超时")) Health.Flaky("jar 下载超时")
            else Health.Dead("jar 下载失败")
        message.contains("校验") || message.contains("md5", true) -> Health.Dead("jar 校验失败")
        message.contains("不是 jar 爬虫") -> Health.Dead("非 jar 爬虫，暂不支持")
        message.contains("没有") && message.contains("爬虫") -> Health.Dead("jar 里没有这个爬虫")
        else -> Health.Dead("爬虫初始化失败" + message.substringAfter("：", "").take(40).let { if (it.isBlank()) "" else "（$it）" })
    }

    /** Kazumi 规则：搜索页可达且不是验证页时，两次测试搜索列表 XPath 都无结果 = 失效。 */
    suspend fun checkRule(http: OkHttpClient, rule: KazumiRule): Health {
        if (!rule.supported) return Health.Dead("此规则类型暂不支持")
        if (rule.searchMode.ifBlank { "xpath" } == "api") {
            val cfg = rule.searchApi
            if (cfg == null || cfg.request.url.isBlank() || cfg.listPath.isBlank() || cfg.namePath.isBlank() || cfg.sourcePath.isBlank())
                return Health.Dead("规则字段不全")
        } else if (rule.searchUrl.isBlank() || rule.searchList.isBlank() || rule.searchName.isBlank() || rule.searchResult.isBlank()) {
            return Health.Dead("规则字段不全")
        }
        val ruleHttp = if (rule.directConnection) http.newBuilder().proxy(java.net.Proxy.NO_PROXY).build() else http
        var reachable = 0
        for (keyword in ProbeKeywords) {
            val h = withRetry {
                val req = KazumiRuleEngine.searchRequest(rule, keyword)
                val form = if (req.method == "POST" && req.jsonBody == null) FormBody.Builder().apply { req.form.forEach { (k, v) -> add(k, v) } }.build() else null
                val (code, body) = runInterruptible(Dispatchers.IO) { fetch(ruleHttp, req.url, KazumiRuleEngine.headers(rule), form, req.jsonBody) }
                classifyStatus(code)?.let { return@withRetry it }
                if (looksChallenge(body)) return@withRetry Health.Ok
                // 接口模式返回非 JSON（或 HTML 拦截页）时算「说不准」保留，不能误删。
                val parse = runCatching { KazumiRuleEngine.parseSearch(body, rule) }.getOrNull() ?: return@withRetry Health.Ok
                if (parse.captcha || parse.items.isNotEmpty()) Health.Ok else Health.Dead("测试搜索无结果，规则已失效")
            }
            when (h) {
                Health.Ok -> return Health.Ok
                is Health.Flaky -> return h
                is Health.Dead -> if (h.reason.startsWith("地址")) return h else reachable++
            }
        }
        return if (reachable == ProbeKeywords.size) Health.Dead("测试搜索无结果，规则已失效") else Health.Ok
    }

    /**
     * 并发体检（最多 4 个同时），整体 [OverallMs] 内没出结论的当作「说不准」保留。
     * 返回每项的结论（顺序同 [items]）。
     */
    suspend fun <T> run(items: List<T>, check: suspend (T) -> Health): List<Health> {
        if (items.isEmpty()) return emptyList()
        _progress.value = HealthProgress(0, items.size)
        val gate = Semaphore(4)
        val results = coroutineScope {
            items.map { item ->
                async {
                    val h = withTimeoutOrNull(OverallMs) { gate.withPermit { check(item) } } ?: Health.Ok
                    _progress.update { p -> p?.copy(done = p.done + 1) }
                    h
                }
            }.awaitAll()
        }
        _progress.value = null
        return results
    }
}
