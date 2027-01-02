// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import io.github.suqi8.coui.kmp.theme.COUITheme
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Lock
import java.lang.ref.WeakReference

/**
 * 第 3 波：应用锁——用系统锁屏验证（KeyguardManager.createConfirmDeviceCredentialIntent，
 * 支持锁屏密码 / 图案 / 生物识别，不需要任何新权限）；设备未设置锁屏时优雅降级不崩。
 */
internal object AppLock {
    fun isAvailable(context: Context): Boolean {
        val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return false
        return keyguard.isDeviceSecure
    }

    fun confirmIntent(context: Context, title: String = "解锁叠幕"): Intent? {
        val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return null
        if (!keyguard.isDeviceSecure) return null
        return runCatching { keyguard.createConfirmDeviceCredentialIntent(title, "验证锁屏密码") }.getOrNull()
    }

    /** 启动系统锁屏验证页面；返回是否成功发起（无法发起时调用 onUnavailable）。 */
    fun start(context: Context, intent: Intent, onUnavailable: () -> Unit) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { onUnavailable() }
    }
}

/** 应用锁闸门：锁定状态下盖住整个界面，自动调起系统锁屏验证，通过后才显示内容。 */
@Composable
internal fun AppLockGate(enabled: Boolean, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var unlocked by remember { mutableStateOf(!enabled) }
    var prompting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        prompting = false
        if (result.resultCode == Activity.RESULT_OK) { unlocked = true; error = null }
        else error = "未通过验证"
    }
    val prompt: () -> Unit = {
        if (!prompting) {
            error = null
            val intent = AppLock.confirmIntent(context)
            if (intent == null) { error = "设备未设置锁屏"; prompting = false }
            else {
                prompting = true
                runCatching { launcher.launch(intent) }.onFailure { prompting = false; error = "无法调起验证" }
            }
        }
        Unit
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && DiemuPrefs.appLock) unlocked = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(enabled, unlocked) { if (enabled && !unlocked && !prompting) prompt() }

    if (!enabled || unlocked) { content(); return }
    HongguoTheme(dark = androidx.compose.foundation.isSystemInDarkTheme(), applyToWindow = false) {
    val colors = COUITheme.colorScheme
    Box(Modifier.fillMaxSize().background(colors.backgroundWithCard).testTag("app_lock_gate"), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(24.dp)) {
            Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                Icon(COUIIcons.Lock, null, tint = colors.primary, modifier = Modifier.size(40.dp))
            }
            Text("叠幕已锁定", color = colors.labelPrimary, style = COUITheme.textStyles.headlineXS, fontWeight = FontWeight.SemiBold)
            Button(onClick = { prompt() }, enabled = !prompting, modifier = Modifier.testTag("app_lock_unlock")) {
                Text(if (prompting) "正在验证…" else "解锁")
            }
            error?.let { Text(it, color = colors.error, style = COUITheme.textStyles.bodyS) }
        }
    }
    }
}
