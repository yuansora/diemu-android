// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.auth

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.android.R
import com.hongguo.android.ui.coui.CouiLazyColumn
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.mergedWith
import com.hongguo.android.plusNavClearance
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Email
import io.github.suqi8.coui.kmp.icon.extended.Lock
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.launch

private fun openAuthUrl(context: Context, url: String): Boolean = try {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
    true
} catch (e: ActivityNotFoundException) { false } catch (e: Exception) { false }

@Composable
internal fun DiemuAuthScreen(startup: Boolean = false, onBack: () -> Unit) {
    val context = LocalContext.current
    val manager = remember(context) { DiemuAuth.get(context) }
    val state by manager.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { runCatching { manager.refreshIfNeeded() } }

    val startOAuth: (String) -> Unit = { provider ->
        val url = manager.beginOAuth(provider)
        if (url == null) manager.report(DiemuAuthManager.CONFIG_HINT, isError = true)
        else if (!openAuthUrl(context, url)) manager.report("没有可用的浏览器，无法打开 $provider 登录页", isError = true)
    }

    CouiPageScaffold(
        title = stringResource(if (startup) R.string.startup_login_title else R.string.diemu_account_title),
        onBack = if (startup) null else onBack,
        modifier = Modifier.fillMaxSize().testTag("diemu_auth_screen"),
        topBarScrim = true,
        actions = {
            if (startup) TextButton(
                text = stringResource(R.string.startup_login_skip),
                onClick = onBack,
                colors = ButtonDefaults.textButtonColorsBorderless(textColor = COUITheme.colorScheme.primaryText),
                materialBackdrop = false,
                modifier = Modifier.testTag("startup_login_skip"),
            )
        },
    ) { page ->
        CouiLazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = page.contentPadding.mergedWith(PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)).plusNavClearance(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state.session == null) item(key = "hero") { AuthHero() }
            if (!state.configured && state.session == null) item(key = "config_hint") {
                Card(Modifier.fillMaxWidth().testTag("diemu_auth_config_hint")) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.diemu_login_unavailable), style = COUITheme.textStyles.bodyM, fontWeight = FontWeight.SemiBold,
                            color = COUITheme.colorScheme.labelPrimary)
                        Text(stringResource(R.string.diemu_login_local),
                            style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
                    }
                }
            }
            state.message?.let { msg ->
                item(key = "message") {
                    Text(msg, Modifier.fillMaxWidth().padding(horizontal = 4.dp).testTag("diemu_auth_message"),
                        style = COUITheme.textStyles.bodyM,
                        color = if (state.isError) COUITheme.colorScheme.error else COUITheme.colorScheme.labelSecondary)
                }
            }
            val session = state.session
            if (session == null && state.configured) {
                item(key = "email_form") { EmailAuthForm(state = state, onSignIn = { e, p -> scope.launch { manager.signInWithEmail(e, p) } },
                    onSignUp = { e, p -> scope.launch { manager.signUpWithEmail(e, p) } }) }
                item(key = "oauth") { OAuthButtons(loading = state.loading, onPick = startOAuth) }
            } else if (session != null && !startup) {
                item(key = "signed_in") { SignedInCard(session = session, loading = state.loading) }
                item(key = "actions") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (state.configured) Button(
                            onClick = { scope.launch { val s = manager.refreshIfNeeded(force = true); manager.report(if (s != null) "已刷新登录状态" else "刷新失败，请重新登录", s == null) } },
                            enabled = !state.loading, colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth().testTag("diemu_auth_refresh"),
                        ) { Text("刷新登录状态", style = COUITheme.textStyles.buttonM, color = COUITheme.colorScheme.onPrimary) }
                        TextButton(
                            "退出登录",
                            onClick = { scope.launch { manager.signOut() } },
                            enabled = !state.loading,
                            modifier = Modifier.fillMaxWidth().testTag("diemu_auth_signout"),
                            colors = ButtonDefaults.textButtonColorsBorderless(textColor = COUITheme.colorScheme.error),
                            materialBackdrop = false,
                        )
                    }
                }
            }
            if (state.loading) item(key = "loading") {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                    Text("正在处理…", style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
                }
            }
        }
    }
}

@Composable
private fun AuthHero() {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Image(
            painter = painterResource(R.drawable.ic_logo), contentDescription = null,
            modifier = Modifier.size(72.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp)),
        )
    }
}

@Composable
private fun EmailAuthForm(
    state: DiemuAuthUiState,
    onSignIn: (String, String) -> Unit,
    onSignUp: (String, String) -> Unit,
) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var register by rememberSaveable { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().testTag("diemu_auth_email_form")) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (register) "邮箱注册" else "邮箱登录", style = COUITheme.textStyles.headlineS, fontWeight = FontWeight.SemiBold,
                color = COUITheme.colorScheme.labelPrimary)
            TextField(
                value = email, onValueChange = { email = it },
                label = "邮箱", singleLine = true,
                leadingIcon = { Icon(COUIIcons.Email, null, tint = COUITheme.colorScheme.labelSecondary, modifier = Modifier.size(20.dp)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth().testTag("diemu_auth_email"),
            )
            TextField(
                value = password, onValueChange = { password = it },
                label = "密码", singleLine = true,
                leadingIcon = { Icon(COUIIcons.Lock, null, tint = COUITheme.colorScheme.labelSecondary, modifier = Modifier.size(20.dp)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth().testTag("diemu_auth_password"),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { if (register) onSignUp(email, password) else onSignIn(email, password) },
                    enabled = !state.loading && email.isNotBlank() && password.isNotEmpty(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier.weight(1f).testTag(if (register) "diemu_auth_register_submit" else "diemu_auth_login_submit"),
                ) { Text(if (register) "注册并登录" else "登录", style = COUITheme.textStyles.buttonM, color = COUITheme.colorScheme.onPrimary) }
                TextButton(
                    if (register) "去登录" else "注册账号",
                    onClick = { register = !register },
                    modifier = Modifier.testTag("diemu_auth_switch"),
                    colors = ButtonDefaults.textButtonColorsBorderless(textColor = COUITheme.colorScheme.primaryText),
                    materialBackdrop = false,
                )
            }
        }
    }
}

@Composable
private fun OAuthButtons(loading: Boolean, onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Spacer(Modifier.weight(1f).height(1.dp).background(COUITheme.colorScheme.container4))
            Text("或使用第三方账号", style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelTertiary)
            Spacer(Modifier.weight(1f).height(1.dp).background(COUITheme.colorScheme.container4))
        }
        Button(
            onClick = { onPick("google") }, enabled = !loading,
            modifier = Modifier.fillMaxWidth().testTag("diemu_auth_google"),
        ) { Text("使用 Google 登录", style = COUITheme.textStyles.buttonM) }
        Button(
            onClick = { onPick("github") }, enabled = !loading,
            modifier = Modifier.fillMaxWidth().testTag("diemu_auth_github"),
        ) { Text("使用 GitHub 登录", style = COUITheme.textStyles.buttonM) }
    }
}

@Composable
private fun SignedInCard(session: DiemuSession, loading: Boolean) {
    Card(Modifier.fillMaxWidth().testTag("diemu_auth_signed_in")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(52.dp).clip(CircleShape).background(COUITheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Text(session.displayName.take(1).uppercase().ifEmpty { "叠" }, style = COUITheme.textStyles.headlineM,
                    fontWeight = FontWeight.Bold, color = COUITheme.colorScheme.onPrimary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(session.displayName, style = COUITheme.textStyles.headlineS, fontWeight = FontWeight.SemiBold,
                    color = COUITheme.colorScheme.labelPrimary, maxLines = 1)
                if (session.email.isNotBlank()) Text(session.email, style = COUITheme.textStyles.bodyS,
                    color = COUITheme.colorScheme.labelSecondary, maxLines = 1)
                Text("登录方式：${diemuProviderLabel(session.provider)}", style = COUITheme.textStyles.bodyXS,
                    color = COUITheme.colorScheme.labelTertiary)
            }
            if (loading) CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
        }
    }
}

internal fun diemuProviderLabel(provider: String): String = when (provider.lowercase()) {
    "google" -> "Google"
    "github" -> "GitHub"
    "email" -> "邮箱"
    else -> provider.ifBlank { "叠幕账号" }
}
