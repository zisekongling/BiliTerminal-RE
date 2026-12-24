package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * [VideoCacheUsage] 的纯函数单测：验「只算默认目录」这条口径（目录 → 字节数与条数）。
 *
 * 覆盖三种基本形态（空目录 / 多个条目 / 非缓存文件与缓存条目共存），外加两条安全闸：
 * 多 P 合集只算一条、扫描预算用完保留进度并继续。
 *
 * 判据与缓存列表页共用 [CacheMediaPolicy]，所以这里顺便把「只有封面不算一条」「下载中不算一条」
 * 这两个最容易写反的用例钉住。全部用 [TemporaryFolder] 造真实目录，不依赖 Android 环境。
 */
class VideoCacheUsageTest {

    @get:Rule
    val temp = TemporaryFolder()

    // ------------------------------------------------------------ 基本口径

    @Test
    fun usage_emptyRootIsZero() {
        val root = temp.newFolder("video")
        val usage = runBlocking { VideoCacheUsage.usage(root) }
        assertEquals(0L, usage.bytes)
        assertEquals(0, usage.entries)
    }

    @Test
    fun usage_nullOrMissingRootIsZero() {
        val missing = File(temp.root, "not-created")
        assertEquals(0, runBlocking { VideoCacheUsage.usage(null) }.entries)
        assertEquals(0L, runBlocking { VideoCacheUsage.usage(missing) }.bytes)
    }

    @Test
    fun usage_sumsMultipleEntries() {
        val root = temp.newFolder("video")
        // 单文件条目：1088（video）+ 12（弹幕）+ 8（封面）
        writeFile(File(entry(root, "av1"), "video.mp4"), 1088)
        writeFile(File(entry(root, "av1"), "danmaku.xml"), 12)
        writeFile(File(entry(root, "av1"), "cover.png"), 8)
        // 仅音频条目：256
        writeFile(File(entry(root, "av2"), "audio.m4a"), 256)

        val usage = runBlocking { VideoCacheUsage.usage(root) }
        assertEquals(2, usage.entries)
        assertEquals(1088L + 12 + 8 + 256, usage.bytes)
    }

    @Test
    fun usage_collectionCountsAsOneEntry() {
        val root = temp.newFolder("video")
        val collection = entry(root, "ss123")
        writeFile(File(collection, "1/video.mp4"), 100)
        writeFile(File(collection, "2/video.mp4"), 200)
        writeFile(File(collection, "cover.png"), 5)

        val usage = runBlocking { VideoCacheUsage.usage(root) }
        assertEquals(1, usage.entries)
        assertEquals(305L, usage.bytes)
    }

    // ------------------------------------------------------------ 非缓存文件共存

    @Test
    fun usage_ignoresFilesBesideEntries() {
        val root = temp.newFolder("video")
        // 根下的裸文件（.nomedia、说明文件之类）不属于任何条目，一分都不算
        writeFile(File(root, ".nomedia"), 4)
        writeFile(File(root, "readme.txt"), 1024)
        writeFile(File(entry(root, "av1"), "video.mp4"), 64)

        val usage = runBlocking { VideoCacheUsage.usage(root) }
        assertEquals(1, usage.entries)
        assertEquals(64L, usage.bytes)
    }

    @Test
    fun usage_ignoresFolderWithoutMedia() {
        val root = temp.newFolder("video")
        // 只有封面 / 弹幕 / 分页序，没有成品媒体文件：缓存列表里本来也不显示这种目录
        val empty = entry(root, "half-written")
        writeFile(File(empty, "cover.png"), 10)
        writeFile(File(empty, "danmaku.xml"), 10)
        writeFile(File(empty, ".page_order.json"), 10)
        writeFile(File(entry(root, "av1"), "video.mp4"), 32)

        val usage = runBlocking { VideoCacheUsage.usage(root) }
        assertEquals(1, usage.entries)
        assertEquals(32L, usage.bytes)
    }

    @Test
    fun usage_ignoresDownloadingEntry() {
        val root = temp.newFolder("video")
        // 有成品但还挂着 .DOWNLOADING：下载中，既不算条目也不该被清理
        val downloading = entry(root, "downloading")
        writeFile(File(downloading, "video.mp4"), 500)
        writeFile(File(downloading, ".DOWNLOADING"), 1)
        // .quality / .resume 这类元数据在成品条目里属于正常残留，不影响判定
        val done = entry(root, "done")
        writeFile(File(done, "video.mp4"), 40)
        writeFile(File(done, "video.mp4.resume"), 4)

        val usage = runBlocking { VideoCacheUsage.usage(root) }
        assertEquals(1, usage.entries)
        // 成品 40 字节 + 续播元数据 4 字节：条目里所有文件都算占用，只有下载中那条整条不算
        assertEquals(44L, usage.bytes)
    }

    // ------------------------------------------------------------ 分片与取消

    @Test
    fun fileBudgetResumesInside75PageAudioBookWithNoLostOrDoubleCountedBytes() = runBlocking {
        val root = temp.newFolder("video")
        val book = entry(root, "book")
        val pageBytes = 15_142_792L // 稀疏文件，仅设长度；不写入 1 GiB 的媒体数据
        for (i in 1..75) {
            val page = entry(book, i.toString())
            RandomAccessFile(File(page, "audio.m4a"), "rw").use { it.setLength(pageBytes) }
        }
        writeFile(File(entry(root, "other"), "video.mp4"), 123)
        val updates = mutableListOf<VideoCacheUsage.Usage>()
        val result = VideoCacheUsage.usage(root, VideoCacheUsage.Slice(17, Long.MAX_VALUE)) {
            updates += it
        }
        assertTrue(updates.size > 2)
        assertTrue(updates.any { it.bytes in 1 until (pageBytes * 75) })
        assertTrue(updates.zipWithNext().all { (a, b) -> a.bytes <= b.bytes && a.entries <= b.entries })
        assertEquals(2, result.entries)
        assertEquals(75 * pageBytes + 123L, result.bytes)
    }

    @Test
    fun timeBudgetYieldsEvenWhenNoFileCountsAndStillFinishes() = runBlocking {
        val root = temp.newFolder("video")
        repeat(30) { writeFile(File(entry(root, "empty$it"), "cover.png"), 1) }
        writeFile(File(entry(root, "complete"), "audio.m4a"), 40)
        var time = 0L
        var slices = 0
        val result = VideoCacheUsage.usage(root, VideoCacheUsage.Slice(Int.MAX_VALUE, 12) { ++time }) {
            slices++
        }
        assertTrue(slices > 1)
        assertEquals(VideoCacheUsage.Usage(40, 1), result)
    }

    @Test
    fun cancelledScanNeverReturnsPartialAsFinalAndNextScanReadsNewRootContent() = runBlocking {
        val root = temp.newFolder("video")
        val file = File(entry(root, "one"), "audio.m4a")
        writeFile(file, 17)
        var completed = false
        val firstSlice = CompletableDeferred<Unit>()
        val job = launch {
            VideoCacheUsage.usage(root, VideoCacheUsage.Slice(1)) {
                firstSlice.complete(Unit)
                awaitCancellation()
            }
            completed = true
        }
        firstSlice.await()
        job.cancelAndJoin()
        assertFalse(completed)
        writeFile(file, 31)
        assertEquals(VideoCacheUsage.Usage(31, 1), VideoCacheUsage.usage(root))
    }

    // ------------------------------------------------------------ 工具

    private fun entry(root: File, name: String): File = File(root, name).also { it.mkdirs() }

    private fun writeFile(file: File, size: Int) {
        file.parentFile?.mkdirs()
        file.writeBytes(ByteArray(size))
    }
}
