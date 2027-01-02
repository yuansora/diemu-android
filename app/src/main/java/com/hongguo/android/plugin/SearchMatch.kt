// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import java.util.Locale
import kotlin.math.abs

/**
 * beta 11（叠幕 0.0.12 第 1 层稳定性增强）：资源搜索的「宽搜 + 严配」纯逻辑。
 *
 * 宽搜 [fallbackQueries]：原词搜不到（或没有一条通过严配）时才用的有序兜底查询词——
 * 简繁 / 全半角 / 标点归一后的整词、去掉「剧场版 / 总集篇 / 特别篇 / OVA / 第X季」等修饰词的核心词、
 * 按空格/冒号/标点切出的长子词（如「链锯人」「蕾塞篇」）、以及 Bangumi 条目的别名 / 原名。
 * 最多 [MaxFallbacks] 个，调用方按顺序逐个尝试、一命中就停，避免狂轰站点触发限流。
 *
 * 严配 [score] / [bestMatch]：归一化 + 词元集合拆解后做硬过滤，宁可显示暂无也绝不错配：
 *  - 解说 / 预告片 / 花絮 / PV / CM 进不了普通作品（除非目标本身也是解说）；
 *  - 剧场版 / 电影版 与 TV / 总集篇 / OVA / 特别篇 类型不一致直接拒；
 *  - 目标是剧场版但候选没写剧场版时，候选必须带目标里的副标题 / 篇章名（如「蕾塞篇」）；
 *  - 核心片名（去类型词、季号、噪声后的词元串）必须完全一致，副标题 / 篇章名缺失即拒；
 *  - 显式季数不一致（第二季 vs 第一季 / 第三季 / 无季号）直接拒；
 *  - 两边都有年份且相差 ≥ 2 年直接拒（差 1 年降分）。
 * 打分排序：核心完全一致 1.0 + 类型一致 + 年份一致 + 别名匹配；曾播通的源由 [PreferredSources] 另置顶。
 * 纯函数，单元测试见 SearchMatchTest。
 */
/** 单个源的查询节奏：已知严格限流的动漫规则在最小间隔内不再补发兜底词（DM84 10s / 动漫MIKU 3s）。 */
internal object SearchPacing {
    fun minGapMs(sourceName: String): Long = when {
        sourceName.equals("DM84", ignoreCase = true) -> 10_000L
        sourceName.contains("MIKU", ignoreCase = true) || sourceName.contains("动漫MIKU") -> 3_000L
        else -> 0L
    }
}

object SearchMatch {
    /** 原词之外最多再发几个兜底查询词（原词 0 条或严配无果时才发，逐个尝试，命中即停）。 */
    const val MaxFallbacks = 3

    data class Terms(
        val raw: String,
        val simplified: String,
        /** 去掉类型标记 / 季号 / 噪声 / 标点后的核心片名词元串（如「链锯人蕾塞篇」）。 */
        val core: String,
        /** 核心片名词元（如 [链锯人, 蕾塞篇]）。 */
        val tokens: List<String>,
        /** 第一个词元之后的副标题 / 篇章名词元（纯英文片名时不拆）。 */
        val subtitles: List<String>,
        val movie: Boolean,
        val summary: Boolean,
        val special: Boolean,
        val junk: Boolean,
        /** 显式写出的季号（第一季 = 1）；没写为 null（按第一季算）。 */
        val season: Int?,
    ) {
        val effectiveSeason: Int get() = season ?: 1
    }

    private val Movie = Regex("(剧场版|电影版|动画电影|映画|the\\s*movie|\\bmovie\\b)")
    private val Summary = Regex("(总集篇|总集编|総集编|总篇集|合集|\\brecap\\b)")
    private val Special = Regex("(特别篇|特别版|特别放送|番外篇|番外|\\bova\\b|\\boad\\b|\\bsp\\b|\\bspecial\\b)")
    private val Junk = Regex("(电影解说|解说|预告片|预告|花絮|片段|剪辑|\\bpv\\b|\\bcm\\b|\\btrailer\\b)")
    private val SeasonCn = Regex("第\\s*([0-9零〇一二两三四五六七八九十]+)\\s*[季部]")
    private val SeasonEn = Regex("(?i)(?:season)\\s*0*([0-9]{1,2})\\b")
    private val SeasonShort = Regex("(?i)\\bs0*([0-9]{1,2})\\b")
    private val SeasonOrd = Regex("(?i)\\b([0-9]{1,2})(?:st|nd|rd|th)\\s*season\\b")
    private val SeasonTail = Regex("([\\p{IsHan}])\\s*([2-9])$")
    private val Noise = Regex("[\\[【（(][^\\]】）)]*[\\]】）)]")
    /** 清晰度 / 版本 / 语言标记——不算片名的一部分。 */
    private val Tags = Regex("(?i)(?:\\b(?:1080p|720p|2160p|4k|bd|hd|fhd|uhd|tc|ts|hdrip|web-dl|x264|x265|h264|h265|hevc)\\b|正片|完整版|未删减|无删减|在线观看|免费观看|全集|完结|中字|中文字幕|双语|字幕|国语|粤语|日语|中文|高清|超清|蓝光)")
    private val NonWord = Regex("[^\\p{L}\\p{Nd}]+")

    private val CnDigits = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
        '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)

    private fun cnNumber(text: String): Int? {
        text.toIntOrNull()?.let { return it }
        if (text.isEmpty()) return null
        if (text == "十") return 10
        if (text.length == 2 && text[0] == '十') return CnDigits[text[1]]?.let { 10 + it }
        if (text.length == 2 && text[1] == '十') return CnDigits[text[0]]?.let { it * 10 }
        if (text.length == 3 && text[1] == '十') return CnDigits[text[0]]?.let { a -> CnDigits[text[2]]?.let { b -> a * 10 + b } }
        return if (text.length == 1) CnDigits[text[0]] else null
    }

    /** 繁转简 + 全角转半角 + 小写；保留标点（供后续切词）。 */
    fun normalize(raw: String): String =
        TitleDedup.toSimplified(TitleDedup.toHalfWidth(raw)).trim().lowercase(Locale.ROOT)

    private fun seasonOf(s: String): Int? {
        SeasonCn.find(s)?.let { return cnNumber(it.groupValues[1]) }
        SeasonEn.find(s)?.let { return it.groupValues[1].toIntOrNull() }
        SeasonShort.find(s)?.let { return it.groupValues[1].toIntOrNull() }
        SeasonOrd.find(s)?.let { return it.groupValues[1].toIntOrNull() }
        SeasonTail.find(s)?.let { return it.groupValues[2].toIntOrNull() }
        return null
    }

    private fun stripSeason(s: String): String {
        var t = s
        SeasonCn.find(t)?.let { t = t.removeRange(it.range) }
        if (t == s) SeasonEn.find(t)?.let { t = t.removeRange(it.range) }
        if (t == s) SeasonShort.find(t)?.let { t = t.removeRange(it.range) }
        if (t == s) SeasonOrd.find(t)?.let { t = t.removeRange(it.range) }
        if (t == s) SeasonTail.find(t)?.let { m -> t = t.substring(0, m.range.first + m.groupValues[1].length) }
        return t
    }

    /** 标题拆解：类型标记 / 季号 / 噪声 / 词元。纯函数。 */
    fun terms(raw: String): Terms {
        val s = normalize(raw)
        val movie = Movie.containsMatchIn(s)
        val summary = Summary.containsMatchIn(s)
        val special = Special.containsMatchIn(s)
        val junk = Junk.containsMatchIn(s)
        val season = seasonOf(s)
        var core = Noise.replace(s, " ")
        core = stripSeason(core)
        core = Movie.replace(core, " ")
        core = Summary.replace(core, " ")
        core = Special.replace(core, " ")
        core = Junk.replace(core, " ")
        core = Tags.replace(core, " ")
        val tokens = core.split(NonWord).map { it.trim() }.filter { it.isNotEmpty() }
        val subtitles = if (tokens.size > 1 && tokens.any { it.any { c -> c.code in 0x4E00..0x9FFF } }) tokens.drop(1) else emptyList()
        return Terms(raw, s, tokens.joinToString(""), tokens, subtitles, movie, summary, special, junk, season)
    }

    /**
     * 有序兜底查询词（不含原词）：整词归一 → 去修饰词的核心词 → 长子词 → 别名 / 原名。
     * 只用于原词搜空 / 严配无果时；最多 [max] 个；正常能命中的查询生成结果为空，不增加任何请求。
     */
    fun fallbackQueries(query: String, aliases: List<String> = emptyList(), max: Int = MaxFallbacks): List<String> {
        val original = query.trim()
        if (original.isEmpty() || max <= 0) return emptyList()
        val out = LinkedHashSet<String>()
        val half = TitleDedup.toHalfWidth(original).replace('\u3000', ' ').trim()
        val simp = TitleDedup.toSimplified(half).replace(Regex("\\s+"), " ").trim()
        if (simp.length >= 2 && !simp.equals(original, ignoreCase = true)) out += simp
        val t = terms(original)
        val coreQuery = t.tokens.joinToString(" ")
        if (coreQuery.length >= 2 && !coreQuery.equals(original, ignoreCase = true)) out += coreQuery
        // 按空格 / 冒号 / 标点切出的有区分度的长子词（长的优先，同长保持原顺序）。
        for (tok in t.tokens.filter { it.length >= 2 }.sortedByDescending { it.length }) {
            if (!tok.equals(original, ignoreCase = true)) out += tok
        }
        for (a in aliases) {
            val na = TitleDedup.toSimplified(TitleDedup.toHalfWidth(a)).replace(Regex("\\s+"), " ").trim()
            if (na.length >= 2 && !na.equals(original, ignoreCase = true)) out += na
        }
        out.remove(original)
        out.removeIf { it.equals(original, ignoreCase = true) }
        return out.take(max)
    }

    /** 原词 + 兜底词（按顺序尝试）。 */
    fun queryPlan(query: String, aliases: List<String> = emptyList(), max: Int = MaxFallbacks): List<String> =
        listOf(query.trim()).filter { it.isNotEmpty() } + fallbackQueries(query, aliases, max)

    /** 作品规范键：核心词元排序后拼接（「剧场版 链锯人 蕾塞篇」与「链锯人 剧场版：蕾塞篇」同键），带季号。 */
    fun workKey(title: String): String {
        val t = terms(title)
        val tokens = t.tokens.filter { it.isNotEmpty() }.sorted()
        if (tokens.isEmpty()) return ""
        val base = tokens.joinToString("|")
        return if (t.effectiveSeason > 1) "${t.effectiveSeason}#$base" else base
    }

    /**
     * 目标 → 候选的严配打分：通过返回分数（越高越像），硬过滤拒绝返回 null。
     * [aliases] 是目标作品的别名 / 原名（如「电锯人」「Chainsaw Man」）：按别名再配一次，
     * 但类型 / 季数仍以原目标为准（别名只是换写法，不代表另一部作品）。
     */
    fun score(targetTitle: String, targetYear: String, candidateTitle: String, candidateYear: String, aliases: List<String> = emptyList()): Double? {
        if (targetTitle.isBlank() || candidateTitle.isBlank()) return null
        val orig = terms(targetTitle)
        val cand = terms(candidateTitle)
        if (cand.core.isEmpty()) return null
        var best: Double? = null
        fun tryVariant(t: Terms) {
            val s = scoreTerms(t, orig, cand, targetYear, candidateYear) ?: return
            if (best == null || s > best!!) best = s
        }
        tryVariant(orig)
        for (a in aliases) {
            if (a.isBlank()) continue
            val alt = terms(a)
            if (alt.core.isEmpty() || alt.core == orig.core) continue
            // 别名只替换片名写法；类型 / 季数沿用原目标。
            tryVariant(alt.copy(movie = orig.movie, summary = orig.summary, special = orig.special, junk = orig.junk,
                season = orig.season ?: alt.season))
        }
        return best
    }

    private fun scoreTerms(t: Terms, orig: Terms, c: Terms, targetYear: String, candidateYear: String): Double? {
        // 1) 核心片名（含副标题 / 篇章名）必须完全一致。
        if (t.core != c.core) return null
        // 2) 解说 / 预告 / 花絮 / PV / CM 不进普通作品。
        if (c.junk != t.junk) return null
        // 3) 总集篇 / 特别篇 / OVA 与 TV·剧场版 不能互串。
        if (c.summary != t.summary) return null
        if (c.special != t.special) return null
        // 4) 剧场版与 TV：目标是剧场版时，候选必须标明剧场版，或带上目标的副标题 / 篇章名；
        //    目标不是剧场版时，候选是剧场版直接拒（TV「链锯人」不会挑到「剧场版：蕾塞篇」）。
        if (t.movie != c.movie) {
            if (!t.movie) return null
            if (t.subtitles.isEmpty()) return null
            if (t.subtitles.any { sub -> c.tokens.none { it == sub } && !c.core.contains(sub) }) return null
        }
        // 5) 显式季数必须一致（第二季 ≠ 第一季 / 第三季 / 无季号）。
        if (t.effectiveSeason != c.effectiveSeason) return null
        // 6) 年份：都有有效年份且相差 ≥ 2 年拒绝，差 1 年降分。
        val ty = TitleDedup.yearOf(targetYear)
        val cy = TitleDedup.yearOf(candidateYear)
        var yearBonus = 0.0
        if (ty.isNotEmpty() && cy.isNotEmpty()) {
            val diff = abs(ty.toInt() - cy.toInt())
            if (diff >= 2) return null
            yearBonus = if (diff == 0) 0.2 else -0.1
        }
        var score = 1.0
        if (t.movie == c.movie) score += 0.15
        if (t.summary == c.summary && t.special == c.special) score += 0.05
        if (t.simplified == c.simplified) score += 0.05
        if (t.core == orig.core && t == orig) score += 0.0
        return score + yearBonus
    }

    /** 候选里挑严配分数最高的一条（都不过硬过滤返回 null——宁可暂无，绝不错配）。 */
    fun <T> bestMatch(
        targetTitle: String,
        targetYear: String,
        items: List<T>,
        title: (T) -> String,
        year: (T) -> String,
        aliases: List<String> = emptyList(),
        preferred: (T) -> Boolean = { false },
    ): T? {
        if (targetTitle.isBlank() || items.isEmpty()) return null
        var bestItem: T? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (item in items) {
            val s = score(targetTitle, targetYear, title(item), year(item), aliases) ?: continue
            val total = s + if (preferred(item)) 10.0 else 0.0
            if (total > bestScore) { bestScore = total; bestItem = item }
        }
        return bestItem
    }
}
