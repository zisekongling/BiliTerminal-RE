package com.RobinNotBad.BiliClient.activity.settings

import android.app.Activity
import android.os.Build
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import androidx.annotation.LayoutRes
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 在页面正文解析期间准备同一模板的卡片。绑定和挂载只在主线程进行。 */
internal class SettingsCards(
    private val activity: Activity,
    @LayoutRes private val layout: Int,
    private val count: Int
) {
    private var ready: List<View>? = null
    private var waiting: ((List<View>) -> Unit)? = null

    init {
        // 与 AsyncLayoutInflaterX 一致，旧系统并发解析动画资源会出错。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            SharedPreferencesUtil.getBoolean(SharedPreferencesUtil.ASYNC_INFLATE_ENABLE, true)) {
            val inflater = activity.layoutInflater.cloneInContext(activity)
            CenterThreadPool.run {
                val rows = try {
                    inflate(inflater)
                } catch (_: RuntimeException) {
                    // 部分系统的控件构造要求主线程，正文就绪后再同步尝试。
                    emptyList()
                }
                activity.runOnUiThread {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        ready = rows
                        waiting?.let { bind(it) }
                    }
                }
            }
        } else {
            ready = emptyList()
        }
    }

    private fun inflate(inflater: LayoutInflater): List<View> {
        // 用独立的同类型父布局解析每张卡片的边距，避免从后台访问已挂载的视图树。
        val parent = LinearLayout(activity)
        return List(count) { inflater.inflate(layout, parent, false) }
    }

    fun bind(attach: (List<View>) -> Unit) {
        val rows = ready
        if (rows == null) {
            waiting = attach
            return
        }
        waiting = null
        attach(rows.ifEmpty { inflate(activity.layoutInflater) })
    }
}
