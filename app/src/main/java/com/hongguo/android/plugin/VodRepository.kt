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

data class VodSearchUi(val query: String = "", val results: Map<String, VodRowState> = emptyMap())

data class VodDetailUi(val item: VodItem? = null, val loading: Boolean = false, val error: String? = null, val road: Int = 0)

data class VodPlayRequest(val item: VodItem, val roads: List<AnimeRoad>, val road: Int, val episode: Int, val resumeMs: Long = 0L)

/**
 * d8：「影视」内容模式的仓库（单例）。网络复用 [PluginRepository.http]（同一 Cookie / 超时设置），
 * 持久化在 files/plugins/vod_sites.json、vod_history.json，当前站点记在 plugin_sources 偏好里。
 * 只请求用户自己添加的接口；App 不内置任何地址。
 */
class VodRepository private constructor(private val app: Context) {
    private val plugin = PluginRepository.get(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dir = File(app.filesDir, "plugins").apply { mkdirs() }
    private val prefs = app.getSharedPreferences("plugin_sources", Context.MODE_PRIVATE)
    private val writeLock = Mutex()

    /** 番剧元数据（Bangumi）；动漫页面也用它。 */
    val bangumi = BangumiClient(plugin.http)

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
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private var homeJob: Job? = null
    private var categoryJob: Job? = null
    private var searchJobs: List<Job> = emptyList()
    private var detailJob: Job? = null

    init {
        scope.launch {
            load()
            _loaded.value = true
        }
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
     * 添加：输入可以是苹果CMS 接口地址、TVBox 配置地址，或粘贴的 TVBox 配置 JSON。
     * 地址先请求一次：返回 TVBox 配置就导入其中的苹果CMS 站点，返回苹果CMS JSON 就作为单个接口添加。
     */
    suspend fun addSource(input: String, name: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = input.trim()
            require(trimmed.isNotEmpty()) { "请填写接口地址或粘贴 TVBox 配置" }
            val isUrl = trimmed.lines().size == 1 && (trimmed.startsWith("http://") || trimmed.startsWith("https://"))
            val now = System.currentTimeMillis()
            if (!isUrl) {
                val imported = VodParser.parseTvBox(trimmed, "", ::idOf, now)
                return@runCatching merge(imported)
            }
            val text = plugin.fetchText(trimmed, emptyMap())
            if (VodParser.isTvBoxConfig(text)) {
                merge(VodParser.parseTvBox(text, trimmed, ::idOf, now))
            } else {
                // 当作苹果CMS 接口：能解析出分类或列表才算有效。
                val classes = runCatching { VodParser.parseClasses(text) }.getOrNull()
                val listed = runCatching { VodParser.parsePage(text, "") }.getOrNull()
                if (classes == null && listed == null) {
                    // 有的接口根地址不返回 JSON，补 ?ac=list 再试一次。
                    VodParser.parseClasses(plugin.fetchText(VodParser.listUrl(trimmed), emptyMap()))
                }
                val site = VodSite(idOf(trimmed), name.trim().ifEmpty { hostOf(trimmed) }, trimmed, "", true, now)
                _sites.update { list -> if (list.any { it.api == site.api }) list else list + site }
                persistSites()
                loadHome(force = true)
                "已添加「${site.name}」"
            }
        }
    }

    private suspend fun merge(imported: TvBoxImport): String {
        require(imported.sites.isNotEmpty()) {
            if (imported.skipped > 0) "配置里的 ${imported.skipped} 个站点都不是苹果CMS JSON 接口（XML / 爬虫站点暂不支持）" else "配置里没有可用站点"
        }
        val before = _sites.value.map { it.api }.toSet()
        val added = imported.sites.filter { it.api !in before }
        _sites.update { it + added }
        persistSites()
        loadHome(force = true)
        return "导入 ${added.size} 个站点" + (if (imported.sites.size > added.size) "，${imported.sites.size - added.size} 个已存在" else "") +
            (if (imported.skipped > 0) "，跳过 ${imported.skipped} 个不支持的站点" else "")
    }

    fun setSiteEnabled(id: String, enabled: Boolean) {
        _sites.update { list -> list.map { if (it.id == id) it.copy(enabled = enabled) else it } }
        scope.launch { persistSites() }
        loadHome(force = true)
    }

    fun deleteSite(id: String) {
        _sites.update { list -> list.filterNot { it.id == id } }
        scope.launch { persistSites() }
        loadHome(force = true)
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
        homeJob = scope.launch {
            try {
                val classes = VodParser.parseClasses(plugin.fetchText(VodParser.listUrl(site.api), emptyMap()))
                val shown = listOf(VodCategory("", "最近更新")) + classes.take(HomeRows)
                _home.value = VodHomeUi(site.id, classes, loading = false, rows = shown.associate { it.id to VodRowState() })
                shown.forEach { category ->
                    launch {
                        val row = try {
                            VodRowState(loading = false, items = VodParser.parsePage(
                                plugin.fetchText(VodParser.categoryUrl(site.api, category.id, 1), emptyMap()), site.id).items)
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
        categoryJob = scope.launch {
            try {
                val page = VodParser.parsePage(plugin.fetchText(VodParser.categoryUrl(site.api, category.id, ui.page + 1), emptyMap()), site.id)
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
        val targets = _sites.value.filter { (it.enabled || it.id == onlySite) && (onlySite == null || it.id == onlySite) }
        _search.value = VodSearchUi(keyword, targets.associate { it.id to VodRowState() })
        searchJobs = targets.map { site ->
            scope.launch {
                val row = try {
                    VodRowState(loading = false, items = VodParser.parsePage(plugin.fetchText(VodParser.searchUrl(site.api, keyword), emptyMap()), site.id).items)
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

    fun openVod(item: VodItem, preferredRoad: Int = 0) {
        detailJob?.cancel()
        _detail.value = VodDetailUi(item = item, loading = item.roads.isEmpty(), road = preferredRoad)
        val site = siteOf(item.siteId)
        if (site == null) {
            _detail.value = VodDetailUi(item, error = "站点已删除")
            return
        }
        detailJob = scope.launch {
            val next = try {
                val full = VodParser.parsePage(plugin.fetchText(VodParser.detailUrl(site.api, item.id), emptyMap()), site.id).items.firstOrNull()
                when {
                    full == null -> VodDetailUi(item, error = "没有找到这部影片的详情")
                    full.roads.isEmpty() -> VodDetailUi(merged(item, full), error = "没有可播放的线路")
                    else -> VodDetailUi(merged(item, full), road = preferredRoad.coerceIn(0, full.roads.size - 1))
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                VodDetailUi(item, error = e.message ?: "加载失败")
            }
            _detail.update { if (it.item?.key == item.key) next else it }
        }
    }

    private fun merged(list: VodItem, full: VodItem) = full.copy(pic = full.pic.ifBlank { list.pic }, remarks = full.remarks.ifBlank { list.remarks })

    fun selectRoad(road: Int) = _detail.update { it.copy(road = road) }

    fun playVod(item: VodItem, road: Int, episode: Int) {
        val roads = item.roads
        val history = _history.value.firstOrNull { it.id == item.key }
        val resume = if (history != null && history.road == road && history.episode == episode &&
            (history.durationMs <= 0 || history.positionMs < history.durationMs - 5_000)) history.positionMs else 0L
        _play.value = VodPlayRequest(item, roads, road, episode, resume)
    }

    fun switchEpisode(episode: Int) {
        val current = _play.value ?: return
        val count = current.roads.getOrNull(current.road)?.episodes?.size ?: return
        if (episode !in 0 until count) return
        _play.value = current.copy(episode = episode, resumeMs = 0L)
    }

    fun switchRoad(road: Int) {
        val current = _play.value ?: return
        if (road !in current.roads.indices) return
        _play.value = current.copy(road = road, episode = current.episode.coerceAtMost(current.roads[road].episodes.size - 1), resumeMs = 0L)
    }

    fun recordProgress(request: VodPlayRequest, positionMs: Long, durationMs: Long) {
        val episode = request.roads.getOrNull(request.road)?.episodes?.getOrNull(request.episode) ?: return
        val entry = VodHistoryEntry(request.item.siteId, request.item.id, request.item.name, request.item.pic, request.road, request.episode,
            episode.name, positionMs, durationMs, System.currentTimeMillis())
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
                VodSite(o.getString("id"), o.optString("name"), o.getString("api"), o.optString("origin"), o.optBoolean("enabled", true), o.optLong("addedAt"))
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
            .put("enabled", it.enabled).put("addedAt", it.addedAt)) }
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
        private const val MaxHistory = 200

        @Volatile private var instance: VodRepository? = null

        fun get(context: Context): VodRepository = instance ?: synchronized(this) {
            instance ?: VodRepository(context.applicationContext).also { instance = it }
        }
    }
}
