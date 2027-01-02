// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hongguo.android.ui.coui.couiVerticalScroll
import com.hongguo.android.ui.coui.panelBlur
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.preference.AppInfoPreference
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.io.IOException

internal val PolicyLinePadding = 20.dp

@Composable
internal fun AboutIdentity(modifier: Modifier = Modifier) {
    AppInfoPreference(
        appName = stringResource(R.string.settings_about_app_name),
        appVersion = stringResource(R.string.settings_about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
        icon = { Image(painterResource(R.drawable.ic_logo), null, Modifier.fillMaxSize()) },
        modifier = modifier,
    )
}

@Composable
internal fun AboutGuideEntry() {
    var visible by rememberSaveable { mutableStateOf(false) }
    var mounted by remember { mutableStateOf(visible) }
    ArrowPreference(
        title = stringResource(R.string.policy_guide),
        modifier = Modifier.testTag("about_guide"),
        onClick = { mounted = true; visible = true },
    )
    if (mounted) AppGuideDialog(show = visible, onDone = { visible = false },
        onDismissFinished = { if (!visible) mounted = false })
}

@Composable
internal fun ProjectHomeEntry() {
    ProjectLink(stringResource(R.string.policy_project), BuildConfig.UPDATE_REPOSITORY, OPEN_SOURCE_URL)
}

@Composable
private fun ProjectLink(title: String, summary: String, url: String) {
    val context = LocalContext.current
    val notice = LocalAppNotice.current
    ArrowPreference(title = title, summary = summary, onClick = {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: android.content.ActivityNotFoundException) {
            notice(context.getString(R.string.policy_browser_error))
        } catch (_: SecurityException) {
            notice(context.getString(R.string.policy_browser_error))
        }
    })
}

@Composable
internal fun PrivacyPolicyScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val status = when {
        !Telemetry.available -> R.string.policy_unavailable
        Telemetry.isPreview -> R.string.policy_preview
        Telemetry.isEnabledPref(context) -> R.string.policy_enabled
        else -> R.string.policy_disabled
    }
    SettingsPage(title = stringResource(R.string.policy_privacy), onBack = onBack, tag = "privacy_screen", topBarScrim = true) {
        SettingsGroup(title = stringResource(R.string.policy_local)) {
            item {
                Text(stringResource(R.string.policy_local_body), color = COUITheme.colorScheme.labelPrimary,
                    style = COUITheme.textStyles.bodyM, modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = PolicyLinePadding, vertical = 14.dp).testTag("privacy_line"))
            }
            item { PolicyEntry(R.string.policy_control, R.string.policy_control_body) }
        }
        SettingsGroup(title = stringResource(R.string.policy_services)) {
            item { PolicyEntry(R.string.policy_sources, R.string.policy_sources_body) }
            item { PolicyEntry(R.string.policy_login, R.string.policy_login_body) }
            item { PolicyEntry(R.string.policy_backup, R.string.policy_backup_body) }
        }
        SettingsGroup(title = stringResource(R.string.policy_reports)) {
            item {
                BasicComponent(title = stringResource(status),
                    summary = if (Telemetry.available) stringResource(R.string.policy_report_detail) else null)
            }
        }
    }
}

@Composable
private fun PolicyEntry(title: Int, body: Int) {
    BasicComponent(title = stringResource(title), summary = stringResource(body))
}

@Composable
internal fun OpenSourceLicensesScreen(onBack: () -> Unit) {
    SettingsPage(title = stringResource(R.string.policy_credits), onBack = onBack, tag = "licenses_screen", topBarScrim = true) {
        LicenseGroups()
    }
}

private const val BouncyCastleLicenseFile = "Bouncy-Castle-LICENSE.html"

internal val licenseFiles = mapOf(
    "GPL-3.0.txt" to "GPL-3.0",
    "Apache-2.0.txt" to "Apache-2.0",
    "NOTICE.txt" to "NOTICE",
    "hongguo-web-MIT.txt" to "hongguo-web · MIT",
    "jsoup-MIT.txt" to "jsoup · MIT",
    BouncyCastleLicenseFile to "Bouncy Castle · MIT",
)

internal fun licenseDisplayText(file: String, raw: String): String =
    if (file.endsWith(".html")) Jsoup.parse(raw).body().wholeText().trim() else raw

@Composable
internal fun LicenseGroups(showProject: Boolean = true) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var visible by rememberSaveable { mutableStateOf(false) }
    SettingsGroup(title = stringResource(R.string.policy_app_license)) {
        item {
            ArrowPreference(title = stringResource(R.string.settings_about_app_name), summary = "GPL-3.0-only",
                modifier = Modifier.testTag("license_app"), onClick = { selected = "GPL-3.0.txt"; visible = true })
        }
        if (showProject) item { ProjectHomeEntry() }
    }
    SettingsGroup(title = stringResource(R.string.policy_originals), footer = stringResource(R.string.policy_license_hint)) {
        licenseFiles.forEach { (file, name) ->
            if (file != "GPL-3.0.txt") item {
                ArrowPreference(
                    title = name,
                    summary = if (file == BouncyCastleLicenseFile) stringResource(R.string.policy_historical_license) else null,
                    onClick = { selected = file; visible = true },
                )
            }
        }
    }
    creditGroups.forEach { (heading, credits) ->
        SettingsGroup(title = stringResource(heading)) {
            credits.forEach { project ->
                item {
                    val usage = stringResource(project.role)
                    ProjectLink(project.name, project.license?.let { "$usage · $it" } ?: usage, project.url)
                }
            }
        }
    }
    selected?.takeIf { it in licenseFiles }?.let { file ->
        val context = LocalContext.current
        val blur = panelBlur(MaterialBlurDefaults::bottomSheet)
        val height = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * .64f).toDp() }
        val body by produceState<String?>(null, file) {
            value = withContext(Dispatchers.IO) {
                try {
                    val raw = context.assets.open("licenses/$file").bufferedReader().use { it.readText() }
                    licenseDisplayText(file, raw)
                } catch (_: IOException) { context.getString(R.string.policy_read_error) }
            }
        }
        OverlayBottomSheet(
            enablePullUp = false,
            show = visible, title = licenseFiles[file], showDragHandle = true,
            onDismissRequest = { visible = false },
            onDismissFinished = { if (!visible) selected = null },
            backgroundModifier = blur?.backgroundModifier ?: Modifier,
            backgroundColor = blur?.backgroundColor ?: COUITheme.colorScheme.backgroundTop,
            materialStroke = blur != null,
        ) {
            if (body == null) CircularProgressIndicator()
            else Text(body.orEmpty(), color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.bodyM,
                modifier = Modifier.fillMaxWidth().heightIn(max = height).couiVerticalScroll(rememberScrollState())
                    .padding(horizontal = PolicyLinePadding, vertical = 12.dp))
        }
    }
}

// 项目来源：THIRD_PARTY_NOTICES.md、app/build.gradle.kts 及各版本 Maven POM。
private data class Credit(val name: String, val role: Int, val license: String?, val url: String)
private fun upstream(repo: String, role: Int, license: String = "GPL-3.0-only") =
    Credit(repo, role, license, "https://github.com/$repo")
private fun library(name: String, role: Int, repo: String, license: String = "Apache-2.0") =
    Credit(name, role, license, "https://github.com/$repo")
private fun jetpack(name: String, role: Int, page: String) =
    Credit(name, role, "Apache-2.0", "https://developer.android.com/jetpack/androidx/releases/$page")

private val creditGroups = listOf(
    R.string.policy_upstream to listOf(
        upstream("OOIUa/hongguo-android", R.string.policy_fork),
        upstream("sunnysky123/hongguo-web", R.string.policy_web, "MIT"),
        upstream("jackotom/hongguo-drama", R.string.policy_drama, "GPL-3.0"),
        upstream("tsukiyo-zero/hongguoTV", R.string.policy_tv),
        upstream("charlie901208/HGTV", R.string.policy_login_ref),
        upstream("pan8664716/HGTV", R.string.policy_account_ref),
        upstream("woshishiq1/drpys", R.string.policy_request, "GPL-3.0"),
        upstream("LiuWQ0809/hongguo-android", R.string.policy_playback),
        upstream("Xanerix/guoapp", R.string.policy_recommend, "GPL-3.0"),
        upstream("N3urda/hongguoTV", R.string.policy_model),
        upstream("jycao2/hongguoTV", R.string.policy_danmaku),
        upstream("Amor5207/lvguo-core", R.string.policy_lvguo, "GPL-3.0"),
        upstream("OOIUa/hongguo-ios", R.string.policy_ios),
        upstream("Predidit/Kazumi", R.string.policy_kazumi, "GPL-3.0"),
    ),
    R.string.policy_interface to listOf(
        library("coui-ui-android", R.string.policy_coui, "suqi8/coui"),
        library("coui-preference-android", R.string.policy_coui, "suqi8/coui"),
        library("coui-icons-android", R.string.policy_coui, "suqi8/coui"),
        library("coui-blur-android", R.string.policy_coui, "suqi8/coui"),
        library("coui-squircle-android", R.string.policy_coui, "suqi8/coui"),
        library("coui-navigation3-ui-android", R.string.policy_navigation, "suqi8/coui"),
        library("coui-nav-android", R.string.policy_events, "suqi8/coui"),
        jetpack("AndroidX · activity-compose", R.string.policy_activity, "activity"),
        jetpack("Jetpack Compose · ui", R.string.policy_compose, "compose-ui"),
        jetpack("Jetpack Compose · ui-tooling-preview", R.string.policy_compose, "compose-ui"),
        jetpack("Jetpack Compose · foundation", R.string.policy_compose, "compose-foundation"),
        jetpack("Jetpack Compose · material3", R.string.policy_material, "compose-material3"),
        jetpack("lifecycle-viewmodel-compose", R.string.policy_lifecycle, "lifecycle"),
        jetpack("lifecycle-runtime-compose", R.string.policy_lifecycle, "lifecycle"),
        jetpack("navigation3-runtime-android", R.string.policy_navigation, "navigation3"),
        jetpack("navigationevent-compose-android", R.string.policy_events, "navigationevent"),
    ),
    R.string.policy_media to listOf(
        library("media3-exoplayer", R.string.policy_player, "androidx/media"),
        library("media3-exoplayer-hls", R.string.policy_player, "androidx/media"),
        library("media3-ui", R.string.policy_player, "androidx/media"),
        library("media3-effect", R.string.policy_player, "androidx/media"),
        library("coil-compose", R.string.policy_coil, "coil-kt/coil"),
        library("OkHttp", R.string.policy_network, "square/okhttp"),
        library("Okio", R.string.policy_io, "square/okio"),
        Credit("jsoup", R.string.policy_html, "MIT", "https://jsoup.org/"),
        library("Gson", R.string.policy_json, "google/gson"),
        library("sentry-android-core", R.string.policy_sentry, "getsentry/sentry-java", "MIT"),
    ),
    R.string.policy_runtime to listOf(
        library("Kotlin", R.string.policy_kotlin, "JetBrains/kotlin"),
        library("kotlinx-coroutines-android", R.string.policy_coroutines, "Kotlin/kotlinx.coroutines"),
        library("desugar_jdk_libs", R.string.policy_desugar, "google/desugar_jdk_libs", "GPL-2.0 with Classpath Exception"),
    ),
    // 规则快照与 Kazumi 客户端独立发布，不能把客户端许可证套到所有规则仓库。
    R.string.policy_rules to listOf(
        "Predidit/KazumiRules", "AzlmZ-del/Kazumi-Plus-Rules", "violetACER/kazumirules", "zhongcrazyx/kazumi-rules",
    ).map { Credit(it, R.string.policy_rule_role, null, "https://github.com/$it") },
    R.string.policy_build to listOf(
        library("Gradle", R.string.policy_gradle, "gradle/gradle"),
        Credit("Jetpack Compose · compose-bom", R.string.policy_gradle, "Apache-2.0",
            "https://developer.android.com/develop/ui/compose/bom"),
        library("JUnit 4 · junit:junit", R.string.policy_junit, "junit-team/junit4", "EPL-1.0"),
        library("JSON-java · org.json:json", R.string.policy_test_json, "stleary/JSON-java", "Public Domain"),
        library("MockWebServer", R.string.policy_mock, "square/okhttp"),
        library("kotlinx-coroutines-test", R.string.policy_junit, "Kotlin/kotlinx.coroutines"),
        library("Robolectric", R.string.policy_robolectric, "robolectric/robolectric", "MIT"),
        jetpack("Jetpack Compose · ui-test-junit4", R.string.policy_junit, "compose-ui"),
        library("androidx.test.ext:junit", R.string.policy_androidtest, "android/android-test"),
        library("androidx.test:runner", R.string.policy_androidtest, "android/android-test"),
        library("androidx.test:rules", R.string.policy_androidtest, "android/android-test"),
        library("espresso-core", R.string.policy_androidtest, "android/android-test"),
        jetpack("Jetpack Compose · ui-tooling", R.string.policy_compose, "compose-ui"),
        jetpack("Jetpack Compose · ui-test-manifest", R.string.policy_androidtest, "compose-ui"),
    ),
)
