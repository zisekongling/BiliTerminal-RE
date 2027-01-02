package com.RobinNotBad.BiliClient.player

import okhttp3.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import com.RobinNotBad.BiliClient.player.DashPlaybackProxy.MuxedStartupResult

class MuxedPreflightTest {
    @get:Rule val directory = TemporaryFolder()
    private val main = "https://a.bilivideo.com/media/a.mp4"
    private val backup = "https://b.bilivideo.com/media/a.mp4"
    private val data = ByteArray(6500) { (it * 7).toByte() }
    private data class Hit(val host: String, val range: String?)
    private val hits = Collections.synchronizedList(mutableListOf<Hit>())

    private fun fixture(vararg urls: String, deny: Boolean = false, tinyUnsupported: Boolean = false,
                        ignoreRange: Boolean = false, first: (() -> Unit)? = null,
                        mainFailure: (() -> IOException)? = null): DashPlaybackProxy {
        val client = OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
            val q = chain.request()
            val range = q.header("Range")
            hits.add(Hit(q.url().host(), range))
            first?.invoke()
            if (q.url().host() == "a.bilivideo.com" && mainFailure != null) throw mainFailure()
            val b = Response.Builder().request(q).protocol(Protocol.HTTP_1_1).message("fixture")
            val req = MediaRange.parse(range)!!
            if (deny && q.url().host() == "a.bilivideo.com") b.code(302)
                .header("Location", "https://foreign.invalid/x").body(ResponseBody.create(null, byteArrayOf())).build()
            else if (tinyUnsupported && req == MediaRange(0, 0))
                b.code(416).body(ResponseBody.create(null, byteArrayOf())).build()
            else if (ignoreRange) b.code(200).body(ResponseBody.create(null, data)).build()
            else {
                val lo = req.start.toInt()
                val hi = minOf(req.end ?: data.lastIndex.toLong(), data.lastIndex.toLong()).toInt()
                b.code(206).header("Content-Range", "bytes $lo-$hi/${data.size}")
                    .body(ResponseBody.create(null, data.copyOfRange(lo,hi+1))).build()
            }
        }.build()
        return DashPlaybackProxy(urls.toList(), emptyList(), 0, null, muxed=true, client=client,
            cacheDir=directory.newFolder())
    }
    private fun read(url: String, range: String? = null): ByteArray {
        val con = URL(url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        con.connectTimeout = 4000
        con.readTimeout = 6000
        try {
            range?.let { con.setRequestProperty("Range", it) }
            assertTrue(con.responseCode in 200..299)
            return con.inputStream.use { it.readBytes() }
        } finally { con.disconnect() }
    }
    @Test fun blockedOriginIsKnownBeforeAnyNativeConsumerAndDoesNotFollowLocation() {
        fixture(main,deny=true).use { proxy ->
            assertEquals(MuxedStartupResult.REJECTED, proxy.prepareMuxedStartup())
            assertTrue(proxy.muxedRedirectRejected)
            assertEquals(listOf(Hit("a.bilivideo.com","bytes=0-0")),hits.toList())
            // Duplicate preparation on the exact same session may not issue another request.
            assertEquals(MuxedStartupResult.REJECTED, proxy.prepareMuxedStartup())
            assertEquals(1,hits.size)
        }
    }
    @Test fun handshakeFailureIsNotLegacyDirectUnavailability() {
        fixture(main, mainFailure = { SSLHandshakeException("synthetic TLS handshake") }).use { relay ->
            val verdict = relay.prepareMuxedStartup()
            assertEquals(MuxedStartupResult.TLS_FAILED, verdict)
            assertFalse(verdict.allowsDirectFallback)
            assertTrue(relay.muxedTlsFailed)
            assertFalse(relay.muxedRedirectRejected)
            assertFalse(relay.canFallbackMuxedDirect)
            assertEquals(MuxedStartupResult.TLS_FAILED, relay.prepareMuxedStartup())
            assertEquals(listOf(Hit("a.bilivideo.com","bytes=0-0")), hits.toList())
        }
    }

    @Test fun tlsFailedPrimaryStillAllowsSafeSequentialBackupWithoutNativeDirect() {
        fixture(main,backup,mainFailure={ SSLHandshakeException("synthetic TLS") }).use { relay ->
            assertEquals(MuxedStartupResult.READY, relay.prepareMuxedStartup())
            assertFalse(relay.canFallbackMuxedDirect)
            assertArrayEquals(data,read(relay.url()))
            assertEquals(1,hits.count { it.host == "a.bilivideo.com" })
            assertEquals(1,hits.count { it.host == "b.bilivideo.com" && it.range == "bytes=0-0" })
        }
    }

    @Test fun wrappedTlsProtocolFailureRetainsTypedVerdict() {
        fixture(main, mainFailure = { IOException("wrapped", SSLException("synthetic TLS protocol")) }).use { relay ->
            assertEquals(MuxedStartupResult.TLS_FAILED,relay.prepareMuxedStartup())
            assertFalse(relay.canFallbackMuxedDirect)
        }
    }

    @Test fun unrelatedTimeoutRetainsLegacyDirectOption() {
        fixture(main, mainFailure = { SocketTimeoutException("synthetic non TLS timeout") }).use { relay ->
            val verdict = relay.prepareMuxedStartup()
            assertEquals(MuxedStartupResult.UNAVAILABLE,verdict)
            assertTrue(verdict.allowsDirectFallback)
            assertTrue(relay.canFallbackMuxedDirect)
            assertFalse(relay.muxedTlsFailed)
        }
    }

    @Test fun cancellationDuringHandshakeDoesNotBecomeTlsFailureOrStartDirect() {
        val entered=CountDownLatch(1)
        val release=CountDownLatch(1)
        val thread=Executors.newSingleThreadExecutor()
        val old=fixture(main,first={entered.countDown(); check(release.await(5,TimeUnit.SECONDS))},
            mainFailure={SSLHandshakeException("cancellation after close")})
        try {
            val pending=thread.submit<MuxedStartupResult> { old.prepareMuxedStartup() }
            assertTrue(entered.await(5,TimeUnit.SECONDS))
            old.close()
            release.countDown()
            val verdict=pending.get(6,TimeUnit.SECONDS)
            assertEquals(MuxedStartupResult.CANCELLED,verdict)
            assertFalse(verdict.allowsDirectFallback)
            assertFalse(old.muxedTlsFailed)
        } finally { release.countDown(); old.close(); thread.shutdownNow() }
    }

    @Test fun tlsAndRejectedOriginsDoNotBecomeLegacyDirectAndNoThirdProbe() {
        val client = OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
            val q=chain.request()
            hits.add(Hit(q.url().host(),q.header("Range")))
            if(q.url().host()=="a.bilivideo.com") throw SSLHandshakeException("synthetic TLS")
            Response.Builder().request(q).protocol(Protocol.HTTP_1_1).message("fixture")
                .code(302).header("Location","https://foreign.invalid/never")
                .body(ResponseBody.create(null, byteArrayOf())).build()
        }.build()
        DashPlaybackProxy(listOf(main,backup),emptyList(),0,null,muxed=true,client=client,
            cacheDir=directory.newFolder()).use { relay ->
            val verdict=relay.prepareMuxedStartup()
            assertEquals(MuxedStartupResult.REJECTED,verdict)
            assertFalse(verdict.allowsDirectFallback)
            assertTrue(relay.muxedTlsFailed)
            assertTrue(relay.muxedRedirectRejected)
            assertEquals(listOf(Hit("a.bilivideo.com","bytes=0-0"),Hit("b.bilivideo.com","bytes=0-0")), hits.toList())
        }
    }

    @Test fun healthyLengthProbeIsNotRepeatedByNativePlaybackOrSeek() {
        fixture(main).use { proxy ->
            assertEquals(MuxedStartupResult.READY,proxy.prepareMuxedStartup())
            assertEquals(listOf(Hit("a.bilivideo.com","bytes=0-0")),hits.toList())
            assertEquals(MuxedStartupResult.READY,proxy.prepareMuxedStartup())
            assertArrayEquals(data,read(proxy.url()))
            assertArrayEquals(data.copyOfRange(300,565),read(proxy.url(),"bytes=300-564"))
            assertEquals(1,hits.count { it.range == "bytes=0-0" })
        }
    }
    @Test fun healthyBackupIsRetainedAsTheChosenRepresentationAfterRejectedPrimary() {
        fixture(main,backup,deny=true).use { proxy ->
            assertEquals(MuxedStartupResult.READY,proxy.prepareMuxedStartup())
            assertTrue(proxy.muxedRedirectRejected)
            assertArrayEquals(data,read(proxy.url()))
            assertArrayEquals(data.copyOfRange(110,800),read(proxy.url(),"bytes=110-799"))
            assertEquals(1,hits.count { it.host == "a.bilivideo.com" })
            assertEquals(1,hits.count { it.host == "b.bilivideo.com" && it.range=="bytes=0-0" })
        }
    }
    @Test fun tinyRangeFallbackDoesNotReprobeAnAlreadyRejectedOrigin() {
        fixture(main,backup,deny=true,tinyUnsupported=true).use { proxy ->
            assertEquals(MuxedStartupResult.READY,proxy.prepareMuxedStartup())
            assertArrayEquals(data,read(proxy.url()))
            assertEquals(1,hits.count { it.host=="a.bilivideo.com" })
            assertEquals(2,hits.count { it.host=="b.bilivideo.com" })
        }
    }
    @Test fun fullBodyReplyToTinyRangeIsTransferredNotRequestedTwice() {
        fixture(main,ignoreRange=true).use { proxy ->
            assertEquals(MuxedStartupResult.READY,proxy.prepareMuxedStartup())
            assertArrayEquals(data,read(proxy.url()))
            assertEquals(1,hits.size)
        }
    }
    @Test fun unsupportedTinyRangeReusesTheVerifiedBoundedResponse() {
        fixture(main,tinyUnsupported=true).use { proxy ->
            assertEquals(MuxedStartupResult.READY,proxy.prepareMuxedStartup())
            assertEquals(2,hits.size)
            assertArrayEquals(data,read(proxy.url()))
            assertEquals(2,hits.size)
            assertArrayEquals(data.copyOfRange(500,2500),read(proxy.url(),"bytes=500-2499"))
            assertEquals(1,hits.count { it.range=="bytes=0-0" })
        }
    }
    @Test fun firstClientSeekDoesNotConsumeWrongOffsetFromRetainedResponse() {
        fixture(main,tinyUnsupported=true).use { proxy ->
            assertEquals(MuxedStartupResult.READY,proxy.prepareMuxedStartup())
            assertArrayEquals(data.copyOfRange(2345,2500),read(proxy.url(),"bytes=2345-2499"))
            assertArrayEquals(data,read(proxy.url()))
            assertEquals(1,hits.count { it.range=="bytes=0-0" })
        }
    }
    @Test fun cancelledProbeCannotPublishItsLateSuccessIntoReplacement() {
        val entered=CountDownLatch(1)
        val release=CountDownLatch(1)
        val thread=Executors.newSingleThreadExecutor()
        val old=fixture(main,first={entered.countDown(); check(release.await(5,TimeUnit.SECONDS))})
        try {
            val pending=thread.submit<MuxedStartupResult> { old.prepareMuxedStartup() }
            assertTrue(entered.await(5,TimeUnit.SECONDS))
            old.close()
            release.countDown()
            assertEquals(MuxedStartupResult.CANCELLED,pending.get(6,TimeUnit.SECONDS))
            fixture(backup).use { fresh ->
                assertEquals(MuxedStartupResult.READY,fresh.prepareMuxedStartup())
                assertArrayEquals(data,read(fresh.url()))
                assertEquals(1,hits.count { it.host=="a.bilivideo.com" })
            }
        } finally { release.countDown(); old.close(); thread.shutdownNow() }
    }
    @Test fun exhaustedRejectedGateBudgetCannotEnterGenericRetryAgain() {
        assertTrue(PlayerErrorPolicy.shouldAutoRetry(true,0))
        assertTrue(PlayerErrorPolicy.shouldAutoRetry(true,1,false))
        assertFalse(PlayerErrorPolicy.shouldAutoRetry(true,0,true))
        assertFalse(PlayerErrorPolicy.shouldAutoRetry(true,1,true))
        assertFalse(PlayerErrorPolicy.shouldAutoRetry(false,0,false))
        assertFalse(PlayerErrorPolicy.shouldAutoRetry(true,2,false))
    }

    @Test fun rejectedBeforeNativeCanDowngradeOnlyAfterExactQualityRecoveryBudget() {
        fun allowed(after: Boolean, used: Int = 0, source: Boolean = true) =
            PlayerErrorPolicy.shouldAutoSwitchQuality(1,-13,true,false,false,used,after,source)
        assertFalse(allowed(false))
        assertTrue(allowed(true))
        assertFalse(allowed(true,2))
        assertFalse(allowed(true,source=false))
        assertFalse(PlayerErrorPolicy.shouldAutoSwitchQuality(1,-1004,true,false,false,0,true,true))
    }
}
