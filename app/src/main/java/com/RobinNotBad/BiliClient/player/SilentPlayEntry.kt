package com.RobinNotBad.BiliClient.player

import android.view.View
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 详情页「播放 / 静音播放」这对按钮的统一接线。
 *
 * 只有内置播放器（PLAYER_TERMINAL）能被静音：MTV / 凉腕是别人的进程，我们既压不到它的增益，
 * 也拿不到它的 Activity 去传 extra。选定外部播放器时把静音按钮收起来、让「播放」占满整行
 * （GONE 的兄弟节点不参与 LinearLayout 权重分配，所以不需要改 layoutParams）。
 *
 * 静音**范围**由调用方决定：点「静音播放」= 这一次静音，不写任何偏好；
 * 「默认静音播放」是设置项，判定在 PlayerApi 侧（所有入口都带），不在这里。
 */
object SilentPlayEntry {

    /** 「内置播放器」在 SettingsKeys.PLAYER 里的取值（与 PlayerApi / SettingPlayerChooseActivity 同字面量）。 */
    const val PLAYER_TERMINAL = "terminalPlayer"

    /** 当前选定的播放器是否支持静音播放。未选过（"null"）时按不支持处理（选择页会先拦一道）。 */
    fun isSupported(): Boolean =
        SharedPreferencesUtil.getString(SettingsKeys.PLAYER, "null") == PLAYER_TERMINAL

    /**
     * 绑定两颗按钮，顺带按当前播放器决定静音按钮是否显示。
     *
     * @param mutePlay 静音按钮；不支持时可空
     * @param onPlay 回调参数 = 这一次是否要求静音起播
     */
    fun bind(play: View, mutePlay: View?, onPlay: (Boolean) -> Unit) {
        play.setOnClickListener { onPlay(false) }
        if (mutePlay != null) {
            mutePlay.setOnClickListener { onPlay(true) }
            mutePlay.visibility = if (isSupported()) View.VISIBLE else View.GONE
        }
    }

    /**
     * 把「这一次要不要静音」写进 PlayerData。
     *
     * 必须挂在 PlayerData 上而不是全局标记：详情页三条起播分支里有两支会**新建**对象
     * （续播分支 toPlayerData(resumeIndex)、分P 选择页 toPlayerData(position)），
     * 全局标记会在「点静音播放 → 进分P 选择页 → 点别的」之间串场。
     */
    fun requestMute(data: PlayerData?, muted: Boolean) {
        if (data != null) data.muteOnStart = muted
    }
}
