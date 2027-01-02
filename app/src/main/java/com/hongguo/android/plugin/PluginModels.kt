package com.hongguo.android.plugin

/**
 * sync17-d7：插件视频源（动漫 Kazumi 规则；d8 起还有影视接口）的数据模型。d11 删掉了电视（M3U 直播）模式。
 * 与红果的 DramaCard / Episode 完全分开：红果接口与数据路径不受影响。
 * 首次启动会导入 assets/builtin_sources 里的内置精选源（内置 Kazumi 规则仓库快照与实测通过的 XPath 规则），
 * 也可在「源管理」里自行添加更多规则。
 */

/** 内容模式：决定首页 / 发现 / 搜索显示什么。短剧 = 原样（默认）。 */
enum class ContentMode(val label: String) {
    DRAMA("短剧"),
    /** d8：影视（用户自己添加的苹果CMS / TVBox 站点）。持久化按 name，调整顺序不影响已存设置。 */
    VOD("影视"),
    ANIME("动漫"),
    MIXED("混合");

    /** 首页 / 发现是否仍是红果短剧内容。 */
    val showsDrama: Boolean get() = this == DRAMA || this == MIXED

    companion object {
        /** 老版本存的「TV」等已删除的模式解析为短剧。 */
        fun parse(value: String?): ContentMode = entries.firstOrNull { it.name == value } ?: DRAMA
    }
}

// ---------------- 动漫（Kazumi 规则） ----------------

data class AntiCrawlerConfig(
    val enabled: Boolean = false,
    val captchaType: Int = 1,
    val captchaDetectType: Int = 1,
    val captchaDetectValue: String = "",
    val raw: String = "{}",
)

/** API 搜索（searchMode = "api"）的请求配置：Kazumi 规则的 searchApiConfig.request。 */
data class SearchApiRequest(
    val method: String = "GET",
    val url: String = "",
    val headers: Map<String, String> = emptyMap(),
    /** 查询参数（保持规则 JSON 里的顺序）；值里的 @keyword 会被替换为 URL 编码后的关键词。 */
    val query: List<Pair<String, String>> = emptyList(),
    val bodyType: String = "none",
)

/** API 搜索配置（Kazumi searchApiConfig）：从 JSON 响应里按轻量 JSONPath 取列表 / 名称 / 结果 ID，再按模板拼详情地址。 */
data class SearchApiConfig(
    val request: SearchApiRequest = SearchApiRequest(),
    val listPath: String = "",
    val namePath: String = "",
    val sourcePath: String = "",
    val sourceTemplate: String = "",
    val coverPath: String = "",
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
    /** 规则要求直连源站（不走代理），如囧次元（拦海外 / 代理 IP）。 */
    val directConnection: Boolean = false,
    /** searchMode = "api" 时的搜索接口配置；XPath 规则为 null。 */
    val searchApi: SearchApiConfig? = null,
) {
    /**
     * 本引擎实现 Kazumi 的 XPath 模式、以及「API 搜索 + XPath 章节」的混合模式（如囧次元）。
     * 章节仍只支持 xpath；API 模式要求 searchApiConfig 的请求地址与取值路径齐全。
     */
    val supported: Boolean get() {
        if (chapterMode.ifBlank { "xpath" } != "xpath") return false
        return when (searchMode.ifBlank { "xpath" }) {
            "xpath" -> true
            "api" -> searchApi?.let {
                it.request.url.isNotBlank() && it.listPath.isNotBlank() && it.namePath.isNotBlank() && it.sourcePath.isNotBlank()
            } == true
            else -> false
        }
    }
}

data class InstalledRule(
    val rule: KazumiRule,
    val enabled: Boolean = true,
    /** 来自哪个规则仓库（index.json 地址）；手动导入为空。 */
    val repoUrl: String = "",
    /** 单条规则的来源地址（URL 导入时）；粘贴导入为空。 */
    val sourceUrl: String = "",
    val installedAt: Long = 0L,
    /** 是否由「内置精选」清单自动安装（清单升级时只替换这些规则，用户自己导入的绝不动）。 */
    val builtin: Boolean = false,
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

/** d16：[cover] = 规则搜索结果页上这一条自带的图片（规则写了 searchImg，或结果节点里有 <img>）；没有为空。 */
data class AnimeSearchItem(val ruleName: String, val name: String, val src: String, val cover: String = "")

data class AnimeRoad(val name: String, val episodes: List<AnimeEpisode>)

/** [cover] 只用于这一集的剧照，不能写入整部作品的海报。 */
data class AnimeEpisode(val name: String, val url: String, val cover: String = "")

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
