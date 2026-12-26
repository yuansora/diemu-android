package com.hongguo.android.ui

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.github.suqi8.coui.kmp.utils.CouiHapticEffect
import io.github.suqi8.coui.kmp.utils.rememberCouiHaptic

/**
 * sync17：震动防连发。两次震动之间至少隔 [minIntervalMillis]；间隔内的请求直接丢掉，不排队、不补发，
 * 所以连点、快速划过一排 tab 时只震一下，不会嗡嗡连成一片。单次点按的震动时机和档位不变。
 *
 * 纯逻辑（时间由调用方传入），方便单测。
 */
internal class HapticThrottle(private val minIntervalMillis: Long = DefaultMinIntervalMillis) {
    private var last = Long.MIN_VALUE

    /** 现在（单调时钟毫秒）能不能震；能的话记下这一次。 */
    @Synchronized
    fun tryAcquire(nowMillis: Long): Boolean {
        if (last != Long.MIN_VALUE && nowMillis - last < minIntervalMillis) return false
        last = nowMillis
        return true
    }

    companion object {
        const val DefaultMinIntervalMillis = 60L
    }
}

/** App 层所有震动入口（[rememberAppHaptics]、[rememberThrottledCouiHaptic]）共用这一道闸。 */
internal object AppHapticGate {
    private val throttle = HapticThrottle()
    fun tryAcquire(): Boolean = throttle.tryAcquire(SystemClock.uptimeMillis())
}

/** [rememberCouiHaptic] 加上全局 60ms 闸；效果、档位与 COUI 原调用一致。 */
@Composable
internal fun rememberThrottledCouiHaptic(): (CouiHapticEffect) -> Unit {
    val haptic = rememberCouiHaptic()
    return remember(haptic) { { effect -> if (AppHapticGate.tryAcquire()) haptic(effect) } }
}
