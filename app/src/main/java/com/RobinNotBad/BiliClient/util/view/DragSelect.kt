package com.RobinNotBad.BiliClient.util.view

import android.graphics.Matrix
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView

/**
 * 多选列表「长按起手、按住滑动连选」的公共状态机（26.12.11）。
 *
 * <p>谁在用：[com.RobinNotBad.BiliClient.adapter.video.SelectionAdapter] 的四个子类
 * （收藏夹、下载列表、缓存列表、缓存文件夹页）与多选弹窗（{@code TerminalDialog.buildMultiChoice}）。
 * 行为口径由用户拍板：
 *
 * - 长按落点**只加不减**：手指压住的那一条若本来没勾就勾上，已经勾着就保持，绝不因为长按把它取消；
 * - 往前往后滑过的条目按**开关语义**处理：没勾的勾上，已勾的取消——扫过去就是「翻一遍」，
 *   这样「划一下清掉一片」和「划一下选一片」都能用手势做；
 * - 同一条在一次手势里**只动一次**（{@link #visited}）：手指在一条上抖、来回扫过，
 *   不会反复翻成闪烁；想反悔就抬手重来。
 *
 * <p>纯逻辑、不碰任何 Android 类：命中哪一行由调用方算好传进来，所以可以直接在 JVM 单测里跑
 * （见 {@code DragSelectGestureTest}）。
 */
class DragSelectGesture(
    private val onAnchor: (index: Int) -> Boolean,
    private val onToggle: (index: Int) -> Unit
) {

    /** 手势是否进行中：长按已经立起锚点、手指还没抬起来。 */
    var active: Boolean = false
        private set

    /** 锚点下标（长按落点）。不在手势中时为 [NO_INDEX]。 */
    var anchor: Int = NO_INDEX
        private set

    /** 手指当前压着的下标（最近一次 [moveTo] 落点）。不在手势中时为 [NO_INDEX]。 */
    var current: Int = NO_INDEX
        private set

    /** 本次手势已经动过的下标，避免同一条翻两次。 */
    private val visited = HashSet<Int>()

    /**
     * 起手：把 [index] 立成锚点。
     *
     * @return false 表示这一条不能参与拖动连选（比如分隔行、只剩表头），手势就别开始——
     *   调用方据此保持原先的长按行为，不会出现「长按了却什么也没发生」。
     */
    fun begin(index: Int): Boolean {
        end()
        if (index < 0) return false
        if (!onAnchor(index)) return false
        active = true
        anchor = index
        current = index
        visited.add(index)
        return true
    }

    /**
     * 手指移到第 [index] 行：把 [current] 到 [index] 之间没扫过的条目按顺序补上。
     *
     * <p>必须按区间补齐而不是只处理落点：手指一秒能划过十几行，触摸事件却是批量的，
     * 只认落点会漏掉中途经过的条目，表现为「飞快划一下只勾中两三条」。
     */
    fun moveTo(index: Int) {
        if (!active || index < 0 || index == current) return
        if (index > current) {
            for (i in current + 1..index) toggleOnce(i)
        } else {
            for (i in current - 1 downTo index) toggleOnce(i)
        }
        current = index
    }

    /** 抬手 / 取消：状态清干净，下一次手势从零开始。 */
    fun end() {
        active = false
        anchor = NO_INDEX
        current = NO_INDEX
        visited.clear()
    }

    private fun toggleOnce(index: Int) {
        // 越界下标（列表在拖动途中被刷新 / 删短）直接跳过：拖到一半列表变了不该炸
        if (index < 0) return
        if (!visited.add(index)) return
        onToggle(index)
    }

    companion object {
        /** 没有下标。 */
        const val NO_INDEX = -1
    }
}

/**
 * 一行能不能被「拖动连选」碰到、碰到之后怎么改。
 *
 * <p>实现者负责把「适配器里的行下标」翻译成自己的业务下标（缓存列表要在 flatItems 里查、
 * 收藏夹要过一遍卡片偏移），并保证 [anchor] 为 true 时**只加不减**——拖动连选的起点要是被
 * 开关语义扫一下，长按这一下就等于把自己取消了。
 */
interface DragSelectTarget {

    /**
     * 拖动连选经过第 [position] 行。
     *
     * @param anchor true = 长按落点那一下（只加不减）；false = 手指滑过（开关语义）。
     * @return false = 这一行不参与连选（不是可选条目），手势会跳过它继续。
     */
    fun dragSelectAt(position: Int, anchor: Boolean): Boolean
}

/**
 * 把 [DragSelectGesture] 接到 RecyclerView 上：长按由适配器回落进来 [begin]，滑动与
 * 边缘自动滚动由这里接管。
 *
 * <h3>为什么用 {@code OnItemTouchListener} 而不是给每个条目挂触摸监听</h3>
 * 手指一旦离开长按那一行，{@code ACTION_MOVE} 只会继续派发给**按下时**那个子 View，
 * 其余行收不到任何事件——逐条挂监听根本没法实现「滑过谁就选谁」。所以得在 RecyclerView
 * 这一层拦：{@link #onInterceptTouchEvent} 在长按起手后返回 true，把孩子（以及 RecyclerView
 * 自己的滚动）的事件全部截下来，改由 {@link #onTouchEvent} 用
 * {@link RecyclerView#findChildViewUnder} 现算手指压着哪一行。
 *
 * <h3>为什么长按不在这里自己做</h3>
 * 条目自己已经有一套长按（卡片的 600ms {@code LongPressDelay.CARD_MS}、普通条目的系统
 * 500ms），并且长按之后要吞掉抬手补发的那次点击。这里再起一套会和它打架——同一次按压被
 * 两条路各处理一次。所以长按仍由适配器 / 弹窗行回调，只是回调里改成调 [begin]。
 */
class DragSelectTouch(
    private val recyclerView: RecyclerView,
    private val targetProvider: () -> DragSelectTarget?
) : RecyclerView.OnItemTouchListener {

    private val gesture = DragSelectGesture(
        onAnchor = { index -> targetProvider()?.dragSelectAt(index, true) == true },
        onToggle = { index -> targetProvider()?.dragSelectAt(index, false) }
    )

    // 鱼眼的真实命中：逆映射 View 的绘制矩阵，不按未经缩放的 RecyclerView 原始占位找行。
    // 重用暂存对象，拖动和边缘自动滚动的回调不分配新对象。
    private val hitInverse = Matrix()
    private val hitPoint = FloatArray(2)

    /** 最近一次触摸的坐标（相对 RecyclerView）。命中行、判断边缘都用它。 */
    private var lastX = 0f
    private var lastY = 0f

    /**
     * 手指是否还压在屏幕上。
     *
     * <p>[begin] 时靠它决定「能不能用触摸坐标反查行」：长按回调是从 Handler 里回来的，
     * 与触摸事件不同源，万一坐标还没被记下来（例如用无障碍 / 键盘触发的点击），
     * 拿着 (0,0) 去命中会选错第一条，不如退回适配器给的下标。
     */
    private var pressing = false

    /** 边缘自动滚动：手指压在上下边缘带里时按帧滚，滚过去的行继续被勾上。 */
    private val autoScroll = object : Runnable {
        override fun run() {
            if (!gesture.active) return
            val step = edgeStep(lastY)
            if (step == 0) return
            if (!recyclerView.canScrollVertically(step)) return
            recyclerView.scrollBy(0, step)
            // 滚过去了，手指底下换成了新行：接着把新露出来的补勾上
            val index = positionUnder(lastX, lastY)
            if (index >= 0) gesture.moveTo(index)
            recyclerView.postDelayed(this, FRAME_MS)
        }
    }

    /** 装到 RecyclerView 上。一个列表装一次就够（重复装会让一次滑动被处理两遍）。 */
    fun attach() {
        recyclerView.addOnItemTouchListener(this)
    }

    /** 摘下来并收尾（页面销毁时调；拖动中途被叫停也不会留下自动滚动的野任务）。 */
    fun detach() {
        recyclerView.removeOnItemTouchListener(this)
        endGesture()
    }

    /**
     * 长按落地，起手拖动连选。
     *
     * @param fallbackIndex 触摸坐标反查不出行时用它（适配器给的行下标）。
     * @return false = 这一条不能参与，调用方应回落到原来的长按行为；
     *         true = 已接管手势，或者已消费鱼眼移出真实卡片后的迟到长按回调。
     */
    fun begin(fallbackIndex: Int = DragSelectGesture.NO_INDEX): Boolean {
        val picked = if (pressing) positionUnder(lastX, lastY) else RecyclerView.NO_POSITION
        // 真实触摸在鱼眼卡片之外时不能借旧适配器下标偷偷选中；键盘/读屏仍可用 fallback。
        // 这里要消费迟到的长按回调，不能返回 false 让 SelectionAdapter 退回常规勾选。
        if (pressing && picked < 0 && CalibratedFisheye.owns(recyclerView)) {
            if (gesture.active) endGesture()
            return true
        }
        val index = if (picked >= 0) picked else fallbackIndex
        if (!gesture.begin(index)) return false
        // 拖动期间别让父容器（下拉刷新、外层 ViewPager）把事件抢走，否则拖到一半列表不动了
        recyclerView.parent?.requestDisallowInterceptTouchEvent(true)
        // 事件被接管后条目收不到抬手，按下态的涟漪会一直亮在长按那一行上；这里清掉
        clearPressedState(childUnder(lastX, lastY))
        wakeAutoScroll()
        return true
    }

    /** 外部叫停（退出多选态等）：手势与自动滚动一起收掉。 */
    fun cancel() {
        if (gesture.active) endGesture()
    }

    override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x
                lastY = e.y
                pressing = true
                // 上一次手势没等到抬手（窗口被抢焦点、列表被刷新）就留着 active，这里兜底收尾
                if (gesture.active) endGesture()
            }
            MotionEvent.ACTION_MOVE -> {
                lastX = e.x
                lastY = e.y
                // 拖动连选中：抢下这一串事件交给 onTouchEvent 处理，条目不再收到 MOVE
                if (gesture.active) return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pressing = false
                // 抬手 / 取消也要接过来：不接的话条目会走自己的点击判定，长按完抬手跳进详情页
                if (gesture.active) return true
            }
        }
        return false
    }

    override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                lastX = e.x
                lastY = e.y
                if (!gesture.active) return
                val index = positionUnder(lastX, lastY)
                if (index >= 0) gesture.moveTo(index)
                wakeAutoScroll()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pressing = false
                if (gesture.active) endGesture()
            }
        }
    }

    override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        // 子 View 要求父容器别拦截时 RecyclerView 会调到这里；拖动连选本来就是「不让孩子再拿到
        // 事件」的状态，不需要额外动作，实现成空方法满足接口（RV 1.1+ 的抽象方法）。
    }

    private fun endGesture() {
        recyclerView.removeCallbacks(autoScroll)
        gesture.end()
        recyclerView.parent?.requestDisallowInterceptTouchEvent(false)
    }

    /** 把自动滚动叫醒一帧；不靠近边缘时它自己会停，靠下一次 MOVE 再叫醒。 */
    private fun wakeAutoScroll() {
        recyclerView.removeCallbacks(autoScroll)
        recyclerView.postDelayed(autoScroll, FRAME_MS)
    }

    /** 递归清掉一行的按下态（涟漪只认抬手，抬手被我们吞了）。 */
    private fun clearPressedState(view: View?) {
        if (view == null) return
        if (view.isPressed) {
            view.isPressed = false
            view.jumpDrawablesToCurrentState()
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) clearPressedState(view.getChildAt(i))
        }
    }

    /** 屏幕坐标 → 适配器行下标；坐标落在空白 / 装饰上时返回 {@link RecyclerView#NO_POSITION}。 */
    internal fun positionUnder(x: Float, y: Float): Int {
        val child = childUnder(x, y) ?: return RecyclerView.NO_POSITION
        return recyclerView.getChildAdapterPosition(child)
    }

    private fun childUnder(x: Float, y: Float): View? {
        if (!CalibratedFisheye.owns(recyclerView)) return recyclerView.findChildViewUnder(x, y)
        // 滑出实际 viewport 的点以及 clipToPadding 裁掉的区域同样不是有效绘制卡片。
        if (x < 0 || x >= recyclerView.width || y < 0 || y >= recyclerView.height) return null
        if (recyclerView.clipToPadding &&
            (x < recyclerView.paddingLeft || x >= recyclerView.width - recyclerView.paddingRight ||
                y < recyclerView.paddingTop || y >= recyclerView.height - recyclerView.paddingBottom)) return null
        // AndroidX RecyclerView 1.3.2 的 findChildViewUnder 只加 translation，不含 scale；
        // 与 ViewGroup 的原生触摸派发一致：先转到 child 原点，再乘 inverse matrix。
        for (i in recyclerView.childCount - 1 downTo 0) {
            val v = recyclerView.getChildAt(i)
            if (v.visibility != View.VISIBLE || v.width <= 0 || v.height <= 0) continue
            hitPoint[0] = x + recyclerView.scrollX - v.left
            hitPoint[1] = y + recyclerView.scrollY - v.top
            val transform = v.matrix
            if (!transform.isIdentity) {
                if (!transform.invert(hitInverse)) continue
                hitInverse.mapPoints(hitPoint)
            }
            if (hitPoint[0] >= 0 && hitPoint[0] < v.width &&
                hitPoint[1] >= 0 && hitPoint[1] < v.height) return v
        }
        return null
    }

    /**
     * 手指离上下边缘多近就滚多快：压到边上滚最快，进到边缘带最里侧只挪一点点。
     *
     * <p>带子取屏高的 1/6（不少于 [EDGE_ZONE_MIN_PX]）：手表屏本来就小，带子按 dp 取会占掉
     * 半屏，手指随便一放就开始滚。
     */
    private fun edgeStep(y: Float): Int {
        val zone = edgeZone()
        if (zone <= 0) return 0
        val height = recyclerView.height
        if (y < zone) {
            val ratio = ((zone - y) / zone).coerceIn(0f, 1f)
            return -(MIN_STEP_PX + ((MAX_STEP_PX - MIN_STEP_PX) * ratio).toInt())
        }
        if (y > height - zone) {
            val ratio = ((y - (height - zone)) / zone).coerceIn(0f, 1f)
            return MIN_STEP_PX + ((MAX_STEP_PX - MIN_STEP_PX) * ratio).toInt()
        }
        return 0
    }

    private fun edgeZone(): Int = maxOf(recyclerView.height / 6, EDGE_ZONE_MIN_PX)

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
