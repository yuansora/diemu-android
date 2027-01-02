// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.Context
import android.content.SharedPreferences
import com.hongguo.android.plugin.PluginRepository
import com.hongguo.android.plugin.VodRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 本地备份导出 / 导入（SAF 文件读写由界面层用 Uri 完成，这里只管数据）。
 * 设置项以类型前缀存储（b / i / l / f / s），导入时按原类型写回，避免 SharedPreferences 类型错乱。
 */
internal object BackupManager {
    fun typedSettings(prefs: SharedPreferences): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val all = prefs.all
        BackupCodec.ALLOWED_SETTING_KEYS.forEach { key ->
            if (BackupCodec.isSensitiveKey(key)) return@forEach
            val value = all[key] ?: return@forEach
            when (value) {
                is Boolean -> out[key] = "b:$value"
                is Int -> out[key] = "i:$value"
                is Long -> out[key] = "l:$value"
                is Float -> out[key] = "f:$value"
                is String -> out[key] = "s:$value"
            }
        }
        return out
    }

    suspend fun exportJson(context: Context): String = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val library = LibraryStore(app).state.value
        val sites = runCatching { VodRepository.get(app).sites.value }.getOrDefault(emptyList())
            .filter { !it.isAggregate && it.api.startsWith("http") }
            .map { BackupVodSource(it.api, it.name, it.enabled, it.format) }
        val rules = runCatching { PluginRepository.get(app).rules.value }.getOrDefault(emptyList())
            .map { BackupRuleState(it.rule.name, it.enabled) }
        val settings = typedSettings(app.getSharedPreferences(ThemePreferences.FILE, Context.MODE_PRIVATE))
        val payload = BackupPayload(
            exportedAt = System.currentTimeMillis(),
            favorites = library.favorites,
            history = library.history,
            vodSources = sites,
            ruleStates = rules,
            settings = settings,
        )
        BackupCodec.encode(payload)
    }

    suspend fun importJson(context: Context, json: String, overwrite: Boolean): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = BackupCodec.decode(json) ?: throw IllegalArgumentException("不是有效的叠幕备份文件")
            val app = context.applicationContext
            val store = LibraryStore(app)
            val current = store.state.value
            val incoming = LibrarySnapshot(favorites = payload.favorites, history = payload.history)
            val merged = if (overwrite) LibraryCodec.normalize(incoming) else BackupCodec.mergeLibrary(current, incoming)
            store.importSnapshot(merged)
            // 设置写回（只写白名单键，类型按前缀还原）。
            val prefs = app.getSharedPreferences(ThemePreferences.FILE, Context.MODE_PRIVATE)
            val editor = prefs.edit()
            payload.settings.forEach { (key, tagged) ->
                if (key !in BackupCodec.ALLOWED_SETTING_KEYS || BackupCodec.isSensitiveKey(key)) return@forEach
                val value = tagged.substringAfter(':', "")
                when (tagged.substringBefore(':', "s")) {
                    "b" -> if (value == "true" || value == "false") editor.putBoolean(key, value.toBoolean())
                    "i" -> value.toIntOrNull()?.let { editor.putInt(key, it) }
                    "l" -> value.toLongOrNull()?.let { editor.putLong(key, it) }
                    "f" -> value.toFloatOrNull()?.let { editor.putFloat(key, it) }
                    "s" -> editor.putString(key, value)
                }
            }
            editor.apply()
            val sitesAdded = runCatching { VodRepository.get(app).applyBackupSites(payload.vodSources, overwrite) }.getOrDefault(0)
            val rulesUpdated = runCatching { PluginRepository.get(app).applyBackupRuleStates(payload.ruleStates.associate { it.name to it.enabled }) }.getOrDefault(0)
            val mode = if (overwrite) "覆盖" else "合并"
            "已导入（$mode）：收藏 ${merged.favorites.size} · 历史 ${merged.history.size} · 源 $sitesAdded · 规则 $rulesUpdated"
        }
    }
}
