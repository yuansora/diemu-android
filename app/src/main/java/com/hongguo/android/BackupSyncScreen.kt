// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.hongguo.android.ui.AppMotion
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CardListGroupScope
import io.github.suqi8.coui.kmp.basic.SegmentButton
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.launch

/**
 * 设置 → 数据 → 备份与同步：本地备份导出 / 导入（SAF JSON）与 WebDAV 同步（PROPFIND / GET / PUT）。
 * 没有任何多余说明小字；导入可选合并 / 覆盖，绝不写入任何 API Key / Token / 密码。
 */
@Composable
internal fun BackupSyncScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val notice = LocalAppNotice.current
    var config by remember { mutableStateOf(WebDavPrefs.load(context)) }
    var busy by remember { mutableStateOf<String?>(null) }
    var pendingImport by remember { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableStateOf(0) }
    val actionColor = BasicComponentDefaults.titleColor(color = COUITheme.colorScheme.primaryText)

    fun readInto(text: String) {
        if (text.isBlank()) { notice("读取失败"); return }
        pendingImport = text
    }

    fun confirmImport(overwrite: Boolean) {
        val payload = pendingImport ?: return
        pendingImport = null
        if (busy != null) return
        busy = "正在导入…"
        scope.launch {
            val result = BackupManager.importJson(context, payload, overwrite)
            busy = null
            notice(result.getOrElse { it.message ?: "导入失败" })
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null && busy == null) {
            busy = "正在导出…"
            scope.launch {
                val result = runCatching {
                    val json = BackupManager.exportJson(context)
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) } ?: error("无法写入文件")
                }
                busy = null
                notice(if (result.isSuccess) "已导出备份" else result.exceptionOrNull()?.message ?: "导出失败")
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && busy == null) {
            busy = "正在读取…"
            scope.launch {
                val text = runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } }.getOrNull()
                busy = null
                if (text.isNullOrBlank()) notice("读取文件失败") else readInto(text)
            }
        }
    }

    SettingsPage(title = "备份与还原", onBack = onBack, tag = "backup_sync_screen", topBarScrim = true) {
        val labels = remember { listOf("本地备份", "WebDAV") }
        SegmentButton(
            items = labels,
            selectedIndex = tab,
            onSelectedIndexChange = { tab = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("backup_segmented"),
        )
        PreferenceCategory(title = labels[tab])

        val localRows: CardListGroupScope.() -> Unit = {
            item {
                BasicComponent(
                    title = "导出备份",
                    titleColor = actionColor,
                    modifier = Modifier.testTag("backup_export"),
                    onClick = { if (busy == null) exportLauncher.launch("diemu-backup.json") },
                )
            }
            item {
                BasicComponent(
                    title = "导入备份",
                    titleColor = actionColor,
                    modifier = Modifier.testTag("backup_import"),
                    onClick = { if (busy == null) importLauncher.launch(arrayOf("application/json", "text/*")) },
                )
            }
        }
        val webDavRows: CardListGroupScope.() -> Unit = {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextField(value = config.baseUrl, onValueChange = { config = config.copy(baseUrl = it) },
                        label = "服务器地址", singleLine = true, modifier = Modifier.fillMaxWidth().testTag("webdav_url"))
                    TextField(value = config.username, onValueChange = { config = config.copy(username = it) },
                        label = "用户名", singleLine = true, modifier = Modifier.fillMaxWidth().testTag("webdav_user"))
                    TextField(value = config.password, onValueChange = { config = config.copy(password = it) },
                        label = "密码", singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("webdav_password"))
                }
            }
            item {
                BasicComponent(
                    title = if (busy == "正在测试连接…") "正在测试连接…" else "测试连接",
                    titleColor = actionColor,
                    enabled = busy == null,
                    modifier = Modifier.testTag("webdav_test"),
                    onClick = {
                        WebDavPrefs.save(context, config)
                        busy = "正在测试连接…"
                        scope.launch {
                            val result = WebDavClient(config).testConnection()
                            busy = null
                            notice(result.getOrElse { "连接失败：${it.message ?: "网络错误"}" })
                        }
                    },
                )
            }
            item {
                BasicComponent(
                    title = if (busy == "正在上传…") "正在上传…" else "上传备份",
                    titleColor = actionColor,
                    enabled = busy == null,
                    modifier = Modifier.testTag("webdav_upload"),
                    onClick = {
                        WebDavPrefs.save(context, config)
                        busy = "正在上传…"
                        scope.launch {
                            val json = runCatching { BackupManager.exportJson(context) }.getOrNull()
                            val result = if (json == null) Result.failure(IllegalStateException("导出失败")) else WebDavClient(config).upload(json)
                            busy = null
                            notice(result.fold({ "已上传备份" }, { "上传失败：${it.message ?: "网络错误"}" }))
                        }
                    },
                )
            }
            item {
                BasicComponent(
                    title = if (busy == "正在下载…") "正在下载…" else "从云端下载",
                    titleColor = actionColor,
                    enabled = busy == null,
                    modifier = Modifier.testTag("webdav_download"),
                    onClick = {
                        WebDavPrefs.save(context, config)
                        busy = "正在下载…"
                        scope.launch {
                            val result = WebDavClient(config).download()
                            busy = null
                            result.onSuccess { readInto(it) }.onFailure { notice("下载失败：${it.message ?: "网络错误"}") }
                        }
                    },
                )
            }
            if (busy != null) {
                item {
                    BasicComponent(title = busy.orEmpty(), modifier = Modifier.testTag("backup_busy"))
                }
            }
        }

        // 旧表单立即退出避免叠字，新表单首帧就可见，避免卡片伸缩时闪空。
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp).testTag("backup_panel"),
        ) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    (fadeIn(AppMotion.fadeSpec(), initialAlpha = .7f) togetherWith ExitTransition.None) using
                        SizeTransform(clip = true) { _, _ -> AppMotion.sizeSpring() }
                },
                label = "backupTabSwap",
            ) { current ->
                Column(Modifier.fillMaxWidth()) {
                    CardListGroup(content = if (current == 0) localRows else webDavRows)
                }
            }
        }

        // 保持弹窗挂在页面的材质作用域内，让 COUI 在 show 变为 false 后播完退场。
        OverlayDialog(
            show = pendingImport != null,
            title = "导入备份",
            onDismissRequest = { pendingImport = null },
        ) {
            DialogButtonBar(
                negative = DialogButtonBarAction("取消") { pendingImport = null },
                neutral = DialogButtonBarAction("合并") { confirmImport(overwrite = false) },
                positive = DialogButtonBarAction("覆盖") { confirmImport(overwrite = true) },
            )
        }
    }
}
