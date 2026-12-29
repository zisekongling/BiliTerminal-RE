package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy.NetworkQuality
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class NetWorkRetryTest {

    private fun fakeResponse(bodyText: String, code: Int = 200): Response {
        val request = Request.Builder().url("https://api.bilibili.com/x/test").build()
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("fixture")
            .body(ResponseBody.create(null, bodyText))
            .build()
    }

    // NetWorkUtil.isDoctypeResponse 会预读 128 字节，测试夹具需保证长度 >= 128
    private fun doctypeBody(): String = "<!doctype html><html><body>" + "x".repeat(128) + "</body></html>"

    @Before
    fun setUp() {
        WeakNetworkMonitor.reset()
        NetWorkUtil.HTTP_TRACE = false
    }

    @After
    fun tearDown() {
        WeakNetworkMonitor.reset()
        NetWorkUtil.HTTP_TRACE = false
    }

    @Test
    fun doctypeRetryUsesConfiguredMaxWithExponentialBackoff() {
        var calls = 0
        val delays = mutableListOf<Long>()
        try {
            NetWorkUtil.executeWithDoctypeRetry(
                5,
                100L,
                NetworkQuality.GOOD,
                {
                    calls++
                    fakeResponse(doctypeBody())
                },
                { delays.add(it) }
            )
            fail("连续 DOCTYPE 应抛出 IOException")
        } catch (_: IOException) {
            // expected
        }
        assertEquals(5, calls)
        assertEquals(listOf(100L, 200L, 400L, 800L), delays)
    }

    @Test
    fun doctypeRetryStopsWhenRecoveredOnLaterAttempt() {
        var calls = 0
        val delays = mutableListOf<Long>()
        val response = NetWorkUtil.executeWithDoctypeRetry(
            5,
            100L,
            NetworkQuality.GOOD,
            {
                calls++
                if (calls <= 2) fakeResponse(doctypeBody()) else fakeResponse("""{"code":0}""")
            },
            { delays.add(it) }
        )
        response.use {
            assertEquals(3, calls)
            assertEquals(listOf(100L, 200L), delays)
            assertEquals("""{"code":0}""", it.body()?.string())
        }
    }

    @Test
    fun doctypeRetryStillRetriesOnSlowQualityWithFloorAndCap() {
        var calls = 0
        val delays = mutableListOf<Long>()
        try {
            NetWorkUtil.executeWithDoctypeRetry(
                5,
                100L,
                NetworkQuality.SLOW,
                {
                    calls++
                    fakeResponse(doctypeBody())
                },
                { delays.add(it) }
            )
            fail("连续 DOCTYPE 应抛出 IOException")
        } catch (_: IOException) {
            // expected
        }
        assertEquals(5, calls)
        assertEquals(listOf(400L, 400L, 400L, 800L), delays)
    }

    @Test
    fun ioTimeoutRetryIsCappedInGoodNetworkAndSingleAttemptInSlowOrOffline() {
        // GOOD：configured=5 仍收敛到 MAX_IO_ATTEMPTS_GOOD=2
        var goodCalls = 0
        val goodDelays = mutableListOf<Long>()
        try {
            NetWorkUtil.executeWithDoctypeRetry(
                5,
                100L,
                NetworkQuality.GOOD,
                {
                    goodCalls++
                    throw SocketTimeoutException("read timed out")
                },
                { goodDelays.add(it) }
            )
            fail("应抛出 SocketTimeoutException")
        } catch (_: SocketTimeoutException) {
            // expected
        }
        assertEquals(WeakNetworkPolicy.MAX_IO_ATTEMPTS_GOOD, goodCalls)
        assertEquals(listOf(100L), goodDelays)

        // SLOW：立即失败，不叠加放大等待
        var slowCalls = 0
        val slowDelays = mutableListOf<Long>()
        try {
            NetWorkUtil.executeWithDoctypeRetry(
                5,
                100L,
                NetworkQuality.SLOW,
                {
                    slowCalls++
                    throw SocketTimeoutException("read timed out")
                },
                { slowDelays.add(it) }
            )
            fail("应抛出 SocketTimeoutException")
        } catch (_: SocketTimeoutException) {
            // expected
        }
        assertEquals(WeakNetworkPolicy.MAX_IO_ATTEMPTS_SLOW, slowCalls)
        assertTrue(slowDelays.isEmpty())

        // OFFLINE：立即失败
        var offlineCalls = 0
        try {
            NetWorkUtil.executeWithDoctypeRetry(
                5,
                100L,
                NetworkQuality.OFFLINE,
                {
                    offlineCalls++
                    throw SocketTimeoutException("offline")
                },
                { fail("OFFLINE 不应 sleep") }
            )
            fail("应抛出 SocketTimeoutException")
        } catch (_: SocketTimeoutException) {
            // expected
        }
        assertEquals(1, offlineCalls)
    }

    @Test
    fun nonRetryableIoExceptionsFailImmediately() {
        val errors = listOf(
            IOException("Canceled"),
            SSLHandshakeException("bad cert"),
            UnknownHostException("no dns"),
            NoRouteToHostException("unreachable")
        )
        for (err in errors) {
            var calls = 0
            try {
                NetWorkUtil.executeWithDoctypeRetry(
                    5,
                    100L,
                    NetworkQuality.GOOD,
                    {
                        calls++
                        throw err
                    },
                    { fail("不可重试异常不应 sleep: ${err.javaClass.simpleName}") }
                )
                fail("应抛出 ${err.javaClass.simpleName}")
            } catch (_: IOException) {
                // expected
            }
            assertEquals("异常 ${err.javaClass.simpleName} 不应重试", 1, calls)
        }
    }

    @Test
    fun ioTimeoutRecoversOnSecondAttemptInGoodNetwork() {
        var calls = 0
        val delays = mutableListOf<Long>()
        val response = NetWorkUtil.executeWithDoctypeRetry(
            5,
            150L,
            NetworkQuality.GOOD,
            {
                calls++
                if (calls == 1) throw SocketTimeoutException("transient")
                fakeResponse("""{"code":0}""")
            },
            { delays.add(it) }
        )
        response.use {
            assertEquals(2, calls)
            assertEquals(listOf(150L), delays)
        }
    }

    @Test
    fun telemetryInterceptorRecordsHttpResponseAndNonCanceledIoFailuresRegardlessOfTraceFlag() {
        val request = Request.Builder().url("https://api.bilibili.com/x/ping").build()

        // HTTP 404 也属于拿到响应（网络可达），不应把质量打成 SLOW
        val okClient = OkHttpClient.Builder()
            .addInterceptor(NetWorkUtil.NetworkTelemetryInterceptor())
            .addInterceptor { fakeResponse("not found", code = 404) }
            .build()
        repeat(3) {
            okClient.newCall(request).execute().close()
        }
        assertEquals(NetworkQuality.GOOD, WeakNetworkMonitor.currentQuality(null))

        // Canceled 异常不应计入失败样本
        val cancelClient = OkHttpClient.Builder()
            .addInterceptor(NetWorkUtil.NetworkTelemetryInterceptor())
            .addInterceptor { throw IOException("Canceled") }
            .build()
        repeat(3) {
            try {
                cancelClient.newCall(request).execute()
                fail("应抛出 Canceled")
            } catch (_: IOException) {
                // expected
            }
        }
        assertEquals(NetworkQuality.GOOD, WeakNetworkMonitor.currentQuality(null))

        // 连续非取消 IO 异常应触发 WeakNetworkMonitor 进入 SLOW
        val failClient = OkHttpClient.Builder()
            .addInterceptor(NetWorkUtil.NetworkTelemetryInterceptor())
            .addInterceptor { throw SocketTimeoutException("timeout") }
            .build()
        repeat(WeakNetworkPolicy.CONSECUTIVE_FAIL_THRESHOLD) {
            try {
                failClient.newCall(request).execute()
                fail("应抛出 SocketTimeoutException")
            } catch (_: IOException) {
                // expected
            }
        }
        assertEquals(NetworkQuality.SLOW, WeakNetworkMonitor.currentQuality(null))
    }
}
