package com.hongguo.android

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File

/**
 * d15（用户截图 1000025999「页面管理」：「要增强自定义程度 如自己设置播放源图片 改名称等」）：每个资源（短剧 / 影视接口 /
 * 动漫规则）可以改显示名称、换图标。只改「显示」——源本身（接口地址、规则名）不动。按 HomeSource.encode() 存，持久化在
 * 同一个偏好文件；源胶囊、页面管理、主页源设置、搜索框占位文字都读这里。
 */
internal data class SourceLook(
    /** 自定义名称；null = 用源自己的名字。 */
    val name: String? = null,
    /** 图标：null = 类型默认图标；"builtin:<key>" 内置图标；"file:<绝对路径>" 相册选的图（已拷进 App 私有目录）；"url:<海报地址>"。 */
    val icon: String? = null,
) {
    val isDefault: Boolean get() = name.isNullOrBlank() && icon.isNullOrBlank()

    companion object {
        fun encodeMap(map: Map<String, SourceLook>): String = JSONObject().apply {
            map.forEach { (k, v) ->
                if (!v.isDefault) put(k, JSONObject().apply { v.name?.let { put("name", it) }; v.icon?.let { put("icon", it) } })
            }
        }.toString()

        fun decodeMap(text: String?): Map<String, SourceLook> {
            if (text.isNullOrBlank()) return emptyMap()
            return runCatching {
                val o = JSONObject(text)
                o.keys().asSequence().associateWith { k ->
                    val v = o.getJSONObject(k)
                    SourceLook(v.optString("name").ifBlank { null }, v.optString("icon").ifBlank { null })
                }
            }.getOrDefault(emptyMap())
        }
    }
}

internal object SourceCustom {
    private var prefs: SharedPreferences? = null
    private const val KEY = "diemu_source_look"

    var looks by mutableStateOf<Map<String, SourceLook>>(emptyMap()); private set

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(ThemePreferences.FILE, Context.MODE_PRIVATE)
        prefs = p
        looks = SourceLook.decodeMap(p.getString(KEY, null))
    }

    fun lookOf(key: String): SourceLook = looks[key] ?: SourceLook()

    private fun put(key: String, look: SourceLook) {
        looks = if (look.isDefault) looks - key else looks + (key to look)
        prefs?.edit()?.putString(KEY, SourceLook.encodeMap(looks))?.apply()
    }

    fun rename(key: String, name: String) = put(key, lookOf(key).copy(name = name.trim().ifBlank { null }))
    fun setIcon(key: String, icon: String?) {
        val old = lookOf(key).icon
        put(key, lookOf(key).copy(icon = icon))
        if (old != icon) deleteOwnedFile(old)
    }
    fun reset(key: String) {
        deleteOwnedFile(lookOf(key).icon)
        put(key, SourceLook())
    }

    private fun deleteOwnedFile(icon: String?) {
        if (icon?.startsWith("file:") == true) runCatching { File(icon.removePrefix("file:")).delete() }
    }

    /** 相册选的图拷进 files/source_icons/（content:// 授权重启后会失效），返回 "file:" 图标值。 */
    fun importImage(context: Context, key: String, uri: Uri): String? = runCatching {
        val dir = File(context.filesDir, "source_icons").apply { mkdirs() }
        val out = File(dir, key.replace(Regex("[^A-Za-z0-9_-]"), "_") + "_" + System.currentTimeMillis() + ".img")
        context.contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } } ?: return null
        "file:" + out.absolutePath
    }.getOrNull()
}
