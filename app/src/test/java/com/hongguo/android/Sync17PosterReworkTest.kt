package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** sync17-b 取色返工：点开即取色、晚到可过渡、Fidelity、影院底色与对比度。 */
class Sync17PosterReworkTest {
    private fun src(name: String): String =
        listOf(File("src/main/java/com/hongguo/android/$name"), File("app/src/main/java/com/hongguo/android/$name"))
            .first { it.exists() }.readText()

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun hex(c: Int) = "#%06X".format(c and 0xFFFFFF)
    private val white = argb(255, 255, 255)
    private val nearWhite = argb(0xE3, 0xE3, 0xE3) // Monet onSurface tone 90
    private val nearBlack = argb(0x1B, 0x1B, 0x1B) // Monet onSurface tone 10

    @Test
    fun everyOpenPathCapturesAtTap() {
        val vm = src("HongguoViewModel.kt")
        assertEquals(2, Regex("PosterColors\\.captureAtTap\\(getApplication\\(\\), card\\.cover\\)").findAll(vm).count())
        val code = src("PosterColor.kt")
        assertTrue(code.contains("fromMemoryCache(context.applicationContext, url)"))
        assertTrue(code.contains("source.copy(Bitmap.Config.ARGB_8888, false)"))
        // 详情等的那张走加急队列，不排在列表预取后面。
        assertTrue(code.contains("if (key.isNotEmpty() && key in wanted) return ensureUrgent(context, url)"))
        // 缓存全未命中：详情自己加载完海报后补取色。
        assertTrue(src("DetailScreen.kt").contains("if (PosterColors.palette(coverUrl) == null) PosterColors.ensureUrgent(coverContext, coverUrl)"))
    }

    @Test
    fun keysAreTrimmedSoListAndDetailAgree() {
        PosterColors.put("  https://example.invalid/k.jpg ", argb(10, 20, 30))
        assertNotNull(PosterColors.palette("https://example.invalid/k.jpg"))
        assertNotNull(PosterColors.palette("https://example.invalid/k.jpg  "))
    }

    @Test
    fun lateColorBumpsRevisionAndAnimatesFromNeutral() {
        val before = PosterColors.revision.intValue
        PosterColors.put("https://example.invalid/late.jpg", argb(1, 2, 3))
        assertTrue(PosterColors.revision.intValue > before)
        val code = src("PosterColor.kt")
        // Animatable 按这次的海报地址新建（不沿用上一页），按 COUI 300ms COUIMoveEase 补间。
        // d10：全局取色 continuous=true 时跨种子连续补间；默认（详情页）仍按地址新建。
        // d13：continuous 实例全部读同一组全局 Animatable（GlobalTint），非连续（详情页）仍按地址新建。
        assertTrue(code.contains("page = GlobalTint.page(pageTarget)"))
        assertTrue(code.contains("page = remember(key) { Animatable(pageTarget) }"))
        assertTrue(code.contains("val spec = AppMotion.selectColorSpec()"))
        assertTrue(code.contains("?: appColors.backgroundWithCard"))
        // 子树始终包同一个 COUITheme，不因颜色到达而重建。
        // d21 的 plainPage 分支（推荐详情白底）各自只包一层，所以整个文件有 2 处调用点。
        assertEquals(2, Regex("COUITheme\\(colors = colors\\)").findAll(code).count())
    }

    @Test
    fun cinemaBackdropMatchesCapyPlayerBandsAndReadsWell() {
        val posters = listOf(argb(0x41, 0x4A, 0x51), argb(0x5B, 0x5A, 0x37), argb(0x26, 0x2B, 0x38),
            argb(255, 0, 0), argb(255, 230, 0), argb(0, 200, 80), argb(20, 40, 255), argb(250, 250, 250), argb(5, 5, 5))
        for (p in posters) {
            val dark = PosterColorMath.cinemaBackdrop(p, true)
            val light = PosterColorMath.cinemaBackdrop(p, false)
            val d = PosterColorMath.rgbToHsl(dark)
            val l = PosterColorMath.rgbToHsl(light)
            assertTrue(hex(dark), d[2] in .095f..0.175f && d[1] <= .26f)
            assertTrue(hex(light), l[2] in .875f..0.935f && l[1] <= .36f)
            assertTrue("white on ${hex(dark)}", PosterColorMath.contrast(white, dark) >= 4.5)
            assertTrue("tone90 on ${hex(dark)}", PosterColorMath.contrast(nearWhite, dark) >= 4.5)
            assertTrue("tone10 on ${hex(light)}", PosterColorMath.contrast(nearBlack, light) >= 4.5)
        }
        // Grey posters stay grey.
        assertTrue(PosterColorMath.rgbToHsl(PosterColorMath.cinemaBackdrop(argb(120, 120, 122), true))[1] < .08f)
    }

    @Test
    fun printTypicalBackdrops() {
        // 报告用：三种典型海报（取 CapyPlayer 录屏对应海报的大致平均色）改后的底色。
        listOf("蓝灰" to argb(0x5A, 0x6B, 0x7A), "绿黄森林" to argb(0x6E, 0x70, 0x30), "深蓝" to argb(0x1E, 0x2A, 0x48)).forEach { (n, c) ->
            println("BACKDROP $n ${hex(c)} dark=${hex(PosterColorMath.cinemaBackdrop(c, true))} light=${hex(PosterColorMath.cinemaBackdrop(c, false))}")
        }
    }

    @Test
    fun darkBackdropStaysAboveCouiGentleDarkLiftSoItIsNotGreyed() {
        // ColorOS「柔和」深色把 L* < 20 的页面底色换成灰：底色要抬到外层 App 底色 L* 之上，色相保留。
        val gentleGrey = argb(0x30, 0x30, 0x30)
        val minL = PosterColorMath.lstar(gentleGrey)
        val navy = PosterColorMath.cinemaBackdrop(argb(0x1E, 0x2A, 0x48), true)
        val lifted = PosterColorMath.liftAboveLstar(navy, minL)
        assertTrue(PosterColorMath.lstar(lifted) > minL)
        val h = PosterColorMath.rgbToHsl(lifted)
        assertTrue(h[0] in 200f..250f && h[1] > .1f)
        assertTrue(PosterColorMath.contrast(white, lifted) >= 4.5)
        // 已经够亮的不动。（d14 起深色取色底整体压暗到 HSL 0.10–0.17，cinemaBackdrop 出来的颜色都会低于柔和灰，
        // 所以这里直接用一个本身就比柔和灰亮的颜色验证「不动」。）
        val olive = argb(0x5E, 0x60, 0x28)
        assertTrue(PosterColorMath.lstar(olive) > minL)
        assertEquals(olive, PosterColorMath.liftAboveLstar(olive, minL))
        println("LIFT navy ${hex(navy)} L*=${PosterColorMath.lstar(navy)} -> ${hex(lifted)} (gentle L*=$minL)")
    }
}
