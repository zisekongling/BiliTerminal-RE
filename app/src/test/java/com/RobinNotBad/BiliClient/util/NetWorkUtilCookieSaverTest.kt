package com.RobinNotBad.BiliClient.util

import okhttp3.Interceptor
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [NetWorkUtil.withoutCookieSavers] 的单测（审查报告 H2）。
 *
 * 隔离客户端服务的是「别的账号 / 未登录 / 隐私模式」的请求，它们的 Set-Cookie 绝不能写回
 * 当前账号。这里钉住的是：凡是标了 [NetWorkUtil.CookieSaver] 的拦截器都要被剔掉，
 * 其余（跟跳、追踪）必须原样保留且顺序不变。
 */
class NetWorkUtilCookieSaverTest {

    /** 假装是 CookieSaveInterceptor：会写回 Cookie。 */
    private class SavingCookie : NetWorkUtil.CookieSaver, Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response = chain.proceed(chain.request())
    }

    /** 不碰 Cookie 的普通拦截器（对应真实的重定向 / 追踪拦截器）。 */
    private class Plain : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response = chain.proceed(chain.request())
    }

    @Test
    fun `剔掉写 Cookie 的拦截器其余保住顺序`() {
        val first = Plain()
        val saving = SavingCookie()
        val second = Plain()

        val kept = NetWorkUtil.withoutCookieSavers(listOf(first, saving, second))

        assertEquals(2, kept.size)
        assertSame(first, kept[0])
        assertSame(second, kept[1])
    }

    @Test
    fun `没有写 Cookie 的拦截器时原样保留`() {
        val only = Plain()
        val kept = NetWorkUtil.withoutCookieSavers(listOf(only))
        assertEquals(1, kept.size)
        assertSame(only, kept[0])
    }

    @Test
    fun `空列表与空值都返回空列表`() {
        assertTrue(NetWorkUtil.withoutCookieSavers(emptyList()).isEmpty())
        assertTrue(NetWorkUtil.withoutCookieSavers(null).isEmpty())
    }

    @Test
    fun `不修改传入的列表`() {
        val input = mutableListOf<Interceptor>(SavingCookie(), Plain())
        NetWorkUtil.withoutCookieSavers(input)
        assertEquals(2, input.size)
    }
}
