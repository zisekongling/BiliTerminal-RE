package com.RobinNotBad.BiliClient.util.view

import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * 校准配置的**自动回退**判据（纯函数，便于单测）。
 *
 * <h3>为什么需要</h3>
 * [ScreenProfile.valid] 只保证可视区 ≥ 物理尺寸的 70%，但「合法」不等于「能用」：
 * 极端配置（大 R 角把内接框压得只剩一条、圆屏可视区本身很窄）仍然可能把界面挤到点不到。
 * 用户的校准数据一旦落盘就每页都吃，不能让用户把自己锁在界面外——所以除了
 * 「设置页固定清除入口」，读配置时还会按这里的判据自动回退并留下提示。
 *
 * <h3>判据只看校准本身</h3>
 * 不掺「界面边距」百分比：那是用户显式设的留白，用户自己知道自己在收窄，
 * 不该由校准的回退逻辑替他撤销。回退只针对校准数据自己的几何。
 *
 * <h3>可达性（单测 `CalibrationRecoveryPolicyTest` 钉住）</h3>
 * 在当前约束下**只有两条判据会真的触发**：
 * - [Reason.INVALID]：[ScreenProfile.valid] 不过；
 * - [Reason.SHORT_EDGE_TOO_SMALL]：可视区最短边 < [MIN_SHORT_EDGE_PX]（如 16×16 极小屏）。
 *
 * 其余四条是**防御性兜底，当前恒不触发**，因为：
 * - 可视区两条：`valid()` 已经要求可视区 ≥ 物理尺寸的 70%，永远高于这里的 40%；
 * - 内接框两条：圆角被 `maxRadius = min(w,h)/2` 封顶，纵向内缩 `dy = r*(1-√0.5)` 时
 *   band 的横向切割 ≈ `0.2929r`，内接框宽 ≈ 物理宽的 70.7%、高 ≈ 物理高的 49.5% 以上，
 *   都远高于 40%。
 *
 * 留着它们是因为它们是「`valid()` 一旦放宽」时的第一道防线；真要删，先确认放宽后的下限
 * 仍能把内接框挡在 40% 以上。
 */
object CalibrationRecoveryPolicy {

    /** 触发回退的原因（设置页提示与日志都按名字取）。 */
    enum class Reason {
        /** 配置本身不合法（不该出现，出现即回退）。 */
        INVALID,
        /** 可视宽度不足物理宽度的 [MIN_VISIBLE_PERCENT]（当前恒不触发，见类注释）。 */
        VISIBLE_TOO_NARROW,
        /** 可视高度不足物理高度的 [MIN_VISIBLE_PERCENT]（当前恒不触发，见类注释）。 */
        VISIBLE_TOO_SHORT,
        /** 可视区最短边小于 [MIN_SHORT_EDGE_PX]，连一行字都放不下。 */
        SHORT_EDGE_TOO_SMALL,
        /** 圆角 / 圆屏把内接框压得不足物理宽度的 [MIN_VISIBLE_PERCENT]（当前恒不触发，见类注释）。 */
        INSCRIBED_BOX_TOO_NARROW,
        /** 内接框高度不足物理高度的 [MIN_VISIBLE_PERCENT]（当前恒不触发，见类注释）。 */
        INSCRIBED_BOX_TOO_SHORT
    }

    /** 可视区（以及内接框）占物理尺寸的百分比下限。 */
    const val MIN_VISIBLE_PERCENT = 40

    /** 可视区最短边的像素下限：240×240 圆屏按 70% 收也还有 168px，96px 以下视为不可用。 */
    const val MIN_SHORT_EDGE_PX = 96

    /**
     * 该配置是否需要自动回退；不需要返回 null。
     *
     * 240×240 / 320×320 / 466×466 圆屏、640×160 / 800×240 词典笔横屏、大 R 角与四角不对称
     * 的正常校准都不会触发（它们的可视区都远高于 40%，内接框也够宽）；
     * 词典笔横屏**不按长宽比判**——640×160 的可视区本来就接近 4:1，那是设备形态不是错误配置。
     */
    fun rollbackReason(profile: ScreenProfile): Reason? {
        if (!profile.valid()) return Reason.INVALID
        if (profile.w * 100 < profile.width * MIN_VISIBLE_PERCENT) return Reason.VISIBLE_TOO_NARROW
        if (profile.h * 100 < profile.height * MIN_VISIBLE_PERCENT) return Reason.VISIBLE_TOO_SHORT
        if (minOf(profile.w, profile.h) < MIN_SHORT_EDGE_PX) return Reason.SHORT_EDGE_TOO_SMALL

        val dy = when (profile.shape) {
            ScreenProfile.Shape.RECT -> 0
            ScreenProfile.Shape.ROUNDED -> ceil(profile.radii.maxOrNull()!! * (1 - sqrt(0.5))).toInt()
            else -> ceil(profile.h * (1 - sqrt(0.5)) / 2).toInt()
        }
        val box = profile.band(profile.top + dy, profile.height - profile.bottom - dy)
        val boxWidth = profile.width - box.left - box.right
        // band 只约束横向，纵向内接区间就是可视区再各收 dy
        val boxHeight = profile.h - 2 * dy
        if (boxWidth * 100 < profile.width * MIN_VISIBLE_PERCENT) return Reason.INSCRIBED_BOX_TOO_NARROW
        if (boxHeight * 100 < profile.height * MIN_VISIBLE_PERCENT) return Reason.INSCRIBED_BOX_TOO_SHORT
        return null
    }
}
