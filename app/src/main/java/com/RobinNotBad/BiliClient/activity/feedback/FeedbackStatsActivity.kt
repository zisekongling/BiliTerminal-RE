package com.RobinNotBad.BiliClient.activity.feedback

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.api.TerminalApi
import com.RobinNotBad.BiliClient.model.FeedbackItem
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.FeedbackStats
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil

/**
 * 「反馈统计」页（26.12.05 新增）。
 *
 * <h3>展示什么</h3>
 * 三个数字（共提出 / 已解决 / 未解决）+ 按分类分布。用户口径：
 * 已解决 = 状态为「已结束」（[com.RobinNotBad.BiliClient.util.FeedbackState.CLOSED]），
 * 汇总规则全在纯函数 [FeedbackStats.summarize] 里（有 JVM 单测）。
 *
 * <h3>为什么重新拉一次列表</h3>
 * 不把列表页那份数据传进来：列表可能是几分钟前拉的快照，而统计页要的是「现在」的数字；
 * 拉一次 [TerminalApi.getMyFeedback] 的成本与列表页刷新一样，还会顺手把服务端派生状态更新一遍。
 *
 * <h3>加载态 / 失败态共用 stats_status 一个文字位</h3>
 * 手表屏小，不另做骨架屏或错误卡；点该文字即重试（与列表页「点我重试」一致）。
 */
class FeedbackStatsActivity : BaseActivity() {

    /** 防重复请求：连点重试时不要叠三次网络请求。 */
    private var loading: Boolean = false

    private var statusView: TextView? = null
    private var numbersCard: View? = null
    private var totalView: TextView? = null
    private var resolvedView: TextView? = null
    private var unresolvedView: TextView? = null
    private var categoryTitle: View? = null
    private var categoryContainer: LinearLayout? = null
    private var definitionView: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_feedback_stats)
        setPageName(getString(R.string.pagename_feedback_stats))
        // 从「我的反馈」进来，左上角应当是返回上一页而不是展开主菜单
        setTopbarExit()

        statusView = findViewById(R.id.stats_status)
        numbersCard = findViewById(R.id.stats_numbers_card)
        totalView = findViewById(R.id.stats_total)
        resolvedView = findViewById(R.id.stats_resolved)
        unresolvedView = findViewById(R.id.stats_unresolved)
        categoryTitle = findViewById(R.id.stats_category_title)
        categoryContainer = findViewById(R.id.stats_categories)
        definitionView = findViewById(R.id.stats_definition)

        load()
    }

    private fun load() {
        if (loading) return
        loading = true
        showStatus(getString(R.string.feedback_stats_loading), retry = false)

        CenterThreadPool.run {
            var list: ArrayList<FeedbackItem>? = null
            var error: Exception? = null
            try {
                list = TerminalApi.getMyFeedback()
            } catch (e: Exception) {
                error = e
            }
            CenterThreadPool.runOnUiThread {
                loading = false
                if (isDestroyed) return@runOnUiThread
                val loaded = list
                if (error != null || loaded == null) {
                    showStatus(getString(R.string.feedback_stats_fail), retry = true)
                    error?.let { MsgUtil.err(it) }
                } else {
                    render(FeedbackStats.summarize(loaded))
                }
            }
        }
    }

    private fun render(summary: FeedbackStats.Summary) {
        if (summary.total == 0) {
            // 一条都没提过：只留一句空态，三个 0 和空分类列表没有信息量
            showStatus(getString(R.string.feedback_stats_empty), retry = true)
            numbersCard?.visibility = View.GONE
            categoryTitle?.visibility = View.GONE
            categoryContainer?.visibility = View.GONE
            definitionView?.visibility = View.GONE
            return
        }

        statusView?.visibility = View.GONE
        numbersCard?.visibility = View.VISIBLE
        totalView?.text = getString(R.string.feedback_stats_unit, summary.total)
        resolvedView?.text = getString(R.string.feedback_stats_unit, summary.resolved)
        unresolvedView?.text = getString(R.string.feedback_stats_unit, summary.unresolved)

        val container = categoryContainer ?: return
        container.removeAllViews()
        val hasCategory = summary.byCategory.isNotEmpty()
        categoryTitle?.visibility = if (hasCategory) View.VISIBLE else View.GONE
        container.visibility = if (hasCategory) View.VISIBLE else View.GONE
        for (entry in summary.byCategory) container.addView(buildCategoryRow(entry))
        definitionView?.visibility = View.VISIBLE
    }

    /** 一行「分类 · N 条」。用代码建行而不是 layout 文件：只有两段文字，不值得多一个布局资源。 */
    private fun buildCategoryRow(entry: FeedbackStats.CategoryCount): TextView {
        val row = TextView(this)
        row.text = getString(R.string.feedback_stats_category_row, categoryLabel(entry.category), entry.count)
        row.textSize = 12f
        row.alpha = 0.9f
        val padding = ToolsUtil.dp2px(3f)
        row.setPadding(0, padding, 0, padding)
        row.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        return row
    }

    private fun categoryLabel(category: String?): String = when (category) {
        TerminalApi.CATEGORY_BUG -> getString(R.string.feedback_category_bug)
        TerminalApi.CATEGORY_SUGGESTION -> getString(R.string.feedback_category_suggestion)
        TerminalApi.CATEGORY_CONTENT -> getString(R.string.feedback_category_content)
        TerminalApi.CATEGORY_PERFORMANCE -> getString(R.string.feedback_category_performance)
        else -> getString(R.string.feedback_category_other)
    }

    /** 显示状态文字；retry = true 时点它重新拉一次。 */
    private fun showStatus(text: String, retry: Boolean) {
        val view = statusView ?: return
        view.visibility = View.VISIBLE
        view.text = text
        view.isClickable = retry
        view.setOnClickListener(if (retry) View.OnClickListener { load() } else null)
    }
}
