package com.RobinNotBad.BiliClient.service.download

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadFileArtifactsTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun publishesBothDashStreamsAndRemovesBackups() {
        val dir = temporary.newFolder()
        val video = fixture(dir, DownloadPathSpec.FILE_VIDEO, "旧视频")
        val audio = fixture(dir, DownloadPathSpec.FILE_AUDIO, "旧音频")
        val videoTmp = fixture(dir, DownloadPathSpec.FILE_VIDEO_TMP, "新视频")
        val audioTmp = fixture(dir, DownloadPathSpec.FILE_AUDIO_TMP, "新音频")

        assertTrue(DownloadFileArtifacts.replaceDashPair(videoTmp, video, audioTmp, audio))
        assertEquals("新视频", video.readText())
        assertEquals("新音频", audio.readText())
        assertFalse(videoTmp.exists())
        assertFalse(audioTmp.exists())
        assertFalse(File(dir, video.name + ".bak").exists())
        assertFalse(File(dir, audio.name + ".bak").exists())
    }

    @Test fun recordsProgressAlongsideTempAndClearsOnlySidecar() {
        val dir = temporary.newFolder()
        val transfer = fixture(dir, DownloadPathSpec.FILE_VIDEO_TMP, "缓存片段")
        val record = DownloadResumePolicy.Record("resume-test", 4096, listOf(32L, 8L))

        assertNull(DownloadFileArtifacts.readResumeRecord(transfer))
        DownloadFileArtifacts.writeResumeRecord(transfer, record)
        assertEquals(record, DownloadFileArtifacts.readResumeRecord(transfer))
        assertTrue(File(dir, DownloadPathSpec.resumeNameFor(transfer.name)).exists())
        DownloadFileArtifacts.clearResumeRecord(transfer)
        assertNull(DownloadFileArtifacts.readResumeRecord(transfer))
        assertEquals("缓存片段", transfer.readText())
    }

    @Test fun cleansFailedMarkersButKeepsResumableBytesAndRestoresMissingMedia() {
        val dir = temporary.newFolder()
        val marker = fixture(dir, DownloadPathSpec.FILE_DOWNLOADING, "")
        val merge = fixture(dir, DownloadPathSpec.FILE_VIDEO_MERGING, "未完成")
        val backup = fixture(dir, DownloadPathSpec.FILE_VIDEO + ".bak", "之前的成品")
        val transfer = fixture(dir, DownloadPathSpec.FILE_VIDEO_TMP, "半成品")
        val sidecar = fixture(dir, DownloadPathSpec.resumeNameFor(transfer.name), "续传记录")
        val orphan = fixture(dir, DownloadPathSpec.resumeNameFor(DownloadPathSpec.FILE_AUDIO_TMP), "孤儿存档")
        val unrelated = fixture(dir, "user.txt", "用户文件")

        DownloadFileArtifacts.cleanFailedResidue(dir)

        for (removed in listOf(marker, merge, backup, orphan)) {
            assertFalse("意外保留 " + removed.name, removed.exists())
        }
        assertEquals("之前的成品", File(dir, DownloadPathSpec.FILE_VIDEO).readText())
        assertEquals("半成品", transfer.readText())
        assertEquals("续传记录", sidecar.readText())
        assertEquals("用户文件", unrelated.readText())
    }

    @Test fun resetsExistingFileWithoutTouchingSibling() {
        val dir = temporary.newFolder()
        val file = fixture(dir, "字幕.json", "旧字幕")
        val other = fixture(dir, "cover.png", "封面")

        assertTrue(DownloadFileArtifacts.resetFile(file))
        assertTrue(file.isFile)
        assertEquals(0L, file.length())
        assertEquals("封面", other.readText())
    }

    private fun fixture(dir: File, name: String, contents: String): File =
        File(dir, name).apply { writeText(contents) }
}
