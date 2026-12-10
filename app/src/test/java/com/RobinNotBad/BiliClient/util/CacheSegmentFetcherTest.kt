package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.api.SponsorBlockApi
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
 * [CacheSegmentFetcher] 的单测：覆盖普通投稿双源拉取、番剧跳过 SponsorBlock、
 * 单源失败保留旧数据、双源失败不破坏已有缓存与非法 id 早退。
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
            fetchSponsor = { bv, cid ->
                capturedBvid = bv
                listOf(SponsorBlockApi.RawSegment(cid, "sponsor", "skip", 10.0, 30.0, 200.0, 5, "uuid-1"))
            },
            nowMs = { 5000L },
        )

        assertEquals("BV17x411w7KC", capturedBvid)
        assertTrue(result.anySucceeded)
        assertTrue(result.sponsorOk)
        assertTrue(result.viewPointsOk)
        assertEquals(1, result.sponsorCount)
        assertEquals(1, result.viewPointCount)

        val stored = CacheSegmentStore.read(dir)
        assertNotNull(stored)
        assertFalse(stored!!.isPgc)
        assertEquals("BV17x411w7KC", stored.bvid)
        assertEquals(1, stored.sponsorSegments.size)
        assertEquals(1, stored.viewPoints.size)
    }

    @Test
    fun fetchAndSave_pgcSkipsSponsorBlockAndSavesOpEd() {
        val dir = tempFolder.newFolder("pgc_ep1")
        var sponsorCalled = false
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
            fetchSponsor = { _, _ ->
                sponsorCalled = true
                emptyList()
            },
        )

        assertFalse(sponsorCalled)
        assertTrue(result.anySucceeded)
        assertFalse(result.sponsorOk)
        assertTrue(result.viewPointsOk)
        assertEquals(0, result.sponsorCount)
        assertEquals(2, result.viewPointCount)

        val stored = CacheSegmentStore.read(dir)
        assertNotNull(stored)
        assertTrue(stored!!.isPgc)
        assertEquals("", stored.bvid)
        assertEquals(2, stored.viewPoints.size)
    }

    @Test
    fun fetchAndSave_partialFailurePreservesExistingData() {
        val dir = tempFolder.newFolder("partial_fail")
        // 先写一份完整的旧缓存
        CacheSegmentFetcher.fetchAndSave(
            mediaDir = dir,
            aid = 170001L,
            cid = 279786L,
            isPgc = false,
            fetchViewPoints = { _, _ -> listOf(ViewPoint("旧章节", 0, 50, 2, "", "")) },
            fetchSponsor = { _, cid ->
                listOf(SponsorBlockApi.RawSegment(cid, "sponsor", "skip", 5.0, 15.0, 120.0, 4, "u-old"))
            },
        )

        // 刷新时 SponsorBlock 挂了，但 viewPoints 正常返回新数据
        val refresh = CacheSegmentFetcher.fetchAndSave(
            mediaDir = dir,
            aid = 170001L,
            cid = 279786L,
            isPgc = false,
            fetchViewPoints = { _, _ -> listOf(ViewPoint("新章节", 0, 60, 2, "", "")) },
            fetchSponsor = { _, _ -> throw IOException("timeout") },
        )

        assertTrue(refresh.anySucceeded)
        assertFalse(refresh.sponsorOk)
        assertTrue(refresh.viewPointsOk)
        assertEquals(1, refresh.sponsorCount)
        assertEquals(1, refresh.viewPointCount)

        val stored = CacheSegmentStore.read(dir)!!
        assertEquals("u-old", stored.sponsorSegments[0].uuid)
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
            fetchSponsor = { _, _ -> throw IOException("sb down") },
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
            fetchSponsor = { _, _ -> called = true; emptyList() },
        )

        assertFalse(called)
        assertFalse(result.anySucceeded)
        assertNull(CacheSegmentStore.read(dir))
    }
}
