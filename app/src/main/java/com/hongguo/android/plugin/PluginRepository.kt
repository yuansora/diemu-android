package com.hongguo.android.plugin

import android.content.Context
import android.webkit.CookieManager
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/** 一个规则在当前搜索里的状态。 */
data class RuleSearchState(
    val loading: Boolean = true,
    val items: List<AnimeSearchItem> = emptyList(),
    val error: String? = null,
    val captcha: Boolean = false,
)

data class AnimeSearchUi(
    val query: String = "",
    /** 规则名 → 状态（保持规则顺序）。 */
    val results: Map<String, RuleSearchState> = emptyMap(),
)

data class AnimeDetailUi(
    val item: AnimeSearchItem? = null,
    val loading: Boolean = false,
    val roads: List<AnimeRoad> = emptyList(),
    val error: String? = null,
    val road: Int = 0,
)

/** 当前要播放的一集。 */
/**
 * d9：动漫详情下方「播放源」区的一张卡 = 一条已启用规则：后台按片名搜索 → 挑最像的一条 → 读它的线路与选集。
 * [item] 为空且不在加载 = 这条规则里没找到。
 */
data class AnimeSourceState(
    val ruleName: String,
    val loading: Boolean = true,
    val item: AnimeSearchItem? = null,
    val roads: List<AnimeRoad> = emptyList(),
    val error: String? = null,
    val captcha: Boolean = false,
) {
    val episodeCount: Int get() = roads.maxOfOrNull { it.episodes.size } ?: 0
    val ready: Boolean get() = !loading && item != null && roads.isNotEmpty()
}

/**
 * d9：动漫详情（先展示番剧信息，再在下面逐个出现播放源卡片）。[subject] 来自 Bangumi（每日放送点进来时已知；
 * 从记录 / 搜索结果进来时按片名补）。[selected] = 当前选中的规则名，下面显示它的线路与选集。
 */
data class AnimeSubjectUi(
    val title: String = "",
    val subject: BangumiSubject? = null,
    val sources: List<AnimeSourceState> = emptyList(),
    val selected: String? = null,
    val road: Int = 0,
    /** 用户手动点过某张源卡：之后到达的结果不再自动改选。 */
    val pinned: Boolean = false,
) {
    val current: AnimeSourceState? get() = sources.firstOrNull { it.ruleName == selected }
    val searching: Boolean get() = sources.any { it.loading }
}

data class AnimePlayRequest(
    val item: AnimeSearchItem,
    val roads: List<AnimeRoad>,
    val road: Int,
    val episode: Int,
    val resumeMs: Long = 0L,
    /** d19：这一次播放请求的标识（换集 / 重新点播放才变；自动换线路不变）。 */
    val token: Long = System.nanoTime(),
    /** d19：用户在播放器选集面板里手动选的线路——先试它。 */
    val pinned: Boolean = false,
)

/**
 * sync17-d7：插件源仓库（单例）。持久化用 App 私有目录 files/plugins/ 下的 JSON 文件（同 LibraryStore 的
 * 本地文件做法）与一个 SharedPreferences（内容模式、每日检查时间）。网络用自己的 OkHttpClient，Cookie 与
 * WebView 的 CookieManager 共用（用户在验证页里过的验证对后续请求生效）。红果接口完全不经过这里。
 */
class PluginRepository private constructor(private val app: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dir = File(app.filesDir, "plugins").apply { mkdirs() }
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val writeLock = Mutex()

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        // d19：连接池放大 + DNS 缓存（OkHttp 默认就走 HTTP/2；全 App 插件请求共用这一个 client）。
        .connectionPool(okhttp3.ConnectionPool(16, 5, TimeUnit.MINUTES))
        .dns(SearchSpeed.dns)
        .followRedirects(true)
        .cookieJar(WebViewCookieJar)
        .build()

    // d11：主页源（一个首页，显示当前主页源的内容）。冷启动同步读偏好，首页第一帧就按它渲染，不再先出别的页再切。
    // 老版本没存过主页源时，从「内容模式」+「默认启动页」迁移一次。
    // d20（用户 beta 7 真机「进入软件要默认推荐页」）：新装和升级都切到「推荐」一次（记一个标记），之后尊重用户手动选的主页源。
    private val _homeSource = MutableStateFlow(
        startupHomeSource(
            HomeSource.decode(prefs.getString(KEY_HOME_SOURCE, null)) ?: HomeSource.fromLegacy(
                ContentMode.parse(prefs.getString(KEY_MODE, null)),
                app.getSharedPreferences(com.hongguo.android.ThemePreferences.FILE, Context.MODE_PRIVATE).getString("diemu_start_page", null),
            ),
            defaultedToRecommend = prefs.getBoolean(KEY_DEFAULT_REC, false),
        ).also { s ->
            if (!prefs.getBoolean(KEY_DEFAULT_REC, false)) {
                prefs.edit().putBoolean(KEY_DEFAULT_REC, true).putString(KEY_HOME_SOURCE, s.encode()).putString(KEY_MODE, s.mode.name).apply()
            }
        }
    )
    val homeSource: StateFlow<HomeSource> = _homeSource.asStateFlow()
    private val _homeVisits = MutableStateFlow(decodeVisits(prefs.getString(KEY_HOME_VISITS, null)))
    val homeVisits: StateFlow<Map<String, Long>> = _homeVisits.asStateFlow()

    private val _contentMode = MutableStateFlow(_homeSource.value.mode)
    val contentMode: StateFlow<ContentMode> = _contentMode.asStateFlow()

    private val _rules = MutableStateFlow<List<InstalledRule>>(emptyList())
    val rules: StateFlow<List<InstalledRule>> = _rules.asStateFlow()
    private val _repos = MutableStateFlow<List<RuleRepo>>(emptyList())
    val repos: StateFlow<List<RuleRepo>> = _repos.asStateFlow()
    private val _animeHistory = MutableStateFlow<List<AnimeHistoryEntry>>(emptyList())
    val animeHistory: StateFlow<List<AnimeHistoryEntry>> = _animeHistory.asStateFlow()

    private val _animeSearch = MutableStateFlow(AnimeSearchUi())
    val animeSearch: StateFlow<AnimeSearchUi> = _animeSearch.asStateFlow()
    private val _animeDetail = MutableStateFlow(AnimeDetailUi())
    val animeDetail: StateFlow<AnimeDetailUi> = _animeDetail.asStateFlow()
    private val _animeSubject = MutableStateFlow(AnimeSubjectUi())
    val animeSubject: StateFlow<AnimeSubjectUi> = _animeSubject.asStateFlow()
    private var subjectJobs: List<Job> = emptyList()
    private val _animePlay = MutableStateFlow<AnimePlayRequest?>(null)
    val animePlay: StateFlow<AnimePlayRequest?> = _animePlay.asStateFlow()
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /** 「发现」里点了某条规则：下一次打开动漫搜索时只在这条规则里搜。 */
    @Volatile var pendingAnimeScope: String? = null
    /** d8：首页「每日放送」点按后要直接搜的片名（搜索页取走即清空）。 */
    @Volatile var pendingAnimeQuery: String? = null

    private var searchJobs: List<Job> = emptyList()
    private var detailJob: Job? = null

    init {
        EpisodeProgress.init(app)
        scope.launch {
            load()
            _loaded.value = true
            importBuiltinsIfNeeded()
            autoCheckRepos()
        }
    }

    // ---------------- 内容模式 ----------------

    fun setContentMode(mode: ContentMode) {
        setHomeSource(HomeSource.fromLegacy(mode, null))
    }

    /** d11：切主页源（页面管理里点一行）。首页原地换内容；同时记一次「最近访问」。 */
    fun setHomeSource(source: HomeSource) {
        _homeSource.value = source
        _contentMode.value = source.mode
        recordHomeVisit(source)
        prefs.edit().putString(KEY_HOME_SOURCE, source.encode()).putString(KEY_MODE, source.mode.name).apply()
    }

    fun recordHomeVisit(source: HomeSource) {
        _homeVisits.update { it + (source.encode() to System.currentTimeMillis()) }
        prefs.edit().putString(KEY_HOME_VISITS, JSONObject(_homeVisits.value.mapValues { it.value }).toString()).apply()
    }

    private fun decodeVisits(text: String?): Map<String, Long> = runCatching {
        val json = JSONObject(text ?: return emptyMap())
        json.keys().asSequence().associateWith { json.optLong(it) }
    }.getOrDefault(emptyMap())

    // d11：电视（M3U 直播）模式已删除；老版本存下的 playlists.json / tv_state.json / playlist_*.m3u 不再读取，原样忽略。

    // ---------------- 动漫规则 ----------------

    /** d16：[vodInput] 非空 = 判别出是影视配置 / 苹果CMS 接口，界面转去影视导入（勾选面板）。 */
    data class ImportResult(val message: String, val repoUrl: String? = null, val vodInput: String? = null)

    /** 导入：规则 JSON 文本、单条规则地址，或规则仓库 index.json 地址。 */
    suspend fun importRules(input: String): Result<ImportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = input.trim()
            require(trimmed.isNotEmpty()) { "请输入规则 JSON 或地址" }
            val isUrl = trimmed.lines().size == 1 && (trimmed.startsWith("http://") || trimmed.startsWith("https://"))
            // d16（用户 17:01：把 TVBox 配置粘进来报「规则缺少 name」）：先按结构判别格式，再交给对应解析器。
            if (!isUrl) {
                val format = SourceImport.detect(trimmed)
                return@runCatching when {
                    format.isVod -> ImportResult("识别为${format.label}，转到影视接口导入", vodInput = trimmed)
                    format == SourceFormat.KAZUMI_RULE -> {
                        val rule = KazumiRuleEngine.parseRule(SourceImport.stripJsonComments(SourceImport.unwrap(trimmed)))
                        installRule(rule, repoUrl = "", sourceUrl = "")
                        scope.launch { healthCheckRules(listOf(rule)) }
                        ImportResult("已导入规则「${rule.name}」")
                    }
                    format == SourceFormat.KAZUMI_INDEX -> throw IllegalArgumentException("这是规则仓库的索引，请填写它的地址（index.json）")
                    format == SourceFormat.ENCRYPTED -> throw IllegalArgumentException("这是加密的配置（需要密钥），暂不支持")
                    else -> throw IllegalArgumentException("无法识别的配置格式：请粘贴 Kazumi 规则 JSON、TVBox 配置，或填写地址")
                }
            }
            val text = fetchText(trimmed, emptyMap()).trim().removePrefix("\uFEFF")
            val format = SourceImport.detect(text)
            if (format.isVod) return@runCatching ImportResult("识别为${format.label}，转到影视接口导入", vodInput = trimmed)
            when (format) {
                SourceFormat.KAZUMI_RULE, SourceFormat.KAZUMI_INDEX -> Unit
                SourceFormat.ENCRYPTED -> throw IllegalArgumentException("这是加密的配置（需要密钥），暂不支持")
                SourceFormat.WEB_PAGE -> throw IllegalArgumentException("地址返回的是网页，不是规则或配置")
                else -> throw IllegalArgumentException("无法识别的配置格式")
            }
            if (format == SourceFormat.KAZUMI_INDEX) {
                val entries = KazumiRuleEngine.parseIndex(text)
                require(entries.isNotEmpty()) { "规则仓库里没有规则" }
                val repo = RuleRepo(trimmed, entries, System.currentTimeMillis())
                _repos.update { list -> list.filterNot { it.indexUrl == trimmed } + repo }
                persistRepos()
                ImportResult("已添加规则仓库（${entries.size} 条规则）", repoUrl = trimmed)
            } else {
                val rule = KazumiRuleEngine.parseRule(text)
                installRule(rule, repoUrl = "", sourceUrl = trimmed)
                scope.launch { healthCheckRules(listOf(rule)) }
                ImportResult("已导入规则「${rule.name}」")
            }
        }
    }

    suspend fun importFromRepo(repoUrl: String, names: List<String>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            var count = 0
            var lastError: Throwable? = null
            val fresh = ArrayList<KazumiRule>()
            for (name in names) {
                try {
                    val url = KazumiRuleEngine.ruleUrlInRepo(repoUrl, name)
                    // 内置规则仓库在国内可能连不上 GitHub：网络拉取失败时回退到 assets 里预先打包的同一条规则。
                    val text = try {
                        fetchText(url, emptyMap())
                    } catch (e: CancellationException) { throw e } catch (e: Exception) {
                        bundledRuleText(repoUrl, name) ?: throw e
                    }
                    val rule = KazumiRuleEngine.parseRule(text)
                    if (_rules.value.none { it.rule.name == rule.name }) fresh += rule
                    installRule(rule, repoUrl = repoUrl, sourceUrl = url)
                    count++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                }
            }
            if (count == 0 && lastError != null) throw lastError
            if (fresh.isNotEmpty()) scope.launch { healthCheckRules(fresh) }
            count
        }
    }

    /** 内置规则仓库里预先打包的规则文本（按仓库 indexUrl + 规则名查）；不是内置仓库或没有这条时返回 null。 */
    private fun bundledRuleText(repoUrl: String, name: String): String? {
        val manifest = BuiltinSources.readManifest(app) ?: return null
        val repo = manifest.ruleRepos.firstOrNull { it.indexUrl == repoUrl } ?: return null
        val file = repo.rules.firstOrNull { it.name == name } ?: return null
        return BuiltinSources.readAsset(app, BuiltinSources.ruleAssetPath(repo, file))
    }

    /**
     * 首启导入内置动漫规则：只在从未导入过（builtin_rule_version）且用户没有任何规则 / 规则仓库时，
     * 从 assets 写入两个内置规则仓库（带 index 快照）和当前引擎支持的 XPath 规则；导入后记下版本号，
     * 用户之后删掉规则也不会再自动加回来。不跑网络体检（这些规则已预先筛选过）。
     */
    private suspend fun importBuiltinsIfNeeded() {
        val manifest = BuiltinSources.readManifest(app) ?: return
        val stored = prefs.getInt(BuiltinSources.KEY_RULE_VERSION, 0)
        if (!BuiltinSources.shouldImport(stored, manifest.version)) return
        val now = System.currentTimeMillis()
        if (BuiltinSources.shouldImportRules(manifest, stored, _rules.value.size, _repos.value.size)) {
            val repoSnapshots = BuiltinSources.ruleRepos(manifest) { repo ->
                BuiltinSources.readAsset(app, BuiltinSources.indexAssetPath(repo))
            }
            if (repoSnapshots.isNotEmpty()) {
                _repos.update { list -> list + repoSnapshots.filter { r -> list.none { it.indexUrl == r.indexUrl } } }
                persistRepos()
            }
            val installs = BuiltinSources.rulesToInstall(manifest, _rules.value.map { it.rule.name }.toSet()) { repo, file ->
                BuiltinSources.readAsset(app, BuiltinSources.ruleAssetPath(repo, file))
            }
            if (installs.isNotEmpty()) {
                _rules.update { list ->
                    val have = list.map { it.rule.name }.toSet()
                    list + installs.filter { it.rule.name !in have }.map { i ->
                        InstalledRule(i.rule, enabled = true, repoUrl = i.repoUrl, sourceUrl = i.sourceUrl, installedAt = now)
                    }
                }
                persistRules()
            }
            // 内置仓库的 index 是打包时的快照：把每日自动检查的计时起点推迟到现在，首启不额外请求 GitHub。
            prefs.edit().putInt(BuiltinSources.KEY_RULE_VERSION, manifest.version).putLong(KEY_AUTO_CHECK, now).apply()
        } else {
            // 老用户已有自己的规则 / 仓库：不动用户数据，只记下版本，之后删除也不会被自动补回。
            prefs.edit().putInt(BuiltinSources.KEY_RULE_VERSION, manifest.version).apply()
        }
    }

    /** d19：新导入的规则后台体检；确定失效的删掉，结果交给源管理页告知。仓库自动更新不走这里（只管添加时）。 */
    private suspend fun healthCheckRules(rules: List<KazumiRule>) {
        val verdicts = SourceHealth.run(rules) { SourceHealth.checkRule(http, it) }
        val dead = rules.zip(verdicts).filter { it.second is Health.Dead }
        dead.forEach { deleteRule(it.first.name) }
        SourceHealth.publish(HealthReport(
            imported = rules.size - dead.size,
            removed = dead.map { HealthLine(it.first.name, (it.second as Health.Dead).reason) },
            flaky = rules.zip(verdicts).filter { it.second is Health.Flaky }.map { HealthLine(it.first.name, (it.second as Health.Flaky).reason) },
        ))
    }

    /** 重新读取仓库索引，更新已从该仓库导入、版本号变了的规则。返回更新条数。 */
    suspend fun checkRepoUpdates(repoUrl: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val entries = KazumiRuleEngine.parseIndex(fetchText(repoUrl, emptyMap()))
            _repos.update { list -> list.map { if (it.indexUrl == repoUrl) it.copy(entries = entries, lastChecked = System.currentTimeMillis()) else it } }
            persistRepos()
            val installed = _rules.value.filter { it.repoUrl == repoUrl }
            val stale = installed.mapNotNull { rule ->
                entries.firstOrNull { it.name == rule.rule.name }?.takeIf { it.version.isNotEmpty() && it.version != rule.rule.version }?.name
            }
            if (stale.isEmpty()) 0 else importFromRepo(repoUrl, stale).getOrThrow()
        }
    }

    private suspend fun autoCheckRepos() {
        val now = System.currentTimeMillis()
        if (_repos.value.isEmpty()) return
        if (now - prefs.getLong(KEY_AUTO_CHECK, 0L) < DAY_MS) return
        prefs.edit().putLong(KEY_AUTO_CHECK, now).apply()
        _repos.value.map { it.indexUrl }.forEach { checkRepoUpdates(it) }
    }

    fun deleteRepo(repoUrl: String) {
        _repos.update { list -> list.filterNot { it.indexUrl == repoUrl } }
        scope.launch { persistRepos() }
    }

    fun setRuleEnabled(name: String, enabled: Boolean) {
        _rules.update { list -> list.map { if (it.rule.name == name) it.copy(enabled = enabled) else it } }
        scope.launch { persistRules() }
    }

    fun deleteRule(name: String) {
        _rules.update { list -> list.filterNot { it.rule.name == name } }
        scope.launch { persistRules() }
    }

    private suspend fun installRule(rule: KazumiRule, repoUrl: String, sourceUrl: String) {
        _rules.update { list ->
            val existing = list.firstOrNull { it.rule.name == rule.name }
            val entry = InstalledRule(rule, enabled = existing?.enabled ?: true, repoUrl = repoUrl.ifEmpty { existing?.repoUrl.orEmpty() },
                sourceUrl = sourceUrl.ifEmpty { existing?.sourceUrl.orEmpty() }, installedAt = System.currentTimeMillis())
            if (existing != null) list.map { if (it.rule.name == rule.name) entry else it } else list + entry
        }
        persistRules()
    }

    // ---------------- 动漫搜索 / 详情 / 播放 ----------------

    fun searchAnime(query: String, onlyRule: String? = null) {
        val keyword = query.trim()
        searchJobs.forEach { it.cancel() }
        if (keyword.isEmpty()) {
            _animeSearch.value = AnimeSearchUi()
            return
        }
        val targets = SearchSpeed.ordered(_rules.value.filter { (it.enabled || it.rule.name == onlyRule) && (onlyRule == null || it.rule.name == onlyRule) }.map { it.rule }) { "a|${it.name}" }
        _animeSearch.value = AnimeSearchUi(keyword, targets.associate { it.name to RuleSearchState(loading = true) })
        searchJobs = targets.map { rule ->
            scope.launch {
                val started = System.currentTimeMillis()
                val span = com.hongguo.android.Telemetry.startSpan("搜索", "search.source", "anime_rule", rule.baseUrl)
                val state = try {
                    if (!rule.supported) RuleSearchState(loading = false, error = "暂不支持此规则的 API 模式")
                    else if (onlyRule == null && SearchSpeed.skipped("a|${rule.name}") && SearchSpeed.cached<String>("a|${rule.name}|$keyword") == null)
                        RuleSearchState(loading = false, error = "连续失败，本次已跳过")
                    else {
                        val parse = KazumiRuleEngine.parseSearch(searchText(rule, keyword), rule)
                        // beta 10 搜索纠错：原词在这个源一条都没有时，用本地候选（繁简 / 去季号）补搜一次，排在后面。
                        val extra = if (parse.items.isEmpty() && !parse.captcha) TitleDedup.searchVariants(keyword).firstNotNullOfOrNull { v ->
                            runCatching { KazumiRuleEngine.parseSearch(searchText(rule, v), rule).items }.getOrNull()?.takeIf { it.isNotEmpty() }
                        }.orEmpty() else emptyList()
                        RuleSearchState(loading = false, items = parse.items + extra, captcha = parse.captcha)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    com.hongguo.android.Telemetry.failure("search", "anime_rule", "request", System.currentTimeMillis() - started, rule.baseUrl, e.javaClass.simpleName)
                    RuleSearchState(loading = false, error = e.readable())
                }
                com.hongguo.android.Telemetry.finish(span, state.error == null)
                _animeSearch.update { ui -> if (ui.query == keyword) ui.copy(results = ui.results + (rule.name to state)) else ui }
            }
        }
    }

    fun retryRuleSearch(ruleName: String) {
        val keyword = _animeSearch.value.query
        val rule = _rules.value.firstOrNull { it.rule.name == ruleName }?.rule ?: return
        if (keyword.isEmpty()) return
        _animeSearch.update { it.copy(results = it.results + (ruleName to RuleSearchState(loading = true))) }
        scope.launch {
            val state = try {
                val parse = KazumiRuleEngine.parseSearch(fetchSearchTimed(rule, keyword), rule)
                RuleSearchState(loading = false, items = parse.items, captcha = parse.captcha)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RuleSearchState(loading = false, error = e.readable())
            }
            _animeSearch.update { ui -> if (ui.query == keyword) ui.copy(results = ui.results + (ruleName to state)) else ui }
        }
    }

    fun clearAnimeSearch() {
        searchJobs.forEach { it.cancel() }
        _animeSearch.value = AnimeSearchUi()
    }

    fun ruleOf(name: String): KazumiRule? = _rules.value.firstOrNull { it.rule.name == name }?.rule

    fun openAnime(item: AnimeSearchItem, preferredRoad: Int = 0) {
        detailJob?.cancel()
        _animeDetail.value = AnimeDetailUi(item = item, loading = true, road = preferredRoad)
        val rule = ruleOf(item.ruleName)
        if (rule == null) {
            _animeDetail.value = AnimeDetailUi(item = item, error = "规则「${item.ruleName}」已删除")
            return
        }
        detailJob = scope.launch {
            val next = try {
                val html = fetchText(KazumiRuleEngine.chapterUrl(rule, item.src), KazumiRuleEngine.headers(rule))
                val roads = KazumiRuleEngine.parseChapters(html, rule, item.src)
                if (roads.isEmpty()) AnimeDetailUi(item, error = "没有找到剧集（规则可能已失效）")
                else AnimeDetailUi(item, roads = roads, road = preferredRoad.coerceIn(0, roads.size - 1))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AnimeDetailUi(item, error = e.readable())
            }
            _animeDetail.update { if (it.item == item) next else it }
        }
    }

    fun selectRoad(road: Int) = _animeDetail.update { it.copy(road = road) }

    /**
     * d9：打开动漫详情。[title] 是要搜的片名（只把片名发给规则站点）；[pinnedItem] 不为空时（继续观看 / 搜索结果）
     * 这条规则直接用它、不再搜索，其余规则照常后台搜索作为「其他源」。每条规则一张卡，结果到一个更新一个。
     */
    fun openAnimeSubject(title: String, subject: BangumiSubject? = null, pinnedItem: AnimeSearchItem? = null, preferredRoad: Int = 0) {
        val keyword = title.trim()
        subjectJobs.forEach { it.cancel() }
        val rules = SearchSpeed.ordered(_rules.value.filter { it.enabled || it.rule.name == pinnedItem?.ruleName }.map { it.rule }) { "a|${it.name}" }
            .sortedByDescending { it.name == pinnedItem?.ruleName }
        _animeSubject.value = AnimeSubjectUi(
            title = keyword,
            subject = subject,
            sources = rules.map { AnimeSourceState(it.name) },
            selected = pinnedItem?.ruleName,
            road = preferredRoad,
            pinned = pinnedItem != null,
        )
        if (keyword.isEmpty()) return
        subjectJobs = rules.map { rule ->
            scope.launch {
                val pinned = pinnedItem?.takeIf { it.ruleName == rule.name }
                val state = try {
                    when {
                        !rule.supported -> AnimeSourceState(rule.name, loading = false, error = "暂不支持此规则的 API 模式")
                        pinned == null && SearchSpeed.skipped("a|${rule.name}") && SearchSpeed.cached<String>("a|${rule.name}|$keyword") == null ->
                            AnimeSourceState(rule.name, loading = false, error = "连续失败，本次已跳过")
                        else -> {
                            var captcha = false
                            val item = pinned ?: run {
                                val parse = KazumiRuleEngine.parseSearch(searchText(rule, keyword), rule)
                                captcha = parse.captcha
                                bestAnimeMatch(keyword, parse.items)
                            }
                            if (item == null) AnimeSourceState(rule.name, loading = false, captcha = captcha)
                            else {
                                // 先把「找到了」放出去（卡片立即出现标题），再读线路与选集。
                                publishSource(keyword, AnimeSourceState(rule.name, loading = true, item = item))
                                val roads = KazumiRuleEngine.parseChapters(
                                    fetchText(KazumiRuleEngine.chapterUrl(rule, item.src), KazumiRuleEngine.headers(rule)), rule, item.src)
                                if (roads.isEmpty()) AnimeSourceState(rule.name, loading = false, item = item, error = "没有读到剧集")
                                else AnimeSourceState(rule.name, loading = false, item = item, roads = roads)
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AnimeSourceState(rule.name, loading = false, item = pinned, error = e.readable())
                }
                publishSource(keyword, state)
            }
        }
    }

    private fun publishSource(keyword: String, state: AnimeSourceState) {
        _animeSubject.update { ui ->
            if (ui.title != keyword) return@update ui
            val sources = ui.sources.map { if (it.ruleName == state.ruleName) state else it }
            // 没手动选过时：第一张读到选集的卡自动选中（规则顺序优先）。
            val autoSelect = !ui.pinned && (ui.current?.ready != true) && state.ready
            if (autoSelect) ui.copy(sources = sources, selected = state.ruleName, road = 0)
            else ui.copy(sources = sources)
        }
    }

    fun selectAnimeSource(ruleName: String) = _animeSubject.update {
        if (it.selected == ruleName) it else it.copy(selected = ruleName, road = 0, pinned = true)
    }

    fun selectAnimeSubjectRoad(road: Int) = _animeSubject.update { it.copy(road = road) }

    fun setAnimeSubjectMeta(subject: BangumiSubject?) = _animeSubject.update { it.copy(subject = subject) }

    /** 重试一张源卡（重新搜索这条规则）。 */
    fun retryAnimeSource(ruleName: String) {
        val ui = _animeSubject.value
        val rule = ruleOf(ruleName) ?: return
        val keyword = ui.title.ifEmpty { return }
        publishSource(keyword, AnimeSourceState(ruleName))
        subjectJobs = subjectJobs + scope.launch {
            val state = try {
                val parse = KazumiRuleEngine.parseSearch(requestSearch(rule, keyword), rule)
                val item = bestAnimeMatch(keyword, parse.items)
                if (item == null) AnimeSourceState(ruleName, loading = false, captcha = parse.captcha)
                else {
                    val roads = KazumiRuleEngine.parseChapters(
                        fetchText(KazumiRuleEngine.chapterUrl(rule, item.src), KazumiRuleEngine.headers(rule)), rule, item.src)
                    AnimeSourceState(ruleName, loading = false, item = item, roads = roads, error = if (roads.isEmpty()) "没有读到剧集" else null)
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                AnimeSourceState(ruleName, loading = false, error = e.readable())
            }
            publishSource(keyword, state)
        }
    }

    fun playAnime(item: AnimeSearchItem, roads: List<AnimeRoad>, road: Int, episode: Int, pinned: Boolean = false) {
        val history = _animeHistory.value.firstOrNull { it.id == animeHistoryId(item.ruleName, item.src) }
        val resume = if (history != null && history.road == road && history.episode == episode &&
            (history.durationMs <= 0 || history.positionMs < history.durationMs - 5_000)) history.positionMs else 0L
        // beta 10：跨源进度优先（同一作品同一集在别的源 / 线路上看到哪，这里就从哪接着播，回退 3 秒）。
        val shared = roads.getOrNull(road)?.episodes?.getOrNull(episode)?.let { EpisodeProgress.resumeAt(item.name, it.name, roads[road].episodes.size) } ?: 0L
        _animePlay.value = AnimePlayRequest(item, roads, road, episode, if (shared > 0) shared else resume, pinned = pinned)
    }

    /** d19：自动选线路 / 自动换线路胜出后，把请求改到那条线路（不换 token，播放页不重来）。 */
    fun setAnimeRoadSilently(road: Int, episode: Int, resumeMs: Long) {
        val current = _animePlay.value ?: return
        if (road !in current.roads.indices) return
        _animePlay.value = current.copy(road = road, episode = episode, resumeMs = resumeMs)
    }

    fun switchEpisode(episode: Int) {
        val current = _animePlay.value ?: return
        val count = current.roads.getOrNull(current.road)?.episodes?.size ?: return
        if (episode !in 0 until count) return
        _animePlay.value = current.copy(episode = episode, resumeMs = 0L, token = System.nanoTime(), pinned = false)
    }

    fun recordAnimeProgress(request: AnimePlayRequest, positionMs: Long, durationMs: Long) {
        val episode = request.roads.getOrNull(request.road)?.episodes?.getOrNull(request.episode) ?: return
        val entry = AnimeHistoryEntry(request.item.ruleName, request.item.name, request.item.src, request.road, request.episode,
            episode.name, positionMs, durationMs, System.currentTimeMillis())
        EpisodeProgress.record(request.item.name, episode.name, request.roads.getOrNull(request.road)?.episodes?.size ?: 1, positionMs, durationMs)
        _animeHistory.update { list -> (listOf(entry) + list.filterNot { it.id == entry.id }).take(MAX_HISTORY) }
        scope.launch { persistAnimeHistory() }
    }

    fun removeAnimeHistory(id: String) {
        _animeHistory.update { list -> list.filterNot { it.id == id } }
        scope.launch { persistAnimeHistory() }
    }

    /** d13：继续观看删除后的「撤销」——按原来的时间放回去。 */
    fun restoreAnimeHistory(entry: AnimeHistoryEntry) {
        _animeHistory.update { list -> (list.filterNot { it.id == entry.id } + entry).sortedByDescending { it.updatedAt }.take(MAX_HISTORY) }
        scope.launch { persistAnimeHistory() }
    }

    fun clearAnimeHistory() {
        _animeHistory.value = emptyList()
        scope.launch { persistAnimeHistory() }
    }

    // ---------------- 网络 ----------------


    /** d19：带缓存 / 超时 / 并发上限 / 源健康记录的规则搜索（搜索页与推荐详情查找共用）。 */
    private suspend fun searchText(rule: KazumiRule, keyword: String): String {
        val key = "a|${rule.name}|$keyword"
        SearchSpeed.cached<String>(key)?.let { (text, stale) ->
            if (stale) scope.launch { runCatching { fetchSearchTimed(rule, keyword) } }
            return text
        }
        return fetchSearchTimed(rule, keyword)
    }

    private suspend fun fetchSearchTimed(rule: KazumiRule, keyword: String): String {
        val start = System.currentTimeMillis()
        try {
            val text = SearchSpeed.requests.withPermit {
                kotlinx.coroutines.withTimeout(SearchSpeed.SourceTimeoutMs) { kotlinx.coroutines.runInterruptible { requestSearch(rule, keyword) } }
            }
            SearchSpeed.record("a|${rule.name}", System.currentTimeMillis() - start, true)
            SearchSpeed.put("a|${rule.name}|$keyword", text)
            return text
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            SearchSpeed.record("a|${rule.name}", System.currentTimeMillis() - start, false)
            throw IOException("搜索超时（${SearchSpeed.SourceTimeoutMs / 1000} 秒）")
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            SearchSpeed.record("a|${rule.name}", System.currentTimeMillis() - start, false)
            throw e
        }
    }

    private fun requestSearch(rule: KazumiRule, keyword: String): String {
        val request = KazumiRuleEngine.searchRequest(rule, keyword)
        return if (request.method == "POST") {
            val form = FormBody.Builder().apply { request.form.forEach { (k, v) -> add(k, v) } }.build()
            fetchText(request.url, KazumiRuleEngine.headers(rule), form)
        } else fetchText(request.url, KazumiRuleEngine.headers(rule))
    }

    fun fetchText(url: String, headers: Map<String, String>, form: FormBody? = null): String {
        val builder = Request.Builder().url(url)
        if (headers.keys.none { it.equals("User-Agent", true) }) builder.header("User-Agent", KazumiRuleEngine.DEFAULT_USER_AGENT)
        headers.forEach { (k, v) -> builder.header(k, v) }
        if (form != null) builder.post(form)
        http.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("内容为空")
            val bytes = body.bytes()
            return decodeText(bytes, body.contentType()?.charset())
        }
    }

    // ---------------- 持久化 ----------------

    private suspend fun load() {
        readJson("rules.json")?.let { text ->
            val array = JSONArray(text)
            _rules.value = (0 until array.length()).mapNotNull { i ->
                val o = array.getJSONObject(i)
                runCatching {
                    InstalledRule(KazumiRuleEngine.parseRule(o.getString("rule")), o.optBoolean("enabled", true),
                        o.optString("repoUrl"), o.optString("sourceUrl"), o.optLong("installedAt"))
                }.getOrNull()
            }
        }
        readJson("repos.json")?.let { text ->
            val array = JSONArray(text)
            _repos.value = (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                RuleRepo(o.getString("indexUrl"), runCatching { KazumiRuleEngine.parseIndex(o.optJSONArray("entries")?.toString() ?: "[]") }.getOrDefault(emptyList()),
                    o.optLong("lastChecked"))
            }
        }
        readJson("anime_history.json")?.let { text ->
            val array = JSONArray(text)
            _animeHistory.value = (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                AnimeHistoryEntry(o.getString("rule"), o.optString("title"), o.getString("src"), o.optInt("road"), o.optInt("episode"),
                    o.optString("episodeName"), o.optLong("position"), o.optLong("duration"), o.optLong("updatedAt"))
            }
        }
    }


    private suspend fun persistRules() = writeJson("rules.json", JSONArray().apply {
        _rules.value.forEach { r ->
            put(JSONObject().put("rule", r.rule.rawJson).put("enabled", r.enabled).put("repoUrl", r.repoUrl)
                .put("sourceUrl", r.sourceUrl).put("installedAt", r.installedAt))
        }
    }.toString())

    private suspend fun persistRepos() = writeJson("repos.json", JSONArray().apply {
        _repos.value.forEach { repo ->
            put(JSONObject().put("indexUrl", repo.indexUrl).put("lastChecked", repo.lastChecked).put("entries", JSONArray().apply {
                repo.entries.forEach { e ->
                    put(JSONObject().put("name", e.name).put("version", e.version).put("author", e.author)
                        .put("lastUpdate", e.lastUpdate).put("antiCrawlerEnabled", e.antiCrawlerEnabled))
                }
            }))
        }
    }.toString())

    private suspend fun persistAnimeHistory() = writeJson("anime_history.json", JSONArray().apply {
        _animeHistory.value.forEach { h ->
            put(JSONObject().put("rule", h.ruleName).put("title", h.title).put("src", h.src).put("road", h.road)
                .put("episode", h.episode).put("episodeName", h.episodeName).put("position", h.positionMs)
                .put("duration", h.durationMs).put("updatedAt", h.updatedAt))
        }
    }.toString())

    private fun readJson(name: String): String? = runCatching {
        File(dir, name).takeIf { it.exists() }?.readText()
    }.getOrNull()

    private suspend fun writeJson(name: String, text: String) = writeLock.withLock {
        withContext(Dispatchers.IO) {
            val tmp = File(dir, "$name.tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(File(dir, name))) {
                File(dir, name).writeText(text); tmp.delete()
            }
        }
    }

    companion object {
        private const val PREFS = "plugin_sources"
        private const val KEY_MODE = "content_mode"
        private const val KEY_HOME_SOURCE = "home_source"
        private const val KEY_DEFAULT_REC = "home_default_recommend_v1"
        private const val KEY_HOME_VISITS = "home_source_visits"
        private const val KEY_AUTO_CHECK = "repo_auto_check_at"
        private const val MAX_HISTORY = 200
        private const val HOUR_MS = 3_600_000L
        private const val DAY_MS = 24 * HOUR_MS

        @Volatile private var instance: PluginRepository? = null

        fun get(context: Context): PluginRepository = instance ?: synchronized(this) {
            instance ?: PluginRepository(context.applicationContext).also { instance = it }
        }
    }
}

private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }

private fun Throwable.readable(): String = when (this) {
    is java.net.UnknownHostException -> "无法连接（网络不可用或域名无效）"
    is java.net.SocketTimeoutException -> "连接超时"
    is IllegalArgumentException -> message ?: "规则格式有误"
    is IOException -> message?.let { "请求失败：$it" } ?: "请求失败"
    else -> message ?: javaClass.simpleName
}

/** 按 Content-Type 的字符集解码，没有时看 HTML 头部的 meta charset，再退回 UTF-8。 */
internal fun decodeText(bytes: ByteArray, declared: Charset?): String {
    val charset = declared ?: run {
        val head = String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1)
        Regex("""<meta[^>]+charset\s*=\s*["']?([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)
            ?.let { runCatching { Charset.forName(it) }.getOrNull() }
    } ?: Charsets.UTF_8
    return String(bytes, charset).removePrefix("\uFEFF")
}

private fun maybeGunzip(stream: InputStream): InputStream {
    val buffered = stream.buffered()
    buffered.mark(2)
    val b1 = buffered.read(); val b2 = buffered.read()
    buffered.reset()
    return if (b1 == 0x1f && b2 == 0x8b) GZIPInputStream(buffered) else buffered
}

/** OkHttp 与 WebView 共用 Cookie（验证页里过的验证对之后的规则请求生效）。 */
private object WebViewCookieJar : CookieJar {
    private fun manager(): CookieManager? = runCatching { CookieManager.getInstance() }.getOrNull()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val manager = manager() ?: return
        cookies.forEach { manager.setCookie(url.toString(), it.toString()) }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val header = manager()?.getCookie(url.toString()) ?: return emptyList()
        return header.split(';').mapNotNull { Cookie.parse(url, it.trim()) }
    }
}

/** d9：规则搜索结果里挑和片名最像的一条（相似度同 Bangumi 匹配）；都不像时取第一条（规则站点的片名常带季数后缀）。 */
internal fun bestAnimeMatch(title: String, items: List<AnimeSearchItem>): AnimeSearchItem? {
    if (items.isEmpty()) return null
    // beta 10：再用本地模糊同名（季号、缩写子序列、编辑距离）兜底，取两者较高。
    val scored = items.map { it to maxOf(BangumiParser.similarity(title, it.name), TitleDedup.fuzzy(title, it.name)) }
    val best = scored.maxByOrNull { it.second }!!
    return if (best.second > 0.3) best.first else items.first()
}
