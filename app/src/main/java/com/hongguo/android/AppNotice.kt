// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.app.Activity
import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.PopupWindow
import android.widget.TextView

/**
 * 第 4.1 刀：自定义「非触摸」毛玻璃胶囊提示（彻底替代原生 Toast）——用户明确要求「不要用原生的」。
 *
 *  - 独立 [PopupWindow]（只占自身大小），`isTouchable = false` + `isFocusable = false`；
 *    再把窗口 LayoutParams 显式加上 `FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`，
 *    物理上绝不可能拦截 / 吞掉底部点击与滑动。
 *  - 底部安全区（导航栏）上方居中，`WRAP_CONTENT` 紧凑圆角胶囊：深灰半透明 + 1dp 细描边 + 清晰白字。
 *  - 柔和淡入淡出；单实例，新提示直接顶掉旧提示并重置停留时间。
 */
internal class AppNoticeCapsule(context: Context) {

    private val appContext = context.applicationContext
    private val density = appContext.resources.displayMetrics.density
    private val main = Handler(Looper.getMainLooper())

    private val label: TextView = TextView(appContext).apply {
        setTextColor(AndroidColor.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        gravity = Gravity.CENTER
        includeFontPadding = false
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setLineSpacing(dp(2f), 1f)
        val h = dp(16f).toInt()
        val v = dp(10f).toInt()
        setPadding(h, v, h, v)
    }

    private val panel: FrameLayout = FrameLayout(appContext).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(999f)
            setColor(CapsuleBackgroundArgb)
            setStroke(dp(1f).toInt().coerceAtLeast(1), CapsuleStrokeArgb)
        }
        addView(label, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private var popup: PopupWindow? = null
    private var hideTask: Runnable? = null

    /** 显示一条提示；[long] 为 true 时停留更久（失败类提示）。 */
    fun show(owner: Activity, message: String, long: Boolean = false) {
        val text = message.trim()
        if (text.isEmpty()) return
        val decor: View = owner.window?.decorView ?: return
        if (owner.isFinishing || (Build.VERSION.SDK_INT >= 17 && owner.isDestroyed)) return
        val maxPanelWidth = (owner.resources.displayMetrics.widthPixels * 0.78f).toInt().coerceAtLeast(dp(160f).toInt())
        label.maxWidth = (maxPanelWidth - dp(32f).toInt()).coerceAtLeast(dp(120f).toInt())
        label.text = text

        val p = popup ?: createPopup(owner).also { popup = it }
        cancelHide()
        if (!p.isShowing) {
            panel.animate().cancel()
            panel.alpha = 0f
            val y = capsuleBottomOffsetPx(navBarBottom(owner), density)
            val shown = runCatching { p.showAtLocation(decor, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, y) }
            if (shown.isFailure) return
            enforceNotTouchable(decor, p)
            panel.animate().alpha(1f).setDuration(FADE_IN_MS).start()
        } else {
            // 单实例顶掉旧提示：位置不变，只重置停留计时并确保完全显形。
            panel.animate().cancel()
            panel.animate().alpha(1f).setDuration(90L).start()
        }
        val task = Runnable {
            hideTask = null
            fadeOutAndDismiss(p)
        }
        hideTask = task
        main.postDelayed(task, if (long) STAY_LONG_MS else STAY_SHORT_MS)
    }

    /** Activity 销毁时释放窗口，避免窗口泄漏。 */
    fun dismiss() {
        cancelHide()
        main.removeCallbacksAndMessages(null)
        val p = popup
        popup = null
        panel.animate().cancel()
        runCatching { if (p?.isShowing == true) p?.dismiss() }
    }

    private fun createPopup(owner: Activity): PopupWindow {
        val p = PopupWindow(panel, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false)
        p.isTouchable = false
        p.isFocusable = false
        p.isOutsideTouchable = false
        p.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        p.setBackgroundDrawable(null)
        p.elevation = dp(8f)
        p.animationStyle = 0
        p.setOnDismissListener { cancelHide() }
        return p
    }

    /**
     * 双保险：PopupWindow 的 `isTouchable = false` 已让窗口带 `FLAG_NOT_TOUCHABLE`，
     * 这里再对弹窗根视图的窗口参数显式 OR 上 `FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`。
     */
    private fun enforceNotTouchable(anchor: View, p: PopupWindow) {
        val root = panel.rootView ?: return
        val lp = root.layoutParams as? WindowManager.LayoutParams ?: return
        lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        runCatching {
            val wm = (anchor.context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
            wm?.updateViewLayout(root, lp)
        }
    }

    private fun fadeOutAndDismiss(p: PopupWindow) {
        if (!p.isShowing) return
        panel.animate().cancel()
        panel.animate().alpha(0f).setDuration(FADE_OUT_MS).withEndAction {
            runCatching { if (p.isShowing) p.dismiss() }
            panel.alpha = 1f
        }.start()
    }

    private fun cancelHide() {
        hideTask?.let { main.removeCallbacks(it) }
        hideTask = null
    }

    private fun navBarBottom(activity: Activity): Int {
        val decor = activity.window?.decorView ?: return 0
        val insets = decor.rootWindowInsets ?: return 0
        return if (Build.VERSION.SDK_INT >= 30) {
            insets.getInsets(WindowInsets.Type.navigationBars()).bottom
        } else {
            @Suppress("DEPRECATION")
            insets.stableInsetBottom
        }
    }

    private fun dp(value: Float): Float = value * density

    companion object {
        /** 深灰半透明（#E61C2430）+ 细白描边，白字对比清晰。 */
        const val CapsuleBackgroundArgb: Int = 0xE61C2430.toInt()
        const val CapsuleStrokeArgb: Int = 0x59FFFFFF
        const val FADE_IN_MS: Long = 160L
        const val FADE_OUT_MS: Long = 220L
        const val STAY_SHORT_MS: Long = 2_200L
        const val STAY_LONG_MS: Long = 3_800L
        /** 距导航栏上沿的额外抬升（dp），避开底栏与手势区。 */
        const val BottomLiftDp: Float = 96f

        fun capsuleBottomOffsetPx(navBarBottomPx: Int, density: Float): Int =
            navBarBottomPx + (BottomLiftDp * density).toInt()
    }
}
