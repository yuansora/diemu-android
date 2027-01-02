package com.hongguo.android.plugin

/**
 * d16（用户 16:24「如果启用聚合要保证不重复 防止搜索时重复返回同一个视频」）：聚合源里多个接口搜到 / 列出的同一部作品只出一条。
 *
 * 键 = 归一化片名 + 年份（有才用）：
 *  - 全角转半角、繁体常用字转简体、统一小写；
 *  - 去空白与标点（·・：:！!？?，,。、～~—–-_ 及括号本身）；
 *  - 「第二季 / 第2季 / Season 2 / S2 / 第二部」统一成「s2」，「第一季 / S1」统一去掉（= 不带季号的原作）；
 *  - 方括号 / 括号里的清晰度、「国语」「完结」之类杂项去掉。
 * 不同季的键不同（不合并）；同名但两边都有年份且年份不同 → 不合并；有一边没年份 → 按片名合并。
 * 纯函数，单元测试见 TitleDedupTest。
 */
object TitleDedup {

    /** 常用繁体 → 简体（片名里常见的字；不追求全集）。 */
    private val T2S: Map<Char, Char> = run {
        val t = "這個們來時會說對後還與為從當開關門問間點頭電視劇集戰無聲國際愛傳說龍鬥魔獸險風雲劍俠學園滅鬼刃進擊巨東銀魂獵人轉生異世界將軍軟體體驗歲號錄調網絡線聽讀寫書畫戲劇場務實現義區級變點擊體廣場發陽藝術雙鳥車馬馬魚鳳鳴靈處貓貝飛鐵鍋鋸蟲號錶誰話說譯護讓認識語誤課證談講議記許設訪試詩詢該詳賣買財貨質費資賽贊趙車軍輕載輪輸辦這過還進遊運達選遞遠適遲遺邊鄉鄭醜醫釋針鈴鉛銅鋒錢錯鍵鎖鏡長門閃閉開閒閱闆隊陰陳陸險隨隱隸雖雞雜難雲電霧靜響頁頂項順須預領頻題額顏願類顧風颱飄飛飯飲養餘館首馬駕騎驗驚體髮鬆鬥鬧魚鮮鳥鴨鷹麗麥黃點黨齊齒龍龜鏈總編別動諜眾衆視觀報導員聲製佈攝圓夢戀惡爭繪鐘氣裡裏麼"
        val s = "这个们来时会说对后还与为从当开关门问间点头电视剧集战无声国际爱传说龙斗魔兽险风云剑侠学园灭鬼刃进击巨东银魂猎人转生异世界将军软体体验岁号录调网络线听读写书画戏剧场务实现义区级变点击体广场发阳艺术双鸟车马马鱼凤鸣灵处猫贝飞铁锅锯虫号表谁话说译护让认识语误课证谈讲议记许设访试诗询该详卖买财货质费资赛赞赵车军轻载轮输办这过还进游运达选递远适迟遗边乡郑丑医释针铃铅铜锋钱错键锁镜长门闪闭开闲阅板队阴陈陆险随隐隶虽鸡杂难云电雾静响页顶项顺须预领频题额颜愿类顾风台飘飞饭饮养余馆首马驾骑验惊体发松斗闹鱼鲜鸟鸭鹰丽麦黄点党齐齿龙龟链总编别动谍众众视观报导员声制布摄圆梦恋恶争绘钟气里里么"
        val n = minOf(t.length, s.length)
        (0 until n).associate { t[it] to s[it] }
    }

    private val CnDigits = mapOf('一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9, '十' to 10)

    private fun cnNumber(text: String): Int? {
        text.toIntOrNull()?.let { return it }
        if (text.isEmpty()) return null
        if (text == "十") return 10
        if (text.length == 2 && text[0] == '十') return CnDigits[text[1]]?.let { 10 + it }
        if (text.length == 2 && text[1] == '十') return CnDigits[text[0]]?.let { it * 10 }
        if (text.length == 3 && text[1] == '十') return CnDigits[text[0]]?.let { a -> CnDigits[text[2]]?.let { b -> a * 10 + b } }
        return if (text.length == 1) CnDigits[text[0]] else null
    }

    fun toHalfWidth(text: String): String = buildString(text.length) {
        for (c in text) append(when (c) {
            '\u3000' -> ' '
            in '\uFF01'..'\uFF5E' -> (c.code - 0xFEE0).toChar()
            else -> c
        })
    }

    // beta 10：先走 OpenCC 单字表（懒加载），再用内置常用字表兜底（字表缺失时仍可用）。
    fun toSimplified(text: String): String = buildString(text.length) { for (c in TextMatch.toSimplified(text)) append(T2S[c] ?: c) }

    private val Noise = Regex("[\\[【（(][^\\]】）)]*[\\]】）)]")
    private val SeasonCn = Regex("第\\s*([0-9一二两三四五六七八九十]+)\\s*[季部]")
    private val SeasonEn = Regex("(?i)(?:season\\s*|\\bs)0*([0-9]{1,2})\\b")
    private val Punct = Regex("[\\s\\p{Punct}·・：:！!？?，,。、～~—–\\-_《》「」『』“”‘’]+")

    private val SeasonOrd = Regex("(?i)\\b([0-9]{1,2})(?:st|nd|rd|th)\\s*season\\b")
    private val SeasonRoman = Regex("(?<=[\\p{IsHan}\\s])(ii|iii|iv|vi)$")
    private val Roman = mapOf("ii" to 2, "iii" to 3, "iv" to 4, "v" to 5, "vi" to 6)
    private val SeasonTail = Regex("(\\p{IsHan})\\s*([2-9])$")

    /** 编辑距离（按字）。 */
    internal fun editDistance(a: String, b: String): Int {
        val prev = IntArray(b.length + 1) { it }; val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            System.arraycopy(cur, 0, prev, 0, cur.size)
        }
        return prev[b.length]
    }

    /**
     * beta 10 模糊同名（纯本地）：归一化后相等 → 1；季号不同 → 0；否则片名主体按「缩写是对方的子序列」（黑五叶草 ⊂ 黑色五叶草）
     * 或编辑距离给分（0..1）。
     */
    fun fuzzy(a: String, b: String): Double {
        val x = normalize(a); val y = normalize(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        // 拼音首字母（「hswyc」↔「黑色五叶草」）。
        if (x.all { it in 'a'..'z' } && x.length >= 2 && y.any { it.code in 0x4E00..0x9FA5 } && TextMatch.initials(y) == x) return 0.8
        if (y.all { it in 'a'..'z' } && y.length >= 2 && x.any { it.code in 0x4E00..0x9FA5 } && TextMatch.initials(x) == y) return 0.8
        val sx = Regex("s([0-9]+)$").find(x)?.groupValues?.get(1); val sy = Regex("s([0-9]+)$").find(y)?.groupValues?.get(1)
        if (sx != sy) return 0.0
        val bx = if (sx != null) x.removeSuffix("s$sx") else x; val by = if (sy != null) y.removeSuffix("s$sy") else y
        val (short, long) = if (bx.length <= by.length) bx to by else by to bx
        var i = 0
        for (c in long) if (i < short.length && short[i] == c) i++
        val subseq = if (i == short.length && short.length >= 2) 0.85 * short.length / long.length + 0.1 else 0.0
        val dist = 1.0 - editDistance(bx, by).toDouble() / maxOf(bx.length, by.length)
        return maxOf(subseq, dist)
    }

    /**
     * beta 10 搜索纠错：用户原词之外的本地候选（只在原词某个源搜不到时补搜，结果排在原词结果之后）。
     * 繁→简、全角→半角、去掉季号后缀（「第二季」「S2」「2」）、去掉括号注释。最多 2 个，不含原词。
     */
    fun searchVariants(keyword: String): List<String> {
        val k = keyword.trim()
        val out = LinkedHashSet<String>()
        val simple = toSimplified(toHalfWidth(k)).trim()
        if (simple != k) out += simple
        var base = simple.replace(Noise, " ")
        base = base.replace(SeasonCn, " ").replace(SeasonEn, " ").replace(SeasonOrd, " ")
        base = base.replace(Regex("(\\p{IsHan})\\s*[2-9]$"), "$1").replace(Regex("\\s+(ii|iii|iv|II|III|IV)$"), "").trim()
        if (base.length >= 2 && base != k) out += base
        out.remove(k)
        return out.take(2)
    }

    /** 归一化片名（季号统一成后缀 sN；第一季视为无季号）。 */
    fun normalize(title: String): String {
        var t = toSimplified(toHalfWidth(title)).lowercase()
        t = t.replace(Noise, " ")
        var season: Int? = null
        SeasonCn.find(t)?.let { m -> season = cnNumber(m.groupValues[1]); t = t.removeRange(m.range) }
        if (season == null) SeasonEn.find(t)?.let { m -> season = m.groupValues[1].toIntOrNull(); t = t.removeRange(m.range) }
        // beta 10 换源对集：「2nd Season」「II / III」「…篇 续」末尾的季号，以及「中文片名 + 末尾单个数字」（黑五叶草2）。
        if (season == null) SeasonOrd.find(t)?.let { m -> season = m.groupValues[1].toIntOrNull(); t = t.removeRange(m.range) }
        if (season == null) SeasonRoman.find(t.trimEnd())?.let { m -> season = Roman[m.groupValues[1]]; t = t.trimEnd().removeRange(m.range) }
        if (season == null) SeasonTail.find(t.trimEnd())?.let { m -> season = m.groupValues[2].toIntOrNull(); t = t.trimEnd().substring(0, m.range.first + m.groupValues[1].length) }
        t = t.replace(Punct, "")
        val s = season
        return if (s != null && s > 1) "${t}s$s" else t
    }

    fun yearOf(year: String): String = Regex("(19|20)\\d{2}").find(year)?.value.orEmpty()

    /** 两条是不是同一部作品。 */
    fun same(titleA: String, yearA: String, titleB: String, yearB: String): Boolean {
        val a = normalize(titleA); val b = normalize(titleB)
        if (a.isEmpty() || a != b) return false
        val ya = yearOf(yearA); val yb = yearOf(yearB)
        return ya.isEmpty() || yb.isEmpty() || ya == yb
    }

    /**
     * 合并：按出现顺序，每部作品一组（组内第一条为主），组内同一源的重复条目只留一条。
     * [title] / [year] / [sourceId] / [itemId] 取各字段。
     */
    fun <T> group(items: List<T>, title: (T) -> String, year: (T) -> String, sourceId: (T) -> String, itemId: (T) -> String): List<List<T>> {
        val groups = ArrayList<MutableList<T>>()
        val byName = HashMap<String, MutableList<MutableList<T>>>()
        for (item in items) {
            val key = normalize(title(item))
            if (key.isEmpty()) { groups += mutableListOf(item); continue }
            val candidates = byName.getOrPut(key) { mutableListOf() }
            val y = yearOf(year(item))
            val hit = candidates.firstOrNull { g -> g.all { other -> val oy = yearOf(year(other)); y.isEmpty() || oy.isEmpty() || oy == y } }
            if (hit == null) {
                val g = mutableListOf(item)
                candidates += g; groups += g
            } else if (hit.none { sourceId(it) == sourceId(item) && itemId(it) == itemId(item) }) {
                // 同源同 id 去重；同源不同 id（同一站重复收录）也只留第一条。
                if (hit.none { sourceId(it) == sourceId(item) }) hit += item
            }
        }
        return groups
    }
}
