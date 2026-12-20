package com.hongguo.android

import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * sync10：可量化的卡顿 / 重组日志开关（默认关闭，零开销；不影响任何视觉）。
 *
 * 打开：`adb shell setprop log.tag.HongguoPerf DEBUG`，然后重启 App；关闭：`adb shell setprop log.tag.HongguoPerf INFO`。
 * 看日志：`adb logcat -s HongguoPerf`。
 * - 每个超过 1.5 个刷新周期的帧打印一行：总耗时与各阶段（输入 / 动画 / 测量布局 / 绘制录制 / 同步 / GPU）。
 *   用的是平台 Window.addOnFrameMetricsAvailableListener（API 24+），不加依赖。
 * - [recomposeProbe] 埋在更新页与更新卡里：每 2 秒打印一次这段时间里各自重组了几次。sync9 展开一次（约 0.5s）
 *   更新页会重组 ~30 次（每帧一次）；sync10 期望只有翻转时的 1–3 次。
 */
internal object PerfLog {
    const val Tag = "HongguoPerf"
    @JvmStatic
    val enabled: Boolean by lazy { runCatching { Log.isLoggable(Tag, Log.DEBUG) }.getOrDefault(false) }

    private val counts = ConcurrentHashMap<String, AtomicInteger>()
    private var thread: HandlerThread? = null

    fun count(name: String) {
        counts.getOrPut(name) { AtomicInteger() }.incrementAndGet()
    }

    /** 取出并清零（单测与日志共用）。 */
    fun drain(): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        for ((k, v) in counts) {
            val n = v.getAndSet(0)
            if (n > 0) out[k] = n
        }
        return out
    }

    fun install(window: Window) {
        if (!enabled || thread != null) return
        val t = HandlerThread("HongguoPerf").also { it.start() }
        thread = t
        val handler = Handler(t.looper)
        @Suppress("DEPRECATION")
        val refreshHz = window.windowManager.defaultDisplay.refreshRate.takeIf { it > 0f } ?: 60f
        val budgetNs = (1_000_000_000.0 / refreshHz * 1.5).toLong()
        window.addOnFrameMetricsAvailableListener({ _, metrics, dropped ->
            val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if (total > budgetNs || dropped > 0) {
                fun ms(id: Int) = "%.1f".format(metrics.getMetric(id) / 1e6)
                Log.d(Tag, "jank total=${ms(FrameMetrics.TOTAL_DURATION)}ms input=${ms(FrameMetrics.INPUT_HANDLING_DURATION)} " +
                    "anim=${ms(FrameMetrics.ANIMATION_DURATION)} layout=${ms(FrameMetrics.LAYOUT_MEASURE_DURATION)} " +
                    "draw=${ms(FrameMetrics.DRAW_DURATION)} sync=${ms(FrameMetrics.SYNC_DURATION)} " +
                    "gpu=${ms(FrameMetrics.COMMAND_ISSUE_DURATION)}+${ms(FrameMetrics.SWAP_BUFFERS_DURATION)} dropped=$dropped")
            }
        }, handler)
        handler.post(object : Runnable {
            override fun run() {
                val c = drain()
                if (c.isNotEmpty()) Log.d(Tag, "recompositions(2s) $c")
                handler.postDelayed(this, 2000)
            }
        })
    }
}

/** 在开关打开时统计所在可组合项的重组次数。 */
@Composable
internal fun recomposeProbe(name: String) {
    if (PerfLog.enabled) SideEffect { PerfLog.count(name) }
}

/** sync16：开关打开时打一条事件日志（更新页返回判定等），关闭时零开销（不拼字符串）。 */
internal inline fun perfLog(message: () -> String) {
    if (PerfLog.enabled) android.util.Log.d(PerfLog.Tag, message())
}
