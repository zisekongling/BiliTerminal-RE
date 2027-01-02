package com.RobinNotBad.BiliClient.activity.reply

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager.widget.ViewPager
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.adapter.viewpager.ViewPagerFragmentAdapter
import com.RobinNotBad.BiliClient.ui.widget.RotaryRecyclerView
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.view.TopbarActions
import com.google.android.material.color.MaterialColors

/** 评论回顶使用与收藏详情相同的顶栏动作位，不改变标题栏的返回、长按或双击伪装。 */
internal object ReplyReturnTopAction {

    fun bindPager(activity: BaseActivity, pager: ViewPager) {
        if (pager.adapter !is ViewPagerFragmentAdapter) return
        val button = create(activity) {
            // 不直接用 getItem() 的候选实例：Activity 重建时 FragmentManager 可能已还原另一个实例。
            val current = (pager.adapter as? ViewPagerFragmentAdapter)
                ?.getFragment(pager.currentItem) as? ReplyFragment
            current?.view?.findViewById<RecyclerView>(R.id.recyclerView)?.let(::returnToTop)
        } ?: return

        fun update() {
            // 页面切换时立即更新动作位；即使 Fragment 尚未 attach，也可由 adapter 确定页面类型。
            val current = pager.currentItem
            val adapter = pager.adapter as? ViewPagerFragmentAdapter
            val visible = adapter != null && current in 0 until adapter.count &&
                adapter.getItem(current) is ReplyFragment
            setVisible(activity, button, visible)
        }

        if (button.tag !== pager) {
            button.tag = pager
            pager.addOnPageChangeListener(object : ViewPager.SimpleOnPageChangeListener() {
                override fun onPageSelected(position: Int) = update()
            })
        }
        update()
    }

    fun bindDetail(activity: BaseActivity, recyclerView: RecyclerView, openOriginal: (() -> Unit)? = null) {
        val button = create(activity) {
            if (openOriginal != null) openOriginal() else returnToTop(recyclerView)
        } ?: return
        if (openOriginal != null) {
            button.setText(R.string.reply_card_original_video)
            button.contentDescription = activity.getString(R.string.reply_card_original_video)
        }
        setVisible(activity, button, true)
    }

    private fun create(activity: BaseActivity, click: () -> Unit): TextView? {
        val slot = TopbarActions.actionSlot(activity) as? ViewGroup ?: return null
        slot.findViewById<TextView>(R.id.btn_reply_return_top)?.let {
            it.setOnClickListener { click() }
            return it
        }
        val button = TextView(activity).apply {
            id = R.id.btn_reply_return_top
            setText(R.string.reply_return_top)
            contentDescription = activity.getString(R.string.reply_return_top_description)
            gravity = Gravity.CENTER
            minHeight = ToolsUtil.dp2px(18f)
            setPadding(ToolsUtil.dp2px(8f), ToolsUtil.dp2px(1f), ToolsUtil.dp2px(8f), ToolsUtil.dp2px(1f))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.action_bar_text))
            maxLines = 1
            val primary = MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimary)
            setTextColor(primary)
            background = GradientDrawable().apply {
                cornerRadius = ToolsUtil.dp2px(10f).toFloat()
                setColor(Color.TRANSPARENT)
                setStroke(ToolsUtil.dp2px(1f), primary)
            }
            isFocusable = true
            setOnClickListener { click() }
            // 消费自身长按，不把它转成交给顶栏的退出/回主页手势。
            setOnLongClickListener { true }
        }
        slot.addView(button)
        return button
    }

    private fun setVisible(activity: BaseActivity, button: TextView, visible: Boolean) {
        val slot = TopbarActions.actionSlot(activity) ?: return
        if (visible) {
            button.visibility = View.VISIBLE
            TopbarActions.showActionSlot(activity)
        } else {
            button.visibility = View.GONE
            slot.visibility = View.GONE
            TopbarActions.layoutTopbar(activity)
        }
    }

    /** 只改当前列表的滚动位置，不重拉/重置评论、排序或翻页游标。 */
    internal fun returnToTop(list: RecyclerView) {
        if (!list.isShown || !list.isAttachedToWindow || list.isComputingLayout ||
            (list.adapter?.itemCount ?: 0) == 0
        ) return
        val manager = list.layoutManager as? LinearLayoutManager ?: return
        list.stopScroll()
        if (!list.canScrollVertically(-1)) return
        manager.scrollToPositionWithOffset(0, 0)
        // 仅恢复列表容器的阅读焦点，不把焦点推到某条评论的子控件。
        if (list !is RotaryRecyclerView || list.hasFocus()) return
        val previous = list.descendantFocusability
        try {
            list.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            list.requestFocus()
        } finally {
            list.descendantFocusability = previous
        }
    }
}
