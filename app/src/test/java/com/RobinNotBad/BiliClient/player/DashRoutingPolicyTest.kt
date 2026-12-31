package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.activity.player.VodRouteQuality
import com.RobinNotBad.BiliClient.model.DashAudioStream
import com.RobinNotBad.BiliClient.model.DashData
import com.RobinNotBad.BiliClient.model.DashVideoStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * DASH 选流门槛单测。
 *
 * 关键口径：决定走不走 DASH 的是**实际命中**的视频档位，不是请求 qn。
 * 请求 1080P 但服务端只给 720P 及以下时必须返回 null，让调用方保持合流 MP4；
 * 低档流不能被当作已达标再送进 DASH 路径（用户反馈 720P 及以下播放会报 -10000）。
 */
class DashRoutingPolicyTest {

    @Test
    fun only32BitHardwareAvcAtActual1080p60AllowsCatchUpAlongsideAudioFollow() {
        val separate = DashRoutingPolicy.DecoderOptions(frameDrop = 3L, mediaCodecSync = 0L, followVideo = true)
        val synchronous = DashRoutingPolicy.DecoderOptions(frameDrop = 0L, mediaCodecSync = 1L)
        val software = DashRoutingPolicy.DecoderOptions(frameDrop = 1L, mediaCodecSync = 0L)
        assertEquals(separate, DashRoutingPolicy.decoderOptions(116, 7, true, is32Bit = true))
        assertEquals(synchronous, DashRoutingPolicy.decoderOptions(116, 7, true, is32Bit = false))
        assertEquals(synchronous, DashRoutingPolicy.decoderOptions(116, 12, true, is32Bit = true))
        assertEquals(synchronous, DashRoutingPolicy.decoderOptions(116, 0, true, is32Bit = true))
        assertEquals(software, DashRoutingPolicy.decoderOptions(116, 7, false, is32Bit = true))
        assertEquals(software, DashRoutingPolicy.decoderOptions(116, 12, false, is32Bit = false))
        assertNull(DashRoutingPolicy.decoderOptions(80, 7, true, is32Bit = true))
        assertNull(DashRoutingPolicy.decoderOptions(0, 7, true, is32Bit = true))
        // 4K 实际送达的 qn=120 绝不触发 1080P60 专用策略，不借测试强塞硬解。
        for (codec in listOf(7, 12, 13)) for (legacy in listOf(true, false))
            assertNull(DashRoutingPolicy.decoderOptions(120, codec, true, is32Bit = legacy))
    }

    @Test
    fun prematureCompletionOnlyTrustsThePlayerClockNearTheEnd() {
        assertEquals(true, DashRoutingPolicy.endedPrematurely(4500L, 8000))
        assertEquals(false, DashRoutingPolicy.endedPrematurely(7000L, 8000))
        assertEquals(false, DashRoutingPolicy.endedPrematurely(8000L, 8000))
        assertEquals(false, DashRoutingPolicy.endedPrematurely(-1L, 8000))
        assertEquals(false, DashRoutingPolicy.endedPrematurely(0L, 1000))
        assertEquals(false, DashRoutingPolicy.endedPrematurely(0L, 0))
    }

    private fun video(
        qn: Int,
        codecid: Int = 7,
        bandwidth: Long = 1_000_000,
        url: String = "https://example.test/v$qn-$codecid.m4s"
    ): DashVideoStream = DashVideoStream().apply {
        id = qn
        baseUrl = url
        this.codecid = codecid
        this.bandwidth = bandwidth
        height = when (qn) {
            116, 80 -> 1080
            64 -> 720
            32 -> 480
            16 -> 360
            else -> 0
        }
    }

    private fun dashWith(vararg streams: DashVideoStream): DashData = DashData().apply {
        videoStreams.addAll(streams)
    }

    @Test
    fun `实际命中1080P时允许走DASH`() {
        val dash = dashWith(video(80), video(64), video(32))
        val picked = DashRoutingPolicy.pickDashVideo(dash, 80, false, true, 80)
        assertNotNull(picked)
        assertEquals(80, picked!!.id)
    }

    @Test
    fun `请求1080P但可选档位只有720P及以下时拒绝DASH`() {
        val dash = dashWith(video(64), video(32), video(16))
        // 以前 pickVideo 会就近回退到 64 并直接走 DASH；回退本身没错，但 64 必须回合流 MP4。
        assertNull(DashRoutingPolicy.pickDashVideo(dash, 80, false, true, 80))
        assertNull(DashRoutingPolicy.pickDashVideo(dash, 64, false, true, 80))
        assertNull(DashRoutingPolicy.pickDashVideo(dash, 32, false, true, 80))
    }

    @Test
    fun `用户请求720P及以下时即使列表只有1080P也不去凑DASH`() {
        val dash = dashWith(video(80), video(64))
        assertNull(DashRoutingPolicy.pickDashVideo(dash, 64, false, true, 80))
        assertNull(DashRoutingPolicy.pickDashVideo(dash, 32, false, true, 80))
    }

    @Test
    fun `门槛1080P60时1080P流不算达标`() {
        val dash = dashWith(video(116), video(80))
        assertEquals(116, DashRoutingPolicy.pickDashVideo(dash, 116, false, true, 116)?.id)

        val without60 = dashWith(video(80), video(64))
        assertNull(DashRoutingPolicy.pickDashVideo(without60, 116, false, true, 116))
    }

    @Test
    fun `DASH总开关关闭时不走DASH`() {
        val dash = dashWith(video(80), video(64))
        assertNull(DashRoutingPolicy.pickDashVideo(dash, 80, false, false, 80))
    }

    @Test
    fun `门槛校验不影响同档位按编码偏好挑选`() {
        val avc = video(80, codecid = 7, bandwidth = 2_000_000)
        val hevc = video(80, codecid = 12, bandwidth = 1_000_000)
        val dash = dashWith(avc, hevc)

        assertEquals(7, DashRoutingPolicy.pickDashVideo(dash, 80, false, true, 80)?.codecid)
        assertEquals(12, DashRoutingPolicy.pickDashVideo(dash, 80, true, true, 80)?.codecid)
    }

    @Test fun muxed720ResponseDoesNotPreventHighDashAndLowDashDoesNotReclassifyTheMux() {
        val state = VodRouteQuality(requested = 80, servedMuxed = 64)
        assertEquals(64, DashRoutingPolicy.muxedRequestQn(state.requested))
        val streams = DashData().apply { videoStreams = listOf(video(32), video(80)) }
        assertEquals(80, DashRoutingPolicy.pickDashVideo(streams, state.requested, false, true, 80)?.id)
        streams.videoStreams = listOf(video(32))
        assertNull(DashRoutingPolicy.pickDashVideo(streams, state.requested, false, true, 80))
        assertEquals(64, state.muxedDisplay)
        assertEquals(32, DashRoutingPolicy.muxedRequestQn(32))
    }

    @Test fun validHttpsBackupsAreUsableWithoutAnEligiblePrimary() {
        val vid = video(80, url = "").apply { backupUrl = listOf("https://v.example/v.m4s") }
        val aud = DashAudioStream().apply { baseUrl = ""; codecs = "mp4a.40.2"; backupUrl = listOf("https://a.example/a.m4s") }
        val d = DashData().apply { videoStreams = listOf(vid); audioStreams = listOf(aud) }
        assertEquals(vid, DashRoutingPolicy.pickDashVideo(d, 80, false, true, 80))
        assertEquals(aud, DashRoutingPolicy.pickAudio(d))
        assertEquals(emptyList<String>(), DashRoutingPolicy.candidates("http://not-https.example", listOf("file:///bad")))
    }
}
