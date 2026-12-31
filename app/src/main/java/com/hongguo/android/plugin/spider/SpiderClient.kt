package com.hongguo.android.plugin.spider

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * d17：主进程这一侧。只发 JSON 请求、收 JSON 结果，从不加载插件代码。
 *
 * - 单次调用 [CallTimeoutMs]（15 秒）超时只让这一次失败；连续超时 [KillAfterTimeouts] 次就结束插件进程（卡死的插件线程收不回来），
 *   下次调用自动重启；
 * - 插件进程崩溃：等待中的调用全部以「插件进程意外退出」失败，主进程不受影响；
 * - 首次用到某个站点先发一次 prepare（下载 + 校验 + 初始化，给 [PrepareTimeoutMs]）。
 */
object SpiderClient {
    const val CallTimeoutMs = 15_000L
    const val PrepareTimeoutMs = 90_000L
    private const val KillAfterTimeouts = 3

    private val ids = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<Bundle>>()
    private val prepared = ConcurrentHashMap.newKeySet<String>()
    /** 站点 uid → 最近一次加载失败的原因（源管理里显示）。 */
    val loadErrors = ConcurrentHashMap<String, String>()
    private val bindLock = Mutex()
    @Volatile private var remote: Messenger? = null
    @Volatile private var connected: CompletableDeferred<Messenger>? = null
    @Volatile private var bound = false
    @Volatile private var lastPid = 0
    private val timeouts = AtomicInteger(0)

    private val replies by lazy {
        val thread = HandlerThread("spider-client").apply { start() }
        Messenger(Handler(thread.looper) { msg ->
            if (msg.what == SpiderService.MSG_RESULT) {
                val data = msg.data ?: Bundle()
                data.getInt(SpiderService.KEY_PID).takeIf { it > 0 }?.let { lastPid = it }
                pending.remove(msg.arg1)?.complete(data)
            }
            true
        })
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder) {
            val m = Messenger(service)
            remote = m
            runCatching { service.linkToDeath({ onDeath() }, 0) }
            connected?.complete(m)
        }

        override fun onServiceDisconnected(name: ComponentName?) = onDeath()
    }

    private fun onDeath() {
        remote = null
        connected = null
        prepared.clear()
        val failing = pending.keys.toList()
        failing.forEach { pending.remove(it)?.completeExceptionally(SpiderLoadException("插件进程意外退出（这个站点的插件崩溃了）")) }
    }

    private suspend fun messenger(context: Context): Messenger {
        remote?.let { return it }
        val waiter = bindLock.withLock {
            remote?.let { return it }
            val d = connected ?: CompletableDeferred<Messenger>().also { connected = it }
            if (!bound) {
                bound = context.applicationContext.bindService(Intent(context.applicationContext, SpiderService::class.java), connection, Context.BIND_AUTO_CREATE)
                if (!bound) throw SpiderLoadException("插件进程无法启动")
            }
            d
        }
        return try { withTimeout(15_000) { waiter.await() } } catch (e: TimeoutCancellationException) {
            throw SpiderLoadException("插件进程启动超时")
        }
    }

    /** d19：预热——拉起插件进程并初始化这个爬虫（已初始化过就不再做）。失败静默（真正调用时会再报原因）。 */
    suspend fun warm(context: Context, site: SpiderSiteSpec) {
        runCatching { prepare(context, site) }
    }

    /** d19：初始化一个爬虫（下载 + 校验 + 加载 + init），失败抛出带原因的 [SpiderLoadException]（添加源时体检用）。 */
    suspend fun prepare(context: Context, site: SpiderSiteSpec) {
        if (site.uid in prepared) return
        send(context, site, SpiderEngine.OP_PREPARE, JSONObject(), PrepareTimeoutMs)
        prepared += site.uid
    }

    /** 调用插件；返回插件给的 JSON 文本，失败抛出带中文原因的 [SpiderLoadException]。 */
    suspend fun call(context: Context, site: SpiderSiteSpec, op: String, args: JSONObject = JSONObject()): String {
        if (op != SpiderEngine.OP_PREPARE && site.uid !in prepared) {
            send(context, site, SpiderEngine.OP_PREPARE, JSONObject(), PrepareTimeoutMs)
            prepared += site.uid
        }
        return send(context, site, op, args, CallTimeoutMs)
    }

    private suspend fun send(context: Context, site: SpiderSiteSpec, op: String, args: JSONObject, timeoutMs: Long): String {
        val target = messenger(context)
        val id = ids.getAndIncrement()
        val deferred = CompletableDeferred<Bundle>()
        pending[id] = deferred
        val req = JSONObject().put("op", op).put("site", site.toJson()).put("args", args).toString()
        val msg = Message.obtain(null, SpiderService.MSG_CALL, id, 0).apply {
            data = Bundle().apply { putString(SpiderService.KEY_REQUEST, req) }
            replyTo = replies
        }
        try {
            target.send(msg)
        } catch (e: Exception) {
            pending.remove(id)
            onDeath()
            throw SpiderLoadException("插件进程无响应")
        }
        val data = try { withTimeout(timeoutMs) { deferred.await() } } catch (e: TimeoutCancellationException) {
            pending.remove(id)
            if (timeouts.incrementAndGet() >= KillAfterTimeouts) restart()
            throw SpiderLoadException(if (op == SpiderEngine.OP_PREPARE) "爬虫插件加载超时" else "插件响应超时（${timeoutMs / 1000} 秒）")
        }
        timeouts.set(0)
        if (!data.getBoolean(SpiderService.KEY_OK)) {
            val reason = data.getString(SpiderService.KEY_ERROR).orEmpty().ifEmpty { "插件出错" }
            if (op == SpiderEngine.OP_PREPARE) loadErrors[site.uid] = reason
            throw SpiderLoadException(reason)
        }
        if (op == SpiderEngine.OP_PREPARE) loadErrors.remove(site.uid)
        data.getString(SpiderService.KEY_FILE)?.let { path ->
            val f = File(path)
            return try { f.readText() } finally { f.delete() }
        }
        return data.getString(SpiderService.KEY_RESULT).orEmpty()
    }

    /** 结束卡死的插件进程（同一应用的子进程，可以直接结束）；下次调用会自动重启。 */
    fun restart() {
        timeouts.set(0)
        val pid = lastPid
        if (pid > 0 && pid != Process.myPid()) Process.killProcess(pid)
        onDeath()
    }
}
