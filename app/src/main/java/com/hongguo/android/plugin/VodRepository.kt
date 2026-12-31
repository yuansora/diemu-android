package com.hongguo.android.plugin

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** 一行（分类）海报的加载状态。 */
data class VodRowState(val loading: Boolean = true, val items: List<VodItem> = emptyList(), val error: String? = null)

data class VodHomeUi(
    val siteId: String? = null,
    val categories: List<VodCategory> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    /** 分类 id（"" = 最近更新）→ 该行。 */
    val rows: Map<String, VodRowState> = emptyMap(),
)

data class VodCategoryUi(
    val category: VodCategory? = null,
    val items: List<VodItem> = emptyList(),
    val page: Int = 0,
    val pageCount: Int = 1,
    val loading: Boolean = false,
    val error: String? = null,
)

/** d18：推荐详情里某个影视接口的查找状态（[item] = 找到的同一部作品，读完选集后 roads 非空）。 */
data class VodLookupSource(val siteId: String, val siteName: String, val loading: Boolean = true, val item: VodItem? = null, val error: String? = null)
data class VodLookupUi(val query: String = "", val sources: List<VodLookupSource> = emptyList())

data class VodSearchUi(val query: String = "", val results: Map<String, VodRowState> = emptyMap())

/** d16：[sources] = 聚合里命中同一部作品的各接口条目（详情「播放源」可切换）；单接口时为空。 */
data class VodDetailUi(val item: VodItem? = null, val loading: Boolean = false, val error: String? = null, val road: Int = 0,
                       val sources: List<VodItem> = emptyList())

/** d16：一个多源配置（TVBox 单仓 / 多仓）导入时的候选站点；之后可在源管理里重新勾选。 */
data class VodConfig(val origin: String, val name: String, val candidates: List<SourceCandidate>, val notes: List<String> = emptyList())

/** d16：导入面板的数据：候选站点 + 默认 / 当前勾选 + 聚合开关。 */
data class ImportPlan(
    val origin: String,
    val name: String,
    val candidates: List<SourceCandidate>,
    val notes: List<String>,
    val selected: Set<String>,
    val aggregate: Boolean,
    val aggregateName: String,
    val existing: Boolean,
)

sealed class AddOutcome {
    data class Done(val message: String) : AddOutcome()
    data class Choose(val plan: ImportPlan) : AddOutcome()
}

data class VodPlayRequest(val item: VodItem, val roads: List<AnimeRoad>, val road: Int, val episode: Int, val resumeMs: Long = 0L,
    /** d19：见 AnimePlayRequest.token / pinned。 */
    val token: Long = System.nanoTime(), val pinned: Boolean = false)

/**
 * d8：「影视」内容模式的仓库（单例）。网络复用 [PluginRepository.http]（同一 Cookie / 超时设置），
 * 持久化在 files/plugins/vod_sites.json、vod_history.json，当前站点记在 plugin_sources 偏好里。
 * 首次启动会从 assets 导入内置精选影视站点（只收公开苹果CMS JSON 接口，无 jar 爬虫），
 * 之后只请求用户启用 / 自己添加的接口；内置站点可在「源管理」里单独开关或删除，删掉后不会自动恢复。
 */
class VodRepository private constructor(private val app: Context) {
    private val plugin = PluginRepository.get(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dir = File(app.filesDir, "plugins").apply { mkdirs() }
    private val prefs = app.getSharedPreferences("plugin_sources", Context.MODE_PRIVATE)
    private val writeLock = Mutex()

    /** 番剧元数据（Bangumi）；动漫页面也用它。 */
    val bangumi = BangumiClient(plugin.http)

    /** d16：「推荐」组（Bangumi / 豆瓣 / TVmaze）。 */
    val recommend = RecommendRepository(plugin.http)

    private val _sites = MutableStateFlow<List<VodSite>>(emptyList())
    val sites: StateFlow<List<VodSite>> = _sites.asStateFlow()
    private val _history = MutableStateFlow<List<VodHistoryEntry>>(emptyList())
    val history: StateFlow<List<VodHistoryEntry>> = _history.asStateFlow()
    private val _home = MutableStateFlow(VodHomeUi())
    val home: StateFlow<VodHomeUi> = _home.asStateFlow()
    private val _category = MutableStateFlow(VodCategoryUi())
    val category: StateFlow<VodCategoryUi> = _category.asStateFlow()
    private val _search = MutableStateFlow(VodSearchUi())
    val search: StateFlow<VodSearchUi> = _search.asStateFlow()
    private val _detail = MutableStateFlow(VodDetailUi())
    val detail: StateFlow<VodDetailUi> = _detail.asStateFlow()
    private val _play = MutableStateFlow<VodPlayRequest?>(null)
    val play: StateFlow<VodPlayRequest?> = _play.asStateFlow()
    private val _configs = MutableStateFlow<List<VodConfig>>(emptyList())
    /** d16：导入过的多源配置（源管理里「重新选择」用）。 */
    val configs: StateFlow<List<VodConfig>> = _configs.asStateFlow()
    /** d16：聚合去重后的主条目 key → 同一作品在各接口的条目（详情「播放源」）。 */
    private val alternates = java.util.concurrent.ConcurrentHashMap<String, List<VodItem>>()
    /** d16：聚合资源 id → 分类名 → (接口 id → 该接口的分类 id)。 */
    private val aggClasses = java.util.concurrent.ConcurrentHashMap<String, Map<String, Map<String, String>>>()
    private var categoryRaw: List<VodItem> = emptyList()
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private var homeJob: Job? = null
    private var categoryJob: Job? = null
    private var searchJobs: List<Job> = emptyList()
    private var lookupJobs: List<Job> = emptyList()
    private val _lookup = MutableStateFlow(VodLookupUi())
    /** d18：推荐详情的「在我的源里查找」结果（与搜索页状态分开）。 */
    val lookup: StateFlow<VodLookupUi> = _lookup.asStateFlow()
    private var detailJob: Job? = null

    init {
        scope.launch {
            load()
            _loaded.value = true
            importBuiltinsIfNeeded()
        }
    }

    /**
     * 首启导入内置精选影视站点：只在从未导入过（builtin_vod_version）且用户没有任何已存站点时写入，
     * 跳过网络体检（内置清单已预先筛选并实测过）。导入后记下版本号，用户之后删掉也不会再自动加回来。
     */
    private suspend fun importBuiltinsIfNeeded() {
        val manifest = BuiltinSources.readManifest(app) ?: return
        val stored = prefs.getInt(BuiltinSources.KEY_VOD_VERSION, 0)
        if (!BuiltinSources.shouldImport(stored, manifest.version)) return
        val added = BuiltinSources.vodSitesToImport(manifest, stored, _sites.value.size, System.currentTimeMillis()) { idOf(it) }
        if (added.isNotEmpty()) {
            _sites.update { list ->
                val have = list.map { it.id }.toSet()
                list + added.filter { it.id !in have }
            }
            persistSites()
        }
        prefs.edit().putInt(BuiltinSources.KEY_VOD_VERSION, manifest.version).apply()
    }

    fun siteOf(id: String?): VodSite? = _sites.value.firstOrNull { it.id == id }

    /** 首页用的站点：用户选过的，否则第一个启用的。 */
    fun currentSite(): VodSite? {
        val enabled = _sites.value.filter { it.enabled }
        return enabled.firstOrNull { it.id == prefs.getString(KEY_SITE, null) } ?: enabled.firstOrNull()
    }

    fun selectSite(id: String) {
        prefs.edit().putString(KEY_SITE, id).apply()
        loadHome(force = true)
    }

    // ---------------- 源管理 ----------------

    /**
     * 添加：输入可以是苹果CMS 接口地址（JSON / XML）、TVBox 配置地址（单仓 / 多仓），或粘贴的配置（可带注释、Base64、图片包装）。
     * d16：配置里有站点时不再直接全部导入，而是返回 [AddOutcome.Choose]，由用户勾选（默认全选可用的），可合成一个聚合资源。
     */
    suspend fun addSource(input: String, name: String): Result<AddOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = input.trim()
            require(trimmed.isNotEmpty()) { "请填写接口地址或粘贴配置" }
            val isUrl = trimmed.lines().size == 1 && (trimmed.startsWith("http://") || trimmed.startsWith("https://"))
            val now = System.currentTimeMillis()
            val text = if (isUrl) try { plugin.fetchText(trimmed, emptyMap()) } catch (e: Exception) {
                throw IllegalArgumentException("地址读取失败（${e.message ?: "网络错误"}）")
            } else trimmed
            val origin = if (isUrl) trimmed else "paste:" + idOf(trimmed)
            // d16：先按结构判别格式（不让某个解析器的内部报错直接给用户看）。
            val detected = SourceImport.detect(text)
            when {
                detected == SourceFormat.TVBOX_SITES || detected == SourceFormat.TVBOX_MULTI ->
                    return@runCatching AddOutcome.Choose(buildPlan(origin, name, text))
                detected.isRule -> throw IllegalArgumentException("这是 Kazumi 动漫规则，请在「动漫规则 → 导入规则」里导入")
                detected == SourceFormat.ENCRYPTED -> throw IllegalArgumentException("这是加密的配置（需要密钥），暂不支持")
                !isUrl && !detected.isVod -> throw IllegalArgumentException("无法识别的配置格式：请粘贴 TVBox 配置，或填写苹果CMS 接口 / 配置地址")
                !isUrl -> throw IllegalArgumentException("粘贴的是接口返回的数据，请改填这个接口的地址")
            }
            // 当作苹果CMS 接口：JSON 或 XML，能解析出分类或列表才算有效。
            var format = if (SourceImport.isXml(text)) VodFormat.XML else VodFormat.JSON
            val ok = runCatching { parseClassesAuto(text) }.getOrNull() != null || runCatching { parsePageAuto(text, "") }.getOrNull() != null
            if (!ok) {
                val retry = try { plugin.fetchText(VodParser.listUrl(trimmed), emptyMap()) } catch (e: Exception) {
                    throw IllegalArgumentException("接口没有返回苹果CMS 数据（${e.message ?: "网络错误"}）")
                }
                format = if (SourceImport.isXml(retry)) VodFormat.XML else VodFormat.JSON
                runCatching { parseClassesAuto(retry) }.getOrElse {
                    val head = retry.trimStart().take(15).lowercase()
                    throw IllegalArgumentException(when {
                        head.startsWith("<!doctype") || head.startsWith("<html") -> "地址返回的是网页，不是苹果CMS 接口或配置"
                        else -> "无法识别：既不是苹果CMS JSON / XML 接口，也不是 TVBox 配置"
                    })
                }
            }
            val site = VodSite(idOf(trimmed), name.trim().ifEmpty { hostOf(trimmed) }, trimmed, "", true, now, format)
            _sites.update { list -> if (list.any { it.api == site.api }) list else list + site }
            persistSites()
            loadHome(force = true)
            AddOutcome.Done("已添加「${site.name}」" + if (format == VodFormat.XML) "（XML 接口）" else "")
        }
    }

    /** 解出配置里的候选站点；多仓配置并发拉各仓库（单个仓库失败记一条说明，不影响其他）。 */
    private suspend fun buildPlan(origin: String, name: String, text: String): ImportPlan {
        val decoded = SourceImport.decodeConfig(text, baseUrl = if (origin.startsWith("http")) origin else "")
        val notes = ArrayList<String>()
        val candidates = when (decoded) {
            is DecodedConfig.Sites -> decoded.candidates
            is DecodedConfig.Repos -> coroutineScope {
                decoded.repos.map { (repoName, url) ->
                    async {
                        try {
                            val body = withTimeout(20_000) { runInterruptible { plugin.fetchText(url, emptyMap()) } }
                            when (val inner = SourceImport.decodeConfig(body, repoName, url)) {
                                is DecodedConfig.Sites -> inner.candidates
                                is DecodedConfig.Repos -> { synchronized(notes) { notes += "仓库「$repoName」又是多仓配置，未展开" }; emptyList() }
                            }
                        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                            synchronized(notes) { notes += "仓库「$repoName」读取超时" }; emptyList()
                        } catch (e: CancellationException) { throw e } catch (e: Exception) {
                            synchronized(notes) { notes += "仓库「$repoName」读取失败：${e.message ?: "未知错误"}" }; emptyList()
                        }
                    }
                }.awaitAll().flatten().distinctBy { it.api to it.type }
            }
        }
        if (candidates.isEmpty()) throw IllegalArgumentException(
            if (notes.isNotEmpty()) "没有读到任何站点：" + notes.joinToString("；") else "配置里没有站点")
        val existing = _configs.value.firstOrNull { it.origin == origin }
        val have = _sites.value.filter { it.origin == origin && !it.isAggregate }.map { it.api }.toSet()
        val agg = _sites.value.firstOrNull { it.id == aggregateIdOf(origin) }
        val configName = name.trim().ifEmpty { existing?.name ?: if (origin.startsWith("http")) hostOf(origin) else "粘贴的配置" }
        return ImportPlan(
            origin = origin,
            name = configName,
            candidates = candidates,
            notes = notes,
            selected = if (existing != null) have else candidates.filter { it.supported }.map { it.api }.toSet(),
            aggregate = agg != null,
            aggregateName = agg?.name ?: configName,
            existing = existing != null,
        )
    }

    /** 源管理里重新勾选：用导入时记下的候选列表。 */
    fun reopenPlan(origin: String): ImportPlan? {
        val config = _configs.value.firstOrNull { it.origin == origin } ?: return null
        val agg = _sites.value.firstOrNull { it.id == aggregateIdOf(origin) }
        return ImportPlan(origin, config.name, config.candidates, config.notes,
            _sites.value.filter { it.origin == origin && !it.isAggregate }.map { it.api }.toSet(), agg != null, agg?.name ?: config.name, true)
    }

    /** 按勾选结果落地：新增勾上的、移除取消勾选的；聚合开关打开时把勾选的接口合成一个资源。 */
    suspend fun applyImport(plan: ImportPlan, selected: Set<String>, aggregate: Boolean, aggregateName: String): String = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val chosen = plan.candidates.filter { it.supported && it.api in selected }
        val aggId = aggregateIdOf(plan.origin)
        val before = _sites.value
        val kept = before.filterNot { (it.origin == plan.origin && !it.isAggregate && it.api !in selected) || it.id == aggId }
        val existingApis = kept.map { it.api }.toSet()
        val added = chosen.filter { it.api !in existingApis }.map {
            VodSite(idOf(it.api), it.name, it.api, plan.origin, true, now, it.format,
                spiderKey = it.spiderKey, spiderApi = it.spiderApi, ext = it.ext, jar = it.jar, searchable = it.searchable)
        }
        var next = kept + added
        val memberIds = chosen.map { c -> next.first { it.api == c.api }.id }
        if (aggregate && memberIds.isNotEmpty()) {
            val oldAgg = before.firstOrNull { it.id == aggId }
            next = next + VodSite(aggId, aggregateName.trim().ifEmpty { plan.name }, "", plan.origin, true, oldAgg?.addedAt ?: now, members = memberIds)
        }
        _sites.value = next
        _configs.update { list -> list.filterNot { it.origin == plan.origin } + VodConfig(plan.origin, plan.name, plan.candidates, plan.notes) }
        persistSites(); persistConfigs()
        loadHome(force = true)
        // d19：新加的站点后台体检，确定不能用的移除；配置里不支持的类型也计入移除并说明（只在首次导入时）。
        val unsupported = if (plan.existing) emptyList() else plan.candidates.filter { !it.supported }.map { HealthLine(it.name, it.unsupported ?: "暂不支持") }
        if (added.isNotEmpty() || unsupported.isNotEmpty()) scope.launch { healthCheck(added, unsupported) }
        val removed = before.count { it.origin == plan.origin && !it.isAggregate && it.api !in selected }
        val aggName = aggregateName.trim().ifEmpty { plan.name }
        buildString {
            append(if (aggregate && memberIds.isNotEmpty()) "已合成聚合资源「$aggName」（${memberIds.size} 个接口）" else "已启用 ${chosen.size} 个站点")
            if (plan.existing && added.isNotEmpty()) append("，新增 ${added.size} 个")
            if (plan.existing && removed > 0) append("，移除 $removed 个")
        }
    }

    /** d19：体检这次新加的站点；确定不能用的从站点和聚合里移除，结果交给源管理页弹出告知。 */
    private suspend fun healthCheck(added: List<VodSite>, unsupported: List<HealthLine>) {
        val verdicts = SourceHealth.run(added) { site ->
            if (site.isSpider) SourceHealth.checkSpider(app, site) else SourceHealth.checkVod(plugin.http, site)
        }
        val dead = added.zip(verdicts).filter { it.second is Health.Dead }
        val flaky = added.zip(verdicts).filter { it.second is Health.Flaky }
        if (dead.isNotEmpty()) {
            val ids = dead.map { it.first.id }.toSet()
            _sites.update { list -> list.filterNot { it.id in ids }.map { s ->
                if (s.isAggregate) s.copy(members = s.members.filterNot { it in ids }) else s } }
            persistSites()
            loadHome(force = true)
        }
        SourceHealth.publish(HealthReport(
            imported = added.size - dead.size,
            removed = unsupported + dead.map { HealthLine(it.first.name, (it.second as Health.Dead).reason) },
            flaky = flaky.map { HealthLine(it.first.name, (it.second as Health.Flaky).reason) },
        ))
    }

    private fun aggregateIdOf(origin: String) = "agg_" + idOf("agg#$origin")

    /** 聚合资源包含的（仍存在的）接口。 */
    fun membersOf(site: VodSite): List<VodSite> = if (!site.isAggregate) listOf(site) else site.members.mapNotNull { id -> _sites.value.firstOrNull { it.id == id } }

    /** 一个主页源（接口或聚合）实际覆盖的接口 id。 */
    fun scopeIds(siteId: String): Set<String> = siteOf(siteId)?.let { s -> membersOf(s).map { it.id }.toSet() + s.id } ?: setOf(siteId)

    private fun parseClassesAuto(text: String): List<VodCategory> =
        if (SourceImport.isXml(text)) VodXmlParser.parseClasses(text) else VodParser.parseClasses(text)

    private fun parsePageAuto(text: String, siteId: String): VodPage =
        if (SourceImport.isXml(text)) VodXmlParser.parsePage(text, siteId) else VodParser.parsePage(text, siteId)

    private fun xml(site: VodSite) = site.format == VodFormat.XML
    private fun pageUrl(site: VodSite, typeId: String, page: Int) = if (xml(site)) {
        if (typeId.isEmpty()) VodParser.url(site.api, "ac" to "videolist", "pg" to page.toString())
        else VodParser.url(site.api, "ac" to "videolist", "t" to typeId, "pg" to page.toString())
    } else VodParser.categoryUrl(site.api, typeId, page)
    private fun searchUrlOf(site: VodSite, keyword: String) =
        if (xml(site)) VodParser.url(site.api, "ac" to "videolist", "wd" to keyword, "pg" to "1") else VodParser.searchUrl(site.api, keyword)
    private fun detailUrlOf(site: VodSite, id: String) =
        if (xml(site)) VodParser.url(site.api, "ac" to "videolist", "ids" to id) else VodParser.detailUrl(site.api, id)

    private suspend fun fetchPage(site: VodSite, url: String): VodPage = runInterruptible { parsePageAuto(plugin.fetchText(url, emptyMap()), site.id) }

    // ---- d17：按站点类型取数据（苹果CMS 走接口地址；jar 爬虫走插件进程）。 ----

    private suspend fun spider(site: VodSite, op: String, args: JSONObject = JSONObject()): String =
        com.hongguo.android.plugin.spider.SpiderClient.call(app, site.spiderSpec, op, args)

    /** 爬虫首页的推荐列表（homeContent 的 list，没有时插件进程里已补 homeVideoContent）。 */
    private val spiderHomeLists = java.util.concurrent.ConcurrentHashMap<String, List<VodItem>>()

    private suspend fun classesOf(site: VodSite): List<VodCategory> {
        if (!site.isSpider) return parseClassesAuto(plugin.fetchText(VodParser.listUrl(site.api), emptyMap()))
        val text = spider(site, com.hongguo.android.plugin.spider.SpiderEngine.OP_HOME)
        spiderHomeLists[site.id] = runCatching { VodParser.parsePage(text, site.id).items }.getOrDefault(emptyList())
        return VodParser.parseClasses(text)
    }

    private suspend fun pageOf(site: VodSite, typeId: String, page: Int): VodPage {
        if (!site.isSpider) return fetchPage(site, pageUrl(site, typeId, page))
        if (typeId.isEmpty()) {
            val list = spiderHomeLists[site.id] ?: run { classesOf(site); spiderHomeLists[site.id].orEmpty() }
            return VodPage(if (page <= 1) list else emptyList(), 1, 1)
        }
        val text = spider(site, com.hongguo.android.plugin.spider.SpiderEngine.OP_CATEGORY, JSONObject().put("tid", typeId).put("pg", page.toString()))
        val parsed = VodParser.parsePage(text, site.id)
        return parsed.copy(page = page, pageCount = if (parsed.items.isEmpty()) page else parsed.pageCount.coerceAtLeast(page))
    }

    /** d19：带缓存（10 分钟，搜索页与推荐详情查找共享）/ 单源超时（6s，jar 8s）/ 并发上限 / 源健康记录的搜索。 */
    private suspend fun searchOf(site: VodSite, keyword: String): VodPage {
        val key = "v|${site.id}|$keyword"
        SearchSpeed.cached<VodPage>(key)?.let { (page, stale) ->
            if (stale) scope.launch { runCatching { searchTimed(site, keyword) } }
            return page
        }
        return searchTimed(site, keyword)
    }

    private suspend fun searchTimed(site: VodSite, keyword: String): VodPage {
        val start = System.currentTimeMillis()
        val limit = if (site.isSpider) SearchSpeed.SpiderTimeoutMs else SearchSpeed.SourceTimeoutMs
        val type = if (site.isSpider) "vod_spider" else "vod_cms"
        val span = com.hongguo.android.Telemetry.startSpan("搜索", "search.source", type, site.api)
        try {
            val page = SearchSpeed.requests.withPermit {
                if (site.isSpider) SearchSpeed.spiders.withPermit { withTimeout(limit) { searchRaw(site, keyword) } }
                else withTimeout(limit) { searchRaw(site, keyword) }
            }.let { first ->
                // beta 10 搜索纠错（纯本地）：苹果CMS 源原词一条都没有时，用繁简 / 去季号候选补搜一次，结果排在原词结果之后（这里原词为空）。
                if (first.items.isNotEmpty() || site.isSpider) first
                else TitleDedup.searchVariants(keyword).firstOrNull()?.let { v ->
                    runCatching { withTimeout(limit) { SearchSpeed.requests.withPermit { searchRaw(site, v) } } }.getOrNull()?.takeIf { it.items.isNotEmpty() }
                } ?: first
            }
            SearchSpeed.record("v|${site.id}", System.currentTimeMillis() - start, true)
            SearchSpeed.put("v|${site.id}|$keyword", page)
            com.hongguo.android.Telemetry.finish(span, true)
            return page
        } catch (e: TimeoutCancellationException) {
            SearchSpeed.record("v|${site.id}", System.currentTimeMillis() - start, false)
            com.hongguo.android.Telemetry.finish(span, false)
            com.hongguo.android.Telemetry.failure("search", type, "timeout", System.currentTimeMillis() - start, site.api)
            throw java.io.IOException("搜索超时（${limit / 1000} 秒）")
        } catch (e: CancellationException) { span?.finish(io.sentry.SpanStatus.CANCELLED); throw e } catch (e: Exception) {
            SearchSpeed.record("v|${site.id}", System.currentTimeMillis() - start, false)
            com.hongguo.android.Telemetry.finish(span, false)
            com.hongguo.android.Telemetry.failure("search", type, "request", System.currentTimeMillis() - start, site.api, e.javaClass.simpleName)
            throw e
        }
    }

    /** d19：进搜索页 / 推荐详情时后台拉起插件进程、初始化已启用的 jar 爬虫（最多 2 个同时）。 */
    fun prewarmSpiders() {
        _sites.value.filter { it.enabled && it.isSpider }.forEach { site ->
            scope.launch { SearchSpeed.spiders.withPermit { com.hongguo.android.plugin.spider.SpiderClient.warm(app, site.spiderSpec) } }
        }
    }

    private suspend fun searchRaw(site: VodSite, keyword: String): VodPage {
        if (!site.isSpider) return fetchPage(site, searchUrlOf(site, keyword))
        if (!site.searchable) throw IllegalArgumentException("这个站点不支持搜索")
        return VodParser.parsePage(spider(site, com.hongguo.android.plugin.spider.SpiderEngine.OP_SEARCH,
            JSONObject().put("wd", keyword).put("pg", "1")), site.id)
    }

    private suspend fun detailOf(site: VodSite, id: String): VodItem? {
        if (!site.isSpider) return fetchPage(site, detailUrlOf(site, id)).items.firstOrNull()
        val text = spider(site, com.hongguo.android.plugin.spider.SpiderEngine.OP_DETAIL, JSONObject().put("id", id))
        // 插件的选集地址是插件自己的 id（播放时再交给 playerContent），线路顺序按插件给的原样保留。
        val o = runCatching { JSONObject(text).optJSONArray("list")?.optJSONObject(0) }.getOrNull() ?: return null
        val item = VodParser.parseItem(o.apply { if (optString("vod_id").isEmpty()) put("vod_id", id) }, site.id) ?: return null
        return item.copy(roads = VodParser.parseRoads(o.optString("vod_play_from"), o.optString("vod_play_url"), sortDirect = false))
    }

    /** d17：爬虫站点播放前先问插件要真实地址（parse = 1 时是网页，交给嗅探）。 */
    suspend fun resolveSpiderPlay(item: VodItem, road: Int, episode: Int): com.hongguo.android.plugin.spider.SpiderPlay {
        val site = siteOf(item.siteId) ?: throw IllegalArgumentException("站点已删除")
        val r = item.roads.getOrNull(road) ?: throw IllegalArgumentException("线路不存在")
        val ep = r.episodes.getOrNull(episode) ?: throw IllegalArgumentException("剧集不存在")
        val text = spider(site, com.hongguo.android.plugin.spider.SpiderEngine.OP_PLAYER, JSONObject().put("flag", r.name).put("id", ep.url))
        return com.hongguo.android.plugin.spider.SpiderEngine.parsePlayer(text)
    }

    /** d17：源管理里显示的「加载失败原因」（只有 jar 爬虫站点会有）。 */
    fun loadErrorOf(site: VodSite): String? = if (site.isSpider) com.hongguo.android.plugin.spider.SpiderClient.loadErrors[site.spiderSpec.uid] else null

    /** 聚合合并：同一作品只留一条（第一条为主），其余条目记进 [alternates]。 */
    private fun dedup(raw: List<VodItem>): List<VodItem> {
        val groups = TitleDedup.group(raw, { it.name }, { it.year }, { it.siteId }, { it.id })
        return groups.map { g ->
            val primary = g.first().let { p -> if (p.pic.isBlank()) g.firstOrNull { it.pic.isNotBlank() }?.let { p.copy(pic = it.pic) } ?: p else p }
            if (g.size > 1) alternates[primary.key] = g.map { if (it.key == primary.key) primary else it }
            primary
        }
    }

    fun setSiteEnabled(id: String, enabled: Boolean) {
        _sites.update { list -> list.map { if (it.id == id) it.copy(enabled = enabled) else it } }
        scope.launch { persistSites() }
        loadHome(force = true)
    }

    fun deleteSite(id: String) {
        _sites.update { list -> list.filterNot { it.id == id }.map { s -> if (id in s.members) s.copy(members = s.members - id) else s }
            .filterNot { it.api.isEmpty() && it.members.isEmpty() } }
        scope.launch { persistSites() }
        loadHome(force = true)
    }

    /**
     * d18（用户「上面那个站点删不掉」）：删除整份导入的配置。原因：d16 起配置在源管理里只有「重新选择」一个入口，
     * 没有任何删除路径（站点全不勾时也删不掉配置本身）。这里一并清掉：该配置导入的全部站点、它的聚合资源、
     * 别的聚合里对这些站点的引用，以及只被这些站点用到的 jar 缓存文件。返回删掉的站点数。
     */
    fun deleteConfig(origin: String): Int {
        val before = _sites.value
        val removed = before.filter { it.origin == origin }
        val removedIds = removed.map { it.id }.toSet()
        _sites.value = before.filterNot { it.id in removedIds }
            .map { s -> if (s.members.any { it in removedIds }) s.copy(members = s.members.filterNot { it in removedIds }) else s }
            .filterNot { it.api.isEmpty() && it.members.isEmpty() }
        val config = _configs.value.firstOrNull { it.origin == origin }
        _configs.update { list -> list.filterNot { it.origin == origin } }
        val stillUsed = _sites.value.mapNotNull { s -> s.jar.takeIf { it.isNotBlank() }?.let { com.hongguo.android.plugin.spider.SpiderJar.parse(it)?.cacheName } }.toSet()
        val jarNames = (removed.map { it.jar } + config?.candidates?.map { it.jar }.orEmpty())
            .filter { it.isNotBlank() }.mapNotNull { com.hongguo.android.plugin.spider.SpiderJar.parse(it)?.cacheName }.toSet() - stillUsed
        scope.launch {
            persistSites(); persistConfigs()
            val jarDir = File(app.filesDir, "spider_sandbox/cache/jar")
            jarNames.forEach { runCatching { File(jarDir, it).delete() } }
        }
        loadHome(force = true)
        return removed.count { !it.isAggregate }
    }

    // ---------------- d18：推荐详情「一打开就在我的源里查找」 ----------------

    /**
     * d18（用户「点开海报后还要点击查找 然后再跳转再查找源」）：推荐详情一打开就在全部已启用、可搜索的影视接口里
     * 按片名 + 年份找同一部作品，找到后接着读选集，结果都放在 [lookup]（不动搜索页的 [search] 状态）。
     * 单个接口 [MemberTimeout] 内没回来 / 出错就当没找到，静默跳过。
     */
    fun lookupVod(title: String, year: String) {
        lookupJobs.forEach { it.cancel() }
        val keyword = title.trim()
        val targets = SearchSpeed.ordered(_sites.value.filter { it.enabled && !it.isAggregate && it.searchable &&
            (!SearchSpeed.skipped("v|${it.id}") || SearchSpeed.cached<VodPage>("v|${it.id}|${title.trim()}") != null) }) { "v|${it.id}" }
        _lookup.value = VodLookupUi(keyword, targets.map { VodLookupSource(it.id, it.name) })
        if (keyword.isEmpty()) return
        fun publish(next: VodLookupSource) = _lookup.update { ui ->
            if (ui.query != keyword) ui else ui.copy(sources = ui.sources.map { if (it.siteId == next.siteId) next else it })
        }
        lookupJobs = targets.map { site ->
            scope.launch {
                val next = try {
                    withTimeout(MemberTimeout) {
                        val hit = searchOf(site, keyword).items.firstOrNull { TitleDedup.same(it.name, it.year, keyword, year) }
                        if (hit == null) VodLookupSource(site.id, site.name, loading = false)
                        else {
                            publish(VodLookupSource(site.id, site.name, loading = true, item = hit))
                            val full = detailOf(site, hit.id)?.let { merged(hit, it) } ?: hit
                            VodLookupSource(site.id, site.name, loading = false, item = full)
                        }
                    }
                } catch (e: TimeoutCancellationException) {
                    VodLookupSource(site.id, site.name, loading = false, error = "超时")
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    VodLookupSource(site.id, site.name, loading = false, error = e.message ?: "失败")
                }
                publish(next)
            }
        }
    }

    // ---------------- 首页 / 分类 ----------------

    fun loadHome(force: Boolean = false) {
        val site = currentSite()
        if (site == null) {
            homeJob?.cancel()
            _home.value = VodHomeUi()
            return
        }
        val ui = _home.value
        if (!force && ui.siteId == site.id && (ui.loading || ui.error == null && ui.rows.isNotEmpty())) return
        homeJob?.cancel()
        _home.value = VodHomeUi(siteId = site.id, loading = true)
        if (site.isAggregate) { homeJob = scope.launch { loadAggregateHome(site) }; return }
        homeJob = scope.launch {
            try {
                val classes = classesOf(site)
                val shown = listOf(VodCategory("", if (site.isSpider) "推荐" else "最近更新")) + classes.take(HomeRows)
                _home.value = VodHomeUi(site.id, classes, loading = false, rows = shown.associate { it.id to VodRowState() })
                shown.forEach { category ->
                    launch {
                        val row = try {
                            VodRowState(loading = false, items = pageOf(site, category.id, 1).items.distinctBy { it.id })
                        } catch (e: CancellationException) { throw e } catch (e: Exception) {
                            VodRowState(loading = false, error = e.message ?: "加载失败")
                        }
                        _home.update { if (it.siteId == site.id) it.copy(rows = it.rows + (category.id to row)) else it }
                    }
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _home.value = VodHomeUi(site.id, loading = false, error = e.message ?: "加载失败")
            }
        }
    }

    /**
     * d16 聚合首页：各接口的分类并发读取（单个接口超时 / 失败静默跳过），分类按名字取并集；
     * 每一行把各接口的结果逐个到达逐个合并去重（同一作品只出一条）。
     */
    private suspend fun loadAggregateHome(site: VodSite) = coroutineScope {
        val members = membersOf(site)
        val classes = members.map { m ->
            async { m to runCatching { withTimeout(MemberTimeout) { if (m.isSpider) classesOf(m) else runInterruptible { parseClassesAuto(plugin.fetchText(VodParser.listUrl(m.api), emptyMap())) } } }.getOrNull() }
        }.awaitAll().filter { it.second != null }
        if (classes.isEmpty()) {
            _home.value = VodHomeUi(site.id, loading = false, error = "聚合里的接口都没有响应")
            return@coroutineScope
        }
        val byName = LinkedHashMap<String, MutableMap<String, String>>()
        classes.forEach { (m, list) -> list!!.forEach { c -> byName.getOrPut(c.name) { LinkedHashMap() }[m.id] = c.id } }
        aggClasses[site.id] = byName
        val categories = byName.keys.map { VodCategory("n:$it", it) }
        val shown = listOf(VodCategory("", "最近更新")) + categories.take(HomeRows)
        _home.value = VodHomeUi(site.id, categories, loading = false, rows = shown.associate { it.id to VodRowState() })
        val live = classes.map { it.first }
        shown.forEach { category ->
            launch {
                val parts = if (category.id.isEmpty()) live.map { it to "" }
                else byName[category.name].orEmpty().mapNotNull { (mid, cid) -> live.firstOrNull { it.id == mid }?.let { it to cid } }
                val raw = ArrayList<VodItem>()
                var pending = parts.size
                parts.map { (m, cid) ->
                    launch {
                        val items = runCatching { withTimeout(MemberTimeout) { pageOf(m, cid, 1).items } }.getOrNull().orEmpty()
                        val merged = synchronized(raw) { raw += items; pending--; dedup(raw) to pending }
                        _home.update {
                            if (it.siteId != site.id) it else it.copy(rows = it.rows + (category.id to VodRowState(
                                loading = merged.first.isEmpty() && merged.second > 0, items = merged.first,
                                error = if (merged.first.isEmpty() && merged.second == 0) "没有内容" else null)))
                        }
                    }
                }
            }
        }
    }

    fun openCategory(category: VodCategory) {
        categoryJob?.cancel()
        _category.value = VodCategoryUi(category, loading = true)
        loadMore()
    }

    fun loadMore() {
        val site = currentSite() ?: return
        val ui = _category.value
        val category = ui.category ?: return
        if (ui.page >= ui.pageCount && ui.page > 0) return
        if (categoryJob?.isActive == true && ui.page > 0) return
        _category.update { it.copy(loading = true, error = null) }
        if (ui.page == 0) categoryRaw = emptyList()
        if (site.isAggregate) {
            categoryJob = scope.launch {
                val members = membersOf(site)
                val map = aggClasses[site.id]?.get(category.name).orEmpty()
                val parts = if (category.id.isEmpty()) members.map { it to "" } else members.mapNotNull { m -> map[m.id]?.let { m to it } }
                val pages = coroutineScope {
                    parts.map { (m, cid) -> async { runCatching { withTimeout(MemberTimeout) { pageOf(m, cid, ui.page + 1) } }.getOrNull() } }.awaitAll()
                }.filterNotNull()
                categoryRaw = categoryRaw + pages.flatMap { it.items }
                val items = dedup(categoryRaw)
                _category.update { if (it.category == category) it.copy(items = items, page = ui.page + 1,
                    pageCount = pages.maxOfOrNull { it.pageCount } ?: ui.page + 1, loading = false,
                    error = if (items.isEmpty() && pages.isEmpty()) "聚合里的接口都没有响应" else null) else it }
            }
            return
        }
        categoryJob = scope.launch {
            try {
                val page = pageOf(site, category.id, ui.page + 1)
                _category.update { if (it.category == category) it.copy(items = (it.items + page.items).distinctBy(VodItem::key),
                    page = page.page.coerceAtLeast(ui.page + 1), pageCount = page.pageCount, loading = false) else it }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _category.update { if (it.category == category) it.copy(loading = false, error = e.message ?: "加载失败") else it }
            }
        }
    }

    // ---------------- 搜索 ----------------

    fun searchVod(query: String, onlySite: String? = null) {
        val keyword = query.trim()
        searchJobs.forEach { it.cancel() }
        if (keyword.isEmpty()) { _search.value = VodSearchUi(); return }
        // d15：搜索范围 = 当前主页源，onlySite 只搜这一个接口。
        val only = onlySite?.let(::siteOf)
        if (only != null && only.isAggregate) {
            // d16 聚合搜索：各接口并发，结果逐个到达逐个合并去重；单个接口超时 / 失败静默跳过。
            val members = SearchSpeed.ordered(membersOf(only).filter { it.searchable && !SearchSpeed.skipped("v|${it.id}") }) { "v|${it.id}" }
            _search.value = VodSearchUi(keyword, mapOf(only.id to VodRowState()))
            val raw = ArrayList<VodItem>()
            var pending = members.size
            if (members.isEmpty()) { _search.value = VodSearchUi(keyword, mapOf(only.id to VodRowState(loading = false))); return }
            searchJobs = members.map { m ->
                scope.launch {
                    val items = runCatching { searchOf(m, keyword).items }.getOrNull().orEmpty()
                    val merged = synchronized(raw) { raw += items; pending--; dedup(raw) to pending }
                    _search.update { if (it.query == keyword) it.copy(results = it.results + (only.id to VodRowState(
                        loading = merged.first.isEmpty() && merged.second > 0, items = merged.first))) else it }
                }
            }
            return
        }
        val targets = SearchSpeed.ordered(_sites.value.filter { !it.isAggregate && (it.enabled || it.id == onlySite) && (onlySite == null || it.id == onlySite) &&
            (it.searchable || it.id == onlySite) && (onlySite != null || !SearchSpeed.skipped("v|${it.id}")) }) { "v|${it.id}" }
        _search.value = VodSearchUi(keyword, targets.associate { it.id to VodRowState() })
        searchJobs = targets.map { site ->
            scope.launch {
                val row = try {
                    VodRowState(loading = false, items = searchOf(site, keyword).items.distinctBy { it.id })
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    VodRowState(loading = false, error = e.message ?: "搜索失败")
                }
                _search.update { if (it.query == keyword) it.copy(results = it.results + (site.id to row)) else it }
            }
        }
    }

    fun clearSearch() {
        searchJobs.forEach { it.cancel() }
        _search.value = VodSearchUi()
    }

    // ---------------- 详情 / 播放 ----------------

    fun openVod(item: VodItem, preferredRoad: Int = 0, sources: List<VodItem>? = null) {
        detailJob?.cancel()
        val alts = sources ?: alternates[item.key].orEmpty()
        _detail.value = VodDetailUi(item = item, loading = item.roads.isEmpty(), road = preferredRoad, sources = alts)
        val site = siteOf(item.siteId)
        if (site == null) {
            _detail.value = VodDetailUi(item, error = "站点已删除")
            return
        }
        detailJob = scope.launch {
            val next = try {
                val full = detailOf(site, item.id)
                when {
                    full == null -> VodDetailUi(item, error = "没有找到这部影片的详情")
                    full.roads.isEmpty() -> VodDetailUi(merged(item, full), error = "没有可播放的线路")
                    else -> VodDetailUi(merged(item, full), road = preferredRoad.coerceIn(0, full.roads.size - 1))
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                VodDetailUi(item, error = e.message ?: "加载失败")
            }
            _detail.update { if (it.item?.key == item.key) next.copy(sources = alts) else it }
        }
    }

    private fun merged(list: VodItem, full: VodItem) = full.copy(pic = full.pic.ifBlank { list.pic }, remarks = full.remarks.ifBlank { list.remarks })

    /** d16：详情里切到同一作品在另一个接口的条目。 */
    fun switchSource(item: VodItem) { openVod(item, 0, _detail.value.sources) }

    fun selectRoad(road: Int) = _detail.update { it.copy(road = road) }

    fun playVod(item: VodItem, road: Int, episode: Int) {
        val roads = item.roads
        val history = _history.value.firstOrNull { it.id == item.key }
        val resume = if (history != null && history.road == road && history.episode == episode &&
            (history.durationMs <= 0 || history.positionMs < history.durationMs - 5_000)) history.positionMs else 0L
        // beta 10：跨源进度优先（见 EpisodeProgress）。
        val shared = roads.getOrNull(road)?.episodes?.getOrNull(episode)?.let { EpisodeProgress.resumeAt(item.name, it.name, roads[road].episodes.size) } ?: 0L
        _play.value = VodPlayRequest(item, roads, road, episode, if (shared > 0) shared else resume)
    }

    fun switchEpisode(episode: Int) {
        val current = _play.value ?: return
        val count = current.roads.getOrNull(current.road)?.episodes?.size ?: return
        if (episode !in 0 until count) return
        _play.value = current.copy(episode = episode, resumeMs = 0L, token = System.nanoTime(), pinned = false)
    }

    fun switchRoad(road: Int) {
        val current = _play.value ?: return
        if (road !in current.roads.indices) return
        // beta 10：换线路 = 同一集接着播（集号对上才续，对不上从该线路第 1 集从头）；进度由播放页从跨源进度表取。
        val ep = matchEpisodeIndex(current.roads, current.road, current.episode, road)
        _play.value = current.copy(road = road, episode = ep ?: 0, resumeMs = 0L,
            token = System.nanoTime(), pinned = true)
    }

    /** d19：自动选 / 换线路胜出后改到那条线路（不换 token）。 */
    fun setRoadSilently(road: Int, episode: Int, resumeMs: Long) {
        val current = _play.value ?: return
        if (road !in current.roads.indices) return
        _play.value = current.copy(road = road, episode = episode, resumeMs = resumeMs)
    }

    /** d19：直链可达检查（取前 2 字节，6 秒内有响应就算可达）。线路竞速里用来挑最快响应的那条。 */
    suspend fun probeMedia(url: String, headers: Map<String, String>): Boolean = kotlinx.coroutines.withContext(Dispatchers.IO) {
        try {
            val client = plugin.http.newBuilder().callTimeout(6, java.util.concurrent.TimeUnit.SECONDS).build()
            val b = okhttp3.Request.Builder().url(url).header("Range", "bytes=0-1")
            headers.forEach { (k, v) -> b.header(k, v) }
            client.newCall(b.build()).execute().use { it.code < 400 || it.code == 416 }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { false }
    }

    fun recordProgress(request: VodPlayRequest, positionMs: Long, durationMs: Long) {
        val episode = request.roads.getOrNull(request.road)?.episodes?.getOrNull(request.episode) ?: return
        val entry = VodHistoryEntry(request.item.siteId, request.item.id, request.item.name, request.item.pic, request.road, request.episode,
            episode.name, positionMs, durationMs, System.currentTimeMillis())
        EpisodeProgress.record(request.item.name, episode.name, request.roads.getOrNull(request.road)?.episodes?.size ?: 1, positionMs, durationMs)
        _history.update { list -> (listOf(entry) + list.filterNot { it.id == entry.id }).take(MaxHistory) }
        scope.launch { persistHistory() }
    }

    fun removeHistory(id: String) {
        _history.update { list -> list.filterNot { it.id == id } }
        scope.launch { persistHistory() }
    }

    /** d13：继续观看删除后的「撤销」。 */
    fun restoreHistory(entry: VodHistoryEntry) {
        _history.update { list -> (list.filterNot { it.id == entry.id } + entry).sortedByDescending { it.updatedAt }.take(MaxHistory) }
        scope.launch { persistHistory() }
    }

    // ---------------- 持久化 ----------------

    private fun idOf(api: String): String = MessageDigest.getInstance("SHA-1").digest(api.trim().toByteArray())
        .take(6).joinToString("") { "%02x".format(it) }

    private fun hostOf(url: String): String = runCatching { java.net.URI(url).host }.getOrNull()?.removePrefix("www.") ?: "影视接口"

    private suspend fun load() {
        read("vod_sites.json")?.let { text ->
            val array = JSONArray(text)
            _sites.value = (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                VodSite(o.getString("id"), o.optString("name"), o.optString("api"), o.optString("origin"), o.optBoolean("enabled", true), o.optLong("addedAt"),
                    o.optString("format").ifEmpty { VodFormat.JSON },
                    o.optJSONArray("members")?.let { m -> (0 until m.length()).map { m.optString(it) } }.orEmpty(),
                    spiderKey = o.optString("spiderKey"), spiderApi = o.optString("spiderApi"), ext = o.optString("ext"), jar = o.optString("jar"),
                    searchable = o.optBoolean("searchable", true))
            }
        }
        read("vod_configs.json")?.let { text ->
            val array = JSONArray(text)
            _configs.value = (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val c = o.optJSONArray("candidates") ?: JSONArray()
                VodConfig(o.getString("origin"), o.optString("name"), (0 until c.length()).mapNotNull { j ->
                    val x = c.optJSONObject(j) ?: return@mapNotNull null
                    val legacySpider = x.optInt("type", 1) == 3 && x.optString("spiderApi").isEmpty() && x.optString("api").startsWith("csp_")
                    SourceCandidate(x.optString("name"), x.optString("api"), x.optInt("type", 1),
                        if (legacySpider) "旧版导入时没有记下插件信息：重新添加这个配置后可启用" else x.optString("unsupported").ifEmpty { null }, x.optString("repo"),
                        spiderKey = x.optString("spiderKey"), spiderApi = x.optString("spiderApi"), ext = x.optString("ext"), jar = x.optString("jar"),
                        searchable = x.optBoolean("searchable", true))
                }, o.optJSONArray("notes")?.let { n -> (0 until n.length()).map { n.optString(it) } }.orEmpty())
            }
        }
        read("vod_history.json")?.let { text ->
            val array = JSONArray(text)
            _history.value = (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                VodHistoryEntry(o.getString("site"), o.getString("vod"), o.optString("title"), o.optString("pic"), o.optInt("road"),
                    o.optInt("episode"), o.optString("episodeName"), o.optLong("position"), o.optLong("duration"), o.optLong("updatedAt"))
            }
        }
    }

    private suspend fun persistSites() = write("vod_sites.json", JSONArray().apply {
        _sites.value.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("api", it.api).put("origin", it.origin)
            .put("enabled", it.enabled).put("addedAt", it.addedAt).put("format", it.format).put("members", JSONArray(it.members))
            .put("spiderKey", it.spiderKey).put("spiderApi", it.spiderApi).put("ext", it.ext).put("jar", it.jar).put("searchable", it.searchable)) }
    }.toString())

    private suspend fun persistConfigs() = write("vod_configs.json", JSONArray().apply {
        _configs.value.forEach { c ->
            put(JSONObject().put("origin", c.origin).put("name", c.name).put("notes", JSONArray(c.notes)).put("candidates", JSONArray().apply {
                c.candidates.forEach { x -> put(JSONObject().put("name", x.name).put("api", x.api).put("type", x.type)
                    .put("unsupported", x.unsupported ?: "").put("repo", x.repo)
                    .put("spiderKey", x.spiderKey).put("spiderApi", x.spiderApi).put("ext", x.ext).put("jar", x.jar).put("searchable", x.searchable)) }
            }))
        }
    }.toString())

    private suspend fun persistHistory() = write("vod_history.json", JSONArray().apply {
        _history.value.forEach { put(JSONObject().put("site", it.siteId).put("vod", it.vodId).put("title", it.title).put("pic", it.pic)
            .put("road", it.road).put("episode", it.episode).put("episodeName", it.episodeName).put("position", it.positionMs)
            .put("duration", it.durationMs).put("updatedAt", it.updatedAt)) }
    }.toString())

    private fun read(name: String): String? = runCatching { File(dir, name).takeIf { it.exists() }?.readText() }.getOrNull()

    private suspend fun write(name: String, text: String) = writeLock.withLock {
        withContext(Dispatchers.IO) {
            val tmp = File(dir, "$name.tmp")
            tmp.writeText(text)
            tmp.renameTo(File(dir, name))
        }
    }

    companion object {
        private const val KEY_SITE = "vod_site"
        private const val HomeRows = 8
        /** d16：聚合里单个接口的超时（超时静默跳过）。 */
        private const val MemberTimeout = 12_000L
        private const val MaxHistory = 200

        @Volatile private var instance: VodRepository? = null

        fun get(context: Context): VodRepository = instance ?: synchronized(this) {
            instance ?: VodRepository(context.applicationContext).also { instance = it }
        }
    }
}
