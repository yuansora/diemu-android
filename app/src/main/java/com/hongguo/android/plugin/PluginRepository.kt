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
)

/** 当前直播：频道与可上下切换的频道序列。 */
data class TvPlayRequest(val channels: List<TvChannelRef>, val index: Int)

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
        .followRedirects(true)
        .cookieJar(WebViewCookieJar)
        .build()

    private val _contentMode = MutableStateFlow(ContentMode.parse(prefs.getString(KEY_MODE, null)))
    val contentMode: StateFlow<ContentMode> = _contentMode.asStateFlow()

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()
    private val _channels = MutableStateFlow<Map<String, List<M3uChannel>>>(emptyMap())
    val channels: StateFlow<Map<String, List<M3uChannel>>> = _channels.asStateFlow()
    private val _favorites = MutableStateFlow<List<String>>(emptyList())
    val favorites: StateFlow<List<String>> = _favorites.asStateFlow()
    private val _recents = MutableStateFlow<List<String>>(emptyList())
    val recents: StateFlow<List<String>> = _recents.asStateFlow()
    private val _deadChannels = MutableStateFlow<Set<String>>(emptySet())
    val deadChannels: StateFlow<Set<String>> = _deadChannels.asStateFlow()
    private val _epg = MutableStateFlow<Map<String, List<EpgProgramme>>>(emptyMap())
    val epg: StateFlow<Map<String, List<EpgProgramme>>> = _epg.asStateFlow()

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
    private val _tvPlay = MutableStateFlow<TvPlayRequest?>(null)
    val tvPlay: StateFlow<TvPlayRequest?> = _tvPlay.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /** 「发现」里点了某条规则：下一次打开动漫搜索时只在这条规则里搜。 */
    @Volatile var pendingAnimeScope: String? = null
    /** d8：首页「每日放送」点按后要直接搜的片名（搜索页取走即清空）。 */
    @Volatile var pendingAnimeQuery: String? = null

    /** 「发现」里点了某个电视分组：首页频道列表切到该分组。 */
    val tvGroupRequest = MutableStateFlow<String?>(null)

    private var searchJobs: List<Job> = emptyList()
    private var detailJob: Job? = null
    private val epgLoaded = HashMap<String, Long>()

    init {
        scope.launch {
            load()
            _loaded.value = true
            autoCheckRepos()
        }
    }

    // ---------------- 内容模式 ----------------

    fun setContentMode(mode: ContentMode) {
        _contentMode.value = mode
        prefs.edit().putString(KEY_MODE, mode.name).apply()
    }

    // ---------------- 电视 ----------------

    fun channelRefs(): List<TvChannelRef> = _playlists.value.flatMap { playlist ->
        _channels.value[playlist.id].orEmpty().map { TvChannelRef(playlist.id, it) }
    }

    fun refOf(id: String): TvChannelRef? {
        val playlistId = id.substringBefore('|')
        val url = id.substringAfter('|')
        return _channels.value[playlistId]?.firstOrNull { it.url == url }?.let { TvChannelRef(playlistId, it) }
    }

    suspend fun addPlaylist(input: String, name: String): Result<Playlist> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = input.trim()
            require(trimmed.isNotEmpty()) { "请输入播放列表地址或内容" }
            val isUrl = trimmed.lines().size == 1 && (trimmed.startsWith("http://") || trimmed.startsWith("https://"))
            val text = if (isUrl) fetchText(trimmed, emptyMap()) else trimmed
            val parsed = M3uParser.parse(text)
            require(parsed.channels.isNotEmpty()) { "没有在内容里找到频道" }
            val id = UUID.randomUUID().toString().take(8)
            val playlist = Playlist(
                id = id,
                name = name.trim().ifEmpty { if (isUrl) trimmed.substringAfterLast('/').substringBefore('?').ifEmpty { "直播源" } else "粘贴的直播源" },
                url = if (isUrl) trimmed else "",
                epgUrl = parsed.epgUrl,
                channelCount = parsed.channels.size,
                updatedAt = System.currentTimeMillis(),
            )
            File(dir, "playlist_$id.m3u").writeText(text)
            _channels.update { it + (id to parsed.channels) }
            _playlists.update { it + playlist }
            persistPlaylists()
            playlist
        }
    }

    suspend fun refreshPlaylist(id: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val playlist = _playlists.value.firstOrNull { it.id == id } ?: error("直播源不存在")
            require(playlist.url.isNotEmpty()) { "粘贴的直播源没有地址，无法刷新" }
            val text = fetchText(playlist.url, emptyMap())
            val parsed = M3uParser.parse(text)
            require(parsed.channels.isNotEmpty()) { "没有在内容里找到频道" }
            File(dir, "playlist_$id.m3u").writeText(text)
            _channels.update { it + (id to parsed.channels) }
            _playlists.update { list ->
                list.map {
                    if (it.id == id) it.copy(channelCount = parsed.channels.size, updatedAt = System.currentTimeMillis(),
                        epgUrl = it.epgUrl.ifEmpty { parsed.epgUrl }) else it
                }
            }
            _deadChannels.update { set -> set.filterNot { it.startsWith("$id|") }.toSet() }
            epgLoaded.remove(id)
            persistPlaylists()
            parsed.channels.size
        }
    }

    fun deletePlaylist(id: String) {
        _playlists.update { list -> list.filterNot { it.id == id } }
        _channels.update { it - id }
        _favorites.update { list -> list.filterNot { it.startsWith("$id|") } }
        _recents.update { list -> list.filterNot { it.startsWith("$id|") } }
        _epg.update { map -> map.filterKeys { !it.startsWith("$id|") } }
        scope.launch {
            File(dir, "playlist_$id.m3u").delete()
            persistPlaylists(); persistTvState()
        }
    }

    fun setPlaylistEpg(id: String, epgUrl: String) {
        _playlists.update { list -> list.map { if (it.id == id) it.copy(epgUrl = epgUrl.trim()) else it } }
        epgLoaded.remove(id)
        scope.launch { persistPlaylists() }
    }

    fun toggleFavorite(ref: TvChannelRef) {
        _favorites.update { list -> if (ref.id in list) list - ref.id else listOf(ref.id) + list }
        scope.launch { persistTvState() }
    }

    fun markRecent(ref: TvChannelRef) {
        _recents.update { list -> (listOf(ref.id) + (list - ref.id)).take(MAX_RECENTS) }
        scope.launch { persistTvState() }
    }

    fun markDead(ref: TvChannelRef, dead: Boolean) {
        _deadChannels.update { if (dead) it + ref.id else it - ref.id }
    }

    fun clearRecents() {
        _recents.value = emptyList()
        scope.launch { persistTvState() }
    }

    /** 读取各直播源的节目单（每个源 6 小时内只读一次）。 */
    fun loadEpgIfNeeded() {
        val now = System.currentTimeMillis()
        _playlists.value.filter { it.epgUrl.isNotBlank() }.forEach { playlist ->
            val last = epgLoaded[playlist.id]
            if (last != null && now - last < EPG_TTL_MS) return@forEach
            epgLoaded[playlist.id] = now
            scope.launch {
                runCatching {
                    val channels = _channels.value[playlist.id].orEmpty()
                    val wanted = HashMap<String, MutableList<String>>()
                    channels.forEach { channel ->
                        val ref = TvChannelRef(playlist.id, channel).id
                        listOf(channel.tvgId, channel.tvgName, channel.name).filter { it.isNotBlank() }.forEach { key ->
                            wanted.getOrPut(key.lowercase()) { ArrayList() }.let { if (ref !in it) it += ref }
                        }
                    }
                    val request = Request.Builder().url(playlist.epgUrl).header("User-Agent", KazumiRuleEngine.DEFAULT_USER_AGENT).build()
                    val programmes = http.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) throw IOException("节目单 HTTP ${response.code}")
                        val body = response.body ?: throw IOException("节目单为空")
                        maybeGunzip(body.byteStream()).use { stream ->
                            XmltvParser.parse(stream, wanted, now - 12 * HOUR_MS, now + 36 * HOUR_MS)
                        }
                    }
                    _epg.update { map -> map.filterKeys { !it.startsWith("${playlist.id}|") } + programmes }
                }.onFailure { if (it is CancellationException) throw it; epgLoaded.remove(playlist.id) }
            }
        }
    }

    fun playTv(channels: List<TvChannelRef>, index: Int) {
        _tvPlay.value = TvPlayRequest(channels, index.coerceIn(0, (channels.size - 1).coerceAtLeast(0)))
        channels.getOrNull(index)?.let(::markRecent)
    }

    fun switchTv(delta: Int) {
        val current = _tvPlay.value ?: return
        if (current.channels.isEmpty()) return
        val next = Math.floorMod(current.index + delta, current.channels.size)
        _tvPlay.value = current.copy(index = next)
        markRecent(current.channels[next])
    }

    // ---------------- 动漫规则 ----------------

    data class ImportResult(val message: String, val repoUrl: String? = null)

    /** 导入：规则 JSON 文本、单条规则地址，或规则仓库 index.json 地址。 */
    suspend fun importRules(input: String): Result<ImportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = input.trim()
            require(trimmed.isNotEmpty()) { "请输入规则 JSON 或地址" }
            if (trimmed.startsWith("{")) {
                val rule = KazumiRuleEngine.parseRule(trimmed)
                installRule(rule, repoUrl = "", sourceUrl = "")
                return@runCatching ImportResult("已导入规则「${rule.name}」")
            }
            require(trimmed.startsWith("http://") || trimmed.startsWith("https://")) { "无法识别：请粘贴规则 JSON，或填写规则 / 仓库地址" }
            val text = fetchText(trimmed, emptyMap()).trim().removePrefix("\uFEFF")
            if (text.startsWith("[")) {
                val entries = KazumiRuleEngine.parseIndex(text)
                require(entries.isNotEmpty()) { "规则仓库里没有规则" }
                val repo = RuleRepo(trimmed, entries, System.currentTimeMillis())
                _repos.update { list -> list.filterNot { it.indexUrl == trimmed } + repo }
                persistRepos()
                ImportResult("已添加规则仓库（${entries.size} 条规则）", repoUrl = trimmed)
            } else {
                val rule = KazumiRuleEngine.parseRule(text)
                installRule(rule, repoUrl = "", sourceUrl = trimmed)
                ImportResult("已导入规则「${rule.name}」")
            }
        }
    }

    suspend fun importFromRepo(repoUrl: String, names: List<String>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            var count = 0
            var lastError: Throwable? = null
            for (name in names) {
                try {
                    val url = KazumiRuleEngine.ruleUrlInRepo(repoUrl, name)
                    val rule = KazumiRuleEngine.parseRule(fetchText(url, emptyMap()))
                    installRule(rule, repoUrl = repoUrl, sourceUrl = url)
                    count++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                }
            }
            if (count == 0 && lastError != null) throw lastError
            count
        }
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
        val targets = _rules.value.filter { it.enabled && (onlyRule == null || it.rule.name == onlyRule) }.map { it.rule }
        _animeSearch.value = AnimeSearchUi(keyword, targets.associate { it.name to RuleSearchState(loading = true) })
        searchJobs = targets.map { rule ->
            scope.launch {
                val state = try {
                    if (!rule.supported) RuleSearchState(loading = false, error = "暂不支持此规则的 API 模式")
                    else {
                        val parse = KazumiRuleEngine.parseSearch(requestSearch(rule, keyword), rule)
                        RuleSearchState(loading = false, items = parse.items, captcha = parse.captcha)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    RuleSearchState(loading = false, error = e.readable())
                }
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
                val parse = KazumiRuleEngine.parseSearch(requestSearch(rule, keyword), rule)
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
                val roads = KazumiRuleEngine.parseChapters(html, rule)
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
        val rules = _rules.value.filter { it.enabled || it.rule.name == pinnedItem?.ruleName }.map { it.rule }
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
                        else -> {
                            var captcha = false
                            val item = pinned ?: run {
                                val parse = KazumiRuleEngine.parseSearch(requestSearch(rule, keyword), rule)
                                captcha = parse.captcha
                                bestAnimeMatch(keyword, parse.items)
                            }
                            if (item == null) AnimeSourceState(rule.name, loading = false, captcha = captcha)
                            else {
                                // 先把「找到了」放出去（卡片立即出现标题），再读线路与选集。
                                publishSource(keyword, AnimeSourceState(rule.name, loading = true, item = item))
                                val roads = KazumiRuleEngine.parseChapters(
                                    fetchText(KazumiRuleEngine.chapterUrl(rule, item.src), KazumiRuleEngine.headers(rule)), rule)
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
                        fetchText(KazumiRuleEngine.chapterUrl(rule, item.src), KazumiRuleEngine.headers(rule)), rule)
                    AnimeSourceState(ruleName, loading = false, item = item, roads = roads, error = if (roads.isEmpty()) "没有读到剧集" else null)
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                AnimeSourceState(ruleName, loading = false, error = e.readable())
            }
            publishSource(keyword, state)
        }
    }

    fun playAnime(item: AnimeSearchItem, roads: List<AnimeRoad>, road: Int, episode: Int) {
        val history = _animeHistory.value.firstOrNull { it.id == animeHistoryId(item.ruleName, item.src) }
        val resume = if (history != null && history.road == road && history.episode == episode &&
            (history.durationMs <= 0 || history.positionMs < history.durationMs - 5_000)) history.positionMs else 0L
        _animePlay.value = AnimePlayRequest(item, roads, road, episode, resume)
    }

    fun switchEpisode(episode: Int) {
        val current = _animePlay.value ?: return
        val count = current.roads.getOrNull(current.road)?.episodes?.size ?: return
        if (episode !in 0 until count) return
        _animePlay.value = current.copy(episode = episode, resumeMs = 0L)
    }

    fun recordAnimeProgress(request: AnimePlayRequest, positionMs: Long, durationMs: Long) {
        val episode = request.roads.getOrNull(request.road)?.episodes?.getOrNull(request.episode) ?: return
        val entry = AnimeHistoryEntry(request.item.ruleName, request.item.name, request.item.src, request.road, request.episode,
            episode.name, positionMs, durationMs, System.currentTimeMillis())
        _animeHistory.update { list -> (listOf(entry) + list.filterNot { it.id == entry.id }).take(MAX_HISTORY) }
        scope.launch { persistAnimeHistory() }
    }

    fun removeAnimeHistory(id: String) {
        _animeHistory.update { list -> list.filterNot { it.id == id } }
        scope.launch { persistAnimeHistory() }
    }

    fun clearAnimeHistory() {
        _animeHistory.value = emptyList()
        scope.launch { persistAnimeHistory() }
    }

    // ---------------- 网络 ----------------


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
        readJson("playlists.json")?.let { text ->
            val array = JSONArray(text)
            val list = ArrayList<Playlist>()
            val channels = HashMap<String, List<M3uChannel>>()
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val p = Playlist(o.getString("id"), o.optString("name"), o.optString("url"), o.optString("epgUrl"),
                    o.optInt("channelCount"), o.optLong("updatedAt"))
                list += p
                val file = File(dir, "playlist_${p.id}.m3u")
                channels[p.id] = if (file.exists()) runCatching { M3uParser.parse(file.readText()).channels }.getOrDefault(emptyList()) else emptyList()
            }
            _channels.value = channels
            _playlists.value = list
        }
        readJson("tv_state.json")?.let { text ->
            val o = JSONObject(text)
            _favorites.value = o.optJSONArray("favorites").strings()
            _recents.value = o.optJSONArray("recents").strings()
        }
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

    private suspend fun persistPlaylists() = writeJson("playlists.json", JSONArray().apply {
        _playlists.value.forEach { p ->
            put(JSONObject().put("id", p.id).put("name", p.name).put("url", p.url).put("epgUrl", p.epgUrl)
                .put("channelCount", p.channelCount).put("updatedAt", p.updatedAt))
        }
    }.toString())

    private suspend fun persistTvState() = writeJson("tv_state.json", JSONObject()
        .put("favorites", JSONArray(_favorites.value)).put("recents", JSONArray(_recents.value)).toString())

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
        private const val KEY_AUTO_CHECK = "repo_auto_check_at"
        private const val MAX_RECENTS = 20
        private const val MAX_HISTORY = 200
        private const val HOUR_MS = 3_600_000L
        private const val DAY_MS = 24 * HOUR_MS
        private const val EPG_TTL_MS = 6 * HOUR_MS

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
    val scored = items.map { it to BangumiParser.similarity(title, it.name) }
    val best = scored.maxByOrNull { it.second }!!
    return if (best.second > 0.3) best.first else items.first()
}
