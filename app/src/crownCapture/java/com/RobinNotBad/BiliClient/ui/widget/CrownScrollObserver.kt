package com.RobinNotBad.BiliClient.ui.widget

import android.content.res.Resources
import android.util.ArrayMap
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.webkit.WebView
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager.widget.ViewPager

/** 主线程、每个窗口一份。只观察控件实际滚动，不推断输入来源，也不接管页面监听。 */
internal class CrownScrollObserver(
    private val root: View,
    private val emit: (target: String, dx: Int, dy: Int, x: Int?, y: Int?) -> Unit
) {
    private val targets = ArrayMap<View, CrownScrollTrack>()
    private var serial = 0
    private var started = false
    private var tree: ViewTreeObserver? = null

    private val layout = ViewTreeObserver.OnGlobalLayoutListener { discover(root) }
    private val scroll = ViewTreeObserver.OnScrollChangedListener { samplePositions() }
    private val lists = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            // 只用布局管理器实际消费的像素；滚动条偏移可能按平均行高估算。
            targets[recyclerView]?.onScrolled(dx, dy)
        }
    }
    private val rows = object : RecyclerView.OnChildAttachStateChangeListener {
        // 回收复用不一定触发全局布局，只需查新挂上的这一行（包括嵌套列表）。
        override fun onChildViewAttachedToWindow(view: View) = discover(view)
        override fun onChildViewDetachedFromWindow(view: View) = Unit // 各目标脱窗时自行解绑
    }
    private val lifecycle = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            if (v === root) connect()
        }

        override fun onViewDetachedFromWindow(v: View) {
            if (v === root) disconnect() else forget(v)
        }
    }

    fun start() {
        if (started) return
        started = true
        root.addOnAttachStateChangeListener(lifecycle)
        if (root.isAttachedToWindow) connect()
    }

    fun stop() {
        if (!started) return
        started = false
        root.removeOnAttachStateChangeListener(lifecycle)
        try {
            // scrollTo 改位置后，窗口可能还没来得及派发这一帧的滚动通知。
            samplePositions()
        } finally {
            disconnect()
        }
    }

    private fun connect() {
        if (!started || tree != null) return
        tree = root.viewTreeObserver.also {
            it.addOnGlobalLayoutListener(layout)
            it.addOnScrollChangedListener(scroll)
        }
        discover(root)
    }

    private fun disconnect() {
        val old = tree ?: return
        tree = null
        if (old.isAlive) {
            old.removeOnGlobalLayoutListener(layout)
            old.removeOnScrollChangedListener(scroll)
        }
        while (targets.isNotEmpty()) forget(targets.keyAt(targets.size - 1))
    }

    private fun discover(view: View) {
        if (tree == null) return
        val scrollable = view is RecyclerView || view is ScrollView || view is NestedScrollView ||
            view is HorizontalScrollView || view is ViewPager || view is WebView || view.isScrollContainer
        if (scrollable && !targets.containsKey(view)) {
            val name = targetName(view)
            if (view is RecyclerView) {
                targets[view] = CrownScrollTrack(name, emit)
                view.addOnScrollListener(lists)
                view.addOnChildAttachStateChangeListener(rows)
            } else {
                targets[view] = CrownScrollTrack(name, emit, view.scrollX, view.scrollY)
            }
            if (view !== root) view.addOnAttachStateChangeListener(lifecycle)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) discover(view.getChildAt(i))
        }
    }

    private fun forget(view: View) {
        if (targets.remove(view) == null) return
        if (view !== root) view.removeOnAttachStateChangeListener(lifecycle)
        if (view is RecyclerView) {
            view.removeOnScrollListener(lists)
            view.removeOnChildAttachStateChangeListener(rows)
        }
    }

    private fun samplePositions() {
        // 窗口通知不带来源；只查已发现的容器，不在每次滚动时扫整棵树。
        var i = 0
        while (i < targets.size) {
            val view = targets.keyAt(i)
            if (view !is RecyclerView) targets.valueAt(i).sample(view.scrollX, view.scrollY)
            i++
        }
    }

    private fun targetName(view: View): String {
        val type = view.javaClass.simpleName.ifEmpty { view.javaClass.superclass?.simpleName ?: "View" }
        val id = view.id
        val entry = if (id == View.NO_ID || id ushr 24 == 0) null else try {
            view.resources.getResourceEntryName(id)
        } catch (_: Resources.NotFoundException) {
            null
        }
        // 同一布局可在多行重复出现；窗口内序号区分实例，不读取文本、标签或列表内容。
        return (if (entry == null) type else "$type#$entry") + "@${++serial}"
    }
}

/** 普通容器从挂载时的实际偏移起算；列表没有可靠的绝对像素位置，只接受相对位移。 */
internal class CrownScrollTrack(
    private val target: String,
    private val emit: (String, Int, Int, Int?, Int?) -> Unit,
    private var x: Int? = null,
    private var y: Int? = null
) {
    fun onScrolled(dx: Int, dy: Int) {
        if (dx != 0 || dy != 0) emit(target, dx, dy, x, y)
    }

    fun sample(nextX: Int, nextY: Int) {
        val dx = nextX - (x ?: return)
        val dy = nextY - (y ?: return)
        if (dx == 0 && dy == 0) return
        x = nextX
        y = nextY
        onScrolled(dx, dy)
    }
}
