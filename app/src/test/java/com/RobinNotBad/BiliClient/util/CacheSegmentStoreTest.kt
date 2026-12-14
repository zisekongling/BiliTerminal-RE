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
import java.io.File

/**
 * [CacheSegmentStore] 的单测：验证原始片段标记的读写往返、损坏容错与部分刷新合并口径。
 *
 * 附加标注（`extPayload`）在公开侧只是**不透传格式的字符串载荷**，所以这里只用几个假串
 * 验证「原样进、原样出」，不涉及它的内部结构。
 */
class CacheSegmentStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun writeAndRead_roundTripPreservesPayloadAndViewPoints() {
        val dir = tempFolder.newFolder("video_1")
        val original = CacheSegmentStore.CachedSegments(
            aid = 170001L,
            cid = 279786L,
            bvid = "BV17x411w7KC",
            isPgc = false,
            updatedAt = 1700000000123L,
            extFetched = true,
            extPayload = "payload-a",
            viewPointsFetched = true,
            viewPoints = listOf(
                ViewPoint("片头", 0, 90, 1, "https://example.com/1.jpg", ""),
                ViewPoint("正片章节", 90, 240, 2, "", "https://example.com/logo.png"),
            ),
        )

        assertTrue(CacheSegmentStore.write(dir, original))
        val loaded = requireNotNull(CacheSegmentStore.read(dir))
        assertNotNull(loaded)

        assertEquals(original.aid, loaded.aid)
        assertEquals(original.cid, loaded.cid)
        assertEquals(original.bvid, loaded.bvid)
        assertFalse(loaded.isPgc)
        assertEquals(original.updatedAt, loaded.updatedAt)
        assertTrue(loaded.extFetched)
        assertEquals("payload-a", loaded.extPayload)
        assertTrue(loaded.viewPointsFetched)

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
        val oldVp = listOf(ViewPoint("OP", 0, 90, 1, "", ""))
        val existing = CacheSegmentStore.CachedSegments(
            aid = 10L,
            cid = 100L,
            bvid = "BV17x411w7KC",
            isPgc = false,
            updatedAt = 1000L,
            extFetched = true,
            extPayload = "payload-old",
            viewPointsFetched = true,
            viewPoints = oldVp,
        )

        // 本次仅 view_points 更新成功，附加标注那一路失败（null）：应保留原有载荷
        val newVp = listOf(ViewPoint("新章节", 30, 80, 2, "", ""))
        val merged = CacheSegmentStore.merge(
            existing = existing,
            aid = 10L,
            cid = 100L,
            bvid = "BV17x411w7KC",
            isPgc = false,
            newExtPayload = null,
            newViewPoints = newVp,
            nowMs = 2000L,
        )

        assertTrue(merged.extFetched)
        assertEquals("payload-old", merged.extPayload)
        assertTrue(merged.viewPointsFetched)
        assertEquals(1, merged.viewPoints.size)
        assertEquals("新章节", merged.viewPoints[0].content)
        assertEquals(2000L, merged.updatedAt)
    }

    @Test
    fun merge_replacesPayloadWhenNewOneArrives() {
        val existing = CacheSegmentStore.CachedSegments(
            aid = 10L,
            cid = 100L,
            bvid = "BV17x411w7KC",
            updatedAt = 1000L,
            extFetched = true,
            extPayload = "payload-old",
        )

        val merged = CacheSegmentStore.merge(
            existing = existing,
            aid = 10L,
            cid = 100L,
            bvid = "BV17x411w7KC",
            isPgc = false,
            newExtPayload = "payload-new",
            newViewPoints = null,
            nowMs = 3000L,
        )

        assertEquals("payload-new", merged.extPayload)
        assertTrue(merged.extFetched)
        // 没有 view_points 结果时保留旧值（这里旧快照本来就没有）
        assertFalse(merged.viewPointsFetched)
        assertTrue(merged.viewPoints.isEmpty())
    }
}
