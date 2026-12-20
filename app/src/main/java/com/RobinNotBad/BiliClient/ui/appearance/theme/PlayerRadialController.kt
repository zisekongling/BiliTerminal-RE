package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Installed only by the player renderer. Other radial widgets retain the v1 layout/touch path. */
internal class PlayerRadialController(
    private val group: ThemeRadialLayout, private val node: LayoutNode, private val module: PlayerControlsV2,
    more: Boolean, private val unsafeFallback: () -> Unit, private val draggingChanged: (Boolean) -> Unit
) {
    private val arc = module.moreArc?.takeIf { more && it.id == node.id && node.children.all { child ->
        // Fixed escape/play must not scroll offscreen. Repeating/rotary gestures keep their own tracks.
        child.type == "button" && child.action != null && child.action !in setOf("@player/back", "@player/toggle") &&
            child.gesture == null
    } }
    private val slop = ViewConfiguration.get(group.context).scaledTouchSlop
    private var scrolling = false
    private var fallbackQueued = false
    private var focusAfterLayout = -1
    private var armed = false
    private var dragging = false
    private var origin = 0.0
    private var offset = 0.0
    private var startY = 0f
    private var startX = 0f
    private var pitch = 1.0
    private var region: PlayerArcGeometry.Box? = null
    private val maxOffset get() = (group.childCount - (arc?.slotAngles?.size ?: group.childCount)).coerceAtLeast(0)
    private fun hidden(index: Int) = scrolling && arc?.let { PlayerArcGeometry.arcAngle(index, offset, it.slotAngles) == null } == true
    fun hidden(v: View) = hidden(group.indexOfChild(v))

    fun layout(w: Int, h: Int): Boolean {
        if (w <= 0 || h <= 0 || group.childCount == 0) return false
        val children = (0 until group.childCount).filter { group.getChildAt(it).visibility != View.GONE }
        if (children.isEmpty()) return false
        val diag = children.maxOf { i -> group.getChildAt(i).let { hypot(it.measuredWidth.toDouble(), it.measuredHeight.toDouble()) } }
        fun bounds(i: Int, angle: Double) = group.getChildAt(i).let {
            PlayerArcGeometry.box(w, h, it.measuredWidth, it.measuredHeight, diag, module.radiusPermille, node.radialRadius, angle)
        }
        val angles = arc?.slotAngles
        val ids = children.map { node.children.getOrNull(it)?.id }
        val unique = ids.filterNotNull().let { it.distinct().size == it.size }
        val useArc = angles != null && children.size == group.childCount
        if (!useArc && (module.radiusPermille == null && (!unique || ids.none { it in module.buttonAngles }))) return false
        val boxes = linkedMapOf<Int, PlayerArcGeometry.Box>()
        // Verify all arc slots against the largest *measured* child, even when only one slot is currently in view.
        fun fallbackToV1(): Boolean {
            // If even the user's unmodified v1 geometry cannot fit, don't leave overlapping
            // controls intercepting the video. Restore real native chrome on the next UI turn.
            val legacy = children.mapIndexed { k,i ->
                val v = group.getChildAt(i)
                PlayerArcGeometry.box(w,h,v.measuredWidth,v.measuredHeight,diag,null,node.radialRadius,
                    PlayerArcGeometry.uniform(k,children.size,node.radialStart,node.radialSweep))
            }
            if (!PlayerArcGeometry.canPlace(legacy) && !fallbackQueued) {
                fallbackQueued = true
                group.post { if (fallbackQueued) { fallbackQueued = false; unsafeFallback() } }
            }
            return fallback()
        }
        if (useArc) {
            val cw = children.maxOf { group.getChildAt(it).measuredWidth }
            val ch = children.maxOf { group.getChildAt(it).measuredHeight }
            val checked = angles.map { PlayerArcGeometry.box(w,h,cw,ch,diag,module.radiusPermille,node.radialRadius,it) }
            if (!PlayerArcGeometry.canPlace(checked)) return fallbackToV1()
            offset = offset.coerceIn(0.0, maxOffset.toDouble())
            for (i in children) PlayerArcGeometry.arcAngle(i, offset, angles)?.let { boxes[i] = bounds(i, it) }
            scrolling = maxOffset > 0
            group.importantForAccessibility = if (scrolling) View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            pitch = PlayerArcGeometry.slotPitch(checked, slop * 2)
            region = if (!scrolling) null else PlayerArcGeometry.Box(
                checked.minOf { it.l } - slop, checked.minOf { it.t } - slop, checked.maxOf { it.r } + slop, checked.maxOf { it.b } + slop)
        } else {
            for ((ordinal, i) in children.withIndex()) {
                val a = if (unique) module.buttonAngles[ids[ordinal]] else null
                boxes[i] = bounds(i, a ?: PlayerArcGeometry.uniform(ordinal, children.size, node.radialStart, node.radialSweep))
            }
            if (!PlayerArcGeometry.canPlace(boxes.values)) return fallbackToV1()
        }
        fallbackQueued = false
        for (i in children) {
            val v = group.getChildAt(i)
            val b = boxes[i]
            val visible = if (b == null) View.INVISIBLE else View.VISIBLE
            if (v.visibility != visible) v.visibility = visible
            if (b != null) v.layout(group.paddingLeft+b.l, group.paddingTop+b.t, group.paddingLeft+b.r, group.paddingTop+b.b)
        }
        if (focusAfterLayout >= 0) {
            val target = focusAfterLayout
            focusAfterLayout = -1
            group.getChildAt(target)?.takeIf { it.isShown && it.isFocusable }?.requestFocus()
        }
        return true
    }
    private fun fallback(): Boolean {
        cancel()
        if (scrolling) for (i in 0 until group.childCount) {
            val v = group.getChildAt(i)
            if (v.visibility == View.INVISIBLE) v.visibility = View.VISIBLE
        }
        scrolling = false; offset = 0.0; region = null; focusAfterLayout = -1
        group.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        return false
    }
    private fun setOffset(value: Double) {
        val next = value.coerceIn(0.0, maxOffset.toDouble())
        if (next != offset) { offset = next; group.requestLayout() }
    }
    private fun finish(restore: Boolean) {
        if (dragging) {
            setOffset(if (restore) origin else offset.roundToInt().toDouble())
            dragging = false
            group.parent?.requestDisallowInterceptTouchEvent(false)
            draggingChanged(false)
        }
        armed = false
    }
    fun cancel() = finish(true)
    fun intercept(e: MotionEvent): Boolean {
        if (!scrolling) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                finish(true); origin = offset; startY = e.y; startX = e.x
                armed = region?.hit((e.x-group.paddingLeft).toInt(), (e.y-group.paddingTop).toInt()) == true
            }
            MotionEvent.ACTION_MOVE -> if (armed && !dragging && abs(e.y - startY) > slop && abs(e.y-startY) > abs(e.x-startX)) {
                dragging = true; group.parent?.requestDisallowInterceptTouchEvent(true); draggingChanged(true)
                setOffset(origin + (startY - e.y) / pitch)
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (armed) {
                // Take the stream to cancel a child's click rather than activating on the last UP.
                finish(true); return true
            }
            MotionEvent.ACTION_CANCEL -> finish(true)
        }
        return dragging
    }
    fun touch(e: MotionEvent): Boolean {
        if (!scrolling || !armed) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) intercept(e)
                if (dragging) setOffset(origin + (startY - e.y) / pitch)
            }
            MotionEvent.ACTION_UP -> finish(false)
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> finish(true)
        }
        return true
    }
    private fun step(direction: Int): Boolean {
        if (!scrolling) return false
        val initial = offset
        setOffset(offset.roundToInt() + direction.toDouble())
        return offset != initial
    }
    fun addAccessibility(info: AccessibilityNodeInfo) {
        if (!scrolling) return
        info.isScrollable = true
        if (offset > 0) info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
        if (offset < maxOffset) info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
    }
    fun accessibility(action: Int): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> step(1)
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> step(-1)
        else -> false
    }
    fun key(event: KeyEvent): Boolean {
        if (!scrolling || event.action != KeyEvent.ACTION_DOWN) return false
        val focused = group.focusedChild?.let { group.indexOfChild(it) } ?: -1
        if (focused >= 0 && event.keyCode in setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)) {
            val direction = if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1
            val next = focused + direction
            if (next in 0 until group.childCount && hidden(next) && step(direction)) {
                focusAfterLayout = next
                return true
            }
        }
        return when(event.keyCode) {
            KeyEvent.KEYCODE_PAGE_UP -> step(-1)
            KeyEvent.KEYCODE_PAGE_DOWN -> step(1)
            else -> false
        }
    }
}
