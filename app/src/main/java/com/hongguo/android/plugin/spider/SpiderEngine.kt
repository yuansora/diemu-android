package com.hongguo.android.plugin.spider

import com.github.catvod.crawler.Spider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.ConcurrentHashMap

/** 一个爬虫站点（配置里 type 3 的一项）在插件进程里需要的全部信息。 */
data class SpiderSiteSpec(val key: String, val api: String, val ext: String, val jar: String) {
    /** 同一个 jar + 同一个站点 key = 同一个爬虫实例。 */
    val uid: String get() = SpiderJar.md5Hex(jar) + ":" + key

    fun toJson(): JSONObject = JSONObject().put("key", key).put("api", api).put("ext", ext).put("jar", jar)

    companion object {
        fun from(o: JSONObject) = SpiderSiteSpec(o.optString("key"), o.optString("api"), o.optString("ext"), o.optString("jar"))
    }
}

/**
 * d17：插件进程里真正加载、运行爬虫的部分（不含 Android Service / Binder，便于在 JVM 单测里用假爬虫验证）。
 *
 * - [download]：下载插件文件（插件进程自己的网络客户端，不带叠幕的 Cookie / 登录态）；
 * - [openLoader]：把校验过、设为只读的 jar 变成 ClassLoader（真机为 DexClassLoader，单测里换成当前类加载器）；
 * - [context]：交给插件 init 的沙箱 Context（Android 上为 SandboxContext；单测为 null）。
 *
 * 加载顺序（社区约定）：jar 里有 `com.github.catvod.spider.Init` 就先调 `Init.init(Context)`；
 * 再按站点 api（`csp_Xxx`）实例化 `com.github.catvod.spider.Xxx`，设 siteKey，调 `init(Context, ext)`。
 */
class SpiderEngine(
    private val jarDir: File,
    private val download: (String) -> ByteArray,
    private val openLoader: (File) -> ClassLoader,
    private val context: android.content.Context?,
) {
    private val loaders = ConcurrentHashMap<String, ClassLoader>()
    private val spiders = ConcurrentHashMap<String, Spider>()
    private val siteKeys = ConcurrentHashMap<String, String>()
    private val locks = ConcurrentHashMap<String, Any>()

    init { jarDir.mkdirs() }

    fun isPrepared(spec: SpiderSiteSpec) = spiders.containsKey(spec.uid)

    /** 下载（或用缓存）、校验、加载 jar 并初始化这个站点的爬虫；已准备好时直接返回。 */
    fun prepare(spec: SpiderSiteSpec): Spider {
        spiders[spec.uid]?.let { return it }
        val lock = locks.computeIfAbsent(spec.uid) { Any() }
        synchronized(lock) {
            spiders[spec.uid]?.let { return it }
            if (!spec.api.startsWith("csp_")) throw SpiderLoadException("不是 jar 爬虫（${spec.api.take(40)}），暂不支持")
            val loader = loaderFor(spec.jar)
            val className = "com.github.catvod.spider." + spec.api.removePrefix("csp_")
            val spider = try {
                val clz = loader.loadClass(className)
                if (!Spider::class.java.isAssignableFrom(clz)) throw SpiderLoadException("插件里的 ${spec.api} 不是爬虫类")
                clz.getDeclaredConstructor().newInstance() as Spider
            } catch (e: ClassNotFoundException) {
                throw SpiderLoadException("插件里没有 ${spec.api} 这个爬虫", e)
            } catch (e: InvocationTargetException) {
                throw SpiderLoadException(describe(e.cause ?: e), e)
            } catch (e: LinkageError) {
                throw SpiderLoadException(describe(e), e)
            }
            spider.siteKey = spec.key
            try {
                spider.init(context, spec.ext)
            } catch (e: Throwable) {
                throw SpiderLoadException("爬虫初始化失败：" + describe(e), e)
            }
            spiders[spec.uid] = spider
            siteKeys[spec.key] = spec.uid
            return spider
        }
    }

    private fun loaderFor(jarSpec: String): ClassLoader {
        val spec = SpiderJar.parse(jarSpec) ?: throw SpiderLoadException("配置里没有爬虫插件（spider）地址")
        SpiderJar.unreadableReason(spec)?.let { throw SpiderLoadException(it) }
        loaders[spec.cacheName]?.let { return it }
        val lock = locks.computeIfAbsent("jar:" + spec.cacheName) { Any() }
        synchronized(lock) {
            loaders[spec.cacheName]?.let { return it }
            val md5 = if (spec.md5.startsWith("http")) runCatching { String(download(spec.md5)).trim() }.getOrDefault("") else spec.md5
            val effective = spec.copy(md5 = md5)
            val file = File(jarDir, spec.cacheName)
            val cachedOk = file.exists() && file.length() > 0 && md5.isNotEmpty() && SpiderJar.md5Hex(file.readBytes()) == md5.lowercase()
            if (!cachedOk) {
                val raw = try { download(spec.url) } catch (e: Exception) {
                    throw SpiderLoadException("爬虫插件下载失败（${e.message ?: "网络错误"}）", e)
                }
                val payload = SpiderJar.payload(raw, spec.imageWrapped)
                if (!SpiderJar.verify(effective, raw, payload)) {
                    throw SpiderLoadException("爬虫插件校验不符（md5 与配置里写的不一致），已拒绝加载")
                }
                if (file.exists()) { file.setWritable(true); file.delete() }
                file.writeBytes(payload)
            }
            // Android 14 起动态加载的 dex 必须是只读文件。
            file.setReadOnly()
            val loader = try { openLoader(file) } catch (e: Throwable) {
                throw SpiderLoadException("爬虫插件无法加载：" + describe(e), e)
            }
            try {
                val init = loader.loadClass("com.github.catvod.spider.Init")
                init.getMethod("init", android.content.Context::class.java).invoke(null, context)
            } catch (_: ClassNotFoundException) {
            } catch (_: NoSuchMethodException) {
            } catch (e: InvocationTargetException) {
                throw SpiderLoadException("爬虫插件初始化失败：" + describe(e.cause ?: e), e)
            } catch (e: LinkageError) {
                throw SpiderLoadException(describe(e), e)
            }
            loaders[spec.cacheName] = loader
            return loader
        }
    }

    /** 执行一次调用，返回插件给的 JSON 文本。 */
    fun call(spec: SpiderSiteSpec, op: String, args: JSONObject): String {
        val spider = prepare(spec)
        return try {
            when (op) {
                OP_PREPARE -> "{}"
                OP_HOME -> {
                    val home = spider.homeContent(true).orEmpty()
                    val obj = runCatching { JSONObject(home) }.getOrElse { JSONObject() }
                    if ((obj.optJSONArray("list")?.length() ?: 0) == 0) {
                        val list = runCatching { JSONObject(spider.homeVideoContent().orEmpty()).optJSONArray("list") }.getOrNull()
                        if (list != null) obj.put("list", list)
                    }
                    obj.toString()
                }
                OP_CATEGORY -> spider.categoryContent(args.optString("tid"), args.optString("pg", "1"), false, HashMap())
                OP_DETAIL -> spider.detailContent(listOf(args.optString("id")))
                OP_SEARCH -> spider.searchContent(args.optString("wd"), false, args.optString("pg", "1"))
                OP_PLAYER -> spider.playerContent(args.optString("flag"), args.optString("id"), ArrayList<String>())
                else -> throw SpiderLoadException("未知调用 $op")
            }.orEmpty()
        } catch (e: SpiderLoadException) {
            throw e
        } catch (e: Throwable) {
            throw SpiderLoadException(describe(e), e)
        }
    }

    /** 本地代理：`do=jar&siteKey=…` 交给对应站点的 proxy；否则交给已加载 jar 里的 `com.github.catvod.spider.Proxy.proxy(Map)`。 */
    fun proxy(params: Map<String, String>): Array<Any?>? {
        val key = params["siteKey"]
        if (key != null) {
            val spider = siteKeys[key]?.let { spiders[it] } ?: return null
            @Suppress("UNCHECKED_CAST")
            return spider.proxy(params) as Array<Any?>?
        }
        for (loader in loaders.values) {
            val method = runCatching { loader.loadClass("com.github.catvod.spider.Proxy").getMethod("proxy", Map::class.java) }.getOrNull() ?: continue
            @Suppress("UNCHECKED_CAST")
            val out = runCatching { method.invoke(null, params) as Array<Any?>? }.getOrNull()
            if (out != null) return out
        }
        return null
    }

    fun loadedSites(): Int = spiders.size

    companion object {
        const val OP_PREPARE = "prepare"
        const val OP_HOME = "home"
        const val OP_CATEGORY = "category"
        const val OP_DETAIL = "detail"
        const val OP_SEARCH = "search"
        const val OP_PLAYER = "player"

        /** 把插件抛出的错误翻成用户看得懂的一句话（缺宿主功能的单独说明）。 */
        fun describe(e: Throwable): String {
            val root = generateSequence(e) { it.cause?.takeIf { c -> c !== it } }.last()
            fun shortName(text: String?) = text.orEmpty().substringAfterLast('.').substringAfterLast('/').take(60)
            return when (root) {
                is SpiderLoadException -> root.message.orEmpty()
                is NoClassDefFoundError, is ClassNotFoundException ->
                    "插件用到了叠幕没有提供的功能（缺少 ${shortName(root.message?.replace('/', '.'))}）"
                is NoSuchMethodError -> "插件用到了叠幕没有提供的功能（方法 ${root.message.orEmpty().take(80)}）"
                is NoSuchFieldError -> "插件用到了叠幕没有提供的功能（字段 ${root.message.orEmpty().take(80)}）"
                is UnsatisfiedLinkError -> "插件需要原生库（.so），叠幕不支持"
                is java.net.UnknownHostException -> "网络错误：找不到服务器"
                is java.net.SocketTimeoutException -> "网络超时"
                is SecurityException -> "插件被系统拒绝：${root.message.orEmpty().take(80)}"
                else -> (root.javaClass.simpleName + (root.message?.let { "：" + it.take(100) } ?: ""))
            }
        }

        /** 插件 playerContent 的结果（社区约定字段：parse / jx / url / header / playUrl）。 */
        fun parsePlayer(text: String): SpiderPlay {
            val o = runCatching { JSONObject(text) }.getOrElse { throw SpiderLoadException("插件返回的播放信息不是 JSON") }
            var url = when (val u = o.opt("url")) {
                is JSONArray -> (1 until u.length() step 2).map { u.optString(it) }.firstOrNull { it.isNotBlank() } ?: u.optString(0)
                null -> ""
                else -> u.toString()
            }.trim()
            val prefix = o.optString("playUrl").trim()
            if (prefix.isNotEmpty() && !prefix.startsWith("json:") && !prefix.startsWith("parse:")) url = prefix + url
            val headers = LinkedHashMap<String, String>()
            when (val h = o.opt("header") ?: o.opt("headers")) {
                is JSONObject -> h.keys().forEach { k -> headers[k] = h.optString(k) }
                is String -> runCatching { JSONObject(h) }.getOrNull()?.let { j -> j.keys().forEach { k -> headers[k] = j.optString(k) } }
            }
            val parse = o.optInt("parse", 0) == 1 || o.optInt("jx", 0) == 1
            if (url.isEmpty()) throw SpiderLoadException("插件没有给出播放地址")
            return SpiderPlay(url, headers, parse)
        }
    }
}

/** [parse] = 地址是网页，需要嗅探出真实视频地址。 */
data class SpiderPlay(val url: String, val headers: Map<String, String>, val parse: Boolean)
