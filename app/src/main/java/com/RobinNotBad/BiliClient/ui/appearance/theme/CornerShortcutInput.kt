package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.view.KeyEvent
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.AbsSeekBar
import android.widget.Button
import android.widget.ImageButton
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.RobinNotBad.BiliClient.ui.appearance.ColorMode
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.MenuActivity
import com.RobinNotBad.BiliClient.activity.user.HistoryActivity
import com.RobinNotBad.BiliClient.activity.user.WatchLaterActivity
import com.RobinNotBad.BiliClient.activity.user.favorite.FavoriteFolderListActivity
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 只有用户启用后才判定输入；不订阅传感器，也不改变系统手势排除区域。 */
internal class CornerShortcutInput private constructor(
    private val activity: Activity,
    private val bindings: CornerBindings?,
    private val spec: QuickPanelV1?,
    private val panelDistance: Float,
    private val look: ResolvedAppearance,
    private val round: Boolean
) {
    companion object {
        private const val PANEL = "native:quick_panel"
        fun create(activity: Activity, pageId: String?): CornerShortcutInput? {
            if (pageId == null || !CornerShortcuts.eligiblePage(pageId) || !AppThemeStore.hasActivePluginOverrides(activity.filesDir)) return null
            val store = AppThemeStore.get(activity.filesDir)
            val conf = store.currentConfig()
            val id = conf.pageThemeOverrides[pageId] ?: conf.effectiveThemeId
            val def = store.registry.get(id) ?: return null
            val screen = ScreenProfileFactory.fromContext(activity)
            val round = screen.shape == ScreenShape.ROUND || screen.roundAdaptEnabled
            val direct = if (screen.shape == ScreenShape.ROUND || (screen.shape == ScreenShape.SQUARE && screen.roundAdaptEnabled))
                def.cornerShortcuts?.resolve(def, store.settingsStore) else null
            val look = store.resolveCurrent(AppearanceScope.Page(pageId), ColorMode.isLight(), screen)
            val modules = look.nativeModules
            val owner = modules.quickPanelOwner?.let { store.registry.get(it) }
            val spec = modules.quickPanel?.takeIf { panel ->
                !screen.touchExploration && !screen.highContrast && screen.fontScale < 1.6f &&
                    owner != null && panel.enabled(owner, store.settingsStore)
            }
            if (direct == null && spec == null) return null
            val distance = if (spec != null && owner != null) spec.userDistance(owner, store.settingsStore) else 32f
            return CornerShortcutInput(activity, direct, spec, distance, look, round)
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
    private var pending: String? = null
    private val rect = Rect()
    private val revision = AppThemeStore.storeRevision()
    private var activeStream = false

    private var panel: QuickPanelOverlay? = null
    private var ownsPanelTouch = false
    private var ownsPanelBack = false
    private var backCallback: OnBackPressedCallback? = null
    private val explorationChanged = AccessibilityManager.TouchExplorationStateChangeListener { on -> if (on) abort() }

    fun abort() { pending = null; swipe.abort(); dismissPanel() }

    private fun dismissPanel() {
        val view = panel ?: return
        panel = null
        accessibility?.removeTouchExplorationStateChangeListener(explorationChanged)
        backCallback?.remove(); backCallback = null
        (view.parent as? ViewGroup)?.removeView(view)
    }

    private fun usableWindow() = activity.hasWindowFocus() && !activity.isFinishing && !activity.isDestroyed &&
        accessibility?.isTouchExplorationEnabled != true && activity.currentFocus?.onCheckIsTextEditor() != true &&
        AppThemeStore.storeRevision() == revision

    private fun available() = spec?.actions.orEmpty().filter { canOpen(it) }

    private fun panelFits(): Boolean {
        val spec = spec ?: return false
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return false
        return QuickPanelArc.slots(root.width, root.height, activity.resources.displayMetrics.density, look.screen.safeInsetsPx,
            round, spec, available(), 0f).isNotEmpty()
    }

    private fun showPanel() {
        val spec = spec ?: return
        if (panel != null || !usableWindow()) return
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val view = QuickPanelOverlay(activity, spec, look, ::available, { id ->
            val ok = panel != null && usableWindow() && id in available()
            dismissPanel()
            if (ok) open(id)
        }, ::dismissPanel)
        if (!view.fits(root.width, root.height)) return
        panel = view
        root.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        accessibility?.addTouchExplorationStateChangeListener(explorationChanged)
        (activity as? ComponentActivity)?.let { owner ->
            backCallback = object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = dismissPanel()
            }.also { owner.onBackPressedDispatcher.addCallback(owner, it) }
        }
    }

    /** 旧系统（及覆写 onBackPressed 的浏览页）按键只在本面板打开时成对消费。 */
    fun back(e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_BACK) return false
        if (e.action == KeyEvent.ACTION_DOWN) {
            if (e.repeatCount == 0) ownsPanelBack = panel != null
            return ownsPanelBack
        }
        if (e.action != KeyEvent.ACTION_UP || !ownsPanelBack) return false
        ownsPanelBack = false
        if (!e.isCanceled) dismissPanel()
        return true
    }

    fun crown(e: MotionEvent): Boolean {
        val current = panel ?: return false
        if (!usableWindow()) { dismissPanel(); return false }
        if (!current.spec.crownScroll || ownsPanelTouch || !ThemeHardwareInput.mayUse(activity)) return false
        return ThemeHardwareInput.crownAxis(e)?.let(current::crown) ?: false
    }

    /** false 交给原始窗口；true 表示原始窗口已收到 CANCEL，不能再传给它本段 UP。 */
    fun intercept(e: MotionEvent, sendNativeCancel: (MotionEvent) -> Unit): Boolean {
        val down = e.actionMasked == MotionEvent.ACTION_DOWN
        if (down) ownsPanelTouch = false
        val current = panel
        if (current != null || ownsPanelTouch) {
            if (down && current != null) {
                if (!allowed(e) || e.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER ||
                    isSystemEdge(activity.window.decorView, e) || !current.acceptsDown(e)) {
                    // 面板外的第一次 DOWN 直接传给原页；本次不从另一个角再次弹出。
                    dismissPanel()
                    return false
                }
                ownsPanelTouch = true
            }
            if (ownsPanelTouch) {
                if (!allowed(e) || e.actionMasked == MotionEvent.ACTION_CANCEL) dismissPanel() else current?.handle(e)
                if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) ownsPanelTouch = false
                return true
            }
        }
        if (down) {
            activeStream = false
            pending = null
            val root = activity.window.decorView
            if (!allowed(e) || e.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER) return false
            if (isSystemEdge(root, e)) return false
            val directCorner = bindings?.let { CornerSwipe.origin(e.x, e.y, root.width, root.height) }
            val direct = when (directCorner) { Corner.TOP -> bindings?.top; Corner.BOTTOM -> bindings?.bottom; null -> null }
            val corner = if (direct != null) directCorner!! else QuickPanelArc.corner(e.x, e.y, root.width, root.height, round) ?: return false
            val action = direct ?: if (spec?.handles(corner) == true && (if (corner == Corner.TOP) bindings?.top else bindings?.bottom) == null &&
                panelFits()) PANEL else return false
            if ((action != PANEL && !canOpen(action)) || protectedControl(root, e.x.toInt(), e.y.toInt(), 0)) return false
            pending = action
            activeStream = true
            val distance = if (action == PANEL) panelDistance else bindings!!.distanceDp
            swipe.begin(corner, e.x, e.y, e.eventTime, distance * activity.resources.displayMetrics.density, slop,
                ViewConfiguration.getLongPressTimeout().toLong())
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
                if (action == PANEL) showPanel() else if (canOpen(action)) open(action)
            }
            SwipeRoute.EAT -> Unit
        }
        return true
    }

    private fun allowed(e: MotionEvent): Boolean = e.pointerCount == 1 && e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) &&
        usableWindow() && e.flags and MotionEvent.FLAG_WINDOW_IS_OBSCURED == 0 &&
        (Build.VERSION.SDK_INT < 29 || e.flags and MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED == 0)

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
