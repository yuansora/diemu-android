package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 紧急修复回归：v7 内置规则安装路径漏了 builtin_sources/ 前缀，导致「源管理 → 动漫规则」一条都不显示。
 * 这个测试从空白 / 旧版（版本号已是 7 但规则为空）状态出发，用 assets 里的真实文件全量安装，
 * 验证最后规则列表非空、第一条是「囧次元」、仓库快照也装进来了，而且 SourceManager 读的正是这份列表。
 */
class Wave2BuiltinInstallTest {
    private val assetsRoot: File = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.isDirectory }
    private val manifest by lazy { readManifestFromFiles(assetsRoot)!! }

    private fun loadAsset(path: String): String? =
        File(assetsRoot, BuiltinSources.bundledAssetPath(path)).takeIf { it.isFile }?.readText(Charsets.UTF_8)

    private fun installInto(storedVersion: Int, rules: List<InstalledRule>, repos: List<RuleRepo>, repair: Boolean): Pair<List<InstalledRule>, List<RuleRepo>> {
        val install = BuiltinSources.planRuleInstall(manifest, storedVersion, rules, repos, ::loadAsset, now = 1_800_000_000_000L, repairEmptyRules = repair)
        val plan = install.plan
        val kept = rules.filter { r -> !(r.builtin && r.rule.name in plan.removeNames) }
        val have = kept.map { it.rule.name }.toSet()
        val nextRules = kept + plan.add.filter { it.rule.name !in have }.map { i ->
            InstalledRule(i.rule, enabled = i.enabled, repoUrl = i.repoUrl, sourceUrl = i.sourceUrl, installedAt = 1L, builtin = true)
        }
        val snapshots = install.repoSnapshots
        val builtinUrls = snapshots.map { it.indexUrl }.toSet()
        val old = repos.filter { it.indexUrl in builtinUrls }
        val nextRepos = if (install.firstImport) snapshots else {
            val refreshExisting = snapshots.filter { s -> old.any { it.indexUrl == s.indexUrl } }
                .map { s -> s.copy(lastChecked = old.first { it.indexUrl == s.indexUrl }.lastChecked) }
            val addNew = snapshots.filter { s -> old.none { it.indexUrl == s.indexUrl } && plan.add.any { it.repoUrl == s.indexUrl } }
            refreshExisting + addNew
        }
        return nextRules to (repos.filter { it.indexUrl !in builtinUrls } + nextRepos)
    }

    @Test fun bundledAssetPathPrefixesBuiltinSourcesAndFilesExist() {
        assertEquals("builtin_sources/rules/plus/r11.json", BuiltinSources.bundledAssetPath("rules/plus/r11.json"))
        assertEquals("builtin_sources/manifest.json", BuiltinSources.bundledAssetPath(BuiltinSources.MANIFEST_ASSET))
        for (repo in manifest.ruleRepos) {
            for (rule in repo.rules) {
                val file = File(assetsRoot, BuiltinSources.bundledAssetPath(BuiltinSources.ruleAssetPath(repo, rule)))
                assertTrue("缺少规则资产文件 ${file.path}", file.isFile)
                assertEquals(rule.name, KazumiRuleEngine.parseRule(file.readText()).name)
            }
            val index = File(assetsRoot, BuiltinSources.bundledAssetPath(BuiltinSources.indexAssetPath(repo)))
            assertTrue("缺少仓库索引 ${index.path}", index.isFile)
        }
    }

    @Test fun freshInstallFromBundledAssetsHasJcyFirst() {
        val (rules, repos) = installInto(storedVersion = 0, rules = emptyList(), repos = emptyList(), repair = false)
        assertEquals(13, rules.size)
        assertEquals("囧次元", rules.first().rule.name)
        assertTrue(rules.all { it.builtin && it.enabled })
        assertEquals(4, repos.size)
        assertEquals(listOf(4, 7, 1, 2), repos.map { it.entries.size })
        // 预置的「囧次元」是 API 搜索 + XPath 章节混合规则且直连源站。
        assertTrue(rules.first().rule.supported)
        assertTrue(rules.first().rule.directConnection)
    }

    @Test fun brokenV7InstallWithNoRulesIsRepairedOnceWithJcyFirst() {
        // 用户手机现状：builtin_rule_version 已经被写成 7，但规则列表是空的（v7 漏路径前缀）。
        val (rules, repos) = installInto(storedVersion = 7, rules = emptyList(), repos = emptyList(), repair = true)
        assertEquals(13, rules.size)
        assertEquals("囧次元", rules.first().rule.name)
        assertEquals(4, repos.size)
        // 修复后版本相同、规则非空：不再触发重装。
        val install = BuiltinSources.planRuleInstall(manifest, 7, rules, repos, ::loadAsset, now = 1L, repairEmptyRules = false)
        assertTrue(install.plan.isEmpty)
        assertFalse(install.firstImport)
    }

    @Test fun sourceManagerRendersRulesAndPluginRepositoryUsesFixedInstallPath() {
        fun src(path: String): String =
            listOf(File("src/main/java/com/hongguo/android/$path"), File("app/src/main/java/com/hongguo/android/$path"))
                .first { it.exists() }.readText()
        val repo = src("plugin/PluginRepository.kt")
        assertTrue("安装走 planRuleInstall", repo.contains("BuiltinSources.planRuleInstall(manifest, stored, _rules.value, _repos.value"))
        assertTrue("修复空规则列表", repo.contains("KEY_RULE_REPAIR_V7"))
        assertTrue("通过 readAsset 读资产（带 builtin_sources 前缀）", repo.contains("loadAsset = { path -> BuiltinSources.readAsset(app, path) }"))
        val manager = src("plugin/SourceManagerScreen.kt")
        assertTrue("源管理收集 repo.rules", manager.contains("val rules by repo.rules.collectAsStateWithLifecycle()"))
        assertTrue("动漫规则组逐条渲染 rules", manager.contains("rules.forEach { installed ->"))
        assertTrue("规则名可见", manager.contains("title = rule.name"))
    }
}

/** 测试辅助：从 assets（磁盘）读 manifest（和生产 readAsset 共用 bundledAssetPath）。 */
private fun readManifestFromFiles(assetsRoot: File): BuiltinManifest? =
    File(assetsRoot, BuiltinSources.bundledAssetPath(BuiltinSources.MANIFEST_ASSET)).takeIf { it.isFile }?.readText(Charsets.UTF_8)
        ?.let { runCatching { BuiltinSources.parseManifest(it) }.getOrNull() }
