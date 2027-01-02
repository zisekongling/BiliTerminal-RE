package com.RobinNotBad.BiliClient.player

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import javax.net.ssl.SSLHandshakeException
import java.util.concurrent.atomic.AtomicInteger

class MuxedTlsVerdictNegativeControlTest {
    @get:Rule val dir = TemporaryFolder()
    @Test fun realRelayTlsFailureHasItsOwnGateVerdictBeforeNative() {
        val calls = AtomicInteger()
        val client = OkHttpClient.Builder().followRedirects(false).addInterceptor {
            calls.incrementAndGet()
            throw SSLHandshakeException("controlled handshake failure")
        }.build()
        DashPlaybackProxy(listOf("https://a.bilivideo.com/x.mp4"),emptyList(),0,null,
            muxed=true,client=client,cacheDir=dir.newFolder()).use { relay ->
            val result = relay.prepareMuxedStartup()
            assertEquals(1,calls.get())
            assertEquals("TLS_FAILED",result.name)
        }
    }
}
