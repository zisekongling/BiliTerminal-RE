package com.RobinNotBad.BiliClient.player.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream

class AudioAuSupportTest {

    @Test
    fun `au 曲目优先用 auid 作为身份与缓存键，不被关联稿件带偏`() {
        val au = AudioTrack(
            aid = 1001L,
            cid = 2002L,
            bvid = "BV1xx",
            title = "音频区歌曲",
            audioSid = 987654L
        )

        assertTrue(au.isAu)
        assertFalse(au.isLocal)
        assertEquals("au:987654", au.stableKey())
        assertEquals("au_987654", au.cacheKey())
    }

    @Test
    fun `普通稿件与本地曲目的键和 au 判定保持原样`() {
        val video = AudioTrack(aid = 1001L, cid = 2002L, title = "普通稿件")
        assertFalse(video.isAu)
        assertEquals("bili:1001:2002", video.stableKey())
        assertEquals("cid_2002", video.cacheKey())

        val local = AudioTrack(aid = 1001L, localAudioPath = "/storage/a.m4a", audioSid = 987654L)
        assertTrue(local.isLocal)
        assertEquals("local:/storage/a.m4a", local.stableKey())
        assertEquals("", local.cacheKey())
    }

    @Test
    fun `audioSid 可随队列断点序列化往返`() {
        val source = AudioTrack(aid = 1001L, cid = 2002L, title = "序列化", audioSid = 987654L)
        val bytes = ByteArrayOutputStream().also { out ->
            ObjectOutputStream(out).use { it.writeObject(source) }
        }.toByteArray()
        val restored = ObjectInputStream(ByteArrayInputStream(bytes)).use { it.readObject() } as AudioTrack

        assertEquals(987654L, restored.audioSid)
        assertEquals("au:987654", restored.stableKey())
    }

    @Test
    fun `音频 CDN 地址只保留 https 且 http 自动升级`() {
        assertEquals(
            "https://cdn.example/a.m4a",
            normalizeAudioCdnUrl("https://cdn.example/a.m4a")
        )
        assertEquals(
            "https://cdn.example/a.m4a",
            normalizeAudioCdnUrl("  http://cdn.example/a.m4a  ")
        )
        assertEquals(
            "https://cdn.example/a.m4a?token=abc",
            normalizeAudioCdnUrl("HTTP://cdn.example/a.m4a?token=abc")
        )
    }

    @Test
    fun `非 http 协议与空白地址被丢弃`() {
        assertEquals("", normalizeAudioCdnUrl(""))
        assertEquals("", normalizeAudioCdnUrl("   "))
        assertEquals("", normalizeAudioCdnUrl("ftp://cdn.example/a.m4a"))
        assertEquals("", normalizeAudioCdnUrl("file:///sdcard/a.m4a"))
        assertEquals("", normalizeAudioCdnUrl("javascript:alert(1)"))
    }

    @Test
    fun `音频区歌词来源可稳定写入磁盘并读回`() {
        assertEquals("au_lyric", LyricSource.AU_LYRIC.storageValue)
        assertEquals(LyricSource.AU_LYRIC, LyricSource.fromStorage("au_lyric"))
    }
}
