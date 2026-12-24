package com.RobinNotBad.BiliClient.util

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException

/** 存储页只读统计：只扫当前根；已完成的单集（含纯音频）或多 P 合集各算一项。 */
object VideoCacheUsage {
    data class Usage(val bytes: Long = 0L, val entries: Int = 0)

    /** 每片最多处理这些条目或用这么长时间（不含不可分割的一次文件系统调用）。 */
    internal class Slice(
        private val maxVisits: Int = 1024,
        private val maxMillis: Long = 250,
        private val clockMillis: () -> Long = { System.nanoTime() / 1_000_000 }
    ) {
        private var started = clockMillis()
        private var visits = 0
        fun due(): Boolean = ++visits >= maxVisits || clockMillis() - started >= maxMillis
        fun reset() { visits = 0; started = clockMillis() }
    }

    /**
     * 协程挂起时保留枚举位置、当前合集和累计字节；不会从头重扫或把某一片当最终总量。
     * 调用方负责在 IO 线程启动；取消、目录不可读时不返回一个看似完整的结果。
     */
    internal suspend fun usage(
        root: File?,
        slice: Slice = Slice(),
        onProgress: suspend (Usage) -> Unit = {}
    ): Usage {
        if (root == null || !root.exists()) return Usage()
        val base = root.canonicalFile // /sdcard 等系统根别名只解析一次
        val context = currentCoroutineContext()
        var bytes = 0L
        var entries = 0
        suspend fun checkpoint() {
            context.ensureActive()
            if (slice.due()) {
                onProgress(Usage(bytes, entries))
                delay(16) // 释放 IO 线程，给低配手表的其它读写留出时间
                slice.reset()
            }
        }
        fun children(dir: File): Array<File> =
            dir.listFiles() ?: throw IOException("无法读取缓存目录")

        // 判定和旧口径一致：下载中不算，成品包括 audio.m4a；合集至少有一页成品。
        // 目录名列表也纳入预算：没有成品的大量空目录不能绕过分片/取消。
        suspend fun namesOf(files: Array<File>): Set<String> {
            val names = HashSet<String>()
            for (file in files) { checkpoint(); names.add(file.name) }
            return names
        }
        suspend fun isEntry(files: Array<File>): Boolean {
            val names = namesOf(files)
            if (CacheMediaPolicy.isDownloading(names)) return false
            if (CacheMediaPolicy.isCachedFolder(names)) return true
            for (page in files) {
                checkpoint()
                if (page.isDirectory && !isLink(page) &&
                    CacheMediaPolicy.isCachedFolder(namesOf(children(page)))) return true
            }
            return false
        }

        suspend fun measure(files: Array<File>, depth: Int) {
            for (file in files) {
                checkpoint()
                if (isLink(file)) continue // 既不跟到其它缓存根，也不沿目录环重复累加
                if (!file.isDirectory) bytes += file.length()
                else if (depth < 24) measure(children(file), depth + 1)
            }
        }

        for (dir in children(base)) {
            checkpoint()
            if (!dir.isDirectory || isLink(dir)) continue
            val files = children(dir)
            if (!isEntry(files)) continue
            entries++
            measure(files, 0)
        }
        context.ensureActive()
        return Usage(bytes, entries)
    }

    /** API 19 没有 java.nio.file；允许上层根本身为 Android 存储别名。 */
    private fun isLink(file: File): Boolean = file.canonicalFile != file
}
