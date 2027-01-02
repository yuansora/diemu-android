// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit

internal data class WebDavConfig(val baseUrl: String, val username: String, val password: String) {
    val valid: Boolean get() = baseUrl.trim().let { it.startsWith("http://") || it.startsWith("https://") }
}

/** WebDAV 请求构造（纯函数，绝不打印凭据；单测覆盖 URL / 方法 / Header / Body）。 */
internal object WebDavRequests {
    const val FILE_NAME = "diemu-backup.json"
    const val PROPFIND_BODY = "<?xml version=\"1.0\" encoding=\"utf-8\" ?><D:propfind xmlns:D=\"DAV:\"><D:prop><D:resourcetype/></D:prop></D:propfind>"
    private const val UA = "diemu-android/0.0.12"

    fun normalizeBase(url: String): String = url.trim().trimEnd('/')

    /** 备份文件地址：`<base>/<file>`，容忍 base 末尾带不带 `/`。 */
    fun fileUrl(baseUrl: String, fileName: String = FILE_NAME): String =
        normalizeBase(baseUrl) + "/" + fileName.trimStart('/')

    fun authHeader(username: String, password: String): String =
        "Basic " + Base64.getEncoder().encodeToString("$username:$password".toByteArray(Charsets.UTF_8))

    fun propfindRequest(config: WebDavConfig, url: String = normalizeBase(config.baseUrl)): Request =
        Request.Builder()
            .url(url)
            .method("PROPFIND", PROPFIND_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .header("Depth", "0")
            .header("Authorization", authHeader(config.username, config.password))
            .header("User-Agent", UA)
            .build()

    fun putRequest(config: WebDavConfig, json: String, url: String = fileUrl(config.baseUrl)): Request =
        Request.Builder()
            .url(url)
            .put(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Authorization", authHeader(config.username, config.password))
            .header("User-Agent", UA)
            .build()

    fun getRequest(config: WebDavConfig, url: String = fileUrl(config.baseUrl)): Request =
        Request.Builder()
            .url(url)
            .get()
            .header("Authorization", authHeader(config.username, config.password))
            .header("User-Agent", UA)
            .build()
}

internal class WebDavClient(
    private val config: WebDavConfig,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build(),
) {
    suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.valid) { "请先填写 http/https 服务器地址" }
            http.newCall(WebDavRequests.propfindRequest(config)).execute().use { r ->
                if (r.code in 200..299) "连接成功" else throw IOException("HTTP ${r.code}")
            }
        }
    }

    suspend fun upload(json: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.valid) { "请先填写 http/https 服务器地址" }
            http.newCall(WebDavRequests.putRequest(config, json)).execute().use { r ->
                if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
            }
        }
    }

    suspend fun download(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.valid) { "请先填写 http/https 服务器地址" }
            http.newCall(WebDavRequests.getRequest(config)).execute().use { r ->
                if (r.code !in 200..299) throw IOException("HTTP ${r.code}")
                r.body?.string() ?: throw IOException("服务器返回空内容")
            }
        }
    }
}

/** WebDAV 配置存私有 SharedPreferences；密码做轻量可逆混淆，绝不写入日志。 */
internal object WebDavPrefs {
    private const val FILE = "diemu_webdav"
    private const val KEY_URL = "url"
    private const val KEY_USER = "username"
    private const val KEY_PASS = "password"
    private const val MASK = "diemu-webdav-key"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun encodeSecret(plain: String): String {
        if (plain.isEmpty()) return ""
        val data = plain.toByteArray(Charsets.UTF_8)
        val key = MASK.toByteArray(Charsets.UTF_8)
        val out = ByteArray(data.size) { i -> (data[i].toInt() xor key[i % key.size].toInt()).toByte() }
        return Base64.getEncoder().encodeToString(out)
    }

    fun decodeSecret(encoded: String): String {
        if (encoded.isEmpty()) return ""
        return runCatching {
            val data = Base64.getDecoder().decode(encoded)
            val key = MASK.toByteArray(Charsets.UTF_8)
            val out = ByteArray(data.size) { i -> (data[i].toInt() xor key[i % key.size].toInt()).toByte() }
            String(out, Charsets.UTF_8)
        }.getOrDefault("")
    }

    fun load(context: Context): WebDavConfig {
        val p = prefs(context)
        return WebDavConfig(
            baseUrl = p.getString(KEY_URL, "").orEmpty(),
            username = p.getString(KEY_USER, "").orEmpty(),
            password = decodeSecret(p.getString(KEY_PASS, "").orEmpty()),
        )
    }

    fun save(context: Context, config: WebDavConfig) {
        prefs(context).edit()
            .putString(KEY_URL, config.baseUrl.trim())
            .putString(KEY_USER, config.username)
            .putString(KEY_PASS, encodeSecret(config.password))
            .apply()
    }
}
