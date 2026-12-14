package com.RobinNotBad.BiliClient.service.download

/**
 * 下载请求的 `Range` 头怎么组。
 *
 * 背景（26.12.03 实测）：B 站 CDN 的两条线**都拒绝不带 Range 的 GET** —— 主线路
 * `upos-hz-mirrorakam.akamaized.net` 回 403，备用线路 `upos-sz-mirrorcosov.bilivideo.com`
 * 回 567（正文是一张拦截页），而同一个 URL 只要带上 Range 就 206 正常出字节。
 * 主线路还额外挑上界：`bytes=0-` 与「上界超过文件末尾」都回 403，只有上界 ≤ 总长-1 才给数据。
 *
 * 所以正式下载的每一次 GET 都要带上界写死成文件末尾的 Range；总长未知时才退回开区间（老行为）。
 * 纯 Kotlin、不依赖 Android，可直接跑 JVM 单测（见 DownloadRangeSpecTest）。
 */
object DownloadRangeSpec {

    /**
     * 算这次下载请求该带的 Range 值；返回 null 表示「没有可取的字节 / 总长未知且从头下」。
     *
     * @param rangeFrom 本次请求的起点（续传时就是文件已有长度）
     * @param totalSize 整份文件的总长；≤ 0 表示没探到
     */
    @JvmStatic
    fun headerFor(rangeFrom: Long, totalSize: Long): String? {
        val from = if (rangeFrom > 0L) rangeFrom else 0L
        return when {
            // 已知总长：上界写死成最后一个字节，两条 CDN 线都接受这种写法
            totalSize > 0L && from < totalSize -> "bytes=$from-${totalSize - 1}"
            // 起点已经越过末尾：调用方应先按「已下完」处理，这里不给可用的头
            totalSize > 0L -> null
            // 总长未知 + 续传：只能开区间（备用线路接受、主线路会拒，故调用方应尽量先探测总长）
            from > 0L -> "bytes=$from-"
            else -> null
        }
    }
}