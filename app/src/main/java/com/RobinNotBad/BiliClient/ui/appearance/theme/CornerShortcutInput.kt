package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.AbsSeekBar
import android.widget.Button
import android.widget.ImageButton
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.MenuActivity
import com.RobinNotBad.BiliClient.activity.user.HistoryActivity
import com.RobinNotBad.BiliClient.activity.user.WatchLaterActivity
import com.RobinNotBad.BiliClient.activity.user.favorite.FavoriteFolderListActivity
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 不创建覆盖层，不订阅传感器，不修改系统手势排除区；未启用时连判定器都不创建。 */
internal class CornerShortcutInput private constructor(private val activity: Activity, private val bindings: CornerBindings) {
    companion object {
        fun create(activity: Activity, pageId: String?): CornerShortcutInput? {
            if (!CornerShortcuts.eligiblePage(pageId) || !AppThemeStore.hasActivePluginOverrides(activity.filesDir)) return null
            val store = AppThemeStore.get(activity.filesDir)
            val conf = store.currentConfig()
            val id = conf.pageThemeOverrides[pageId] ?: conf.effectiveThemeId
            val def = store.registry.get(id) ?: return null
            val spec = def.cornerShortcuts ?: return null
            val screen = ScreenProfileFactory.fromContext(activity)
            if (screen.shape != ScreenShape.ROUND && !(screen.shape == ScreenShape.SQUARE && screen.roundAdaptEnabled)) return null
            return spec.resolve(def, store.settingsStore)?.let { CornerShortcutInput(activity, it) }
        }

        fun label(context: Context, action: String): String? {
            val res = when (action) {
                CornerShortcuts.OFF -> R.string.corner_shortcut_off
                "@shortcut/menu" -> R.string.corner_shortcut_menu
                "@shortcut/favorites" -> R.string.corner_shortcut_favorites
                "@shortcut/watch_later" -> R.string.corner_shortcut_watch_later
                "@shortcut/history" -> R.string.corner_shortcut_history
                else -> return null
            }
            return context.getString(res)
        }
    }

    private val swipe = CornerSwipe()
    private val accessibility = activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
    private val slop = ViewConfiguration.get(activity).scaledTouchSlop.toFloat()
    private val threshold = bindings.distanceDp * activity.resources.displayMetrics.density
    private var pending: String? = null
    private val rect = Rect()
    private val revision = AppThemeStore.storeRevision()
    private var activeStream = false

    fun abort() { pending = null; swipe.abort() }

    /** false 交给原始窗口；true 表示原始窗口已收到 CANCEL，不能再传给它本段 UP。 */
    fun intercept(e: MotionEvent, sendNativeCancel: (MotionEvent) -> Unit): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            activeStream = false
            pending = null
            val root = activity.window.decorView
            if (!allowed(e) || e.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER) return false
            val corner = CornerSwipe.origin(e.x, e.y, root.width, root.height) ?: return false
            val action = (if (corner == Corner.TOP) bindings.top else bindings.bottom) ?: return false
            if (!canOpen(action) || isSystemEdge(root, e) || protectedControl(root, e.x.toInt(), e.y.toInt(), 0)) return false
            pending = action
            activeStream = true
            swipe.begin(corner, e.x, e.y, e.eventTime, threshold, slop, ViewConfiguration.getLongPressTimeout().toLong())
            return false
        }
        if (!activeStream) return false
        val up = e.actionMasked == MotionEvent.ACTION_UP
        val cancel = e.actionMasked == MotionEvent.ACTION_CANCEL
        val route = if ((!up && e.actionMasked != MotionEvent.ACTION_MOVE) || !allowed(e)) swipe.abort()
            else swipe.sample(e.x, e.y, e.eventTime, up)
        if (up || cancel) activeStream = false
        when (route) {
            SwipeRoute.NATIVE -> return false
            SwipeRoute.CANCEL_NATIVE -> {
                val c = MotionEvent.obtain(e)
                try { c.action = MotionEvent.ACTION_CANCEL; sendNativeCancel(c) } finally { c.recycle() }
            }
            SwipeRoute.INVOKE -> pending?.let { action ->
                pending = null
                if (canOpen(action)) open(action)
            }
            SwipeRoute.EAT -> Unit
        }
        return true
    }

    private fun allowed(e: MotionEvent): Boolean = e.pointerCount == 1 && e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) &&
        activity.hasWindowFocus() && !activity.isFinishing && !activity.isDestroyed &&
        accessibility?.isTouchExplorationEnabled != true && activity.currentFocus?.onCheckIsTextEditor() != true &&
        AppThemeStore.storeRevision() == revision

    @Suppress("DEPRECATION")
    private fun isSystemEdge(root: View, e: MotionEvent): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val s = root.rootWindowInsets?.systemGestureInsets ?: return false
        return e.x < s.left || e.x >= root.width - s.right || e.y < s.top || e.y >= root.height - s.bottom
    }

    // 只在两处小弧内 DOWN 时命中测试，立即让出按钮、输入/拖动控件与横滑区域。
    private fun protectedControl(v: View, rawX: Int, rawY: Int, depth: Int): Boolean {
        if (v.visibility != View.VISIBLE || !v.getGlobalVisibleRect(rect) || !rect.contains(rawX, rawY)) return false
        if (depth >= 32 || v.onCheckIsTextEditor() || v is AbsSeekBar || v is Button || v is ImageButton ||
            v.canScrollHorizontally(-1) || v.canScrollHorizontally(1)) return true
        if (v is ViewGroup) for (i in v.childCount - 1 downTo 0)
            if (protectedControl(v.getChildAt(i), rawX, rawY, depth + 1)) return true
        return false
    }

    private fun destination(action: String): Class<out Activity>? = when (action) {
        "@shortcut/menu" -> MenuActivity::class.java
        "@shortcut/favorites" -> FavoriteFolderListActivity::class.java
        "@shortcut/watch_later" -> WatchLaterActivity::class.java
        "@shortcut/history" -> HistoryActivity::class.java
        else -> null
    }

    private fun canOpen(action: String): Boolean {
        val page = destination(action) ?: return false
        return !page.isInstance(activity) && (action == "@shortcut/menu" ||
            SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) != 0L)
    }

    private fun open(action: String) {
        val page = destination(action) ?: return
        val intent = Intent(activity, page)
        // 与宿主顶栏长按打开菜单的返回栈行为一致，不叠加多个菜单实例。
        if (action == "@shortcut/menu") intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        activity.startActivity(intent)
    }
}
