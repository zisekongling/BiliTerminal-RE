package com.RobinNotBad.BiliClient.util.view

import kotlin.math.cos

/**
 * 圆屏下载总进度「弧形进度条」的几何（反馈 #377）。
 *
 * 样子：进度就是一条贴着表盘下沿的大弧（参照用户给的图），弧上不加刻度、不加滑块——
 * 用户后续要求「去掉圆球和竖线，仅保留进度条」。这个 object 只算数，不碰 Canvas / View，
 * 纯 JVM 就能测（见 `RoundGaugeGeometryTest`）。
 *
 * ## 坐标系
 * 与 Android Canvas 一致：x 向右、y 向下、0° 在 3 点钟方向且角度**顺时针**增大，
 * 所以正下方是 90°。弧以 90° 为中心左右对称展开 [SWEEP_ANGLE] 度，两端分别落在
 * `90 - SWEEP/2` 与 `90 + SWEEP/2`——两端比最低点高、中间最低，就是图里那个「碗」。
 *
 * ## 半径为什么是反推出来的
 * 弧的最低点要压住视图底边（这样才贴得住表盘下沿），圆心就落在底边往上 [radiusPx] 处。
 * 已知视图高度与扫角，半径只有唯一解：`R = (H - 2m) / (1 - cos(S/2))`，`m` 是两端留的余量。
 * 于是任意表盘尺寸下两端都正好是 [EDGE_MARGIN_PX]，不用按机型硬调；半径再夹一次
 * `宽/2 - EDGE_MARGIN_PX`，保证两端不出左右边界。
 */
object RoundGaugeGeometry {

    /** 弧的起始角（度）：正下方 90° 往右抬半个扫角，即 20°。 */
    const val START_ANGLE = 20f

    /** 弧的扫角（度）：140° 的「碗」，与参考图观感接近，又不会把底栏顶得太高。 */
    const val SWEEP_ANGLE = 140f

    /** 弧两端到视图左右边缘、到视图上下边缘的余量（px），6px 在 380 表盘上约 1.6dp。 */
    const val EDGE_MARGIN_PX = 6f

    /** 弧的高度占表盘直径的比例：380 表盘 → 129px，正好够放下半径 178px 的 140° 弧。 */
    const val HEIGHT_RATIO = 0.34f

    /** 弧所在视图该有多高（px）：按表盘直径等比，方屏不会用到。 */
    fun viewHeightPx(diameterPx: Int): Int = (diameterPx.coerceAtLeast(0) * HEIGHT_RATIO).toInt()

    /**
     * 弧的半径（px）：先由视图高度反推，再由「半宽减余量」封顶，取小的那个。
     *
     * 视图高度不足 2 倍余量（脏输入 / 还没测量完）时返回 0，调用方据此不画。
     */
    fun arcRadiusPx(viewWidthPx: Int, viewHeightPx: Int): Float {
        val usableHeight = (viewHeightPx - 2f * EDGE_MARGIN_PX).coerceAtLeast(0f)
        val maxByHeight = (usableHeight / (1.0 - cos(Math.toRadians((SWEEP_ANGLE / 2f).toDouble())))).toFloat()
        val maxByWidth = (viewWidthPx / 2f - EDGE_MARGIN_PX).coerceAtLeast(0f)
        return minOf(maxByHeight, maxByWidth)
    }

    /** 圆心横坐标：视图正中。 */
    fun centerXPx(viewWidthPx: Int): Float = viewWidthPx / 2f

    /** 圆心纵坐标：底边往上一个半径，于是弧的最低点正好压在底边上。 */
    fun centerYPx(viewHeightPx: Int, radiusPx: Float): Float = viewHeightPx - radiusPx

    /** 进度（0~1，超界夹紧）对应的角度：0 → 起始角，1 → 起始角 + 扫角。 */
    fun angleAt(progress: Float): Float = START_ANGLE + SWEEP_ANGLE * progress.coerceIn(0f, 1f)

    /**
     * 弧的**左端**角度（度）：起始角加整段扫角，即 20° + 140° = 160°，落在 9 点钟下方。
     *
     * 进度要「从左边起涨」（用户 26.12.03 看真机时提的），所以进度弧不能从 [START_ANGLE]
     * 往顺时针画——那等于从右端往左涨。正确画法是：起点固定在左端 [END_ANGLE]，扫角取负、
     * 逆时针往回收，涨多少就收多少。整段轨道弧仍是 [START_ANGLE] → +[SWEEP_ANGLE]。
     */
    const val END_ANGLE = START_ANGLE + SWEEP_ANGLE

    /**
     * 进度弧该扫过的角度（度，恒为 0~[SWEEP_ANGLE] 的正数）。
     *
     * 只表示「填了多少」，方向由调用方决定：从 [END_ANGLE] 起画负值（见 [END_ANGLE] 的说明）。
     */
    fun progressSweepDeg(progress: Float): Float =
        angleAt(progress) - START_ANGLE


    /**
     * 竖排文字块整体离弧底（视图底边）的余量（px）：取视图高度的 6%（380 表盘 → 8px）。
     *
     * 再往下压就贴到弧线本身了：弧越往下越窄，文字块得给自己留出弧的粗细 + 一点呼吸。
     */
    fun textBlockBottomInsetPx(viewHeightPx: Int): Int =
        (viewHeightPx.coerceAtLeast(0) * 0.06f + 0.5f).toInt()

    /**
     * 竖排三行文字块的高度上限（占视图高度的比例）。
     *
     * 手表上 12sp 的行高约 30px（density 2）～ 40px（density 3），三行 + 底部余量落在
     * 45% 以内——底栏只留弧那么高时，文字块不会顶出弧的上沿。测试拿它算出最上一行的
     * 高度、再核对那里碗还够不够宽。
     */
    const val TEXT_BLOCK_MAX_HEIGHT_RATIO = 0.45f

    /**
     * 单行文字的高度估算（px）：取视图高度的 26%（380 表盘 → 34px，约等于 12sp 在 density 2
     * 的行高）。只是给「三行摞起来多高」一个统一口径，真机行高由字体自己定。
     */
    fun textLineHeightPx(viewHeightPx: Int): Int =
        (viewHeightPx.coerceAtLeast(0) * 0.26f + 0.5f).toInt()

    /**
     * 竖排第 [lineFromBottom] 行（0 = 最下面一行）文字中线离视图底边的高度（px）。
     *
     * 文字块整体贴底居中（见 DownloadListActivity 里的 `textStack`），所以第 0 行的中线在
     * 「底部余量 + 半行高」处，往上每行再加一个行高。碗在这一行还够不够宽，拿它去问
     * [bowlHalfWidthPx]。
     */
    fun textLineCenterPx(viewHeightPx: Int, lineFromBottom: Int): Float =
        textBlockBottomInsetPx(viewHeightPx) + textLineHeightPx(viewHeightPx) * (lineFromBottom + 0.5f)

    /**
     * 弧的「碗」在离底边 [distanceAboveBottomPx] 处还剩多宽（返回**半宽**，px）。
     *
     * 圆心在底边往上一个半径，所以该处离圆心 `R − d`，半宽就是弦长的一半：
     * `√(R² − (R − d)²)`。文字块越靠下越窄，三行文字的排布要按这个宽度算（见
     * `RoundGaugeGeometryTest` 里「三行数据竖排在碗底且每行都放得下」）。
     *
     * 形状上它是「先变宽、再变窄」：`d = 0` 时弧的最低点只有一个点（半宽 0），`d = R` 时正对
     * 圆心（半宽 = R，最宽），再过 `R` 就收回去，`d ≥ 2R` 时归 0。文字块只落在紧贴碗底那一小段，
     * 也就是曲线的左半段，所以越往下越窄。
     *
     * @param distanceAboveBottomPx 离视图底边的距离；`<= 0` 与 `>= 2R` 都返回 0
     */
    fun bowlHalfWidthPx(radiusPx: Float, distanceAboveBottomPx: Float): Float {
        if (radiusPx <= 0f) return 0f
        if (distanceAboveBottomPx <= 0f) return 0f
        val dy = radiusPx - distanceAboveBottomPx
        val squarish = radiusPx * radiusPx - dy * dy
        return if (squarish <= 0f) 0f else kotlin.math.sqrt(squarish)
    }
}
