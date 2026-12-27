package com.hongguo.android.plugin.spider

import android.app.Service
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.util.Log
import dalvik.system.DexClassLoader
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * d17：爬虫插件运行在这个服务所在的独立进程（:spider，manifest 里 exported=false，不另加任何权限）。
 *
 * 为什么不是 android:isolatedProcess：隔离进程没有网络权限（socket 直接被拒），而爬虫必须联网，所以退一步用
 * 独立的私有进程：插件代码只在这里加载，碰不到主进程内存里的登录态、短剧 token 和数据库连接；
 * 交给插件的 Context 是 [SandboxContext]（files / cache / SharedPreferences / 数据库都指到 spider_sandbox）。
 * 插件崩溃或卡死只会让这个进程退出 / 被主进程结束，主进程照常运行。
 *
 * 通信：Messenger + Bundle（请求 / 结果都是 JSON 文本），结果超过 [InlineLimit] 时写到 cache/spider_ipc 再交文件名，
 * 避免 Binder 事务过大。
 */
class SpiderService : Service() {

    private lateinit var engine: SpiderEngine
    /** 插件能看到的宿主类只有白名单里的几个库（见 [HostFilterClassLoader]）。 */
    private val hostLoader by lazy { HostFilterClassLoader(SpiderService::class.java.classLoader!!) }
    private lateinit var messenger: Messenger
    private var proxy: SpiderProxyServer? = null
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "spider-call").apply { isDaemon = true; contextClassLoader = hostLoader } }
    private val ipcDir by lazy { File(cacheDir, "spider_ipc").apply { mkdirs() } }

    override fun onCreate() {
        super.onCreate()
        val sandbox = SandboxContext(this, hostLoader)
        com.github.catvod.Runtime.set(sandbox)
        val jarDir = File(sandbox.cacheDir, "jar")
        val dexDir = File(sandbox.codeCacheDir, "dex").apply { mkdirs() }
        engine = SpiderEngine(
            jarDir = jarDir,
            download = ::download,
            openLoader = { file -> DexClassLoader(file.absolutePath, dexDir.absolutePath, null, hostLoader) },
            context = sandbox,
        )
        proxy = runCatching { SpiderProxyServer(engine).also { it.start(); com.github.catvod.Proxy.set(it.port) } }
            .onFailure { Log.w(TAG, "proxy start failed", it) }.getOrNull()
        val thread = HandlerThread("spider-ipc").apply { start() }
        messenger = Messenger(Handler(thread.looper) { msg -> handle(msg); true })
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        proxy?.stop()
        pool.shutdownNow()
        super.onDestroy()
    }

    private fun handle(msg: Message) {
        if (msg.what != MSG_CALL) return
        val replyTo = msg.replyTo ?: return
        val id = msg.arg1
        val request = msg.data?.getString(KEY_REQUEST).orEmpty()
        pool.execute {
            val out = Bundle()
            out.putInt(KEY_PID, Process.myPid())
            try {
                val req = JSONObject(request)
                val spec = SpiderSiteSpec.from(req.getJSONObject("site"))
                val result = engine.call(spec, req.getString("op"), req.optJSONObject("args") ?: JSONObject())
                out.putBoolean(KEY_OK, true)
                if (result.length > InlineLimit) {
                    val f = File(ipcDir, UUID.randomUUID().toString() + ".json")
                    f.writeText(result)
                    out.putString(KEY_FILE, f.absolutePath)
                } else out.putString(KEY_RESULT, result)
            } catch (e: Throwable) {
                out.putBoolean(KEY_OK, false)
                out.putString(KEY_ERROR, if (e is SpiderLoadException) e.message else SpiderEngine.describe(e))
            }
            val reply = Message.obtain(null, MSG_RESULT, id, 0).apply { data = out }
            runCatching { replyTo.send(reply) }
        }
    }

    private fun download(url: String): ByteArray {
        val client = com.github.catvod.net.OkHttp.client(TimeUnit.SECONDS.toMillis(60))
        val req = okhttp3.Request.Builder().url(url).header("User-Agent", "okhttp/4.12.0").build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw java.io.IOException("HTTP ${res.code}")
            val body = res.body ?: throw java.io.IOException("空响应")
            val len = body.contentLength()
            if (len > MaxJarBytes) throw java.io.IOException("文件过大")
            val bytes = body.bytes()
            if (bytes.size > MaxJarBytes) throw java.io.IOException("文件过大")
            return bytes
        }
    }

    companion object {
        private const val TAG = "SpiderService"
        const val MSG_CALL = 1
        const val MSG_RESULT = 2
        const val KEY_REQUEST = "req"
        const val KEY_OK = "ok"
        const val KEY_RESULT = "result"
        const val KEY_FILE = "file"
        const val KEY_ERROR = "error"
        const val KEY_PID = "pid"
        const val InlineLimit = 200_000
        const val MaxJarBytes = 40L * 1024 * 1024
        const val PROCESS_SUFFIX = ":spider"
    }
}

/**
 * 交给插件的 Context：文件、缓存、偏好、数据库都落在 files/spider_sandbox 下，不是叠幕自己的。
 * （同一 Linux 用户下这不是强隔离——绝对路径仍可读；它挡住的是插件经 Context API 碰到叠幕数据。）
 */
class SandboxContext(base: Context, private val loader: ClassLoader) : ContextWrapper(base) {
    private val root = File(base.filesDir, "spider_sandbox").apply { mkdirs() }
    private fun dir(name: String) = File(root, name).apply { mkdirs() }

    override fun getApplicationContext(): Context = this
    override fun getClassLoader(): ClassLoader = loader
    override fun getFilesDir(): File = dir("files")
    override fun getCacheDir(): File = dir("cache")
    override fun getCodeCacheDir(): File = dir("code_cache")
    override fun getNoBackupFilesDir(): File = dir("no_backup")
    override fun getDataDir(): File = root
    override fun getDir(name: String, mode: Int): File = dir("app_$name")
    override fun getDatabasePath(name: String): File = File(dir("databases"), File(name).name)
    override fun getExternalFilesDir(type: String?): File = dir("external")
    override fun getExternalCacheDir(): File = dir("external_cache")
    override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
        super.getSharedPreferences("spider_sandbox_" + (name ?: "default"), Context.MODE_PRIVATE)
    override fun deleteSharedPreferences(name: String?): Boolean = super.deleteSharedPreferences("spider_sandbox_" + (name ?: "default"))
}

/**
 * 插件 jar 的父类加载器：只放行插件约定要用的宿主库（catvod 兼容层、OkHttp / Okio、Gson、Jsoup、androidx.collection、Kotlin 标准库），
 * 叠幕自己的类（com.hongguo.*：账号、短剧接口、数据库等）一律找不到。系统类（android.* / java.* / org.json）照常可用。
 */
class HostFilterClassLoader(private val app: ClassLoader) : ClassLoader(String::class.java.classLoader) {
    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        if (allowed(name)) return app.loadClass(name)
        return super.loadClass(name, resolve)
    }

    companion object {
        val Allowed = listOf("com.github.catvod.", "okhttp3.", "okio.", "com.google.gson.", "org.jsoup.", "androidx.collection.",
            "androidx.annotation.", "kotlin.")

        fun allowed(name: String): Boolean = Allowed.any { name.startsWith(it) } && !name.startsWith("com.github.catvod.spider.")
    }
}
