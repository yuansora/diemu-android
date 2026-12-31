// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import android.content.Context
import org.json.JSONObject

/** 一个内置影视站点（苹果CMS JSON 接口）。[from] = 最初筛自哪份 TVBox 配置。 */
data class BuiltinSite(val name: String, val api: String, val from: String = "")

/** 内置规则仓库里的一条规则文件；[supported] = 当前 XPath 引擎是否支持（首启只装支持的）。 */
data class BuiltinRuleFile(val name: String, val file: String, val supported: Boolean)

data class BuiltinRuleRepo(val name: String, val indexUrl: String, val assetDir: String, val rules: List<BuiltinRuleFile>)

data class BuiltinManifest(
    val version: Int,
    val generatedAt: String,
    val sites: List<BuiltinSite>,
    val ruleRepos: List<BuiltinRuleRepo>,
)

/**
 * 「内置精选源」：放在 assets/builtin_sources/ 里的一批预先筛选好的苹果CMS 站点与 Kazumi 规则
 * （只收公开的苹果CMS JSON 接口，不含任何 jar 爬虫；规则已剔除 R18 / 成人 / 引流条目）。
 *
 * 首次启动时由 [VodRepository] 与 [PluginRepository] 各导入一次并记下版本号（plugin_sources 偏好里的
 * builtin_vod_version / builtin_rule_version）；之后即使用户把内置源全部关掉或删掉，也不会自动恢复。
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

    /** 解析 manifest.json；字段不全或类型不对时抛异常（调用方用 runCatching 兜底）。 */
    fun parseManifest(json: String): BuiltinManifest {
        val obj = JSONObject(json.trim().removePrefix("\uFEFF"))
        val sites = obj.optJSONArray("sites")?.let { array ->
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val api = o.optString("api").trim()
                if (!api.startsWith("http://") && !api.startsWith("https://")) return@mapNotNull null
                BuiltinSite(o.optString("name").trim().ifEmpty { api }, api, o.optString("from").trim())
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
                        if (name.isEmpty() || file.isEmpty()) null else BuiltinRuleFile(name, file, r.optBoolean("supported", false))
                    }
                }.orEmpty()
                BuiltinRuleRepo(o.optString("name").trim().ifEmpty { indexUrl }, indexUrl, assetDir, rules)
            }
        }.orEmpty()
        return BuiltinManifest(obj.optInt("version", 0), obj.optString("generatedAt").trim(), sites, repos)
    }

    /**
     * 是否该做这次首启导入：之前没导入过，或清单版本比记下的新。
     * 只要版本号已经记下（哪怕用户后来删光了内置源），[shouldImport] 就为 false，不会自动恢复。
     */
    fun shouldImport(storedVersion: Int, manifestVersion: Int): Boolean = manifestVersion > 0 && storedVersion < manifestVersion

    /** 首启要写入的影视站点：只在「还没导入过这个版本」且「用户没有任何已存站点」时给；已有数据时返回空。 */
    fun vodSitesToImport(manifest: BuiltinManifest, storedVersion: Int, existingCount: Int, now: Long, idOf: (String) -> String): List<VodSite> {
        if (!shouldImport(storedVersion, manifest.version) || existingCount > 0) return emptyList()
        return manifest.sites.distinctBy { it.api }.map { s ->
            VodSite(idOf(s.api), s.name, s.api, SITE_ORIGIN, true, now, VodFormat.JSON)
        }
    }

    /** 首启是否该导入规则 / 规则仓库：只在还没导入过这个版本、且用户没有任何规则和规则仓库时。 */
    fun shouldImportRules(manifest: BuiltinManifest, storedVersion: Int, existingRuleCount: Int, existingRepoCount: Int): Boolean =
        shouldImport(storedVersion, manifest.version) && existingRuleCount == 0 && existingRepoCount == 0

    /** 内置规则仓库（沿用自带的 index.json 快照条目；读不到索引的仓库跳过）。 */
    fun ruleRepos(manifest: BuiltinManifest, loadIndex: (BuiltinRuleRepo) -> String?): List<RuleRepo> =
        manifest.ruleRepos.mapNotNull { repo ->
            val text = loadIndex(repo) ?: return@mapNotNull null
            val entries = runCatching { KazumiRuleEngine.parseIndex(text) }.getOrNull() ?: return@mapNotNull null
            if (entries.isEmpty()) return@mapNotNull null
            RuleRepo(repo.indexUrl, entries, System.currentTimeMillis())
        }

    data class RuleToInstall(val rule: KazumiRule, val repoUrl: String, val sourceUrl: String)

    /**
     * 首启自动安装的规则：只装当前 XPath 引擎支持的规则（API / 混合模式的规则留在规则仓库里，可按需手动导入），
     * [existingNames] 里已有的跳过（两个仓库有同名规则，比如 AGE，先出现的那个生效）。
     */
    fun rulesToInstall(
        manifest: BuiltinManifest,
        existingNames: Set<String>,
        loadRule: (BuiltinRuleRepo, BuiltinRuleFile) -> String?,
    ): List<RuleToInstall> {
        val seen = existingNames.toMutableSet()
        val out = ArrayList<RuleToInstall>()
        for (repo in manifest.ruleRepos) {
            for (entry in repo.rules) {
                if (!entry.supported || entry.name in seen) continue
                val text = loadRule(repo, entry) ?: continue
                val rule = runCatching { KazumiRuleEngine.parseRule(text) }.getOrNull() ?: continue
                if (!rule.supported) continue // 清单标记与规则内容不一致时以规则内容为准
                seen += rule.name
                out += RuleToInstall(rule, repo.indexUrl, KazumiRuleEngine.ruleUrlInRepo(repo.indexUrl, rule.name))
            }
        }
        return out
    }

    /** 从 assets 读清单；读不到或格式不对返回 null。 */
    fun readManifest(context: Context): BuiltinManifest? =
        readAsset(context, MANIFEST_ASSET)?.let { runCatching { parseManifest(it) }.getOrNull() }

    /** 读 assets 里的文本文件；文件不存在或读取失败返回 null。 */
    fun readAsset(context: Context, path: String): String? = runCatching {
        context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrNull()

    /** 规则仓库文件对应的 assets 路径。 */
    fun ruleAssetPath(repo: BuiltinRuleRepo, file: BuiltinRuleFile): String = "${repo.assetDir}/${file.file}"

    /** 规则仓库索引快照对应的 assets 路径。 */
    fun indexAssetPath(repo: BuiltinRuleRepo): String = "${repo.assetDir}/index.json"
}
