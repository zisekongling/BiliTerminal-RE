package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.model.DashAudioStream
import com.RobinNotBad.BiliClient.model.DashData
import com.RobinNotBad.BiliClient.model.DashVideoStream
import org.junit.Assert.*
import org.junit.Test

class DashRequestTest {
    private val source = VodRequest(1, 2, 3, 116)
    private val request = DashRequest(source, enabled = true, threshold = 80, preferHevc = false)

    @Test fun 番剧参数与账号固定在发起取流的时刻() {
        val pgc = source.copy(epid = 42, seasonId = 99, seasonType = 2, pgc = true)
        val data = pgc.playerData()
        assertTrue(data.isBangumi)
        assertEquals(pgc, VodRequest.from(data))
        data.cid++
        assertEquals(2L, pgc.cid)
        assertFalse(source.playerData().isBangumi)
    }

    @Test fun 自动和手动共用可播放的备线和音轨() {
        val data = DashData().apply {
            duration = 99
            for (codec in listOf(7, 12, 13)) {
                videoStreams.add(DashVideoStream().apply {
                    codecid = codec
                    id = 116
                    width = 1920
                    height = 1080
                    backupUrl = listOf("https://example.test/v$codec")
                })
            }
            audioStreams.add(DashAudioStream().apply {
                codecs = "mp4a.40.2"
                backupUrl = listOf("https://example.test/a")
            })
        }
        val catalog = request.select(data)
        val selected = requireNotNull(catalog.selected)
        assertEquals("1080P60 AVC", selected.label)
        assertEquals(1920, selected.width)
        assertEquals(1080, selected.height)
        assertTrue(catalog.options.all { it.width == selected.width && it.height == selected.height })
        assertEquals(99_000L, selected.durationMs)
        assertEquals(listOf("https://example.test/v7"), selected.videos)
        assertEquals(listOf("https://example.test/a"), selected.audios)
        assertEquals(listOf(7, 12), catalog.options.map { it.videoCodecId })
        assertEquals(mapOf(116 to 1080), catalog.heights)
        assertEquals(12, request.copy(preferHevc = true).select(data).selected?.videoCodecId)
        assertNull(request.copy(threshold = 120).select(data).selected)
        assertNull(request.copy(enabled = false).select(data).selected)
        data.audioStreams.clear()
        assertTrue(request.select(data).options.isEmpty())
    }

    @Test fun 预取可被接管且最多执行一次() {
        var count = 0
        val cache = DashRequests({ 0L }) { count++; DashCatalog() }
        val pending = requireNotNull(cache.reserve(request))
        assertNull(cache.reserve(request))
        val foreground = cache.take(request)
        assertSame(pending, foreground)
        assertSame(foreground.resolve(), pending.resolve())
        assertEquals(1, count)
        assertFalse(cache.owns(pending))
        val newRequest = requireNotNull(cache.reserve(request))
        cache.discard(pending)
        assertTrue(cache.owns(newRequest))
    }

    @Test fun 缓存隔离账号番剧编码和门槛并限制时效与容量() {
        var now = 0L
        val cache = DashRequests({ now }) { DashCatalog() }
        val first = requireNotNull(cache.reserve(request))
        assertNull(cache.reserve(request.copy(enabled = false)))
        for (variant in listOf(request.copy(source = source.copy(mid = 8)),
            request.copy(source = source.copy(pgc = true, epid = 6)),
            request.copy(source = source.copy(qn = 80)),
            request.copy(threshold = 116), request.copy(preferHevc = true))) {
            assertNotSame(first, cache.take(variant))
        }
        assertTrue(cache.owns(first))
        for (cid in 3L..5L) cache.reserve(request.copy(source = source.copy(cid = cid)))
        assertFalse(cache.owns(first))
        val newest = requireNotNull(cache.reserve(request))
        now = 60_000L
        assertNotSame(newest, cache.take(request))
    }
}
