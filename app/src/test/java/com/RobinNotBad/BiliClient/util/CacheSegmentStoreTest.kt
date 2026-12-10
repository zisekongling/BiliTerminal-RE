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
import java.io.File

/**
 * [CacheSegmentStore] 的单测：验证原始片段标记的读写往返、损坏容错与部分刷新合并口径。
 */
class CacheSegmentStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun writeAndRead_roundTripPreservesSponsorAndViewPoints() {
        val dir = tempFolder.newFolder("video_1")
        val original = CacheSegmentStore.CachedSegments(
            aid = 170001L,
            cid = 279786L,
            bvid = "BV17x411w7KC",
            isPgc = false,
            updatedAt = 1700000000123L,
            sponsorFetched = true,
            sponsorSegments = listOf(
                SponsorBlockApi.RawSegment(
                    cid = 279786L,
                    category = "sponsor",
                    actionType = "skip",
                    fromSec = 12.5,
                    toSec = 48.25,
                    videoDuration = 300.0,
                    votes = 7,
                    uuid = "abc123uuid",
                    locked = true,
                    hidden = false,
                ),
                SponsorBlockApi.RawSegment(
                    cid = 279786L,
                    category = "poi_highlight",
                    actionType = "poi",
                    fromSec = 90.0,
                    toSec = 90.0,
                    videoDuration = 300.0,
                    votes = 3,
                    uuid = "poi999",
                ),
                SponsorBlockApi.RawSegment(
                    cid = 279786L,
                    category = "selfpromo",
                    actionType = "full",
                    fromSec = 0.0,
                    toSec = 0.0,
                    videoDuration = 300.0,
                    votes = 1,
                ),
            ),
            viewPointsFetched = true,
            viewPoints = listOf(
                ViewPoint("片头", 0, 90, 1, "https://example.com/1.jpg", ""),
                ViewPoint("正片章节", 90, 240, 2, "", "https://example.com/logo.png"),
            ),
        )

        assertTrue(CacheSegmentStore.write(dir, original))
        val loaded = CacheSegmentStore.read(dir)
        assertNotNull(loaded)
        loaded!!

        assertEquals(original.aid, loaded.aid)
        assertEquals(original.cid, loaded.cid)
        assertEquals(original.bvid, loaded.bvid)
        assertFalse(loaded.isPgc)
        assertEquals(original.updatedAt, loaded.updatedAt)
        assertTrue(loaded.sponsorFetched)
        assertTrue(loaded.viewPointsFetched)
        assertEquals(3, loaded.sponsorSegments.size)
        assertEquals(original.sponsorSegments[0], loaded.sponsorSegments[0])
        assertEquals(original.sponsorSegments[1], loaded.sponsorSegments[1])
        assertEquals(original.sponsorSegments[2], loaded.sponsorSegments[2])

        assertEquals(2, loaded.viewPoints.size)
        assertEquals("片头", loaded.viewPoints[0].content)
        assertEquals(0, loaded.viewPoints[0].from)
        assertEquals(90, loaded.viewPoints[0].to)
        assertEquals(1, loaded.viewPoints[0].type)
        assertEquals("https://example.com/1.jpg", loaded.viewPoints[0].imgUrl)
        assertEquals("https://example.com/logo.png", loaded.viewPoints[1].logoUrl)
    }

    @Test
    fun read_missingOrCorruptFileReturnsNull() {
        val dir = tempFolder.newFolder("corrupt_video")
        assertNull(CacheSegmentStore.read(dir))

        val file = CacheSegmentStore.fileIn(dir)
        file.writeText("not-a-json", Charsets.UTF_8)
        assertNull(CacheSegmentStore.read(dir))

        file.writeText("   ", Charsets.UTF_8)
        assertNull(CacheSegmentStore.read(dir))
        assertNull(CacheSegmentStore.read(File(dir, "not_exist_dir")))
    }

    @Test
    fun merge_keepsExistingSideWhenOneSourceFails() {
        val oldSponsor = listOf(
            SponsorBlockApi.RawSegment(100L, "sponsor", "skip", 10.0, 20.0, 200.0, 2, "u1")
        )
        val oldVp = listOf(ViewPoint("OP", 0, 90, 1, "", ""))
        val existing = CacheSegmentStore.CachedSegments(
            aid = 10L,
            cid = 100L,
            bvid = "BV17x411w7KC",
            isPgc = false,
            updatedAt = 1000L,
            sponsorFetched = true,
            sponsorSegments = oldSponsor,
            viewPointsFetched = true,
            viewPoints = oldVp,
        )

        // 本次仅 viewPoints 更新成功，SponsorBlock 失败（null）：应保留原有 sponsorSegments
        val newVp = listOf(ViewPoint("新章节", 30, 80, 2, "", ""))
        val merged = CacheSegmentStore.merge(
            existing = existing,
            aid = 10L,
            cid = 100L,
            bvid = "BV17x411w7KC",
            isPgc = false,
            newSponsorSegments = null,
            newViewPoints = newVp,
            nowMs = 2000L,
        )

        assertTrue(merged.sponsorFetched)
        assertEquals(oldSponsor, merged.sponsorSegments)
        assertTrue(merged.viewPointsFetched)
        assertEquals(1, merged.viewPoints.size)
        assertEquals("新章节", merged.viewPoints[0].content)
        assertEquals(2000L, merged.updatedAt)
    }
}
