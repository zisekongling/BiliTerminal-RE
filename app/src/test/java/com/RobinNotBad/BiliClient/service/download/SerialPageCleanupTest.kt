package com.RobinNotBad.BiliClient.service.download

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SerialPageCleanupTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun removesOnlyTransferFilesAndIsIdempotent() {
        val dir = temp.newFolder()
        val keep = listOf("video.mp4", "audio.m4a", "video.mp4.bak", "我的笔记", "other.resume", "video_seg备注.part")
        val discard = listOf(".DOWNLOADING", "video_new.mp4", "audio_new.m4a", "audio_new.m4a.resume",
            "video_new.mp4.resume", "video_seg12.part", "video_seg12.part.done", "video_merging.tmp")
        for (name in keep + discard) dir.resolve(name).writeText(name)
        repeat(2) { assertTrue(SerialPageCleanup.clean(dir)) }
        assertEquals(keep.toSet(), dir.list()!!.toSet())
        for (name in keep) assertEquals(name, dir.resolve(name).readText())
        assertTrue(SerialPageCleanup.clean(dir.resolve("不存在")))
    }
}
