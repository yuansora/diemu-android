package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class D20ImageHotlinkTest {
    @Test fun doubanImagesGetReferer() {
        assertEquals("https://movie.douban.com/", ImageHotlink.headersFor("img9.doubanio.com")["Referer"])
        assertEquals("https://movie.douban.com/", ImageHotlink.headersFor("IMG3.DOUBANIO.COM")["Referer"])
    }

    @Test fun otherHostsUntouched() {
        assertTrue(ImageHotlink.headersFor("lain.bgm.tv").isEmpty())
        assertTrue(ImageHotlink.headersFor("static.tvmaze.com").isEmpty())
        assertTrue(ImageHotlink.headersFor("notdoubanio.com.evil").isEmpty())
    }
}
