package com.hongguo.android.plugin

/**
 * sync17-d7：插件视频源（电视 M3U 直播、动漫 Kazumi 规则）的数据模型。
 * 与红果的 DramaCard / Episode 完全分开：红果接口与数据路径不受影响。
 * App 不内置任何规则或直播源，全部由用户自己在「源管理」里添加。
 */

/** 内容模式：决定首页 / 发现 / 搜索显示什么。短剧 = 原样（默认）。 */
enum class ContentMode(val label: String) {
    DRAMA("短剧"),
    /** d8：影视（用户自己添加的苹果CMS / TVBox 站点）。持久化按 name，调整顺序不影响已存设置。 */
    VOD("影视"),
    ANIME("动漫"),
    TV("电视"),
    MIXED("混合");

    /** 首页 / 发现是否仍是红果短剧内容。 */
    val showsDrama: Boolean get() = this == DRAMA || this == MIXED

    companion object {
        fun parse(value: String?): ContentMode = entries.firstOrNull { it.name == value } ?: DRAMA
    }
}

// ---------------- 电视（M3U） ----------------

data class M3uChannel(
    val name: String,
    val url: String,
    val tvgId: String = "",
    val tvgName: String = "",
    val logo: String = "",
    val group: String = "",
    /** #EXTVLCOPT:http-user-agent / http-referrer（常见于 M3U，播放时作请求头）。 */
    val userAgent: String = "",
    val referer: String = "",
) {
    /** 频道唯一键：同一播放列表里按流地址区分。 */
    val key: String get() = url
}

data class M3uParseResult(
    val channels: List<M3uChannel>,
    /** #EXTM3U 头里的 url-tvg / x-tvg-url（XMLTV 节目单）。 */
    val epgUrl: String = "",
)

data class Playlist(
    val id: String,
    val name: String,
    /** 空 = 用户粘贴的文本（内容存本地文件）。 */
    val url: String,
    val epgUrl: String = "",
    val channelCount: Int = 0,
    val updatedAt: Long = 0L,
)

/** 带所属播放列表的频道（列表、收藏、最近观看都用它）。 */
data class TvChannelRef(val playlistId: String, val channel: M3uChannel) {
    val id: String get() = "$playlistId|${channel.url}"
}

data class EpgProgramme(val title: String, val startMs: Long, val stopMs: Long)

data class EpgNowNext(val now: EpgProgramme?, val next: EpgProgramme?)

// ---------------- 动漫（Kazumi 规则） ----------------

data class AntiCrawlerConfig(
    val enabled: Boolean = false,
    val captchaType: Int = 1,
    val captchaDetectType: Int = 1,
    val captchaDetectValue: String = "",
    val raw: String = "{}",
)

/** Kazumi 规则（api 10 字段子集；未识别字段原样保存在 [rawJson]，导出 / 升级不丢）。 */
data class KazumiRule(
    val api: String,
    val type: String,
    val name: String,
    val version: String,
    val muliSources: Boolean,
    val useWebview: Boolean,
    val useNativePlayer: Boolean,
    val usePost: Boolean,
    val useLegacyParser: Boolean,
    val adBlocker: Boolean,
    val userAgent: String,
    val baseUrl: String,
    val searchUrl: String,
    val searchList: String,
    val searchName: String,
    val searchResult: String,
    val chapterRoads: String,
    val chapterResult: String,
    val referer: String,
    val searchMode: String,
    val chapterMode: String,
    val antiCrawler: AntiCrawlerConfig,
    val rawJson: String,
) {
    /** 本引擎只实现 Kazumi 的 XPath 模式；api 模式的规则导入后标为不支持。 */
    val supported: Boolean get() = searchMode.ifBlank { "xpath" } == "xpath" && chapterMode.ifBlank { "xpath" } == "xpath"
}

data class InstalledRule(
    val rule: KazumiRule,
    val enabled: Boolean = true,
    /** 来自哪个规则仓库（index.json 地址）；手动导入为空。 */
    val repoUrl: String = "",
    /** 单条规则的来源地址（URL 导入时）；粘贴导入为空。 */
    val sourceUrl: String = "",
    val installedAt: Long = 0L,
)

/** 规则仓库 index.json 里的一条（Kazumi 仓库格式：name / version / useNativePlayer / author / lastUpdate）。 */
data class RepoRuleEntry(
    val name: String,
    val version: String,
    val author: String = "",
    val lastUpdate: Long = 0L,
    val antiCrawlerEnabled: Boolean = false,
)

data class RuleRepo(
    val indexUrl: String,
    val entries: List<RepoRuleEntry> = emptyList(),
    val lastChecked: Long = 0L,
)

data class AnimeSearchItem(val ruleName: String, val name: String, val src: String)

data class AnimeRoad(val name: String, val episodes: List<AnimeEpisode>)

data class AnimeEpisode(val name: String, val url: String)

/** 动漫观看记录（独立存储，id 以 kazumi: 开头，不与红果剧集 id 冲突）。 */
data class AnimeHistoryEntry(
    val ruleName: String,
    val title: String,
    val src: String,
    val road: Int,
    val episode: Int,
    val episodeName: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
) {
    val id: String get() = animeHistoryId(ruleName, src)
}

fun animeHistoryId(ruleName: String, src: String): String = "kazumi:$ruleName:$src"
