package com.RobinNotBad.BiliClient.activity.user

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.MySpaceConfig
import com.RobinNotBad.BiliClient.util.MySpacePins
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog

internal object MySpaceMenuPins {
    /** 两个列表都只接管长按；添加或取消绝不触发该行的短按动作。 */
    fun bind(activity: Activity, row: View, source: String, title: String) {
        row.setOnLongClickListener {
            TerminalDialog.menu(activity, title, listOf(activity.getString(R.string.myspace_pin_add))) {
                val enabled = SharedPreferencesUtil.loadMenuEnabled()
                val updated = MySpacePins.append(enabled, source)
                val added = updated != enabled
                if (added) SharedPreferencesUtil.saveMenuEnabled(updated)
                MsgUtil.showMsg(activity.getString(if (added) R.string.myspace_pin_added else R.string.myspace_pin_exists))
            }.show()
            true
        }
    }

    fun item(context: Context, source: String): MySpaceMenu.Item? = when (source) {
        MySpaceConfig.KEY_MORE_BUTTON -> MySpaceMenu.Item(source, R.drawable.icon_menu, context.getString(R.string.myspace_pin_more))
        MySpaceConfig.KEY_LOGOUT -> MySpaceMenu.Item(source, R.drawable.icon_logout, context.getString(R.string.uitext_myspaceactivity_004))
        else -> MySpaceMenu.itemOf(context, source)
    }

    fun label(context: Context, source: String): String = when (source) {
        "follow" -> context.getString(R.string.myspace_pin_follow)
        else -> item(context, source)?.label.orEmpty()
    }

    /** 关闭创作中心、我的更多为空或可选项不存在时保留排序，但不显示无法使用的入口。 */
    fun available(context: Context, source: String): Boolean = when (source) {
        "creative" -> SharedPreferencesUtil.getBoolean(SettingsKeys.CREATIVE_ENABLE, true)
        MySpaceConfig.KEY_MORE_BUTTON -> SharedPreferencesUtil.loadMySpaceLayout().more.isNotEmpty()
        else -> item(context, source) != null
    }

    fun open(activity: Activity, source: String) {
        val mid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)
        if (mid <= 0L || !available(activity, source)) return
        when (source) {
            MySpaceConfig.KEY_LOGOUT -> activity.confirmMySpaceLogout()
            MySpaceConfig.KEY_MORE_BUTTON -> activity.startActivity(Intent(activity, MySpaceMoreActivity::class.java))
            else -> MySpaceMenu.open(activity, source, mid)
        }
    }
}
