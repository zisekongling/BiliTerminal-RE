package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class DashHlsPlaylistTest {
    /** 两个媒体片，首片与索引之间留出 5 字节，版本 1 使用 64 位时间和偏移。 */
    private fun header(version: Int = 0, firstSize: Int = 100, scale: Int = 1000): ByteArray {
        val size = if (version == 0) 56 else 64
        val data = ByteBuffer.allocate(16 + size)
        data.putInt(8).putInt(0x66747970)
        data.putInt(8).putInt(0x6d6f6f76)
        data.putInt(size).putInt(0x73696478)
        data.putInt(version shl 24).putInt(1).putInt(scale)
        if (version == 0) data.putInt(0).putInt(5) else data.putLong(0).putLong(5)
        data.putInt(2).putInt(firstSize).putInt(1200).putInt(0)
        data.putInt(70).putInt(800).putInt(0)
        return data.array()
    }

    @Test fun usesExactTrackOffsetsAndTimes() {
        for (version in 0..1) {
            val bytes = header(version)
            val first = bytes.size + 5
            val list = requireNotNull(DashHlsPlaylist.media(bytes, first + 170L, "video.mp4"))
            assertTrue(list.contains("#EXT-X-TARGETDURATION:2\n"))
            assertTrue(list.contains("#EXT-X-MAP:URI=\"video.mp4\",BYTERANGE=\"16@0\""))
            assertTrue(list.contains("#EXTINF:1.2,\n#EXT-X-BYTERANGE:100@$first\nvideo.mp4\n"))
            assertTrue(list.endsWith("#EXTINF:0.8,\n#EXT-X-BYTERANGE:70@${first + 100}\nvideo.mp4\n#EXT-X-ENDLIST\n"))
        }
    }

    @Test fun resumeUsesVideoSegmentAndClosestAudioBoundary() {
        for (version in 0..1) {
            val bytes = header(version)
            val next = bytes.size + 105
            val video = requireNotNull(DashHlsPlaylist.window(bytes, 300L, "video.mp4", 1400L))
            assertEquals(1200L, video.startMs)
            assertTrue(video.text.contains("#EXT-X-MAP:URI=\"video.mp4\",BYTERANGE=\"16@0\""))
            assertTrue(video.text.contains("#EXT-X-BYTERANGE:70@$next\n"))
            assertTrue("#EXT-X-BYTERANGE:100@" !in video.text)
            assertEquals(0L, DashHlsPlaylist.window(bytes, 300L, "video.mp4", 1199L)!!.startMs)
            val audio = DashHlsPlaylist.window(header(version, scale = 990), 300L, "audio.m4a",
                video.startMs, alignAudio = true)
            assertEquals(1212L, audio!!.startMs)
        }
    }

    @Test fun equallyDistantAudioBoundariesKeepTheEarlierSegment() {
        val bytes = header()
        val earlier = requireNotNull(DashHlsPlaylist.window(bytes, 300L, "audio.m4a", 600L, alignAudio = true))
        assertEquals(0L, earlier.startMs)
        assertTrue("#EXT-X-BYTERANGE:100@" in earlier.text)
        val later = requireNotNull(DashHlsPlaylist.window(bytes, 300L, "audio.m4a", 601L, alignAudio = true))
        assertEquals(1200L, later.startMs)
        assertTrue("#EXT-X-BYTERANGE:100@" !in later.text)
    }

    @Test fun rejectsTruncatedNestedAndOutOfBoundsIndexes() {
        val bytes = header()
        for (n in bytes.indices) assertNull(DashHlsPlaylist.media(bytes.copyOf(n), 247L, "audio.m4a"))
        assertNull(DashHlsPlaylist.media(bytes, 246L, "audio.m4a"))
        assertNull(DashHlsPlaylist.media(header(firstSize = Int.MIN_VALUE), 247L, "audio.m4a"))
        assertNull(DashHlsPlaylist.media(header(scale = 0), 247L, "audio.m4a"))
        assertNull(DashHlsPlaylist.media(header(2), 300L, "audio.m4a"))
    }

    @Test fun masterUsesOnlyLocalRenditions() {
        val master = DashHlsPlaylist.MASTER
        assertTrue(master.contains("URI=\"audio.m3u8\""))
        assertEquals("video.m3u8", master.trim().substringAfterLast('\n'))
        assertTrue("://" !in master)
    }
}
