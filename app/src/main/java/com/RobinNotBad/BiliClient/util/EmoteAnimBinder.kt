package com.RobinNotBad.BiliClient.util

import android.text.Spanned
import android.text.style.ImageSpan
import android.view.View
import android.widget.TextView
import com.RobinNotBad.BiliClient.R

/**
 * 把 TextView 里已上屏的动图表情「接上电」。
 *
 * 为什么需要这一步：ImageSpan 只负责在 canvas 上画 Drawable，从不给它设 callback（见 [EmoteAnimDrawable]），
 * 所以动图能不能动，取决于**渲染侧**在 setText 之后有没有把宿主 View 交给它。这一步必须由每个
 * 上屏表情文本的地方显式调用——漏调不会崩，只是那张表情停在第一帧（与旧行为一致）。
 *
 * 用 keyed tag 记住「这个 TextView 上一次绑过哪些动图」，是为了 RecyclerView 复用：
 * 同一个 itemView 绑到新条目时，上一批动图（可能还在跑）要先停掉，否则一个列表滚久了会攒下一堆
 * 每帧 invalidate 的动画。
 */
object EmoteAnimBinder {

    /**
     * 在 {@code textView.text = 带表情的 Spannable} 之后调用。
     *
     * 只处理自己包过的 [EmoteAnimDrawable]，其它 Drawable 一概不碰；当前文本里没有动图时
     * 只做一次「停掉上一批」就返回。
     */
    @JvmStatic
    fun bind(textView: TextView?) {
        if (textView == null) return
        stopBound(textView)

        val text = textView.text
        if (text !is Spanned || text.length == 0) return

        val spans = text.getSpans(0, text.length, ImageSpan::class.java)
        if (spans.isEmpty()) return

        val anims = ArrayList<EmoteAnimDrawable>(spans.size)
        for (span in spans) {
            val drawable = span.drawable
            if (drawable is EmoteAnimDrawable) {
                drawable.bindHost(textView)
                drawable.start()
                anims.add(drawable)
            }
        }
        if (anims.isEmpty()) return

        textView.setTag(R.id.tag_emote_anim, anims)
        ensureDetachListener(textView)
    }

    /** 停止这个 TextView 上一次绑定的动图（换 text / 复用 itemView 时调用）。 */
    @JvmStatic
    fun stopBound(textView: TextView?) {
        if (textView == null) return
        val bound = textView.getTag(R.id.tag_emote_anim)
        if (bound is List<*>) {
            for (item in bound) (item as? EmoteAnimDrawable)?.stop()
        }
        textView.setTag(R.id.tag_emote_anim, null)
    }

    /** 视图离开窗口时停掉动画：看不见的表情不需要每帧重绘。每棵 TextView 只挂一次。 */
    private fun ensureDetachListener(textView: TextView) {
        if (textView.getTag(R.id.tag_emote_anim_listener) != null) return
        textView.setTag(R.id.tag_emote_anim_listener, true)
        textView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                // 重新回到屏幕：把还在 text 里的动图重新接上并恢复 tag，确保下次离屏能正常停播
                val text = textView.text
                if (text !is Spanned || text.length == 0) return
                val spans = text.getSpans(0, text.length, ImageSpan::class.java)
                if (spans.isEmpty()) return
                val anims = ArrayList<EmoteAnimDrawable>(spans.size)
                for (span in spans) {
                    val drawable = span.drawable
                    if (drawable is EmoteAnimDrawable) {
                        drawable.bindHost(textView)
                        drawable.start()
                        anims.add(drawable)
                    }
                }
                if (anims.isNotEmpty()) {
                    textView.setTag(R.id.tag_emote_anim, anims)
                }
            }

            override fun onViewDetachedFromWindow(v: View) {
                stopBound(textView)
            }
        })
    }
}
