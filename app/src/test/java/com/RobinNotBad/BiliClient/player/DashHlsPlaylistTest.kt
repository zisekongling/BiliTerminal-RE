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

    private fun adjacentIndex(version: Int, scale: Int, earliest: Long, sap: Boolean = true,
                              referenceId: Int = 1, size: Int = 20000): ByteArray {
        val n = if (version == 0) 44 else 52
        return ByteBuffer.allocate(n).apply {
            putInt(n).putInt(0x73696478)
            putInt(version shl 24).putInt(referenceId).putInt(scale)
            if (version == 0) putInt(earliest.toInt()).putInt(0) else putLong(earliest).putLong(0)
            putInt(1).putInt(size).putInt(2 * scale).putInt(if (sap) Int.MIN_VALUE else 0)
        }.array()
    }

    private data class MultiFixture(val bytes: ByteArray, val offsets: List<Int>, val firstHeader: ByteArray)
    private fun multiFixture(versions: List<Int>, scale: Int = 90000, badAt: Int = -1,
                             badKind: String = "", earliest: Long = scale.toLong() / 2): MultiFixture {
        val header = ByteBuffer.allocate(16).putInt(8).putInt(0x66747970).putInt(8).putInt(0x6d6f6f76).array()
        val buffer = java.io.ByteArrayOutputStream()
        buffer.write(header)
        val offsets = ArrayList<Int>()
        var prefix = byteArrayOf()
        versions.forEachIndexed { i, v ->
            offsets += buffer.size()
            val time = earliest + i * 2L * scale + if (i == badAt && badKind == "time") 1 else 0
            buffer.write(adjacentIndex(v, if (i == badAt && badKind == "scale") scale + 1 else scale, time,
                !(i == badAt && badKind == "sap"), if (i == badAt && badKind == "track") 2 else 1))
            if (i == 0) prefix = buffer.toByteArray()
            buffer.write(ByteArray(20000))
        }
        return MultiFixture(buffer.toByteArray(), offsets, prefix)
    }

    private fun complete(f: MultiFixture, duration: Long, target: Long, audio: Boolean = false,
                         requests: MutableList<Long> = mutableListOf()): DashHlsPlaylist.Window? {
        val first = requireNotNull(DashHlsPlaylist.firstIndex(f.firstHeader, f.bytes.size.toLong()))
        return DashHlsPlaylist.complete(first, f.firstHeader, f.bytes.size.toLong(), duration,
            if (audio) "audio.m4a" else "video.mp4", target, audio) { pos ->
            requests += pos
            f.bytes.copyOfRange(pos.toInt(), minOf(f.bytes.size, pos.toInt() + DashHlsPlaylist.NEXT_HEADER))
        }
    }

    @Test fun adjacentV0V1IndexesKeepOneRelativeTimelineAndExactIndependentBoundary() {
        for (scale in listOf(90000, 48000)) {
            val f = multiFixture(listOf(0, 1, 0), scale)
            val requests = mutableListOf<Long>()
            val all = requireNotNull(complete(f, 6000, 0, requests = requests))
            assertEquals(f.offsets.drop(1).map(Int::toLong), requests)
            assertEquals(3, all.text.lineSequence().count { it.startsWith("#EXTINF:") })
            assertTrue(all.text.contains("#EXT-X-BYTERANGE:20000@${f.offsets[1] + 52}"))
            assertEquals(2000L, complete(f, 6000, 2000)!!.startMs)
            assertEquals(2000L, complete(f, 6000, 3000, audio = true)!!.startMs)
            assertEquals(4000L, complete(f, 6000, 5999)!!.startMs)
        }
    }

    @Test fun contradictoryAdjacentTimesTracksScaleSapAndTruncatedIndexFailClosed() {
        for (kind in listOf("time", "track", "scale", "sap")) {
            assertNull(kind, complete(multiFixture(listOf(1, 0), badAt = 1, badKind = kind), 4000, 0))
        }
        val fixture = multiFixture(listOf(1, 1))
        val broken = fixture.copy(bytes = fixture.bytes.copyOf(fixture.offsets[1] + 24))
        assertNull(complete(broken, 4000, 0))
    }

    @Test fun indexOffsetsAndEarliestCannotOverflowIntoOtherBytes() {
        val f = multiFixture(listOf(1, 1), earliest = Long.MAX_VALUE - 5)
        assertNull(complete(f, 4000, 0))
        val bad = multiFixture(listOf(1)).firstHeader.copyOf()
        ByteBuffer.wrap(bad).putLong(16 + 28, Long.MAX_VALUE)
        assertNull(DashHlsPlaylist.firstIndex(bad, 100000))
    }

    @Test fun boundedAdditionalIndexBudgetNeverReturnsKnownPartialAsComplete() {
        val f = multiFixture(List(19) { 1 })
        val requests = mutableListOf<Long>()
        assertNull(complete(f, 38000, 0, requests = requests))
        assertEquals(16, requests.size)
    }

    @Test fun completeGlobalIndexNeedsNoAdditionalRead() {
        val bytes = header()
        val first = requireNotNull(DashHlsPlaylist.firstIndex(bytes, 247))
        var requests = 0
        val result = DashHlsPlaylist.complete(first, bytes, 247, 2000, "video.mp4", 0, false) {
            requests++
            null
        }
        assertEquals(0, requests)
        assertEquals(DashHlsPlaylist.media(bytes, 247, "video.mp4"), result?.text)
        val noisy = DashHlsPlaylist.complete(first, bytes, 400, 2500, "video.mp4", 0, false) {
            requests++
            null
        }
        assertEquals(0, requests)
        assertEquals(result?.text, noisy?.text)
    }

    @Test fun masterUsesOnlyLocalRenditions() {
        val master = DashHlsPlaylist.MASTER
        assertTrue(master.contains("URI=\"audio.m3u8\""))
        assertEquals("video.m3u8", master.trim().substringAfterLast('\n'))
        assertTrue("://" !in master)
    }
}
