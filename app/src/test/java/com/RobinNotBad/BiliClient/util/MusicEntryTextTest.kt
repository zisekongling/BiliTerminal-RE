package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 「背景音乐」入口的标题归一化。
 *
 * 两种形态都要能还原成裸歌名：整句「发现《…》」，与裸歌名（公开接口快照的示例就是裸歌名）。
 */
class MusicEntryTextTest {

    @Test
    fun discoveryPhraseIsUnwrapped() {
        assertEquals("某首歌", MusicEntryText.songName("发现《某首歌》"))
    }

    @Test
    fun bareTitleIsKeptAsIs() {
        assertEquals("Unwelcome school", MusicEntryText.songName("Unwelcome school"))
    }

    @Test
    fun wrappedTitleIsUnwrapped() {
        assertEquals("歌名", MusicEntryText.songName("《歌名》"))
    }

    @Test
    fun blankAndNullBecomeEmpty() {
        assertEquals("", MusicEntryText.songName(""))
        assertEquals("", MusicEntryText.songName("   "))
        assertEquals("", MusicEntryText.songName(null))
    }

    @Test
    fun surroundingSpacesAreTrimmed() {
        assertEquals("歌名", MusicEntryText.songName("  发现《歌名》  "))
    }

    @Test
    fun halfWidthBracketsAndSpaceAreAccepted() {
        assertEquals("歌名", MusicEntryText.songName("发现 <歌名>"))
    }

    @Test
    fun unknownShapeIsReturnedVerbatim() {
        // 「发现《A》B」不是整句形态，裁掉前缀只会得到看不懂的半句，所以原样返回
        assertEquals("发现《A》B", MusicEntryText.songName("发现《A》B"))
    }

    @Test
    fun innerBracketsAreKept() {
        assertEquals("A《B》C", MusicEntryText.songName("发现《A《B》C》"))
    }
}
