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

    @Test
    fun missingArchiveColdLoadReturnsNull() {
        var callbackCalled = false
        var result: RecommendBatchStore.Snapshot? = snapshot(1)
        val pending = mutableListOf<Runnable>()
        val hit = RecommendBatchStore.loadAsyncFromDir(tempDir, { pending += it }) {
            callbackCalled = true
            result = it
        }
        assertEquals(false, hit)
        assertEquals(1, pending.size)
        pending.single().run()
        assertEquals(true, callbackCalled)
        assertNull(result)
        assertEquals(true, RecommendBatchStore.isCacheInitialized())
        assertNull(RecommendBatchStore.peekCached())
    }

    @Test
    fun rebuildingBeforeTheColdReadFinishesNotifiesBothPages() {
        RecommendBatchStore.persistAsyncToDir(tempDir, snapshot(2, page = 11, cursor = "saved")) { it.run() }
        RecommendBatchStore.resetCacheForTest()

        val pending = mutableListOf<Runnable>()
        val pages = mutableListOf<Pair<String, Int?>>()
        assertEquals(false, RecommendBatchStore.loadAsyncFromDir(tempDir, { pending += it }) {
            pages += "old" to it?.nextPage
        })
        assertEquals(false, RecommendBatchStore.loadAsyncFromDir(tempDir, { pending += it }) {
            pages += "recreated" to it?.nextPage
        })

        pending.single().run()
        assertEquals(listOf("old" to 11, "recreated" to 11), pages)
        assertEquals("saved", RecommendBatchStore.peekCached()?.appCursor)
    }

    @Test
    fun allColdWaitersAreAlsoNotifiedWhenThereIsNoArchive() {
        val pending = mutableListOf<Runnable>()
        val results = mutableListOf<RecommendBatchStore.Snapshot?>()
        repeat(2) {
            assertEquals(false, RecommendBatchStore.loadAsyncFromDir(tempDir, { pending += it }) { loaded ->
                results += loaded
            })
        }
        pending.single().run()
        assertEquals(listOf(null, null), results)
    }

    @Test
    fun clearingBetweenCallbacksPreventsNotifyingRemainingOldWaiters() {
        RecommendBatchStore.persistAsyncToDir(tempDir, snapshot(2, page = 11)) { it.run() }
        RecommendBatchStore.resetCacheForTest()

        val pending = mutableListOf<Runnable>()
        val pages = mutableListOf<Int?>()
        RecommendBatchStore.loadAsyncFromDir(tempDir, { pending += it }) {
            pages += it?.nextPage
            RecommendBatchStore.clearInDir(tempDir)
        }
        RecommendBatchStore.loadAsyncFromDir(tempDir, { pending += it }) {
            pages += it?.nextPage
        }
        pending.single().run()
        assertEquals(listOf(11), pages)
        assertNull(RecommendBatchStore.peekCached())
    }

    @Test
    fun corruptArchiveIsDiscardedAndDeleted() {
        val file = File(tempDir, "recommend_prev_batch.bin")
        file.writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x04))
        assertEquals(true, file.exists())

        val loaded = RecommendBatchStore.loadFromDir(tempDir)
        assertNull(loaded)
        assertEquals(false, file.exists())
    }

    @Test
    fun pendingAsyncWriteDoesNotBlockHotReadOrNextPersist() {
        val pending = mutableListOf<Runnable>()
        RecommendBatchStore.persistAsyncToDir(tempDir, snapshot(2, page = 3, cursor = "c-3")) {
            pending += it
        }
        // 第一笔写盘任务尚未执行（模拟慢写盘占用）
        assertEquals(2, RecommendBatchStore.loadFromDir(tempDir)?.cards?.size)

        // 再次提交新快照应立即返回并更新热缓存，且因串行队列复用 worker 不应额外启动第二条线程
        RecommendBatchStore.persistAsyncToDir(tempDir, snapshot(4, page = 8, cursor = "c-8")) {
            pending += it
        }
        assertEquals(1, pending.size)
        val hot = RecommendBatchStore.loadFromDir(tempDir)
        assertNotNull(hot)
        assertEquals(4, hot!!.cards.size)
        assertEquals(8, hot.nextPage)
        assertEquals("c-8", hot.appCursor)

        // 放行队列后，旧写被序号跳过，磁盘里只能是最新快照
        pending.single().run()
        RecommendBatchStore.resetCacheForTest()
        val disk = RecommendBatchStore.loadFromDir(tempDir)
        assertNotNull(disk)
        assertEquals(4, disk!!.cards.size)
        assertEquals(8, disk.nextPage)
        assertEquals("c-8", disk.appCursor)
    }

    @Test
    fun lateColdLoadCannotOverwriteNewerPersist() {
        // 先落盘旧存档
        RecommendBatchStore.persistAsyncToDir(tempDir, snapshot(2, page = 1, cursor = "old")) { it.run() }
        RecommendBatchStore.resetCacheForTest()

        val pending = mutableListOf<Runnable>()
        var coldCallbackFired = false
        val hit = RecommendBatchStore.loadAsyncFromDir(tempDir, { pending += it }) {
            coldCallbackFired = true
        }
        assertEquals(false, hit)

        // 冷读尚未完成时，用户刷新产生新快照
        val newer = snapshot(5, page = 99, cursor = "new")
        RecommendBatchStore.persistAsyncToDir(tempDir, newer) { pending += it }

        // 放行所有排队任务：迟到的冷读必须被丢弃，不能覆写新快照
        pending.forEach { it.run() }
        assertEquals(false, coldCallbackFired)
        val current = RecommendBatchStore.peekCached()
        assertNotNull(current)
        assertEquals(5, current!!.cards.size)
        assertEquals(99, current.nextPage)
        assertEquals("new", current.appCursor)
    }
}
