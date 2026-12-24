package com.RobinNotBad.BiliClient.util.display

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 本地队列的单测：入队 / 内容去重 / 认领与回收 / 指数退避 / 撤回清空。
 *
 * 用临时目录跑，不碰 android.*。
 */
class DisplaySampleQueueTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("display-queue-test").toFile()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun payload(tag: String) = "{\"schemaVersion\":1,\"sampleId\":\"$tag\",\"device\":{\"category\":\"watch\"}}"

    private fun save(key: String, tag: String = key) =
        DisplaySampleQueue.save(dir, DisplaySampleQueue.KIND_SAMPLE, key, payload(tag))

    // ==================== 入队与去重 ====================

    @Test
    fun 入队后能原样读回() {
        val result = save("key-1", "a")
        assertNotNull(result.file)
        assertFalse(result.duplicate)
        assertNull(result.error)
        val entry = DisplaySampleQueue.read(result.file)
        assertNotNull(entry)
        assertEquals(DisplaySampleQueue.KIND_SAMPLE, entry!!.kind)
        assertEquals("key-1", entry.key)
        assertEquals(payload("a"), entry.payload)
        assertEquals(0, entry.attempts)
        assertEquals(0L, entry.nextAttemptAt)
        assertEquals(1, DisplaySampleQueue.pendingCount(dir))
    }

    @Test
    fun 同一份内容键不重复入队() {
        val first = save("same-key", "a")
        val second = save("same-key", "b")
        assertFalse(first.duplicate)
        assertTrue("同内容键应判为重复", second.duplicate)
        assertNull("重复时不该写新文件", second.file)
        assertEquals(1, DisplaySampleQueue.pendingCount(dir))
    }

    @Test
    fun 正在上传的条目也算重复() {
        val first = save("same-key", "a")
        val claimed = DisplaySampleQueue.claim(first.file)
        assertNotNull(claimed)
        val second = save("same-key", "b")
        assertTrue(second.duplicate)
    }

    @Test
    fun 不同内容键各入各的() {
        save("key-1", "a")
        save("key-2", "b")
        assertEquals(2, DisplaySampleQueue.pendingCount(dir))
    }

    @Test
    fun 体积超限不入队() {
        val huge = "x".repeat(DisplaySamplePayload.MAX_BYTES + 10)
        val result = DisplaySampleQueue.save(dir, DisplaySampleQueue.KIND_SAMPLE, "big", huge)
        assertNull(result.file)
        assertFalse(result.duplicate)
        assertTrue("应当给出可读原因：${result.error}", !result.error.isNullOrBlank())
        assertEquals(0, DisplaySampleQueue.pendingCount(dir))
    }

    @Test
    fun 空报文不入队() {
        val result = DisplaySampleQueue.save(dir, DisplaySampleQueue.KIND_SAMPLE, "empty", "  ")
        assertNull(result.file)
        assertTrue(!result.error.isNullOrBlank())
    }

    @Test
    fun 没有目录时给出可读原因() {
        val result = DisplaySampleQueue.save(null, DisplaySampleQueue.KIND_SAMPLE, "k", payload("a"))
        assertNull(result.file)
        assertTrue(!result.error.isNullOrBlank())
    }

    // ==================== 认领与回收 ====================

    @Test
    fun 认领后不在待传列表里() {
        val saved = save("key-1", "a")
        val claimed = DisplaySampleQueue.claim(saved.file)
        assertNotNull(claimed)
        assertTrue(claimed!!.name.endsWith(DisplaySampleQueue.INFLIGHT_SUFFIX))
        assertEquals(0, DisplaySampleQueue.pendingCount(dir))
        // 同一份不能被两条路径同时认领
        assertNull(DisplaySampleQueue.claim(saved.file))
    }

    @Test
    fun 归还后回到队列() {
        val saved = save("key-1", "a")
        val claimed = DisplaySampleQueue.claim(saved.file)
        assertTrue(DisplaySampleQueue.release(claimed))
        assertEquals(1, DisplaySampleQueue.pendingCount(dir))
    }

    @Test
    fun 过期认领被回收() {
        val saved = save("key-1", "a")
        DisplaySampleQueue.claim(saved.file)
        val now = System.currentTimeMillis()
        // 还没超时：不回收
        assertEquals(0, DisplaySampleQueue.recoverStaleInflight(dir, now))
        // 超过阈值：回收一条
        val recovered = DisplaySampleQueue.recoverStaleInflight(
            dir,
            now = now + DisplaySampleQueue.STALE_INFLIGHT_MS + 1000
        )
        assertEquals(1, recovered)
        assertEquals(1, DisplaySampleQueue.pendingCount(dir))
    }

    @Test
    fun 坏文件读不出来() {
        val bad = File(dir, "bad.json")
        bad.writeText("这不是 JSON", Charsets.UTF_8)
        assertNull(DisplaySampleQueue.read(bad))
        val empty = File(dir, "empty.json")
        empty.writeText("", Charsets.UTF_8)
        assertNull(DisplaySampleQueue.read(empty))
        assertNull(DisplaySampleQueue.read(File(dir, "不存在.json")))
    }

    // ==================== 退避与丢弃 ====================

    @Test
    fun 失败后记次数与退避时间() {
        val saved = save("key-1", "a")
        val file = saved.file!!
        val result = DisplaySampleQueue.markFailure(file, now = 10_000L)
        assertTrue(result is DisplaySampleQueue.FailureResult.Retry)
        val entry = DisplaySampleQueue.read(file)!!
        assertEquals(1, entry.attempts)
        assertEquals(10_000L + DisplaySampleQueue.BASE_BACKOFF_MS, entry.nextAttemptAt)
        // 次数写回后内容键不变，仍然算同一条
        assertEquals("key-1", entry.key)
        assertEquals(payload("a"), entry.payload)
    }

    @Test
    fun 次数用尽就丢弃() {
        val file = save("key-1", "a").file!!
        var last: DisplaySampleQueue.FailureResult? = null
        for (i in 1..DisplaySampleQueue.MAX_ATTEMPTS) {
            last = DisplaySampleQueue.markFailure(file, now = 1000L * i)
        }
        assertTrue("第 ${DisplaySampleQueue.MAX_ATTEMPTS} 次失败应当丢弃", last is DisplaySampleQueue.FailureResult.Discarded)
        assertFalse(file.exists())
        assertEquals(0, DisplaySampleQueue.pendingCount(dir))
    }

    @Test
    fun 坏文件记失败时返回不可读() {
        val bad = File(dir, "bad.json")
        bad.writeText("这不是 JSON", Charsets.UTF_8)
        assertTrue(DisplaySampleQueue.markFailure(bad) is DisplaySampleQueue.FailureResult.Unreadable)
    }

    @Test
    fun 退避时间递增且有上限() {
        assertEquals(DisplaySampleQueue.BASE_BACKOFF_MS, DisplaySampleQueue.backoffMs(1))
        assertEquals(DisplaySampleQueue.BASE_BACKOFF_MS * 2, DisplaySampleQueue.backoffMs(2))
        assertEquals(DisplaySampleQueue.BASE_BACKOFF_MS * 4, DisplaySampleQueue.backoffMs(3))
        assertEquals(DisplaySampleQueue.MAX_BACKOFF_MS, DisplaySampleQueue.backoffMs(30))
        // attempts 不会小于 1（markFailure 总是从 1 起算），真传进来也按基数处理，不越界
        assertEquals(DisplaySampleQueue.BASE_BACKOFF_MS, DisplaySampleQueue.backoffMs(0))
    }

    // ==================== 撤回清空 ====================

    @Test
    fun 撤回授权清空队列() {
        save("key-1", "a")
        save("key-2", "b")
        val third = save("key-3", "c")
        DisplaySampleQueue.claim(third.file)
        val removed = DisplaySampleQueue.clear(dir)
        assertTrue("至少删掉三条（两条待传 + 一条认领中）", removed >= 3)
        assertEquals(0, DisplaySampleQueue.pendingCount(dir))
        assertEquals(0, dir.listFiles()?.size ?: 0)
        // 清空之后同一份几何可以重新入队（之前的去重记录已经跟着没了）
        assertFalse(save("key-1", "a").duplicate)
    }

    @Test
    fun 清空空目录不抛异常() {
        assertEquals(0, DisplaySampleQueue.clear(dir))
        assertEquals(0, DisplaySampleQueue.clear(null))
        assertEquals(0, DisplaySampleQueue.clear(File(dir, "不存在的子目录")))
    }

    // ==================== 条数上限 ====================

    @Test
    fun 超出条数上限删最旧的() {
        val files = ArrayList<File>()
        for (i in 1..5) {
            files += save("key-$i", "tag-$i").file!!
        }
        val base = System.currentTimeMillis() - 100_000L
        files.forEachIndexed { index, file -> file.setLastModified(base + index * 1000L) }
        DisplaySampleQueue.prune(dir, 3)
        val remaining = DisplaySampleQueue.list(dir)
        assertEquals(3, remaining.size)
        assertTrue(remaining.none { it.name == files[0].name })
        assertTrue(remaining.none { it.name == files[1].name })
        assertTrue(remaining.any { it.name == files[4].name })
    }

    @Test
    fun 保留指定的那条() {
        val files = ArrayList<File>()
        for (i in 1..4) {
            files += save("key-$i", "tag-$i").file!!
        }
        val base = System.currentTimeMillis() - 100_000L
        files.forEachIndexed { index, file -> file.setLastModified(base + index * 1000L) }
        DisplaySampleQueue.prune(dir, 2, keep = files[0])
        val remaining = DisplaySampleQueue.list(dir)
        assertEquals(2, remaining.size)
        assertTrue("点名的这条必须保住", remaining.any { it.name == files[0].name })
    }
}
