package com.RobinNotBad.BiliClient.activity.user

import android.content.Intent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.watch.WatchReport

/**
 * 「观看报告 · 时段页」（26.12.06 新增，26.12.12 起是报告页的「逐格明细」）。
 *
 * 按区间分桶展示「每天 / 每小时看了多久」：24 小时 24 行（每小时一行）、
 * 7 天 7 行 / 30 天 30 行（每天一行）。每行左边日期/钟点、中间横条（长度＝观看时长）、
 * 右边直接写「X 小时 Y 分 · N 条」。
 *
 * 报告页已经把「形状」交给柱图（一眼看出高峰在哪），这一页负责「数字」——
 * 柱图在 30 格时每根只有 7dp，读不出确切时长，两页分工是从这里来的。
 * 时长文案与格子标签都走基类，避免两页口径走散。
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
        openReport?.setOnClickListener {
            // 同上：已经在栈里的报告页直接提上来，不开新的
            startActivity(
                Intent(this, WatchReportActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            )
        }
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

    override fun hideDetails() {
        totalCard?.visibility = View.GONE
        bucketTitle?.visibility = View.GONE
        bucketList?.visibility = View.GONE
        legend?.visibility = View.GONE
        openReport?.visibility = View.GONE
    }
}
