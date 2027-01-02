package com.hongguo.android

import io.github.suqi8.coui.kmp.anim.COUIEaseEasing
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/**
 * sync16：引导四页的自绘插画（用户 2026-12-20「引导对话框没图片」——录屏一直没到位，示例 GuideDialogDemo
 * 的图位本来就只是 ColorPainter 色块，GuideDialogPage.image 接受任意 Painter）。
 *
 * 每页是一个 300×328 的场景（图位 328dp 高），按时间算出一组扁平图元：简化的红果自己的界面——
 * 播放页、离线缓存列表、锁屏播放卡 + 定时、弹幕设置——COUI 圆角、主题色，无渐变、无光斑、无装饰。
 * 纯函数、不依赖 Android：[GuideIllustrationPainter] 在绘制阶段按帧时间取一帧画出来（不重组），
 * 单元测试直接检查图元，并导出 SVG 静帧。节奏全部用 COUI 的 COUIEase 曲线。
 */
internal object GuideScenes {
    const val W = 300f
    const val H = 328f
    const val PAGES = 4

    /** 每页一个循环的时长（3–5 秒）。 */
    fun loopMillis(page: Int): Long = when (page) {
        0 -> 4200L
        1 -> 4600L
        2 -> 4000L
        else -> 5200L
    }

    /** [elapsed] 是自对话框打开起的毫秒数；循环内的时间轴取模，弹幕横移用连续时间避免回卷跳变。 */
    fun frame(page: Int, elapsed: Long): List<GuidePrim> {
        val t = (elapsed % loopMillis(page)).toFloat()
        return buildList {
            add(GuidePrim.Rect(0f, 0f, W, H, 0f, GuideInk.Bg))
            when (page) {
                0 -> speedScene(t)
                1 -> cacheScene(t)
                2 -> backgroundScene(t, elapsed)
                else -> danmakuScene(t, elapsed)
            }
        }
    }

    // ---- 时间轴小工具 ----
    /** [from, from+dur] 内按 COUIEase 从 0 走到 1。 */
    internal fun ease(t: Float, from: Float, dur: Float): Float =
        COUIEaseEasing.transform(((t - from) / dur).coerceIn(0f, 1f))

    private fun lerp(a: Float, b: Float, f: Float) = a + (b - a) * f

    // ---- ① 长按 2 倍速、左右滑调速（sync17）、下滑锁定 ----
    private fun MutableList<GuidePrim>.speedScene(t: Float) {
        val px = 62f; val py = 14f; val pw = 176f; val ph = 300f
        add(GuidePrim.Rect(px, py, pw, ph, 22f, GuideInk.Video))
        // 剧名 / 集数两行
        add(GuidePrim.Rect(78f, 240f, 92f, 8f, 4f, GuideInk.OnVideo, .9f))
        add(GuidePrim.Rect(78f, 255f, 60f, 6f, 3f, GuideInk.OnVideo, .45f))
        // 进度：1× 走，按住后 2× 走；循环尾段倒回起点（与下一圈首帧一致）
        val press = ease(t, 700f, 250f)
        val lockAt = 2300f
        val base = .22f
        val ratePerMs = .045f / 1000f
        val clampT = t.coerceAtMost(3800f)
        val pressedMs = (clampT - 700f).coerceAtLeast(0f)
        var progress = base + ratePerMs * clampT + ratePerMs * pressedMs
        progress = lerp(progress, base, ease(t, 3800f, 400f))
        val trackX = 78f; val trackW = 144f; val trackY = 286f
        add(GuidePrim.Rect(trackX, trackY, trackW, 3f, 1.5f, GuideInk.OnVideo, .28f))
        add(GuidePrim.Rect(trackX, trackY, trackW * progress, 3f, 1.5f, GuideInk.Accent))
        add(GuidePrim.Circle(trackX + trackW * progress, trackY + 1.5f, 4.5f, GuideInk.OnVideo))
        // 倍速胶囊：按下出现，锁定后换成「已锁定」，循环尾段淡出
        val out = ease(t, 3500f, 300f)
        val capsule = press * (1f - out)
        val lock = ease(t, lockAt - 200f, 250f)
        if (capsule > 0f) {
            val scale = lerp(.9f, 1f, press)
            val cw = 112f * scale; val ch = 30f * scale
            add(GuidePrim.Rect(150f - cw / 2, 46f - ch / 2, cw, ch, ch / 2, GuideInk.Scrim, .55f * capsule))
            // sync17：按住往右滑一档，2× 换成 2.5×，再下滑锁定的是 2.5×。
            val up = ease(t, 1250f, 200f)
            add(GuidePrim.Label("2× 倍速播放中", 150f, 50.5f, 12.5f * scale, GuideInk.OnVideo, capsule * (1f - lock) * (1f - up), bold = true))
            add(GuidePrim.Label("2.5× 倍速播放中", 150f, 50.5f, 12.5f * scale, GuideInk.OnVideo, capsule * (1f - lock) * up, bold = true))
            add(GuidePrim.Label("2.5× 已锁定", 150f, 50.5f, 12.5f * scale, GuideInk.OnVideo, capsule * lock, bold = true))
        }
        // 手指：按下 → 右滑 36（换一档）→ 下滑 55 → 抬起
        val side = ease(t, 1050f, 400f)
        val slide = ease(t, 1700f, 600f)
        val lift = ease(t, 2650f, 250f)
        val appear = ease(t, 450f, 200f)
        val fingerAlpha = appear * (1f - lift)
        if (fingerAlpha > 0f) {
            val fy = lerp(150f, 205f, slide)
            val fx = lerp(150f, 186f, side)
            val ring = lerp(16f, 22f, press)
            add(GuidePrim.Circle(fx, fy, ring, GuideInk.OnVideo, .22f * fingerAlpha))
            add(GuidePrim.Circle(fx, fy, 9f, GuideInk.OnVideo, .7f * fingerAlpha))
            // 下滑提示箭头（按住后、锁定前）
            val hint = ease(t, 1450f, 200f) * (1f - ease(t, 2100f, 200f))
            if (hint > 0f) {
                val hy = fy + 34f
                add(GuidePrim.Line(fx - 7f, hy, fx, hy + 7f, 2.5f, GuideInk.OnVideo, .7f * hint))
                add(GuidePrim.Line(fx + 7f, hy, fx, hy + 7f, 2.5f, GuideInk.OnVideo, .7f * hint))
            }
        }
    }

    // ---- ② 离线缓存 ----
    private fun MutableList<GuidePrim>.cacheScene(t: Float) {
        add(GuidePrim.Rect(20f, 22f, 260f, 284f, 20f, GuideInk.Card))
        add(GuidePrim.Label("离线缓存", 36f, 56f, 15f, GuideInk.Ink, 1f, bold = true, center = false))
        add(GuidePrim.Label("设置 → 下载", 264f, 56f, 12f, GuideInk.Accent, 1f, center = false, end = true))
        val reset = ease(t, 4100f, 350f)
        for (i in 0 until 4) {
            val y = 76f + i * 56f
            add(GuidePrim.Rect(36f, y, 36f, 48f, 8f, GuideInk.AccentSoft))
            add(GuidePrim.Rect(84f, y + 13f, 104f - i * 8f, 7f, 3.5f, GuideInk.Ink, .8f))
            add(GuidePrim.Rect(84f, y + 28f, 64f, 6f, 3f, GuideInk.Muted))
            val start = 450f + i * 520f
            val p = ease(t, start, 1250f) * (1f - reset)
            val done = ease(t, start + 1250f, 220f) * (1f - reset)
            val cx = 252f; val cy = y + 24f
            add(GuidePrim.Arc(cx, cy, 11f, 0f, 360f, 2.5f, GuideInk.Faint))
            if (p > 0f) add(GuidePrim.Arc(cx, cy, 11f, -90f, 360f * p, 2.5f, GuideInk.Accent))
            // 未开始：下载箭头
            val idle = maxOf(1f - ease(t, start, 160f), reset)
            if (idle > 0f && done < 1f) {
                add(GuidePrim.Line(cx, cy - 5f, cx, cy + 4f, 2f, GuideInk.Muted, idle))
                add(GuidePrim.Line(cx - 4f, cy, cx, cy + 4f, 2f, GuideInk.Muted, idle))
                add(GuidePrim.Line(cx + 4f, cy, cx, cy + 4f, 2f, GuideInk.Muted, idle))
            }
            if (done > 0f) {
                add(GuidePrim.Circle(cx, cy, 11f * lerp(.6f, 1f, done), GuideInk.Accent, done))
                add(GuidePrim.Line(cx - 4.5f, cy, cx - 1f, cy + 3.5f, 2f, GuideInk.OnAccent, done))
                add(GuidePrim.Line(cx - 1f, cy + 3.5f, cx + 5f, cy - 3.5f, 2f, GuideInk.OnAccent, done))
            }
            if (i < 3) add(GuidePrim.Rect(84f, y + 52f, 180f, .8f, 0f, GuideInk.Faint))
        }
    }

    // ---- ③ 后台听剧、定时关闭 ----
    private fun MutableList<GuidePrim>.backgroundScene(t: Float, elapsed: Long) {
        add(GuidePrim.Rect(50f, 10f, 200f, 308f, 24f, GuideInk.Video))
        add(GuidePrim.Label("23:00", 150f, 78f, 36f, GuideInk.OnVideo, .92f))
        add(GuidePrim.Label("锁屏中", 150f, 100f, 11f, GuideInk.OnVideo, .5f))
        // 锁屏播放卡
        add(GuidePrim.Rect(64f, 140f, 172f, 96f, 18f, GuideInk.OnVideo, .13f))
        add(GuidePrim.Rect(76f, 152f, 40f, 40f, 8f, GuideInk.Accent))
        add(GuidePrim.Rect(126f, 159f, 74f, 7f, 3.5f, GuideInk.OnVideo, .85f))
        add(GuidePrim.Rect(126f, 174f, 48f, 6f, 3f, GuideInk.OnVideo, .45f))
        // 正在播放的三根音量条（连续时间，三根相位错开）
        val s = elapsed / 1000f
        for (k in 0 until 3) {
            val h = 6f + 10f * (.5f + .5f * sin(2f * PI.toFloat() * (s * 1.25f + k * .31f)))
            add(GuidePrim.Rect(208f + k * 7f, 186f - h, 4f, h, 2f, GuideInk.OnVideo, .8f))
        }
        val prog = .3f + .1f * (t / loopMillis(2))
        add(GuidePrim.Rect(76f, 214f, 148f, 3f, 1.5f, GuideInk.OnVideo, .25f))
        add(GuidePrim.Rect(76f, 214f, 148f * prog, 3f, 1.5f, GuideInk.OnVideo, .9f))
        // 定时关闭胶囊：弹出 → 倒计时 → 尾段淡出（倒计时回到 15:00 时看不见）
        val pop = ease(t, 300f, 350f) * (1f - ease(t, 3550f, 300f))
        if (pop > 0f) {
            val scale = lerp(.92f, 1f, pop)
            val cw = 120f * scale; val ch = 32f * scale
            add(GuidePrim.Rect(150f - cw / 2, 270f - ch / 2, cw, ch, ch / 2, GuideInk.OnVideo, .14f * pop))
            val ix = 150f - cw / 2 + 20f
            add(GuidePrim.Arc(ix, 270f, 6.5f, 0f, 360f, 1.6f, GuideInk.OnVideo, .85f * pop))
            add(GuidePrim.Line(ix, 270f, ix, 266f, 1.6f, GuideInk.OnVideo, .85f * pop))
            add(GuidePrim.Line(ix, 270f, ix + 3f, 271.5f, 1.6f, GuideInk.OnVideo, .85f * pop))
            val remaining = 15 * 60 - floor((t - 300f).coerceAtLeast(0f) / 1000f).toInt()
            val label = "定时 %02d:%02d".format(remaining / 60, remaining % 60)
            add(GuidePrim.Label(label, 158f, 274.5f, 12.5f * scale, GuideInk.OnVideo, pop, bold = true))
        }
    }

    // ---- ④ 弹幕开关与密度 ----
    private val PillWidths = floatArrayOf(66f, 48f, 82f, 56f, 72f, 42f, 60f, 52f, 76f)

    /** 弹幕设置随时间的状态（开关进度、密度），测试和画面共用。 */
    fun danmakuState(t: Float): Pair<Float, Float> {
        val on = 1f - ease(t, 3400f, 250f) + ease(t, 4400f, 250f)
        val density = lerp(.35f, .85f, ease(t, 600f, 1000f)).let { lerp(it, .35f, ease(t, 4400f, 600f)) }
        return on.coerceIn(0f, 1f) to density
    }

    private fun MutableList<GuidePrim>.danmakuScene(t: Float, elapsed: Long) {
        val (on, density) = danmakuState(t)
        add(GuidePrim.Rect(20f, 16f, 260f, 150f, 18f, GuideInk.Video))
        add(GuidePrim.Rect(36f, 140f, 228f, 3f, 1.5f, GuideInk.OnVideo, .25f))
        add(GuidePrim.Rect(36f, 140f, 228f * .46f, 3f, 1.5f, GuideInk.Accent))
        // 弹幕：三条轨道，从右向左匀速；密度决定第三条轨道和每轨的条数
        val s = elapsed / 1000f
        val span = 360f
        for (lane in 0 until 3) {
            val laneAlpha = when (lane) {
                2 -> ((density - .5f) / .2f).coerceIn(0f, 1f)
                else -> 1f
            }
            for (k in 0 until 3) {
                val idx = lane * 3 + k
                val extra = if (k == 2) ((density - .6f) / .2f).coerceIn(0f, 1f) else 1f
                val a = on * laneAlpha * extra
                if (a <= 0f) continue
                val speed = 46f + lane * 9f
                val x = 280f - ((s * speed + k * 120f + lane * 47f) % span)
                val w = PillWidths[idx]
                val y = 32f + lane * 30f
                // 只画落在视频框里的部分（框外整条不画）
                if (x + w < 28f || x > 272f) continue
                val cx = x.coerceAtLeast(28f); val cw = (x + w).coerceAtMost(272f) - cx
                add(GuidePrim.Rect(cx, y, cw, 14f, 7f, GuideInk.OnVideo, .72f * a))
            }
        }
        // 设置卡：弹幕开关 + 密度滑条
        add(GuidePrim.Rect(20f, 180f, 260f, 132f, 18f, GuideInk.Card))
        add(GuidePrim.Label("弹幕", 36f, 218f, 14f, GuideInk.Ink, 1f, bold = true, center = false))
        val sx = 226f; val sy = 203f
        add(GuidePrim.Rect(sx, sy, 38f, 22f, 11f, GuideInk.Faint))
        add(GuidePrim.Rect(sx, sy, 38f, 22f, 11f, GuideInk.Accent, on))
        add(GuidePrim.Circle(lerp(sx + 11f, sx + 27f, on), sy + 11f, 8f, GuideInk.OnAccent))
        add(GuidePrim.Rect(36f, 244f, 228f, .8f, 0f, GuideInk.Faint))
        add(GuidePrim.Label("密度", 36f, 272f, 14f, GuideInk.Ink, 1f, bold = true, center = false))
        val tx = 36f; val tw = 228f; val ty = 290f
        add(GuidePrim.Rect(tx, ty, tw, 4f, 2f, GuideInk.Faint))
        add(GuidePrim.Rect(tx, ty, tw * density, 4f, 2f, GuideInk.Accent, lerp(.4f, 1f, on)))
        add(GuidePrim.Circle(tx + tw * density, ty + 2f, 10f, GuideInk.Thumb))
        add(GuidePrim.Arc(tx + tw * density, ty + 2f, 10f, 0f, 360f, 1f, GuideInk.Faint))
    }
}

/** 插画的颜色角色，由 [GuidePalette] 按 COUI 主题（深 / 浅、主题色）解析。 */
internal enum class GuideInk { Bg, Card, Ink, Muted, Faint, Accent, AccentSoft, OnAccent, Video, OnVideo, Scrim, Thumb }

/** 扁平图元：圆角矩形、圆、线、弧（描边）、文字。坐标都在 300×328 的场景里。 */
internal sealed interface GuidePrim {
    val ink: GuideInk
    val alpha: Float

    data class Rect(val x: Float, val y: Float, val w: Float, val h: Float, val r: Float, override val ink: GuideInk, override val alpha: Float = 1f) : GuidePrim
    data class Circle(val cx: Float, val cy: Float, val r: Float, override val ink: GuideInk, override val alpha: Float = 1f) : GuidePrim
    data class Line(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val width: Float, override val ink: GuideInk, override val alpha: Float = 1f) : GuidePrim
    data class Arc(val cx: Float, val cy: Float, val r: Float, val start: Float, val sweep: Float, val width: Float, override val ink: GuideInk, override val alpha: Float = 1f) : GuidePrim
    data class Label(
        val text: String, val x: Float, val baseline: Float, val size: Float,
        override val ink: GuideInk, override val alpha: Float = 1f,
        val bold: Boolean = false, val center: Boolean = true, val end: Boolean = false,
    ) : GuidePrim
}
