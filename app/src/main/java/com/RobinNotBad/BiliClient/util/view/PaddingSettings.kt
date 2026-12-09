package com.RobinNotBad.BiliClient.util.view

import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 「界面边距」三格（横向 / 上 / 下）在 Android 侧的读写入口。
 *
 * 三处调用点（页面 [com.RobinNotBad.BiliClient.activity.base.BaseActivity]、伪装页
 * `activity/disguise/DisguiseRoundPadding.kt`、弹窗 `util/TerminalDialog.kt`）以前各自写一遍
 * `SharedPreferencesUtil.getInt(PADDING_H, 0)` / `getInt(PADDING_V, 0)`。反馈 #480 把纵向拆成
 * 上、下两格之后，「老用户的旧纵向值要迁移成上下两格」这件事如果也各抄一遍，就又多出三份真相，
 * 因此取值与迁移统一收在这里，算法与迁移规则仍在纯函数 [RoundInsets.readPercents] 里。
 */
object PaddingSettings {

    /** 读三格百分比（顺带完成旧键 `paddingV_percent` 的一次性迁移）。 */
    fun readPercents(): RoundInsets.PaddingPercents = RoundInsets.readPercents(
        { key, default -> SharedPreferencesUtil.getInt(key, default) },
        { key, value -> SharedPreferencesUtil.putInt(key, value) }
    )
}
