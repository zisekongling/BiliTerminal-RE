package com.RobinNotBad.BiliClient.adapter.video

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager.widget.ViewPager
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.ui.widget.RoundBottomBar
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.view.DragSelectTarget
import com.RobinNotBad.BiliClient.util.view.DragSelectTouch

/** 只在浏览投稿时启用。选择和手势跟随原列表，不接管收藏夹的管理模式。 */
internal class InlineVideoSelection(
    private val host: Activity,
    private val adapter: RecyclerView.Adapter<*>,
    private val cards: List<VideoCard>,
    private val cardIndex: (Int) -> Int
) : DragSelectTarget {
    private val selected = linkedSetOf<Long>()
    private var session: Session? = null
    val active get() = session != null

    private fun eligible(card: VideoCard) = VideoBatch.eligible(card) && !OptionalFeatures.skipQuickCache(card)

    fun enter(view: View, anchor: VideoCard) {
        if (active) return
        val list = view.parent as? RecyclerView
        if (list == null || list.adapter !== adapter || !list.isShown || !eligible(anchor) || anchor !in cards) {
            MsgUtil.showMsg(host.getString(R.string.batch_video_changed))
            return
        }
        selected.add(anchor.aid)
        session = Session(list)
        session?.start()
    }

    fun exit() {
        val old = session ?: return
        session = null
        selected.clear()
        old.close()
    }

    fun bind(holder: VideoCardHolder, card: VideoCard) {
        holder.bindMoreButton(false, null)
        holder.bindClick(card, host, holder.bindingAdapterPosition) {
            session?.drag?.begin(holder.bindingAdapterPosition)
            true
        }
        holder.setCustomClickCallback { dragSelectAt(holder.bindingAdapterPosition, false) }
        holder.applySelection(true, eligible(card) && card.aid in selected)
    }

    override fun dragSelectAt(position: Int, anchor: Boolean): Boolean {
        val current = session ?: return false
        val card = cards.getOrNull(cardIndex(position)) ?: return false
        if (!eligible(card)) return false
        if (!selected.add(card.aid) && !anchor) selected.remove(card.aid)
        current.paint()
        return true
    }

    private inner class Session(val list: RecyclerView) : RecyclerView.AdapterDataObserver(),
        View.OnAttachStateChangeListener {
        val drag = DragSelectTouch(list) { this@InlineVideoSelection }.apply { swipeToSelect = true }
        private val actions = VideoBatchDialog(host)
        private val root = host.findViewById<FrameLayout>(android.R.id.content)
        private val bar = host.layoutInflater.inflate(R.layout.video_selection_bar, root, false)
        private val apply = bar.findViewById<TextView>(R.id.video_batch_apply)
        private val all = bar.findViewById<TextView>(R.id.video_batch_all)
        private val bottom = list.paddingBottom
        private val pager = generateSequence(list.parent) { it.parent }.filterIsInstance<ViewPager>().firstOrNull()
        private val pages = object : ViewPager.SimpleOnPageChangeListener() {
            override fun onPageSelected(position: Int) = exit()
        }
        private val back = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = exit()
        }

        fun start() {
            root.addView(bar)
            if (host is BaseActivity) RoundBottomBar.inset(host, bar)
            bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (session === this) list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, bottom + bar.height)
            }
            bar.findViewById<View>(R.id.video_batch_exit).setOnClickListener { exit() }
            all.setOnClickListener {
                val ids = cards.filter(::eligible).mapTo(linkedSetOf()) { it.aid }
                if (selected.containsAll(ids)) selected.clear() else selected.addAll(ids)
                paint()
            }
            apply.setOnClickListener {
                val ids = cards.filter { it.aid in selected && eligible(it) }.map { it.aid }.distinct()
                if (ids.isNotEmpty()) actions.choose(ids) else exit()
            }
            (host as? ComponentActivity)?.onBackPressedDispatcher?.addCallback(back)
            pager?.addOnPageChangeListener(pages)
            list.addOnAttachStateChangeListener(this)
            drag.attach()
            adapter.registerAdapterDataObserver(this)
            adapter.notifyItemRangeChanged(0, adapter.itemCount)
            paint()
        }

        fun paint() {
            apply.text = host.getString(R.string.batch_video_actions, selected.size)
            apply.isEnabled = selected.isNotEmpty()
            all.setText(if (selected.isNotEmpty() && cards.all { it.aid in selected || !eligible(it) })
                R.string.btn_unselect_all else R.string.btn_select_all)
            // 只重画可见卡片，避免拖动途中重新绑定监听器或闪动封面。
            for (i in 0 until list.childCount) {
                val holder = list.getChildViewHolder(list.getChildAt(i)) as? VideoCardHolder ?: continue
                val card = cards.getOrNull(cardIndex(holder.bindingAdapterPosition)) ?: continue
                holder.applySelection(true, card.aid in selected && eligible(card))
            }
        }

        override fun onChanged() = exit()
        override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) = exit()
        override fun onItemRangeInserted(positionStart: Int, itemCount: Int) = paint()
        override fun onViewDetachedFromWindow(v: View) = exit()
        override fun onViewAttachedToWindow(v: View) = Unit

        fun close() {
            adapter.unregisterAdapterDataObserver(this)
            drag.detach()
            back.remove()
            pager?.removeOnPageChangeListener(pages)
            list.removeOnAttachStateChangeListener(this)
            root.removeView(bar)
            list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, bottom)
            if (list.adapter === adapter) adapter.notifyItemRangeChanged(0, adapter.itemCount)
        }
    }
}
