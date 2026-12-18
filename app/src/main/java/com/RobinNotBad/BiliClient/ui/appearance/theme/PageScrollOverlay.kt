package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.RoundListEffect
import com.RobinNotBad.BiliClient.util.PowerSaveManager
import java.util.Date
import java.util.IdentityHashMap
import kotlin.math.roundToInt

/** 仅挂在本页内容容器内；不申请悬浮窗权限、不盖住其它 Activity 或系统窗口。 */
class PageScrollOverlay private constructor(
    private val activity: BaseActivity,
    private val root: FrameLayout,
    private val list: RecyclerView,
    private val spec: ScrollOverlaySpec,
    private val appearance: ResolvedAppearance,
    private val refresh: (() -> Unit)?
) {
    companion object {
        fun attach(activity: BaseActivity, page: String?, list: RecyclerView, refresh: (() -> Unit)?): PageScrollOverlay? {
            if (page == null || page !in ScrollOverlaySpec.PAGES || activity.isFinishing || activity.isDestroyed ||
                !AppThemeStore.hasActivePluginOverrides(activity.filesDir)) return null
            val store = AppThemeStore.get(activity.filesDir)
            val config = store.currentConfig()
            val spec = store.registry.get(config.pageThemeOverrides[page] ?: config.effectiveThemeId)?.scrollOverlay ?: return null
            if (!spec.appliesTo(page)) return null
            val root = activity.findViewById<View>(android.R.id.content) as? FrameLayout ?: return null
            return PageScrollOverlay(activity, root, list, spec, activity.resolvedAppearance(), refresh).also { it.install() }
        }
    }

    private fun dp(value: Int) = (activity.resources.displayMetrics.density * value).roundToInt()
    private val state = ScrollOverlayState(spec)
    private val exploring: Boolean get() = (activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)?.isTouchExplorationEnabled == true
    private val actions = spec.actions.filter { it != "refresh" || refresh != null }
    private val status = if (spec.status == "off") null else TextView(activity).apply {
        gravity = Gravity.CENTER
        setTextColor(appearance.textPrimaryColor.value)
        setTextSize(13f)
        setSingleLine()
        setPadding(dp(8), dp(2), dp(8), dp(2))
        isClickable = false // 文字和透明区域都不截获列表手势
        isFocusable = false
    }
    private val trigger = if (actions.isEmpty()) null else Button(activity).apply {
        text = activity.getString(R.string.scroll_overlay_actions)
        contentDescription = text
        minWidth = dp(48); minHeight = dp(48)
        minimumWidth = dp(48); minimumHeight = dp(48)
        setPadding(dp(6), 0, dp(6), 0)
        setTextSize(13f)
        setOnClickListener { openActions() }
    }
    private val capsule = GradientDrawable().apply {
        cornerRadius = dp(20).toFloat(); setColor(appearance.surfaceColor.value)
    }
    private val recPos = IntArray(2)
    private val rootPos = IntArray(2)
    private var battery = -1
    private var suspendDepth = false
    private var popup: PopupMenu? = null
    private var registered = false
    private var installed = false
    private var compact: Boolean? = null
    private val headerHeight get() = status?.let { it.lineHeight + it.paddingTop + it.paddingBottom + dp(10) } ?: 0
    private val baseMargin = if (appearance.screen.roundAdaptEnabled) dp(16) else dp(4)
    private val endSpace = dp(spec.endPaddingDp) + if (trigger != null) dp(48) + baseMargin else 0
    private val hidePopup = Runnable { if (state.needsTimer(exploring)) closeActions() }
    private val depth = spec.cardDepth && !appearance.screen.shouldDegradeEffects && !appearance.screen.reducedMotion &&
        !PowerSaveManager.isEnabled() && !RoundListEffect.isEnabled() &&
        runCatching { Settings.Global.getFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0 }.getOrDefault(false)
    private class RowScale(var value: Float)
    private val scales = IdentityHashMap<View, RowScale>()

    private val broadcasts = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 0)
                battery = if (scale > 0 && level in 0..scale) (level.toLong() * 100 / scale).toInt() else -1
            }
            if (depth && (intent?.action == Intent.ACTION_BATTERY_CHANGED || intent?.action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)) {
                val saving = Build.VERSION.SDK_INT >= 21 && (activity.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
                suspendDepth = battery in 0..15 || saving
                position()
            }
            updateText()
        }
    }

    private fun updateText() {
        val view = status ?: return
        val time = DateFormat.getTimeFormat(activity).format(Date())
        val knownBattery = spec.status == "clockBattery" && battery >= 0
        view.text = if (knownBattery) activity.getString(R.string.scroll_overlay_clock_battery, time, battery) else time
        view.contentDescription = if (knownBattery) activity.getString(R.string.scroll_overlay_clock_battery_desc, time, battery) else time
    }

    private fun label(key: String): Int = when (key) {
        "refresh" -> R.string.key_action_refresh
        "menu" -> R.string.pagename_menu
        else -> R.string.scroll_overlay_top
    }

    private fun openActions() {
        val anchor = trigger ?: return
        if (!installed || activity.isFinishing || !anchor.isShown) return
        closeActions()
        state.toggle()
        val panel = PopupMenu(activity, anchor)
        popup = panel
        actions.forEachIndexed { index, action -> panel.menu.add(0, index + 1, index, label(action)) }
        panel.setOnMenuItemClickListener { item ->
            if (installed && !activity.isFinishing) {
                when (actions.getOrNull(item.itemId - 1)) {
                    "menu" -> ThemeHostActions.execute(activity, "@action/open_menu")
                    "refresh" -> refresh?.invoke()
                    "top" -> list.scrollToPosition(0)
                }
            }
            true
        }
        panel.setOnDismissListener {
            if (popup === panel) { state.collapse(); popup = null; root.removeCallbacks(hidePopup) }
        }
        panel.show()
        if (state.needsTimer(exploring)) root.postDelayed(hidePopup, spec.idleCollapseMs.toLong())
    }

    private fun closeActions() {
        root.removeCallbacks(hidePopup)
        val old = popup
        popup = null
        state.collapse()
        old?.dismiss()
    }

    private val spacing = object : RecyclerView.ItemDecoration() {
        override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
            outRect.setEmpty()
            val i = parent.getChildAdapterPosition(view)
            val count = parent.adapter?.itemCount ?: 0
            if (i < 0 || i >= count) return
            val grid = parent.layoutManager as? GridLayoutManager
            // 只检查首尾至多 spanCount 个位置；不在滚动时从第 0 项求整表的组号。
            if (grid == null) {
                if (i == 0) outRect.top = headerHeight
                if (i == count - 1) outRect.bottom = endSpace
            } else {
                val spans = grid.spanCount
                if (i < spans) {
                    var occupied = 0
                    for (p in 0..i) occupied += grid.spanSizeLookup.getSpanSize(p)
                    if (occupied <= spans) outRect.top = headerHeight
                }
                if (count - i <= spans) {
                    val lp = view.layoutParams as? GridLayoutManager.LayoutParams
                    val start = lp?.spanIndex ?: -1
                    if (start >= 0) {
                        var occupied = start
                        for (p in i until count) occupied += grid.spanSizeLookup.getSpanSize(p)
                        if (occupied <= spans) outRect.bottom = endSpace
                    } else if (i == count - 1) outRect.bottom = endSpace
                }
            }
        }
    }
    private val listener = object : RecyclerView.OnScrollListener() {
        override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
            state.scroll(newState != RecyclerView.SCROLL_STATE_IDLE)
            if (state.scrolling && !exploring) closeActions()
            position()
        }
        override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = position()
    }
    private val layout = ViewTreeObserver.OnGlobalLayoutListener { position() }
    private val children = object : RecyclerView.OnChildAttachStateChangeListener {
        override fun onChildViewAttachedToWindow(view: View) {}
        override fun onChildViewDetachedFromWindow(view: View) = restoreScale(view)
    }

    private fun restoreScale(view: View) {
        val written = scales.remove(view)?.value ?: return
        if (view.scaleX == written && view.scaleY == written) { view.scaleX = 1f; view.scaleY = 1f }
    }

    private fun position() {
        if (!installed) return
        val showing = list.isShown && list.width > 0 && list.height > 0
        val accessibility = exploring
        // 让出下载底栏等原生覆盖层已预留的空间。可用高度连一个按钮都放不下时回退原生。
        val available = list.height - list.paddingTop - list.paddingBottom
        val fitsTools = available >= dp(48) + baseMargin + headerHeight
        val visibleTools = showing && fitsTools && state.showTools(accessibility)
        trigger?.visibility = if (visibleTools) View.VISIBLE else View.GONE
        status?.visibility = if (showing && available > headerHeight && list.childCount > 0) View.VISIBLE else View.GONE
        if (!visibleTools && popup != null) closeActions()
        if (!showing) return
        list.getLocationInWindow(recPos); root.getLocationInWindow(rootPos)
        val y = (recPos[1] - rootPos[1] - root.paddingTop).toFloat()
        trigger?.let {
            it.translationY = (y + list.height - list.paddingBottom - baseMargin - it.height).coerceAtLeast(y)
        }
        status?.let { view ->
            val firstTop = list.layoutManager?.findViewByPosition(0)?.top
            val topInset = list.paddingTop
            // 页首文字跟随第一行向上移动；离开预留栏才钉成胶囊，不挪动业务卡片或原生顶栏。
            val inlineY = firstTop?.let { it - headerHeight + dp(5) }
            val sticky = inlineY == null || (inlineY <= topInset && list.canScrollVertically(-1))
            if (sticky != compact) { view.background = if (sticky) capsule else null; compact = sticky }
            view.translationY = y + (inlineY ?: topInset).coerceAtLeast(topInset)
        }
        if (!depth) return
        for (n in 0 until list.childCount) {
            val v = list.getChildAt(n)
            if (accessibility || suspendDepth) { restoreScale(v); continue }
            val entry = scales[v]
            val old = entry?.value ?: 1f
            if (v.scaleX != old || v.scaleY != old) continue // 原列表动画拥有的缩放不覆盖
            val scale = ScrollOverlayState.depthScale(v.top, v.height, list.height)
            if (scale != old) {
                v.scaleX = scale; v.scaleY = scale
                if (entry == null) scales[v] = RowScale(scale) else entry.value = scale
            }
        }
    }

    private fun install() {
        installed = true
        list.addItemDecoration(spacing)
        list.addOnScrollListener(listener)
        root.viewTreeObserver.addOnGlobalLayoutListener(layout)
        if (depth) list.addOnChildAttachStateChangeListener(children)
        val params = { FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL) }
        status?.let { root.addView(it, params()); updateText() }
        if (status != null || depth) {
            val filter = IntentFilter().apply {
                if (status != null) { addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED) }
                if (spec.status == "clockBattery" || depth) addAction(Intent.ACTION_BATTERY_CHANGED)
                if (depth && Build.VERSION.SDK_INT >= 21) addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            // 仅前台接收受保护的系统广播，无轮询。注册被拒时保留初始时间，并保守关闭缩放。
            try {
                if (Build.VERSION.SDK_INT >= 33) activity.registerReceiver(broadcasts, filter, Context.RECEIVER_NOT_EXPORTED)
                else @Suppress("DEPRECATION") activity.registerReceiver(broadcasts, filter)
                registered = true
            } catch (_: SecurityException) { suspendDepth = true }
        }
        trigger?.let { root.addView(it, params()) }
        position()
    }

    fun detach() {
        if (!installed) return
        installed = false
        closeActions()
        if (registered) { activity.unregisterReceiver(broadcasts); registered = false }
        list.removeOnScrollListener(listener)
        if (root.viewTreeObserver.isAlive) root.viewTreeObserver.removeOnGlobalLayoutListener(layout)
        list.removeItemDecoration(spacing)
        if (depth) {
            list.removeOnChildAttachStateChangeListener(children)
            for (i in 0 until list.childCount) restoreScale(list.getChildAt(i))
            scales.clear()
        }
        trigger?.let { root.removeView(it) }
        status?.let { root.removeView(it) }
    }
}
