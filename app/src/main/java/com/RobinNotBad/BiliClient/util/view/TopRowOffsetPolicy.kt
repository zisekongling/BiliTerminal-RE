package com.RobinNotBad.BiliClient.util.view

/**
 * 列表顶部多一行（推荐页那张「回到上一批」卡片）时，**卡片下标**与**适配器下标**之间的换算。
 *
 * <h3>为什么要有这个东西</h3>
 * [com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter] 把那卡片做成列表里的第 0 项：
 * 有卡片时 `getItemCount()` 比卡片数多 1、绑定时把适配器下标整体减 1 才取到卡片。
 * 也就是说页面手里拿的是**卡片下标**，而 `notifyItemInserted/Removed` 要的是**适配器下标**，
 * 两者差一行。
 *
 * 26.12.01 控制台反馈 #349 就是漏了这一步：下拉刷新时列表先清空、卡片被插回第 0 项，
 * 紧接着按「第 0 项插入 k 张卡片」发通知，`RecyclerView` 便认为新卡片插在卡片**之前**，
 * 视口锚在卡片上、新卡片排到屏幕上方——用户看到的就是「刷新后不在顶部、要往上滚才看得见」。
 *
 * <h3>为什么单独抽成纯函数</h3>
 * 适配器和页面都 import android.*，JVM 单测里跑不起来；真正容易写错的是这个 ±1，
 * 所以把它放在这里由 `TopRowOffsetPolicyTest` 钉住，适配器与页面只做机械调用。
 */
object TopRowOffsetPolicy {

    /** 卡片下标 → 适配器下标（有顶部卡片时 +1）。 */
    @JvmStatic
    fun adapterPosition(cardIndex: Int, hasTopRow: Boolean): Int =
        if (hasTopRow) cardIndex + 1 else cardIndex

    /** 适配器下标 → 卡片下标（有顶部卡片时 -1；顶部卡片那一行本身换算出来是 -1）。 */
    @JvmStatic
    fun cardIndex(adapterPosition: Int, hasTopRow: Boolean): Int =
        if (hasTopRow) adapterPosition - 1 else adapterPosition
}
