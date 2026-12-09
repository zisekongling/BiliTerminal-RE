package com.RobinNotBad.BiliClient.util.recommend

import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.RecommendBatchPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * [RecommendBatchStore] 存档持久化、热缓存与异步竞态守卫单测（反馈 #502 追评 #599）。
 */
class RecommendBatchStoreTest {

    private lateinit var tempDir: File

    private fun card(index: Int) =
        VideoCard("标题$index", "UP$index", "1万", "", index.toLong(), "BV$index", "video")

    private fun snapshot(count: Int, page: Int = 5, cursor: String = "c-5", freshType: Int = 4) =
        RecommendBatchStore.Snapshot(
            cards = (1..count).map { card(it) },
            nextPage = page,
            appCursor = cursor,
            freshType = freshType,
            savedAt = 123456789L,
        )

    @Before
    fun setUp() {
        RecommendBatchStore.resetCacheForTest()
        tempDir = Files.createTempDirectory("recommend-batch-test").toFile()
    }

    @After
    fun tearDown() {
        RecommendBatchStore.resetCacheForTest()
        tempDir.deleteRecursively()
    }

    @Test
    fun persistAndColdLoadRoundTrip() {
        val queued = mutableListOf<Runnable>()
        RecommendBatchStore.persistAsyncToDir(tempDir, snapshot(3, page = 7, cursor = "idx-7", freshType = 3)) {
            queued += it
        }
        assertEquals(1, queued.size)
        queued[0].run()

        // 模拟应用进程重启（清空热缓存，强制从磁盘反序列化）
        RecommendBatchStore.resetCacheForTest()
        val loaded = RecommendBatchStore.loadFromDir(tempDir)
        assertNotNull(loaded)
        assertEquals(3, loaded!!.cards.size)
        assertEquals("BV1", loaded.cards[0].bvid)
        assertEquals("BV3", loaded.cards[2].bvid)
        assertEquals(7, loaded.nextPage)
        assertEquals("idx-7", loaded.appCursor)
        assertEquals(3, loaded.freshType)
        assertEquals(123456789L, loaded.savedAt)
    }

    @Test
    fun emptySnapshotDoesNotOverwriteExistingArchive() {
        RecommendBatchStore.persistAsyncToDir(tempDir, snapshot(2, page = 9)) { it.run() }
        RecommendBatchStore.persistAsyncToDir(tempDir, snapshot(0, page = 10)) { it.run() }

        RecommendBatchStore.resetCacheForTest()
        val loaded = RecommendBatchStore.loadFromDir(tempDir)
        assertNotNull(loaded)
        assertEquals(2, loaded!!.cards.size)
        assertEquals(9, loaded.nextPage)
    }

    @Test
    fun oversizedSnapshotIsTruncatedToPolicyLimit() {
        val total = RecommendBatchPolicy.MAX_CARDS + 15
        RecommendBatchStore.persistAsyncToDir(tempDir, snapshot(total)) { it.run() }

        RecommendBatchStore.resetCacheForTest()
        val loaded = RecommendBatchStore.loadFromDir(tempDir)
        assertNotNull(loaded)
        assertEquals(RecommendBatchPolicy.MAX_CARDS, loaded!!.cards.size)
        assertEquals("BV1", loaded.cards.first().bvid)
        assertEquals("BV${RecommendBatchPolicy.MAX_CARDS}", loaded.cards.last().bvid)
    }

    @Test
    fun persistAsyncHitsHotCacheBeforeDiskWriteExecutes() {
        val pending = mutableListOf<Runnable>()
        RecommendBatchStore.persistAsyncToDir(tempDir, snapshot(4, page = 12)) { pending += it }

        // 写盘尚未跑之前，读入口应直接命中热缓存
        val hotLoaded = RecommendBatchStore.loadFromDir(tempDir)
        assertNotNull(hotLoaded)
        assertEquals(4, hotLoaded!!.cards.size)
        assertEquals(12, hotLoaded.nextPage)

        // 执行写盘后冷启动也能读出同一批
        pending.single().run()
        RecommendBatchStore.resetCacheForTest()
        val diskLoaded = RecommendBatchStore.loadFromDir(tempDir)
        assertNotNull(diskLoaded)
        assertEquals(4, diskLoaded!!.cards.size)
        assertEquals(12, diskLoaded.nextPage)
    }

    @Test
    fun clearInvalidatesStalePendingAsyncWrite() {
        val pending = mutableListOf<Runnable>()
        RecommendBatchStore.persistAsyncToDir(tempDir, snapshot(5, page = 20)) { pending += it }

        // 用户点了「回到上一批」清空存档，随后早先排队的写盘任务才跑起来
        RecommendBatchStore.clearInDir(tempDir)
        pending.single().run()

        // 无论热缓存还是重新从盘读，都必须为空
        assertNull(RecommendBatchStore.loadFromDir(tempDir))
        RecommendBatchStore.resetCacheForTest()
        assertNull(RecommendBatchStore.loadFromDir(tempDir))
    }
}
