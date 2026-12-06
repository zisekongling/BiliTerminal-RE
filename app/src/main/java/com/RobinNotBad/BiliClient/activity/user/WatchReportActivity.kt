package com.RobinNotBad.BiliClient.activity.user

import android.content.Intent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.recommend.RecommendTasteStore
import com.RobinNotBad.BiliClient.util.watch.WatchReport

/**
 * 「观看报告 · 时长页」（26.12.06 新增）。
 *
 * 展示当前区间的观看时长 / 条数、完播与来源、最常看的 UP、推荐画像。
 * 图表拆到 [WatchTimeActivity]（时段页），两页共用 [WatchReportBaseActivity] 的取数与区间切换。
 */
class WatchReportActivity : WatchReportBaseActivity() {

    override val contentLayoutRes: Int get() = R.layout.activity_watch_report
    override val pageTitleRes: Int get() = R.string.pagename_watch_report

    private var totalsCard: View? = null
    private var durationView: TextView? = null
    private var countView: TextView? = null
    private var qualityTitle: View? = null
    private var qualityText: TextView? = null
    private var sourceText: TextView? = null
    private var upTitle: View? = null
    private var upList: LinearLayout? = null
    private var profileTitle: View? = null
    private var profileList: LinearLayout? = null
    private var definitionView: View? = null
    private var openTime: View? = null

    override fun onContentChanged() {
        super.onContentChanged()
        totalsCard = findViewById(R.id.watch_totals_card)
        durationView = findViewById(R.id.watch_duration)
        countView = findViewById(R.id.watch_count)
        qualityTitle = findViewById(R.id.watch_quality_title)
        qualityText = findViewById(R.id.watch_quality_text)
        sourceText = findViewById(R.id.watch_source_text)
        upTitle = findViewById(R.id.watch_up_title)
        upList = findViewById(R.id.watch_up_list)
        profileTitle = findViewById(R.id.watch_profile_title)
        profileList = findViewById(R.id.watch_profile_list)
        definitionView = findViewById(R.id.watch_definition)
        openTime = findViewById(R.id.watch_open_time)
    }

    override fun render(summary: WatchReport.Summary) {
        totalsCard?.visibility = View.VISIBLE
        durationView?.text = formatDuration(summary.seconds)
        countView?.text = getString(R.string.watch_report_count_value, summary.total)

        qualityTitle?.visibility = View.VISIBLE
        qualityText?.visibility = View.VISIBLE
        qualityText?.text = if (summary.judgedCount <= 0) {
            getString(R.string.watch_report_quality_no_duration)
        } else {
            getString(
                R.string.watch_report_quality_text,
                summary.finishedCount,
                summary.quitCount,
                summary.judgedCount
            )
        }
        sourceText?.visibility = View.VISIBLE
        sourceText?.text = getString(
            R.string.watch_report_source_text,
            summary.pgcCount,
            summary.archiveCount
        )

        renderTopUps(summary.topUps)
        renderProfile()
        definitionView?.visibility = View.VISIBLE
        openTime?.visibility = View.VISIBLE
        openTime?.setOnClickListener { startActivity(Intent(this, WatchTimeActivity::class.java)) }
    }

    private fun renderTopUps(topUps: List<WatchReport.UpStat>) {
        val container = upList ?: return
        container.removeAllViews()
        if (topUps.isEmpty()) {
            upTitle?.visibility = View.GONE
            container.visibility = View.GONE
            return
        }
        upTitle?.visibility = View.VISIBLE
        container.visibility = View.VISIBLE
        topUps.forEachIndexed { index, stat ->
            container.addView(
                buildRow(
                    getString(
                        R.string.watch_report_up_row,
                        index + 1,
                        nameOf(stat.upMid),
                        stat.count
                    )
                )
            )
        }
    }

    /** 推荐画像与区间无关（它是 X 式重排的长期偏好）。 */
    private fun renderProfile() {
        val container = profileList ?: return
        container.removeAllViews()
        val scores = try {
            RecommendTasteStore.snapshot()?.upScores ?: emptyMap()
        } catch (e: Exception) {
            emptyMap()
        }
        val negativeCount = try {
            RecommendTasteStore.negative().size
        } catch (e: Exception) {
            0
        }
        profileTitle?.visibility = View.VISIBLE
        container.visibility = View.VISIBLE

        if (scores.isEmpty()) {
            container.addView(buildRow(getString(R.string.watch_report_profile_empty)))
        } else {
            scores.entries
                .sortedByDescending { it.value }
                .take(PROFILE_TOP_N)
                .forEach { entry ->
                    container.addView(
                        buildRow(
                            getString(
                                R.string.watch_report_profile_row,
                                nameOf(entry.key),
                                String.format(java.util.Locale.getDefault(), "%.1f", entry.value)
                            )
                        )
                    )
                }
        }
        if (negativeCount > 0) {
            container.addView(buildRow(getString(R.string.watch_report_profile_negative, negativeCount)))
        }
    }

    private fun nameOf(upMid: Long): String {
        val name = upNames[upMid]
        return if (!name.isNullOrEmpty()) name else getString(R.string.watch_report_up_unknown, upMid)
    }

    private fun buildRow(text: String): TextView {
        val row = TextView(this)
        row.text = text
        row.textSize = 12f
        row.alpha = 0.9f
        val padding = ToolsUtil.dp2px(2f)
        row.setPadding(0, padding, 0, padding)
        row.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        return row
    }

    private fun formatDuration(seconds: Long): String {
        val parts = WatchReport.splitDuration(seconds)
        return when {
            parts.hours > 0 -> getString(R.string.watch_report_duration_hours, parts.hours, parts.minutes)
            parts.minutes > 0 -> getString(R.string.watch_report_duration_minutes, parts.minutes)
            else -> getString(R.string.watch_report_duration_seconds, parts.seconds)
        }
    }

    override fun hideDetails() {
        totalsCard?.visibility = View.GONE
        qualityTitle?.visibility = View.GONE
        qualityText?.visibility = View.GONE
        sourceText?.visibility = View.GONE
        upTitle?.visibility = View.GONE
        upList?.visibility = View.GONE
        profileTitle?.visibility = View.GONE
        profileList?.visibility = View.GONE
        definitionView?.visibility = View.GONE
        openTime?.visibility = View.GONE
    }

    companion object {
        private const val PROFILE_TOP_N = 5
    }
}
