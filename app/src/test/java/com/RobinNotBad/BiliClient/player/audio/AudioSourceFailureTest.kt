package com.RobinNotBad.BiliClient.player.audio

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import org.junit.Assert.assertEquals
import org.junit.Test
import org.json.JSONException

class AudioSourceFailureTest {
    @Test fun credentialsAndPathsNeverBecomeTheDiagnostic() {
        // 所有地址和凭据都是测试占位符；即使带有未知键、换行和无键值，也不需要猜测如何打码。
        val inputs = listOf(
            "https://unit.invalid/signed-path-fixture?future_key=fixture",
            "Cookie: session=fixture\r\nAuthorization: Bearer fixture",
            "/private/test-fixture/track.m4a",
            "fixture-without-any-key".repeat(1_000)
        )
        for (input in inputs) assertEquals("IO", AudioSourceFailure.from(IOException(input)).name)
    }

    @Test fun keepsBoundedCategoriesAndDistinguishesNetworkErrors() {
        val errors = listOf(
            SocketTimeoutException() to "TIMEOUT", UnknownHostException() to "DNS",
            SSLException("fixture") to "TLS", IOException() to "IO",
            JSONException("fixture response") to "RESPONSE", SecurityException() to "ACCESS", IllegalArgumentException() to "INVALID_ARGUMENT",
            IllegalStateException() to "INVALID_STATE", RuntimeException() to "OTHER"
        )
        for ((error, expected) in errors) assertEquals(expected, AudioSourceFailure.from(error).name)
    }

    @Test fun unrecognizedErrorsDoNotEvenReadOrFormatTheirText() {
        val opaque = object : RuntimeException() {
            override val message: String get() = error("不应读取原文")
            override fun toString(): String = error("不应格式化异常")
        }
        assertEquals("OTHER", AudioSourceFailure.from(opaque).name)
    }
}
