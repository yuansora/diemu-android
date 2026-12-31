package com.hongguo.android.plugin

import android.content.Context
import android.content.SharedPreferences

/**
 * beta 10：跨源续播进度表（d22，Hark 从 Muse 备份恢复时补写——原文件在 Muse 工作目录未跟踪、没进备份）。
 *
 * 用户 2026-12-31 定的规则：同一集换线路或换源，从原进度往回约 3 秒续播；进度按「作品 + 集」记、不绑某个源；
 * 集数对不上时按集号或集名配，配不上才从头。只存本机 SharedPreferences。
 */
internal object EpisodeProgress {
    private const val FILE = "episode_progress"
    private const val BACK_MS = 3_000L
    private const val MAX_ENTRIES = 600
    @Volatile private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    }

    /** 作品名规整（去空白、全角转半角、繁转简、小写）。 */
    internal fun workKey(name: String): String =
        TitleDedup.toSimplified(TitleDedup.toHalfWidth(name)).filterNot(Char::isWhitespace).lowercase()

    /** 集的键：认得出集号用集号，单集作品用「1」，否则用规整后的集名。 */
    internal fun episodeKey(name: String, episodeCount: Int): String =
        episodeNumberText(name) ?: if (episodeCount <= 1) "1" else workKey(name)

    internal fun key(work: String, episode: String, count: Int) = workKey(work) + "\u0001" + episodeKey(episode, count)

    /** 续播位置：记录的进度往回 3 秒；没记录、或已看到片尾（剩不到 5%）时从头。 */
    fun resumeAt(work: String, episode: String, episodeCount: Int): Long {
        val k = key(work, episode, episodeCount)
        val raw = prefs?.getString(k, null) ?: return 0L
        return resumeFromStored(raw)
    }

    internal fun resumeFromStored(raw: String): Long {
        val parts = raw.split(',')
        val pos = parts.getOrNull(0)?.toLongOrNull() ?: return 0L
        val dur = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        if (dur > 0 && pos >= dur * 95 / 100) return 0L
        return (pos - BACK_MS).coerceAtLeast(0L)
    }

    fun record(work: String, episode: String, episodeCount: Int, positionMs: Long, durationMs: Long) {
        if (positionMs <= 0L) return
        val k = key(work, episode, episodeCount)
        val v = "$positionMs,${durationMs.coerceAtLeast(0L)},${System.currentTimeMillis()}"
        val p = prefs ?: return
        p.edit().putString(k, v).apply()
        if (p.all.size > MAX_ENTRIES) trim(p)
    }

    private fun trim(p: SharedPreferences) {
        val entries = p.all.mapNotNull { (k, v) -> (v as? String)?.split(',')?.getOrNull(2)?.toLongOrNull()?.let { k to it } }
        val drop = entries.sortedBy { it.second }.take(entries.size - MAX_ENTRIES * 4 / 5)
        p.edit().apply { drop.forEach { remove(it.first) } }.apply()
    }

    private val Quality = Regex("(?i)(\\d{3,4}p|[48]k|hd|fhd|uhd|hevc|h\\.?26[45]|x26[45]|\\d{2,3}fps)")
    private val Year = Regex("(19|20)\\d{2}(年)?")
    private val Version = Regex("(?i)v\\d+")
    private val Cn = Regex("第\\s*([0-9零〇一二两三四五六七八九十百千]+)\\s*[集话話期回]")
    private val Ep = Regex("(?i)(?:ep|e|episode)\\s*\\.?\\s*0*(\\d{1,4})")
    private val Bare = Regex("^\\D*?0*(\\d{1,4})\\D*$")

    /** 集号：「第十集」「EP10」「E10」「10 完结」「10v2」「第01集 1080P」→ 10。认不出返回 null。纯函数。 */
    fun episodeNumber(name: String): Int? {
        var s = TitleDedup.toHalfWidth(name).trim()
        Cn.find(s)?.let { m -> return chineseNumber(m.groupValues[1]) }
        s = s.replace(Quality, " ").replace(Year, " ").replace(Version, " ").replace("完结", " ").replace("完結", " ")
            .replace("全集", " ").replace("END", " ", ignoreCase = true)
        Ep.find(s)?.let { return it.groupValues[1].toIntOrNull() }
        Bare.find(s.trim())?.let { return it.groupValues[1].toIntOrNull() }
        return null
    }

    fun episodeNumberText(name: String): String? = episodeNumber(name)?.toString()

    internal fun chineseNumber(t: String): Int? {
        t.toIntOrNull()?.let { return it }
        val digits = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
        var total = 0; var current = 0
        for (c in t) {
            when (c) {
                in digits -> current = digits.getValue(c)
                '十' -> { total += (if (current == 0) 1 else current) * 10; current = 0 }
                '百' -> { total += (if (current == 0) 1 else current) * 100; current = 0 }
                '千' -> { total += (if (current == 0) 1 else current) * 1000; current = 0 }
                else -> return null
            }
        }
        return (total + current).takeIf { it > 0 }
    }
}
