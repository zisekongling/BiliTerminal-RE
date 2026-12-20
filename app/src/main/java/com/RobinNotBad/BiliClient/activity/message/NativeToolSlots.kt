package com.RobinNotBad.BiliClient.activity.message

import android.content.Context
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Keeps four real, ordered native buttons. Only row direction changes; buttons never get rebuilt
 * or reparented on resize. Use the measured content width, not the display width of a round watch.
 */
internal class NativeToolSlots(context: Context, private val requested: Int) : LinearLayout(context) {
    init { orientation = VERTICAL }
    private var buttons: List<Button> = emptyList()
    private var columns = 0

    fun install(ordered: List<Button>) {
        buttons = ordered
        if (requested != 2) {
            // The v1 path retains its original flat, single-column accessibility hierarchy.
            for (button in ordered) addView(button, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            return
        }
        for (pair in ordered.chunked(2)) {
            val row = LinearLayout(context).apply { orientation = VERTICAL }
            for (button in pair) row.addView(button, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(row, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    fun enableTools(value: Boolean) { buttons.forEach { it.isEnabled = value } }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (requested != 2) { super.onMeasure(widthMeasureSpec, heightMeasureSpec); return }
        val available = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val density = resources.displayMetrics.density
        val minWidth = (48 * density).roundToInt()
        val fits = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED &&
            available >= (160 * density).roundToInt() && resources.configuration.fontScale <= 1.25f &&
            buttons.all { b ->
                val label = b.transformationMethod?.getTransformation(b.text, b) ?: b.text
                val width = ceil(b.paint.measureText(label.toString())).toInt() + b.compoundPaddingLeft + b.compoundPaddingRight
                maxOf(minWidth, width, b.minimumWidth, b.minWidth) <= available / 2
            }
        val desired = if (fits) 2 else 1
        if (desired != columns) {
            columns = desired
            for (i in 0 until childCount) {
                val row = getChildAt(i) as LinearLayout
                row.orientation = if (fits) HORIZONTAL else VERTICAL
                for (j in 0 until row.childCount) {
                    val child = row.getChildAt(j)
                    child.layoutParams = if (fits) LayoutParams(0, WRAP_CONTENT, 1f) else LayoutParams(MATCH_PARENT, WRAP_CONTENT)
                }
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
