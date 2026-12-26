package com.RobinNotBad.BiliClient.util.view

import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ScrollView
import kotlin.math.abs

/**
 * 把 [DragSelectGesture] 接到「普通 View 行 + ScrollView」的弹窗列表上（26.12.11）。
 *
 * <p>多选弹窗（TerminalDialog.buildMultiChoice）的每一行都是 inflate 出来的普通 View，不是
 * RecyclerView 的 item，套不上 [DragSelectTouch]。但手势口径完全一样：长按某一行起手，按住上下滑，
 * 经过的条目按开关语义翻一遍，手指压到面板上下边缘时自动滚动。
 *
 * <h3>为什么长按自己做</h3>
 * 弹窗行原来没有长按（点击就是勾选），所以这里不必和谁抢：DOWN 起一个
 * [ViewConfiguration.getLongPressTimeout] 的定时器，中途移动超过触摸阈值就撤掉，位移小就按时起手。
 * 起手成功后 [MotionEvent.ACTION_MOVE] 由本监听消费（返回 true），抬手也一并吞掉，
 * 免得长按之后补发一次点击把刚勾上的那一条又取消。
 *
 * <h3>为什么命中行要自己算</h3>
 * 手指一旦离开长按那一行，后续 MOVE 仍然只派发给按下时那个 View，所以必须自己拿行在屏幕上的
 * 矩形和手指 [MotionEvent.getRawY] 去比。命中范围先夹到 [ScrollView] 的可见区，
 * 否则滚出面板外的行也算命中。
 */
class DialogDragSelect(
    private val scroll: ScrollView,
    private val swipeToSelect: Boolean = false,
    private val onAnchor: (index: Int) -> Boolean,
    private val onToggle: (index: Int) -> Unit
) {

    /** 参与拖动连选的一行：业务下标 + 它的 View。只登记可选条目，表头 / 计数行 / 全选行不进来。 */
    private class Entry(val index: Int, val view: View)

    private val entries = ArrayList<Entry>()
    private val gesture = DragSelectGesture(onAnchor = onAnchor, onToggle = onToggle)

    private val touchSlop = ViewConfiguration.get(scroll.context).scaledTouchSlop
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()

    /** 最近一次按下的行（起手时用它 requestDisallowInterceptTouchEvent）与它的业务下标。 */
    private var pressedView: View? = null
    private var pressedIndex = DragSelectGesture.NO_INDEX

    /** 手指是否还压着。定时器是从 Handler 里回来的，抬手后不该再起手。 */
    private var pressing = false

    private var downX = 0f
    private var downY = 0f

    /** 最近一次触摸的屏幕 Y，边缘自动滚动也看它。 */
    private var lastY = 0f

    private val scrollLoc = IntArray(2)
    private val rowLoc = IntArray(2)

    /** 长时间不动就是长按：到点起手，之后再滑就是连选。 */
    private val longPress = Runnable { startDrag() }

    /** 边缘自动滚动：手指压在面板上下边缘带里时按帧滚，滚过去露出的行继续被勾上。 */
    private val autoScroll = object : Runnable {
        override fun run() {
            // 弹窗关掉后窗口被摘掉，手势可能还挂着 active：不在窗口上就停，别对着看不见的滚动区空转
            if (!gesture.active || !scroll.isAttachedToWindow) return
            val step = edgeStep(lastY)
            if (step == 0 || !scroll.canScrollVertically(step)) return
            scroll.scrollBy(0, step)
            // 滚过去了，手指底下换成了新行：接着把新露出来的补勾上
            val under = indexAt(lastY)
            if (under != DragSelectGesture.NO_INDEX) gesture.moveTo(under)
            scroll.postDelayed(this, FRAME_MS)
        }
    }

    /**
     * 把一行纳入拖动连选。，行自己的点击监听保持不变。
     *
     * @param index 这一行的业务下标（扁平数组下标），与 [onAnchor] / [onToggle] 收到的值同源。
     */
    fun bind(row: View, index: Int) {
        entries.removeAll { it.view === row }
        entries.add(Entry(index, row))
        row.setOnTouchListener { view, event -> handleTouch(view, event, index) }
    }

    /** 外部叫停（弹窗关闭、列表被重建）：手势、定时器、自动滚动一起收掉。 */
    fun cancel() {
        finish()
    }

    private fun handleTouch(view: View, event: MotionEvent, index: Int): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // 上一次手势没等到抬手（窗口被抢焦点）就留着 active，这里先兜底收掉，新的一次从零开始。
                // 必须排在记录本次按压之前：finish() 会把 pressedView / pressedIndex 清掉。
                if (gesture.active) finish()
                pressedView = view
                pressedIndex = index
                downX = event.rawX
                downY = event.rawY
                lastY = event.rawY
                pressing = true
                view.postDelayed(longPress, longPressTimeout)
                // 不消费 DOWN：普通点击（勾选）还得照常走行自己的 OnClickListener
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                lastY = event.rawY
                if (gesture.active) {
                    val under = indexAt(lastY)
                    if (under != DragSelectGesture.NO_INDEX) gesture.moveTo(under)
                    wakeAutoScroll()
                    return true
                }
                if (!pressing) return false
                val dx = abs(event.rawX - downX)
                val dy = abs(event.rawY - downY)
                if (swipeToSelect && dx > touchSlop && dx > dy * 2) {
                    view.removeCallbacks(longPress)
                    startDrag()
                    return gesture.active
                }
                if (dx > touchSlop || dy > touchSlop) {
                    pressing = false
                    // 先滑走了：这不是长按，撤掉定时器把事件让给滚动
                    cancelLongPress()
                }
                return false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasDragging = gesture.active
                pressing = false
                cancelLongPress()
                if (wasDragging) {
                    finish()
                    // 吞掉抬手：否则行会补发一次点击，把长按刚落下的那一条又翻回去
                    return true
                }
                return false
            }
        }
        return false
    }

    /** 长按到点：立锚点；这一条不参与时什么也不做，抬手仍是一次普通点击。 */
    private fun startDrag() {
        if (!pressing) return
        val under = indexAt(lastY)
        val index = if (under != DragSelectGesture.NO_INDEX) under else pressedIndex
        if (index == DragSelectGesture.NO_INDEX) return
        if (!gesture.begin(index)) return
        // 拖动期间别让 ScrollView 把事件抢走，否则滑到一半变成滚列表、条目不再被勾
        pressedView?.parent?.requestDisallowInterceptTouchEvent(true)
        // 事件被接管后行收不到抬手，按下态的涟漪会一直亮着；这里清掉
        pressedView?.let { row ->
            if (row.isPressed) {
                row.isPressed = false
                row.jumpDrawablesToCurrentState()
            }
        }
        wakeAutoScroll()
    }

    private fun finish() {
        scroll.removeCallbacks(autoScroll)
        cancelLongPress()
        gesture.end()
        pressedView?.parent?.requestDisallowInterceptTouchEvent(false)
        pressedView = null
        pressedIndex = DragSelectGesture.NO_INDEX
        pressing = false
    }

    private fun cancelLongPress() {
        pressedView?.removeCallbacks(longPress)
    }

    /** 把自动滚动叫醒一帧；不靠近边缘它自己会停，靠下一次 MOVE 再叫醒。 */
    private fun wakeAutoScroll() {
        scroll.removeCallbacks(autoScroll)
        scroll.postDelayed(autoScroll, FRAME_MS)
    }

    /**
     * 屏幕 Y 压着哪一行。
     *
     * <p>只认可见行，并且先把手指导致的命中夹到滚动区的可见范围里——手指从面板里滑到面板外时
     * 事件仍在长按那一行手里，不夹的话会把面板外（已滚出去）的行也勾上。
     */
    private fun indexAt(rawY: Float): Int {
        scroll.getLocationOnScreen(scrollLoc)
        val top = scrollLoc[1]
        if (rawY < top || rawY >= top + scroll.height) return DragSelectGesture.NO_INDEX
        entries.forEach { entry ->
            if (entry.view.visibility != View.VISIBLE) return@forEach
            entry.view.getLocationOnScreen(rowLoc)
            val rowTop = rowLoc[1]
            if (rawY >= rowTop && rawY < rowTop + entry.view.height) return entry.index
        }
        return DragSelectGesture.NO_INDEX
    }

    /** 手指离上下边缘多近就滚多快：压到边上滚最快，进到边缘带最里侧只挪一点点。 */
    private fun edgeStep(rawY: Float): Int {
        scroll.getLocationOnScreen(scrollLoc)
        val zone = maxOf(scroll.height / 6, EDGE_ZONE_MIN_PX)
        if (zone <= 0) return 0
        val top = scrollLoc[1]
        val bottom = top + scroll.height
        if (rawY < top + zone) {
            val ratio = ((top + zone - rawY) / zone).coerceIn(0f, 1f)
            return -(MIN_STEP_PX + ((MAX_STEP_PX - MIN_STEP_PX) * ratio).toInt())
        }
        if (rawY > bottom - zone) {
            val ratio = ((rawY - (bottom - zone)) / zone).coerceIn(0f, 1f)
            return MIN_STEP_PX + ((MAX_STEP_PX - MIN_STEP_PX) * ratio).toInt()
        }
        return 0
    }

    private companion object {
        /** 自动滚动的两帧间隔（毫秒），约 60fps。 */
        const val FRAME_MS = 16L

        /** 边缘带最小高度（像素）：屏再小也别让边缘带窄到手指都进不去。 */
        const val EDGE_ZONE_MIN_PX = 48

        /** 每帧最少 / 最多滚动多少像素。 */
        const val MIN_STEP_PX = 4
        const val MAX_STEP_PX = 28
    }
}
