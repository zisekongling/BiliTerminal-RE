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
    private val template = node.children.single()
    private val ring = ThemeRadialLayout(activity, node)
    private val center = LinearLayout(activity)
    private val label = TextView(activity)
    private var entries = emptyList<SurfaceMenuEntry>()
    private var pages = emptyList<List<MenuCell>>()
    private val activation = MenuActivation()
    private val touchSequence = MenuTouchSequence()
    private val slop = ViewConfiguration.get(activity).scaledTouchSlop
    private var page = 0
    private var generation = 0
    private val labels = mutableMapOf<View,String>()
    private fun dp(n: Float) = (n * resources.displayMetrics.density + 0.5f).toInt()

    init {
        isFocusable = false
        setBackgroundColor(ThemeLayoutParser.resolveColorSpec(node.bg, look) ?: look.backgroundColor.value)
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
                   restore: () -> Unit): MenuSurfaceView? {
            if (entries.isEmpty() || !PlayerHudContract.roundSupported(ScreenProfileFactory.fromContext(activity))) return null
            val path = appearance.layoutOverrides[MenuSurfaceContract.TARGET] ?: return null
            val store = AppThemeStore.get(activity.filesDir)
            var owner = store.registry.get(appearance.themeId) ?: return null
            val seen = HashSet<String>()
            while (owner.layoutOverrides[MenuSurfaceContract.TARGET] != path) {
                if (!seen.add(owner.manifest.id)) return null
                owner = owner.manifest.extendsThemeId?.let(store.registry::get) ?: return null
            }
            val doc = ThemeAssetManager.loadLayout(activity.filesDir, owner.manifest.id, path) ?: return null
            if (MenuSurfaceContract.validate(doc, MenuSurfaceContract.TARGET, owner).isNotEmpty()) return null
            return try {
                MenuSurfaceView(activity, appearance.copy(themeId=owner.manifest.id), doc.root, restore).apply { submit(entries) }
            } catch (_: Exception) { null }
        }
    }

    fun submit(items: List<SurfaceMenuEntry>) {
        entries = items
        pages = MenuPages.plan(entries.size, node.pageSize)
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
        if (parent != null && !activity.isFinishing && !ringsFit()) restore()
    }

    /** A tiny slot or very large font must not let the center cover destinations or the escape. */
    private fun ringsFit(): Boolean {
        if (width <= 0 || height <= 0) return true
        val cells = (0 until ring.childCount).map { ring.getChildAt(it) }
        fun overlaps(v: View, w: View) = v.left < w.right && w.left < v.right && v.top < w.bottom && w.top < v.bottom
        return cells.indices.all { i -> !overlaps(cells[i], center) && (0 until i).none { overlaps(cells[i], cells[it]) } }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        removeCallbacks(recoverIfCramped)
        if (!ringsFit()) post(recoverIfCramped)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        return when (touchSequence.route(event.actionMasked, event.pointerCount)) {
            MenuTouchSequence.Dispatch.FORWARD -> {
                if (event.actionMasked == MotionEvent.ACTION_CANCEL) activation.reset()
                super.dispatchTouchEvent(event)
                // 首指落在环形空白或中心页码上时子控件不会认领 DOWN；本视图必须始终认领单指序列，
                // 否则父级不记录触摸目标，第二根手指会被拆成独立的单指点击而误翻页/进入。
                true
            }
            MenuTouchSequence.Dispatch.CANCEL_CHILDREN -> {
                // Two fingertips on separate cells can otherwise become independent taps (or a page turn).
                activation.reset()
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

    override fun onDetachedFromWindow() {
        removeCallbacks(recoverIfCramped)
        activation.reset()
        super.onDetachedFromWindow()
    }

    private fun dimension(spec: String, default: Int): Int =
        dp(spec.removeSuffix("dp").toFloatOrNull()?.coerceIn(24f, 72f) ?: default.toFloat())

    private fun drawPage() {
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
        label.text = activity.getString(R.string.theme_menu_page, page+1, pages.size)
        for ((index, cell) in cells.withIndex()) {
            val item = (cell as? MenuCell.Entry)?.let { entries[it.index] }
            val name = item?.label ?: activity.getString(if (cell == MenuCell.Previous) R.string.theme_menu_prev else R.string.theme_menu_next)
            val v = ThemeLayoutRenderer.menuEntry(activity, template, look, name)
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
            v.setOnFocusChangeListener { view, focus -> if (focus) label.text = labels[view] }
            v.setOnHoverListener { view, event ->
                if (event.actionMasked == MotionEvent.ACTION_HOVER_ENTER) label.text = labels[view]
                false
            }
            v.setOnClickListener { view ->
                if (gen != generation || activity.isFinishing) return@setOnClickListener
                label.text = labels[view]
                val am = activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                if (!activation.click(index, SystemClock.uptimeMillis(), ViewConfiguration.getDoubleTapTimeout().toLong(),
                        node.activation == "doubleTap" && item != null, am?.isTouchExplorationEnabled == true || !view.isInTouchMode)) return@setOnClickListener
                when (cell) {
                    MenuCell.Previous -> { page--; drawPage() }
                    MenuCell.Next -> { page++; drawPage() }
                    is MenuCell.Entry -> item?.run?.invoke()
                }
            }
            if (item != null) v.setOnLongClickListener { view ->
                activation.reset()
                if (gen == generation) { label.text = labels[view]; item.hold() }
                true // a stationary hover/hold must not turn into ordinary navigation at release
            }
            // Preserve framework click/long-click/accessibility. A dragged sequence is cancelled once and
            // consumed through UP, even after a finger comes back to the original button.
            var downX = 0f; var downY = 0f; var dragged = false
            v.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX; downY = event.rawY; dragged = false; label.text = labels[view]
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
            ring.addView(v, LayoutParams(dimension(template.width,44),dimension(template.height,36)))
        }
    }

    private fun highlightAt(x: Float,y: Float) {
        val pos = IntArray(2)
        for ((v,name) in labels) {
            v.getLocationOnScreen(pos)
            if (x >= pos[0] && x < pos[0]+v.width && y >= pos[1] && y < pos[1]+v.height) {
                label.text = name; return
            }
        }
    }
}
