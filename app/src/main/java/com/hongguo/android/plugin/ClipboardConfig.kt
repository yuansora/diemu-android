// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Paste
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.launch
import java.security.MessageDigest

internal enum class ClipboardConfigKind(val label: String) {
    KAZUMI_RULE("Kazumi 规则"),
    VOD_CONFIG("影视配置"),
    KAZUMI_INDEX("规则仓库"),
    CONFIG_URL("配置地址"),
}

/**
 * 第 3 波：剪贴板配置识别（纯函数，便于单测）：
 *  - 文本：Kazumi 规则 JSON / TVBox 配置 / 苹果CMS 接口配置 / 规则仓库索引；
 *  - 地址：http(s) 单行，结尾 .json 或 含 api.php/provide/vod / 规则 / tvbox 等关键字；
 *  - 敏感标记（ClipDescription.EXTRA_IS_SENSITIVE）的剪贴板一律不读；提示过的同一内容不再重复弹。
 */
internal object ClipboardConfig {
    private const val PREFS = "diemu_clipboard_prompt"
    private const val KEY_LAST = "last_prompted_hash"
    private const val MAX_TEXT = 2_000_000

    fun detect(text: String?): ClipboardConfigKind? {
        val t = text?.trim()?.removePrefix("\uFEFF") ?: return null
        if (t.isEmpty() || t.length > MAX_TEXT) return null
        if (t.lines().size == 1 && (t.startsWith("http://", true) || t.startsWith("https://", true))) {
            val lower = t.lowercase()
            return when {
                lower.endsWith(".json") || lower.contains("index.json") -> ClipboardConfigKind.CONFIG_URL
                lower.contains("api.php/provide/vod") || lower.contains("/provide/vod") -> ClipboardConfigKind.CONFIG_URL
                lower.contains("kazumi") || lower.contains("tvbox") || lower.contains("rule") || lower.contains("config") ->
                    ClipboardConfigKind.CONFIG_URL
                else -> null
            }
        }
        val format = runCatching { SourceImport.detect(t) }.getOrNull() ?: return null
        return when {
            format.isVod -> ClipboardConfigKind.VOD_CONFIG
            format == SourceFormat.KAZUMI_RULE -> ClipboardConfigKind.KAZUMI_RULE
            format == SourceFormat.KAZUMI_INDEX -> ClipboardConfigKind.KAZUMI_INDEX
            else -> null
        }
    }

    fun fingerprint(text: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(text.trim().toByteArray())
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    /** 读取剪贴板文本；带敏感标记 / 不是纯文本时返回 null。 */
    fun readClipboardText(context: Context): String? = runCatching {
        val manager = context.getSystemService(ClipboardManager::class.java) ?: return null
        val clip = manager.primaryClip ?: return null
        val desc = clip.description
        val extras = desc?.extras
        if (extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true) return null
        if (clip.itemCount <= 0) return null
        val item = clip.getItemAt(0)
        if (desc != null && !desc.hasMimeType("text/plain") && item.text == null) return null
        item.text?.toString()
    }.getOrNull()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun wasPrompted(context: Context, text: String): Boolean =
        runCatching { prefs(context).getString(KEY_LAST, null) == fingerprint(text) }.getOrDefault(false)

    fun markPrompted(context: Context, text: String) {
        runCatching { prefs(context).edit().putString(KEY_LAST, fingerprint(text)).apply() }
    }
}

/** 一键导入剪贴板里的配置（规则 JSON / TVBox / 苹果CMS / 规则 URL）。返回结果提示。 */
internal suspend fun importClipboardConfig(context: Context, text: String): String {
    val repo = PluginRepository.get(context)
    val result = repo.importRules(text)
    val r = result.getOrNull() ?: return result.exceptionOrNull()?.message ?: "导入失败"
    val vodInput = r.vodInput ?: return r.message
    val vod = VodRepository.get(context)
    val out = vod.addSource(vodInput, "").getOrNull() ?: return "导入失败"
    return when (out) {
        is AddOutcome.Done -> out.message
        is AddOutcome.Choose -> {
            val selected = out.plan.candidates.filter { it.supported }.map { it.api }.toSet()
            if (selected.isEmpty()) "没有可用的站点" else vod.applyImport(out.plan, selected, false, "")
        }
    }
}

/** 轻量提示条：打开首页 / 源管理时，检测到剪贴板有可导入配置就出现，一键导入或忽略。 */
@Composable
internal fun ClipboardImportBanner(
    onNotice: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var candidate by remember { mutableStateOf<String?>(null) }
    var kind by remember { mutableStateOf<ClipboardConfigKind?>(null) }
    var busy by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    fun check() {
        if (busy || candidate != null) return
        val text = ClipboardConfig.readClipboardText(context) ?: return
        val k = ClipboardConfig.detect(text) ?: return
        if (ClipboardConfig.wasPrompted(context, text)) return
        candidate = text; kind = k
    }
    LaunchedEffect(Unit) { check() }
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) check() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val text = candidate ?: return
    val k = kind ?: return
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(io.github.suqi8.coui.kmp.squircle.SquircleShape(16.dp))
            .background(COUITheme.colorScheme.cardBackground).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
            .testTag("clipboard_import_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(COUIIcons.Paste, null, tint = COUITheme.colorScheme.primaryText, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text("剪贴板里有一份${k.label}", style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelPrimary, maxLines = 1)
        }
        TextButton(
            "导入",
            enabled = !busy,
            onClick = {
                busy = true
                ClipboardConfig.markPrompted(context, text)
                scope.launch {
                    val msg = importClipboardConfig(context, text)
                    busy = false
                    candidate = null; kind = null
                    onNotice(msg)
                }
            },
            minWidth = 0.dp, materialBackdrop = false,
            colors = ButtonDefaults.textButtonColorsBorderless(textColor = COUITheme.colorScheme.primaryText),
            modifier = Modifier.testTag("clipboard_import_confirm"),
        )
        TextButton(
            "忽略",
            enabled = !busy,
            onClick = {
                ClipboardConfig.markPrompted(context, text)
                candidate = null; kind = null
            },
            minWidth = 0.dp, materialBackdrop = false,
            colors = ButtonDefaults.textButtonColorsBorderless(textColor = COUITheme.colorScheme.labelSecondary),
            modifier = Modifier.testTag("clipboard_import_ignore"),
        )
    }
}
