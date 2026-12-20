package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import kotlin.math.hypot

/** The entries are built by MenuActivity *after* its normal eligibility checks. No account is queried here. */
internal data class SurfaceMenuEntry(val key: String?, val label: String, val icon: Int, val run: () -> Unit,
                                      val hold: () -> Boolean = { false })

internal class MenuSurfaceView private constructor(
    private val activity: Activity,
    private val look: ResolvedAppearance, private val node: LayoutNode,
    private val restore: () -> Unit
) : FrameLayout(activity) {
    private val wheel = look.nativeModules.menu
    private val paging = wheel?.paging ?: MenuWheelV2.Paging.ADAPTIVE
    private val template = node.children.single()
    private var band: MenuFanBand? = null
    private val ring = ThemeRadialLayout(activity, node)
    private val blades = if (node.menuGeometry == "fan") MenuFanBlades(activity,
        ThemeLayoutParser.resolveColorSpec(template.bg, look) ?: look.cardColor.value,
        look.primaryColor.value) else null
    private val accessibility = activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
    // 即使用户当场开启读屏，也不用在小扇区里寻找退路。
    private val restoreForExploration = Runnable {
        if (parent != null && !activity.isFinishing && accessibility?.isTouchExplorationEnabled == true) restore()
    }
    private val explorationListener = AccessibilityManager.TouchExplorationStateChangeListener { enabled ->
        if (enabled) post(restoreForExploration)
    }
    private val press = MenuFanPress()
    private var activeWheelCell: View? = null
    private var fanOwned = false
    private var fromFanTouch = false
    private val center = LinearLayout(activity)
    private val label = TextView(activity)
    private var entries = emptyList<SurfaceMenuEntry>()
    private var pages = emptyList<List<MenuCell>>()
    private val activation = MenuActivation()
    private val touchSequence = MenuTouchSequence()
    private val slop = ViewConfiguration.get(activity).scaledTouchSlop
    private var pageLabel: String = ""
    private var page = 0
    private var generation = 0
    private val labels = mutableMapOf<View,String>()
    // 轮盘的原生“长按继续播放看详情”仍可用；扇叶保持原有静止长按只预选的约定。
    private val wheelHold = Runnable {
        if (fanOwned && press.tracking && !press.previewOnly && hasWindowFocus() && !activity.isFinishing) {
            press.preview?.let { index -> ring.getChildAt(index)?.takeIf { it.isLongClickable }?.performLongClick() }
        }
    }
    private fun dp(n: Float) = (n * resources.displayMetrics.density + 0.5f).toInt()

    init {
        isFocusable = false
        setBackgroundColor(ThemeLayoutParser.resolveColorSpec(node.bg, look) ?: look.backgroundColor.value)
        blades?.let { addView(it, LayoutParams(-1, -1)) }
        addView(ring, LayoutParams(-1, -1))
        center.orientation = LinearLayout.VERTICAL
        center.gravity = Gravity.CENTER
        label.gravity = Gravity.CENTER
        label.isSingleLine = true
        label.ellipsize = android.text.TextUtils.TruncateAt.END
        label.textSize = 11f
        label.setTextColor(look.textPrimaryColor.value)
        center.addView(label, LinearLayout.LayoutParams(-1, -2))
        // Always outside the template; the original topbar/back also remains outside menu_items.
        val native = TextView(activity).apply {
            setText(R.string.theme_menu_stock)
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(look.textPrimaryColor.value)
            isFocusable = true
            setOnClickListener { restore() }
        }
        center.addView(native, LinearLayout.LayoutParams(-1, dp(30f)))
        addView(center, LayoutParams(dp(76f), -2, Gravity.CENTER))
    }

    companion object {
        fun create(activity: Activity, appearance: ResolvedAppearance, entries: List<SurfaceMenuEntry>,
                   restore: () -> Unit, rebind: () -> Unit): MenuSurfaceView? {
            if (entries.isEmpty() || !PlayerHudContract.roundSupported(ScreenProfileFactory.fromContext(activity))) return null
            if (appearance.nativeModules.menu != null &&
                (activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)?.isTouchExplorationEnabled == true) return null
            val path = appearance.layoutOverrides[MenuSurfaceContract.TARGET] ?: return null
            val store = AppThemeStore.get(activity.filesDir)
            val owner = store.registry.get(appearance.layoutOwner(MenuSurfaceContract.TARGET)) ?: return null
            val source = ThemeAssetManager.loadLayout(activity.filesDir, owner.manifest.id, path) ?: return null
            val doc = source.forScreen(appearance.screen)
            if (MenuSurfaceContract.validate(doc, MenuSurfaceContract.TARGET, owner).isNotEmpty()) return null
            return try {
                MenuSurfaceView(activity, appearance.copy(themeId=owner.manifest.id), doc.root, restore).apply {
                    submit(entries)
                    LayoutVariantWatch.bind(this, activity, source, appearance.screen, PlayerHudContract::roundSupported, rebind)
                }
            } catch (_: Exception) { null }
        }
    }

    fun submit(items: List<SurfaceMenuEntry>) {
        entries = items
        pages = MenuPages.plan(entries.size, node.pageSize, paging)
        page = page.coerceIn(0, (pages.size-1).coerceAtLeast(0))
        drawPage()
    }

    /** Async unread refresh only changes a host label; never rebuild while the user is pressing a cell. */
    fun labelChanged(key: String, value: String) {
        val i = entries.indexOfFirst { it.key == key }
        if (i < 0 || entries[i].label == value) return
        entries = entries.toMutableList().also { it[i] = it[i].copy(label = value) }
        val cells = pages.getOrNull(page) ?: return
        val child = cells.indexOf(MenuCell.Entry(i))
        if (child < 0) return
        val v = ring.getChildAt(child) as? TextView ?: return
        v.text = value; v.contentDescription = value; labels[v] = value
    }

    private val recoverIfCramped = Runnable {
        if (parent != null && !activity.isFinishing && (!ringsFit() || !bladesFit())) restore()
    }

    /** A tiny slot or very large font must not let the center cover destinations or the escape. */
    private fun ringsFit(): Boolean {
        if (width <= 0 || height <= 0) return true
        val cells = (0 until ring.childCount).map { ring.getChildAt(it) }.filter { it.visibility == View.VISIBLE }
        fun overlaps(v: View, w: View) = v.left < w.right && w.left < v.right && v.top < w.bottom && w.top < v.bottom
        return cells.indices.all { i -> !overlaps(cells[i], center) && (0 until i).none { overlaps(cells[i], cells[it]) } }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // 中心原生退路必须完全留白；边缘不足以容纳扇叶标签时恢复原生菜单。
        if (blades != null || wheel != null) {
            val protectedCenter = hypot(center.width / 2.0, center.height / 2.0).toFloat() + dp(2f)
            val radius = minOf(width, height) / 2f
            val inner = maxOf(protectedCenter, radius * (wheel?.innerRadiusFraction?.toFloat() ?: 0f))
            val outer = radius * (wheel?.outerRadiusFraction?.toFloat() ?: 1f)
            val occupied = (0 until ring.childCount).fold(0) { mask, i ->
                if (ring.getChildAt(i).visibility == View.VISIBLE) mask or (1 shl i) else mask
            }
            band = MenuFanBand(width / 2f, height / 2f, inner, outer, ring.childCount,
                wheel?.sectorGapDeg?.toFloat() ?: 3f, occupied)
            blades?.band = band
        }
        removeCallbacks(recoverIfCramped)
        if (!ringsFit() || !bladesFit()) post(recoverIfCramped)
    }

    private fun bladesFit(): Boolean {
        if (blades == null && wheel == null) return true
        val band = band ?: return false
        return band.valid && (0 until ring.childCount).all { i ->
            val v = ring.getChildAt(i)
            v.visibility != View.VISIBLE || band.hit((v.left + v.right) / 2f, (v.top + v.bottom) / 2f) == i
        }
    }

    private fun cancelFan() {
        removeCallbacks(wheelHold)
        press.cancel()
        blades?.highlight = null
        activeWheelCell?.isPressed = false
        activeWheelCell = null
        fanOwned = false
    }

    private fun previewFan(cell: Int?) {
        blades?.highlight = cell
        val v = cell?.let(ring::getChildAt)
        if (wheel != null && blades == null && v !== activeWheelCell) {
            activeWheelCell?.isPressed = false
            activeWheelCell = v
            v?.isPressed = true
        }
        previewLabel(labels[v])
    }

    private fun previewLabel(name: String?) {
        val text = if (wheel?.centerPreview == MenuWheelV2.CenterPreview.PAGE) pageLabel else name ?: pageLabel
        if (label.text != text) label.text = text
    }

    private fun hitAt(x: Float, y: Float): Int? {
        val i = band?.hit(x, y) ?: return null
        if (blades != null) return i
        // 轮盘只点击可见按钮；按钮间的空白不借用相邻扇区的动作。
        val cell = ring.getChildAt(i) ?: return null
        return i.takeIf { x >= cell.left && x < cell.right && y >= cell.top && y < cell.bottom }
    }

    /** 扇区和标签用同一个安全目的地；只在触控模式接管，读屏探索、键盘、中心退路仍走原生 View。 */
    private fun fanTouch(event: MotionEvent): Boolean {
        if (blades == null && wheel == null) return false
        val exploring = accessibility?.isTouchExplorationEnabled == true
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            cancelFan()
            if (exploring || (event.x >= center.left && event.x < center.right &&
                    event.y >= center.top && event.y < center.bottom)) return false
            fanOwned = true
            val cell = hitAt(event.x, event.y)
            if (cell == null) activation.reset()
            if (cell != null || wheel != null) press.down(cell, event.x, event.y, event.eventTime)
            previewFan(cell)
            if (wheel != null && blades == null && cell != null && ring.getChildAt(cell)?.isLongClickable == true)
                postDelayed(wheelHold, ViewConfiguration.getLongPressTimeout().toLong())
            return true
        }
        if (!fanOwned) return false
        if (exploring || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            activation.reset(); cancelFan(); previewFan(null); return true
        }
        for (h in 0 until event.historySize) {
            val x = event.getHistoricalX(h)
            val y = event.getHistoricalY(h)
            press.move(hitAt(x, y), x, y, slop)
        }
        val cell = hitAt(event.x, event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                press.move(cell, event.x, event.y, slop)
                if (press.previewOnly) { activation.reset(); removeCallbacks(wheelHold) }
                previewFan(press.preview)
            }
            MotionEvent.ACTION_UP -> {
                val hit = press.up(cell, event.x, event.y, slop, event.eventTime,
                    ViewConfiguration.getLongPressTimeout())
                cancelFan()
                if (hit == null) { activation.reset(); previewFan(null) }
                else {
                    fromFanTouch = true
                    try { ring.getChildAt(hit)?.performClick() } finally { fromFanTouch = false }
                }
            }
        }
        return true
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        return when (touchSequence.route(event.actionMasked, event.pointerCount)) {
            MenuTouchSequence.Dispatch.FORWARD -> {
                if (event.actionMasked == MotionEvent.ACTION_CANCEL) activation.reset()
                fanTouch(event) || super.dispatchTouchEvent(event)
                // 首指落在环形空白或中心页码上时子控件不会认领 DOWN；本视图必须始终认领单指序列，
                // 否则父级不记录触摸目标，第二根手指会被拆成独立的单指点击而误翻页/进入。
                true
            }
            MenuTouchSequence.Dispatch.CANCEL_CHILDREN -> {
                // Two fingertips on separate cells can otherwise become independent taps (or a page turn).
                activation.reset()
                cancelFan()
                if (blades != null || wheel != null) previewFan(null)
                val cancel = MotionEvent.obtain(event)
                try {
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                } finally { cancel.recycle() }
                true
            }
            MenuTouchSequence.Dispatch.CONSUME -> true
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) { activation.reset(); cancelFan() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (wheel != null) {
            accessibility?.addTouchExplorationStateChangeListener(explorationListener)
            if (accessibility?.isTouchExplorationEnabled == true) post(restoreForExploration)
        }
    }

    override fun onDetachedFromWindow() {
        if (wheel != null) accessibility?.removeTouchExplorationStateChangeListener(explorationListener)
        removeCallbacks(restoreForExploration)
        removeCallbacks(recoverIfCramped)
        activation.reset()
        cancelFan()
        super.onDetachedFromWindow()
    }

    private fun dimension(spec: String, default: Int): Int =
        dp(spec.removeSuffix("dp").toFloatOrNull()?.coerceIn(24f, 72f) ?: default.toFloat())

    private fun drawPage() {
        cancelFan()
        band = null
        blades?.band = null
        val gen = ++generation
        activation.reset()
        labels.clear()
        ring.removeAllViews()
        val cells = pages.getOrNull(page) ?: return
        try {
            buildCells(gen, cells)
        } catch (e: Exception) {
            if (parent == null) throw e else restore()
        }
    }

    private fun buildCells(gen: Int, cells: List<MenuCell>) {
        pageLabel = activity.getString(R.string.theme_menu_page, page + 1, pages.size)
        label.text = pageLabel
        val w = dimension(template.width, 44)
        val h = dimension(template.height, 36)
        for ((index, cell) in cells.withIndex()) {
            if (cell == MenuCell.Empty) {
                ring.addView(View(activity).apply {
                    visibility = View.INVISIBLE
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LayoutParams(w, h))
                continue
            }
            val item = (cell as? MenuCell.Entry)?.let { entries[it.index] }
            val name = item?.label ?: activity.getString(if (cell == MenuCell.Previous) R.string.theme_menu_prev else R.string.theme_menu_next)
            val v = ThemeLayoutRenderer.menuEntry(activity, template, look, name)
            if (blades != null) v.background = null // 扇区而非矩形作为可见底板；原生节点保留
            v.contentDescription = name
            v.isFocusable = true
            v.maxLines = 1
            if (item != null && node.showMenuIcons && item.icon != 0) {
                val icon = androidx.appcompat.content.res.AppCompatResources.getDrawable(activity, item.icon)?.mutate()
                if (icon != null) {
                    val side = dp(14f); icon.setBounds(0,0,side,side)
                    v.setCompoundDrawables(null,icon,null,null)
                }
            }
            labels[v] = name
            v.setOnFocusChangeListener { view, focus -> if (focus) previewLabel(labels[view]) }
            v.setOnHoverListener { view, event ->
                if (event.actionMasked == MotionEvent.ACTION_HOVER_ENTER) previewLabel(labels[view])
                false
            }
            v.setOnClickListener { view ->
                if (gen != generation || activity.isFinishing) return@setOnClickListener
                previewLabel(labels[view])
                val semanticClick = ((blades != null || wheel != null) && !fromFanTouch) ||
                    accessibility?.isTouchExplorationEnabled == true || (!fromFanTouch && !view.isInTouchMode)
                if (!activation.click(index, SystemClock.uptimeMillis(), ViewConfiguration.getDoubleTapTimeout().toLong(),
                        node.activation == "doubleTap" && item != null, semanticClick)) return@setOnClickListener
                when (cell) {
                    MenuCell.Previous, MenuCell.Next -> { page = MenuPages.turn(page, pages.size, cell, paging); drawPage() }
                    MenuCell.Empty -> Unit
                    is MenuCell.Entry -> item?.run?.invoke()
                }
            }
            if (item != null) v.setOnLongClickListener { view ->
                activation.reset()
                if (gen == generation) { previewLabel(labels[view]); item.hold() }
                true // a stationary hover/hold must not turn into ordinary navigation at release
            }
            // Preserve framework click/long-click/accessibility. A dragged sequence is cancelled once and
            // consumed through UP, even after a finger comes back to the original button.
            var downX = 0f; var downY = 0f; var dragged = false
            v.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX; downY = event.rawY; dragged = false; previewLabel(labels[view])
                    }
                    MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                        if (!dragged && hypot((event.rawX-downX).toDouble(), (event.rawY-downY).toDouble()) > slop) {
                            dragged = true; activation.reset()
                            val cancel = MotionEvent.obtain(event)
                            cancel.action = MotionEvent.ACTION_CANCEL
                            view.onTouchEvent(cancel); cancel.recycle()
                        }
                        if (dragged) highlightAt(event.rawX,event.rawY)
                    }
                    MotionEvent.ACTION_CANCEL -> activation.reset()
                }
                dragged
            }
            ring.addView(v, LayoutParams(w, h))
        }
    }

    private fun highlightAt(x: Float,y: Float) {
        val pos = IntArray(2)
        for ((v,name) in labels) {
            v.getLocationOnScreen(pos)
            if (x >= pos[0] && x < pos[0]+v.width && y >= pos[1] && y < pos[1]+v.height) {
                previewLabel(name); return
            }
        }
    }
}
