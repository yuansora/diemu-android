package com.hongguo.android.plugin.spider

import java.security.MessageDigest
import java.util.Base64

/**
 * d17（用户 17:03「支持一下」TVBox type 3 爬虫）：配置里 `spider` / 站点 `jar` 字段的解析与校验。
 *
 * 写法（社区约定，参考 FongMi/TV 的 JarLoader，GPL-3.0）：`地址;md5;校验码`，地址可能伪装成图片后缀；
 * `img+地址` 表示图片后面藏着 Base64 的 jar（`xxxxxxxx**` 标记之后）。
 * 叠幕的规则：给了 md5 就必须对得上，不符拒绝加载（不像其他壳那样「不符就重新下载照样跑」）。
 */
data class JarSpec(val url: String, val md5: String, val imageWrapped: Boolean) {
    /** 本地缓存文件名：按地址取哈希，不把地址写进文件名。 */
    val cacheName: String get() = SpiderJar.md5Hex((if (imageWrapped) "img+" else "") + url) + ".jar"
}

class SpiderLoadException(message: String, cause: Throwable? = null) : Exception(message, cause)

object SpiderJar {

    fun parse(spec: String): JarSpec? {
        val raw = spec.trim()
        if (raw.isEmpty()) return null
        val parts = raw.split(";md5;", ";MD5;")
        var url = parts[0].trim()
        val md5 = parts.getOrNull(1)?.trim()?.substringBefore(';').orEmpty()
        val img = url.startsWith("img+")
        if (img) url = url.removePrefix("img+")
        if (url.isEmpty()) return null
        return JarSpec(url, md5, img)
    }

    /** 相对地址（`./x.jar`、`../x.jar`、`/x.jar`）按配置地址补全；已是完整地址或无法补全时原样返回。 */
    fun resolve(base: String, value: String): String {
        val v = value.trim()
        if (v.isEmpty() || v.startsWith("http://") || v.startsWith("https://") || v.startsWith("img+")) return v
        if (!base.startsWith("http://") && !base.startsWith("https://")) return v
        if (!(v.startsWith("./") || v.startsWith("../") || v.startsWith("/"))) return v
        val (head, tail) = v.split(";md5;", limit = 2).let { it[0] to it.getOrNull(1) }
        val abs = runCatching { java.net.URI(base).resolve(head).toString() }.getOrNull() ?: return v
        return if (tail != null) "$abs;md5;$tail" else abs
    }

    /** 不能读取的地址类型（内置 assets、本机文件、本机代理）给出原因；能读取返回 null。 */
    fun unreadableReason(spec: JarSpec): String? = when {
        spec.url.startsWith("assets://") -> "爬虫插件在原 App 的内置资源里（assets），叠幕读取不到"
        spec.url.startsWith("file://") || spec.url.startsWith("/") -> "爬虫插件是原设备上的本地文件，叠幕读取不到"
        spec.url.startsWith("clan://") -> "爬虫插件地址是 clan:// 本地路径，叠幕读取不到"
        !spec.url.startsWith("http://") && !spec.url.startsWith("https://") -> "爬虫插件地址不是 http(s) 地址"
        else -> null
    }

    fun md5Hex(bytes: ByteArray): String = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
    fun md5Hex(text: String): String = md5Hex(text.toByteArray())

    fun isZip(b: ByteArray) = b.size > 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()
    fun isDex(b: ByteArray) = b.size > 4 && b[0] == 'd'.code.toByte() && b[1] == 'e'.code.toByte() && b[2] == 'x'.code.toByte()

    /**
     * 从下载到的字节里取出 jar：本身就是 zip / dex 直接用；图片包装的取 `xxxxxxxx**` 之后的 Base64。
     * 都不是时抛出说明（多半是地址失效、返回了网页或真图片）。
     */
    fun payload(bytes: ByteArray, imageWrapped: Boolean): ByteArray {
        if (!imageWrapped && (isZip(bytes) || isDex(bytes))) return bytes
        val text = String(bytes, Charsets.ISO_8859_1)
        val marker = Regex("[A-Za-z0]{8}\\*\\*").find(text)
        if (marker != null) {
            val b64 = text.substring(marker.range.last + 1).filterNot { it.isWhitespace() }
            val decoded = runCatching { Base64.getMimeDecoder().decode(b64) }.getOrNull()
            if (decoded != null && (isZip(decoded) || isDex(decoded))) return decoded
        }
        if (isZip(bytes) || isDex(bytes)) return bytes
        val head = text.take(16).lowercase()
        throw SpiderLoadException(when {
            head.contains("<html") || head.contains("<!doctype") -> "爬虫插件地址返回的是网页，不是插件文件（地址可能失效）"
            bytes.isEmpty() -> "爬虫插件下载到的是空文件"
            else -> "爬虫插件文件格式无法识别（不是 jar / dex）"
        })
    }

    /** md5 校验：原始下载内容或解出的 jar 任一对得上即通过（不同壳对「校验哪一份」的约定不一）；没给 md5 视为通过。 */
    fun verify(spec: JarSpec, raw: ByteArray, payload: ByteArray): Boolean {
        if (spec.md5.isEmpty()) return true
        val want = spec.md5.lowercase()
        return md5Hex(raw) == want || md5Hex(payload) == want
    }
}
