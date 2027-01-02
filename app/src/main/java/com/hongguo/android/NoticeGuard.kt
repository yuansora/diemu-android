// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

/**
 * 短提示去重：同一个文案在 [windowMs] 内重复触发只放行一次（避免连点 / 重复回调把同一句提示叠两层）。
 * 纯逻辑，单测覆盖。
 */
internal class NoticeGuard(
    private val windowMs: Long = 1_200L,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var last: String? = null
    private var at: Long = Long.MIN_VALUE

    @Synchronized
    fun accept(message: String): Boolean {
        val now = clock()
        val repeat = message == last && now >= at && now - at <= windowMs
        if (repeat) return false
        last = message
        at = now
        return true
    }

    @Synchronized
    fun reset() {
        last = null
        at = Long.MIN_VALUE
    }
}
