package com.hongguo.android

import android.content.Context
import io.sentry.ITransaction
import io.sentry.Sentry
import io.sentry.SentryLevel
import io.sentry.SpanStatus
import io.sentry.android.core.SentryAndroid

/**
 * beta 10：Sentry 崩溃 / ANR / 解析失败上报（用户 2026-12-31 20:51 / 20:52 同意，正式包默认开、可在设置里关）。
 *
 * - DSN 只来自本机 local.properties（BuildConfig.SENTRY_DSN），源码里没有；为空时整个不初始化，所有调用都是空操作。
 * - 只上报：错误位置、源类型、阶段、耗时、站点域名。不传完整网址、搜索词、账号或其他个人数据。
 * - 预览包（.uipreview）始终上报（只要配置了 DSN），设置里不显示开关。
 *
 * d22（Hark 从 Muse 备份恢复时补写：原文件在 Muse 工作目录里未跟踪、没进备份）。
 */
internal object Telemetry {
    private const val PREFS = "telemetry"
    private const val KEY_ENABLED = "crash_reports"

    @Volatile private var started = false

    val available: Boolean get() = BuildConfig.SENTRY_DSN.isNotBlank()
    val isPreview: Boolean get() = BuildConfig.APPLICATION_ID.endsWith(".uipreview")

    fun isEnabledPref(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled) init(context) else if (started) { Sentry.close(); started = false }
    }

    fun init(context: Context) {
        if (started || !available) return
        if (!isPreview && !isEnabledPref(context)) return
        runCatching {
            SentryAndroid.init(context.applicationContext) { options ->
                options.dsn = BuildConfig.SENTRY_DSN
                options.environment = if (isPreview) "preview" else "release"
                options.release = "${BuildConfig.APPLICATION_ID}@${BuildConfig.VERSION_NAME}+${BuildConfig.VERSION_CODE}"
                options.isAnrEnabled = true
                options.isSendDefaultPii = false
                options.tracesSampleRate = if (isPreview) 1.0 else 0.2
            }
            started = true
        }
    }

    /** 只留域名。 */
    internal fun host(url: String?): String? = url?.let { runCatching { java.net.URI(it.trim()).host }.getOrNull() ?: it.substringAfter("://").substringBefore('/').substringBefore('?').take(80) }

    fun startSpan(name: String, op: String, sourceType: String, url: String?): ITransaction? {
        if (!started) return null
        return runCatching {
            Sentry.startTransaction(name, op).apply {
                setTag("source_type", sourceType)
                host(url)?.let { setTag("source_host", it) }
            }
        }.getOrNull()
    }

    fun finish(span: ITransaction?, ok: Boolean) {
        runCatching { span?.finish(if (ok) SpanStatus.OK else SpanStatus.INTERNAL_ERROR) }
    }

    fun failure(kind: String, sourceType: String, stage: String, elapsedMs: Long, url: String?, detail: String? = null) {
        if (!started) return
        runCatching {
            Sentry.captureMessage("$kind failed: $sourceType/$stage", SentryLevel.WARNING) { scope ->
                scope.setTag("failure", kind)
                scope.setTag("source_type", sourceType)
                scope.setTag("stage", stage)
                host(url)?.let { scope.setTag("source_host", it) }
                scope.setExtra("elapsed_ms", elapsedMs.toString())
                detail?.let { scope.setExtra("detail", it) }
            }
        }
    }
}
