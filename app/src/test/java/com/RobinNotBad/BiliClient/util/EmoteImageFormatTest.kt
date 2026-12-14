package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 文件头嗅探（26.11.28，反馈 #212）：只用来决定走不走动图，判错的后果是「多解一次」或「动图仍是静态」。 */
class EmoteImageFormatTest {

    private fun sniff(vararg bytes: Int): Boolean {
        val array = ByteArray(bytes.size) { bytes[it].toByte() }
        return EmoteImageFormat.looksAnimated(array, array.size)
    }

    private fun ascii(s: String): IntArray = s.map { it.code }.toIntArray()

    @Test
    fun gifIsAnimated() {
        assertTrue(sniff(*ascii("GIF89a"), 1, 0, 1, 0))
        assertTrue(sniff(*ascii("GIF87a"), 1, 0, 1, 0))
    }

    @Test
    fun staticWebpIsNotAnimated() {
        // RIFF <size> WEBP VP8 
        assertFalse(sniff(*ascii("RIFF"), 0, 0, 0, 0, *ascii("WEBPVP8 "), 0, 0, 0, 0))
    }

    @Test
    fun animatedWebpIsAnimated() {
        // 真实文件里 ANIM 块紧跟 WEBP 之后（偏移 12），窗口取 96 足够
        assertTrue(sniff(*ascii("RIFF"), 0, 0, 0, 0, *ascii("WEBP"), *ascii("VP8X"), 0, 0, 0, 0, *ascii("ANIM")))
    }

    @Test
    fun pngNeedsActl() {
        assertFalse(sniff(0x89, *ascii("PNG"), 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0, *ascii("IHDR")))
        assertTrue(sniff(0x89, *ascii("PNG"), 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0, *ascii("acTL")))
    }

    @Test
    fun shortOrEmptyHeaderIsNotAnimated() {
        assertFalse(EmoteImageFormat.looksAnimated(null, 0))
        assertFalse(EmoteImageFormat.looksAnimated(ByteArray(0), 0))
        assertFalse(EmoteImageFormat.looksAnimated(ByteArray(4) { 'G'.code.toByte() }, 4))
        // length 比数组大时按数组长度夹住，不越界（真实调用里 length 与数组等长，这层是防御）
        val gif = ByteArray(6).also { "GIF89a".toByteArray().copyInto(it) }
        assertTrue(EmoteImageFormat.looksAnimated(gif, 999))
    }
}
