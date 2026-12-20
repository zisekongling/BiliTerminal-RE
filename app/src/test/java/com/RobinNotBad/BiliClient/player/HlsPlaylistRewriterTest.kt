package com.RobinNotBad.BiliClient.player

import okhttp3.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsPlaylistRewriterTest {
    @Test
    fun rewritesRelativeAbsoluteAndUriAttributesWithoutChangingLineEndings() {
        val base = HttpUrl.parse("https://cdn.example/live/main.m3u8?auth=1")!!
        val local = "http://127.0.0.1:4321/token/"
        val resources = LinkedHashMap<String, HttpUrl>()
        val input = listOf(
            "#EXTM3U",
            "#EXT-X-VERSION:3",
            "#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin?k=1\"",
            "#EXT-X-MAP:URI=\"/init.mp4\"",
            "#EXTINF:2.0,",
            "seg-1.ts?token=x",
            "#EXT-X-STREAM-INF:BANDWIDTH=1000000",
            "https://other.example/variant.m3u8?z=2",
            "#EXT-X-PART:DURATION=1.0,URI=\"part.m4s\"",
            "#EXT-X-SESSION-KEY:METHOD=AES-128,URI=\"data:text/plain;base64,AA==\""
        ).joinToString("\r\n")

        val output = HlsPlaylistRewriter.rewrite(input, base, local) { target ->
            val ext = target.encodedPath().substringAfterLast('.')
            val name = "r${resources.size + 1}.$ext"
            resources[name] = target
            name
        }

        val lines = output.split("\r\n")
        assertEquals(10, lines.size)
        assertEquals("#EXTM3U", lines[0])
        assertEquals("#EXT-X-KEY:METHOD=AES-128,URI=\"${local}r1.bin\"", lines[2])
        assertEquals("#EXT-X-MAP:URI=\"${local}r2.mp4\"", lines[3])
        assertEquals("${local}r3.ts", lines[5])
        assertEquals("${local}r4.m3u8", lines[7])
        assertEquals("#EXT-X-PART:DURATION=1.0,URI=\"${local}r5.m4s\"", lines[8])
        assertEquals("#EXT-X-SESSION-KEY:METHOD=AES-128,URI=\"data:text/plain;base64,AA==\"", lines[9])
        assertFalse(output.contains("https://cdn.example"))
        assertFalse(output.contains("https://other.example"))
        assertTrue(resources["r1.bin"].toString().endsWith("/live/key.bin?k=1"))
        assertTrue(resources["r2.mp4"].toString().endsWith("/init.mp4"))
        assertTrue(resources["r3.ts"].toString().endsWith("/live/seg-1.ts?token=x"))
        assertTrue(resources["r4.m3u8"].toString().endsWith("https://other.example/variant.m3u8?z=2"))
        assertTrue(resources["r5.m4s"].toString().endsWith("/live/part.m4s"))
    }

    @Test
    fun keepsTrailingLfAndLeavesNonUriTagsUntouched() {
        val base = HttpUrl.parse("https://cdn.example/a/list.m3u8")!!
        val input = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\n../seg.ts\n"
        val output = HlsPlaylistRewriter.rewrite(input, base, "http://127.0.0.1/p/") { "r1.ts" }
        assertEquals("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\nhttp://127.0.0.1/p/r1.ts\n", output)
    }
}
