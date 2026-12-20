package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.model.LocalPageMedia
import com.RobinNotBad.BiliClient.model.LocalPlaylistEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerLocalPageFilesTest {
    @Test fun rootSelectsVideoAndInnerLayerSelectsPartOfThatVideo() {
        val item = LocalPlaylistEntry().apply {
            pageNames = arrayListOf("P1", "P2")
            videoFiles = arrayListOf("v1", "v2")
            audioFiles = arrayListOf("a1", "a2")
            danmakuFiles = arrayListOf("d1")
        }
        val folder = listOf(LocalPlaylistEntry(), item)
        assertMedia("v1", "a1", "d1", PlayerLocalPageFiles.fromFolder(folder, -1, 1))
        assertMedia("v2", "a2", "", PlayerLocalPageFiles.fromFolder(folder, 1, 1))
        assertNull(PlayerLocalPageFiles.fromFolder(folder, 1, 2))
    }

    @Test fun oldFlatListsKeepAudioAndDanmakuAlignedAndIgnoreInvalidPage() {
        assertMedia("v2", "a2", "",
            PlayerLocalPageFiles.fromFlatLists(1, listOf("v1", "v2"), { listOf("d1") }, { listOf("a1", "a2") }))
        assertNull(PlayerLocalPageFiles.fromFlatLists(2, listOf("v1"), { error("invalid page") }, { error("invalid page") }))
    }
    private fun assertMedia(video: String, audio: String, danmaku: String, actual: LocalPageMedia?) {
        val files = checkNotNull(actual)
        assertEquals(video, files.videoFile)
        assertEquals(audio, files.audioFile)
        assertEquals(danmaku, files.danmakuFile)
    }
}
