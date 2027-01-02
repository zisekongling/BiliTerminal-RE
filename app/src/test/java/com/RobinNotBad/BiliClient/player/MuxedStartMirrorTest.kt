package com.RobinNotBad.BiliClient.player

import okhttp3.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.Collections
import java.util.concurrent.TimeUnit

class MuxedStartMirrorTest {
    @get:Rule val dir = TemporaryFolder()
    private val primary = "https://a.bilivideo.com/asset/vid.mp4?sign=primary"
    private val backup = "https://b.bilivideo.com/asset/vid.mp4?sign=backup"
    private val original = ByteArray(32513) { (it * 5 + 12).toByte() }

    @Test fun refreshedOriginCannotReplaceRejectedRedirectWithNewUntrustedStart() {
        assertNotNull(trustedMuxedEndpoint("https://a.bilivideo.com/stream?fresh=x"))
        assertNull(trustedMuxedEndpoint("https://foreign.example/stream?fresh=x"))
        assertNull(trustedMuxedEndpoint("https://a.bilivideo.com.foreign.example/stream"))
        assertNull(trustedMuxedEndpoint("https://user@a.bilivideo.com/stream"))
        assertNull(trustedMuxedEndpoint("https://a.bilivideo.com:80/stream"))
        assertNull(trustedMuxedEndpoint("http://a.bilivideo.com:443/stream"))
        assertNull(trustedMuxedEndpoint("https://a.bilivideo.com/stream#fragment"))
    }

    @Test fun scopeIsSameRequestedMp4AndSameResponseOnly() {
        assertEquals(listOf(primary,backup), muxedPlaybackMirrors(primary, listOf(primary, backup, backup)))
        assertEquals(listOf(backup), muxedPlaybackMirrors(backup, listOf(primary,backup)))
        val foreign = listOf(primary, primary.replace("asset","old"), backup.replace("vid.mp4","other.mp4"),
            backup.replace("b.bilivideo.com","example.org"), backup.replace("b.bilivideo.com","user@b.bilivideo.com"),
            backup.replace("b.bilivideo.com","b.bilivideo.com:8080"))
        assertEquals(listOf(primary), muxedPlaybackMirrors(primary, foreign))
    }

    private fun runCase(badPrimary: Boolean, onlyAfterProbe: Boolean = false, rejectTiny: Boolean = false, noBackup: Boolean = false, block: (String,List<String>)->Unit) {
        val seen = Collections.synchronizedList(mutableListOf<String>())
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val q = chain.request()
            val host = q.url().host()
            seen.add(host)
            val r = MediaRange.parse(q.header("Range"))!!
            val lo = r.start.toInt()
            val hi = minOf(r.end ?: original.lastIndex.toLong(), original.lastIndex.toLong()).toInt()
            val denied = badPrimary && host == "a.bilivideo.com" && (!onlyAfterProbe || r != MediaRange(0, 0))
            val tinyRejected = rejectTiny && r == MediaRange(0,0)
            Response.Builder().request(q).protocol(Protocol.HTTP_1_1)
                .code(if (tinyRejected) 416 else if (denied) 403 else 206).message("fixture")
                .header("Content-Range", "bytes $lo-$hi/${original.size}")
                .body(ResponseBody.create(null, if (denied) byteArrayOf() else original.copyOfRange(lo, hi+1))).build()
        }.build()
        val sources = muxedPlaybackMirrors(primary, if (rejectTiny || noBackup) listOf(primary) else listOf(primary,backup))
        DashPlaybackProxy(sources, emptyList(), 0L, null, muxed = true, client = client, cacheDir = dir.root).use {
            block(it.url(), seen)
        }
    }
    private fun fetch(url:String, range: String?=null): Pair<Int,ByteArray> {
        val con=URL(url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        con.connectTimeout=3000
        con.readTimeout=6000
        try {
            range?.let { con.setRequestProperty("Range",it) }
            val status=con.responseCode
            return status to if (status in 200..299) con.inputStream.use { it.readBytes() } else ByteArray(0)
        } finally { con.disconnect() }
    }
    @Test fun permittedHttpsMirrorRedirectStillPlaysWithoutRestrictingOtherSessions() {
        val seen = Collections.synchronizedList(mutableListOf<String>())
        val client=OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
            val q=chain.request()
            seen.add(q.url().host())
            val out=Response.Builder().request(q).protocol(Protocol.HTTP_1_1).message("fixture")
            if (q.url().host()=="a.bilivideo.com") {
                out.code(302).header("Location",backup).body(ResponseBody.create(null,byteArrayOf())).build()
            } else {
                val r=MediaRange.parse(q.header("Range"))!!
                val lo=r.start.toInt()
                val hi=minOf(r.end ?: original.lastIndex.toLong(),original.lastIndex.toLong()).toInt()
                out.code(206).header("Content-Range","bytes $lo-$hi/${original.size}")
                    .body(ResponseBody.create(null,original.copyOfRange(lo,hi+1))).build()
            }
        }.build()
        DashPlaybackProxy(listOf(primary),emptyList(),0,null,muxed=true,client=client,cacheDir=dir.root).use { proxy ->
            assertArrayEquals(original,fetch(proxy.url()).second)
            val seek=fetch(proxy.url(),"bytes=6543-6789")
            assertEquals(206,seek.first)
            assertArrayEquals(original.copyOfRange(6543,6790),seek.second)
            assertEquals(setOf("a.bilivideo.com","b.bilivideo.com"),seen.toSet())
            assertFalse(proxy.muxedRedirectRejected)
        }
    }
    @Test fun foreignRedirectIsNeverFollowedAndDisablesNativeRetry() {
        val seen = mutableListOf<String>()
        val client = OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
            val q = chain.request()
            seen.add(q.url().host())
            Response.Builder().request(q).protocol(Protocol.HTTP_1_1).code(302).message("redirect")
                .header("Location", "https://external.example/asset/vid.mp4")
                .body(ResponseBody.create(null, byteArrayOf())).build()
        }.build()
        DashPlaybackProxy(listOf(primary), emptyList(), 0, null, muxed=true, client=client, cacheDir=dir.root).use { proxy ->
            assertEquals(502,fetch(proxy.url()).first)
            assertEquals(listOf("a.bilivideo.com"),seen)
            assertTrue(proxy.muxedRedirectRejected)
        }
    }
    @Test fun singleDeniedOriginDoesNotMultiplyFailedRequests()=runCase(true, noBackup=true) { url,seen ->
        assertEquals(502, fetch(url).first)
        assertEquals(listOf("a.bilivideo.com"),seen.toList())
    }
    @Test fun singleOriginRefusingOneByteProbeStillPlaysItsRealFirstRange()=runCase(false, rejectTiny = true) { url, seen ->
        val response=fetch(url)
        assertEquals(200, response.first)
        assertArrayEquals(original, response.second)
        val seek=fetch(url, "bytes=7722-8049")
        assertEquals(206, seek.first)
        assertArrayEquals(original.copyOfRange(7722,8050),seek.second)
        assertEquals(setOf("a.bilivideo.com"),seen.toSet())
    }
    @Test fun healthyPrimaryDoesNotContactStandbyForPlaybackOrSeek()=runCase(false) { url, seen ->
        assertArrayEquals(original, fetch(url).second)
        assertArrayEquals(original.copyOfRange(455,834),fetch(url,"bytes=455-833").second)
        assertTrue(seen.isNotEmpty())
        assertEquals(setOf("a.bilivideo.com"),seen.toSet())
    }
    @Test fun oneByteProbeDoesNotPreventFailoverBeforeFirstActualMediaRead()=runCase(true, true) { url, seen ->
        assertArrayEquals(original, fetch(url).second)
        assertArrayEquals(original.copyOfRange(8189,9217),fetch(url,"bytes=8189-9216").second)
        assertEquals("a.bilivideo.com",seen.first())
        assertTrue(seen.dropWhile { it=="a.bilivideo.com" }.let { it.isNotEmpty() && it.all { h-> h=="b.bilivideo.com" } })
    }
    @Test fun deniedPrimaryThenSuccessfulStandbyPinsTheRepresentationAcrossSeek()=runCase(true) { url,seen ->
        val start=fetch(url)
        assertEquals(200,start.first)
        assertArrayEquals(original,start.second)
        val seek=fetch(url,"bytes=8189-9216")
        assertEquals(206,seek.first)
        assertArrayEquals(original.copyOfRange(8189,9217),seek.second)
        assertEquals("a.bilivideo.com",seen.first())
        assertTrue(seen.size>=2)
        assertTrue(seen.drop(1).all { it=="b.bilivideo.com" })
    }
}