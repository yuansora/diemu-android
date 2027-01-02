package com.hongguo.android.plugin.spider

import com.github.catvod.spider.FakeSpider
import com.hongguo.android.plugin.SourceImport
import com.hongguo.android.plugin.DecodedConfig
import com.hongguo.android.plugin.VodFormat
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * d17：jar 爬虫加载流程（假爬虫在本地构造，地址全是 example.invalid，不连网）。
 * 真机上 openLoader 是 DexClassLoader；这里换成测试类加载器，验证的是下载 → md5 校验 → 只读落盘 → 按 csp_ 名实例化 → ext 传入 → 调用映射。
 */
class D17SpiderEngineTest {
    private val jarUrl = "https://example.invalid/spider.jar"

    private fun fakeJar(): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z -> z.putNextEntry(ZipEntry("classes.dex")); z.write("dex\n035\u0000fake".toByteArray()); z.closeEntry() }
        return bos.toByteArray()
    }

    private class Net(val files: Map<String, ByteArray>) {
        var downloads = 0
        fun get(url: String): ByteArray { downloads++; return files[url] ?: throw java.io.IOException("404") }
    }

    private fun engine(net: Net, dir: File = Files.createTempDirectory("spider").toFile(), opened: MutableList<File> = ArrayList()) =
        SpiderEngine(dir, net::get, { f -> opened += f; javaClass.classLoader!! }, null)

    private fun spec(api: String = "csp_FakeSpider", ext: String = "ext-value", jar: String) = SpiderSiteSpec("fake", api, ext, jar)

    @Test fun loadsCspClassAndPassesExt() {
        val bytes = fakeJar()
        val net = Net(mapOf(jarUrl to bytes))
        val opened = ArrayList<File>()
        val e = engine(net, opened = opened)
        val s = e.prepare(spec(jar = "$jarUrl;md5;${SpiderJar.md5Hex(bytes)}"))
        assertTrue(s is FakeSpider)
        assertEquals("ext-value", (s as FakeSpider).ext)
        assertEquals("fake", s.siteKey)
        // 落盘的插件文件是只读的（Android 14 动态加载要求）。
        // （按权限位判断：单测以 root 跑时 canWrite() 恒为 true。）
        val jar = opened.single().toPath()
        if (Files.getFileStore(jar).supportsFileAttributeView("posix")) {
            assertFalse(Files.getPosixFilePermissions(jar).contains(java.nio.file.attribute.PosixFilePermission.OWNER_WRITE))
        } else {
            // Windows 的只读标志是 DOS 文件属性，而非 POSIX 权限位。
            assertEquals(true, Files.getAttribute(jar, "dos:readonly"))
        }
    }

    @Test fun md5MismatchIsRejected() {
        val net = Net(mapOf(jarUrl to fakeJar()))
        val opened = ArrayList<File>()
        try {
            engine(net, opened = opened).prepare(spec(jar = "$jarUrl;md5;00000000000000000000000000000000"))
            fail("md5 不符必须拒绝")
        } catch (e: SpiderLoadException) {
            assertTrue(e.message!!.contains("校验不符"))
        }
        assertTrue("校验失败时绝不能加载", opened.isEmpty())
    }

    @Test fun cachedJarWithMatchingMd5IsNotDownloadedAgain() {
        val bytes = fakeJar()
        val dir = Files.createTempDirectory("spider").toFile()
        val js = "$jarUrl;md5;${SpiderJar.md5Hex(bytes)}"
        val net1 = Net(mapOf(jarUrl to bytes))
        engine(net1, dir).prepare(spec(jar = js))
        assertEquals(1, net1.downloads)
        val net2 = Net(emptyMap())
        engine(net2, dir).prepare(spec(jar = js))
        assertEquals(0, net2.downloads)
    }

    @Test fun imageWrappedJarIsUnpacked() {
        val bytes = fakeJar()
        val wrapped = ByteArray(32) { 0x7F } + "abcdefgh**".toByteArray() + Base64.getEncoder().encode(bytes)
        val net = Net(mapOf("https://example.invalid/pic.jpg" to wrapped))
        val s = engine(net).prepare(spec(jar = "img+https://example.invalid/pic.jpg;md5;${SpiderJar.md5Hex(bytes)}"))
        assertTrue(s is FakeSpider)
    }

    @Test fun htmlInsteadOfJarGivesReadableReason() {
        val net = Net(mapOf(jarUrl to "<html>gone</html>".toByteArray()))
        try { engine(net).prepare(spec(jar = jarUrl)); fail() } catch (e: SpiderLoadException) {
            assertTrue(e.message!!.contains("网页"))
        }
    }

    @Test fun missingClassAndMissingHostFeatureAreExplained() {
        val bytes = fakeJar()
        val net = Net(mapOf(jarUrl to bytes))
        val e = engine(net)
        try { e.prepare(spec(api = "csp_DoesNotExist", jar = jarUrl)); fail() } catch (x: SpiderLoadException) {
            assertTrue(x.message!!.contains("没有 csp_DoesNotExist"))
        }
        try { e.prepare(spec(api = "csp_NeedsMissingHost", jar = jarUrl)); fail() } catch (x: SpiderLoadException) {
            assertTrue(x.message, x.message!!.contains("没有提供的功能") && x.message!!.contains("Dialog"))
        }
    }

    @Test fun callsMapToTheVodModel() {
        val net = Net(mapOf(jarUrl to fakeJar()))
        val e = engine(net)
        val sp = spec(jar = jarUrl)
        val home = JSONObject(e.call(sp, SpiderEngine.OP_HOME, JSONObject()))
        assertEquals(2, home.getJSONArray("class").length())
        // homeContent 没给列表时补 homeVideoContent。
        assertEquals("h1", home.getJSONArray("list").getJSONObject(0).getString("vod_id"))
        val cat = JSONObject(e.call(sp, SpiderEngine.OP_CATEGORY, JSONObject().put("tid", "2").put("pg", "2")))
        assertEquals("c2", cat.getJSONArray("list").getJSONObject(0).getString("vod_id"))
        val search = JSONObject(e.call(sp, SpiderEngine.OP_SEARCH, JSONObject().put("wd", "关键词")))
        assertEquals("关键词", search.getJSONArray("list").getJSONObject(0).getString("vod_name"))
        val play = SpiderEngine.parsePlayer(e.call(sp, SpiderEngine.OP_PLAYER, JSONObject().put("flag", "线路A").put("id", "ep1")))
        assertEquals("http://127.0.0.1/线路A/ep1.m3u8", play.url)
        assertEquals("fake", play.headers["User-Agent"])
        assertFalse(play.parse)
    }

    @Test fun playerContentVariants() {
        val p = SpiderEngine.parsePlayer("""{"parse":1,"jx":0,"url":"https://example.invalid/page","header":"{\"Referer\":\"https://example.invalid/\"}"}""")
        assertTrue(p.parse)
        assertEquals("https://example.invalid/", p.headers["Referer"])
        val arr = SpiderEngine.parsePlayer("""{"url":["高清","https://example.invalid/a.m3u8","标清","https://example.invalid/b.m3u8"]}""")
        assertEquals("https://example.invalid/a.m3u8", arr.url)
        val pre = SpiderEngine.parsePlayer("""{"playUrl":"https://example.invalid/jx?url=","url":"abc"}""")
        assertEquals("https://example.invalid/jx?url=abc", pre.url)
    }

    /** 卡住的插件调用：调用方（主进程客户端）15 秒就放弃，插件线程卡多久都不影响调用方返回。 */
    @Test fun hungSpiderCallTimesOutForTheCaller() {
        val net = Net(mapOf(jarUrl to fakeJar()))
        val e = engine(net)
        val sp = spec(jar = jarUrl)
        e.prepare(sp)
        val pool = Executors.newSingleThreadExecutor { r -> Thread(r).apply { isDaemon = true } }
        val f = pool.submit<String> { e.call(sp, SpiderEngine.OP_PLAYER, JSONObject().put("flag", "x").put("id", "sleep")) }
        val start = System.nanoTime()
        try { f.get(300, TimeUnit.MILLISECONDS); fail() } catch (_: TimeoutException) { }
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 5_000)
        assertEquals(15_000L, SpiderClient.CallTimeoutMs)
        pool.shutdownNow()
    }

    @Test fun jarSpecParsingAndRelativeResolve() {
        val s = SpiderJar.parse("img+https://example.invalid/a.jpg;md5;ABCDEF;extra")!!
        assertTrue(s.imageWrapped)
        assertEquals("https://example.invalid/a.jpg", s.url)
        assertEquals("ABCDEF", s.md5)
        assertEquals("https://example.invalid/cfg/x.jar;md5;1", SpiderJar.resolve("https://example.invalid/cfg/a.json", "./x.jar;md5;1"))
        assertEquals("爬虫插件在原 App 的内置资源里（assets），叠幕读取不到", SpiderJar.unreadableReason(SpiderJar.parse("assets://x.jar")!!))
        assertNull(SpiderJar.unreadableReason(SpiderJar.parse("https://example.invalid/x.jar")!!))
    }

    @Test fun importMarksJarSitesSelectableAndPyJsUnsupported() {
        val cfg = """{"spider":"./s.jar;md5;abc","sites":[
            {"key":"k1","name":"甲","type":3,"api":"csp_FakeSpider","ext":{"a":1},"searchable":0},
            {"key":"k2","name":"乙","type":3,"api":"csp_Other","jar":"https://example.invalid/own.jar"},
            {"key":"k3","name":"丙","type":3,"api":"https://example.invalid/a.py"},
            {"key":"k4","name":"丁","type":3,"api":"https://example.invalid/a.js"},
            {"key":"k5","name":"戊","type":3,"api":"csp_Assets","jar":"assets://x.jar"}]}"""
        val c = (SourceImport.decodeConfig(cfg, baseUrl = "https://example.invalid/cfg/tv.json") as DecodedConfig.Sites).candidates
        assertNull(c[0].unsupported)
        assertEquals(VodFormat.SPIDER, c[0].format)
        assertEquals("https://example.invalid/cfg/s.jar;md5;abc", c[0].jar)
        assertEquals("{\"a\":1}", c[0].ext)
        assertFalse(c[0].searchable)
        assertEquals("https://example.invalid/own.jar", c[1].jar)
        assertNull(c[1].unsupported)
        assertTrue(c[2].unsupported!!.contains("Python"))
        assertTrue(c[3].unsupported!!.contains("JS"))
        assertTrue(c[4].unsupported!!.contains("assets"))
        val noSpider = (SourceImport.decodeConfig("""{"sites":[{"key":"k","name":"x","type":3,"api":"csp_X"}]}""") as DecodedConfig.Sites).candidates
        assertTrue(noSpider.single().unsupported!!.contains("没有爬虫插件"))
    }
}
