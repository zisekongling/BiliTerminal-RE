package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import com.RobinNotBad.BiliClient.R
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** 右缘弧槽。浮层不是窗口，不设置系统手势排除区；空白区域不持有任何输入。 */
internal class QuickPanelOverlay(
    context: Context,
    val spec: QuickPanelV1,
    private val look: ResolvedAppearance,
    private val available: () -> List<String>,
    private val activate: (String) -> Unit,
    private val close: () -> Unit
) : ViewGroup(context) {
    private val density = resources.displayMetrics.density
    private val explorer = look.screen
    private val round = explorer.shape == ScreenShape.ROUND || explorer.roundAdaptEnabled
    private val position = QuickPanelPosition()
    private val touch = QuickPanelTouch()
    private val offsets = IntArray(2)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val tiles = linkedMapOf<String, TextView>()
    private var bounds = emptyList<QuickPanelTile>()
    private val rail = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        strokeWidth = 5f * density; color = look.secondaryColor.value }
    private val railPath = Path()

    init {
        isClickable = false
        setWillNotDraw(false)
        // 只压暗视觉，不增加全屏点击目标。
        setBackgroundColor(0x48000000)
        spec.actions.forEach { id ->
            val label = CornerShortcutInput.label(context, id)!!
            val view = TextView(context).apply {
                contentDescription = label
                gravity = Gravity.CENTER
                text = if (spec.labels) label else ""
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, spec.labelSizeSp.toFloat())
                setTextColor(look.textPrimaryColor.value)
                isSingleLine = true; ellipsize = TextUtils.TruncateAt.END
                val icon = when (id) {
                    "@shortcut/menu" -> R.drawable.icon_menu
                    "@shortcut/favorites" -> R.drawable.icon_menu_star
                    "@shortcut/watch_later" -> R.drawable.icon_menu_clock
                    else -> R.drawable.icon_history
                }
                val drawable = AppCompatResources.getDrawable(context, icon)?.mutate()
                val side = (19f * density).roundToInt().coerceAtLeast(1)
                drawable?.setBounds(0, 0, side, side)
                drawable?.setColorFilter(look.primaryColor.value, android.graphics.PorterDuff.Mode.SRC_IN)
                if (spec.labels) {
                    val pad = (6f * density).roundToInt()
                    setPadding(pad, 0, pad, 0)
                    setCompoundDrawables(drawable, null, null, null)
                    compoundDrawablePadding = (3f * density).roundToInt()
                } else {
                    gravity = Gravity.CENTER
                    // 单图标居中，而非 TextView 的左复合图标贴边。
                    foregroundCompatIcon = drawable
                }
                background = GradientDrawable().apply {
                    setColor(look.cardColor.value); cornerRadius = 24f * density
                    setStroke(max(1, density.roundToInt()), look.secondaryColor.value)
                }
                isFocusable = true
                setOnClickListener { if (id in available()) activate(id) else close() }
                visibility = INVISIBLE
            }
            tiles[id] = view
            addView(view)
        }
        position.replace(available())
    }

    // 用上下/左右 padding 将单图标置于 48dp 方槽中央，兼容 API 19。
    private var TextView.foregroundCompatIcon: android.graphics.drawable.Drawable?
        get() = compoundDrawables[0]
        set(value) {
            val pad = ((48f * density - (value?.bounds?.width() ?: 0)) / 2f).roundToInt()
            setPadding(pad, 0, 0, 0)
            setCompoundDrawables(value, null, null, null)
        }

    @Suppress("DEPRECATION")
    private fun insets(): SafeInsetsPx {
        val profile = explorer.safeInsetsPx
        if (Build.VERSION.SDK_INT < 23) return profile
        val i = rootWindowInsets ?: return profile
        return SafeInsetsPx(max(profile.left, i.systemWindowInsetLeft), max(profile.top, i.systemWindowInsetTop),
            max(profile.right, i.systemWindowInsetRight), max(profile.bottom, i.systemWindowInsetBottom))
    }

    fun fits(w: Int, h: Int): Boolean = QuickPanelArc.slots(w, h, density, insets(), round, spec,
        position.actions, position.index).isNotEmpty()

    private fun geometry() = QuickPanelArc.slots(width, height, density, insets(), round, spec, position.actions, position.index)

    private fun place() {
        bounds = geometry()
        tiles.forEach { (id, view) ->
            if (view.visibility == VISIBLE && bounds.none { it.id == id }) view.visibility = INVISIBLE
        }
        railPath.reset()
        bounds.forEachIndexed { i, box ->
            val button = tiles.getValue(box.id)
            button.visibility = VISIBLE; button.alpha = box.opacity
            if (button.measuredWidth != box.width || button.measuredHeight != box.height) button.measure(
                MeasureSpec.makeMeasureSpec(box.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(box.height, MeasureSpec.EXACTLY))
            button.layout(box.x, box.y, box.x + box.width, box.y + box.height)
            val x = box.x + box.height / 2f; val y = box.y + box.height / 2f
            if (i == 0) railPath.moveTo(x, y) else railPath.lineTo(x, y)
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) = place()

    override fun onDraw(canvas: Canvas) { super.onDraw(canvas); canvas.drawPath(railPath, rail) }

    private fun refresh(): Boolean {
        if (position.replace(available())) { touch.cancel(); place() }
        return position.actions.isNotEmpty()
    }

    /** 只有槽位以及相邻槽之间极窄的连接段能持有 DOWN；视图剩余部分始终穿透。 */
    fun acceptsDown(e: MotionEvent): Boolean {
        if (!refresh()) return false
        getLocationInWindow(offsets)
        val x = e.x - offsets[0]; val y = e.y - offsets[1]
        if (bounds.any { it.contains(x, y) }) return true
        return bounds.zipWithNext().any { (a, b) ->
            y >= a.y + a.height && y < b.y && abs(x - (a.x + b.x + a.height) / 2f) <= 8f * density
        }
    }

    /** 调用方持有事件流直到 UP/CANCEL；收起等动作不能把半段 UP 泄给下面的页面。 */
    fun handle(e: MotionEvent) {
        if (e.actionMasked == MotionEvent.ACTION_CANCEL || e.pointerCount != 1) { touch.cancel(); position.settle(); place(); return }
        getLocationInWindow(offsets)
        val x = e.x - offsets[0]; val y = e.y - offsets[1]
        val hit = { bounds.firstOrNull { it.contains(x, y) }?.id }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> touch.begin(x, y, position.index, hit())
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (e.actionMasked == MotionEvent.ACTION_UP && !refresh()) { close(); return }
                val before = position.index
                touch.motion(x, y, slop, QuickPanelArc.pitch(width, height, density, spec), position)
                if (position.index != before) place()
                if (e.actionMasked == MotionEvent.ACTION_UP) {
                    val id = hit()
                    val result = touch.finish(x, y, id, slop, 30f * density)
                    position.settle(); place()
                    when (result) {
                        QuickPanelFinish.ACTION -> id?.let { tiles[it]?.performClick() }
                        QuickPanelFinish.DISMISS -> close()
                        QuickPanelFinish.CANCEL -> Unit
                    }
                }
            }
            else -> touch.cancel()
        }
    }

    fun crown(delta: Float): Boolean {
        if (!spec.crownScroll || !delta.isFinite() || delta == 0f) return false
        if (!refresh()) { close(); return false }
        if (position.actions.size < 2) return false
        touch.cancel()
        // 方向跟随系统滚动约定；累计小刻度，向上转不会跳到列表末尾。
        position.moveTo(position.index - delta.coerceIn(-3f, 3f)); place()
        return true
    }
}
