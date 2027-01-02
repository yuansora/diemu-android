package com.hongguo.android.plugin

import com.hongguo.android.ui.coui.couiVerticalScroll
import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.android.AccountAvatarImage
import com.hongguo.android.BrandText
import com.hongguo.android.BuildConfig
import com.hongguo.android.LocalAppNotice
import com.hongguo.android.SettingsGroup
import com.hongguo.android.SettingsPage
import com.hongguo.android.SettingsValueText
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Add
import io.github.suqi8.coui.kmp.icon.extended.Contacts
import io.github.suqi8.coui.kmp.icon.extended.Import
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.icon.extended.Scan
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PagerFooterPreference
import io.github.suqi8.coui.kmp.preference.SwitchWithDividerPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.launch
import androidx.compose.ui.state.ToggleableState
import io.github.suqi8.coui.kmp.basic.Checkbox
import io.github.suqi8.coui.kmp.preference.SwitchPreference

/**
 * sync17-d7「源管理」：设置风格页（SettingsPage = CouiPageScaffold + PreferenceCategory + Card + CardListGroup，
 * 同「设置」各二级页）。分组：影视接口 / 动漫规则 / 规则仓库（d11 删掉了电视直播源）。对话框与底部弹窗都是 COUI Overlay 组件，
 * 模糊来自页面脚手架提供的 LocalPanelMaterialBlur。首次启动会导入一批内置精选源（苹果CMS 接口与
 * Kazumi 规则），均可在这里单独开关或删除；也支持自行导入更多规则 / 接口 / TVBox 配置。
 */
@Composable
internal fun SourceManagerScreen(
    onBack: () -> Unit,
    hongguoAccountName: String? = null,
    hongguoAccountAvatar: String? = null,
    hongguoAccountStatus: String = "登录后查看收藏、历史与预约",
    hongguoAccountSignedIn: Boolean = false,
    onOpenHongguoAccount: () -> Unit = {},
    onOpenHongguoReservations: () -> Unit = {},
) {
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val rules by repo.rules.collectAsStateWithLifecycle()
    val repos by repo.repos.collectAsStateWithLifecycle()
    val notice = LocalAppNotice.current
    val scope = rememberCoroutineScope()

    var importRule by rememberSaveable { mutableStateOf(false) }
    var ruleDialog by rememberSaveable { mutableStateOf<String?>(null) }
    var repoSheet by rememberSaveable { mutableStateOf<String?>(null) }
    val vod = remember(context) { VodRepository.get(context) }
    val vodSites by vod.sites.collectAsStateWithLifecycle()
    var addVod by rememberSaveable { mutableStateOf(false) }
    var vodDialog by rememberSaveable { mutableStateOf<String?>(null) }
    var configDialog by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDeleteConfig by rememberSaveable { mutableStateOf(false) }
    val vodConfigs by vod.configs.collectAsStateWithLifecycle()
    // d16：多源配置的勾选面板（新导入 / 重新选择）。
    var plan by remember { mutableStateOf<ImportPlan?>(null) }
    // 下一包：影视站活体体检状态 + 远端公开多仓订阅。
    val healthRecords by VodHealthManager.records.collectAsStateWithLifecycle()
    // 管理页保持用户保存的顺序，测速只影响搜索优先级；移动时跨过其他类型的站点。
    val siteGroups = remember(vodSites) {
        listOf(
            "苹果CMS 接口" to vodSites.filter { !it.isAggregate && !it.isSpider },
            "TVBox 爬虫" to vodSites.filter { it.isSpider },
            "聚合" to vodSites.filter { it.isAggregate },
        )
    }
    var healthChecking by remember { mutableStateOf(false) }
    // 第 3 波：单个源测速 / 扫码导入。
    var testingSite by remember { mutableStateOf<String?>(null) }
    var testingRule by remember { mutableStateOf<String?>(null) }
    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val scanned = result.data?.getStringExtra("SCAN_RESULT")
        if (result.resultCode == Activity.RESULT_OK && !scanned.isNullOrBlank()) {
            scope.launch { notice(importClipboardConfig(context, scanned.trim())) }
        }
    }
    val startScan: () -> Unit = {
        val intent = Intent("com.google.zxing.client.android.SCAN").apply { putExtra("SCAN_MODE", "QR_CODE_MODE") }
        runCatching { scanLauncher.launch(intent) }.onFailure { notice("未安装扫码应用，可用粘贴导入") }
        Unit
    }
    var syncVersion by remember { mutableStateOf(0) }
    val subUrls = remember(syncVersion) { RemoteSourceSync.urls() }
    val lastSyncAt = remember(syncVersion) { RemoteSourceSync.lastSyncAt() }
    val lastSyncResult = remember(syncVersion) { RemoteSourceSync.lastResult() }
    var addSub by rememberSaveable { mutableStateOf(false) }
    var subDialog by rememberSaveable { mutableStateOf<String?>(null) }
    var syncing by remember { mutableStateOf(false) }
    val addVodInput: (String, String, () -> Unit) -> Unit = { input, name, done ->
        scope.launch {
            val result = vod.addSource(input, name)
            done()
            result.onSuccess { outcome ->
                addVod = false; importRule = false
                when (outcome) {
                    is AddOutcome.Done -> notice(outcome.message)
                    is AddOutcome.Choose -> plan = outcome.plan
                }
            }.onFailure { notice(it.message ?: "添加失败") }
        }
    }

    SettingsPage(title = "源与订阅", onBack = onBack, tag = "source_manager") {
        // 第 3 波：剪贴板里检测到 JSON / TVBox / 规则地址时，顶部轻量提示条一键导入。
        ClipboardImportBanner(onNotice = notice)
        // d19：添加源后的后台体检进度（不挡操作）与结果告知。
        val healthProgress by SourceHealth.progress.collectAsStateWithLifecycle()
        val healthReport by SourceHealth.report.collectAsStateWithLifecycle()
        healthProgress?.let { p ->
            SettingsGroup(title = "正在检查新添加的源") {
                item {
                    BasicComponent(
                        title = "已检查 ${p.done} / ${p.total}",
                        endActions = { CircularProgressIndicator(modifier = Modifier.size(20.dp)) },
                        modifier = Modifier.testTag("source_health_progress"),
                    )
                }
            }
        }
        SourceHealthDialog(healthReport) { SourceHealth.dismissReport() }
        // d8：影视（苹果CMS JSON 接口 / TVBox 配置里的苹果CMS 站点），只解析用户自己填的地址。
        SettingsGroup(
            title = "影视接口",
        ) {
            // 第 3 波：按类型分组清晰显示（苹果CMS 接口 / TVBox 爬虫 / 聚合）；组内顺序可用弹窗里的上移 / 下移调整。
            siteGroups.forEach { (groupName, groupSites) ->
                if (groupSites.isNotEmpty()) {
                    item {
                        Text(groupName, style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.SemiBold),
                            color = COUITheme.colorScheme.labelSecondary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("source_vod_group"))
                    }
                }
                groupSites.forEach { site ->
                item {
                    val rec = healthRecords[site.id]
                    val healthText = when {
                        site.isAggregate || site.isSpider -> null
                        rec?.abnormal == true -> rec.statusLabel ?: "异常"
                        rec?.lastOk == true -> "实测 ${rec.avgLatencyMs}ms"
                        site.unverifiedOnSandbox -> "待手机体检"
                        else -> null
                    }
                    SwitchWithDividerPreference(
                        checked = site.enabled,
                        onCheckedChange = { vod.setSiteEnabled(site.id, it) },
                        title = site.name,
                        summary = (when {
                            site.isAggregate -> "聚合 ${vod.membersOf(site).size} 个接口 · 搜索与列表去重合并"
                            // d17：jar 爬虫站点；加载失败时直接写原因。
                            site.isSpider -> vod.loadErrorOf(site)?.let { "加载失败：$it" }
                                ?: ("TVBox 配置 · 爬虫插件 · " + site.spiderApi.removePrefix("csp_") + if (!site.searchable) " · 不可搜索" else "")
                            else -> (when {
                                site.origin == BuiltinSources.SITE_ORIGIN -> "内置精选 · "
                                site.origin.startsWith(RemoteSourceSync.ORIGIN_PREFIX) -> site.origin + " · "
                                site.origin.isNotEmpty() -> "TVBox 配置 · "
                                else -> "苹果CMS 接口 · "
                            }) + (if (site.format == VodFormat.XML) "XML · " else "") + site.api.substringAfter("://").substringBefore('/')
                        }) + (healthText?.let { " · $it" } ?: ""),
                        onClick = { vodDialog = site.id },
                        modifier = Modifier.testTag("source_vod_${site.id}"),
                    )
                }
                }
            }
            vodConfigs.forEach { config ->
                item {
                    // d18：标题只留配置名；数量压成一行不折行；点开是 COUI 对话框（重新选择 / 删除），与站点、规则的删除方式一致。
                    ArrowPreference(
                        title = config.name,
                        summary = "${config.candidates.size} 个站点 · 已启用 ${vodSites.count { it.origin == config.origin && it.enabled && !it.isAggregate }}",
                        onClick = { configDialog = config.origin },
                        modifier = Modifier.testTag("source_vod_config"),
                    )
                }
            }
            item {
                BasicComponent(
                    title = "添加影视接口",
                    titleColor = io.github.suqi8.coui.kmp.basic.BasicComponentDefaults.titleColor(color = COUITheme.colorScheme.primaryText),
                    startAction = { Icon(COUIIcons.Add, null, tint = COUITheme.colorScheme.primary, modifier = Modifier.size(24.dp)) },
                    onClick = { addVod = true },
                    modifier = Modifier.testTag("source_add_vod"),
                )
            }
            item {
                BasicComponent(
                    title = "扫码导入",
                    titleColor = io.github.suqi8.coui.kmp.basic.BasicComponentDefaults.titleColor(color = COUITheme.colorScheme.primaryText),
                    startAction = { Icon(COUIIcons.Scan, null, tint = COUITheme.colorScheme.primary, modifier = Modifier.size(24.dp)) },
                    onClick = startScan,
                    modifier = Modifier.testTag("source_scan_import"),
                )
            }
            item {
                // 下一包：手机本地活体体检（ac=list + 抽样 m3u8 检查 #EXTM3U）；只降权不删除。
                BasicComponent(
                    title = if (healthChecking) "正在体检…" else "立即体检影视源",
                    titleColor = io.github.suqi8.coui.kmp.basic.BasicComponentDefaults.titleColor(color = COUITheme.colorScheme.primaryText),
                    startAction = {
                        if (healthChecking) CircularProgressIndicator(modifier = Modifier.size(20.dp))
                        else Icon(COUIIcons.Refresh, null, tint = COUITheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                    },
                    onClick = {
                        if (!healthChecking) {
                            healthChecking = true
                            scope.launch {
                                val total = vodSites.count { it.enabled && !it.isAggregate && !it.isSpider }
                                val passed = runCatching { vod.checkVodHealthNow() }.getOrDefault(0)
                                healthChecking = false
                                notice("体检完成：$passed/$total 可用")
                            }
                        }
                    },
                    modifier = Modifier.testTag("source_vod_health"),
                )
            }
        }
        // 下一包：远端公开多仓订阅——启动超过 24h 且有网络时静默拉新合并；只追新，不覆盖 / 不删除用户源。
        SettingsGroup(
            title = "远端多仓订阅",
        ) {
            subUrls.forEach { url ->
                item {
                    ArrowPreference(
                        title = url.substringAfter("://").substringBefore('/'),
                        summary = (lastSyncResult.ifBlank { "尚未同步" }) + " · " + formatDate(lastSyncAt),
                        onClick = { subDialog = url },
                        modifier = Modifier.testTag("source_sub_url"),
                    )
                }
            }
            item {
                BasicComponent(
                    title = "添加订阅地址",
                    titleColor = io.github.suqi8.coui.kmp.basic.BasicComponentDefaults.titleColor(color = COUITheme.colorScheme.primaryText),
                    startAction = { Icon(COUIIcons.Add, null, tint = COUITheme.colorScheme.primary, modifier = Modifier.size(24.dp)) },
                    onClick = { addSub = true },
                    modifier = Modifier.testTag("source_sub_add"),
                )
            }
            item {
                BasicComponent(
                    title = if (syncing) "正在同步…" else "立即同步",
                    titleColor = io.github.suqi8.coui.kmp.basic.BasicComponentDefaults.titleColor(color = COUITheme.colorScheme.primaryText),
                    startAction = {
                        if (syncing) CircularProgressIndicator(modifier = Modifier.size(20.dp))
                        else Icon(COUIIcons.Refresh, null, tint = COUITheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                    },
                    onClick = {
                        if (!syncing) {
                            if (subUrls.isEmpty()) notice("先添加一个订阅地址")
                            else {
                                syncing = true
                                scope.launch {
                                    val report = runCatching { vod.syncRemoteSubscriptions() }.getOrNull()
                                    syncing = false
                                    syncVersion++
                                    notice(report?.summary ?: "同步失败，稍后再试")
                                }
                            }
                        }
                    },
                    modifier = Modifier.testTag("source_sub_sync"),
                )
            }
        }
        SettingsGroup(
            title = "动漫规则",
        ) {
            rules.forEach { installed ->
                val rule = installed.rule
                item {
                    SwitchWithDividerPreference(
                        checked = installed.enabled,
                        onCheckedChange = { repo.setRuleEnabled(rule.name, it) },
                        title = rule.name,
                        summary = buildString {
                            append(if (rule.version.isNotEmpty()) "版本 ${rule.version}" else "未标版本")
                            append(if (installed.repoUrl.isNotEmpty()) " · 规则仓库" else " · 手动导入")
                            if (!rule.supported) append(" · 暂不支持 API 模式")
                            if (rule.antiCrawler.enabled) append(" · 可能需要验证")
                        },
                        onClick = { ruleDialog = rule.name },
                        modifier = Modifier.testTag("source_rule_${rule.name}"),
                    )
                }
            }
            item {
                BasicComponent(
                    title = "导入规则",
                    titleColor = io.github.suqi8.coui.kmp.basic.BasicComponentDefaults.titleColor(color = COUITheme.colorScheme.primaryText),
                    startAction = { Icon(COUIIcons.Import, null, tint = COUITheme.colorScheme.primary, modifier = Modifier.size(24.dp)) },
                    onClick = { importRule = true },
                    modifier = Modifier.testTag("source_import_rule"),
                )
            }
        }
        if (repos.isNotEmpty()) {
            SettingsGroup(title = "规则仓库") {
                repos.forEach { r ->
                    item {
                        ArrowPreference(
                            title = r.indexUrl.substringAfter("://").substringBefore('/'),
                            summary = "${r.entries.size} 条规则 · 上次检查 ${formatDate(r.lastChecked)}",
                            endActions = {
                                val installedCount = rules.count { it.repoUrl == r.indexUrl }
                                SettingsValueText("已导入 $installedCount")
                            },
                            onClick = { repoSheet = r.indexUrl },
                            modifier = Modifier.testTag("source_repo"),
                        )
                    }
                }
            }
        }

        // 第二十八轮（统一设置页单一头像）：短剧账号（红果 flavor 文案「红果账号」）退居数据源后台，
        // 不再在「我的」首页和叠幕主账号抢位置。功能全部保留：登录 / 切换 / 我的预约都从这里进。
        val hasHongguoAccount = hongguoAccountSignedIn || !hongguoAccountName.isNullOrBlank()
        SettingsGroup(
            title = "数据源账号",
        ) {
            item {
                ArrowPreference(
                    title = BrandText.account,
                    modifier = Modifier.testTag("source_hongguo_account"),
                    startAction = {
                        HongguoAccountGlyph(signedIn = hasHongguoAccount, name = hongguoAccountName, avatar = hongguoAccountAvatar)
                    },
                    endActions = { SettingsValueText(if (hasHongguoAccount) hongguoAccountName ?: "已登录" else "去登录") },
                    onClick = onOpenHongguoAccount,
                )
            }
            if (hongguoAccountSignedIn) {
                item {
                    ArrowPreference(
                        title = "我的预约",
                        modifier = Modifier.testTag("source_hongguo_reservations"),
                        onClick = onOpenHongguoReservations,
                    )
                }
            }
        }

        // ---------- 对话框（放在页面内容里、不在 lazy item 里） ----------
        ImportRuleDialog(
            show = importRule,
            onDismiss = { importRule = false },
            onImport = { input, done ->
                scope.launch {
                    val result = repo.importRules(input)
                    // 转交影视导入时保持原弹窗忙碌，避免连续点按重复提交。
                    val vodInput = result.getOrNull()?.vodInput
                    if (vodInput != null) {
                        addVodInput(vodInput, "", done)
                        return@launch
                    }
                    done()
                    result.onSuccess {
                        importRule = false
                        notice(it.message)
                        if (it.repoUrl != null) repoSheet = it.repoUrl
                    }.onFailure { notice(it.message ?: "导入失败") }
                }
            },
        )
        VodSourceDialog(
            show = addVod,
            onDismiss = { addVod = false },
            onAdd = addVodInput,
        )
        // 下一包：添加远端多仓订阅地址（只保存地址，下一次「立即同步」或超过 24h 自动同步时才拉取）。
        SubUrlDialog(
            show = addSub,
            onDismiss = { addSub = false },
            onAdd = { url ->
                if (RemoteSourceSync.addUrl(url)) {
                    syncVersion++
                    addSub = false
                    notice("已添加订阅地址，点「立即同步」或在 24 小时内自动合并新站")
                } else notice("地址无效或已在订阅列表里")
            },
        )
        val dialogSub = subUrls.firstOrNull { it == subDialog }
        OverlayDialog(
            show = dialogSub != null,
            title = "订阅地址",
            summary = dialogSub,
            onDismissRequest = { subDialog = null },
        ) {
            DialogButtonBar(
                negative = DialogButtonBarAction("关闭") { subDialog = null },
                positive = DialogButtonBarAction("立即同步") {
                    subDialog = null
                    if (!syncing) {
                        syncing = true
                        scope.launch {
                            val report = runCatching { vod.syncRemoteSubscriptions() }.getOrNull()
                            syncing = false; syncVersion++
                            notice(report?.summary ?: "同步失败，稍后再试")
                        }
                    }
                },
                neutral = DialogButtonBarAction("移除订阅") {
                    dialogSub?.let { RemoteSourceSync.removeUrl(it); syncVersion++; notice("已移除订阅（已合并的站点保留）") }
                    subDialog = null
                },
            )
        }
        ImportPlanSheet(plan, onDismiss = { plan = null }) { p, selected, aggregate, aggName, done ->
            scope.launch {
                try {
                    val message = vod.applyImport(p, selected, aggregate, aggName)
                    plan = null
                    notice(message)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    notice(error.message ?: "保存站点失败，请重试")
                } finally {
                    done()
                }
            }
        }
        val dialogSite = vodSites.firstOrNull { it.id == vodDialog }
        OverlayDialog(
            show = dialogSite != null,
            title = dialogSite?.name,
            summary = dialogSite?.let { s ->
                (if (s.isAggregate) "聚合：" + vod.membersOf(s).joinToString("、") { it.name } else "接口：${s.api}") +
                    (when {
                        s.origin == BuiltinSources.SITE_ORIGIN -> "\n内置精选源（已预先筛选，可直接开关或删除）"
                        s.origin.isNotEmpty() -> "\n来自配置：${s.origin.take(120)}"
                        else -> ""
                    })
            },
            onDismissRequest = { vodDialog = null },
            customContent = {
                dialogSite?.let { s ->
                    val group = siteGroups.first { s in it.second }.second
                    val idx = group.indexOf(s)
                    fun moveTo(target: Int) {
                        val neighbor = group.getOrNull(target) ?: return
                        vod.moveSite(s.id, vodSites.indexOf(neighbor) - vodSites.indexOf(s))
                        vodDialog = null
                    }
                    Column {
                        BasicComponent(
                            title = "上移",
                            enabled = idx > 0,
                            modifier = Modifier.testTag("source_vod_up"),
                            onClick = { moveTo(idx - 1) },
                        )
                        BasicComponent(
                            title = "下移",
                            enabled = idx in 0 until group.lastIndex,
                            modifier = Modifier.testTag("source_vod_down"),
                            onClick = { moveTo(idx + 1) },
                        )
                        BasicComponent(
                            title = if (testingSite == s.id) "正在测速…" else "单独测速",
                            enabled = testingSite == null && !s.isAggregate,
                            modifier = Modifier.testTag("source_vod_speed"),
                            onClick = {
                                if (testingSite == null) {
                                    testingSite = s.id
                                    scope.launch {
                                        val rec = runCatching { vod.checkSiteHealthNow(s.id) }.getOrNull()
                                        testingSite = null
                                        notice(if (rec?.lastOk == true) "测速完成：${rec.avgLatencyMs}ms"
                                            else "测速失败：${rec?.statusLabel ?: rec?.lastError ?: "不可用"}")
                                    }
                                }
                            },
                        )
                    }
                }
            },
        ) {
            DialogButtonBar(
                negative = DialogButtonBarAction("关闭") { vodDialog = null },
                positive = DialogButtonBarAction("设为主页源") { dialogSite?.let { com.hongguo.android.switchHomeSource(context, HomeSource(HomeSourceKind.VOD, it.id)); notice("首页改为「${it.name}」") }; vodDialog = null },
                neutral = DialogButtonBarAction("删除") {
                    dialogSite?.let { vod.deleteSite(it.id); notice("已删除「${it.name}」") }
                    vodDialog = null
                },
            )
        }
        val dialogConfig = vodConfigs.firstOrNull { it.origin == configDialog }
        OverlayDialog(
            show = dialogConfig != null && !confirmDeleteConfig,
            title = dialogConfig?.name,
            summary = dialogConfig?.let { c ->
                "共 ${c.candidates.size} 个站点，可用 ${c.candidates.count { it.supported }} 个，已启用 ${vodSites.count { it.origin == c.origin && it.enabled && !it.isAggregate }} 个" +
                    "\n来自：${c.origin.take(120)}"
            },
            onDismissRequest = { configDialog = null },
        ) {
            DialogButtonBar(
                negative = DialogButtonBarAction("关闭") { configDialog = null },
                positive = DialogButtonBarAction("重新选择") { dialogConfig?.let { plan = vod.reopenPlan(it.origin) }; configDialog = null },
                neutral = DialogButtonBarAction("删除") { confirmDeleteConfig = true },
            )
        }
        OverlayDialog(
            show = dialogConfig != null && confirmDeleteConfig,
            title = "删除「${dialogConfig?.name.orEmpty()}」？",
            summary = "这份配置导入的站点、由它合成的聚合资源和下载的爬虫插件都会一起删除。",
            onDismissRequest = { confirmDeleteConfig = false; configDialog = null },
        ) {
            DialogButtonBar(
                negative = DialogButtonBarAction("取消") { confirmDeleteConfig = false },
                positive = DialogButtonBarAction("删除") {
                    dialogConfig?.let { c -> vod.deleteConfig(c.origin); notice("已删除「${c.name}」") }
                    confirmDeleteConfig = false; configDialog = null
                },
            )
        }
        val dialogRule = rules.firstOrNull { it.rule.name == ruleDialog }
        OverlayDialog(
            show = dialogRule != null,
            title = dialogRule?.rule?.name,
            summary = dialogRule?.let { r ->
                buildString {
                    append("版本：${r.rule.version.ifEmpty { "未标" }}\n")
                    append("站点：${r.rule.baseUrl.ifEmpty { "未填写" }}\n")
                    append("来源：${r.repoUrl.ifEmpty { r.sourceUrl.ifEmpty { "粘贴导入" } }}")
                }
            },
            onDismissRequest = { ruleDialog = null },
            customContent = {
                dialogRule?.let { r ->
                    val name = r.rule.name
                    val idx = rules.indexOfFirst { it.rule.name == name }
                    Column {
                        BasicComponent(
                            title = "上移",
                            enabled = idx > 0,
                            modifier = Modifier.testTag("source_rule_up"),
                            onClick = { repo.moveRule(name, -1); ruleDialog = null },
                        )
                        BasicComponent(
                            title = "下移",
                            enabled = idx >= 0 && idx < rules.size - 1,
                            modifier = Modifier.testTag("source_rule_down"),
                            onClick = { repo.moveRule(name, 1); ruleDialog = null },
                        )
                        BasicComponent(
                            title = if (testingRule == name) "正在测速…" else "单独测速",
                            enabled = testingRule == null && r.rule.supported,
                            modifier = Modifier.testTag("source_rule_speed"),
                            onClick = {
                                if (testingRule == null) {
                                    testingRule = name
                                    scope.launch {
                                        val started = SystemClock.elapsedRealtime()
                                        val health = runCatching { SourceHealth.checkRule(repo.http, r.rule) }.getOrNull()
                                        val elapsed = SystemClock.elapsedRealtime() - started
                                        testingRule = null
                                        notice(when (health) {
                                            is Health.Ok -> "测速完成：${elapsed}ms"
                                            is Health.Dead -> "不可用：${health.reason}"
                                            is Health.Flaky -> "不稳定：${health.reason}"
                                            null -> "测速失败"
                                        })
                                    }
                                }
                            },
                        )
                    }
                }
            },
        ) {
            DialogButtonBar(
                negative = DialogButtonBarAction("关闭") { ruleDialog = null },
                positive = null,
                neutral = DialogButtonBarAction("删除规则") {
                    dialogRule?.let { repo.deleteRule(it.rule.name); notice("已删除规则「${it.rule.name}」") }
                    ruleDialog = null
                },
            )
        }
        RepoSheet(
            repoUrl = repoSheet,
            repos = repos,
            rules = rules,
            onDismiss = { repoSheet = null },
            onImport = { url, names, done ->
                scope.launch {
                    val result = repo.importFromRepo(url, names)
                    done()
                    result.onSuccess { notice(if (names.size == 1) "已导入「${names.first()}」" else "已导入 $it 条规则") }
                        .onFailure { notice(it.message ?: "导入失败") }
                }
            },
            onCheck = { url, done ->
                scope.launch {
                    val result = repo.checkRepoUpdates(url)
                    done()
                    result.onSuccess { notice(if (it == 0) "已是最新" else "已更新 $it 条规则") }
                        .onFailure { notice(it.message ?: "检查失败") }
                }
            },
            onDelete = { url -> repo.deleteRepo(url); repoSheet = null; notice("已移除规则仓库（已导入的规则保留）") },
        )
    }
}

@Composable
private fun ImportRuleDialog(show: Boolean, onDismiss: () -> Unit, onImport: (String, () -> Unit) -> Unit) {
    var input by rememberSaveable(show) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    OverlayDialog(
        show = show,
        title = "导入规则",
        onDismissRequest = { if (!busy) onDismiss() },
        customContent = {
            Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(value = input, onValueChange = { input = it }, label = "规则 JSON 或地址", maxLines = 6,
                    modifier = Modifier.fillMaxWidth().testTag("rule_input"))
                if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp)
                    Text("正在导入…", style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
                }
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction("取消", enabled = !busy) { onDismiss() },
            positive = DialogButtonBarAction("导入", enabled = !busy && input.isNotBlank(), recommended = true) {
                busy = true
                onImport(input) { busy = false }
            },
        )
    }
}

@Composable
private fun RepoSheet(
    repoUrl: String?,
    repos: List<RuleRepo>,
    rules: List<InstalledRule>,
    onDismiss: () -> Unit,
    onImport: (String, List<String>, () -> Unit) -> Unit,
    onCheck: (String, () -> Unit) -> Unit,
    onDelete: (String) -> Unit,
) {
    val repo = repos.firstOrNull { it.indexUrl == repoUrl }
    var busy by remember { mutableStateOf(false) }
    OverlayBottomSheet(
        enablePullUp = false,
        show = repo != null,
        title = "规则仓库",
        allowDismiss = !busy,
        onDismissRequest = { if (!busy) onDismiss() },
    ) {
        if (repo == null) return@OverlayBottomSheet
        val installed = rules.filter { it.repoUrl == repo.indexUrl }.associateBy { it.rule.name }
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).couiVerticalScroll(rememberScrollState()).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(repo.indexUrl, style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { busy = true; onImport(repo.indexUrl, repo.entries.map { it.name }) { busy = false } },
                    enabled = !busy, colors = ButtonDefaults.buttonColorsPrimary(), modifier = Modifier.weight(1f).testTag("repo_import_all")) {
                    Text("全部导入", color = COUITheme.colorScheme.onPrimary, style = COUITheme.textStyles.buttonM)
                }
                Button(onClick = { busy = true; onCheck(repo.indexUrl) { busy = false } }, enabled = !busy,
                    modifier = Modifier.weight(1f).testTag("repo_check")) {
                    Text("检查更新", style = COUITheme.textStyles.buttonM)
                }
            }
            if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp)
                Text("正在处理…", style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
            }
            Card {
                CardListGroup {
                    repo.entries.forEach { entry ->
                        item {
                            val local = installed[entry.name]
                            val state = when {
                                local == null -> "导入"
                                entry.version.isNotEmpty() && local.rule.version != entry.version -> "更新"
                                else -> null
                            }
                            BasicComponent(
                                title = entry.name,
                                summary = buildString {
                                    append("版本 ${entry.version.ifEmpty { "-" }} · 更新于 ${formatDate(entry.lastUpdate)}")
                                    if (entry.author.isNotEmpty()) append(" · ${entry.author}")
                                    if (entry.antiCrawlerEnabled) append(" · 需验证")
                                },
                                endActions = {
                                    if (state != null) TextButton(state, enabled = !busy, onClick = {
                                        busy = true; onImport(repo.indexUrl, listOf(entry.name)) { busy = false }
                                    }, minWidth = 0.dp, materialBackdrop = false,
                                        colors = ButtonDefaults.textButtonColorsBorderless(textColor = COUITheme.colorScheme.primaryText))
                                    else SettingsValueText("已导入")
                                },
                            )
                        }
                    }
                }
            }
            TextButton("移除此仓库", enabled = !busy, onClick = { onDelete(repo.indexUrl) }, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColorsBorderless(textColor = COUITheme.colorScheme.error), materialBackdrop = false)
        }
    }
}


@Composable
private fun SubUrlDialog(show: Boolean, onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var input by rememberSaveable(show) { mutableStateOf("") }
    OverlayDialog(
        show = show,
        title = "添加订阅地址",
        onDismissRequest = onDismiss,
        customContent = {
            Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(value = input, onValueChange = { input = it }, label = "订阅地址 https://…", singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("source_sub_input"))
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction("取消") { onDismiss() },
            positive = DialogButtonBarAction("添加", enabled = input.trim().startsWith("http"), recommended = true) { onAdd(input.trim()) },
            neutral = null,
        )
    }
}

@Composable
private fun VodSourceDialog(show: Boolean, onDismiss: () -> Unit, onAdd: (String, String, () -> Unit) -> Unit) {
    var name by rememberSaveable(show) { mutableStateOf("") }
    var input by rememberSaveable(show) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    OverlayDialog(
        show = show,
        title = "添加影视接口",
        onDismissRequest = { if (!busy) onDismiss() },
        customContent = {
            Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(value = name, onValueChange = { name = it }, label = "名称（可不填）", singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("vod_name"))
                TextField(value = input, onValueChange = { input = it }, label = "接口 / 配置地址，或粘贴配置",
                    maxLines = 6, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("vod_input"))
                if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp)
                    Text("正在读取…", style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
                }
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction("取消", enabled = !busy) { onDismiss() },
            positive = DialogButtonBarAction("添加", enabled = !busy && input.isNotBlank(), recommended = true) {
                busy = true
                onAdd(input, name) { busy = false }
            },
        )
    }
}

/**
 * d16：多源配置的勾选面板。默认全选可用站点；不支持的灰显并写明原因（爬虫插件、非 http 地址等）；
 * 「启用聚合」把勾选的站点合成一个资源（页面管理 / 源胶囊里只显示一个，可改名改图标），搜索与列表按作品去重。
 */
@Composable
private fun ImportPlanSheet(
    plan: ImportPlan?,
    onDismiss: () -> Unit,
    onApply: (ImportPlan, Set<String>, Boolean, String, () -> Unit) -> Unit,
) {
    var selected by remember(plan) { mutableStateOf(plan?.selected.orEmpty()) }
    var aggregate by remember(plan) { mutableStateOf(plan?.aggregate ?: false) }
    var aggName by remember(plan) { mutableStateOf(plan?.aggregateName.orEmpty()) }
    var busy by remember(plan) { mutableStateOf(false) }
    OverlayBottomSheet(show = plan != null, title = plan?.name ?: "选择站点",
        enablePullUp = false, onDismissRequest = { if (!busy) onDismiss() }) {
        if (plan == null) return@OverlayBottomSheet
        val usable = plan.candidates.filter { it.supported }
        Column(Modifier.fillMaxWidth().heightIn(max = 600.dp).couiVerticalScroll(rememberScrollState()).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("共 ${plan.candidates.size} 个站点，可用 ${usable.size} 个，已勾选 ${selected.size} 个",
                style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
            plan.notes.forEach { Text(it, style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary) }
            Card {
                CardListGroup {
                    item {
                        SwitchPreference(
                            checked = aggregate,
                            onCheckedChange = { aggregate = it },
                            title = "启用聚合",
                            summary = "把勾选的站点合成一个资源：搜索与列表同一作品只出一条，详情里可切换播放源",
                            modifier = Modifier.testTag("plan_aggregate"),
                        )
                    }
                    if (aggregate) item {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            TextField(value = aggName, onValueChange = { aggName = it }, label = "聚合资源名称", singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("plan_agg_name"))
                        }
                    }
                }
            }
            if (usable.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton("全选", onClick = { selected = usable.map { it.api }.toSet() }, minWidth = 0.dp, modifier = Modifier.testTag("plan_all"))
                TextButton("全不选", onClick = { selected = emptySet() }, minWidth = 0.dp, modifier = Modifier.testTag("plan_none"))
            }
            val groups = plan.candidates.groupBy { it.repo }
            groups.forEach { (repoName, list) ->
                if (repoName.isNotEmpty()) Text(repoName, style = COUITheme.textStyles.bodyM, color = COUITheme.colorScheme.labelPrimary)
                Card {
                    CardListGroup {
                        list.forEach { c ->
                            item {
                                val checked = c.supported && c.api in selected
                                BasicComponent(
                                    title = c.name,
                                    summary = c.unsupported ?: when {
                                        c.isSpider -> "爬虫插件 · " + c.spiderApi.removePrefix("csp_") + if (!c.searchable) " · 不可搜索" else ""
                                        else -> (if (c.type == 0) "苹果CMS XML · " else "苹果CMS JSON · ") + c.api.substringAfter("://").substringBefore('/')
                                    },
                                    enabled = c.supported,
                                    endActions = {
                                        Checkbox(state = if (checked) ToggleableState.On else ToggleableState.Off, onClick = null, enabled = c.supported)
                                    },
                                    onClick = if (c.supported) ({ selected = if (checked) selected - c.api else selected + c.api }) else null,
                                    modifier = Modifier.testTag(if (c.supported) "plan_site" else "plan_site_unsupported"),
                                )
                            }
                        }
                    }
                }
            }
            Button(
                onClick = { busy = true; onApply(plan, selected, aggregate, aggName) { busy = false } },
                enabled = !busy && (selected.isNotEmpty() || plan.existing),
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier.fillMaxWidth().testTag("plan_apply"),
            ) {
                Text(if (plan.existing) "保存" else "启用 ${selected.size} 个站点", color = COUITheme.colorScheme.onPrimary, style = COUITheme.textStyles.buttonM)
            }
        }
    }
}


/** d19：添加源体检结果——「已导入 N 个，自动移除 M 个」，可展开逐条看「源名 · 原因」；暂时连不上的单列（已保留）。 */
@Composable
private fun SourceHealthDialog(report: HealthReport?, onDismiss: () -> Unit) {
    var expanded by rememberSaveable(report) { mutableStateOf(false) }
    OverlayDialog(
        show = report != null,
        title = report?.title,
        summary = report?.flaky?.takeIf { it.isNotEmpty() }?.let { "暂时连不上 ${it.size} 个，已保留" },
        onDismissRequest = onDismiss,
    ) {
        val r = report ?: return@OverlayDialog
        Column(Modifier.fillMaxWidth().testTag("source_health_dialog"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (r.removed.isNotEmpty() || r.flaky.isNotEmpty()) {
                TextButton(if (expanded) "收起明细" else "查看明细", onClick = { expanded = !expanded },
                    modifier = Modifier.fillMaxWidth().testTag("source_health_expand"))
            }
            androidx.compose.animation.AnimatedVisibility(expanded) {
                Column(Modifier.fillMaxWidth().heightIn(max = 280.dp).couiVerticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (r.removed.isNotEmpty()) Text("已移除", style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary)
                    r.removed.forEach { Text("${it.name} · ${it.reason}", style = COUITheme.textStyles.bodyM, color = COUITheme.colorScheme.labelPrimary) }
                    if (r.flaky.isNotEmpty()) Text("暂时连不上（已保留）", style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary,
                        modifier = Modifier.padding(top = 8.dp))
                    r.flaky.forEach { Text("${it.name} · ${it.reason}", style = COUITheme.textStyles.bodyM, color = COUITheme.colorScheme.labelPrimary) }
                }
            }
            DialogButtonBar(negative = null, positive = DialogButtonBarAction("知道了") { onDismiss() }, neutral = null)
        }
    }
}

/** 数据源账号行的图标：与原来「我的」账号卡片同一套头像（有头像显示头像，已登录无头像显示首字，未登录显示克制占位）。 */
@Composable
private fun HongguoAccountGlyph(signedIn: Boolean, name: String?, avatar: String?) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (signedIn) COUITheme.colorScheme.containerRed else COUITheme.colorScheme.container4),
        contentAlignment = Alignment.Center,
    ) {
        if (signedIn) {
            val initial = name?.trim()?.firstOrNull()?.toString() ?: if (BuildConfig.DIEMU_BRAND) "短" else "果"
            Text(initial, color = COUITheme.colorScheme.primaryText, style = COUITheme.textStyles.bodyM, fontWeight = FontWeight.Bold)
        } else {
            Icon(COUIIcons.Contacts, null, Modifier.size(20.dp), tint = COUITheme.colorScheme.labelSecondary)
        }
        AccountAvatarImage(avatar)
    }
}
