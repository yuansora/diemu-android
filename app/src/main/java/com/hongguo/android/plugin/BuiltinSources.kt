// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import android.content.Context
import com.hongguo.android.RemoteAdminCache
import com.hongguo.android.RemoteAdminResource
import org.json.JSONObject

/** 一个内置影视站点（苹果CMS JSON 接口）。[from] = 最初筛自哪份 TVBox 配置；[unverifiedOnSandbox] = 沙箱未做完整体检，待手机端活体体检，先排在已验通站之后。 */
data class BuiltinSite(
    val name: String,
    val api: String,
    val from: String = "",
    val unverifiedOnSandbox: Boolean = false,
    val note: String = "",
    val addedIn: Int = 1,
    val enabledByDefault: Boolean = true,
    val excludedTypes: Set<String> = emptySet(),
)

/** 内置规则仓库里的一条规则文件；[supported] = 当前 XPath 引擎是否支持（首启只装支持的）；[rank] = 自动安装顺序（越小越靠前，默认最大）。 */
data class BuiltinRuleFile(val name: String, val file: String, val supported: Boolean, val rank: Int = Int.MAX_VALUE)

data class BuiltinRuleRepo(val name: String, val indexUrl: String, val assetDir: String, val rules: List<BuiltinRuleFile>)

data class BuiltinManifest(
    val version: Int,
    val generatedAt: String,
    val sites: List<BuiltinSite>,
    val ruleRepos: List<BuiltinRuleRepo>,
    // 旧清单用同一版本；单独更新影视站时不触发动漫规则重装。
    val vodVersion: Int = version,
)

/**
 * 「内置精选源」：放在 assets/builtin_sources/ 里的一批预先筛选好的苹果CMS 站点与 Kazumi 规则
 * （只收公开的苹果CMS JSON 接口，不含任何 jar 爬虫；规则已剔除 R18 / 成人 / 引流条目）。
 *
 * 首次启动时由 [VodRepository] 与 [PluginRepository] 各导入一次并记下版本号（plugin_sources 偏好里的
 * builtin_vod_version / builtin_rule_version）；之后即使用户把内置源全部关掉或删掉，也不会自动恢复。
 * 清单版本升级时（例如 v1 → v2 换掉失效的影视站、v2 → v3 重筛失效的动漫规则），[planVodUpdate] 只替换
 * origin 为 [SITE_ORIGIN] 的旧内置站点、[planRuleUpdate] 只替换 [InstalledRule.builtin] 的旧内置规则，
 * 用户自己添加的站点 / 规则原样保留。
 * 这里只放解析与纯逻辑，便于单测。
 */
object BuiltinSources {
    const val ASSET_DIR = "builtin_sources"
    const val MANIFEST_ASSET = "$ASSET_DIR/manifest.json"
    const val PREFS = "plugin_sources"
    const val KEY_VOD_VERSION = "builtin_vod_version"
    const val KEY_RULE_VERSION = "builtin_rule_version"
    /** 内置站点的 [VodSite.origin]，源管理里据此显示「内置精选」。 */
    const val SITE_ORIGIN = "内置精选"

    /** v1 / v2 清单随包的两个规则仓库地址（老版本装下的内置规则没有 builtin 标记，升级时按仓库 + 名单推断）。 */
    val LEGACY_REPO_URLS: Set<String> = setOf(
        "https://raw.githubusercontent.com/Predidit/KazumiRules/main/index.json",
        "https://raw.githubusercontent.com/AzlmZ-del/Kazumi-Plus-Rules/main/index.json",
    )

    /** v1 清单首启自动安装过的 24 条规则（v2 升级时 `storedVersion > 0` 不重装，所以老用户装的就是这批）。 */
    val LEGACY_BUILTIN_RULES: Set<String> = setOf(
        "7sefun", "AGE", "DM84", "Fantuan", "LMM", "mifun", "mutefun",
        "Akianime", "Anime1", "BILFUN", "MuteFun", "MX动漫", "omofuna", "omofuni",
        "兄弟影视", "动漫MIKU", "动漫共和国", "动漫巴士", "吥哩吥哩", "喵次元",
        "嘀哩嘀哩", "海星动漫", "饭团动漫", "黑猫动漫",
    )

    /** 老版本（persist 里没有 builtin 字段）的已装规则是否属于当时内置自动安装的那批。用户自己粘进来的规则不算。 */
    fun isLegacyBuiltinRule(name: String, repoUrl: String): Boolean = repoUrl in LEGACY_REPO_URLS && name in LEGACY_BUILTIN_RULES

    /** 解析 manifest.json；字段不全或类型不对时抛异常（调用方用 runCatching 兜底）。 */
    fun parseManifest(json: String): BuiltinManifest {
        val obj = JSONObject(json.trim().removePrefix("\uFEFF"))
        val sites = obj.optJSONArray("sites")?.let { array ->
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val api = o.optString("api").trim()
                if (!api.startsWith("http://") && !api.startsWith("https://")) return@mapNotNull null
                BuiltinSite(o.optString("name").trim().ifEmpty { api }, api, o.optString("from").trim(),
                    o.optBoolean("unverifiedOnSandbox", false), o.optString("note").trim(),
                    addedIn = o.optInt("addedIn", 1), enabledByDefault = o.optBoolean("enabledByDefault", true),
                    excludedTypes = o.optJSONArray("excludedTypes")?.let { types ->
                        (0 until types.length()).map { types.optString(it).trim() }.filter { it.isNotEmpty() }.toSet()
                    }.orEmpty())
            }
        }.orEmpty()
        val repos = obj.optJSONArray("ruleRepos")?.let { array ->
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val indexUrl = o.optString("indexUrl").trim()
                val assetDir = o.optString("assetDir").trim()
                if (indexUrl.isEmpty() || assetDir.isEmpty()) return@mapNotNull null
                val rules = o.optJSONArray("rules")?.let { arr ->
                    (0 until arr.length()).mapNotNull { j ->
                        val r = arr.optJSONObject(j) ?: return@mapNotNull null
                        val name = r.optString("name").trim()
                        val file = r.optString("file").trim()
                        if (name.isEmpty() || file.isEmpty()) null else BuiltinRuleFile(name, file, r.optBoolean("supported", false), r.optInt("rank", Int.MAX_VALUE))
                    }
                }.orEmpty()
                BuiltinRuleRepo(o.optString("name").trim().ifEmpty { indexUrl }, indexUrl, assetDir, rules)
            }
        }.orEmpty()
        val version = obj.optInt("version", 0)
        return BuiltinManifest(version, obj.optString("generatedAt").trim(), sites, repos, obj.optInt("vodVersion", version))
    }

    /**
     * 是否该做这次首启导入：之前没导入过，或清单版本比记下的新。
     * 只要版本号已经记下（哪怕用户后来删光了内置源），[shouldImport] 就为 false，不会自动恢复。
     */
    fun shouldImport(storedVersion: Int, manifestVersion: Int): Boolean = manifestVersion > 0 && storedVersion < manifestVersion

    /** 一次内置影视站点的导入 / 升级计划：[removeIds] = 要移除的旧内置站点 id，[add] = 要新增的站点。 */
    data class BuiltinVodUpdate(val removeIds: Set<String>, val add: List<VodSite>) {
        val isEmpty: Boolean get() = removeIds.isEmpty() && add.isEmpty()
    }

    /**
     * 首启 / 清单升级时内置影视站点的变更计划（纯函数）：
     *  - 首次导入（storedVersion == 0）：只在用户还没有任何已存站点时导入整份清单；
     *  - 清单升级（0 < storedVersion < manifest.vodVersion）：只替换 origin == [SITE_ORIGIN] 的旧内置站点
     *    （比如 v1 里实测失效的 26 个站），用户自己手动添加 / 导入的站点绝不删除；
     *    若旧的内置站点已被用户全部删掉，则不再自动加回来；
     *  - 升级时仍旧留在新清单里的内置站点（id 相同）沿用用户原来的启用 / 停用开关。
     */
    fun planVodUpdate(manifest: BuiltinManifest, storedVersion: Int, existing: List<VodSite>, now: Long, idOf: (String) -> String): BuiltinVodUpdate {
        if (!shouldImport(storedVersion, manifest.vodVersion)) return BuiltinVodUpdate(emptySet(), emptyList())
        val builtins = existing.filter { it.origin == SITE_ORIGIN }
        if (storedVersion <= 0) {
            // 老用户已有自己的站点（或已存过数据）：不动用户数据，一个也不加。
            if (existing.isNotEmpty()) return BuiltinVodUpdate(emptySet(), emptyList())
        } else if (builtins.isEmpty()) {
            // 用户已把内置站点全删了：升级也不自动恢复。
            return BuiltinVodUpdate(emptySet(), emptyList())
        }
        // v8 只追加新站。已删除的旧站不重建，保留原列表顺序、时间和开关。
        val appendOnly = storedVersion == 7 && manifest.vodVersion == 8
        val oldById = builtins.associateBy { it.id }
        val userApis = existing.filter { it.origin != SITE_ORIGIN }.map { it.api }.toSet()
        // 已验通站先排，待手机体检（unverifiedOnSandbox）的站稳定地排在它们后面；手机端体检通过后由 VodHealthManager 按实测延迟升序。
        val ordered = manifest.sites.distinctBy { it.api }.sortedBy { if (it.unverifiedOnSandbox) 1 else 0 }
        val add = ordered.filter { site ->
            site.api !in userApis && (!appendOnly || (site.addedIn > storedVersion && idOf(site.api) !in oldById))
        }.map { s ->
            val id = idOf(s.api)
            VodSite(id, s.name, s.api, SITE_ORIGIN, oldById[id]?.enabled ?: s.enabledByDefault, now, VodFormat.JSON,
                unverifiedOnSandbox = s.unverifiedOnSandbox)
        }
        return BuiltinVodUpdate(if (appendOnly) emptySet() else oldById.keys, add)
    }

    /** 内置规则仓库（沿用自带的 index.json 快照条目；读不到索引的仓库跳过）。 */
    fun ruleRepos(manifest: BuiltinManifest, loadIndex: (BuiltinRuleRepo) -> String?): List<RuleRepo> =
        manifest.ruleRepos.mapNotNull { repo ->
            val text = loadIndex(repo) ?: return@mapNotNull null
            val entries = runCatching { KazumiRuleEngine.parseIndex(text) }.getOrNull() ?: return@mapNotNull null
            if (entries.isEmpty()) return@mapNotNull null
            RuleRepo(repo.indexUrl, entries, System.currentTimeMillis())
        }

    data class RuleToInstall(val rule: KazumiRule, val repoUrl: String, val sourceUrl: String, val enabled: Boolean = true)

    /**
     * 自动安装的规则：只装当前 XPath 引擎支持的规则（[existingNames] 里已有的跳过——两个仓库有同名规则，
     * 比如 AGE，先出现的那个生效），按清单里的 [BuiltinRuleFile.rank] 排序（越小越靠前，同 rank 保持清单顺序）。
     */
    fun rulesToInstall(
        manifest: BuiltinManifest,
        existingNames: Set<String>,
        loadRule: (BuiltinRuleRepo, BuiltinRuleFile) -> String?,
    ): List<RuleToInstall> {
        val seen = existingNames.toMutableSet()
        val out = ArrayList<Pair<Pair<Int, Int>, RuleToInstall>>()
        var seq = 0
        for (repo in manifest.ruleRepos) {
            for (entry in repo.rules) {
                if (!entry.supported || entry.name in seen) continue
                val text = loadRule(repo, entry) ?: continue
                val rule = runCatching { KazumiRuleEngine.parseRule(text) }.getOrNull() ?: continue
                if (!rule.supported) continue // 清单标记与规则内容不一致时以规则内容为准
                seen += rule.name
                out.add((entry.rank to seq++) to RuleToInstall(rule, repo.indexUrl, KazumiRuleEngine.ruleUrlInRepo(repo.indexUrl, rule.name)))
            }
        }
        return out.sortedWith(compareBy({ it.first.first }, { it.first.second })).map { it.second }
    }

    /** 一次内置规则的导入 / 升级计划：[removeNames] = 要移除的旧内置规则名，[add] = 要新增的规则（含保留的启停）。 */
    data class BuiltinRuleUpdate(val removeNames: Set<String>, val add: List<RuleToInstall>) {
        val isEmpty: Boolean get() = removeNames.isEmpty() && add.isEmpty()
    }

    /**
     * 首启 / 清单升级时内置动漫规则的变更计划（纯函数，对照 [planVodUpdate]）：
     *  - 首次导入（storedVersion == 0）：只在用户还没有任何已装规则（和外部仓库）时安装整份清单；
     *  - 清单升级（0 < storedVersion < manifest.version）：只替换 [InstalledRule.builtin] 的旧内置规则
     *    （比如 v1 那 24 条里失效的一批），用户自己粘贴 / 从别的仓库导入的规则绝不删除（同名也不覆盖）；
     *    若旧的内置规则已被用户全部删掉，则不再自动加回来；
     *  - 升级时仍旧留在新清单里的规则（同名）沿用用户原来的启用 / 停用开关。
     */
    fun planRuleUpdate(
        manifest: BuiltinManifest,
        storedVersion: Int,
        existing: List<InstalledRule>,
        loadRule: (BuiltinRuleRepo, BuiltinRuleFile) -> String?,
    ): BuiltinRuleUpdate {
        if (!shouldImport(storedVersion, manifest.version)) return BuiltinRuleUpdate(emptySet(), emptyList())
        val builtins = existing.filter { it.builtin }
        if (storedVersion <= 0) {
            if (existing.isNotEmpty()) return BuiltinRuleUpdate(emptySet(), emptyList())
        } else if (builtins.isEmpty()) {
            return BuiltinRuleUpdate(emptySet(), emptyList())
        }
        val userNames = existing.filter { !it.builtin }.map { it.rule.name }.toSet()
        val oldEnabled = builtins.associate { it.rule.name to it.enabled }
        val add = rulesToInstall(manifest, userNames) { repo, file -> loadRule(repo, file) }
            .map { it.copy(enabled = oldEnabled[it.rule.name] ?: it.enabled) }
        return BuiltinRuleUpdate(builtins.map { it.rule.name }.toSet(), add)
    }

    /** 同版沿用随包清单，保留随包单独升级过的 vodVersion。 */
    fun preferManifest(bundled: BuiltinManifest?, remote: BuiltinManifest?): BuiltinManifest? {
        if (remote == null || remote.version <= 0 || (remote.sites.isEmpty() && remote.ruleRepos.isEmpty())) return bundled
        return if (bundled == null || remote.version > bundled.version) remote else bundled
    }

    fun readManifest(context: Context): BuiltinManifest? {
        val bundled = readAsset(context, MANIFEST_ASSET)?.let { runCatching { parseManifest(it) }.getOrNull() }
        val remote = RemoteAdminCache.readJson(context, RemoteAdminResource.MANIFEST)
            ?.let { runCatching { parseManifest(it) }.getOrNull() }
        return preferManifest(bundled, remote)
    }

    /**
     * assets 里的实际路径：清单 / 规则仓库里的 assetDir（如 rules/plus）是相对 builtin_sources 的，
     * 真正打开 assets 时必须带 [ASSET_DIR] 前缀（v7 曾漏掉前缀导致内置规则一条都装不上）。
     */
    fun bundledAssetPath(path: String): String {
        val clean = path.trimStart('/')
        return if (clean.startsWith("$ASSET_DIR/")) clean else "$ASSET_DIR/$clean"
    }

    /** 读 assets 里的文本文件；文件不存在或读取失败返回 null。 */
    fun readAsset(context: Context, path: String): String? = runCatching {
        context.assets.open(bundledAssetPath(path)).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrNull()

    /** 规则仓库文件对应的 assets 相对路径（相对 builtin_sources/）。 */
    fun ruleAssetPath(repo: BuiltinRuleRepo, file: BuiltinRuleFile): String = "${repo.assetDir}/${file.file}"

    /** 规则仓库索引快照对应的 assets 相对路径（相对 builtin_sources/）。 */
    fun indexAssetPath(repo: BuiltinRuleRepo): String = "${repo.assetDir}/index.json"

    /**
     * 从 assets 把内置规则与仓库快照装进给定的列表（纯逻辑，便于单测）：
     *  - 首启 / 清单升级走 [planRuleUpdate]；
     *  - 版本已是当前清单但规则列表为空（v7 漏路径前缀导致一条都没装上）时做一次修复重装。
     * [loadAsset] 收到的路径与 [readAsset] 一致（相对 builtin_sources/ 的路径，由 [bundledAssetPath] 拼前缀）。
     */
    data class RuleInstallPlan(val plan: BuiltinRuleUpdate, val storedVersionForUpgrade: Int, val repaired: Boolean,
                               val repoSnapshots: List<RuleRepo>, val firstImport: Boolean)

    fun planRuleInstall(
        manifest: BuiltinManifest,
        storedVersion: Int,
        existingRules: List<InstalledRule>,
        existingRepos: List<RuleRepo>,
        loadAsset: (String) -> String?,
        now: Long,
        repairEmptyRules: Boolean = false,
    ): RuleInstallPlan {
        val repair = repairEmptyRules && storedVersion >= manifest.version && existingRules.isEmpty() && manifest.version > 0
        val effectiveStored = if (repair) 0 else storedVersion
        val plan = if (!shouldImport(effectiveStored, manifest.version)) BuiltinRuleUpdate(emptySet(), emptyList())
        else planRuleUpdate(manifest, effectiveStored, existingRules) { repo, file -> loadAsset(ruleAssetPath(repo, file)) }
        val snapshots = ruleRepos(manifest) { repo -> loadAsset(indexAssetPath(repo)) }
        val hadNo = existingRules.isEmpty() && existingRepos.isEmpty()
        return RuleInstallPlan(plan, storedVersion, repair, snapshots, firstImport = (effectiveStored <= 0) && hadNo)
    }
}
