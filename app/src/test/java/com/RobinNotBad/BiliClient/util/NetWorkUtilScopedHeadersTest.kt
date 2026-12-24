package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Test

class NetWorkUtilScopedHeadersTest {

    @Test
    fun webHeadersWithCookies_replacesCookieWithoutMutatingGlobalList() {
        val original = ArrayList(NetWorkUtil.webHeaders)
        val overridden = NetWorkUtil.webHeadersWithCookies("SESSDATA=sub; DedeUserID=200")

        assertNotSame(NetWorkUtil.webHeaders, overridden)
        assertEquals(original, NetWorkUtil.webHeaders)
        val cookieIdx = overridden.indexOfFirst { it.equals("Cookie", ignoreCase = true) }
        assertEquals("SESSDATA=sub; DedeUserID=200", overridden[cookieIdx + 1])
    }

    @Test
    fun headersWithCookies_replacesCookieAndBuvidWithoutMutatingBase() {
        val base = arrayListOf(
            "User-Agent", "TestUA",
            "Cookie", "SESSDATA=main; buvid3=MAIN_BUVID",
            "Buvid", "MAIN_BUVID",
        )
        val updated = NetWorkUtil.headersWithCookies(base, "SESSDATA=sub; buvid3=SUB_BUVID")

        assertEquals("SESSDATA=main; buvid3=MAIN_BUVID", base[3])
        assertEquals("MAIN_BUVID", base[5])
        assertEquals("SESSDATA=sub; buvid3=SUB_BUVID", updated[3])
        assertEquals("SUB_BUVID", updated[5])
    }
}
