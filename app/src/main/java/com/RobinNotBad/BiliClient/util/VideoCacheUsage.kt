package com.RobinNotBad.BiliClient.util

import java.io.File

/**
 * 「缓存视频」占用的统计口径（只统计，不清理）。
 *
 * ## 口径
 * 只统计**一个根**：`AppStorageManager.resolveVideoCacheRoot` 给出的「当前生效的缓存根」，
 * 不遍历外置存储卷、不把多个候选目录叠加。根下面哪些一级子目录算「一条缓存视频」，判据与缓存
 * 列表页（[LocalCacheScanner]）同一套，直接复用 [CacheMediaPolicy] 的纯文件名判断。
 *
 * **为什么不直接调 [LocalCacheScanner]**：它在扫到 `video_merged_temp.mp4` 时会顺手
 * `renameTo(video.mp4)` 把它转正（写盘副作用）。存储页只是「看一眼占了多少」，绝不能改用户的
 * 文件，所以这里只借判据、不借扫描流程。
 *
 * ## 为什么要有预算
 * 缓存盘可能有几万个文件。统计页在后台线程扫盘，也不能让一次「重新统计」卡住 IO 十几秒：
 * [ScanBudget] 给文件数与耗时各设一条上限，触顶就提前收手，并把结果标记成 [Result.approximate]，
 * 界面上显示「约 N 项」。
 *
 * 纯 JVM（只 import java.io.File），可以直接跑单测，见 `VideoCacheUsageTest`。
 */
object VideoCacheUsage {

    /** 一次扫描最多数多少个文件。 */
    const val DEFAULT_MAX_FILES = 20_000

    /** 一次扫描最多花多少毫秒。 */
    const val DEFAULT_MAX_MILLIS = 2_000L

    /** 递归深度上限，与 [StorageMath.sumBytes] 的默认值一致。
     */
    private const val MAX_DEPTH = 24

    /** 一条缓存条目：目录与它的字节数。
     *
     * @param dir   条目目录（缓存根的一级子目录）
     * @param bytes 目录树的字节数
     */
    data class Entry(val dir: File, val bytes: Long)

    /**
     * 一次扫描的结果。
     *
     * @param entries     判出来是缓存视频的一级子目录（带体积）
     * @param bytes       [entries] 的体积之和
     * @param approximate 是否触到 [ScanBudget] 的预算：true 时前两个数字只是下限
     */
    data class Result(val entries: List<Entry>, val bytes: Long, val approximate: Boolean)

    /** 「目录 → 字节数与条数」这一口径的自检入口，单测直接喂目录。
     *
     * @param bytes       总体积
     * @param entries     条数
     * @param approximate 是否只是约数
     */
    data class Usage(val bytes: Long, val entries: Int, val approximate: Boolean)

    /**
     * 扫描预算：文件数上限 + 耗时上限，任一触顶就停止。
     *
     * @param maxFiles  最多数多少个文件
     * @param maxMillis 最多花多少毫秒
     * @param clock     当前时间（毫秒）；单测注入假时钟来稳定验证「限时」这条
     */
    class ScanBudget(
        private val maxFiles: Int = DEFAULT_MAX_FILES,
        private val maxMillis: Long = DEFAULT_MAX_MILLIS,
        private val clock: () -> Long = { System.currentTimeMillis() }
    ) {
        private val startedAt = clock()

        /** 已经数过的文件数。 */
        var files: Int = 0
            private set

        /** 预算是否已经用完（用完时 [Result.approximate] 为 true）。 */
        var exhausted: Boolean = false
            private set

        /** 记一个文件；返回 false 表示别再往下扫了。 */
        fun consume(): Boolean {
            if (exhausted) return false
            files++
            if (files >= maxFiles) {
                exhausted = true
                return false
            }
            // 时钟每 64 个文件才问一次：几万次 currentTimeMillis 本身就是笔开销
            if ((files and 0x3F) == 0 && clock() - startedAt >= maxMillis) {
                exhausted = true
                return false
            }
            return true
        }
    }

    /**
     * 扫一个根，返回它下面的缓存条目与总体积。
     *
     * @param root   缓存根；null 或不是目录时返回空结果（算「没有缓存视频」，不是错误）
     * @param budget 扫描预算，默认 [DEFAULT_MAX_FILES] 个文件 / [DEFAULT_MAX_MILLIS] 毫秒
     */
    @JvmStatic
    @JvmOverloads
    fun scan(root: File?, budget: ScanBudget = ScanBudget()): Result {
        if (root == null || !isDirectory(root)) return Result(emptyList(), 0L, false)
        val children = listFiles(root) ?: return Result(emptyList(), 0L, false)
        val found = ArrayList<Entry>()
        var total = 0L
        for (child in children) {
            if (budget.exhausted) break
            if (!isDirectory(child)) continue
            if (!isCacheEntry(child)) continue
            val stat = measure(child, budget)
            found.add(Entry(child, stat.bytes))
            total += stat.bytes
        }
        return Result(found, total, budget.exhausted)
    }

    /** 目录 → 字节数与条数（口径本身）。
     *
     * @param root   缓存根
     * @param budget 扫描预算
     */
    @JvmStatic
    @JvmOverloads
    fun usage(root: File?, budget: ScanBudget = ScanBudget()): Usage {
        val result = scan(root, budget)
        return Usage(result.bytes, result.entries.size, result.approximate)
    }

    /** [measure] 的返回值。 */
    private class TreeStat(val bytes: Long)

    /** 显式栈的节点：目录 + 当前深度。 */
    private class Node(val dir: File, val depth: Int)

    /**
     * 统计一棵子树的字节数。
     *
     * 用显式栈而不是递归：多 P 目录可能一层套一层，深目录递归有压爆调用栈的风险
     * （[StorageMath.sumBytes] 靠 maxDepth 截断递归，这里同样限制 [MAX_DEPTH]）。
     */
    private fun measure(dir: File, budget: ScanBudget): TreeStat {
        var bytes = 0L
        val stack = ArrayDeque<Node>()
        stack.addLast(Node(dir, 0))
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            val children = listFiles(node.dir) ?: continue
            for (child in children) {
                if (isDirectory(child)) {
                    if (node.depth < MAX_DEPTH) stack.addLast(Node(child, node.depth + 1))
                    continue
                }
                if (!budget.consume()) return TreeStat(bytes)
                bytes += length(child)
            }
        }
        return TreeStat(bytes)
    }

    /**
     * 根下的一个一级子目录算不算「一条缓存视频」。
     *
     * 判据与缓存列表页一致：自己有成品媒体文件且不在下载中 → 单文件条目；否则再看它是不是多 P 合集
     * （子目录里有成品、且该页不在下载中）。只有 `cover.png`、`danmaku.xml`、`.page_order.json`
     * 这类附属文件、没有成品的目录不算——它们本来也不该出现在缓存列表里。
     */
    private fun isCacheEntry(dir: File): Boolean {
        val names = names(dir) ?: return false
        if (CacheMediaPolicy.isCachedFolder(names)) return true
        if (CacheMediaPolicy.isDownloading(names)) return false
        val pages = listFiles(dir)?.filter { isDirectory(it) }?.map { it.name } ?: return false
        if (pages.isEmpty()) return false
        return CacheMediaPolicy.pagesWithMedia(pages) { name -> names(File(dir, name)) }.isNotEmpty()
    }

    private fun names(dir: File?): List<String>? = try {
        dir?.list()?.toList()
    } catch (t: Throwable) {
        null
    }

    private fun listFiles(dir: File): Array<File>? = try {
        dir.listFiles()
    } catch (t: Throwable) {
        null
    }

    private fun isDirectory(file: File): Boolean = try {
        file.isDirectory
    } catch (t: Throwable) {
        false
    }

    private fun length(file: File): Long = try {
        file.length()
    } catch (t: Throwable) {
        0L
    }

}
