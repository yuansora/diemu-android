package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * 内置精选源（assets/builtin_sources）：清单解析、只装支持规则、首启只导入一次且用户删除后不恢复。
 */
class BuiltinSourcesTest {
    private val assetsDir: File = listOf(File("src/main/assets/builtin_sources"), File("app/src/main/assets/builtin_sources"))
        .firstOrNull { it.isDirectory } ?: error("找不到 builtin_sources assets 目录")

    private fun manifest(): BuiltinManifest = BuiltinSources.parseManifest(File(assetsDir, "manifest.json").readText(Charsets.UTF_8))

    private fun loadRule(repo: BuiltinRuleRepo, file: BuiltinRuleFile): String? =
        File(assetsDir, BuiltinSources.ruleAssetPath(repo, file)).takeIf { it.isFile }?.readText(Charsets.UTF_8)

    private fun loadIndex(repo: BuiltinRuleRepo): String? =
        File(assetsDir, BuiltinSources.indexAssetPath(repo)).takeIf { it.isFile }?.readText(Charsets.UTF_8)

    private fun idOf(api: String): String = MessageDigest.getInstance("SHA-1").digest(api.trim().toByteArray())
        .take(6).joinToString("") { "%02x".format(it) }

    @Test fun manifestFromBundledAssetsIsCleanAndComplete() {
        val m = manifest()
        assertEquals(1, m.version)
        assertEquals(26, m.sites.size)
        assertEquals(26, m.sites.map { it.api }.distinct().size)
        assertEquals(26, m.sites.map { it.api.substringAfter("://").substringBefore('/').lowercase() }.distinct().size)
        assertTrue(m.sites.all { it.name.isNotBlank() && (it.api.startsWith("https://") || it.api.startsWith("http://")) })
        assertTrue(m.sites.all { !it.api.startsWith("csp_") && !it.api.contains(".jar") })

        assertEquals(2, m.ruleRepos.size)
        assertEquals(
            listOf(
                "https://raw.githubusercontent.com/Predidit/KazumiRules/main/index.json",
                "https://raw.githubusercontent.com/AzlmZ-del/Kazumi-Plus-Rules/main/index.json",
            ),
            m.ruleRepos.map { it.indexUrl },
        )
        val official = m.ruleRepos[0]
        val plus = m.ruleRepos[1]
        assertEquals(12, official.rules.size)
        assertEquals(42, plus.rules.size)

        // 每个规则文件都存在、可被现有解析器解析，且名称与清单一致；支持标记与规则内容一致。
        for (repo in m.ruleRepos) {
            for (entry in repo.rules) {
                val text = loadRule(repo, entry) ?: error("缺少规则文件 ${repo.name}/${entry.file}")
                val rule = KazumiRuleEngine.parseRule(text)
                assertEquals(entry.name, rule.name)
                assertEquals("支持标记与规则内容不一致：${entry.name}", rule.supported, entry.supported)
            }
            val entries = KazumiRuleEngine.parseIndex(loadIndex(repo) ?: error("缺少索引 ${repo.name}"))
            assertEquals(repo.rules.map { it.name }.toSet(), entries.map { it.name }.toSet())
        }

        // 已剔除的 R18 / 成人 / 引流规则不得出现在清单或仓库索引里。
        val excluded = listOf("Hanime1", "KanAV", "NeoSekai", "天天动漫", "月之祠", "moonci", "xzh")
        val bundledNames = m.ruleRepos.flatMap { it.rules }.map { it.name }.toSet()
        excluded.forEach { assertFalse("不应内置规则 $it", it in bundledNames) }
        m.ruleRepos.forEach { repo ->
            val entries = KazumiRuleEngine.parseIndex(loadIndex(repo).orEmpty()).map { it.name }.toSet()
            excluded.forEach { assertFalse("索引里不应出现 $it", it in entries) }
        }
    }

    @Test fun ruleReposComeFromBundledSnapshots() {
        val repos = BuiltinSources.ruleRepos(manifest()) { loadIndex(it) }
        assertEquals(2, repos.size)
        assertEquals(12, repos[0].entries.size)
        assertEquals(42, repos[1].entries.size)
        assertEquals(manifest().ruleRepos.map { it.indexUrl }, repos.map { it.indexUrl })
    }

    @Test fun rulesToInstallOnlySupportedAndNeverDuplicates() {
        val m = manifest()
        val installs = BuiltinSources.rulesToInstall(m, emptySet()) { repo, file -> loadRule(repo, file) }
        // 官方 7 条 + 第三方 18 条，其中 AGE 两个仓库都有，只装第一条 → 24 条。
        assertEquals(24, installs.size)
        assertEquals(24, installs.map { it.rule.name }.distinct().size)
        assertTrue(installs.all { it.rule.supported })
        assertTrue(installs.all { it.repoUrl == m.ruleRepos[0].indexUrl || it.repoUrl == m.ruleRepos[1].indexUrl })
        assertTrue(installs.all { it.sourceUrl.endsWith(".json") && it.sourceUrl.startsWith(it.repoUrl.substringBeforeLast('/')) })
        // API / 混合模式（当前引擎不支持）的规则不自动装，但仓库索引里仍有，可按需手动导入。
        val names = installs.map { it.rule.name }.toSet()
        assertFalse("cyfz" in names)
        assertFalse("番茄动漫" in names)
        assertFalse("Hanime1" in names)
        assertEquals(1, installs.count { it.rule.name == "AGE" })
        assertEquals(m.ruleRepos[0].indexUrl, installs.first { it.rule.name == "AGE" }.repoUrl)

        // 第二次运行（已有这些规则）不会再装任何一条。
        val again = BuiltinSources.rulesToInstall(m, names) { repo, file -> loadRule(repo, file) }
        assertTrue(again.isEmpty())
    }

    @Test fun firstLaunchImportsOnceAndDeletedBuiltinsNeverReturn() {
        val m = manifest()
        val now = 1_800_000_000_000L

        // 首次启动：没有存过版本、也没有任何站点 → 导入 26 个内置站点。
        assertTrue(BuiltinSources.shouldImport(storedVersion = 0, manifestVersion = m.version))
        val first = BuiltinSources.vodSitesToImport(m, storedVersion = 0, existingCount = 0, now = now, idOf = ::idOf)
        assertEquals(26, first.size)
        assertEquals(26, first.map { it.id }.distinct().size)
        assertTrue(first.all { it.enabled && it.format == VodFormat.JSON && it.origin == BuiltinSources.SITE_ORIGIN })
        assertTrue(first.all { !it.isSpider && !it.isAggregate && it.jar.isEmpty() && it.spiderApi.isEmpty() && it.members.isEmpty() })

        // 导入完成 → 记下版本号。用户之后把内置站点全删了（existingCount = 0），也不会再自动恢复。
        val storedAfterImport = m.version
        assertFalse(BuiltinSources.shouldImport(storedAfterImport, m.version))
        val afterDelete = BuiltinSources.vodSitesToImport(m, storedAfterImport, existingCount = 0, now = now, idOf = ::idOf)
        assertTrue(afterDelete.isEmpty())

        // 老用户已有自己的站点（哪怕没有存过版本）：不动用户数据，一个也不加。
        val existingUser = BuiltinSources.vodSitesToImport(m, storedVersion = 0, existingCount = 1, now = now, idOf = ::idOf)
        assertTrue(existingUser.isEmpty())

        // 规则 / 仓库同理：只在无任何规则与仓库时首启导入一次。
        assertTrue(BuiltinSources.shouldImportRules(m, storedVersion = 0, existingRuleCount = 0, existingRepoCount = 0))
        assertFalse(BuiltinSources.shouldImportRules(m, storedVersion = 1, existingRuleCount = 0, existingRepoCount = 0))
        assertFalse(BuiltinSources.shouldImportRules(m, storedVersion = 0, existingRuleCount = 1, existingRepoCount = 0))
        assertFalse(BuiltinSources.shouldImportRules(m, storedVersion = 0, existingRuleCount = 0, existingRepoCount = 1))
    }

    @Test fun malformedManifestFieldsAreSkippedNotCrashing() {
        val json = """
            {
              "version": 2,
              "sites": [
                {"name": "好站", "api": "https://good.example.invalid/api.php/provide/vod/", "from": "测试"},
                {"name": "坏站", "api": "csp_Fake"},
                {"name": "", "api": "javascript:alert(1)"}
              ],
              "ruleRepos": [
                {"name": "", "indexUrl": "", "assetDir": "", "rules": []},
                {"name": "R", "indexUrl": "https://example.invalid/index.json", "assetDir": "rules/r",
                 "rules": [{"name": "A", "file": "r01.json", "supported": true}, {"name": "", "file": "x.json"}]}
              ]
            }
        """.trimIndent()
        val m = BuiltinSources.parseManifest(json)
        assertEquals(2, m.version)
        assertEquals(1, m.sites.size)
        assertEquals("好站", m.sites[0].name)
        assertEquals(1, m.ruleRepos.size)
        assertEquals("R", m.ruleRepos[0].name)
        assertEquals(1, m.ruleRepos[0].rules.size)
        assertEquals("A", m.ruleRepos[0].rules[0].name)
        assertNotNull(m.ruleRepos[0].indexUrl)
    }
}
