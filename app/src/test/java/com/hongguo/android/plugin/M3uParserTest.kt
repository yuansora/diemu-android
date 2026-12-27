package com.hongguo.android.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** sync17-d7：M3U 解析。全部用编出来的示例地址（example.invalid），不含任何真实直播源。 */
class M3uParserTest {
    @Test
    fun parsesExtinfAttributesAndHeaderEpg() {
        val text = """
            #EXTM3U url-tvg="https://epg.example.invalid/guide.xml,https://epg.example.invalid/backup.xml"
            #EXTINF:-1 tvg-id="news.one" tvg-name="News One" tvg-logo="https://img.example.invalid/n1.png" group-title="新闻",新闻一台
            https://stream.example.invalid/n1/index.m3u8
            #EXTINF:-1 tvg-id='kids' group-title='少儿, 动画',少儿频道, 高清
            #EXTVLCOPT:http-user-agent=TestAgent/1.0
            #EXTVLCOPT:http-referrer=https://ref.example.invalid/
            http://stream.example.invalid/kids.m3u8
        """.trimIndent()
        val result = M3uParser.parse(text)
        assertEquals("https://epg.example.invalid/guide.xml", result.epgUrl)
        assertEquals(2, result.channels.size)
        val first = result.channels[0]
        assertEquals("新闻一台", first.name)
        assertEquals("news.one", first.tvgId)
        assertEquals("News One", first.tvgName)
        assertEquals("https://img.example.invalid/n1.png", first.logo)
        assertEquals("新闻", first.group)
        assertEquals("https://stream.example.invalid/n1/index.m3u8", first.url)
        val second = result.channels[1]
        // 逗号在引号里不算显示名分隔；显示名里可以有逗号。
        assertEquals("少儿, 动画", second.group)
        assertEquals("少儿频道, 高清", second.name)
        assertEquals("TestAgent/1.0", second.userAgent)
        assertEquals("https://ref.example.invalid/", second.referer)
    }

    @Test
    fun usesExtgrpAndFallsBackToTvgNameOrUrl() {
        val text = "#EXTM3U\r\n#EXTINF:-1 tvg-name=\"Only Tvg\",\r\n#EXTGRP:体育\r\nhttps://s.example.invalid/a.m3u8\r\nhttps://s.example.invalid/b/c.ts\r\n"
        val result = M3uParser.parse(text)
        assertEquals(2, result.channels.size)
        assertEquals("Only Tvg", result.channels[0].name)
        assertEquals("体育", result.channels[0].group)
        // 没有 #EXTINF 的地址行：名称取地址最后一段，分组为空（#EXTGRP 只作用于上一条）。
        assertEquals("c.ts", result.channels[1].name)
        assertEquals("", result.channels[1].group)
    }

    @Test
    fun parsesTxtGenreFormat() {
        val text = """
            央视,#genre#
            测试一台,https://s.example.invalid/1.m3u8#https://s.example.invalid/1b.m3u8
            地方,#genre#
            测试二台,http://s.example.invalid/2.flv
            无效行
        """.trimIndent()
        val channels = M3uParser.parse(text).channels
        assertEquals(listOf("测试一台", "测试二台"), channels.map { it.name })
        assertEquals(listOf("央视", "地方"), channels.map { it.group })
        assertEquals("https://s.example.invalid/1.m3u8", channels[0].url)
    }

    @Test
    fun emptyOrGarbageGivesNoChannels() {
        assertTrue(M3uParser.parse("").channels.isEmpty())
        assertTrue(M3uParser.parse("<html>not a playlist</html>").channels.isEmpty())
    }

    @Test
    fun xmltvTimeAndNowNext() {
        val start = XmltvParser.parseTime("20261227010000 +0800")
        val stop = XmltvParser.parseTime("20261227020000 +0800")
        assertEquals(3_600_000L, stop - start)
        val programmes = listOf(EpgProgramme("A", start, stop), EpgProgramme("B", stop, stop + 1_800_000L))
        val nowNext = XmltvParser.nowNext(programmes, start + 60_000L)
        assertEquals("A", nowNext.now?.title)
        assertEquals("B", nowNext.next?.title)
        assertEquals(null, XmltvParser.nowNext(programmes, stop + 3_600_000L).now)
    }
}
