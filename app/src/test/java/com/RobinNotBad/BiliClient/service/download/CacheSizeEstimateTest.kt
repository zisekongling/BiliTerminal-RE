package com.RobinNotBad.BiliClient.service.download

import com.RobinNotBad.BiliClient.model.DownloadSegment
import com.RobinNotBad.BiliClient.model.DashAudioStream
import com.RobinNotBad.BiliClient.model.DashData
import com.RobinNotBad.BiliClient.model.DashVideoStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CacheSizeEstimateTest {
    private fun video(qn: Int, codec: Int, rate: Long) = DashVideoStream().also {
        it.id = qn; it.codecid = codec; it.bandwidth = rate; it.baseUrl = "video"
    }
    private fun audio(rate: Long) = DashAudioStream().also {
        it.codecs = "mp4a"; it.bandwidth = rate; it.baseUrl = "audio"
    }
    private fun dash() = DashData().apply {
        duration = 10
        videoStreams.addAll(listOf(video(80, 7, 8_000_000), video(80, 12, 4_000_000), video(64, 7, 2_000_000)))
        audioStreams.addAll(listOf(audio(64_000), audio(128_000)))
    }

    @Test fun selectedQualityCodecAndSingleAudioTrack() {
        val d = dash()
        assertEquals(10_160_000L, CacheSizeEstimate.dash(d, 80, false))
        assertEquals(2_660_000L, CacheSizeEstimate.dash(d, 64, false))
        // 请求 112，取流器实际回落到 80，不能凭清晰度名猜码率。
        assertEquals(10_160_000L, CacheSizeEstimate.dash(d, 112, false))
    }

    @Test fun 选档仅显示本档大小且音频独立估算() {
        val data = dash()
        assertEquals(10_160_000L, CacheSizeEstimate.row(data, 80, false))
        assertEquals(2_660_000L, CacheSizeEstimate.row(data, 64, false))
        assertEquals(160_000L, CacheSizeEstimate.row(data, null, true))
        assertNull(CacheSizeEstimate.row(data, 112, false))
        assertNull(CacheSizeEstimate.row(data, null, false))
        assertNull(CacheSizeEstimate.row(null, 64, false))
    }

    @Test fun audioOnlyAndSilentVideo() {
        val d = dash()
        assertEquals(160_000L, CacheSizeEstimate.dash(d, 80, true))
        d.audioStreams.clear()
        assertNull(CacheSizeEstimate.dash(d, 80, true))
        assertEquals(10_000_000L, CacheSizeEstimate.dash(d, 80, false))
    }

    @Test fun incompleteMetadataNeverShowsPartialSize() {
        val d = dash()
        d.audioStreams.forEach { it.bandwidth = 0 }
        assertNull(CacheSizeEstimate.dash(d, 80, false))
        d.videoStreams.clear()
        assertNull(CacheSizeEstimate.dash(d, 80, false))
        assertNull(CacheSizeEstimate.dash(dash().apply { duration = 0 }, 80, false))
        assertNull(CacheSizeEstimate.dash(dash().apply { videoStreams.first().baseUrl = "" }, 80, false))
    }

    @Test fun allSelectedPagesOrSegmentsMustBeKnown() {
        assertEquals(6_000_000_000L, CacheSizeEstimate.total(sequenceOf(4_000_000_000L, 2_000_000_000L)))
        assertNull(CacheSizeEstimate.total(emptySequence()))
        for (unknown in listOf(null, -1L, 0L)) {
            assertNull(CacheSizeEstimate.total(sequenceOf(245L, unknown, 281L)))
        }
        // 缺一页就不再请求后面的 playurl，也不把已算的数冒充总量。
        assertNull(CacheSizeEstimate.total(sequence { yield(null); error("不该再取下一页") }))
    }

    @Test fun muxedSegmentsUseDeclaredBytesAndIgnoreBackupUrls() {
        val parts = listOf(DownloadSegment().apply { sizeBytes = 4_000_000_000; backupUrls.add("备用") },
                           DownloadSegment().apply { sizeBytes = 123 })
        assertEquals(4_000_000_123L, CacheSizeEstimate.durl(parts))
        assertNull(CacheSizeEstimate.durl(parts, singleSegmentOnly = true))
        assertEquals(123L, CacheSizeEstimate.durl(parts.takeLast(1), singleSegmentOnly = true))
        parts[1].sizeBytes = -1
        assertNull(CacheSizeEstimate.durl(parts))
    }

    @Test fun malformedSizesCannotWrapIntoPlausibleResult() {
        assertNull(CacheSizeEstimate.total(sequenceOf(Long.MAX_VALUE, 1)))
        val d = dash()
        d.audioStreams.clear()
        d.videoStreams.first().bandwidth = Long.MAX_VALUE
        assertNull(CacheSizeEstimate.dash(d, 80, false))
    }
}
