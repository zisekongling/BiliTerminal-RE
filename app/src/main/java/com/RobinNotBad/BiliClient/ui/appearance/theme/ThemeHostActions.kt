package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.app.Activity
import android.content.Intent
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.MenuActivity
import com.RobinNotBad.BiliClient.activity.dynamic.DynamicActivity
import com.RobinNotBad.BiliClient.activity.search.SearchActivity
import com.RobinNotBad.BiliClient.activity.settings.SettingMainActivity
import com.RobinNotBad.BiliClient.activity.settings.ThemeManagerActivity
import com.RobinNotBad.BiliClient.activity.user.HistoryActivity
import com.RobinNotBad.BiliClient.activity.user.MySpaceActivity
import com.RobinNotBad.BiliClient.activity.video.RecommendActivity
import com.RobinNotBad.BiliClient.activity.video.local.LocalListActivity

/**
 * Layout DSL v2 宿主安全动作路由器。
 *
 * 所有 `@action/<name>` 指令只能触发宿主预定义的安全导航或刷新动作，
 * 绝不反射调用未知类，也不允许主题携带可执行逻辑。
 */
object ThemeHostActions {

    fun execute(
        activity: Activity,
        actionId: String,
        onRefresh: (() -> Unit)? = null
    ) {
        if (activity.isFinishing) return
        when (actionId) {
            "@action/back" -> activity.finish()
            "@action/open_menu" -> {
                if (activity is MenuActivity) return
                activity.startActivity(Intent(activity, MenuActivity::class.java))
            }
            "@action/open_search" -> {
                if (activity is SearchActivity) return
                activity.startActivity(Intent(activity, SearchActivity::class.java))
            }
            "@action/open_recommend" -> {
                if (activity is RecommendActivity) return
                val intent = Intent(activity, RecommendActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                activity.startActivity(intent)
            }
            "@action/open_history" -> {
                if (activity is HistoryActivity) return
                activity.startActivity(Intent(activity, HistoryActivity::class.java))
            }
            "@action/open_downloads" -> {
                if (activity is LocalListActivity) return
                activity.startActivity(Intent(activity, LocalListActivity::class.java))
            }
            "@action/open_dynamic" -> {
                if (activity is DynamicActivity) return
                activity.startActivity(Intent(activity, DynamicActivity::class.java))
            }
            "@action/open_myspace" -> {
                if (activity is MySpaceActivity) return
                activity.startActivity(Intent(activity, MySpaceActivity::class.java))
            }
            "@action/open_settings" -> {
                if (activity is SettingMainActivity) return
                activity.startActivity(Intent(activity, SettingMainActivity::class.java))
            }
            "@action/open_theme_manager" -> {
                if (activity is ThemeManagerActivity) return
                activity.startActivity(Intent(activity, ThemeManagerActivity::class.java))
            }
            "@action/refresh" -> {
                if (onRefresh != null) {
                    onRefresh.invoke()
                } else {
                    val srl = activity.findViewById<SwipeRefreshLayout?>(R.id.swipeRefreshLayout)
                    srl?.isRefreshing = true
                }
            }
        }
    }
}
