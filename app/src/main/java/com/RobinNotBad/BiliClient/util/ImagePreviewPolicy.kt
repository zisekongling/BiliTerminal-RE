package com.RobinNotBad.BiliClient.util

/**
 * 「评论区 / 动态里的首图按原比例预览」的**纯策略**（不碰 Android API，见 `ImagePreviewPolicyTest`）。
 *
 * <h3>为什么需要它</h3>
 * 26.12.12 用户口径：评论区、动态这类有图的地方，首图原来是「被动压成一条固定高度的横幅」
 * （容器高度被父布局限死 + 覆盖裁剪），要求**默认按图片自身宽高比完整预览**，并在设置里
 * 留一个回退开关（[com.RobinNotBad.BiliClient.util.SettingsKeys.UI_IMAGE_PREVIEW_ORIGINAL]）。
 *
 * 这里只算两件事，且两件都必须是**等比**的：
 * - [decodeBoxPx]：解码框。只影响内存与清晰度，比例由 Glide 的 `CENTER_INSIDE` 保证；
 * - [previewHeightPx]：按图片比例算出来的显示高度，用来把控件高度钉死，父布局的测量上限
 *   就截不掉它。
 *
 * 任何一处按「固定宽高」去解码或布局，用户看到的就是被压扁的图——所以这两个函数都不允许
 * 出现「宽高互换」或「按固定比例」的写法。
 */
object ImagePreviewPolicy {

    /**
     * 解码框高度上限 = 控件宽度 × 该倍数（8 倍）。
     *
     * 超长图（1:20 的长截图）按原比例铺满屏宽要 400×8000 的 ARGB_8888 位图 = 12.8MB，
     * 列表里几张就 OOM。Glide 的 `CENTER_INSIDE` 会把源图**等比**缩进这个框，所以框小只是
     * 「变糊」，**比例永远是对的**——超长图仍按原比例、按真实比例撑高显示，只是细节少一点。
     */
    const val MAX_DECODE_ASPECT: Float = 8f

    /** 解码目标的最小边长（px）：避免 `override(0, x)` 被 Glide 当成「按原尺寸」。 */
    const val MIN_EDGE_PX: Int = 64

    /**
     * 单张解码位图的像素总量预算（≈ 6 MB @ ARGB_8888）。
     *
     * 只限高（[MAX_DECODE_ASPECT]）挡不住「又宽又长」：控件宽度拿不到时调用方会回退屏幕宽，
     * 1080 宽 × 8 倍 = 9.33M px，ARGB_8888 就是 37 MB/张，列表里几张即 OOM。这里按总量再兜一层，
     * **只压高度、不动宽度**——宽度保住就不会横向拉伸，CENTER_INSIDE 依旧等比。
     */
    const val MAX_DECODE_PIXELS: Int = 1_500_000

    /**
     * 列表里显示高度的上限 = 控件宽 × 该倍数（4 倍）。
     *
     * 解码框那套（[MAX_DECODE_ASPECT] + [MAX_DECODE_PIXELS]）只管内存与清晰度，不管布局：
     * 1:20 的长截图在 400 宽下按原比例要 8000px 高，一屏一条、滑动和复用都难受。
     * 26.12.12 用户口径：列表里最多 4 倍宽，超出的部分[previewCropped] 会告诉调用方，
     * 由 [com.RobinNotBad.BiliClient.util.ImagePreviewSizing] 改成居中裁剪显示，想看全图点进看图页。
     */
    const val MAX_PREVIEW_ASPECT: Float = 4f

    /**
     * 解码框 `[宽, 高]`：宽取控件宽（不小于 [MIN_EDGE_PX]），高 = 宽 × [MAX_DECODE_ASPECT]。
     *
     * 宽度拿不到（≤0）时返回 `[0, 0]`，调用方据此**不要** `override`（交给 Glide 等布局）。
     */
    @JvmStatic
    fun decodeBoxPx(widthPx: Int): IntArray {
        if (widthPx <= 0) return intArrayOf(0, 0)
        val width = maxOf(widthPx, MIN_EDGE_PX)
        // 先按倍数限高，再按像素总量收紧（两者都只动高度）
        val byAspect = (width.toFloat() * MAX_DECODE_ASPECT).toInt()
        val byPixels = (MAX_DECODE_PIXELS / width).coerceAtLeast(MIN_EDGE_PX)
        val height = minOf(byAspect, byPixels).coerceAtLeast(MIN_EDGE_PX)
        return intArrayOf(width, height)
    }

    /**
     * 按图片宽高比算显示高度：`控件宽 × 图高 / 图宽`，至少 1px、至多宽 × [MAX_PREVIEW_ASPECT]。
     *
     * 参数无效（宽 ≤0、图片尺寸 ≤0）时返回 0，调用方据此保持 `wrap_content`、不要钉高度。
     * 超过上限时这里给的是**上限值**，调用方必须同时问 [previewCropped] 才知道要不要裁剪。
     */
    @JvmStatic
    fun previewHeightPx(widthPx: Int, imageWidth: Int, imageHeight: Int): Int {
        if (widthPx <= 0 || imageWidth <= 0 || imageHeight <= 0) return 0
        val height = widthPx.toLong() * imageHeight.toLong() / imageWidth.toLong()
        val cap = (widthPx.toFloat() * MAX_PREVIEW_ASPECT).toLong()
            .coerceAtMost(Int.MAX_VALUE.toLong())
        return height.coerceIn(1L, maxOf(cap, 1L)).toInt()
    }

    /**
     * 这张图按原比例会不会超过列表高度上限（[MAX_PREVIEW_ASPECT]）。
     *
     * 超了就不能再用 `FIT_CENTER`：那会让 1:20 的长截图缩成一条窄柱（高度到顶、宽度只剩两成），
     * 所以调用方改成居中裁剪——宽度铺满、纵向只看得到中间一段，点进看图页看完整版本。
     * 参数无效时返回 false（调用方本来就不钉高度）。
     */
    @JvmStatic
    fun previewCropped(widthPx: Int, imageWidth: Int, imageHeight: Int): Boolean {
        if (widthPx <= 0 || imageWidth <= 0 || imageHeight <= 0) return false
        val height = widthPx.toLong() * imageHeight.toLong() / imageWidth.toLong()
        val cap = (widthPx.toFloat() * MAX_PREVIEW_ASPECT).toLong()
            .coerceAtMost(Int.MAX_VALUE.toLong())
        return height > cap
    }
}
