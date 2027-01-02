package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * 内置精选源（assets/builtin_sources）：清单解析、只装实测通过的规则、首启导入一次、
 * 清单升级只替换内置规则（用户自己的绝不动）、用户删除后不恢复。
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

    private fun fakeRule(name: String): KazumiRule = KazumiRuleEngine.parseRule(
        """{"name":"$name","baseURL":"https://example.invalid/","searchURL":"https://example.invalid/s?wd=@keyword",
           "searchList":"//a","searchName":"//a","searchResult":"//a","chapterRoads":"//div","chapterResult":"//a",
           "searchMode":"xpath","chapterMode":"xpath"}""")

    private fun legacyInstalled(name: String, enabled: Boolean = true): InstalledRule {
        val m = manifest()
        val repoUrl = if (name in setOf("7sefun", "AGE", "DM84", "Fantuan", "LMM", "mifun", "mutefun"))
            m.ruleRepos[0].indexUrl else m.ruleRepos[1].indexUrl
        return InstalledRule(fakeRule(name), enabled = enabled, repoUrl = repoUrl, sourceUrl = "", installedAt = 1L,
            builtin = BuiltinSources.isLegacyBuiltinRule(name, repoUrl))
    }

    @Test fun vodUpgradeAddsOnlyTheOptInBackupToV7() {
        val m = manifest()
        // 用户只保留一条已关闭的旧站，其他内置站不应复活。
        val old = VodSite(idOf(m.sites.first().api), "360资源", m.sites.first().api, BuiltinSources.SITE_ORIGIN, false, 1L)
        val update = BuiltinSources.planVodUpdate(m, 7, listOf(old), 2L, ::idOf)
        assertEquals(listOf("大众资源"), update.add.map { it.name })
        assertTrue(update.removeIds.isEmpty())
        val backup = update.add.single()
        assertFalse(backup.enabled)
        assertTrue(backup.unverifiedOnSandbox)
        val manual = backup.copy(origin = "我的订阅", enabled = true)
        assertTrue(BuiltinSources.planVodUpdate(m, 7, listOf(old, manual), 2L, ::idOf).isEmpty)
        assertTrue(BuiltinSources.planVodUpdate(m, 7, emptyList(), 2L, ::idOf).isEmpty)
        assertTrue(BuiltinSources.planVodUpdate(m, 8, listOf(old), 2L, ::idOf).isEmpty)
        assertTrue(BuiltinSources.planRuleUpdate(m, 7, listOf(legacyInstalled("AGE"))) { _, _ -> error("不该重装动漫规则") }.isEmpty)
    }

    @Test fun repeatedManifestOrInterruptedUpgradeDoesNotDuplicateTheBackup() {
        val m = manifest()
        val backup = m.sites.single { it.name == "大众资源" }
        val repeated = m.copy(sites = m.sites + backup.copy(name = "同地址的第二条", enabledByDefault = true))
        val first = BuiltinSources.planVodUpdate(repeated, 0, emptyList(), 1L, ::idOf)
        val installed = first.add.single { it.api == backup.api }
        assertEquals("大众资源", installed.name)
        assertFalse(installed.enabled)
        // 已持久化站点但还未记录版本时重试，不能覆盖新站原有的启用状态。
        val enabled = installed.copy(enabled = true)
        assertTrue(BuiltinSources.planVodUpdate(repeated, 7, listOf(enabled), 2L, ::idOf).isEmpty)
    }

    @Test fun backupExclusionsApplyToCategoriesSearchAndDetailsOnlyWhenRequested() {
        val sites = manifest().sites
        val excluded = sites.single { it.name == "大众资源" }.excludedTypes
        val other = sites.single { it.name == "360资源" }.excludedTypes
        val classes = """{"class":[
            {"type_id":20,"type_name":"改名分类"},
            {"type_id":99,"type_name":"伦理"},
            {"type_id":30,"type_name":"国产动漫"}]}"""
        assertEquals(listOf(VodCategory("30", "国产动漫")), VodParser.parseClasses(classes, excluded))
        assertEquals(3, VodParser.parseClasses(classes, other).size)
        val search = """{"page":2,"pagecount":5,"list":[
            {"vod_id":1,"vod_name":"片一","type_id":"20"},
            {"vod_id":2,"vod_name":"片二","type_name":" 伦理片 "},
            {"vod_id":3,"vod_name":"片三","type_id":30,"type_name":"国产动漫"}]}"""
        val filtered = VodParser.parsePage(search, "backup", excluded)
        assertEquals(listOf("3"), filtered.items.map { it.id })
        assertEquals(2, filtered.page)
        assertEquals(5, filtered.pageCount)
        assertEquals(3, VodParser.parsePage(search, "other", other).items.size)
        val detail = """{"list":[{"vod_id":1,"vod_name":"片一","type_id":20,"vod_play_url":"https://example.invalid/test.m3u8"}]}"""
        assertTrue(VodParser.parsePage(detail, "backup", excluded).items.isEmpty())
        assertEquals(1, VodParser.parsePage(detail, "other").items.single().roads.size)
    }

    @Test fun manifestFromBundledAssetsIsCleanAndComplete() {
        val m = manifest()
        assertEquals(7, m.version)
        assertEquals(8, m.vodVersion)
        assertEquals(4, m.sites.size)
        assertEquals(4, m.sites.map { it.api }.distinct().size)
        assertEquals(4, m.sites.map { it.api.substringAfter("://").substringBefore('/').lowercase() }.distinct().size)
        // v8 新增的「大众资源」排在红牛之后，待手机体检，默认不参与播放或搜索。
        assertEquals(
            listOf(
                "https://360zy.com/api.php/provide/vod/",
                "https://cj.rycjapi.com/api.php/provide/vod/",
                "https://www.hongniuzy2.com/api.php/provide/vod/",
                "https://cdn.dzzyapi.com/api.php/provide/vod/",
            ),
            m.sites.map { it.api },
        )
        assertEquals(listOf(false, false, true, true), m.sites.map { it.unverifiedOnSandbox })
        // 用户反馈回归：「魔都动漫」（caiji.moduapi.cc，视频内插广告）不得再出现在内置清单里。
        assertFalse(m.sites.any { it.name.contains("魔都") || it.api.contains("moduapi") })
        assertTrue(m.sites.filter { it.unverifiedOnSandbox }.all { it.note.contains("待手机体检") })
        assertTrue(m.sites.all { it.name.isNotBlank() && (it.api.startsWith("https://") || it.api.startsWith("http://")) })
        assertTrue(m.sites.all { !it.api.startsWith("csp_") && !it.api.contains(".jar") })

        // 4 个公开开源规则仓库快照，只收 2027-01-01 实测通过的 XPath 规则。
        assertEquals(4, m.ruleRepos.size)
        assertEquals(
            listOf(
                "https://raw.githubusercontent.com/Predidit/KazumiRules/main/index.json",
                "https://raw.githubusercontent.com/AzlmZ-del/Kazumi-Plus-Rules/main/index.json",
                "https://raw.githubusercontent.com/violetACER/kazumirules/main/index.json",
                "https://raw.githubusercontent.com/zhongcrazyx/kazumi-rules/main/index.json",
            ),
            m.ruleRepos.map { it.indexUrl },
        )
        assertEquals(listOf(4, 7, 1, 2), m.ruleRepos.map { it.rules.size })
        assertEquals(14, m.ruleRepos.sumOf { it.rules.size })

        // 每个规则文件都存在、可被解析器解析、名称一致（XPath 规则或 API 搜索 + XPath 章节的混合规则，均标 supported = true）。
        for (repo in m.ruleRepos) {
            for (entry in repo.rules) {
                val text = loadRule(repo, entry) ?: error("缺少规则文件 ${repo.name}/${entry.file}")
                val rule = KazumiRuleEngine.parseRule(text)
                assertEquals(entry.name, rule.name)
                assertEquals("支持标记与规则内容不一致：${entry.name}", rule.supported, entry.supported)
                assertTrue("内置规则应全部是实测可用 / 引擎已支持的规则：${entry.name}", entry.supported)
            }
            val entries = KazumiRuleEngine.parseIndex(loadIndex(repo) ?: error("缺少索引 ${repo.name}"))
            assertEquals(repo.rules.map { it.name }.toSet(), entries.map { it.name }.toSet())
        }

        // 新增的 4 条（来自 violetACER / zhongcrazyx 仓库）必须在清单里。
        val bundledNames = m.ruleRepos.flatMap { it.rules }.map { it.name }.toSet()
        listOf("FQDM", "aafun", "fcdm").forEach { assertTrue("缺少新规则 $it", it in bundledNames) }
        assertFalse("yhdmat 已按广告排查移除", "yhdmat" in bundledNames)
        // v6：混合规则「囧次元」解禁加入；5 条带恶意跳转/弹窗广告脚本的规则被移除。
        assertTrue("囧次元 应加入内置清单", "囧次元" in bundledNames)
        val jcy = KazumiRuleEngine.parseRule(loadRule(m.ruleRepos[1], m.ruleRepos[1].rules.first { it.name == "囧次元" })!!)
        assertEquals("api", jcy.searchMode)
        assertEquals("xpath", jcy.chapterMode)
        assertTrue(jcy.supported)
        assertTrue(jcy.directConnection)
        listOf("MX动漫", "吥哩吥哩", "Anime1", "omofuni", "yhdmat").forEach { assertFalse("广告规则 $it 不应内置", it in bundledNames) }

        // 实测失败 / 死站 / CF 拦截 / 人机验证 / 成人 / 同站重复的规则不得出现在清单或仓库索引里。
        val excluded = listOf(
            "7sefun", "LMM", "mutefun", "MuteFun", "xzh", "moonci",
            "动漫共和国", "喵次元", "omofuna", "omofuns", "兄弟影视",
            "动漫巴士", "饭团动漫", "黑猫动漫", "baimao", "MXdm", "blbl", "yishijie",
            "WYDM", "qkan9", "yhdm", "gugu3", "yinghuadm", "ezdmw", "skr", "xfdmneo", "anime7", "xigua",
            "Hanime1", "KanAV", "NeoSekai", "天天动漫", "月之祠", "MX动漫", "吥哩吥哩", "Anime1", "omofuni", "yhdmat",
        )
        excluded.forEach { assertFalse("不应内置规则 $it", it in bundledNames) }
        m.ruleRepos.forEach { repo ->
            val entries = KazumiRuleEngine.parseIndex(loadIndex(repo).orEmpty()).map { it.name }.toSet()
            excluded.forEach { assertFalse("索引里不应出现 $it", it in entries) }
        }
    }

    @Test fun ruleReposComeFromBundledSnapshots() {
        val repos = BuiltinSources.ruleRepos(manifest()) { loadIndex(it) }
        assertEquals(4, repos.size)
        assertEquals(listOf(4, 7, 1, 2), repos.map { it.entries.size })
        assertEquals(manifest().ruleRepos.map { it.indexUrl }, repos.map { it.indexUrl })
    }

    @Test fun rulesToInstallOnlySupportedAndNeverDuplicates() {
        val m = manifest()
        val installs = BuiltinSources.rulesToInstall(m, emptySet()) { repo, file -> loadRule(repo, file) }
        // 4 + 7 + 1 + 2 = 14 条，其中 AGE 官方与 Plus 两个仓库都有只装官方那条 → 13 条。
        assertEquals(13, installs.size)
        assertEquals(13, installs.map { it.rule.name }.distinct().size)
        assertTrue(installs.all { it.rule.supported })
        assertTrue(installs.all { it.repoUrl in m.ruleRepos.map { r -> r.indexUrl } })
        assertTrue(installs.all { it.sourceUrl.endsWith(".json") && it.sourceUrl.startsWith(it.repoUrl.substringBeforeLast('/')) })
        assertTrue(installs.all { it.enabled })
        // 按清单 rank 排序：v7 起囧次元 rank = 0 置顶（「源管理 → 动漫规则」最顶部第一条），其余沿用 v6 顺序。
        assertEquals(
            listOf(
                "囧次元", "mifun", "嘀哩嘀哩", "AGE", "Fantuan", "Akianime", "FQDM", "动漫MIKU", "DM84", "fcdm",
                "aafun", "海星动漫", "BILFUN",
            ),
            installs.map { it.rule.name },
        )
        assertEquals("囧次元 必须是「动漫规则」最顶部第一条", "囧次元", installs.first().rule.name)
        val jcyEntries = m.ruleRepos.flatMap { it.rules }.filter { it.name == "囧次元" }
        assertEquals(1, jcyEntries.size)
        assertEquals(0, jcyEntries[0].rank)
        assertTrue("囧次元 rank 必须全场最小", m.ruleRepos.flatMap { it.rules }.all { it.name == "囧次元" || it.rank > 0 })
        val names = installs.map { it.rule.name }.toSet()
        assertEquals(1, installs.count { it.rule.name == "AGE" })
        assertEquals(m.ruleRepos[0].indexUrl, installs.first { it.rule.name == "AGE" }.repoUrl)
        listOf("FQDM", "aafun", "fcdm", "囧次元").forEach { assertTrue(it in names) }
        listOf("7sefun", "LMM", "mutefun", "喵次元", "动漫共和国", "cyfz", "番茄动漫", "Hanime1",
            "MX动漫", "吥哩吥哩", "Anime1", "omofuni", "yhdmat").forEach { assertFalse(it in names) }

        // 第二次运行（已有这些规则）不会再装任何一条。
        val again = BuiltinSources.rulesToInstall(m, names) { repo, file -> loadRule(repo, file) }
        assertTrue(again.isEmpty())
    }

    @Test fun firstLaunchImportsOnceAndDeletedBuiltinsNeverReturn() {
        val m = manifest()
        val now = 1_800_000_000_000L
        val expected = m.sites.size

        // 首次启动：没有存过版本、也没有任何站点 → 导入整份内置站点清单。
        assertTrue(BuiltinSources.shouldImport(storedVersion = 0, manifestVersion = m.vodVersion))
        val first = BuiltinSources.planVodUpdate(m, storedVersion = 0, existing = emptyList(), now = now, idOf = ::idOf)
        assertEquals(expected, first.add.size)
        assertTrue(first.removeIds.isEmpty())
        assertEquals(expected, first.add.map { it.id }.distinct().size)
        assertEquals(listOf("360资源", "如意资源", "红牛资源"), first.add.filter { it.enabled }.map { it.name })
        assertTrue(first.add.all { it.format == VodFormat.JSON && it.origin == BuiltinSources.SITE_ORIGIN })
        assertTrue(first.add.all { !it.isSpider && !it.isAggregate && it.jar.isEmpty() && it.spiderApi.isEmpty() && it.members.isEmpty() })
        // 已验通站先排，待手机体检（unverifiedOnSandbox）的备用站稳定地排在后面。
        assertEquals(listOf(false, false, true, true), first.add.map { it.unverifiedOnSandbox })
        assertEquals("大众资源", first.add.last().name)

        // 导入完成 → 记下版本号。用户之后把内置站点全删了（existing 为空），也不会再自动恢复。
        val storedAfterImport = m.vodVersion
        assertFalse(BuiltinSources.shouldImport(storedAfterImport, m.vodVersion))
        val afterDelete = BuiltinSources.planVodUpdate(m, storedAfterImport, existing = emptyList(), now = now, idOf = ::idOf)
        assertTrue(afterDelete.isEmpty)

        // 老用户已有自己的站点（哪怕没有存过版本）：不动用户数据，一个也不加。
        val userSite = VodSite("user1", "我的源", "https://mine.invalid/api.php/provide/vod/", origin = "", enabled = true, addedAt = 1L)
        val existingUser = BuiltinSources.planVodUpdate(m, storedVersion = 0, existing = listOf(userSite), now = now, idOf = ::idOf)
        assertTrue(existingUser.isEmpty)

        // 规则：首次启动（无任何规则）安装整份 13 条；已装过规则的老用户（stored=0 但有自己的规则）不动。
        val firstRules = BuiltinSources.planRuleUpdate(m, storedVersion = 0, existing = emptyList()) { repo, file -> loadRule(repo, file) }
        assertTrue(firstRules.removeNames.isEmpty())
        assertEquals(13, firstRules.add.size)
        assertTrue(firstRules.add.all { it.enabled })
        val userRule = InstalledRule(fakeRule("我的规则"), repoUrl = "", builtin = false)
        val withUser = BuiltinSources.planRuleUpdate(m, storedVersion = 0, existing = listOf(userRule)) { repo, file -> loadRule(repo, file) }
        assertTrue(withUser.isEmpty)

        // 导入后记为最新版本：不重复导入；用户删光内置规则后升级也不恢复。
        val ruleVersion = m.version
        assertTrue(BuiltinSources.planRuleUpdate(m, storedVersion = ruleVersion, existing = emptyList()) { repo, file -> loadRule(repo, file) }.isEmpty)
        assertTrue(BuiltinSources.planRuleUpdate(m, storedVersion = ruleVersion, existing = listOf(userRule)) { repo, file -> loadRule(repo, file) }.isEmpty)
    }

    @Test fun manifestUpgradeReplacesOnlyOldBuiltinsAndKeepsUserSites() {
        val m = manifest()
        val now = 1_800_000_000_000L
        // 升级前的状态：旧的 26 个内置失效站（v1）+ 用户自己添加的两个源（其中一个与内置同 API，优先保留用户的）。
        val oldBuiltin = listOf(
            VodSite(idOf("https://old.builtin.invalid/api.php/provide/vod/"), "旧内置站", "https://old.builtin.invalid/api.php/provide/vod/", BuiltinSources.SITE_ORIGIN, true, 1L),
            VodSite(idOf("https://360zy.com/api.php/provide/vod/"), "360资源", "https://360zy.com/api.php/provide/vod/", BuiltinSources.SITE_ORIGIN, false, 1L),
        )
        val userAdded = VodSite("u1", "我的影视源", "https://mine.invalid/api.php/provide/vod/", origin = "", enabled = true, addedAt = 2L)
        val existing = oldBuiltin + userAdded
        assertTrue(BuiltinSources.shouldImport(storedVersion = 2, manifestVersion = m.vodVersion))
        val update = BuiltinSources.planVodUpdate(m, storedVersion = 2, existing = existing, now = now, idOf = ::idOf)

        // 旧内置站全部移除（换成新清单），用户自己的源不在移除列表里。
        assertEquals(oldBuiltin.map { it.id }.toSet(), update.removeIds)
        assertFalse(userAdded.id in update.removeIds)
        assertEquals(m.sites.size, update.add.size)
        assertTrue(update.add.all { it.origin == BuiltinSources.SITE_ORIGIN })
        assertEquals(listOf("360资源", "大众资源"), update.add.filterNot { it.enabled }.map { it.name })
        // 仍在清单里的旧站（360资源）保留用户关掉的开关。
        assertEquals(false, update.add.first { it.name == "360资源" }.enabled)
        // 应用更新后的结果 = 用户自己的源 + 新内置清单。
        val keep = existing.filter { it.id !in update.removeIds }
        val merged = keep + update.add.filter { it.id !in keep.map { k -> k.id }.toSet() }
        assertEquals(listOf(userAdded) + update.add, merged)

        // 已是最新版本不再变更；升级到新版但用户已删光内置站 → 不恢复。
        val upToDate = BuiltinSources.planVodUpdate(m, storedVersion = m.vodVersion, existing = existing, now = now, idOf = ::idOf)
        assertTrue(upToDate.isEmpty)
        val userOnly = BuiltinSources.planVodUpdate(m, storedVersion = 2, existing = listOf(userAdded), now = now, idOf = ::idOf)
        assertTrue(userOnly.isEmpty)
    }

    @Test fun manifestUpgradeReplacesOnlyOldBuiltinRulesAndKeepsUserRules() {
        val m = manifest()
        // 老用户（桌面上的 vodfix v2 包）：v1 首启装的 24 条内置规则，JSON 里没有 builtin 字段，靠仓库 + 名单推断。
        assertEquals(24, BuiltinSources.LEGACY_BUILTIN_RULES.size)
        val legacy = BuiltinSources.LEGACY_BUILTIN_RULES.map { legacyInstalled(it) }
        assertTrue(legacy.all { it.builtin })
        assertTrue(BuiltinSources.isLegacyBuiltinRule("AGE", m.ruleRepos[0].indexUrl))
        assertFalse(BuiltinSources.isLegacyBuiltinRule("cyfz", m.ruleRepos[0].indexUrl)) // v1 里 API 模式没自动装
        assertFalse(BuiltinSources.isLegacyBuiltinRule("AGE", "https://other.invalid/index.json"))
        assertFalse(BuiltinSources.isLegacyBuiltinRule("我的规则", ""))

        val userRule = InstalledRule(fakeRule("我的规则"), repoUrl = "", builtin = false)
        val userRepoRule = InstalledRule(fakeRule("别的仓库规则"), repoUrl = "https://other.invalid/index.json", builtin = false)
        // 用户把其中两条内置规则关掉了：升级后同名规则保留停用开关。
        val existing = legacy.map {
            when (it.rule.name) {
                "AGE", "mifun" -> it.copy(enabled = false)
                else -> it
            }
        } + userRule + userRepoRule
        assertTrue(BuiltinSources.shouldImport(storedVersion = 2, manifestVersion = m.version))
        val plan = BuiltinSources.planRuleUpdate(m, storedVersion = 2, existing = existing) { repo, file -> loadRule(repo, file) }

        // 旧内置规则（24 条）全部移除并换成实测通过的 13 条；用户自己导入的两条不在移除列表里。
        assertEquals(BuiltinSources.LEGACY_BUILTIN_RULES, plan.removeNames)
        assertFalse(userRule.rule.name in plan.removeNames)
        assertFalse(userRepoRule.rule.name in plan.removeNames)
        assertEquals(13, plan.add.size)
        assertEquals(13, plan.add.map { it.rule.name }.distinct().size)
        assertTrue(plan.add.all { it.repoUrl in m.ruleRepos.map { r -> r.indexUrl } })
        // 同名的沿用启停开关（AGE 关 → 仍关；其它默认开）。
        assertEquals(false, plan.add.first { it.rule.name == "AGE" }.enabled)
        assertEquals(false, plan.add.first { it.rule.name == "mifun" }.enabled)
        assertEquals(true, plan.add.first { it.rule.name == "DM84" }.enabled)
        assertEquals(true, plan.add.first { it.rule.name == "FQDM" }.enabled)

        // 应用计划：只移除 builtin 旧规则，用户规则保留；加入新规则后共 2 + 17 条。
        val kept = existing.filter { r -> !(r.builtin && r.rule.name in plan.removeNames) }
        val have = kept.map { it.rule.name }.toSet()
        val applied = kept + plan.add.filter { it.rule.name !in have }.map { i ->
            InstalledRule(i.rule, enabled = i.enabled, repoUrl = i.repoUrl, sourceUrl = i.sourceUrl, installedAt = 3L, builtin = true)
        }
        assertEquals(2 + 13, applied.size)
        assertTrue(applied.any { it.rule.name == userRule.rule.name && !it.builtin })
        assertTrue(applied.any { it.rule.name == userRepoRule.rule.name && !it.builtin })
        assertTrue(applied.filter { it.builtin }.all { it.rule.name !in setOf("7sefun", "LMM", "mutefun", "喵次元", "动漫共和国") })
        assertTrue(applied.filter { it.builtin }.all { it.repoUrl in m.ruleRepos.map { r -> r.indexUrl } })

        // 用户手动导入过同名新规则（FQDM）：不覆盖、不重复，也不删除。
        val manualFqdm = InstalledRule(fakeRule("FQDM"), repoUrl = "", builtin = false)
        val collision = BuiltinSources.planRuleUpdate(m, storedVersion = 2, existing = legacy + manualFqdm) { repo, file -> loadRule(repo, file) }
        assertEquals(12, collision.add.size)
        assertFalse(collision.add.any { it.rule.name == "FQDM" })
        assertFalse("FQDM" in collision.removeNames)

        // 用户把内置规则全删了（只剩自己的规则）：升级不自动恢复。
        val noBuiltin = BuiltinSources.planRuleUpdate(m, storedVersion = 2, existing = listOf(userRule, userRepoRule)) { repo, file -> loadRule(repo, file) }
        assertTrue(noBuiltin.isEmpty)
        // 已是最新版本不再变更。
        assertTrue(BuiltinSources.planRuleUpdate(m, storedVersion = m.version, existing = existing) { repo, file -> loadRule(repo, file) }.isEmpty)
    }

    @Test fun v6ToV7UpgradeReinstallsRulesWithJcyAtTop() {
        val m = manifest()
        assertEquals(7, m.version)
        // 覆盖安装 jcy-debug.apk（v6）后记下的版本是 6：v7 必须触发升级，否则用户永远看不到置顶的囧次元。
        assertTrue("v6 → v7 必须触发清单升级", BuiltinSources.shouldImport(storedVersion = 6, manifestVersion = m.version))
        // 模拟 v6 已装好的 13 条内置规则（囧次元在最后）。
        val v6Order = listOf("mifun", "嘀哩嘀哩", "AGE", "Fantuan", "Akianime", "FQDM", "动漫MIKU", "DM84", "fcdm", "aafun", "海星动漫", "BILFUN", "囧次元")
        val existing = v6Order.map { InstalledRule(fakeRule(it), enabled = it != "AGE", repoUrl = m.ruleRepos[1].indexUrl, installedAt = 1L, builtin = true) }
        val plan = BuiltinSources.planRuleUpdate(m, storedVersion = 6, existing = existing) { repo, file -> loadRule(repo, file) }
        assertEquals("旧内置规则全部按新 rank 重装", v6Order.toSet(), plan.removeNames)
        assertEquals(13, plan.add.size)
        assertEquals("升级后囧次元必须排第一（打开源管理第一眼可见）", "囧次元", plan.add.first().rule.name)
        assertTrue("同名规则的启停开关沿用", plan.add.first { it.rule.name == "AGE" }.enabled.not())
        // 应用计划后的列表顺序 = 囧次元第一。
        val applied = existing.filter { !(it.builtin && it.rule.name in plan.removeNames) } + plan.add.map {
            InstalledRule(it.rule, enabled = it.enabled, repoUrl = it.repoUrl, sourceUrl = it.sourceUrl, installedAt = 2L, builtin = true)
        }
        assertEquals("囧次元", applied.first().rule.name)
        // 用户自建规则保留在原位之前，不被替换也不会顶掉囧次元（用户规则在前，内置第一条仍是囧次元）。
        val userRule = InstalledRule(fakeRule("我的规则"), repoUrl = "", builtin = false)
        val planWithUser = BuiltinSources.planRuleUpdate(m, storedVersion = 6, existing = listOf(userRule) + existing) { repo, file -> loadRule(repo, file) }
        assertFalse("我的规则" in planWithUser.removeNames)
        assertEquals("囧次元", planWithUser.add.first().rule.name)
        // 版本记下 7 后不再重复导入。
        assertFalse(BuiltinSources.shouldImport(storedVersion = 7, manifestVersion = m.version))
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
                 "rules": [{"name": "A", "file": "r01.json", "supported": true, "rank": 3}, {"name": "", "file": "x.json"}]}
              ]
            }
        """.trimIndent()
        val m = BuiltinSources.parseManifest(json)
        assertEquals(2, m.version)
        assertEquals(2, m.vodVersion)
        assertTrue(m.sites.single().enabledByDefault)
        assertTrue(m.sites.single().excludedTypes.isEmpty())
        assertEquals(1, m.sites.size)
        assertEquals("好站", m.sites[0].name)
        assertEquals(1, m.ruleRepos.size)
        assertEquals("R", m.ruleRepos[0].name)
        assertEquals(1, m.ruleRepos[0].rules.size)
        assertEquals("A", m.ruleRepos[0].rules[0].name)
        assertEquals(3, m.ruleRepos[0].rules[0].rank)
        assertNotNull(m.ruleRepos[0].indexUrl)
        // 没写 rank 的旧格式条目排在最后。
        val noRank = BuiltinSources.parseManifest("""{"version":1,"ruleRepos":[{"indexUrl":"https://e.invalid/i.json","assetDir":"x","rules":[{"name":"B","file":"b.json","supported":true}]}]}""")
        assertEquals(Int.MAX_VALUE, noRank.ruleRepos[0].rules[0].rank)
        assertTrue(m.ruleRepos[0].rules[0].rank < noRank.ruleRepos[0].rules[0].rank)
    }
}
