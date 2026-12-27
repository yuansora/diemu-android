package com.hongguo.android.plugin.spider

import android.util.Log
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors

/**
 * d17：插件的本地代理（社区约定 `http://127.0.0.1:端口/proxy?do=…`）。只监听 127.0.0.1，只处理 GET/HEAD `/proxy`，
 * 把查询参数交给插件的 proxy 方法，插件返回 `[状态码, MIME, InputStream(或 String/byte[]), (可选) Map<String,String> 头]`。
 * 播放器（主进程）从这里拉插件改写过的 m3u8 / 视频流。
 */
class SpiderProxyServer(private val engine: SpiderEngine) {
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "spider-proxy").apply { isDaemon = true } }
    @Volatile private var running = false
    val port: Int get() = server.localPort

    fun start() {
        running = true
        Thread({
            while (running) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                pool.execute { runCatching { serve(socket) }.onFailure { Log.d("SpiderProxy", "serve failed", it) }; runCatching { socket.close() } }
            }
        }, "spider-proxy-accept").apply { isDaemon = true }.start()
    }

    fun stop() {
        running = false
        runCatching { server.close() }
        pool.shutdownNow()
    }

    private fun serve(socket: Socket) {
        socket.soTimeout = 30_000
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1))
        val line = reader.readLine() ?: return
        while (true) { val h = reader.readLine() ?: break; if (h.isEmpty()) break }
        val parts = line.split(' ')
        val out = socket.getOutputStream()
        if (parts.size < 2 || (parts[0] != "GET" && parts[0] != "HEAD")) return respond(out, 405, "text/plain", "method not allowed".byteInputStream(), emptyMap(), false)
        val target = parts[1]
        val path = target.substringBefore('?')
        if (path != "/proxy") return respond(out, 404, "text/plain", "not found".byteInputStream(), emptyMap(), false)
        val params = LinkedHashMap<String, String>()
        target.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.forEach { kv ->
            val k = URLDecoder.decode(kv.substringBefore('='), "UTF-8")
            val v = URLDecoder.decode(kv.substringAfter('=', ""), "UTF-8")
            params[k] = v
        }
        val result = runCatching { engine.proxy(params) }.getOrNull()
        if (result == null || result.size < 3) return respond(out, 404, "text/plain", "no proxy".byteInputStream(), emptyMap(), false)
        val code = (result[0] as? Number)?.toInt() ?: 200
        val mime = result[1]?.toString() ?: "application/octet-stream"
        val body: InputStream = when (val b = result[2]) {
            is InputStream -> b
            is ByteArray -> b.inputStream()
            is String -> b.byteInputStream()
            null -> ByteArray(0).inputStream()
            else -> b.toString().byteInputStream()
        }
        @Suppress("UNCHECKED_CAST")
        val headers = (result.getOrNull(3) as? Map<String, Any?>)?.mapValues { it.value?.toString().orEmpty() }.orEmpty()
        respond(out, code, mime, body, headers, parts[0] == "HEAD")
    }

    private fun respond(out: OutputStream, code: Int, mime: String, body: InputStream, headers: Map<String, String>, headOnly: Boolean) {
        body.use { input ->
            val sb = StringBuilder("HTTP/1.1 $code ${if (code in 200..399) "OK" else "Error"}\r\n")
            sb.append("Content-Type: $mime\r\n")
            headers.forEach { (k, v) -> if (!k.equals("Content-Type", true) && !k.equals("Connection", true) && !k.equals("Transfer-Encoding", true)) sb.append("$k: $v\r\n") }
            sb.append("Connection: close\r\n\r\n")
            out.write(sb.toString().toByteArray(Charsets.UTF_8))
            if (!headOnly) input.copyTo(out)
            out.flush()
        }
    }
}
