package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WebView 兼容判定的纯逻辑单测（反馈 #522、#1010）。
 *
 * 锁住四件事：UA 里 Chrome 主版本能解析；本反馈设备这类
 * 「Android 8.1 + 32 位 + 老 WebView」必须判风险并改走系统浏览器；
 * 低内存设备（1GB 手表、低 memoryClass）不因 64 位被放过（#1010）；
 * 新设备 / 64 位新内核新堆预算不能被误伤。
 */
class WebViewCompatPolicyTest {

    private fun profile(
        sdkInt: Int = 27,
        is64Bit: Boolean = false,
        lowRam: Boolean = false,
        webViewPackageMissing: Boolean = false,
        chromeMajor: Int = 61,
        webViewVersion: String = "",
        memoryClassMb: Int = 0,
    ) = WebViewCompatPolicy.Profile(
        sdkInt = sdkInt,
        is64Bit = is64Bit,
        lowRam = lowRam,
        webViewPackageMissing = webViewPackageMissing,
        chromeMajor = chromeMajor,
        webViewVersion = webViewVersion,
        memoryClassMb = memoryClassMb,
    )

    @Test
    fun `UA 能解析 Chrome 主版本`() {
        val ua = "Mozilla/5.0 (Linux; Android 8.1; EWD12C Build/OPM1.171019) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Version/4.0 Chrome/61.0.3163.98 Mobile Safari/537.36"
        assertEquals(61, WebViewCompatPolicy.chromeMajor(ua))
        assertEquals(120, WebViewCompatPolicy.chromeMajor("Mozilla/5.0 Chrome/120.0.6099.230 Mobile Safari/537.36"))
        assertEquals(83, WebViewCompatPolicy.chromeMajor("Chrome/83.0.4103.106"))
    }

    @Test
    fun `UA 缺失或没有 Chrome 版本时按 0 处理`() {
        assertEquals(0, WebViewCompatPolicy.chromeMajor(null))
        assertEquals(0, WebViewCompatPolicy.chromeMajor(""))
        assertEquals(0, WebViewCompatPolicy.chromeMajor("Mozilla/5.0 Mobile Safari/537.36"))
        assertEquals(0, WebViewCompatPolicy.chromeMajor("Chrome/abc"))
    }

    @Test
    fun `反馈 522 设备 8_1 32 位老内核应走外部浏览器`() {
        assertTrue(
            WebViewCompatPolicy.shouldPreferExternalBrowser(
                profile(sdkInt = 27, is64Bit = false, chromeMajor = 61, webViewVersion = "61.0.3163.98")
            )
        )
    }

    @Test
    fun `8_1 的 32 位设备即使内核较新也走外部浏览器`() {
        assertTrue(
            WebViewCompatPolicy.shouldPreferExternalBrowser(
                profile(sdkInt = 27, is64Bit = false, chromeMajor = 120)
            )
        )
    }

    @Test
    fun `8_1 的 64 位新内核设备仍可用内置 WebView`() {
        assertFalse(
            WebViewCompatPolicy.shouldPreferExternalBrowser(
                profile(sdkInt = 27, is64Bit = true, chromeMajor = 120)
            )
        )
    }

    @Test
    fun `已确认 Chrome 内核低于 83 基线时走外部浏览器`() {
        assertTrue(
            WebViewCompatPolicy.shouldPreferExternalBrowser(
                profile(sdkInt = 34, is64Bit = true, chromeMajor = 82)
            )
        )
        assertFalse(
            WebViewCompatPolicy.shouldPreferExternalBrowser(
                profile(sdkInt = 34, is64Bit = true, chromeMajor = 83)
            )
        )
    }

    @Test
    fun `API 26 以下没有渲染进程兜底一律走外部浏览器`() {
        assertTrue(
            WebViewCompatPolicy.shouldPreferExternalBrowser(
                profile(sdkInt = 25, is64Bit = true, chromeMajor = 120)
            )
        )
        assertTrue(
            WebViewCompatPolicy.shouldPreferExternalBrowser(
                profile(sdkInt = 19, is64Bit = false, chromeMajor = 120)
            )
        )
    }

    @Test
    fun `API 26 及以上拿不到 WebView 包时走外部浏览器`() {
        assertTrue(
            WebViewCompatPolicy.shouldPreferExternalBrowser(
                profile(sdkInt = 34, is64Bit = true, chromeMajor = 120, webViewPackageMissing = true)
            )
        )
    }

    @Test
    fun `低内存 32 位设备走外部浏览器`() {
        assertTrue(
            WebViewCompatPolicy.shouldPreferExternalBrowser(
                profile(sdkInt = 30, is64Bit = false, lowRam = true, chromeMajor = 120)
            )
        )
    }

    @Test
    fun `反馈 1010 低内存 64 位 1GB 手表也应走外部浏览器`() {
        // OPPO Watch 3 Pro（OWW211）：1GB RAM / SDK 30 / 骁龙 W5 支持 64 位——
        // 旧规则 lowRam && !is64Bit 会因 64 位放行，重 H5 游戏页照样卡死。
        assertTrue(
            WebViewCompatPolicy.shouldPreferExternalBrowser(
                profile(sdkInt = 30, is64Bit = true, lowRam = true, chromeMajor = 120)
            )
        )
    }

    @Test
    fun `堆预算低于 128MB 走外部浏览器`() {
        // isLowRamDevice 未置位的 ROM，用 memoryClass 兜底（1GB 手表通常 64~96）。
        assertTrue(
            WebViewCompatPolicy.shouldPreferExternalBrowser(
                profile(sdkInt = 30, is64Bit = true, lowRam = false, chromeMajor = 120, memoryClassMb = 96)
            )
        )
        assertTrue(
            WebViewCompatPolicy.shouldPreferExternalBrowser(
                profile(sdkInt = 34, is64Bit = true, chromeMajor = 120, memoryClassMb = 127)
            )
        )
    }

    @Test
    fun `memoryClass 采不到为 0 时不参与判定`() {
        assertFalse(
            WebViewCompatPolicy.shouldPreferExternalBrowser(
                profile(sdkInt = 34, is64Bit = true, chromeMajor = 120, memoryClassMb = 0)
            )
        )
    }

    @Test
    fun `堆预算充足的 64 位新设备不误伤`() {
        assertFalse(
            WebViewCompatPolicy.shouldPreferExternalBrowser(
                profile(sdkInt = 34, is64Bit = true, chromeMajor = 120, memoryClassMb = 192)
            )
        )
    }

    @Test
    fun `64 位新系统新内核设备不误伤`() {
        assertFalse(
            WebViewCompatPolicy.shouldPreferExternalBrowser(
                profile(sdkInt = 34, is64Bit = true, lowRam = false, chromeMajor = 120)
            )
        )
    }

    @Test
    fun `从 WebView versionName 解析主版本号`() {
        assertEquals(61, WebViewCompatPolicy.chromeMajorFromVersion("61.0.3163.98"))
        assertEquals(120, WebViewCompatPolicy.chromeMajorFromVersion(" 120.0.6099.230 "))
        assertEquals(0, WebViewCompatPolicy.chromeMajorFromVersion(null))
        assertEquals(0, WebViewCompatPolicy.chromeMajorFromVersion(""))
        assertEquals(0, WebViewCompatPolicy.chromeMajorFromVersion("unknown"))
    }

    @Test
    fun `日志 URL 脱敏剥离 query 与 fragment`() {
        assertEquals(
            "https://passport.bilibili.com/login",
            WebViewCompatPolicy.sanitizeUrlForLog("https://passport.bilibili.com/login?token=secret&foo=bar#frag")
        )
        assertEquals(
            "https://www.bilibili.com/toy/demo/",
            WebViewCompatPolicy.sanitizeUrlForLog("https://www.bilibili.com/toy/demo/#hash")
        )
        assertEquals(
            "https://www.bilibili.com/toy/demo/",
            WebViewCompatPolicy.sanitizeUrlForLog("https://www.bilibili.com/toy/demo/")
        )
        assertEquals("(null)", WebViewCompatPolicy.sanitizeUrlForLog(null))
        assertEquals("(null)", WebViewCompatPolicy.sanitizeUrlForLog("   "))
    }
}
