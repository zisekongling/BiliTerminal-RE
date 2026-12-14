package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.ViewPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

/**
 * [CacheSegmentFetcher] 的单测：覆盖普通投稿双源拉取、番剧不拉附加标注、
 * 单源失败保留旧数据、双源失败不破坏已有缓存与非法 id 早退。
 *
 * 附加标注那一路在公开侧只是一个「返回字符串载荷」的回调（[CacheSegmentFetcher.fetchAndSave]
 * 的 `fetchExt` 参数），所以这里用假载荷验证口径即可。
 */
class CacheSegmentFetcherTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun fetchAndSave_ugcFetchesBothSourcesWithDerivedBvid() {
        val dir = tempFolder.newFolder("ugc_video")
        var capturedBvid = ""
        val result = CacheSegmentFetcher.fetchAndSave(
            mediaDir = dir,
            aid = 170001L,
            cid = 279786L,
            isPgc = false,
            fetchViewPoints = { _, _ -> listOf(ViewPoint("第一章", 0, 60, 2, "", "")) },
            fetchExt = { bv, _ ->
                capturedBvid = bv
                "payload-1"
            },
            nowMs = { 5000L },
        )

        assertEquals("BV17x411w7KC", capturedBvid)
        assertTrue(result.anySucceeded)
        assertTrue(result.extOk)
        assertTrue(result.viewPointsOk)
        assertEquals(1, result.viewPointCount)

        val stored = CacheSegmentStore.read(dir)
        assertNotNull(stored)
        assertFalse(stored!!.isPgc)
        assertEquals("BV17x411w7KC", stored.bvid)
        assertEquals("payload-1", stored.extPayload)
        assertTrue(stored.extFetched)
        assertEquals(1, stored.viewPoints.size)
    }

    @Test
    fun fetchAndSave_pgcSkipsAdditionalPayloadAndSavesOpEd() {
        val dir = tempFolder.newFolder("pgc_ep1")
        var extCalled = false
        val result = CacheSegmentFetcher.fetchAndSave(
            mediaDir = dir,
            aid = 99999L,
            cid = 88888L,
            isPgc = true,
            fetchViewPoints = { _, _ ->
                listOf(
                    ViewPoint("片头", 0, 90, 1, "", ""),
                    ViewPoint("片尾", 1320, 1410, 2, "", ""),
                )
            },
            fetchExt = { _, _ ->
                extCalled = true
                "payload-should-not-be-used"
            },
        )

        assertFalse(extCalled)
        assertTrue(result.anySucceeded)
        assertFalse(result.extOk)
        assertTrue(result.viewPointsOk)
        assertEquals(2, result.viewPointCount)

        val stored = CacheSegmentStore.read(dir)
        assertNotNull(stored)
        assertTrue(stored!!.isPgc)
        assertEquals("", stored.bvid)
        assertNull(stored.extPayload)
        assertEquals(2, stored.viewPoints.size)
    }

    @Test
    fun fetchAndSave_partialFailurePreservesExistingData() {
        val dir = tempFolder.newFolder("partial_fail")
        // 先写一份完整的旧缓存（两路都成功）
        CacheSegmentFetcher.fetchAndSave(
            mediaDir = dir,
            aid = 170001L,
            cid = 279786L,
            isPgc = false,
            fetchViewPoints = { _, _ -> listOf(ViewPoint("旧章节", 0, 50, 2, "", "")) },
            fetchExt = { _, _ -> "payload-old" },
        )

        // 刷新时附加标注那一路失败（抛异常），view_points 正常返回新数据
        val refresh = CacheSegmentFetcher.fetchAndSave(
            mediaDir = dir,
            aid = 170001L,
            cid = 279786L,
            isPgc = false,
            fetchViewPoints = { _, _ -> listOf(ViewPoint("新章节", 0, 60, 2, "", "")) },
            fetchExt = { _, _ -> throw IOException("timeout") },
        )

        assertTrue(refresh.anySucceeded)
        assertFalse(refresh.extOk)
        assertTrue(refresh.viewPointsOk)
        assertEquals(1, refresh.viewPointCount)

        val stored = CacheSegmentStore.read(dir)!!
        assertEquals("payload-old", stored.extPayload)
        assertEquals("新章节", stored.viewPoints[0].content)
    }

    @Test
    fun fetchAndSave_bothFailedDoesNotWriteOrOverwrite() {
        val dir = tempFolder.newFolder("both_fail")
        val result = CacheSegmentFetcher.fetchAndSave(
            mediaDir = dir,
            aid = 170001L,
            cid = 279786L,
            isPgc = false,
            fetchViewPoints = { _, _ -> throw IOException("net down") },
            fetchExt = { _, _ -> throw IOException("annotations down") },
        )

        assertFalse(result.anySucceeded)
        assertFalse(result.written)
        assertNull(CacheSegmentStore.read(dir))
    }

    @Test
    fun fetchAndSave_invalidIdsReturnImmediatelyWithoutCallingApis() {
        val dir = tempFolder.newFolder("invalid_ids")
        var called = false
        val result = CacheSegmentFetcher.fetchAndSave(
            mediaDir = dir,
            aid = 0L,
            cid = 123L,
            isPgc = false,
            fetchViewPoints = { _, _ -> called = true; emptyList() },
            fetchExt = { _, _ -> called = true; "payload" },
        )

        assertFalse(called)
        assertFalse(result.anySucceeded)
        assertNull(CacheSegmentStore.read(dir))
    }
}
