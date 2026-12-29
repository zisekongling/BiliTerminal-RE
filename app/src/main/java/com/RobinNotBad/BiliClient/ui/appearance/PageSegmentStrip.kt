package com.RobinNotBad.BiliClient.ui.appearance

import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.widget.TextViewCompat
import com.RobinNotBad.BiliClient.R

/** 将现有页码与番剧同款分段条连接；分段条不单独保存页码。 */
internal class PageSegmentStrip(private val track: LinearLayout) {
    fun bind(labels: List<String>, onSelect: (Int) -> Unit) {
        track.removeAllViews()
        val rawHeight = track.resources.getDimensionPixelSize(R.dimen.segmented_bar_min)
        val height = if (UiStyle.isStrict()) {
            val cap = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 34f, track.resources.displayMetrics
            ).toInt()
            minOf(rawHeight, cap)
        } else rawHeight
        labels.forEachIndexed { index, label ->
            val item = AppCompatTextView(track.context).apply {
                text = label
                TextViewCompat.setTextAppearance(this, R.style.TextAppearance_ReBili_SegmentedLabel)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                isFocusable = true
                TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                    this, 8, 11, 1, TypedValue.COMPLEX_UNIT_SP
                )
                setOnClickListener { onSelect(index) }
            }
            track.addView(item, LinearLayout.LayoutParams(0, height, 1f))
        }
        SegmentedBarStyle.installDrag(track)
    }

    fun setShown(enabled: Boolean) {
        track.visibility = if (enabled && track.childCount > 1) View.VISIBLE else View.GONE
    }

    fun render(selected: Int) {
        if (track.visibility != View.VISIBLE) return
        SegmentedBarStyle.applyTrack(track)
        for (i in 0 until track.childCount) {
            val item = track.getChildAt(i) as TextView
            item.isSelected = i == selected
            SegmentedBarStyle.applyItem(item, item.isSelected)
        }
    }
}
