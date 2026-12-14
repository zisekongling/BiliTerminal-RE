package com.RobinNotBad.BiliClient.activity.dynamic

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.base.BaseFragment
import com.RobinNotBad.BiliClient.adapter.dynamic.DynamicHolder
import com.RobinNotBad.BiliClient.model.Dynamic
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalContext

class DynamicInfoFragment : BaseFragment() {
    private var dynamic: Dynamic? = null
    private var id: Long = 0

    companion object {
        fun newInstance(id: Long): DynamicInfoFragment {
            val fragment = DynamicInfoFragment()
            val args = Bundle()
            args.putLong("id", id)
            fragment.arguments = args
            return fragment
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bundle = arguments ?: return
        id = bundle.getLong("id", 0)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_empty, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        TerminalContext.getInstance().getDynamicById(id)
            .observe(viewLifecycleOwner) { dynamicResult ->
                dynamicResult.onSuccess { dynamic ->
                    this.dynamic = dynamic
                    initView(view)
                }.onFailure { }
            }
    }

    private fun initView(view: View) {

        val scrollView = view.findViewById<ScrollView>(R.id.scrollView)

        if (SharedPreferencesUtil.getBoolean("ui_landscape", false)) {
            val windowManager = view.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val display = windowManager.defaultDisplay
            val metrics = DisplayMetrics()
            if (Build.VERSION.SDK_INT >= 17) display.getRealMetrics(metrics)
            else display.getMetrics(metrics)
            val paddings = metrics.widthPixels / 6
            scrollView.setPadding(paddings, 0, paddings, 0)
        }

        // 卡片外面再套一层竖向容器，底部那块留给可选扩展挂入口。
        // 公开构建里这块始终是空的、高度为 0，页面观感与从前一致。
        val pageContainer = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val footerContainer = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val dynamicView = LayoutInflater.from(requireContext())
            .inflate(R.layout.cell_dynamic, pageContainer, false)
        pageContainer.addView(dynamicView)
        pageContainer.addView(footerContainer)
        scrollView.removeAllViews()
        scrollView.addView(pageContainer)
        val holder = DynamicHolder(dynamicView, (activity as BaseActivity?)!!, false)
        bindDetailCard(holder, dynamic!!)
        holder.setManageAction(
            DynamicHolder.getManageAction(
                requireActivity() as BaseActivity, dynamic!!,
                onEdited = { newText ->
                    // 详情页只有这一条动态，改完直接把这一张卡片重画一遍
                    dynamic!!.content = newText
                    bindDetailCard(holder, dynamic!!)
                },
                onChanged = {
                    // 置顶状态变了：重画这张卡片，让「置顶」标记跟上
                    bindDetailCard(holder, dynamic!!)
                }
            )
        )
        if (dynamic!!.canDelete || dynamic!!.canEdit) holder.item_dynamic_delete?.visibility = View.VISIBLE

        if (dynamic!!.dynamic_forward != null) {
            Log.e("debug", "有子动态！")
            val childCard = holder.cell_dynamic_child
            val childHolder = DynamicHolder(childCard, activity as BaseActivity, true)
            childHolder.showDynamic(requireContext(), dynamic!!.dynamic_forward, true)
            childCard.visibility = View.VISIBLE
        }

        // 详情页底部的可选入口（私有构建才有；公开构建里不挂任何东西）。
        // 标题传 null：动态卡片本身没有标题字段，摘要交给下游页面自己决定（这里不拿正文顶替，
        // 免得又把上一条的文字带下去）
        OptionalFeatures.attachDynamicDetailFooter(
            footerContainer,
            dynamic!!.dynamicId.toString(),
            null
        )

    }

    /**
     * 画详情页的这张卡片，并把两个入口改成本页自己的行为。
     *
     * <p>「分享」：[DynamicHolder.showDynamic] 传 `clickable=false` 时不会挂监听
     * （那是给列表卡用的：整卡可点进详情页），详情页要单独挂一次。
     *
     * <p>「评论」：默认行为是再开一个详情页并切到它的评论页，而本页的 ViewPager 里
     * 本来就挂着评论分页，页内切过去即可，不叠层。
     */
    private fun bindDetailCard(holder: DynamicHolder, dynamic: Dynamic) {
        holder.showDynamic(requireContext(), dynamic, false)
        holder.bindShareAction(dynamic)
        holder.item_dynamic_comment?.setOnClickListener {
            (activity as? DynamicInfoActivity)?.showCommentPage()
        }
    }

}
