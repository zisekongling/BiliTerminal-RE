package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.app.Activity
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.ViewCapabilityProbe
import kotlin.math.roundToInt

/**
 * 重排现成的原生区域，不替换适配器、重试回调或业务控制器。
 * 先验证整棵原生骨架，暂存所有原有兄弟顺序与参数；安装失败即原样复位。
 */
class ListPageSurface private constructor(
    private val list: RecyclerView, private val swipe: SwipeRefreshLayout,
    private val empty: TextView, private val label: TextView, private val specs: Map<String?, LayoutNode>
) {
    private val emptyFont = empty.typeface
    private var savedText: CharSequence? = null
    private var replacement: CharSequence? = null

    fun render(failed: Boolean) {
        val nativeEmpty = empty.visibility == View.VISIBLE
        val state = ListSurfaceState.resolve(swipe.isRefreshing, failed, nativeEmpty, (list.adapter?.itemCount ?: 0) > 0)
        val key = when (state) {
            ListSurfaceState.LOADING -> "loading"
            ListSurfaceState.EMPTY -> "empty"
            ListSurfaceState.ERROR -> "error"
            ListSurfaceState.CONTENT -> null
        }
        val view = if (nativeEmpty) empty else label
        val msg: CharSequence? = when (state) {
            ListSurfaceState.LOADING -> view.resources.getText(R.string.text_list_loading)
            ListSurfaceState.ERROR -> view.resources.getText(if (nativeEmpty && ViewCapabilityProbe.probeBoolean(empty, "hasOnClickListeners") == true) R.string.text_load_failed_retry else R.string.text_load_failed)
            else -> null
        }
        label.visibility = if (!nativeEmpty && msg != null) View.VISIBLE else View.GONE
        if (nativeEmpty && msg != null) {
            if (replacement == null || empty.text != replacement) savedText = empty.text
            replacement = msg
            empty.text = msg
        } else {
            if (replacement != null && empty.text == replacement) empty.text = savedText
            savedText = null
            replacement = null
            if (msg != null) label.text = msg
        }
        val spec = specs[key]
        if (key != null) {
            val density = view.resources.displayMetrics.density
            val inset = ((spec?.paddingDp ?: 4f) * density).roundToInt()
            view.setPadding(inset, inset, inset, inset)
            view.gravity = Gravity.CENTER_HORIZONTAL or when (spec?.gravity) {
                "top" -> Gravity.TOP
                "bottom" -> Gravity.BOTTOM
                else -> Gravity.CENTER_VERTICAL
            }
            view.textSize = spec?.textSizeSp ?: 14f
            view.setTypeface(emptyFont, if (spec?.bold == true) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private fun ViewGroup.snapshot() = (0 until childCount).map { getChildAt(it) to getChildAt(it).layoutParams }
        private fun newColumn(a: Activity) = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }

        fun install(a: Activity, doc: LayoutDocument, ap: ResolvedAppearance): ListPageSurface? {
            // 只接受宿主这两份标准列表布局；OEM/新版本结构改变时不做任何搬动。
            val top = a.findViewById<View>(R.id.top) ?: return null
            val original = top.parent as? RelativeLayout ?: return null
            val list = a.findViewById<RecyclerView>(R.id.recyclerView) ?: return null
            val swipe = list.parent as? SwipeRefreshLayout ?: return null
            val column = swipe.parent as? LinearLayout ?: return null
            val empty = a.findViewById<TextView>(R.id.emptyTip) ?: return null
            if (column.parent !== original || empty.parent !== original || original.childCount != 3) return null
            val rootItems = original.snapshot()
            val bodyItems = column.snapshot()
            val split = bodyItems.indexOfFirst { it.first === swipe }
            if (split < 0 || rootItems.map { it.first }.toSet() != setOf(top, column, empty)) return null

            val outer = newColumn(a)
            val head = newColumn(a)
            val tools = newColumn(a)
            val frame = FrameLayout(a)
            val foot = newColumn(a)
            val label = TextView(a).apply {
                isClickable = false
                isFocusable = false
                visibility = View.GONE
                setTextColor(ap.textSecondaryColor.value)
            }
            val nodes = doc.root.children
            val areas = mapOf("header" to head, "tools" to tools, "body" to frame, "footer" to foot)
            if (nodes.size != areas.size || nodes.map { it.slot }.toSet() != areas.keys) return null
            for (n in nodes) {
                val area = areas[n.slot] ?: return null
                ThemeLayoutParser.resolveColorSpec(n.bg, ap)?.let(area::setBackgroundColor)
                outer.addView(area, if (n.slot == "body") LinearLayout.LayoutParams(MATCH, 0, 1f)
                    else LinearLayout.LayoutParams(MATCH, WRAP))
            }
            ThemeLayoutParser.resolveColorSpec(doc.root.bg, ap)?.let(outer::setBackgroundColor)
            val padding = ((doc.root.paddingDp ?: 0f) * a.resources.displayMetrics.density).roundToInt()
            outer.setPadding(padding, padding, padding, padding)
            val surface = ListPageSurface(list, swipe, empty, label,
                nodes.single { it.slot == "body" }.children.associateBy { it.slot })
            try {
                original.removeAllViews()
                column.removeAllViews()
                head.addView(top, LinearLayout.LayoutParams(MATCH, WRAP))
                for ((v, lp) in bodyItems.take(split)) tools.addView(v, lp)
                for ((v, lp) in bodyItems.drop(split + 1)) foot.addView(v, lp)
                frame.addView(swipe, FrameLayout.LayoutParams(MATCH, MATCH))
                frame.addView(empty, FrameLayout.LayoutParams(MATCH, MATCH))
                frame.addView(label, FrameLayout.LayoutParams(MATCH, MATCH))
                original.addView(outer, RelativeLayout.LayoutParams(MATCH, MATCH))
            } catch (_: RuntimeException) {
                // 不修改 View 的 ID/监听及列表适配器；只需恢复父节点、参数和顺序。
                for ((v, _) in bodyItems + rootItems) (v.parent as? ViewGroup)?.removeView(v)
                if (outer.parent === original) original.removeView(outer)
                for ((v, lp) in bodyItems) column.addView(v, lp)
                for ((v, lp) in rootItems) original.addView(v, lp)
                return null
            }
            return surface
        }
    }
}
