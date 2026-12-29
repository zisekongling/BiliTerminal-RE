package com.RobinNotBad.BiliClient.activity.player

import android.view.View
import kotlin.math.roundToInt

/** 字幕独立于控制层，控制栏收起后仍需避开常驻的 3X 锁定胶囊。 */
internal object PlayerSubtitleClearance {
    fun bind(subtitle: View, capsule: View) {
        // 胶囊首次显示、字幕换行/字号变化、控制栏显隐及软件旋屏都可能改变实际布局。
        // 保持原字幕底边距与胶囊位置，只对字幕的绘制位置做必要的下移，不改变拖入锁定的命中区。
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            refresh(subtitle, capsule)
        }
        subtitle.addOnLayoutChangeListener(listener)
        capsule.addOnLayoutChangeListener(listener)
        (capsule.parent as? View)?.addOnLayoutChangeListener(listener)
    }

    fun refresh(subtitle: View, capsule: View) {
        val controls = capsule.parent as? View
        // activity_player.xml 中字幕与控制层同属 root_layout；两者共同旋转，
        // 因此用未施加 translationY 的布局坐标比较，不受旧避让量或旋屏影响。
        val dy = if (subtitle.visibility == View.VISIBLE &&
            capsule.visibility == View.VISIBLE && capsule.height > 0 &&
            controls != null && controls.visibility == View.VISIBLE && controls.parent === subtitle.parent
        ) {
            downwardTranslation(
                subtitle.top,
                controls.top + capsule.bottom,
                controls.bottom - subtitle.bottom,
                (4f * subtitle.resources.displayMetrics.density).roundToInt()
            )
        } else 0f
        if (subtitle.translationY != dy) subtitle.translationY = dy
    }

    // 顶部胶囊通常不影响字幕。极矮屏或多行大字重叠时，最多下移到底边。
    internal fun downwardTranslation(subtitleTop: Int, capsuleBottom: Int, roomBelow: Int, gapPx: Int): Float =
        (capsuleBottom + gapPx - subtitleTop).coerceIn(0, roomBelow.coerceAtLeast(0)).toFloat()
}
