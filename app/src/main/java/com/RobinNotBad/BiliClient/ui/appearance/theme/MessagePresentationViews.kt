package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import kotlin.math.roundToInt

/** Native message values and listeners are deliberately absent from this styling boundary. */
internal object MessagePresentationViews {
    private fun dp(view: View, size: Int) = (size * view.resources.displayMetrics.density).roundToInt()

    fun bubble(card: MaterialCardView, body: TextView, style: MessagePresentationV2) {
        style.bubbleRadiusDp?.let { card.radius = dp(card, it).toFloat() }
        // The host XML expresses the text inset as a margin INSIDE its card. Keep vertical metrics.
        style.bubbleInsetDp?.let { inset ->
            val p = body.layoutParams as? ViewGroup.MarginLayoutParams ?: return@let
            val x = dp(body, inset)
            p.setMargins(x, p.topMargin, x, p.bottomMargin)
            body.layoutParams = p
        }
    }

    fun spaceRows(list: RecyclerView, gapDp: Int?) {
        if (gapDp == null || gapDp == 0) return
        val gap = dp(list, gapDp)
        list.addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
                // Item decoration tracks insertions at the start without rebinding recycled holders.
                outRect.set(0, if (parent.getChildAdapterPosition(view) > 0) gap else 0, 0, 0)
            }
        })
    }
}
