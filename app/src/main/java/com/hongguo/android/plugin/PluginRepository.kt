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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.Proxy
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
    /** 第 3 波：从头播放（忽略续播点，从 0 开始）。 */
    val fromStart: Boolean = false,
    val artwork: EpisodeArtwork = EpisodeArtwork(item.name),
)

/**
 * sync17-d7：插件源仓库（单例）。持久化用 App 私有目录 files/plugins/ 下的 JSON 文件（同 LibraryStore 的
 * 本地文件做法）与一个 SharedPreferences（内容模式、每日检查时间）。网络用自己的 OkHttpClient，Cookie 与
 * WebView 的 CookieManager 共用（用户在验证页里过的验证对后续请求生效）。红果接口完全不经过这里。
 */
/** 第 5 波：读取动漫选集（章节页）的硬超时——10 秒没回来就判失败，卡片显示「加载失败 · 点按重试」，不再无限「读取选集…」。 */
internal const val AnimeChapterTimeoutMs = 10_000L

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

    /** 规则带 directConnection=true（如囧次元，拦海外 / 代理 IP）时用：不走系统代理直连源站，共用同一个连接池与 Cookie。 */
    val directHttp: OkHttpClient = http.newBuilder().proxy(Proxy.NO_PROXY).build()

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
    // 规则源频道 / 分类自动识别（有则展示筛选条，无则为空、页面退回搜索）。
    private val _animeChannels = MutableStateFlow<List<String>>(emptyList())
    val animeChannels: StateFlow<List<String>> = _animeChannels.asStateFlow()
    @Volatile private var channelsProbed = false

    /** 「发现」里点了某条规则：下一次打开动漫搜索时只在这条规则里搜。 */
    @Volatile var pendingAnimeScope: String? = null
    /** d8：首页「每日放送」点按后要直接搜的片名（搜索页取走即清空）。 */
    @Volatile var pendingAnimeQuery: String? = null

    private var searchJobs: List<Job> = emptyList()
    private var detailJob: Job? = null
    /** beta 11：每个动漫规则最近一次搜索请求的时间（限流规则冷却判断用）。 */
    private val ruleQueryAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun ruleCanQueryNow(rule: KazumiRule, now: Long = System.currentTimeMillis()): Boolean {
        val last = ruleQueryAt[rule.name] ?: return true
        return now - last >= SearchPacing.minGapMs(rule.name)
    }

    /** beta 11 宽搜 + 严配：原词先搜；没有严配命中（或 0 条）才按有序兜底词逐个补搜，一命中即停。 */
    private suspend fun matchAnimeRule(rule: KazumiRule, keyword: String, aliases: List<String>): Pair<AnimeSearchItem?, Boolean> {
        var captcha = false
        for ((i, q) in SearchMatch.queryPlan(keyword, aliases).withIndex()) {
            if (i > 0) {
                if (captcha) break
                if (!ruleCanQueryNow(rule)) break
            }
            try {
                val parse = KazumiRuleEngine.parseSearch(searchText(rule, q), rule)
                captcha = parse.captcha
                val hit = SearchMatch.bestMatch(keyword, "", parse.items, { it.name }, { "" }, aliases)
                if (hit != null) return hit to captcha
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                if (i == 0) throw e
            }
        }
        return null to captcha
    }

    init {
        EpisodeProgress.init(app)
        PreferredSources.init(app)
        scope.launch {
            load()
            runCatching { importBuiltinsIfNeeded() }
            _loaded.value = true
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
     * 首启导入 / 清单升级内置动漫规则：
     *  - 首启（builtin_rule_version == 0）只在用户还没有任何规则 / 规则仓库时，从 assets 写入内置规则仓库
     *    （带 index 快照）和清单里实测通过的 XPath 规则；
     *  - 清单升级（如 v2 → v3 重筛失效规则）只替换 builtin 标记的旧内置规则（同名的保留启停开关），
     *    用户自己导入的规则原样保留；用户已删光内置规则时不再自动恢复；
     *  - 升级时只刷新已有内置仓库的索引快照，不把用户删掉的仓库加回来。
     * 导入后记下版本号，用户之后删掉规则也不会再自动加回来。不跑网络体检（这些规则已预先实测过）。
     */
    private suspend fun importBuiltinsIfNeeded() {
        val manifest = BuiltinSources.readManifest(app) ?: return
        val stored = prefs.getInt(BuiltinSources.KEY_RULE_VERSION, 0)
        val repairEnabled = !prefs.getBoolean(KEY_RULE_REPAIR_V7, false) && _rules.value.isEmpty()
        // v7 bundles rules/assets with the builtin_sources/ prefix; installs that recorded v7 while installing zero
        // rules (path bug) are repaired once so 动漫规则 isn't empty on already-upgraded devices.
        if (!BuiltinSources.shouldImport(stored, manifest.version) && !repairEnabled) return
        val now = System.currentTimeMillis()
        val install = BuiltinSources.planRuleInstall(manifest, stored, _rules.value, _repos.value,
            loadAsset = { path -> BuiltinSources.readAsset(app, path) }, now = now, repairEmptyRules = repairEnabled)
        val plan = install.plan
        if (!plan.isEmpty) {
            _rules.update { list ->
                val keep = list.filter { r -> !(r.builtin && r.rule.name in plan.removeNames) }
                val have = keep.map { it.rule.name }.toSet()
                keep + plan.add.filter { it.rule.name !in have }.map { i ->
                    InstalledRule(i.rule, enabled = i.enabled, repoUrl = i.repoUrl, sourceUrl = i.sourceUrl, installedAt = now, builtin = true)
                }
            }
            persistRules()
        }
        val snapshots = install.repoSnapshots
        if (snapshots.isNotEmpty()) {
            val firstImport = install.firstImport
            val builtinUrls = snapshots.map { it.indexUrl }.toSet()
            val old = _repos.value.filter { it.indexUrl in builtinUrls }
            val refreshed = if (firstImport) snapshots else {
                val refreshExisting = snapshots.filter { s -> old.any { it.indexUrl == s.indexUrl } }
                    .map { s -> s.copy(lastChecked = old.first { it.indexUrl == s.indexUrl }.lastChecked) }
                // 新加入的内置规则来自本次新增的仓库（如 v3 的两个社区仓库）时，把仓库也加上；用户删掉的旧仓库不加回。
                val addNew = snapshots.filter { s -> old.none { it.indexUrl == s.indexUrl } && plan.add.any { it.repoUrl == s.indexUrl } }
                refreshExisting + addNew
            }
            if (firstImport || refreshed.isNotEmpty()) {
                _repos.update { list -> list.filter { it.indexUrl !in builtinUrls } + refreshed }
                persistRepos()
            }
        }
        // 内置仓库的 index 是打包时的快照：把每日自动检查的计时起点推迟到现在，首启不额外请求 GitHub。
        prefs.edit().putInt(BuiltinSources.KEY_RULE_VERSION, manifest.version).putLong(KEY_AUTO_CHECK, now)
            .putBoolean(KEY_RULE_REPAIR_V7, true).apply()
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

    /** 第 3 波：源管理里上移 / 下移调整规则优先级顺序（持久化到 rules.json 的顺序）。 */
    fun moveRule(name: String, delta: Int) {
        var changed = false
        _rules.update { list ->
            val i = list.indexOfFirst { it.rule.name == name }
            val j = i + delta
            if (i < 0 || j !in list.indices) list
            else { changed = true; list.toMutableList().apply { add(j, removeAt(i)) } }
        }
        if (changed) scope.launch { persistRules() }
    }

    /** 备份导入：按规则名还原启停开关（名称对不上的规则跳过）。返回改动数。 */
    fun applyBackupRuleStates(states: Map<String, Boolean>): Int {
        if (states.isEmpty()) return 0
        var changed = 0
        _rules.update { list ->
            list.map { r ->
                val want = states[r.rule.name]
                if (want != null && want != r.enabled) { changed++; r.copy(enabled = want) } else r
            }
        }
        if (changed > 0) scope.launch { persistRules() }
        return changed
    }

    fun deleteRule(name: String) {
        _rules.update { list -> list.filterNot { it.rule.name == name } }
        scope.launch { persistRules() }
    }

    private suspend fun installRule(rule: KazumiRule, repoUrl: String, sourceUrl: String) {
        _rules.update { list ->
            val existing = list.firstOrNull { it.rule.name == rule.name }
            // 手动导入 / 仓库导入的规则不算内置规则：清单升级不碰它（原本就是内置的保持 builtin）。
            val entry = InstalledRule(rule, enabled = existing?.enabled ?: true, repoUrl = repoUrl.ifEmpty { existing?.repoUrl.orEmpty() },
                sourceUrl = sourceUrl.ifEmpty { existing?.sourceUrl.orEmpty() }, installedAt = System.currentTimeMillis(),
                builtin = existing?.builtin ?: false)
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
                        // beta 11 宽搜：原词在这个源一条都没有时，按有序兜底词逐个补搜（一命中即停；限流规则冷却内不补发）。
                        var extra: List<AnimeSearchItem> = emptyList()
                        if (parse.items.isEmpty() && !parse.captcha) {
                            for (v in SearchMatch.fallbackQueries(keyword)) {
                                if (!ruleCanQueryNow(rule)) break
                                val r = runCatching { KazumiRuleEngine.parseSearch(searchText(rule, v), rule) }.getOrNull() ?: continue
                                val kept = r.items.filter { SearchMatch.score(keyword, "", it.name, "") != null }
                                if (kept.isNotEmpty()) { extra = kept; break }
                            }
                        }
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

    /**
     * 自动探测规则源频道 / 分类（只做一次）：先读规则 JSON 里的 channels/categories，
     * 再抓启用规则里第一条的 baseURL 首页 HTML 识别常见频道；都拿不到就保持空（不报错、不空转）。
     */
    fun probeAnimeChannels() {
        if (channelsProbed) return
        channelsProbed = true
        val enabled = _rules.value.filter { it.enabled && it.rule.supported }
        val declared = enabled.flatMap { KazumiCategories.parseRuleChannels(it.rule.rawJson) }
        val base = enabled.firstOrNull { it.rule.baseUrl.startsWith("http") }?.rule?.baseUrl.orEmpty()
        scope.launch {
            var html = emptyList<String>()
            if (base.isNotBlank()) {
                html = try {
                    val text = fetchText(base, KazumiRuleEngine.headers(enabled.first { it.rule.baseUrl == base }.rule))
                    KazumiCategories.detectFromHtml(text, base)
                } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
            }
            val channels = KazumiCategories.combine(declared, html)
            _animeChannels.value = channels
        }
    }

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
                val html = kotlinx.coroutines.withTimeout(AnimeChapterTimeoutMs) {
                    kotlinx.coroutines.withContext(Dispatchers.IO) {
                        fetchText(KazumiRuleEngine.chapterUrl(rule, item.src), KazumiRuleEngine.headers(rule), direct = rule.directConnection)
                    }
                }
                val roads = KazumiRuleEngine.parseChapters(html, rule, item.src)
                if (roads.isEmpty()) AnimeDetailUi(item, error = "没有找到剧集（规则可能已失效）")
                else AnimeDetailUi(item, roads = roads, road = preferredRoad.coerceIn(0, roads.size - 1))
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                AnimeDetailUi(item, error = "读取选集超时（加载失败 · 点按重试）")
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
    fun openAnimeSubject(title: String, subject: BangumiSubject? = null, pinnedItem: AnimeSearchItem? = null, preferredRoad: Int = 0, aliases: List<String> = emptyList()) {
        val keyword = title.trim()
        subjectJobs.forEach { it.cancel() }
        val subjectAliases = (aliases + listOfNotNull(subject?.name, subject?.nameCn)).map { it.trim() }
            .filter { it.isNotEmpty() && it != keyword }.distinct()
        val rules = PreferredSources.order(keyword, SearchSpeed.ordered(_rules.value.filter { it.enabled || it.rule.name == pinnedItem?.ruleName }.map { it.rule }) { "a|${it.name}" }
            .sortedByDescending { it.name == pinnedItem?.ruleName }) { "a:${it.name}" }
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
                                val (hit, sawCaptcha) = matchAnimeRule(rule, keyword, subjectAliases)
                                captcha = sawCaptcha
                                hit
                            }
                            if (item == null) AnimeSourceState(rule.name, loading = false, captcha = captcha)
                            else {
                                // 先把「找到了」放出去（卡片立即出现标题），再读线路与选集。
                                publishSource(keyword, AnimeSourceState(rule.name, loading = true, item = item))
                                val roads = KazumiRuleEngine.parseChapters(
                                    kotlinx.coroutines.withTimeout(AnimeChapterTimeoutMs) {
                                        kotlinx.coroutines.withContext(Dispatchers.IO) {
                                            fetchText(KazumiRuleEngine.chapterUrl(rule, item.src), KazumiRuleEngine.headers(rule))
                                        }
                                    }, rule, item.src)
                                if (roads.isEmpty()) AnimeSourceState(rule.name, loading = false, item = item, error = "没有读到剧集")
                                else AnimeSourceState(rule.name, loading = false, item = item, roads = roads)
                            }
                        }
                    }
                } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                    AnimeSourceState(rule.name, loading = false, item = pinned, error = "加载失败 · 点按重试")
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
                val subjectAliases = listOfNotNull(ui.subject?.name, ui.subject?.nameCn).map { it.trim() }
                    .filter { it.isNotEmpty() && it != keyword }.distinct()
                val (item, captcha) = matchAnimeRule(rule, keyword, subjectAliases)
                if (item == null) AnimeSourceState(ruleName, loading = false, captcha = captcha)
                else {
                    val roads = KazumiRuleEngine.parseChapters(
                        kotlinx.coroutines.withTimeout(AnimeChapterTimeoutMs) {
                            kotlinx.coroutines.withContext(Dispatchers.IO) {
                                fetchText(KazumiRuleEngine.chapterUrl(rule, item.src), KazumiRuleEngine.headers(rule))
                            }
                        }, rule, item.src)
                    AnimeSourceState(ruleName, loading = false, item = item, roads = roads, error = if (roads.isEmpty()) "没有读到剧集" else null)
                }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                AnimeSourceState(ruleName, loading = false, error = "加载失败 · 点按重试")
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                AnimeSourceState(ruleName, loading = false, error = e.readable())
            }
            publishSource(keyword, state)
        }
    }

    fun playAnime(
        item: AnimeSearchItem, roads: List<AnimeRoad>, road: Int, episode: Int,
        pinned: Boolean = false, fromStart: Boolean = false, artwork: EpisodeArtwork = EpisodeArtwork(item.name),
    ) {
        val history = _animeHistory.value.firstOrNull { it.id == animeHistoryId(item.ruleName, item.src) }
        val resume = if (!fromStart && history != null && history.road == road && history.episode == episode &&
            (history.durationMs <= 0 || history.positionMs < history.durationMs - 5_000)) history.positionMs else 0L
        // beta 10：跨源进度优先（同一作品同一集在别的源 / 线路上看到哪，这里就从哪接着播，回退 3 秒）。
        val shared = if (fromStart) 0L else roads.getOrNull(road)?.episodes?.getOrNull(episode)?.let { EpisodeProgress.resumeAt(item.name, it.name, roads[road].episodes.size) } ?: 0L
        _animePlay.value = AnimePlayRequest(item, roads, road, episode, if (fromStart) 0L else if (shared > 0) shared else resume,
            pinned = pinned, fromStart = fromStart, artwork = artwork)
    }

    /** d19：自动选线路 / 自动换线路胜出后，把请求改到那条线路（不换 token，播放页不重来）。 */
    fun setAnimeRoadSilently(road: Int, episode: Int, resumeMs: Long) {
        val current = _animePlay.value ?: return
        if (road !in current.roads.indices) return
        _animePlay.value = current.copy(road = road, episode = episode, resumeMs = resumeMs, fromStart = false)
    }

    fun switchEpisode(episode: Int) {
        val current = _animePlay.value ?: return
        val count = current.roads.getOrNull(current.road)?.episodes?.size ?: return
        if (episode !in 0 until count) return
        _animePlay.value = current.copy(episode = episode, resumeMs = 0L, token = System.nanoTime(), pinned = false, fromStart = false)
    }

    fun recordAnimeProgress(request: AnimePlayRequest, positionMs: Long, durationMs: Long) {
        if (com.hongguo.android.DiemuPrefs.incognito) return
        val episode = request.roads.getOrNull(request.road)?.episodes?.getOrNull(request.episode) ?: return
        val entry = AnimeHistoryEntry(request.item.ruleName, request.item.name, request.item.src, request.road, request.episode,
            episode.name, positionMs, durationMs, System.currentTimeMillis())
        EpisodeProgress.record(request.item.name, episode.name, request.roads.getOrNull(request.road)?.episodes?.size ?: 1, positionMs, durationMs)
        _animeHistory.update { list -> (listOf(entry) + list.filterNot { it.id == entry.id }).take(MAX_HISTORY) }
        com.hongguo.android.RecentContinueStore.record(app, request.item.name, episode.name, positionMs, durationMs, request.item.cover)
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
        ruleQueryAt[rule.name] = start
        try {
            val text = SearchSpeed.requests.withPermit {
                kotlinx.coroutines.withTimeout(SearchSpeed.SourceTimeoutMs) { kotlinx.coroutines.runInterruptible(Dispatchers.IO) { requestSearch(rule, keyword) } }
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
        val headers = KazumiRuleEngine.headers(rule)
        val direct = rule.directConnection
        return when {
            request.jsonBody != null -> fetchText(request.url, headers + mapOf("Content-Type" to "application/json"), null, direct, jsonBody = request.jsonBody)
            request.method == "POST" -> {
                val form = FormBody.Builder().apply { request.form.forEach { (k, v) -> add(k, v) } }.build()
                fetchText(request.url, headers, form, direct)
            }
            else -> fetchText(request.url, headers, null, direct)
        }
    }

    fun fetchText(url: String, headers: Map<String, String>, form: FormBody? = null, direct: Boolean = false, jsonBody: String? = null): String {
        val builder = Request.Builder().url(url)
        if (headers.keys.none { it.equals("User-Agent", true) }) builder.header("User-Agent", KazumiRuleEngine.DEFAULT_USER_AGENT)
        headers.forEach { (k, v) -> builder.header(k, v) }
        if (jsonBody != null) builder.post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
        else if (form != null) builder.post(form)
        val request = builder.build()
        val client = if (direct) directHttp else http
        // 网络层失败（含开 VPN / 系统代理时）自动换 NO_PROXY 直连重试一次；HTTP 错误不重试。
        return DirectFallback.execute(client, request) { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("内容为空")
            val bytes = body.bytes()
            decodeText(bytes, body.contentType()?.charset())
        }
    }

    // ---------------- 持久化 ----------------

    private suspend fun load() {
        readJson("rules.json")?.let { text ->
            val array = JSONArray(text)
            _rules.value = (0 until array.length()).mapNotNull { i ->
                val o = array.getJSONObject(i)
                runCatching {
                    val rule = KazumiRuleEngine.parseRule(o.getString("rule"))
                    val repoUrl = o.optString("repoUrl")
                    // 老版本存下的 rules.json 没有 builtin 字段：按「内置仓库 + v1 自动安装名单」推断。
                    val builtin = if (o.has("builtin")) o.optBoolean("builtin", false)
                        else BuiltinSources.isLegacyBuiltinRule(rule.name, repoUrl)
                    InstalledRule(rule, o.optBoolean("enabled", true), repoUrl, o.optString("sourceUrl"),
                        o.optLong("installedAt"), builtin = builtin)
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
                .put("sourceUrl", r.sourceUrl).put("installedAt", r.installedAt).put("builtin", r.builtin))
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
        // v7 曾经因为 assets 路径缺 builtin_sources/ 前缀导致内置规则一条都没装上，装一次补上（只补一次）。
        private const val KEY_RULE_REPAIR_V7 = "builtin_rule_repair_v7"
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

/** d9：规则搜索结果里挑和片名最像的一条；beta 11 起改走「宽搜 + 严配」硬过滤（宁可暂无，绝不错配）。 */
internal fun bestAnimeMatch(title: String, items: List<AnimeSearchItem>): AnimeSearchItem? =
    SearchMatch.bestMatch(title, "", items, { it.name }, { "" })
