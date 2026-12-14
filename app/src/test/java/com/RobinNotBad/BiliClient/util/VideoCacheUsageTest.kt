package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * [VideoCacheUsage] 的纯函数单测：验「只算默认目录」这条口径（目录 → 字节数与条数）。
 *
 * 覆盖三种基本形态（空目录 / 多个条目 / 非缓存文件与缓存条目共存），外加两条安全闸：
 * 多 P 合集只算一条、扫描预算用完要标成「约数」。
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
        val usage = VideoCacheUsage.usage(root)
        assertEquals(0L, usage.bytes)
        assertEquals(0, usage.entries)
        assertFalse(usage.approximate)
    }

    @Test
    fun usage_nullOrMissingRootIsZero() {
        val missing = File(temp.root, "not-created")
        assertEquals(0, VideoCacheUsage.usage(null).entries)
        assertEquals(0L, VideoCacheUsage.usage(missing).bytes)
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

        val usage = VideoCacheUsage.usage(root)
        assertEquals(2, usage.entries)
        assertEquals(1088L + 12 + 8 + 256, usage.bytes)
        assertFalse(usage.approximate)
    }

    @Test
    fun usage_collectionCountsAsOneEntry() {
        val root = temp.newFolder("video")
        val collection = entry(root, "ss123")
        writeFile(File(collection, "1/video.mp4"), 100)
        writeFile(File(collection, "2/video.mp4"), 200)
        writeFile(File(collection, "cover.png"), 5)

        val usage = VideoCacheUsage.usage(root)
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

        val usage = VideoCacheUsage.usage(root)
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

        val usage = VideoCacheUsage.usage(root)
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

        val usage = VideoCacheUsage.usage(root)
        assertEquals(1, usage.entries)
        // 成品 40 字节 + 续播元数据 4 字节：条目里所有文件都算占用，只有下载中那条整条不算
        assertEquals(44L, usage.bytes)
    }

    @Test
    fun scan_returnsEntriesWithBytes() {
        val root = temp.newFolder("video")
        writeFile(File(entry(root, "av1"), "video.mp4"), 128)
        writeFile(File(entry(root, "av2"), "video.mp4"), 64)

        val result = VideoCacheUsage.scan(root)
        assertEquals(2, result.entries.size)
        assertEquals(192L, result.bytes)
        assertTrue(result.entries.all { it.dir.isDirectory })
        assertTrue(result.entries.all { it.bytes > 0L })
    }

    // ------------------------------------------------------------ 扫描预算

    @Test
    fun scan_stopsAndMarksApproximateWhenFileBudgetRunsOut() {
        val root = temp.newFolder("video")
        for (i in 1..3) writeFile(File(entry(root, "av$i"), "video.mp4"), 10)

        // 预算只够数 2 个文件：结果只统计到一部分，并标成约数
        val result = VideoCacheUsage.scan(root, VideoCacheUsage.ScanBudget(maxFiles = 2, maxMillis = 60_000L))
        assertTrue(result.approximate)
        assertTrue(result.bytes < 30L)
    }

    @Test
    fun scan_marksApproximateWhenTimeBudgetRunsOut() {
        val root = temp.newFolder("video")
        val entryDir = entry(root, "av1")
        // 必须先有成品媒体文件，这个目录才算一条缓存条目（不然 measure 根本不会被调用，预算也就无从耗尽）
        writeFile(File(entryDir, "video.mp4"), 1)
        for (i in 1..80) writeFile(File(entryDir, "part$i.bin"), 1)

        // 假时钟：每问一次就往后跳 1 秒，文件数不设限 —— 只能靠限时提前收手
        var now = 0L
        val budget = VideoCacheUsage.ScanBudget(
            maxFiles = 10_000,
            maxMillis = 0L,
            clock = {
                now += 1_000L
                now
            }
        )
        val result = VideoCacheUsage.scan(root, budget)
        assertTrue(result.approximate)
    }

    // ------------------------------------------------------------ 工具

    private fun entry(root: File, name: String): File = File(root, name).also { it.mkdirs() }

    private fun writeFile(file: File, size: Int) {
        file.parentFile?.mkdirs()
        file.writeBytes(ByteArray(size))
    }
}
