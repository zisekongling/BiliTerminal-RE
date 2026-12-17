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
    fun `已知空夹只扫空集合而不存在的夹保留全量回退`() {
        assertEquals(emptySet<String>(), LocalCacheScanRows.folderScanTitles("现有夹", listOf(VideoFolder("现有夹")), emptyList()))
        assertNull(LocalCacheScanRows.folderScanTitles("不存在的夹", listOf(VideoFolder("现有夹")), emptyList()))
    }
}
