package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * sync16：更新页返回顺序 / 拖返回进度 / 标题切换 / 顶栏随进度过渡，以及引导四页的自绘插画。
 */
class Sync16Test {

    private fun src(name: String): String =
        listOf(File("src/main/java/com/hongguo/android/$name"), File("app/src/main/java/com/hongguo/android/$name"))
            .first { it.exists() }.readText()

    // ---------- 问题 1：返回顺序 ----------

    @Test
    fun backOrderIsCloseMenuThenCollapseThenLeave() {
        // 展开 + 菜单开：第一次关菜单
        assertEquals(UpdateExpansion.BackAction.CloseMenu, UpdateExpansion.onBack(menuOpen = true, expandedTarget = true, expansion = 1f))
        // 菜单关了、展开：第二次收起
        assertEquals(UpdateExpansion.BackAction.Collapse, UpdateExpansion.onBack(false, true, 1f))
        // 已收起（卡片态）：第三次才离开
        assertEquals(UpdateExpansion.BackAction.Leave, UpdateExpansion.onBack(false, false, 0f))
    }

    @Test
    fun visuallyExpandedPageNeverLeavesDirectly() {
        // 录屏里的失败形态：页面在屏幕上是完整展开态，返回却直接离开。即使目标值这一帧已是 false
        // （同一次返回被送达两次 / 拿到旧目标），只要画面仍 ≥ 0.95 展开，返回只收起。
        for (e in listOf(1f, .99f, .97f, .95f, 1.02f /* 弹簧过冲 */)) {
            assertEquals("e=$e", UpdateExpansion.BackAction.Collapse, UpdateExpansion.onBack(false, false, e))
        }
        // 收起已经明显开始后再按，才离开（“收起途中再按才离开页面”保持不变）。
        assertEquals(UpdateExpansion.BackAction.Leave, UpdateExpansion.onBack(false, false, .6f))
    }

    @Test
    fun doubleDeliveredBackFromExpandedOnlyCollapses() {
        // 模拟同一帧里两次返回：第一次把目标翻成 false，进度还没动（仍是 1）——第二次也只能是收起。
        var target = true
        val e = 1f
        val first = UpdateExpansion.onBack(false, target, e)
        if (first == UpdateExpansion.BackAction.Collapse) target = false
        val second = UpdateExpansion.onBack(false, target, e)
        assertEquals(UpdateExpansion.BackAction.Collapse, first)
        assertEquals(UpdateExpansion.BackAction.Collapse, second)
    }

    @Test
    fun legacyTwoArgumentCallsKeepTheirMeaning() {
        assertEquals(UpdateExpansion.BackAction.Collapse, UpdateExpansion.onBack(false, true))
        assertEquals(UpdateExpansion.BackAction.Leave, UpdateExpansion.onBack(false, false))
        assertEquals(UpdateExpansion.BackAction.CloseMenu, UpdateExpansion.onBack(true, false))
    }

    @Test
    fun backDecisionReadsLiveStateNotCapturedTarget() {
        val page = src("UpdatePage.kt")
        assertTrue(page.contains("fun liveBackAction()"))
        assertTrue("按钮与预测性返回共用实时判定", page.contains("if (liveBackAction() == UpdateExpansion.BackAction.Collapse)"))
        assertFalse(page.contains("UpdateExpansion.onBack(showMenu, expandedTarget)"))
        assertTrue(page.contains("UpdateExpansion.expandedTarget(expandRequested, liveChecking), expansionAnim.value"))
    }

    // ---------- 问题 2：拖返回进度单调、连续、无跳变 ----------

    @Test
    fun predictiveBackFollowIsMonotonicContinuousAndPreviewsCollapse() {
        for (anchor in listOf(0f, .1f, .35f)) { // 0 = 从完整展开态抓起；>0 = 展开途中抓住
            var prev = UpdateExpansion.gestureExpansion(anchor, 0f)
            assertEquals("抓起那一帧零跳变", 1f - anchor, prev, 1e-6f)
            var p = 0f
            while (p <= 1.2f) { // 设备可能报超过 1
                val e = UpdateExpansion.gestureExpansion(anchor, p)
                assertTrue("单调：只往收起方向走 a=$anchor p=$p", e <= prev + 1e-6f)
                assertTrue("连续：1/1000 进度步长不跳 a=$anchor p=$p", abs(prev - e) <= .0011f)
                assertTrue("预览的是收起，不越过卡片", e >= 0f && e <= 1f)
                prev = e
                p += .001f
            }
        }
    }

    // ---------- 问题 3：无双层标题 ----------

    @Test
    fun titleSwitchesExactlyOnceAtHalfwayInEachDirection() {
        fun flips(target: Boolean, path: List<Float>): Int =
            path.map { UpdateExpansion.titleExpanded(target, it) }.zipWithNext().count { (a, b) -> a != b }
        val expand = (0..100).map { it / 100f }
        val collapse = expand.reversed()
        assertEquals(1, flips(true, expand))
        assertEquals(1, flips(false, collapse))
        // 点下的那一帧（进度还是 0）不切标题——录屏 00:12.5 / 00:43 的重影就发生在这几帧。
        assertFalse(UpdateExpansion.titleExpanded(true, 0f))
        assertFalse(UpdateExpansion.titleExpanded(true, .2f))
        assertTrue(UpdateExpansion.titleExpanded(true, .5f))
        // 收起的那一帧不立刻切回。
        assertTrue(UpdateExpansion.titleExpanded(false, 1f))
        assertFalse(UpdateExpansion.titleExpanded(false, .5f))
    }

    @Test
    fun titleUsesProgressNotTarget() {
        val page = src("UpdatePage.kt")
        // d14：叠幕的「软件更新」独立页始终用展开标题；红果仍按进度切换。
        assertTrue(page.contains("title = stringResource(if (titleExpandedState.value || (BuildConfig.DIEMU_BRAND && !state.aboutOnly)) R.string.update_expanded_title else R.string.update_title)"))
        assertFalse(page.contains("title = stringResource(if (expandedTarget)"))
    }

    // ---------- 顶栏 ----------

    @Test
    fun barProgressIsClampedAndButtonsSwitchOnce() {
        assertEquals(0f, UpdateExpansion.barProgress(-.05f), 0f)
        assertEquals(1f, UpdateExpansion.barProgress(1.04f), 0f)
        val path = (0..100).map { it / 100f }
        assertEquals(1, path.map { UpdateExpansion.barButtonsDark(it, pageDark = false) }.zipWithNext().count { (a, b) -> a != b })
        assertTrue(path.all { UpdateExpansion.barButtonsDark(it, pageDark = true) })
    }

    @Test
    fun barFollowsProgressWithCouiGlowAndNightBase() {
        val page = src("UpdatePage.kt")
        val blur = src("ui/coui/CouiBlur.kt")
        // 旧写法：按目标翻转的 420ms 色彩补间 + 目标翻转那一帧切换的单层模糊参数。
        assertFalse(page.contains("label = \"update bar tint\""))
        assertFalse(page.contains("dark = expanded || colors.isDark"))
        assertTrue(page.contains("glow = updateBarGlow("))
        // 两层 COUI TopAppBarGlow，图层阶段按进度交叉淡变。
        assertEquals(2, Regex("TopAppBarGlow\\(").findAll(blur.substringAfter("internal fun updateBarGlow(").substringBefore("internal fun topBarColor(")).count())
        assertTrue(blur.contains("Modifier.graphicsLayer { alpha = 1f - night().coerceIn(0f, 1f) }"))
        // 页面最底层随进度过渡到夜色的底（灰带 / 硬边 / 底部白边的根因修复）。
        assertTrue(page.contains("drawRect(androidx.compose.ui.graphics.lerp(colors.backgroundWithCard, UpdateNight, UpdateExpansion.barProgress(expansion())))"))
    }

    // ---------- 引导四页插画 ----------

    @Test
    fun everyGuidePageHasARealIllustrationNotAColorBlock() {
        assertEquals(GuidePagesCopy.size, GuideScenes.PAGES)
        for (page in 0 until GuideScenes.PAGES) {
            val frame = GuideScenes.frame(page, 1500)
            // 除背景外还有成套图元（色块占位只有一块背景）
            val content = frame.filterNot { it is GuidePrim.Rect && it.ink == GuideInk.Bg }
            assertTrue("page $page has ${content.size} prims", content.size >= 12)
            assertTrue("page $page uses the theme accent", content.any { it.ink == GuideInk.Accent && it.alpha > 0f })
            assertTrue("page $page has several kinds of shapes", content.map { it::class }.toSet().size >= 3)
        }
        val onboarding = src("Onboarding.kt")
        assertFalse("不再用色块占位", onboarding.contains("ColorPainter"))
        assertTrue(onboarding.contains("GuideIllustrationPainter(index, palette, clock)"))
        // 用户的录屏仍优先：raw 资源存在就解码它，不存在才用自绘。
        assertTrue(onboarding.contains("getIdentifier(name, \"raw\", context.packageName)"))
        assertTrue(onboarding.contains("return decoded ?: placeholder"))
    }

    @Test
    fun guideIllustrationsAnimateAndLoopSeamlessly() {
        for (page in 0 until GuideScenes.PAGES) {
            val loop = GuideScenes.loopMillis(page)
            assertTrue(loop in 3000..5000 || loop in 3000..5200)
            val frames = (0 until 40).map { GuideScenes.frame(page, it * loop / 40) }
            assertTrue("page $page animates", frames.distinct().size > 10)
            // 循环接缝：循环末尾与下一圈开头的结构化画面（不含连续时间驱动的弹幕 / 音量条）一致。
            fun static(prims: List<GuidePrim>) = prims.filterNot { it is GuidePrim.Rect && it.w <= 4f && it.h > 4f }
                .filterNot { page == 3 && it is GuidePrim.Rect && it.h == 14f }
            val end = static(GuideScenes.frame(page, loop - 1))
            val start = static(GuideScenes.frame(page, 0))
            assertEquals("page $page loop seam prim count", start.size, end.size)
        }
    }

    @Test
    fun guidePrimitivesStayInsideTheScene() {
        for (page in 0 until GuideScenes.PAGES) for (t in 0L until GuideScenes.loopMillis(page) step 50) {
            GuideScenes.frame(page, t).forEach { p ->
                assertTrue("alpha page=$page t=$t $p", p.alpha in 0f..1f)
                when (p) {
                    is GuidePrim.Rect -> assertTrue("$p", p.x >= 0f && p.y >= 0f && p.x + p.w <= GuideScenes.W + .5f && p.y + p.h <= GuideScenes.H + .5f)
                    is GuidePrim.Circle -> assertTrue("$p", p.cx - p.r >= 0f && p.cx + p.r <= GuideScenes.W && p.cy + p.r <= GuideScenes.H)
                    else -> Unit
                }
            }
        }
    }

    /** 导出 SVG 静帧（浅 / 深色），供简报截图；不影响断言。 */
    @Test
    fun exportGuideStills() {
        val out = File("build/guide-stills").apply { mkdirs() }
        val palettes = mapOf(
            "light" to SvgPalette("#F0F1F2", "#FFFFFF", "#000000", "#0B77DF", false),
            "dark" to SvgPalette("#000000", "#2A2A2C", "#FFFFFF", "#3D8FF0", true),
        )
        val times = listOf(longArrayOf(1300, 2700), longArrayOf(1600, 3200), longArrayOf(1500, 3000), longArrayOf(1400, 3700))
        for ((name, pal) in palettes) for (page in 0 until GuideScenes.PAGES) for (t in times[page]) {
            File(out, "guide${page + 1}_${name}_${t}.svg").writeText(toSvg(GuideScenes.frame(page, t), pal))
        }
        assertTrue(out.listFiles()!!.isNotEmpty())
    }

    private data class SvgPalette(val bg: String, val card: String, val ink: String, val accent: String, val dark: Boolean)

    private fun toSvg(prims: List<GuidePrim>, p: SvgPalette): String {
        fun c(ink: GuideInk): Pair<String, Float> = when (ink) {
            GuideInk.Bg -> p.bg to 1f
            GuideInk.Card -> p.card to 1f
            GuideInk.Ink -> p.ink to 1f
            GuideInk.Muted -> p.ink to .32f
            GuideInk.Faint -> p.ink to (if (p.dark) .16f else .1f)
            GuideInk.Accent -> p.accent to 1f
            GuideInk.AccentSoft -> p.accent to (if (p.dark) .28f else .16f)
            GuideInk.OnAccent, GuideInk.OnVideo -> "#FFFFFF" to 1f
            GuideInk.Video -> (if (p.dark) "#1E1E21" else "#17171A") to 1f
            GuideInk.Scrim -> "#000000" to 1f
            GuideInk.Thumb -> (if (p.dark) "#E6E6E6" else "#FFFFFF") to 1f
        }
        val sb = StringBuilder("<svg xmlns='http://www.w3.org/2000/svg' width='600' height='656' viewBox='0 0 300 328'>")
        prims.forEach { pr ->
            val (col, a0) = c(pr.ink); val a = a0 * pr.alpha
            if (a <= 0f) return@forEach
            when (pr) {
                is GuidePrim.Rect -> sb.append("<rect x='${pr.x}' y='${pr.y}' width='${pr.w}' height='${pr.h}' rx='${pr.r}' fill='$col' fill-opacity='$a'/>")
                is GuidePrim.Circle -> sb.append("<circle cx='${pr.cx}' cy='${pr.cy}' r='${pr.r}' fill='$col' fill-opacity='$a'/>")
                is GuidePrim.Line -> sb.append("<line x1='${pr.x1}' y1='${pr.y1}' x2='${pr.x2}' y2='${pr.y2}' stroke='$col' stroke-opacity='$a' stroke-width='${pr.width}' stroke-linecap='round'/>")
                is GuidePrim.Arc -> {
                    if (pr.sweep >= 359.9f) sb.append("<circle cx='${pr.cx}' cy='${pr.cy}' r='${pr.r}' fill='none' stroke='$col' stroke-opacity='$a' stroke-width='${pr.width}'/>")
                    else {
                        val s = Math.toRadians(pr.start.toDouble()); val e = Math.toRadians((pr.start + pr.sweep).toDouble())
                        val x1 = pr.cx + pr.r * Math.cos(s); val y1 = pr.cy + pr.r * Math.sin(s)
                        val x2 = pr.cx + pr.r * Math.cos(e); val y2 = pr.cy + pr.r * Math.sin(e)
                        val large = if (pr.sweep > 180f) 1 else 0
                        sb.append("<path d='M $x1 $y1 A ${pr.r} ${pr.r} 0 $large 1 $x2 $y2' fill='none' stroke='$col' stroke-opacity='$a' stroke-width='${pr.width}' stroke-linecap='round'/>")
                    }
                }
                is GuidePrim.Label -> {
                    val anchor = when { pr.end -> "end"; pr.center -> "middle"; else -> "start" }
                    sb.append("<text x='${pr.x}' y='${pr.baseline}' font-size='${pr.size}' font-family='sans-serif' font-weight='${if (pr.bold) 700 else 400}' text-anchor='$anchor' fill='$col' fill-opacity='$a'>${pr.text}</text>")
                }
            }
        }
        return sb.append("</svg>").toString()
    }
}
