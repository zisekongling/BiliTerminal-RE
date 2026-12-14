package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.DownloadSection

/**
 * 缓存页「下载列表」入口行上的失败计数（反馈 #468）。
 *
 * 背景：缓存失败以前是**静默**的——通知栏那条收尾通知刻意静音，用户离开应用后就
 * 只知道"没下完"，不知道有几条坏了、也不知道为什么。除了失败时响一声，
 * 入口行直接写清「N 个失败」是最省事的告知方式：不进页面也能看见。
 *
 * 口径（与 `DownloadAdapter` 的状态展示对齐）：
 * - `state == "error"`：任务失败，计 [Summary.failed]；
 * - `state == "downloading"` 但下载服务没在跑（[started] 为 false）：任务**中断**
 *   （进程被杀 / 服务被回收 / 用户手动停止服务），计 [Summary.interrupted]。
 *   这些任务不会自己恢复，停在 40% 会让人以为还在下；
 * - 其余状态（`none` 等待下载、`paused` 用户暂停）都不算失败——
 *   前者还没开始，后者是用户自己停的，不该在入口上标红。
 *
 * 纯函数、不碰 Android，便于 JVM 单测。
 */
object DownloadFailSummary {

    /** 失败与中断的条数。中断单独一档：它不是"错误"，但同样需要用户动手。 */
    data class Summary(val failed: Int, val interrupted: Int) {
        val total: Int get() = failed + interrupted
    }

    fun count(list: List<DownloadSection>, started: Boolean): Summary {
        var failed = 0
        var interrupted = 0
        for (section in list) {
            when {
                section.state == STATE_ERROR -> failed++
                section.state == STATE_DOWNLOADING && !started -> interrupted++
            }
        }
        return Summary(failed, interrupted)
    }

    private const val STATE_ERROR = "error"
    private const val STATE_DOWNLOADING = "downloading"
}
