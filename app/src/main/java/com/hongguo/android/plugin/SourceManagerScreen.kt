package com.hongguo.android.plugin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import io.github.suqi8.coui.kmp.icon.extended.Import
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PagerFooterPreference
import io.github.suqi8.coui.kmp.preference.SwitchWithDividerPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.launch

/**
 * sync17-d7「源管理」：设置风格页（SettingsPage = CouiPageScaffold + PreferenceCategory + Card + CardListGroup，
 * 同「设置」各二级页）。三组：电视直播源 / 动漫规则 / 规则仓库。对话框与底部弹窗都是 COUI Overlay 组件，
 * 模糊来自页面脚手架提供的 LocalPanelMaterialBlur。App 不带任何内置源。
 */
@Composable
internal fun SourceManagerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val repo = remember(context) { PluginRepository.get(context) }
    val playlists by repo.playlists.collectAsStateWithLifecycle()
    val rules by repo.rules.collectAsStateWithLifecycle()
    val repos by repo.repos.collectAsStateWithLifecycle()
    val notice = LocalAppNotice.current
    val scope = rememberCoroutineScope()

    var addPlaylist by rememberSaveable { mutableStateOf(false) }
    var importRule by rememberSaveable { mutableStateOf(false) }
    var playlistDialog by rememberSaveable { mutableStateOf<String?>(null) }
    var ruleDialog by rememberSaveable { mutableStateOf<String?>(null) }
    var repoSheet by rememberSaveable { mutableStateOf<String?>(null) }
    val vod = remember(context) { VodRepository.get(context) }
    val vodSites by vod.sites.collectAsStateWithLifecycle()
    var addVod by rememberSaveable { mutableStateOf(false) }
    var vodDialog by rememberSaveable { mutableStateOf<String?>(null) }

    SettingsPage(title = "源管理", onBack = onBack, tag = "source_manager") {
        SettingsGroup(
            title = "电视直播源",
            footer = "支持 M3U / M3U8 播放列表地址，或直接粘贴列表内容。节目单（XMLTV）会自动读取列表头里的 url-tvg，也可在直播源里手动填写。",
        ) {
            playlists.forEach { playlist ->
                item {
                    BasicComponent(
                        title = playlist.name,
                        summary = buildString {
                            append("${playlist.channelCount} 个频道")
                            append(if (playlist.url.isEmpty()) " · 粘贴导入" else " · 地址导入")
                            if (playlist.epgUrl.isNotBlank()) append(" · 有节目单")
                        },
                        onClick = { playlistDialog = playlist.id },
                        modifier = Modifier.testTag("source_playlist_${playlist.id}"),
                    )
                }
            }
            item {
                BasicComponent(
                    title = "添加直播源",
                    titleColor = io.github.suqi8.coui.kmp.basic.BasicComponentDefaults.titleColor(color = COUITheme.colorScheme.primaryText),
                    startAction = { Icon(COUIIcons.Add, null, tint = COUITheme.colorScheme.primary, modifier = Modifier.size(24.dp)) },
                    onClick = { addPlaylist = true },
                    modifier = Modifier.testTag("source_add_playlist"),
                )
            }
        }
        // d8：影视（苹果CMS JSON 接口 / TVBox 配置里的苹果CMS 站点），只解析用户自己填的地址。
        SettingsGroup(
            title = "影视接口",
            footer = "支持苹果CMS 采集接口（JSON），或 TVBox 配置地址 / 粘贴配置（只导入其中 type 1 的苹果CMS 站点，XML 与爬虫站点暂不支持）。开关控制是否参与首页与搜索。",
        ) {
            vodSites.forEach { site ->
                item {
                    SwitchWithDividerPreference(
                        checked = site.enabled,
                        onCheckedChange = { vod.setSiteEnabled(site.id, it) },
                        title = site.name,
                        summary = (if (site.origin.isNotEmpty()) "TVBox 配置 · " else "苹果CMS 接口 · ") + site.api.substringAfter("://").substringBefore('/'),
                        onClick = { vodDialog = site.id },
                        modifier = Modifier.testTag("source_vod_${site.id}"),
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
        }
        SettingsGroup(
            title = "动漫规则",
            footer = "兼容 Kazumi 规则（XPath 模式）。可粘贴规则 JSON，或填写单条规则地址、规则仓库的 index.json 地址。开关控制是否参与搜索。",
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

        // ---------- 对话框（放在页面内容里、不在 lazy item 里） ----------
        AddPlaylistDialog(
            show = addPlaylist,
            onDismiss = { addPlaylist = false },
            onAdd = { input, name, done ->
                scope.launch {
                    val result = repo.addPlaylist(input, name)
                    done()
                    result.onSuccess { addPlaylist = false; notice("已添加「${it.name}」，共 ${it.channelCount} 个频道") }
                        .onFailure { notice(it.message ?: "添加失败") }
                }
            },
        )
        ImportRuleDialog(
            show = importRule,
            onDismiss = { importRule = false },
            onImport = { input, done ->
                scope.launch {
                    val result = repo.importRules(input)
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
            onAdd = { input, name, done ->
                scope.launch {
                    val result = vod.addSource(input, name)
                    done()
                    result.onSuccess { addVod = false; notice(it) }.onFailure { notice(it.message ?: "添加失败") }
                }
            },
        )
        val dialogSite = vodSites.firstOrNull { it.id == vodDialog }
        OverlayDialog(
            show = dialogSite != null,
            title = dialogSite?.name,
            summary = dialogSite?.let { "接口：${it.api}" + (if (it.origin.isNotEmpty()) "\n来自配置：${it.origin}" else "") },
            onDismissRequest = { vodDialog = null },
        ) {
            DialogButtonBar(
                negative = DialogButtonBarAction("关闭") { vodDialog = null },
                positive = DialogButtonBarAction("设为首页") { dialogSite?.let { vod.selectSite(it.id); notice("首页改为「${it.name}」") }; vodDialog = null },
                neutral = DialogButtonBarAction("删除") {
                    dialogSite?.let { vod.deleteSite(it.id); notice("已删除「${it.name}」") }
                    vodDialog = null
                },
            )
        }
        val dialogPlaylist = playlists.firstOrNull { it.id == playlistDialog }
        PlaylistDialog(
            playlist = dialogPlaylist,
            onDismiss = { playlistDialog = null },
            onSaveEpg = { id, url -> repo.setPlaylistEpg(id, url); playlistDialog = null },
            onRefresh = { id, done ->
                scope.launch {
                    val result = repo.refreshPlaylist(id)
                    done()
                    result.onSuccess { notice("已刷新，共 $it 个频道") }.onFailure { notice(it.message ?: "刷新失败") }
                }
            },
            onDelete = { id -> repo.deletePlaylist(id); playlistDialog = null; notice("已删除直播源") },
        )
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
private fun AddPlaylistDialog(show: Boolean, onDismiss: () -> Unit, onAdd: (String, String, () -> Unit) -> Unit) {
    // 每次打开都是空白表单（以 show 为键）。
    var name by rememberSaveable(show) { mutableStateOf("") }
    var input by rememberSaveable(show) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    OverlayDialog(
        show = show,
        title = "添加直播源",
        onDismissRequest = { if (!busy) onDismiss() },
        customContent = {
            Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(value = name, onValueChange = { name = it }, label = "名称（可不填）", singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("playlist_name"))
                TextField(value = input, onValueChange = { input = it }, label = "M3U 地址，或粘贴 M3U 内容",
                    maxLines = 6, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("playlist_input"))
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

@Composable
private fun ImportRuleDialog(show: Boolean, onDismiss: () -> Unit, onImport: (String, () -> Unit) -> Unit) {
    var input by rememberSaveable(show) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    OverlayDialog(
        show = show,
        title = "导入规则",
        summary = "粘贴 Kazumi 规则 JSON，或填写规则 / 规则仓库（index.json）地址",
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
private fun PlaylistDialog(
    playlist: Playlist?,
    onDismiss: () -> Unit,
    onSaveEpg: (String, String) -> Unit,
    onRefresh: (String, () -> Unit) -> Unit,
    onDelete: (String) -> Unit,
) {
    var epg by remember(playlist?.id) { mutableStateOf(playlist?.epgUrl.orEmpty()) }
    var refreshing by remember { mutableStateOf(false) }
    OverlayDialog(
        show = playlist != null,
        title = playlist?.name,
        summary = playlist?.let { p -> if (p.url.isEmpty()) "${p.channelCount} 个频道 · 粘贴导入" else "${p.channelCount} 个频道\n${p.url}" },
        onDismissRequest = onDismiss,
        customContent = {
            Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(value = epg, onValueChange = { epg = it }, label = "节目单地址（XMLTV，可不填）", singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("playlist_epg"))
                if (playlist != null && playlist.url.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(if (refreshing) "正在刷新…" else "重新读取频道", enabled = !refreshing, onClick = {
                            refreshing = true
                            onRefresh(playlist.id) { refreshing = false }
                        }, colors = ButtonDefaults.textButtonColorsBorderless(textColor = COUITheme.colorScheme.primaryText),
                            minWidth = 0.dp, materialBackdrop = false)
                    }
                }
            }
        },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction("取消") { onDismiss() },
            positive = DialogButtonBarAction("保存", recommended = true) { playlist?.let { onSaveEpg(it.id, epg) } },
            neutral = DialogButtonBarAction("删除直播源") { playlist?.let { onDelete(it.id) } },
        )
    }
}

/** 规则仓库：仓库里的规则（版本 / 更新日期）、一键全部导入、检查更新、移除仓库。 */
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
        show = repo != null,
        title = "规则仓库",
        onDismissRequest = onDismiss,
    ) {
        if (repo == null) return@OverlayBottomSheet
        val installed = rules.filter { it.repoUrl == repo.indexUrl }.associateBy { it.rule.name }
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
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
            TextButton("移除此仓库", onClick = { onDelete(repo.indexUrl) }, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColorsBorderless(textColor = COUITheme.colorScheme.error), materialBackdrop = false)
            PagerFooterPreference(summary = "每天首次打开 App 时会在后台检查一次已导入规则的更新。", withExtraMarginBottom = false)
        }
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
        summary = "填写苹果CMS 接口地址或 TVBox 配置地址，也可直接粘贴 TVBox 配置 JSON",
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
