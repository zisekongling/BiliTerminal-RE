package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.api.FavoriteApi
import com.RobinNotBad.BiliClient.model.VideoCard
import org.junit.Assert.*
import org.junit.Test

class AudioFavoriteIdentityTest {
    private val sid = 4242L
    private val source = AudioPlaylistSource.favorite(42L, "测试夹")
    private fun card(type: Int) = VideoCard("合成条目", "作者", "", "", sid, "示例").apply { favType = type }

    @Test fun 首屏和续页同号资源按类型去重() {
        val au = card(FavoriteApi.FAV_TYPE_AUDIO).toFavoriteAudioTrack()
        val video = card(FavoriteApi.FAV_TYPE_VIDEO).toFavoriteAudioTrack()
        val tree = AudioPlaylistTree(listOf(au), source = source)
        assertEquals("au:$sid", au.stableKey())
        assertEquals("au_$sid", au.cacheKey())
        assertEquals(0L, au.aid)
        assertEquals("", au.bvid)
        assertEquals("作者", au.artist)
        assertEquals("示例", video.bvid)
        assertEquals(1, tree.appendRootTracks(listOf(video, au)))
        assertEquals(0, tree.findRootIndexByKey(au.stableKey(), sid))
        assertEquals(1, tree.findRootIndexByKey(video.stableKey(), sid))
    }

    @Test fun 旧收藏队列只存资源号或重复存两次都不会误操作稿件() {
        // AUDIOMQ1：type=12；旧版无附加 sid 列，新版有。相同数值的真视频是另一条。
        val prefix = "AUDIOMQ1\u001D" + listOf("id", "夹", "favorite", "fav_42", "夹", "42",
            "mtime", "", "0", "sequential", "0").joinToString("\u001E") + "\u001E"
        for (suffix in listOf("", "|4242")) {
            val oldRow = "4242|0||曲目|||0|||0|12||0|" + suffix
            val au = AudioMultiQueueCodec.decode(prefix + oldRow).single().tracks.single()
            assertEquals(sid, au.effectiveAudioSid)
            assertNull(au.videoActionAid)
            assertNull(au.videoDownloadAid)
            assertEquals("au:4242", au.stableKey())
        }
    }

    @Test fun 未经重新读盘的旧混合身份也会在操作边界被拒绝() {
        val legacy = AudioTrack(aid = sid, audioSid = sid)
        val associated = AudioTrack(aid = 7, cid = 8, audioSid = sid)
        val video = AudioTrack(aid = sid, cid = 21)
        val local = video.copy(localAudioPath = "/fixture/offline.m4a")
        val typedOnly = AudioTrack(aid = sid, favType = FavoriteApi.FAV_TYPE_AUDIO)
        val tracks = listOf(legacy, typedOnly, associated, local, AudioTrack(), video)
        assertEquals("au:4242", typedOnly.stableKey())
        assertEquals("au_4242", typedOnly.cacheKey())
        assertFalse(AudioLyricProvider.matchesTrack(typedOnly, "aid:4242"))
        assertFalse(AudioLyricProvider.matchesTrack(legacy, "bili:4242:21"))
        assertTrue(AudioLyricProvider.matchesTrack(associated, "bili:7:8"))
        assertEquals(listOf(sid, sid), tracks.mapNotNull { it.videoActionAid })
        assertEquals(listOf(sid), tracks.mapNotNull { it.videoDownloadAid })
        assertEquals(7L, associated.aid)
        assertEquals("au:4242", associated.stableKey())
        assertEquals(1, AudioPlaylistTree(listOf(legacy, video), source = source)
            .findRootIndexByKey("aid:4242", sid))
        assertEquals(-1, AudioPlaylistTree(listOf(video), source = source)
            .findRootIndexByKey("au:4242", sid))
    }
}
