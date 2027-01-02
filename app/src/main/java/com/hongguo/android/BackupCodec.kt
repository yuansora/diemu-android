// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import org.json.JSONArray
import org.json.JSONObject

/** 备份里的一个影视接口（只保留公开字段：地址 / 名称 / 启停 / 格式；不含任何账号 / 密钥 / 爬虫 ext）。 */
internal data class BackupVodSource(val api: String, val name: String, val enabled: Boolean, val format: String = "json")

/** 备份里的规则启停状态（只存规则名与开关；不导出规则原文，避免其中可能带的请求头 / Cookie 泄漏）。 */
internal data class BackupRuleState(val name: String, val enabled: Boolean)

internal data class BackupPayload(
    val version: Int = BackupCodec.VERSION,
    val exportedAt: Long = 0L,
    val favorites: List<LibraryEntry> = emptyList(),
    val history: List<LibraryEntry> = emptyList(),
    val vodSources: List<BackupVodSource> = emptyList(),
    val ruleStates: List<BackupRuleState> = emptyList(),
    val settings: Map<String, String> = emptyMap(),
)

/**
 * 本地备份 JSON 的编解码（纯函数，单测覆盖）：
 *  - 只导出白名单字段（收藏 / 观看记录 / 自定义源 / 规则启停 / 播放与外观设置）；
 *  - 绝不写入任何 API Key / Token / 密码 / Cookie / 会话凭据：设置键先过白名单再过滤敏感词，
 *    其他区块结构固定，不可能夹带额外字段。
 *  - 导入支持合并（merge）或覆盖（overwrite）。
 */
internal object BackupCodec {
    const val FORMAT = "diemu-backup"
    const val VERSION = 1

    /** 允许备份的偏好键（都是播放 / 外观 / 下载设置；不包含账号与密钥）。 */
    val ALLOWED_SETTING_KEYS: Set<String> = setOf(
        "playback_speed", "playback_quality", "auto_play_next", "preload_next", "preload_recommend",
        "auto_picture_in_picture", "background_playback", "portrait_hide_status_bar",
        "danmaku_enabled", "danmaku_coverage_permille", "danmaku_font", "danmaku_opacity",
        "danmaku_effect", "danmaku_speed", "danmaku_density_v2",
        "diemu_app_tint", "diemu_tint_strength", "diemu_carousel_auto", "diemu_carousel_seconds",
        "diemu_poster_size", "diemu_nav_hide", "diemu_hide_status_bar",
    )

    private val SENSITIVE = Regex("(token|secret|password|passwd|pwd|api[_-]?key|cookie|session|auth|dsn|email|phone|account)", RegexOption.IGNORE_CASE)

    fun isSensitiveKey(key: String): Boolean = SENSITIVE.containsMatchIn(key)

    /** 过滤设置：只留白名单且不含敏感词的键。 */
    fun sanitizeSettings(raw: Map<String, String>): Map<String, String> =
        raw.filterKeys { it in ALLOWED_SETTING_KEYS && !isSensitiveKey(it) }

    fun encode(payload: BackupPayload): String {
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("version", VERSION)
        root.put("exported_at", payload.exportedAt)
        root.put("library", JSONObject().apply {
            // 复用 LibraryCodec 的稳定 JSON 结构（favorites / history）。
            put("favorites", entryArray(payload.favorites))
            put("history", entryArray(payload.history))
        })
        root.put("sources", JSONObject().apply {
            put("vod", JSONArray().apply {
                payload.vodSources.forEach { s ->
                    put(JSONObject().put("api", s.api).put("name", s.name).put("enabled", s.enabled).put("format", s.format))
                }
            })
            put("rules", JSONArray().apply {
                payload.ruleStates.forEach { r -> put(JSONObject().put("name", r.name).put("enabled", r.enabled)) }
            })
        })
        root.put("settings", JSONObject().apply {
            sanitizeSettings(payload.settings).forEach { (k, v) -> put(k, v) }
        })
        return root.toString()
    }

    private fun entryArray(entries: List<LibraryEntry>): JSONArray = JSONArray().apply {
        entries.forEach { e ->
            val c = e.card
            put(JSONObject().apply {
                put("card", JSONObject().apply {
                    put("id", c.id); put("title", c.title); put("cover", c.cover)
                    put("episode_count", c.episodeCount); put("summary", c.summary)
                    if (c.firstEpisodeVid.isNotBlank()) put("vid", c.firstEpisodeVid)
                    if (c.commentCount > 0) put("comments", c.commentCount)
                })
                put("episode_id", e.episodeId); put("episode_index", e.episodeIndex)
                put("position_ms", e.positionMs); put("updated_at", e.updatedAt); put("completed", e.completed)
            })
        }
    }

    private fun readEntries(arr: JSONArray?): List<LibraryEntry> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val c = o.optJSONObject("card") ?: return@mapNotNull null
            val id = c.optString("id").trim()
            val title = c.optString("title").trim()
            if (id.isEmpty() || title.isEmpty()) return@mapNotNull null
            LibraryEntry(
                card = DramaCard(
                    id = id, title = title, cover = c.optString("cover"),
                    episodeCount = c.optInt("episode_count", 0), summary = c.optString("summary"),
                    firstEpisodeVid = c.optString("vid"), commentCount = c.optLong("comments", 0L),
                ),
                episodeId = o.optString("episode_id"), episodeIndex = o.optInt("episode_index", 0),
                positionMs = o.optLong("position_ms", 0L), updatedAt = o.optLong("updated_at", 0L),
                completed = o.optBoolean("completed", false),
            )
        }
    }

    /** 解析备份 JSON；格式不对 / 版本不支持 / 损坏时返回 null（不抛异常）。 */
    fun decode(json: String): BackupPayload? = runCatching {
        val root = JSONObject(json.trim().removePrefix("\uFEFF"))
        require(root.optString("format") == FORMAT) { "不是叠幕备份文件" }
        val version = root.optInt("version", 0)
        require(version in 1..VERSION) { "不支持的备份版本：$version" }
        val library = root.optJSONObject("library")
        val sources = root.optJSONObject("sources")
        val vod = sources?.optJSONArray("vod")
        val rules = sources?.optJSONArray("rules")
        val settings = root.optJSONObject("settings")
        val settingsMap = LinkedHashMap<String, String>()
        if (settings != null) {
            settings.keys().forEach { k ->
                if (k in ALLOWED_SETTING_KEYS && !isSensitiveKey(k)) settingsMap[k] = settings.optString(k)
            }
        }
        BackupPayload(
            version = version,
            exportedAt = root.optLong("exported_at", 0L),
            favorites = readEntries(library?.optJSONArray("favorites")),
            history = readEntries(library?.optJSONArray("history")),
            vodSources = if (vod == null) emptyList() else (0 until vod.length()).mapNotNull { i ->
                val o = vod.optJSONObject(i) ?: return@mapNotNull null
                val api = o.optString("api").trim()
                if (!api.startsWith("http://") && !api.startsWith("https://")) return@mapNotNull null
                BackupVodSource(api, o.optString("name").ifBlank { api }, o.optBoolean("enabled", true), o.optString("format", "json"))
            },
            ruleStates = if (rules == null) emptyList() else (0 until rules.length()).mapNotNull { i ->
                val o = rules.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                BackupRuleState(name, o.optBoolean("enabled", true))
            },
            settings = settingsMap,
        )
    }.getOrNull()

    /** 合并导入：同一作品保留更新时间较新的一条；历史与收藏各自合并。纯函数。 */
    fun mergeLibrary(local: LibrarySnapshot, incoming: LibrarySnapshot): LibrarySnapshot {
        fun merge(a: List<LibraryEntry>, b: List<LibraryEntry>): List<LibraryEntry> =
            (a + b).groupBy { it.card.id }.values.map { list -> list.maxByOrNull { it.updatedAt } ?: list.first() }
        return LibraryCodec.normalize(LibrarySnapshot(
            favorites = merge(local.favorites, incoming.favorites),
            history = merge(local.history, incoming.history),
        ))
    }
}
