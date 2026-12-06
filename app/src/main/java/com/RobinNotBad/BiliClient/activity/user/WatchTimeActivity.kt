package com.RobinNotBad.BiliClient.activity.user

import android.content.Intent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.watch.WatchReport
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 「观看报告 · 时段页」（26.12.06 新增）。
 *
 * 按区间分桶展示「每天 / 每小时看了多久」：24 小时 24 行（每小时一行）、
 * 7 天 7 行 / 30 天 30 行（每天一行）。每行左边日期/钟点、中间横条（长度＝观看时长）、
 * 右边直接写「X 小时 Y 分 · N 条」。原来画柱状图只有条数、看不出时长，在手表小屏上
 * 「只有一个粉块、其他都看不见」，表达不了信息，故改成列表。
 */
class WatchTimeActivity : WatchReportBaseActivity() {

    override val contentLayoutRes: Int get() = R.layout.activity_watch_time
    override val pageTitleRes: Int get() = R.string.pagename_watch_time

    private var totalCard: View? = null
    private var totalView: TextView? = null
    private var bucketTitle: TextView? = null
    private var bucketList: LinearLayout? = null
    private var legend: View? = null
    private var openReport: View? = null

    override fun onContentChanged() {
        super.onContentChanged()
        totalCard = findViewById(R.id.watch_time_total_card)
        totalView = findViewById(R.id.watch_time_total)
        bucketTitle = findViewById(R.id.watch_bucket_title)
        bucketList = findViewById(R.id.watch_bucket_list)
        legend = findViewById(R.id.watch_bucket_legend)
        openReport = findViewById(R.id.watch_open_report)
        openReport?.setOnClickListener { startActivity(Intent(this, WatchReportActivity::class.java)) }
    }

    override fun render(summary: WatchReport.Summary) {
        val range = currentRange
        totalCard?.visibility = View.VISIBLE
        totalView?.text = formatDuration(summary.seconds)
        bucketTitle?.text = getString(
            R.string.watch_bucket_title,
            range.bucketCount,
            if (range.bucketHours <= 1L) getString(R.string.watch_bucket_unit_hour)
            else getString(R.string.watch_bucket_unit_day)
        )
        bucketTitle?.visibility = View.VISIBLE
        bucketList?.visibility = View.VISIBLE
        legend?.visibility = View.VISIBLE
        openReport?.visibility = View.VISIBLE
        renderList(summary.buckets, summary.seconds)
    }

    /**
     * 一行一格。横条长度按这一格的观看秒数 / 全局最大秒数算；
     * 一格都没有观看时也留一行（写「没看」），这样 7 天 / 30 天档能看出每天的分布。
     */
    private fun renderList(buckets: List<WatchReport.BucketStat>, totalSeconds: Long) {
        val container = bucketList ?: return
        container.removeAllViews()
        val max = buckets.maxOfOrNull { it.seconds } ?: 0L
        val nowMs = System.currentTimeMillis()
        val range = currentRange

        buckets.forEachIndexed { index, bucket ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                val pad = ToolsUtil.dp2px(3f)
                setPadding(0, pad, 0, pad)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }

            // 左边：日期 / 钟点标签，占固定宽度，横条与时长文字才能对齐
            val label = TextView(this).apply {
                text = bucketLabel(range, index, nowMs)
                textSize = 11f
                alpha = 0.8f
                layoutParams = LinearLayout.LayoutParams(ToolsUtil.dp2px(58f), LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            row.addView(label)

            // 中间：横条。用 View + layout_weight 撑满剩余宽度，按观看时长取比例
            val barArea = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ToolsUtil.dp2px(12f), 1f).apply {
                    marginStart = ToolsUtil.dp2px(6f)
                    marginEnd = ToolsUtil.dp2px(6f)
                }
            }
            val ratio = if (max <= 0L || bucket.seconds <= 0L) 0f
                        else (bucket.seconds.toFloat() / max).coerceIn(0.05f, 1f)
            val bar = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, ratio)
                setBackgroundColor(if (bucket.seconds > 0L) ColorScheme.PRIMARY else 0x1A888888)
            }
            barArea.addView(bar)
            // 没数据时也要把剩下的宽度占住，右侧文字才不会跟着挤到左边
            barArea.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 1f - ratio)
            })
            row.addView(barArea)

            // 右边：具体时长 + 条数，一眼看到「看了多久」
            val value = TextView(this).apply {
                text = if (bucket.isEmpty) {
                    getString(R.string.watch_bucket_none)
                } else {
                    getString(
                        R.string.watch_bucket_value,
                        formatDuration(bucket.seconds),
                        bucket.count
                    )
                }
                textSize = 10f
                alpha = 0.9f
                layoutParams = LinearLayout.LayoutParams(
                    ToolsUtil.dp2px(96f), LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            row.addView(value)
            container.addView(row)
        }
    }

    /** 每格左边的标签：24 小时档写钟点（如「14 时」），天档写日期（如「12-05」）。 */
    private fun bucketLabel(range: WatchReport.Range, index: Int, nowMs: Long): String {
        if (range == WatchReport.Range.LAST_24_HOURS) {
            val atMs = nowMs - (range.bucketCount - 1L - index) * range.bucketHours * 3_600_000L
            val cal = java.util.Calendar.getInstance()
            cal.timeInMillis = atMs
            return getString(R.string.watch_bucket_hour_label, cal.get(java.util.Calendar.HOUR_OF_DAY))
        }
        // 天档：从今天往前数
        val daysAgo = range.bucketCount - 1 - index
        val fmt = SimpleDateFormat("MM-dd", Locale.getDefault())
        fmt.timeZone = TimeZone.getDefault()
        return if (daysAgo == 0) getString(R.string.watch_bucket_today) else fmt.format(Date(nowMs - daysAgo * 86_400_000L))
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
        totalCard?.visibility = View.GONE
        bucketTitle?.visibility = View.GONE
        bucketList?.visibility = View.GONE
        legend?.visibility = View.GONE
        openReport?.visibility = View.GONE
    }
}
