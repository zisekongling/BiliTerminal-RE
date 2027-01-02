package com.RobinNotBad.BiliClient.player

import okhttp3.*
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import org.junit.Assert.*
import org.junit.Test

class CdnPlaybackEvidenceTest {
    private val a = HttpUrl.parse("https://meter-a.bilivideo.com/a.mp4")!!
    private val b = HttpUrl.parse("https://meter-b.bilivideo.com/b.mp4")!!
    private fun scope(name: String): String = name.also { PlaybackCdnHistory.activate(it) }
    private fun prefer(profile: String, first: HttpUrl, second: HttpUrl) =
        PlaybackCdnHistory.order(listOf(first, second), profile).first()
    @Test fun directAcceptedBytesImproveNextSessionNotBeforeClose() {
        val profile = scope("direct")
        val e = CdnPlaybackEvidence(profile)
        e.accepted(a,0,65536,140_000_000L,20,false,1)
        assertEquals(b,prefer(profile,b,a))
        e.seal()
        assertEquals(a,prefer(profile,b,a))
    }
    @Test fun unconsumedDiskPrefetchNeverEarnsSelection() {
        val profile = scope("prefetched")
        CdnPlaybackEvidence(profile).apply {
            accepted(a,0,524288,30_000_000L,5,true,1)
            seal()
        }
        assertEquals(b,prefer(profile,b,a))
    }
    @Test fun actualConsumedRangeMakesCacheEvidenceEligible() {
        val profile = scope("consumed")
        CdnPlaybackEvidence(profile).apply {
            accepted(a,0,524288,700_000_000L,5,true,1)
            deliveredFromCache(1,128000,196000)
            seal()
        }
        assertEquals(a,prefer(profile,b,a))
    }
    @Test fun duplicateCacheHitAndOldSeekCannotInflateTinyActualPayload() {
        val profile = scope("seek")
        CdnPlaybackEvidence(profile).apply {
            accepted(a,0,524288,300_000_000L,5,true,1)
            repeat(8) { deliveredFromCache(1,0,4096) }
            deliveredFromCache(2,0,300000)
            seal()
        }
        assertEquals(b,prefer(profile,b,a))
    }
    @Test fun unknownOriginsNeverEarnScoreOrPenalty() {
        val profile = scope("unknown")
        CdnPlaybackEvidence(profile, eligible = { it == a }).apply {
            accepted(b,0,262144,100_000_000L,5,false,1)
            failed(b)
            seal()
        }
        assertEquals(a,prefer(profile,a,b))
        assertEquals(b,prefer(profile,b,a))
    }
    @Test fun disabledHistoryAllocatesNoMeterAndKeepsImmutableRankListAcrossRealRange() {
        val profile = scope("disabled-meters")
        PlaybackCdnHistory.begin(profile,b).accepted(65536,120L,10L)
        val bytes = ByteArray(65536) { (it * 7).toByte() }
        val hosts = java.util.concurrent.CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
            val req = chain.request()
            hosts.add(req.url().host())
            val range = MediaRange.parse(req.header("Range"))!!
            val lo = range.start.toInt()
            val hi = minOf(range.end ?: bytes.lastIndex.toLong(), bytes.lastIndex.toLong()).toInt()
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(206).message("fixture")
                .header("Content-Range", "bytes $lo-$hi/${bytes.size}")
                .body(ResponseBody.create(null,bytes.copyOfRange(lo,hi+1))).build()
        }.build()
        DashPlaybackProxy(listOf(a.toString(),b.toString()),emptyList(),0,null,client=client,
            historyProfile=profile,preferHistoricalCdn=false).use { proxy ->
            val video = proxy.javaClass.getDeclaredField("video").apply { isAccessible = true }.get(proxy)
            assertNull(video.javaClass.getDeclaredField("evidence").apply { isAccessible = true }.get(video))
            val order = video.javaClass.getDeclaredMethod("ordered").apply { isAccessible = true }
            val cold = order.invoke(video)
            val c = URL(proxy.url().substringBeforeLast('/')+"/video.mp4").openConnection(Proxy.NO_PROXY) as HttpURLConnection
            c.connectTimeout=4000;c.readTimeout=5000
            c.setRequestProperty("Range","bytes=0-${bytes.lastIndex}")
            try { assertEquals(206,c.responseCode);assertArrayEquals(bytes,c.inputStream.use{it.readBytes()}) }
            finally { c.disconnect() }
            assertSame(cold,order.invoke(video))
            assertEquals(listOf(a.host()),hosts.toList())
        }
        assertEquals(b,prefer(profile,a,b))
    }
    @Test fun lateOutcomesDoNotRecreateHistoryAcrossProfileSwitch() {
        val old = scope("old")
        val e = CdnPlaybackEvidence(old)
        e.accepted(a,0,65536,140_000_000L,20,false,1)
        val fresh = scope("fresh")
        e.failed(b)
        e.seal()
        assertEquals(b,prefer(fresh,b,a))
        assertEquals(a,prefer(fresh,a,b))
    }
}
