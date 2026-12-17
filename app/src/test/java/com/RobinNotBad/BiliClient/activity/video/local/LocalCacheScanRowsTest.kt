package com.RobinNotBad.BiliClient.activity.video.local

import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.VideoFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalCacheScanRowsTest {
    private fun video(source: String? = null, progress: Long = 0) = LocalVideo().apply {
        title = "同名视频"
        externalRoot = source
        resumeMs = progress
    }

    @Test
    fun `缓存条目按标题和来源匹配且进度变化会刷新`() {
        val before = listOf(video(), video("/cache/other", 10))
        val same = listOf(video("/cache/other", 10), video())
        val changed = listOf(video("/cache/other", 20), video())
        assertFalse(LocalCacheScanRows.hasSnapshotDifference(emptyList(), before, emptyList(), emptyList(), same, emptyList()))
        assertTrue(LocalCacheScanRows.hasSnapshotDifference(emptyList(), before, emptyList(), emptyList(), changed, emptyList()))
    }

    @Test
    fun `时间相同但标记页或总时长变化也必须刷新`() {
        val before = video(progress = 10_000L).apply { resumePageIndex = 0; resumeDurationMs = 90_000L }
        val newPage = video(progress = 10_000L).apply { resumePageIndex = 1; resumeDurationMs = 90_000L }
        val newDuration = video(progress = 10_000L).apply { resumePageIndex = 0; resumeDurationMs = 120_000L }
        for (changed in listOf(newPage, newDuration)) {
            assertTrue(LocalCacheScanRows.hasSnapshotDifference(
                emptyList(), listOf(before), emptyList(), emptyList(), listOf(changed), emptyList()
            ))
        }
    }

    @Test
    fun `已知空夹只扫空集合而不存在的夹保留全量回退`() {
        assertEquals(emptySet<String>(), LocalCacheScanRows.folderScanTitles("现有夹", listOf(VideoFolder("现有夹")), emptyList()))
        assertNull(LocalCacheScanRows.folderScanTitles("不存在的夹", listOf(VideoFolder("现有夹")), emptyList()))
    }
}
