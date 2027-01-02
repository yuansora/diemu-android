package com.hongguo.android

import android.content.Context
import com.hongguo.android.plugin.BuiltinManifest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

data class CachedRemoteBody(val body: String, val etag: String?)
data class RemoteFetch<T>(val value: T?, val fromCache: Boolean)

interface RemoteAdminCacheStore {
    fun read(resource: RemoteAdminResource): CachedRemoteBody?
    fun write(resource: RemoteAdminResource, body: String, etag: String?)
    fun clear(resource: RemoteAdminResource)
}

/** 网络和缓存分别兜底，磁盘读写失败不影响使用本次有效响应。 */
private inline fun <T> remoteOrNull(block: () -> T): T? = try {
    block()
} catch (error: CancellationException) {
    throw error
} catch (_: Exception) {
    null
}

private const val BODY_TOO_LARGE = "REMOTE_ADMIN_BODY_TOO_LARGE"

private fun InputStream.readRemoteBody(maxBytes: Int): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        if (output.size() > maxBytes - count) throw IOException(BODY_TOO_LARGE)
        output.write(buffer, 0, count)
    }
    return output.toByteArray().decodeToString(throwOnInvalidSequence = true)
}

private fun File.cachedBody(resource: RemoteAdminResource): String? {
    val file = resolve("${resource.key}.json")
    if (!file.isFile) return null
    return file.inputStream().use { it.readRemoteBody(resource.maxBytes) }
}

class FileRemoteAdminCacheStore(private val dir: File) : RemoteAdminCacheStore {
    // 同一资源可能由不同的客户端实例读写；锁只覆盖文件操作。
    override fun read(resource: RemoteAdminResource): CachedRemoteBody? = synchronized(resource) {
        remoteOrNull {
            val body = dir.cachedBody(resource) ?: return@remoteOrNull null
            val tagFile = dir.resolve("${resource.key}.etag")
            val etag = if (tagFile.isFile) tagFile.readText().takeIf { it.isNotBlank() } else null
            CachedRemoteBody(body, etag)
        }
    }

    override fun write(resource: RemoteAdminResource, body: String, etag: String?) {
        synchronized(resource) {
            dir.mkdirs()
            val bodyFile = dir.resolve("${resource.key}.json")
            val tagFile = dir.resolve("${resource.key}.etag")
            val temp = dir.resolve("${resource.key}.tmp")
            try {
                temp.writeText(body)
                // 先移除旧 ETag。即使两次替换间进程退出，下次也只会无条件重取。
                if (tagFile.exists() && !tagFile.delete()) throw IOException("REMOTE_ADMIN_CACHE_WRITE_FAILED")
                if (!temp.renameTo(bodyFile)) throw IOException("REMOTE_ADMIN_CACHE_WRITE_FAILED")
                if (!etag.isNullOrBlank()) {
                    temp.writeText(etag)
                    if (!temp.renameTo(tagFile)) throw IOException("REMOTE_ADMIN_CACHE_WRITE_FAILED")
                }
            } finally {
                temp.delete()
            }
        }
    }

    override fun clear(resource: RemoteAdminResource) {
        synchronized(resource) {
            dir.resolve("${resource.key}.json").delete()
            dir.resolve("${resource.key}.etag").delete()
            dir.resolve("${resource.key}.tmp").delete()
        }
    }
}

data class RemoteHttpResponse(val status: Int, val body: String?, val etag: String?)

fun interface RemoteAdminTransport {
    fun get(url: String, ifNoneMatch: String?, maxBytes: Int, userAgent: String): RemoteHttpResponse
}

/** 公开接口独立请求，不接入账号客户端，也不跟随重定向。 */
class HttpUrlConnectionTransport : RemoteAdminTransport {
    override fun get(url: String, ifNoneMatch: String?, maxBytes: Int, userAgent: String): RemoteHttpResponse {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 5_000
            connection.readTimeout = 7_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setRequestProperty("Cache-Control", "no-cache")
            connection.setRequestProperty("User-Agent", userAgent)
            if (!ifNoneMatch.isNullOrBlank()) connection.setRequestProperty("If-None-Match", ifNoneMatch)
            val status = connection.responseCode
            val etag = connection.getHeaderField("ETag")
            if (status != HttpURLConnection.HTTP_OK) return RemoteHttpResponse(status, null, etag)
            if (connection.contentLengthLong > maxBytes) throw IOException(BODY_TOO_LARGE)
            val body = connection.inputStream.use { it.readRemoteBody(maxBytes) }
            return RemoteHttpResponse(status, body, etag)
        } finally {
            connection.disconnect()
        }
    }
}

class RemoteAdminClient(
    private val store: RemoteAdminCacheStore,
    private val transport: RemoteAdminTransport,
    private val userAgent: String = "diemu-android/${BuildConfig.VERSION_NAME}",
) {
    fun fetchConfig(): RemoteFetch<RemoteConfig> = fetch(RemoteAdminResource.CONFIG, RemoteAdminCodec::parseConfig)
    fun fetchUpdate(): RemoteFetch<AppUpdate> = fetch(RemoteAdminResource.UPDATE, RemoteAdminCodec::parseUpdate)
    fun fetchManifest(): RemoteFetch<BuiltinManifest> = fetch(RemoteAdminResource.MANIFEST, RemoteAdminCodec::parseManifest)

    private fun <T> fetch(resource: RemoteAdminResource, parse: (String) -> T?): RemoteFetch<T> {
        val cached = remoteOrNull { store.read(resource) }
        val cachedValue = cached?.body?.let(parse)
        val fallback = RemoteFetch(cachedValue, fromCache = cachedValue != null)
        fun request(etag: String?) = remoteOrNull {
            transport.get(resource.url, etag, resource.maxBytes, userAgent)
        }

        var response = request(cached?.etag?.takeIf { cachedValue != null }) ?: return fallback
        if (response.status == HttpURLConnection.HTTP_NOT_MODIFIED && cachedValue == null) {
            // 没有可复用的正文时只补发一次，即使服务器再次返回 304。
            response = request(null) ?: return fallback
        }
        if (response.status == HttpURLConnection.HTTP_NOT_FOUND && resource == RemoteAdminResource.UPDATE) {
            remoteOrNull { store.clear(resource) }
            return RemoteFetch(null, fromCache = false)
        }
        if (response.status != HttpURLConnection.HTTP_OK) return fallback
        val body = response.body?.takeIf { it.isNotBlank() } ?: return fallback
        val parsed = parse(body) ?: return fallback
        remoteOrNull { store.write(resource, body, response.etag) }
        return RemoteFetch(parsed, fromCache = false)
    }
}

/** 每台设备一份的公开缓存，只在首次写入时创建子目录。 */
object RemoteAdminCache {
    const val DIR_NAME = "remote_admin"

    fun dir(context: Context): File = context.noBackupFilesDir.resolve(DIR_NAME)

    fun store(context: Context): RemoteAdminCacheStore = FileRemoteAdminCacheStore(dir(context))

    fun readJson(context: Context, resource: RemoteAdminResource): String? = remoteOrNull {
        dir(context).cachedBody(resource)
    }
}

object RemoteAdminRuntime {
    data class State(val config: RemoteConfig? = null, val fromCache: Boolean = false, val refreshedAt: Long = 0L)

    private const val DISMISSED_NOTICE_ID = "dismissed_notice_id"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()
    private var initialized = false

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val application = context.applicationContext
        val cached = RemoteAdminCache.readJson(application, RemoteAdminResource.CONFIG)
            ?.let(RemoteAdminCodec::parseConfig)
        if (cached != null) mutableState.value = State(cached, fromCache = true)
        scope.launch { refresh(application) }
    }

    suspend fun refresh(context: Context): RemoteConfig? = remoteOrNull {
        withContext(Dispatchers.IO) {
            val client = RemoteAdminClient(RemoteAdminCache.store(context.applicationContext), HttpUrlConnectionTransport())
            val result = client.fetchConfig()
            val config = result.value ?: return@withContext null
            ensureActive()
            mutableState.value = State(config, result.fromCache, System.currentTimeMillis())
            // 配置拿到可用结果（200 或 304 复用）后顺带刷新清单缓存；断网时网络失败会静默回落本地缓存，不在这里触发重新导入。
            client.fetchManifest()
            config
        }
    }

    fun dismissedNoticeId(context: Context): String = remoteOrNull {
        context.getSharedPreferences("remote_admin", Context.MODE_PRIVATE).getString(DISMISSED_NOTICE_ID, "")
    }.orEmpty()

    fun dismissNotice(context: Context, noticeId: String) {
        remoteOrNull {
            context.getSharedPreferences("remote_admin", Context.MODE_PRIVATE)
                .edit().putString(DISMISSED_NOTICE_ID, noticeId).apply()
        }
    }
}
