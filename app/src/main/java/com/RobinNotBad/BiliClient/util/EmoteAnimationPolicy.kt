package com.RobinNotBad.BiliClient.util

/**
 * 表情动图的准入判定（纯逻辑，不碰 android.*，便于 JVM 单测）。
 *
 * 26.11.28 起表情分两条路：
 * - 静态：Glide 解成 Bitmap 后复制一份自有位图，ImageSpan 只画这份（26.11.18 修崩溃时定下的硬约定，见 [EmoteUtil]）；
 * - 动图：Glide 只负责把**原始文件**下载进磁盘缓存，解码交给系统 ImageDecoder（见 EmoteAnimatedLoader），
 *   Glide 的资源在返回前一样归还，所以两条路都不会把「acquired 未归零」的资源留给 GC。
 *
 * 为什么要有这个类而不是直接 if：判断条件有四个（开关、系统版本、文件大小、是不是动图），
 * 分散在加载代码里既难测也容易漏。这里只保留能预先判定的两项（开关、版本、字节数），
 * 是否动图由 [EmoteImageFormat] 读文件头回答。
 */
object EmoteAnimationPolicy {
    /**
     * AnimatedImageDrawable 与 ImageDecoder 都是 API 28（Android 9）才有的类。
     * 低于这个版本一律走静态位图——不是降级策略，是这些设备上根本没有可用的动图解码器。
     */
    const val MIN_SDK = 28

    /**
     * 允许走动图的文件大小上限。
     *
     * 动图的每一帧由 ImageDecoder 在绘制时**按需**解码，ImageDecoder 会一直持有这个
     * ImageDecoder.Source（这里指向 Glide 的磁盘缓存文件），所以文件越大、帧越多，
     * 滚动时的解码开销与内存峰值越高。表情包一般几十 KB，1MB 已经能覆盖绝大多数；
     * 超过这个大小的多半是用户上传的长动图，手表上放它只会卡，直接按静态表情处理。
     */
    const val MAX_BYTES = 1024L * 1024L

    /**
     * @param sdkInt    Build.VERSION.SDK_INT
     * @param enabled   「表情动图」设置项
     * @param byteCount 下载回来的表情文件字节数；未知或不合法（<=0）时按不允许处理
     */
    @JvmStatic
    fun shouldAnimate(sdkInt: Int, enabled: Boolean, byteCount: Long): Boolean {
        if (!enabled) return false
        if (sdkInt < MIN_SDK) return false
        return byteCount in 1..MAX_BYTES
    }
}
