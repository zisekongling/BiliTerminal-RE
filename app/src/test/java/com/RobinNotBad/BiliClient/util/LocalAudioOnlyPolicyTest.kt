package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.LocalVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ArrayList

class LocalAudioOnlyPolicyTest {

    private fun video(vararg files: String): LocalVideo {
        val v = LocalVideo()
        v.videoFileList = ArrayList(files.toList())
        return v
    }

    @Test
    fun 纯音频文件名才算() {
        assertTrue(LocalAudioOnlyPolicy.isAudioOnlyFile("/sdcard/Download/视频/audio.m4a"))
        assertTrue(LocalAudioOnlyPolicy.isAudioOnlyFile("audio.m4a"))
        assertFalse(LocalAudioOnlyPolicy.isAudioOnlyFile("/sdcard/Download/视频/video.mp4"))
        assertFalse(LocalAudioOnlyPolicy.isAudioOnlyFile(""))
        assertFalse(LocalAudioOnlyPolicy.isAudioOnlyFile(null))
    }

    @Test
    fun 名字里带audio的别的文件不算() {
        assertFalse(LocalAudioOnlyPolicy.isAudioOnlyFile("/sdcard/a/audio.m4a.bak"))
        assertFalse(LocalAudioOnlyPolicy.isAudioOnlyFile("/sdcard/a/myaudio.m4a"))
        assertFalse(LocalAudioOnlyPolicy.isAudioOnlyFile("/sdcard/audio.m4a/video.mp4"))
    }

    @Test
    fun 整条只有音轨才算纯音频() {
        assertTrue(LocalAudioOnlyPolicy.isAudioOnly(video("/sdcard/a/audio.m4a")))
        assertTrue(
            LocalAudioOnlyPolicy.isAudioOnly(
                video("/sdcard/a1/audio.m4a", "/sdcard/a2/audio.m4a")
            )
        )
    }

    @Test
    fun DASH双文件不算纯音频() {
        // 有画面的视频 + 独立音轨：播放器要按视频模式起播，只是多一路音轨
        assertFalse(
            LocalAudioOnlyPolicy.isAudioOnly(
                video("/sdcard/a/video.mp4", "/sdcard/a/audio.m4a")
            )
        )
    }

    @Test
    fun 合集里只要有一页有画面就不是纯音频() {
        assertFalse(
            LocalAudioOnlyPolicy.isAudioOnly(
                video("/sdcard/p1/audio.m4a", "/sdcard/p2/video.mp4")
            )
        )
    }

    @Test
    fun 空条目与空表不算() {
        assertFalse(LocalAudioOnlyPolicy.isAudioOnly(null))
        assertFalse(LocalAudioOnlyPolicy.isAudioOnly(video()))
        assertFalse(LocalAudioOnlyPolicy.isAudioOnly(video("", "")))
    }

    @Test
    fun 数一组里有几首纯音频() {
        val videos = listOf(
            video("/sdcard/a/audio.m4a"),
            video("/sdcard/b/video.mp4"),
            video("/sdcard/c/audio.m4a"),
            video("/sdcard/d/video.mp4", "/sdcard/d/audio.m4a")
        )
        assertEquals(2, LocalAudioOnlyPolicy.countAudioOnly(videos))
        assertEquals(0, LocalAudioOnlyPolicy.countAudioOnly(null))
        assertEquals(0, LocalAudioOnlyPolicy.countAudioOnly(emptyList()))
    }
}
