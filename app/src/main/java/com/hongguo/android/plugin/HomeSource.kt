package com.hongguo.android.plugin

/*
 * d11「不要把这几个源的首页分成好几个页面」：只有一个首页，显示「当前主页源」的内容（照 CapyPlayer 录屏 21/214c9441…：
 * 左上角源胶囊 → 「页面管理」底部面板 → 资源列表里点一行，首页原地换成那个源）。
 * 主页源 = 短剧，或某个影视接口 / 某条动漫规则（d11 删掉了电视直播模式）；影视接口与动漫规则含首次启动导入的内置精选源。
 * 这里只放纯数据与纯函数（便于单测）；持久化在 [PluginRepository]，界面在 HomeSourceUi.kt。
 */

enum class HomeSourceKind(val label: String) {
    DRAMA("短剧"), VOD("影视"), ANIME("动漫"),
    /** d16 页面管理「推荐」；d18 起只有一个（id = "all"），Bangumi / 豆瓣 / TVmaze 是它内部的数据来源。 */
    RECOMMEND("推荐");
}

data class HomeSource(val kind: HomeSourceKind, val id: String = "") {
    fun encode(): String = if (kind == HomeSourceKind.DRAMA) "drama" else "${kind.name.lowercase()}:$id"

    /** 首页 / 发现 / 搜索按哪种内容路由（沿用 d7 的 ContentMode 路由，不再有「混合」）。 */
    val mode: ContentMode
        get() = when (kind) {
            HomeSourceKind.DRAMA -> ContentMode.DRAMA
            HomeSourceKind.VOD -> ContentMode.VOD
            HomeSourceKind.ANIME -> ContentMode.ANIME
            HomeSourceKind.RECOMMEND -> ContentMode.VOD
        }

    companion object {
        val Drama = HomeSource(HomeSourceKind.DRAMA)

        fun decode(value: String?): HomeSource? {
            if (value.isNullOrBlank()) return null
            if (value == "drama") return Drama
            val kind = HomeSourceKind.entries.firstOrNull { it.name.lowercase() == value.substringBefore(':') } ?: return null
            if (kind == HomeSourceKind.DRAMA) return Drama
            return HomeSource(kind, value.substringAfter(':', ""))
        }

        /** 老版本（d7–d10）的「内容模式」+「默认启动页」迁移成主页源。 */
        fun fromLegacy(mode: ContentMode, startPage: String?): HomeSource = when (mode) {
            ContentMode.VOD -> HomeSource(HomeSourceKind.VOD)
            ContentMode.ANIME -> HomeSource(HomeSourceKind.ANIME)
            ContentMode.DRAMA -> Drama
            ContentMode.MIXED -> when (startPage) {
                "vod" -> HomeSource(HomeSourceKind.VOD)
                "anime" -> HomeSource(HomeSourceKind.ANIME)
                else -> Drama
            }
        }
    }
}

/** 「页面管理 → 资源」里的一行。 */
data class HomeSourceEntry(val source: HomeSource, val name: String, val lastVisit: Long, val defaultName: String = name) {
    val typeLabel: String get() = if (source.kind == HomeSourceKind.RECOMMEND) recommendProvider(source.id)?.typeLabel ?: source.kind.label
        else source.kind.label
}

/** 资源列表：短剧在最前，然后用户添加的影视接口、动漫规则（各按添加顺序；关掉的不列）。 */
fun homeSourceEntries(
    vodSites: List<VodSite>,
    rules: List<InstalledRule>,
    visits: Map<String, Long>,
): List<HomeSourceEntry> {
    fun entry(source: HomeSource, name: String) = HomeSourceEntry(source, name, visits[source.encode()] ?: 0L)
    return buildList {
        add(entry(HomeSource.Drama, "短剧"))
        // d16：聚合资源显示为一行；它包含的接口不再单独列出。
        val inAggregate = vodSites.filter { it.enabled && it.isAggregate }.flatMap { it.members }.toSet()
        vodSites.filter { it.enabled && it.id !in inAggregate }.forEach { add(entry(HomeSource(HomeSourceKind.VOD, it.id), it.name)) }
        rules.filter { it.enabled }.forEach { add(entry(HomeSource(HomeSourceKind.ANIME, it.rule.name), it.rule.name)) }
    }
}

/** d18：「推荐」只有一个入口（Bangumi / 豆瓣 / TVmaze 是它内部的数据来源，不再单独列出）。 */
val RecommendHomeSource = HomeSource(HomeSourceKind.RECOMMEND, AllRecommend.id)

@Suppress("UNUSED_PARAMETER")
fun recommendEntries(blocked: Set<String>, visits: Map<String, Long>): List<HomeSourceEntry> =
    listOf(HomeSourceEntry(RecommendHomeSource, AllRecommend.name, visits[RecommendHomeSource.encode()] ?: 0L))

/**
 * 当前主页源对应资源列表里的哪一行：id 精确匹配优先；老版本迁移来的空 id 或源已删除 / 关闭时，取同类型第一个；
 * 同类型一个都没有时退回短剧。资源列表还没读完（只有短剧一行）时原样返回，不误退回短剧。
 */
fun resolveHomeSource(current: HomeSource, entries: List<HomeSourceEntry>, loaded: Boolean): HomeSource {
    if (current.kind == HomeSourceKind.DRAMA) return current
    // d18：老版本存下的「推荐 · Bangumi / 豆瓣 / TVmaze」统一落到唯一的「推荐」。
    if (current.kind == HomeSourceKind.RECOMMEND) return RecommendHomeSource
    entries.firstOrNull { it.source == current }?.let { return it.source }
    if (!loaded) return current
    return entries.firstOrNull { it.source.kind == current.kind }?.source ?: HomeSource.Drama
}

/** 「最近访问」文案（CapyPlayer「主线路 · 4 小时前」）。 */
fun formatLastVisit(lastVisit: Long, now: Long): String {
    if (lastVisit <= 0L) return "从未访问"
    val minutes = ((now - lastVisit).coerceAtLeast(0L)) / 60_000L
    return when {
        minutes < 1 -> "刚刚访问"
        minutes < 60 -> "$minutes 分钟前"
        minutes < 60 * 24 -> "${minutes / 60} 小时前"
        else -> "${minutes / (60 * 24)} 天前"
    }
}

/**
 * d20（用户 beta 7 真机「进入软件要默认推荐页」）：还没做过这次默认切换（新装 / 从 beta 7 及更早升级）就用「推荐」，
 * 做过以后用存下的（用户在页面管理里手动换过就尊重他的选择）。纯函数。
 */
fun startupHomeSource(stored: HomeSource, defaultedToRecommend: Boolean): HomeSource =
    if (defaultedToRecommend) stored else RecommendHomeSource
