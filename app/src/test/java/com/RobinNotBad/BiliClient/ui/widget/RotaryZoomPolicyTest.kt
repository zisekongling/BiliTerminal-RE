package com.RobinNotBad.BiliClient.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [RotaryZoomPolicy] 的纯 JVM 单测（26.12.08 表冠缩放：看图页 / 播放页两组 + 两条灵敏度）。
 *
 * 这里只钉**倍率算术**，不碰 View：图片页的 1x~6.25x 与播放页的 1x~5x 都是调用方传进来的区间，
 * 所以两个区间各测一遍「一步到顶」的钳制；端点、NaN、上下限倒挂是线上真会遇到的三种输入
 * （倍率来自 `PhotoView.scale` / `layout_video.scaleX`，都可能被别的路径写成怪值）。
 */
class RotaryZoomPolicyTest {

    /** 图片页的倍率区间，与 [ImageViewerZoomPolicy] 的常量同值（这里写字面量避免依赖纯函数之外的东西）。 */
    private val imageMin = 1f
    private val imageMax = 6.25f

    /** 播放页的倍率区间，与 `PlayerZoomPolicy.MIN_SCALE` / `MAX_SCALE` 同值。 */
    private val videoMin = 1f
    private val videoMax = 5f

    /** 浮点比较容差：缩放是一路乘除出来的，不能按 == 判。 */
    private val eps = 1e-4f

    // ---------- resolveStep ----------

    @Test
    fun 灵敏度填零时回落到该页的默认值() {
        // 0 在设置里就是「用默认值」：图片 1.15、视频 1.08
        assertEquals(
            RotaryZoomPolicy.IMAGE_DEFAULT_STEP,
            RotaryZoomPolicy.resolveStep(0f, RotaryZoomPolicy.IMAGE_DEFAULT_STEP),
            eps
        )
        assertEquals(
            RotaryZoomPolicy.VIDEO_DEFAULT_STEP,
            RotaryZoomPolicy.resolveStep(0f, RotaryZoomPolicy.VIDEO_DEFAULT_STEP),
            eps
        )
    }

    @Test
    fun 灵敏度是缺省浮点垃圾时回落到默认值() {
        assertEquals(
            RotaryZoomPolicy.IMAGE_DEFAULT_STEP,
            RotaryZoomPolicy.resolveStep(Float.NaN, RotaryZoomPolicy.IMAGE_DEFAULT_STEP),
            eps
        )
        assertEquals(
            RotaryZoomPolicy.VIDEO_DEFAULT_STEP,
            RotaryZoomPolicy.resolveStep(Float.POSITIVE_INFINITY, RotaryZoomPolicy.VIDEO_DEFAULT_STEP),
            eps
        )
    }

    @Test
    fun 灵敏度是负数时回落到默认值() {
        assertEquals(
            RotaryZoomPolicy.IMAGE_DEFAULT_STEP,
            RotaryZoomPolicy.resolveStep(-2f, RotaryZoomPolicy.IMAGE_DEFAULT_STEP),
            eps
        )
    }

    @Test
    fun 正常灵敏度原样返回() {
        assertEquals(1.2f, RotaryZoomPolicy.resolveStep(1.2f, RotaryZoomPolicy.IMAGE_DEFAULT_STEP), eps)
        assertEquals(2f, RotaryZoomPolicy.resolveStep(2f, RotaryZoomPolicy.VIDEO_DEFAULT_STEP), eps)
    }

    @Test
    fun 灵敏度越界时被钳进上下限() {
        // 0.5 太小 → 下界 1.01；5 太大 → 上界 3
        assertEquals(
            RotaryZoomPolicy.MIN_STEP,
            RotaryZoomPolicy.resolveStep(0.5f, RotaryZoomPolicy.IMAGE_DEFAULT_STEP),
            eps
        )
        assertEquals(
            RotaryZoomPolicy.MAX_STEP,
            RotaryZoomPolicy.resolveStep(5f, RotaryZoomPolicy.IMAGE_DEFAULT_STEP),
            eps
        )
    }

    @Test
    fun 灵敏度上下限本身是边界值() {
        assertEquals(
            RotaryZoomPolicy.MIN_STEP,
            RotaryZoomPolicy.resolveStep(RotaryZoomPolicy.MIN_STEP, RotaryZoomPolicy.IMAGE_DEFAULT_STEP),
            eps
        )
        assertEquals(
            RotaryZoomPolicy.MAX_STEP,
            RotaryZoomPolicy.resolveStep(RotaryZoomPolicy.MAX_STEP, RotaryZoomPolicy.VIDEO_DEFAULT_STEP),
            eps
        )
    }

    @Test
    fun 回落值自身不可用时用最小步长兜底() {
        // 回落值被传成 NaN / 0 时也不能把 NaN 交出去：一律退到 MIN_STEP
        assertEquals(
            RotaryZoomPolicy.MIN_STEP,
            RotaryZoomPolicy.resolveStep(0f, Float.NaN),
            eps
        )
        assertEquals(
            RotaryZoomPolicy.MIN_STEP,
            RotaryZoomPolicy.resolveStep(0f, 0f),
            eps
        )
    }

    // ---------- nextScale ----------

    @Test
    fun 正方向一格是放大() {
        assertEquals(
            1.15f,
            RotaryZoomPolicy.nextScale(1f, 1f, 1.15f, imageMin, imageMax),
            eps
        )
        assertEquals(
            2.3f,
            RotaryZoomPolicy.nextScale(2f, 0.5f, 1.15f, imageMin, imageMax),
            eps
        )
    }

    @Test
    fun 反方向一格是缩小() {
        // 1.15 再往回转一格应当正好回到 1.0（乘除对称）
        assertEquals(
            1f,
            RotaryZoomPolicy.nextScale(1.15f, -1f, 1.15f, imageMin, imageMax),
            eps
        )
        assertEquals(
            2.5f,
            RotaryZoomPolicy.nextScale(2.7f, -1f, 1.08f, videoMin, videoMax),
            eps
        )
    }

    @Test
    fun 一步到顶时钳在上限() {
        // 5.9 × 1.15 = 6.785 > 6.25：图片页停在 6.25
        assertEquals(
            imageMax,
            RotaryZoomPolicy.nextScale(5.9f, 1f, 1.15f, imageMin, imageMax),
            eps
        )
        // 4.8 × 1.08 = 5.184 > 5：播放页停在 5
        assertEquals(
            videoMax,
            RotaryZoomPolicy.nextScale(4.8f, 1f, RotaryZoomPolicy.VIDEO_DEFAULT_STEP, videoMin, videoMax),
            eps
        )
    }

    @Test
    fun 一步到底时钳在下限() {
        // 缩小不能缩到 1 倍以下：1.05 / 1.15 = 0.91 → 1
        assertEquals(
            imageMin,
            RotaryZoomPolicy.nextScale(1.05f, -1f, 1.15f, imageMin, imageMax),
            eps
        )
    }

    @Test
    fun 当前倍率是NaN时回落到下限() {
        assertEquals(
            imageMin,
            RotaryZoomPolicy.nextScale(Float.NaN, 1f, 1.15f, imageMin, imageMax),
            eps
        )
        assertEquals(
            videoMin,
            RotaryZoomPolicy.nextScale(Float.NaN, -1f, RotaryZoomPolicy.VIDEO_DEFAULT_STEP, videoMin, videoMax),
            eps
        )
    }

    @Test
    fun 当前倍率是无穷时回落到下限() {
        assertEquals(
            imageMin,
            RotaryZoomPolicy.nextScale(Float.POSITIVE_INFINITY, 1f, 1.15f, imageMin, imageMax),
            eps
        )
        assertEquals(
            videoMin,
            RotaryZoomPolicy.nextScale(Float.NEGATIVE_INFINITY, -1f, 1.08f, videoMin, videoMax),
            eps
        )
    }

    @Test
    fun 上限小于下限时返回传进来的下限() {
        // 上下限倒挂（配置写反、或从 view 里读到的怪值）：没有放大余地，原样返回**参数里的下限**
        assertEquals(
            imageMax,
            RotaryZoomPolicy.nextScale(3f, 1f, 1.15f, imageMax, imageMin),
            eps
        )
        // 上下限相等同样没有放大余地
        assertEquals(
            2f,
            RotaryZoomPolicy.nextScale(2f, 1f, 1.15f, 2f, 2f),
            eps
        )
    }

    @Test
    fun 步长不大于一时按最小步长兜底而不是倒转方向() {
        // step = 0.5：若原样参与运算，「放大」会变成缩小（1 × 0.5）；兜底成 1.01 之后方向仍然向上
        val zoomedIn = RotaryZoomPolicy.nextScale(1f, 1f, 0.5f, imageMin, imageMax)
        assertTrue(zoomedIn > 1f)
        assertEquals(
            RotaryZoomPolicy.MIN_STEP,
            zoomedIn,
            eps
        )
        // step 是 NaN 时同样不能把 NaN 交出去
        val safe = RotaryZoomPolicy.nextScale(2f, 1f, Float.NaN, imageMin, imageMax)
        assertTrue(!safe.isNaN())
        assertEquals(2f * RotaryZoomPolicy.MIN_STEP, safe, eps)
    }

    @Test
    fun 连续转很多格也不会越过区间() {
        var scale = imageMin
        repeat(200) {
            scale = RotaryZoomPolicy.nextScale(scale, 1f, RotaryZoomPolicy.IMAGE_DEFAULT_STEP, imageMin, imageMax)
        }
        assertEquals(imageMax, scale, eps)
        repeat(400) {
            scale = RotaryZoomPolicy.nextScale(scale, -1f, RotaryZoomPolicy.IMAGE_DEFAULT_STEP, imageMin, imageMax)
        }
        assertEquals(imageMin, scale, eps)
    }
}
