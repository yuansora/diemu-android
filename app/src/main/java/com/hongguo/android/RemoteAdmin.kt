package com.hongguo.android

import com.hongguo.android.plugin.BuiltinManifest
import com.hongguo.android.plugin.BuiltinSources
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI
import java.time.Instant

object RemoteAdminEndpoints {
    const val BASE_URL = "https://admin.tqv8z3mn.us.ci"
    const val CONFIG_URL = "$BASE_URL/public/config.json"
    const val UPDATE_URL = "$BASE_URL/public/update.json"
    const val MANIFEST_URL = "$BASE_URL/public/manifest.json"
}

enum class RemoteAdminResource(val key: String, val url: String, val maxBytes: Int) {
    CONFIG("config", RemoteAdminEndpoints.CONFIG_URL, 256 * 1024),
    UPDATE("update", RemoteAdminEndpoints.UPDATE_URL, UpdateManifestCodec.MAX_MANIFEST_BYTES),
    MANIFEST("manifest", RemoteAdminEndpoints.MANIFEST_URL, 512 * 1024),
}

enum class RemoteNoticeLevel {
    INFO, WARNING, MAINTENANCE;

    companion object {
        fun from(raw: String): RemoteNoticeLevel = when (raw.trim().lowercase()) {
            "warning" -> WARNING
            "maintenance" -> MAINTENANCE
            else -> INFO
        }
    }
}

data class RemoteNotice(
    val enabled: Boolean = false,
    val id: String = "",
    val level: RemoteNoticeLevel = RemoteNoticeLevel.INFO,
    val title: String = "",
    val message: String = "",
    val ctaLabel: String = "",
    val ctaUrl: String = "",
    val dismissible: Boolean = true,
    val updatedAt: String = "",
)

data class RemoteFlags(
    val recommendEnabled: Boolean = true,
    val episodeReminderEnabled: Boolean = true,
    val webdavSyncEnabled: Boolean = true,
    val animeApiSearchEnabled: Boolean = true,
    val maintenanceMode: Boolean = false,
)

data class RemoteConfig(val version: Int, val updatedAt: String, val notice: RemoteNotice, val flags: RemoteFlags)

/** 上屏用的公告卡，字段已去除首尾空白并校验。 */
data class RemoteNoticeCard(
    val id: String,
    val title: String,
    val message: String,
    val ctaLabel: String,
    val ctaUrl: String,
    val dismissible: Boolean,
    val level: RemoteNoticeLevel,
)

object RemoteAdminCodec {
    // 只取 JSON 原生类型，避免把 null 变成文字或把字符串 "true" 当成开关。
    private fun JSONObject?.text(key: String): String = (this?.opt(key) as? String).orEmpty().trim()
    private fun JSONObject?.flag(key: String, default: Boolean): Boolean = this?.opt(key) as? Boolean ?: default

    fun parseConfig(json: String): RemoteConfig? {
        try {
            val tokens = JSONTokener(json)
            val root = tokens.nextValue() as? JSONObject ?: return null
            if (tokens.nextClean() != '\u0000' || root.opt("version") != 1) return null
            val notice = root.optJSONObject("notice")
            val flags = root.optJSONObject("flags")
            val ctaUrl = normalizeCtaUrl(notice.text("ctaUrl"))
            return RemoteConfig(
                version = 1,
                updatedAt = root.text("updatedAt"),
                notice = RemoteNotice(
                    enabled = notice.flag("enabled", false),
                    id = notice.text("id"),
                    level = RemoteNoticeLevel.from(notice.text("level")),
                    title = notice.text("title"),
                    message = notice.text("message"),
                    ctaLabel = if (ctaUrl.isEmpty()) "" else notice.text("ctaLabel"),
                    ctaUrl = ctaUrl,
                    dismissible = notice.flag("dismissible", true),
                    updatedAt = notice.text("updatedAt"),
                ),
                flags = RemoteFlags(
                    recommendEnabled = flags.flag("recommendEnabled", true),
                    episodeReminderEnabled = flags.flag("episodeReminderEnabled", true),
                    webdavSyncEnabled = flags.flag("webdavSyncEnabled", true),
                    animeApiSearchEnabled = flags.flag("animeApiSearchEnabled", true),
                    maintenanceMode = flags.flag("maintenanceMode", false),
                ),
            )
        } catch (_: JSONException) {
            // Android 的 JSONException 继承自 Exception。
            return null
        } catch (_: RuntimeException) {
            return null
        }
    }

    fun parseUpdate(json: String): AppUpdate? {
        if (!BuildConfig.DIEMU_BRAND) return null
        return runCatching {
            val update = UpdateManifestCodec.parse(json, "yuansora/diemu-android")
            // 后台只发布正式版，GitHub 共用的解析器还允许 Beta 和缺省的发布说明、时间。
            if (update.versionName.contains("beta", ignoreCase = true) || update.notes.isBlank() ||
                !update.publishedAt.endsWith('Z')) return null
            Instant.parse(update.publishedAt)
            update
        }.getOrNull()
    }

    fun parseManifest(json: String): BuiltinManifest? = runCatching {
        BuiltinSources.preferManifest(null, BuiltinSources.parseManifest(json))
    }.getOrNull()

    fun visibleNotice(config: RemoteConfig?, dismissedId: String?): RemoteNoticeCard? {
        val notice = config?.notice ?: return null
        val id = notice.id.trim()
        val title = notice.title.trim()
        val message = notice.message.trim()
        if (!notice.enabled || id.isEmpty() || title.isEmpty() || message.isEmpty()) return null
        if (notice.dismissible && dismissedId == id) return null
        val url = normalizeCtaUrl(notice.ctaUrl)
        return RemoteNoticeCard(
            id = id,
            title = title,
            message = message,
            ctaLabel = if (url.isEmpty()) "" else notice.ctaLabel.trim(),
            ctaUrl = url,
            dismissible = notice.dismissible,
            level = notice.level,
        )
    }

    fun maintenanceActive(config: RemoteConfig?): Boolean = config?.flags?.maintenanceMode == true

    fun normalizeCtaUrl(raw: String): String {
        val url = raw.trim()
        if (url.isEmpty() || url.any { it.isISOControl() || it.isWhitespace() }) return ""
        val uri = try { URI.create(url) } catch (_: IllegalArgumentException) { return "" }
        if (!uri.scheme.equals("https", true) && !uri.scheme.equals("http", true)) return ""
        return if (uri.host.isNullOrBlank()) "" else url
    }
}
