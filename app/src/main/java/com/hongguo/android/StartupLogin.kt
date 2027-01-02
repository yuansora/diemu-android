package com.hongguo.android

import android.content.Context
import com.hongguo.account.AccountSessionStatus

internal enum class StartupLoginRoute { LOADING, LOGIN, HOME }

// 叠幕与旧版短剧账号独立；服务不可用或已登录时直接进入首页。
internal fun diemuStartupRoute(completed: Boolean, configured: Boolean, hasSession: Boolean): StartupLoginRoute =
    if (!completed && configured && !hasSession) StartupLoginRoute.LOGIN else StartupLoginRoute.HOME

internal fun startupLoginRoute(completed: Boolean, session: AccountSessionStatus, hasLocalProfile: Boolean): StartupLoginRoute = when {
    completed || hasLocalProfile || session == AccountSessionStatus.LOGGED_IN ||
        session == AccountSessionStatus.WEBSITE_ONLY -> StartupLoginRoute.HOME
    // The repository starts in RESTORING without a profile until the local store is read.
    session == AccountSessionStatus.RESTORING -> StartupLoginRoute.LOADING
    // rebrand2（用户 2026-12-27）：首启不再弹登录页，未登录也直接进首页；登录只从「我的」进。
    else -> StartupLoginRoute.HOME
}

internal class StartupLoginPreferences(context: Context) {
    private val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    val completed: Boolean get() = preferences.getBoolean(COMPLETED, false)
    fun complete() = preferences.edit().putBoolean(COMPLETED, true).apply()

    companion object {
        const val FILE = "startup_login"
        const val COMPLETED = "completed"
    }
}
