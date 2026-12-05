package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AudioExportNaming]（导出缓存音频时的文件名与 LRC 文本）的纯 JVM 单测。
 *
 * 钉住的是「错了不会崩、但用户打开文件就会看见」的几件事：
 * 1. 标题里的路径分隔符、冒号、问号必须洗掉——否则写公共目录会直接失败；
 * 2. 多 P 导出不能一串同名——标题太长时必须截标题、不能截分P那一截；
 * 3. LRC 的时间戳格式与换行拆分要能被播放器认出来。
 */
class AudioExportNamingTest {

    // ==================== sanitize ====================

    @Test
    fun sanitize_replacesIllegalChars() {
        assertEquals("a_b_c_d", AudioExportNaming.sanitize("a/b:c?d"))
    }

    @Test
    fun sanitize_collapsesWhitespace() {
        assertEquals("标题 副标题", AudioExportNaming.sanitize("  标题   副标题  "))
    }

    @Test
    fun sanitize_trimsTrailingDots() {
        // Windows 上结尾是点会被系统吞掉，导出后会变成另一个文件名
        assertEquals("标题", AudioExportNaming.sanitize("标题..."))
    }

    @Test
    fun sanitize_emptyFallsBack() {
        assertEquals(AudioExportNaming.FALLBACK_BASE, AudioExportNaming.sanitize(null))
        assertEquals(AudioExportNaming.FALLBACK_BASE, AudioExportNaming.sanitize("   "))
        assertEquals(AudioExportNaming.FALLBACK_BASE, AudioExportNaming.sanitize("..."))
    }

    // ==================== baseName ====================

    @Test
    fun baseName_singlePageIsTitle() {
        assertEquals("标题", AudioExportNaming.baseName("标题", "第1P", 0, 1))
    }

    @Test
    fun baseName_multiPageJoinsName() {
        assertEquals(
            "标题 - 第2P",
            AudioExportNaming.baseName("标题", "第2P", 1, 3)
        )
    }

    @Test
    fun baseName_multiPageWithoutNameUsesIndex() {
        assertEquals(
            "标题 - 第2P",
            AudioExportNaming.baseName("标题", null, 1, 3)
        )
    }

    @Test
    fun baseName_longTitleKeepsSuffix() {
        val title = "标".repeat(80)
        val base = AudioExportNaming.baseName(title, "第3P", 2, 5)
        assertEquals(AudioExportNaming.MAX_BASE_LENGTH, base.length)
        assertTrue(base.endsWith(" - 第3P"))
    }

    // ==================== timeTag ====================

    @Test
    fun timeTag_formatsMinutesAndCentis() {
        assertEquals("[00:00.00]", AudioExportNaming.timeTag(0.0))
        assertEquals("[01:05.43]", AudioExportNaming.timeTag(65.43))
    }

    @Test
    fun timeTag_minutesNotCapped() {
        assertEquals("[100:00.00]", AudioExportNaming.timeTag(6000.0))
    }

    @Test
    fun timeTag_negativeAndNaNAsZero() {
        assertEquals("[00:00.00]", AudioExportNaming.timeTag(-0.0))
        assertEquals("[00:00.00]", AudioExportNaming.timeTag(Double.NaN))
    }

    // ==================== lrcText ====================

    @Test
    fun lrcText_writesHeaderAndLines() {
        val text = AudioExportNaming.lrcText(
            "标题",
            "UP主",
            listOf(
                AudioExportNaming.LrcLine(1.5, "第一句"),
                AudioExportNaming.LrcLine(65.43, "第二句")
            )
        )
        assertEquals(
            "[ti:标题]\n[by:UP主]\n[00:01.50]第一句\n[01:05.43]第二句\n",
            text
        )
    }

    @Test
    fun lrcText_neverWritesArtist() {
        // B 站字幕接口不给歌手，硬编 [ar:] 只会是错的
        val text = AudioExportNaming.lrcText("标题", null, listOf(AudioExportNaming.LrcLine(0.0, "句")))
        assertFalse(text.contains("[ar:"))
    }

    @Test
    fun lrcText_splitsMultiLineContent() {
        val text = AudioExportNaming.lrcText(
            null,
            null,
            listOf(AudioExportNaming.LrcLine(2.0, "上半句\n下半句"))
        )
        assertEquals("[00:02.00]上半句\n[00:02.00]下半句\n", text)
    }

    @Test
    fun lrcText_skipsBlankLines() {
        val text = AudioExportNaming.lrcText(
            null,
            null,
            listOf(AudioExportNaming.LrcLine(1.0, "  "), AudioExportNaming.LrcLine(2.0, "有字"))
        )
        assertEquals("[00:02.00]有字\n", text)
    }

    @Test
    fun lrcText_nullLinesOnlyHeader() {
        // 标题清洗后是兜底值时连 [ti:] 都不写，避免把「音频」当成歌名
        assertEquals("", AudioExportNaming.lrcText(null, null, null))
    }
}