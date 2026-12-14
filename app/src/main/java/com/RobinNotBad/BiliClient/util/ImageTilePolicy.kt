package com.RobinNotBad.BiliClient.util

import kotlin.math.ceil
import kotlin.math.floor

/**
 * 大图分块解码的**纯策略**（不碰 Android API，全部可 JVM 单测，见 `ImageTilePolicyTest`）。
 *
 * <h3>为什么要分块</h3>
 * 看图页（[com.RobinNotBad.BiliClient.activity.ImageViewerActivity]）原来用 PhotoView + Glide
 * 整图解码：一张 1024×20000 的长图按 ARGB_8888 全解就是 82MB，手表（heap 通常 128～256MB）
 * 必然 OOM——而且 Glide 的异步 OOM 不会落到调用方的 `catch (OutOfMemoryError)` 里，表现是
 * 「图片空白/闪退」而不是可读的提示。分块解码只把**当前可见区域**按块解成小位图，内存上限由
 * 「块数 × 块大小」决定，与图片总尺寸无关。
 *
 * <h3>坐标约定（本文件所有函数统一）</h3>
 * - 长度单位都是**图片源像素**（source px），与位图原始分辨率一一对应；
 * - `displayScale` 是「1 个源像素在屏幕上占多少像素」，等于 `baseScale × 用户放大倍率`
 *   （[baseScale] 默认按宽填满屏宽，见 [widthFillScale]；关掉那条设置才是整图适配 [fitScale]）；
 *   屏幕坐标 → 源坐标：`source = (view - offset) / displayScale`；
 * - `offsetX/offsetY` 是图片左上角在 View 坐标系里的位置（px，可以为负）；
 * - 矩形一律「左闭右开」，即 `right/bottom` 是不包含的边界。
 *
 * <h3>块大小与采样率的关系（关键）</h3>
 * 块位图的边长恒为 [DEFAULT_TILE_BITMAP_PX]（256px），**不随图片变大而变大**；
 * 放大后要更清晰，缩小的不是块位图，而是「一块覆盖多少源像素」——即
 * `块源像素 = tileBitmapPx × sampleSize`。采样率 [sampleSizeFor] 取
 * 「1/displayScale」向下取整到 2 的幂，保证解码出的像素数 ≥ 屏幕像素数（不糊），
 * 而块位图大小恒定 ≤ 256×256×4B = 256KB。
 *
 * 于是长图缩放时的块数也是常数级：一块源像素 `tileSourcePx` 在屏幕上占
 * `tileSourcePx × displayScale ≈ tileBitmapPx`（256px）——手表一屏 400px 上下，
 * 可见区最多 2×2 块，加上预取也不过十来个块。
 */
object ImageTilePolicy {

    /** 块位图的边长（px）。内存上限 = 该值² × 4B × 缓存块数。 */
    const val DEFAULT_TILE_BITMAP_PX: Int = 256

    /** 可见区四周各预取的比例（相对可见区的宽/高）。0.5 = 左右上下各多解半屏。 */
    const val DEFAULT_PREFETCH_FRACTION: Float = 0.5f

    /** 采样率下限：1 = 原分辨率。 */
    const val MIN_SAMPLE_SIZE: Int = 1

    /** 采样率上限：2^5。再降级块位图就只剩 8px，没有意义。 */
    const val MAX_SAMPLE_SIZE: Int = 32

    /** 单边超过该值就走分块：[LARGE_SIDE_PX]² 的 ARGB_8888 已是 64MB。 */
    const val LARGE_SIDE_PX: Int = 4096

    /**
     * 面积超过该值就走分块（16M px ≈ ARGB_8888 整图 64MB）。
     *
     * 与单边阈值是「或」的关系：1024×20000 的长图单边都没超 4096，但面积 20.5M 已经解不动。
     */
    const val LARGE_AREA_PX: Long = 16_000_000L

    /**
     * 「高 ≥ 宽 × 该倍数」就算长图（长截图 / 漫画长条 / 竖版长海报）。
     *
     * 26.12.12 起长图也走分块路径：①内存上整图解码本来就亏（1080×4000 的 ARGB_8888 是 17MB，
     * 分块上限只有 6MB）；②只有分块路径才有「按宽填满屏宽」的基准（见 [widthFillScale]），
     * 走整图适配的长图打开就是屏幕中间一条细线。取 2 倍：16:9 / 4:3 的普通横竖图都进不来。
     */
    const val LONG_IMAGE_ASPECT_RATIO: Int = 2

    /**
     * 长图判据的面积下限（100 万像素）：头像、表情这类小竖图（高宽比可能很夸张）不为了它去分块。
     */
    const val LONG_IMAGE_MIN_AREA_PX: Long = 1_000_000L

    /** 一块矩形，坐标是图片源像素，左闭右开。 */
    data class TileRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {

        val width: Int get() = right - left

        val height: Int get() = bottom - top

        val isEmpty: Boolean get() = width <= 0 || height <= 0

        /** 裁到 `[0, imageWidth) × [0, imageHeight)` 内；越界的空矩形返回空矩形。 */
        fun clampTo(imageWidth: Int, imageHeight: Int): TileRect {
            if (imageWidth <= 0 || imageHeight <= 0) return TileRect(0, 0, 0, 0)
            val clampedLeft = left.coerceIn(0, imageWidth)
            val clampedTop = top.coerceIn(0, imageHeight)
            val clampedRight = right.coerceIn(clampedLeft, imageWidth)
            val clampedBottom = bottom.coerceIn(clampedTop, imageHeight)
            return TileRect(clampedLeft, clampedTop, clampedRight, clampedBottom)
        }

        /** 与另一矩形是否有重叠（用于「已解码的块是否覆盖可见区」的判断与绘制裁剪）。 */
        fun intersects(other: TileRect): Boolean =
            left < other.right && other.left < right && top < other.bottom && other.top < bottom

        override fun toString(): String = "($left,$top)-($right,$bottom)"
    }

    /** 尺寸是否是有效图片尺寸（`BitmapFactory` 探测失败时会给 -1 或 0）。 */
    fun isValidDimensions(width: Int, height: Int): Boolean = width > 0 && height > 0

    /**
     * 这张图是否是一张「长图」：高 ≥ 宽 × [LONG_IMAGE_ASPECT_RATIO]，且面积 ≥ [LONG_IMAGE_MIN_AREA_PX]。
     *
     * 与 [shouldTile] 的尺寸阈值是两件事：那条管「整图解码会不会 OOM」，这条管「这是不是一张
     * 该按宽铺满、上下滑着看的图」（见 [widthFillScale]）。两边都成立时都走分块路径。
     */
    fun isLongImage(width: Int, height: Int): Boolean {
        if (!isValidDimensions(width, height)) return false
        if (width.toLong() * height.toLong() < LONG_IMAGE_MIN_AREA_PX) return false
        return height.toLong() >= width.toLong() * LONG_IMAGE_ASPECT_RATIO
    }

    /**
     * 这张图是否该走分块解码：单边 > [LARGE_SIDE_PX]、面积 > [LARGE_AREA_PX]，或者是一张长图
     * （[isLongImage]）。
     *
     * 阈值是**硬边界**：恰好等于阈值不算「超过」（4096×4096 = 16M px 仍走整图，
     * 因为此时整图解码 64MB 已经是这套判定能接受的上限）。
     *
     * 为什么长图也算：见 [LONG_IMAGE_ASPECT_RATIO] 的说明——内存更省，而且只有分块路径能
     * 按宽填满屏宽。
     */
    fun shouldTile(width: Int, height: Int): Boolean {
        if (!isValidDimensions(width, height)) return false
        if (width > LARGE_SIDE_PX || height > LARGE_SIDE_PX) return true
        if (width.toLong() * height.toLong() > LARGE_AREA_PX) return true
        return isLongImage(width, height)
    }

    /**
     * 该图片格式能否用 [android.graphics.BitmapRegionDecoder] 分块解码。
     *
     * 仅 jpeg / png / webp 支持（BitmapRegionDecoder 的公开支持范围）；gif 等动图必须走整图，
     * 否则会得到一张静止的第一帧。MIME 未知（null）时按「可以试」处理——真解不了会由
     * `BigImageView` 的失败回退兜住，不会白屏。
     */
    fun isTileableMime(mimeType: String?): Boolean {
        if (mimeType.isNullOrEmpty()) return true
        return when (mimeType.lowercase()) {
            "image/jpeg", "image/jpg", "image/png", "image/webp" -> true
            else -> false
        }
    }

    /**
     * 初始（未放大）时的显示倍率：让整张图刚好装进 View（取宽/高比例的较小者）。
     *
     * 与原先 PhotoView 路径的「整图适配」观感一致：长图（如 1024×20000）在 400×400 的
     * View 上按高适配成 0.02，先看到整张图的轮廓，双击/双指放大后再按块补清晰度——
     * 这条「先整体、再局部」的路径和整图解码时相同，只是不再为整图付内存。
     * 参数无效时返回 1f（= 不缩放），调用方据此仍能画出东西，不会除零。
     */
    fun fitScale(imageWidth: Int, imageHeight: Int, viewWidth: Int, viewHeight: Int): Float {
        if (!isValidDimensions(imageWidth, imageHeight) || viewWidth <= 0 || viewHeight <= 0) return 1f
        return minOf(viewWidth.toFloat() / imageWidth, viewHeight.toFloat() / imageHeight)
    }

    /**
     * 「按宽填满屏宽」的基准倍率：让图片宽度刚好铺满 View 宽度，高按比例往外撑。
     *
     * 26.12.12 用户口径「缩放时取长图的宽填满屏幕宽度」：长图（1024×20000）按 [fitScale]
     * 整图适配只有 0.02 倍——打开就是屏幕中间一条细线，得先双击两次才看得清内容。按宽填满
     * 后一进来就是可读宽度（400 屏上 0.39 倍），靠上下滑动看内容，这才是长截图 / 漫画长条
     * 的读法。宽高比「偏宽」的图（横图、全景图）本来就受宽度约束，两种算法结果一样，
     * 所以这条对它们没有任何影响。
     *
     * **不放大过 1:1**：图本身比 View 还窄时（极端窄长条）只按原生尺寸显示，不做插值放大——
     * 插值放大只会先糊一层，用户再放大还得再糊一层。这类图本来就极少（分块路径的门槛是
     * 单边 > 4096 或面积 > 16M px），退回「居中、两侧留边」是更合理的样子。
     *
     * 参数无效时返回 1f（与 [fitScale] 同一口径），调用方据此仍能画出东西，不会除零。
     */
    fun widthFillScale(imageWidth: Int, viewWidth: Int): Float {
        if (imageWidth <= 0 || viewWidth <= 0) return 1f
        return minOf(viewWidth.toFloat() / imageWidth, 1f)
    }

    /**
     * 一张图**打开时**的基准倍率（用户相对倍率 1f 对应的显示比例）。
     *
     * @param widthFill true = 按宽填满屏宽（[widthFillScale]，长图默认，见设置项
     *   `SettingsKeys.UI_LONG_IMAGE_WIDTH_FILL`）；false = 整图适配（[fitScale]，旧行为 / 回退开关）
     */
    fun baseScale(
        imageWidth: Int,
        imageHeight: Int,
        viewWidth: Int,
        viewHeight: Int,
        widthFill: Boolean
    ): Float = if (widthFill) {
        widthFillScale(imageWidth, viewWidth)
    } else {
        fitScale(imageWidth, imageHeight, viewWidth, viewHeight)
    }

    /**
     * 按显示倍率算解码采样率（2 的幂，[MIN_SAMPLE_SIZE]..[MAX_SAMPLE_SIZE]）。
     *
     * 取「1/displayScale」**向下取整**到 2 的幂：采样后解码像素数 ≥ 屏幕像素数，避免糊。
     * 例：displayScale=0.1（1 源像素占 0.1 屏像素）→ 需要 1/0.1=10 倍 → 采样 8。
     *
     * 倍率无效（NaN / ≤0）时取 [MAX_SAMPLE_SIZE]（最省内存，宁可先显示出来）；
     * 倍率无穷大（异常数据）时取 [MIN_SAMPLE_SIZE]（最清晰）。
     */
    fun sampleSizeFor(displayScale: Float): Int {
        if (displayScale.isNaN() || displayScale <= 0f) return MAX_SAMPLE_SIZE
        if (displayScale.isInfinite()) return MIN_SAMPLE_SIZE
        val required = 1f / displayScale
        if (required <= MIN_SAMPLE_SIZE.toFloat()) return MIN_SAMPLE_SIZE
        var sample = MIN_SAMPLE_SIZE
        while (sample < MAX_SAMPLE_SIZE && sample * 2 <= required) {
            sample *= 2
        }
        return sample
    }

    /** 一个块在**源图**上覆盖的边长 = 块位图边长 × 采样率。 */
    fun tileSourcePx(
        sampleSize: Int,
        tileBitmapPx: Int = DEFAULT_TILE_BITMAP_PX
    ): Int = tileBitmapPx.coerceAtLeast(1) * sampleSize.coerceAtLeast(MIN_SAMPLE_SIZE)

    /**
     * 当前屏幕可见区域对应的源图矩形（已裁到图片范围内）。
     *
     * View 坐标 → 源坐标：`source = (view - offset) / displayScale`。
     * 用 floor/ceil 各向外取整，保证「半像素」不会在边缘留下一条没被块覆盖的缝。
     * 图片滚出屏幕（矩形为空）时返回空矩形，调用方按「不需要解码」处理。
     */
    fun visibleRect(
        imageWidth: Int,
        imageHeight: Int,
        viewWidth: Int,
        viewHeight: Int,
        displayScale: Float,
        offsetX: Float,
        offsetY: Float
    ): TileRect {
        if (!isValidDimensions(imageWidth, imageHeight) || viewWidth <= 0 || viewHeight <= 0) {
            return TileRect(0, 0, 0, 0)
        }
        if (displayScale.isNaN() || displayScale.isInfinite() || displayScale <= 0f) {
            return TileRect(0, 0, imageWidth, imageHeight)
        }
        val left = floor((0f - offsetX) / displayScale).toInt()
        val top = floor((0f - offsetY) / displayScale).toInt()
        val right = ceil((viewWidth - offsetX) / displayScale).toInt()
        val bottom = ceil((viewHeight - offsetY) / displayScale).toInt()
        return TileRect(left, top, right, bottom).clampTo(imageWidth, imageHeight)
    }

    /**
     * 在可见区四周各扩 [fraction] 倍宽/高作为预取区（给滑动留缓冲，减少「滑过去白一块」）。
     *
     * 预取区同样裁到图片范围内；`fraction <= 0` 或 NaN 时等于可见区本身。
     */
    fun prefetchRect(
        visible: TileRect,
        imageWidth: Int,
        imageHeight: Int,
        fraction: Float = DEFAULT_PREFETCH_FRACTION
    ): TileRect {
        if (visible.isEmpty) return visible
        val safeFraction = if (fraction.isNaN() || fraction < 0f) 0f else fraction
        val padX = ceil(visible.width * safeFraction).toInt()
        val padY = ceil(visible.height * safeFraction).toInt()
        return TileRect(
            visible.left - padX,
            visible.top - padY,
            visible.right + padX,
            visible.bottom + padY
        ).clampTo(imageWidth, imageHeight)
    }

    /**
     * 把 [area] 切成块的列表：**块起点对齐到 [tileSourcePx] 的整数倍**。
     *
     * 对齐（而不是从 area.left 开始切）是关键：可见区每滑动 1px 就换一套块坐标的话，
     * 缓存永远命中不了，等于每帧全部重解。对齐后滑动的只是「需要的块的集合」，已有块可复用。
     *
     * 返回的每个矩形都落在图片范围内、互不重叠，且并集覆盖 [area]。
     *
     * 26.11.23（反馈 #275「最大倍率看长图有缺口，滑动也补不上」）：块边界**只受图片尺寸约束**，
     * 不再按本次 [area] 裁。以前 `right = min(left + tile, target.right)`，块宽随可见区变——
     * 而块缓存的键是 {@code TileKey(left, top, sample)}（不含宽高），平移后同一个键取回的是
     * 上一次「按旧可见区裁窄」的块，画出来就少一块，正是用户看到的缺口；且再怎么滑也不会变，
     * 因为每帧算出来的都是同一条被裁窄的几何。改成对齐到块网格后几何与可见区无关，可以稳定命中。
     */
    fun tileRects(
        area: TileRect,
        imageWidth: Int,
        imageHeight: Int,
        tileSourcePx: Int
    ): List<TileRect> {
        val result = ArrayList<TileRect>()
        if (area.isEmpty || !isValidDimensions(imageWidth, imageHeight)) return result
        val tile = tileSourcePx.coerceAtLeast(1)
        val target = area.clampTo(imageWidth, imageHeight)
        if (target.isEmpty) return result
        val startX = (target.left / tile) * tile
        val startY = (target.top / tile) * tile
        var top = startY
        while (top < target.bottom) {
            var left = startX
            while (left < target.right) {
                // 只裁到图片边界：块宽高必须是「网格量」，绝不能跟着可见区走（见上面的注释）
                val right = minOf(left + tile, imageWidth)
                val bottom = minOf(top + tile, imageHeight)
                result.add(TileRect(left, top, right, bottom))
                left += tile
            }
            top += tile
        }
        return result
    }

    /**
     * OOM 兜底：把采样率再降一半（乘 2）。已到 [MAX_SAMPLE_SIZE] 时原样返回——
     * 调用方据此判定「无法再降级，应该回退整图加载」，而不是死循环重试。
     */
    fun degradedSample(currentSampleSize: Int): Int {
        val base = currentSampleSize.coerceAtLeast(MIN_SAMPLE_SIZE)
        return minOf(base.toLong() * 2, MAX_SAMPLE_SIZE.toLong()).toInt()
    }

    /**
     * [area] 在块边长 [tileSourcePx] 下会被切成多少块（与 [tileRects] 同一口径，但不建列表）。
     *
     * 用途：解码前先算「这一屏要多少块」。块数超过块缓存上限就说明当前采样率**根本留不住**，
     * 必须往粗的档位退（见 [sampleWithinTileBudget]）——否则会「解一块、淘汰一块」，
     * 屏上的块被后来者挤掉又被重解，永远收敛不了（长图无限加载就是这么来的）。
     */
    fun tileCount(area: TileRect, imageWidth: Int, imageHeight: Int, tileSourcePx: Int): Int {
        if (area.isEmpty || !isValidDimensions(imageWidth, imageHeight)) return 0
        val tile = tileSourcePx.coerceAtLeast(1)
        val target = area.clampTo(imageWidth, imageHeight)
        if (target.isEmpty) return 0
        // tileRects 的块起点对齐到 tile 的整数倍，所以要按「桶」数，不能简单按宽高相除：
        // 可见区从 300 起、tile=256 时块从 256 起，实际跨 2 个桶（256~512、512~768）。
        val cols = (target.right - 1) / tile - target.left / tile + 1
        val rows = (target.bottom - 1) / tile - target.top / tile + 1
        return cols * rows
    }

    /**
     * 从 [allowedSampleSize] 开始往**粗**退，直到 [area] 在这个采样率下需要的块数不超过 [maxTiles]。
     *
     * 为什么要退：采样率比「几何需要」更细时，块数只增不减（每块盖的源像素变少），一旦超过
     * 块缓存容量，就变成无限的重解—淘汰循环。退到 [MAX_SAMPLE_SIZE] 仍装不下时返回
     * [MAX_SAMPLE_SIZE]（更粗就没法看了，由调用方决定是否回退整图）。
     *
     * 返回值绝不会比 [allowedSampleSize] 更细：比它更细的块屏幕根本显示不出那些细节。
     */
    fun sampleWithinTileBudget(
        area: TileRect,
        imageWidth: Int,
        imageHeight: Int,
        allowedSampleSize: Int,
        maxTiles: Int,
        tileBitmapPx: Int = DEFAULT_TILE_BITMAP_PX
    ): Int {
        var sample = allowedSampleSize.coerceIn(MIN_SAMPLE_SIZE, MAX_SAMPLE_SIZE)
        if (maxTiles <= 0) return sample
        while (sample < MAX_SAMPLE_SIZE &&
            tileCount(area, imageWidth, imageHeight, tileSourcePx(sample, tileBitmapPx)) > maxTiles
        ) {
            sample = degradedSample(sample)
        }
        return sample
    }

    /**
     * 一轮铺块要用的「层」序列：先是最清晰的一层（= 当前倍率该有的采样率 [allowed]），
     * 再逐级加**更糊**的兜底层，让用户在大倍率下先看到东西。
     *
     * 方向必须是「越来越糊」（采样率 ×2）：采样率比 [allowed] **更小**意味着每块只盖更少的源
     * 像素、块数成倍增长，而那些细节屏幕根本显示不出来——纯属白烧 CPU 与缓存。
     * 26.11.14 的「长图上半部分加载完一会儿自己消失、随后无限加载」就是这里走反了方向：
     * 1024×20000 的长图在整图适配倍率下会一路解到采样率 1，一轮要铺 434 块，而块缓存只有
     * 24 块——解一块淘汰一块，屏上的块被挤掉又被重解，永远收敛不了。
     *
     * [allowed] 非法时夹进 `MIN_SAMPLE_SIZE`～`MAX_SAMPLE_SIZE`；返回值至少含一项、严格递增。
     */
    fun fallbackSamples(allowed: Int): List<Int> {
        var sample = allowed.coerceIn(MIN_SAMPLE_SIZE, MAX_SAMPLE_SIZE)
        val result = ArrayList<Int>()
        while (true) {
            result.add(sample)
            if (sample >= MAX_SAMPLE_SIZE) break
            sample = degradedSample(sample)
        }
        return result
    }
}
