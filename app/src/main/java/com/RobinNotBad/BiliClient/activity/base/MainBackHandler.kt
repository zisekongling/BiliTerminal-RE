package com.RobinNotBad.BiliClient.activity.base

import android.os.Build
import android.os.SystemClock
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.MenuActivity
import com.RobinNotBad.BiliClient.util.BackExitPolicy
import com.RobinNotBad.BiliClient.util.BackExitPolicy.Action
import com.RobinNotBad.BiliClient.util.BackExitPolicy.Page
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 每个主界面或菜单独立记录双击时间，返回时读取最新设置。 */
internal class MainBackHandler(private val activity: BaseActivity) :
    OnBackPressedCallback(false), DefaultLifecycleObserver {
    private var lastPressMs = BackExitPolicy.NONE_PRESS_TIME

    init {
        // Android 13 起系统返回可能跳过 Activity.onBackPressed()，旧系统沿用原入口。
        if (Build.VERSION.SDK_INT >= 33) activity.lifecycle.addObserver(this)
    }

    override fun onCreate(owner: LifecycleOwner) {
        activity.onBackPressedDispatcher.addCallback(owner, this)
    }

    override fun onResume(owner: LifecycleOwner) {
        // 从设置子页回来立即生效。关闭时不拦截系统原有的返回。
        isEnabled = backToMenuEnabled()
    }

    @Suppress("DEPRECATION")
    override fun handleOnBackPressed() {
        // 先让短视频面板、排序和多选处理。子页走 super 时会再进分发器，临时停用防止递归。
        isEnabled = false
        try {
            activity.onBackPressed()
        } finally {
            isEnabled = true
        }
    }

    private fun backToMenuEnabled() = SharedPreferencesUtil.getBoolean(SettingsKeys.BACK_TO_MENU, false)

    /** 返回 false 时由调用页继续走原有的返回流程。 */
    fun handle(): Boolean {
        val backToMenu = backToMenuEnabled()
        if (activity is MenuActivity && !backToMenu) return false

        val isRoot = activity.isTaskRoot
        val page = when {
            activity is MenuActivity -> Page.MENU
            activity !is InstanceActivity -> return false
            isRoot || (backToMenu && isMenuEntry()) -> Page.MAIN
            else -> Page.CHILD
        }
        val toBackground = SharedPreferencesUtil.getBoolean(SettingsKeys.EXIT_TO_BACKGROUND, false)
        val decision = BackExitPolicy.decide(
            backDisabled = SharedPreferencesUtil.getBoolean(SettingsKeys.BACK_DISABLE, false),
            isTaskRoot = isRoot,
            doubleExitEnabled = SharedPreferencesUtil.getBoolean(SettingsKeys.BACK_DOUBLE_EXIT, false),
            exitToBackgroundEnabled = toBackground,
            nowMs = SystemClock.elapsedRealtime(),
            lastPressMs = lastPressMs,
            backToMenuEnabled = backToMenu,
            page = page,
        )
        lastPressMs = decision.nextLastPressMs
        when (decision.action) {
            Action.IGNORE -> return true
            Action.SUPER_BACK -> return false
            Action.OPEN_MENU -> (activity as InstanceActivity).menuClick.run()
            Action.PROMPT_DOUBLE_EXIT -> {
                val message = if (toBackground) R.string.msg_back_double_to_background else R.string.msg_back_double_exit
                MsgUtil.showMsg(activity.getString(message))
            }
            Action.MOVE_TO_BACK -> {
                if (!activity.moveTaskToBack(true)) {
                    if (page != Page.MENU) return false
                    activity.finishAffinity()
                }
            }
            Action.FINISH_TASK -> activity.finishAffinity()
        }
        return true
    }

    private fun isMenuEntry(): Boolean {
        // 菜单切换栏目时下方可能还有页面。文件夹也会透传「缓存」的 from，须同时匹配注册类。
        val from = activity.intent.getStringExtra("from") ?: return false
        return MenuActivity.btnNames[from]?.second == activity.javaClass
    }
}
