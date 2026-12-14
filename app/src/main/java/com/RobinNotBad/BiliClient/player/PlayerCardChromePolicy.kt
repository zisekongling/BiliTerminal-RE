package com.RobinNotBad.BiliClient.player

/**
 * 页内卡片开合时该怎么处理新版控制层（控制台反馈 #261「锁定按钮在弹幕输入框的上方」）。
 *
 * <h3>为什么卡片打开要收起控制层</h3>
 * 遮罩 `card_bg` 虽然已经被 bringToFront 到新版 overlay 之上（0787a4e3），但它只是半透明的一层
 * （经典 `#70000000` / M3 `#D6000000`），底下那排锁定、更多按钮仍然透得出来，正好压在
 * 屏幕正中的输入卡片上——用户看到的就是按钮浮在卡片上面。唯一的干净解是卡片开着的时候
 * 把整层按钮收起来，关掉再放回去。
 *
 * <h3>锁定期间为什么什么都不做</h3>
 * [com.RobinNotBad.BiliClient.player.PlayerNewUiController.setLocked] 锁定是把整个 overlay 置为
 * GONE、再把 lockLayer 顶出来；而 `setControlsVisible()` 会把 overlay 重新置 VISIBLE。
 * 所以锁定态下绝不能顺手「收起控制层」，那等于把锁定层又盖回去。
 */
object PlayerCardChromePolicy {

    enum class Action {
        /** 播放中/暂停都算：卡片要独占画面，按钮整层收起。 */
        HIDE_CONTROLS,

        /** 卡片关掉，把控制层放回来（之后交给自动隐藏计时器）。 */
        RESTORE_CONTROLS,

        /** 锁定态：控制层归锁定流程管，这里不插手。 */
        NONE,
    }

    /**
     * @param cardOpen 遮罩当前是否可见（有卡片打开）
     * @param locked 是否处于锁定态
     */
    fun actionFor(cardOpen: Boolean, locked: Boolean): Action = when {
        locked -> Action.NONE
        cardOpen -> Action.HIDE_CONTROLS
        else -> Action.RESTORE_CONTROLS
    }
}