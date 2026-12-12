package com.RobinNotBad.BiliClient.activity.user

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.api.WatchHistoryApi
import com.RobinNotBad.BiliClient.ui.appearance.SegmentedBarStyle
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.watch.WatchLogStore
import com.RobinNotBad.BiliClient.util.watch.WatchRecord
import com.RobinNotBad.BiliClient.util.watch.WatchReport
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 「观看报告」两个页面（时长页 / 时段页）的共享基类。
 *
 * 只负责三件事：取数（本机会话日志 + 历史补档）、区间切换、把汇总交给子类渲染。
 * 两个页面各自 `setContentView` 自己的布局，但都在同一个位置 include 了 [LAYOUT_RANGE_BAR]，
 * 所以这边的 `findViewById(R.id.watch_range_bar)` 对两者都成立。
 *
 * <h3>区间切换不重新联网</h3>
 * 合并后的记录留在 [mergedRecords] 里，换档只调 [render] 就地重算（纯内存、毫秒级）。
 * 选择落盘（存枚举名不存序号），两页共用同一个存档键 [KEY_RANGE]，在一页切了、另一页跟着变。
 */
abstract class WatchReportBaseActivity : BaseActivity() {

    /** 子类布局里要 include 的区间条。 */
    abstract val contentLayoutRes: Int

    /** 页面标题（子类给「观看时长」/「观看时段」）。 */
    abstract val pageTitleRes: Int

    protected var mergedRecords: List<WatchRecord> = emptyList()
    protected var upNames: Map<Long, String> = emptyMap()
    protected var currentRange: WatchReport.Range = WatchReport.Range.DEFAULT
    protected var summary: WatchReport.Summary? = null
    protected var loading: Boolean = false

    protected var statusView: TextView? = null
    protected var rangeBar: View? = null
    private var rangeItems: List<TextView> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(contentLayoutRes)
        setPageName(getString(pageTitleRes))
        setTopbarExit()

        statusView = findViewById(R.id.watch_status)
        setupRangeBar()
        currentRange = WatchReport.Range.of(SharedPreferencesUtil.getString(KEY_RANGE, null))
        load()
    }

    /** 子类在这里把 [summary] 画到自己的控件上。 */
    protected abstract fun render(summary: WatchReport.Summary)

    /** 子类空态时要把自己的明细区藏掉（区间条除外）。 */
    protected abstract fun hideDetails()

    private fun setupRangeBar() {
        val bar = findViewById<LinearLayout>(R.id.watch_range_bar) ?: return
        rangeBar = bar
        rangeItems = listOf(
            findViewById(R.id.watch_range_24h),
            findViewById(R.id.watch_range_7d),
            findViewById(R.id.watch_range_30d)
        )
        SegmentedBarStyle.applyTrack(bar)
        rangeItems.forEachIndexed { index, item ->
            item.setOnClickListener { selectRange(RANGE_ORDER[index]) }
        }
        SegmentedBarStyle.installDrag(bar)
        refreshRangeItems()
    }

    private fun refreshRangeItems() {
        rangeItems.forEachIndexed { index, item ->
            SegmentedBarStyle.applyItem(item, RANGE_ORDER[index] == currentRange)
        }
    }

    /** 换档：落盘 + 刷选中态 + 就地重算（不联网）。 */
    private fun selectRange(range: WatchReport.Range) {
        if (range == currentRange) return
        currentRange = range
        SharedPreferencesUtil.putString(KEY_RANGE, range.name)
        refreshRangeItems()
        if (mergedRecords.isNotEmpty()) renderRange()
    }

    private fun load() {
        if (loading) return
        loading = true
        showStatus(getString(R.string.watch_report_loading), retry = false)

        CenterThreadPool.run {
            val local = try {
                WatchLogStore.records()
            } catch (e: Exception) {
                Logu.w("观看报告", "读取本地观看记录失败：" + e.message)
                emptyList()
            }

            var backfill: WatchHistoryApi.Backfill? = null
            var historyError: Exception? = null
            try {
                backfill = WatchHistoryApi.fetch()
            } catch (e: Exception) {
                historyError = e
                Logu.w("观看报告", "拉取观看历史失败：" + e.message)
            }

            CenterThreadPool.runOnUiThread {
                loading = false
                if (isDestroyed) return@runOnUiThread

                val historyRecords = backfill?.records ?: emptyList()
                if (local.isEmpty() && historyRecords.isEmpty()) {
                    val text = if (historyError != null) R.string.watch_report_fail else R.string.watch_report_empty
                    showStatus(getString(text), retry = true)
                    hideDetails()
                    return@runOnUiThread
                }

                val nowMs = System.currentTimeMillis()
                val offsetMs = TimeZone.getDefault().getOffset(nowMs).toLong()
                mergedRecords = WatchReport.merge(local, historyRecords, offsetMs)
                upNames = backfill?.upNames ?: emptyMap()
                rangeBar?.visibility = View.VISIBLE
                renderRange()
            }
        }
    }

    /** 按 [currentRange] 重算并交给子类渲染。 */
    protected fun renderRange() {
        val nowMs = System.currentTimeMillis()
        val offsetMs = TimeZone.getDefault().getOffset(nowMs).toLong()
        val computed = WatchReport.summarize(mergedRecords, nowMs, offsetMs, currentRange)
        summary = computed
        if (computed.isEmpty) {
            // 这一档没记录，但别的档可能有：保留区间条，让用户换档
            showStatus(getString(R.string.watch_report_empty), retry = true)
            hideDetails()
            return
        }
        statusView?.visibility = View.GONE
        render(computed)
    }

    /**
     * 时长文案：按秒 / 分 / 小时挑一档。
     *
     * 两页原本各抄了一份，26.12.12 重做报告页时收到基类，避免两处口径走散
     * （比如一页显示「5 小时 12 分」、另一页显示「5.2 小时」）。
     */
    protected fun formatDuration(seconds: Long): String {
        val parts = WatchReport.splitDuration(seconds)
        return when {
            parts.hours > 0L -> getString(R.string.watch_report_duration_hours, parts.hours, parts.minutes)
            parts.minutes > 0L -> getString(R.string.watch_report_duration_minutes, parts.minutes)
            else -> getString(R.string.watch_report_duration_seconds, parts.seconds)
        }
    }

    /**
     * 一格左边的标签：24 小时档写钟点（如「14 时」），天档写日期（如「12-05」）。
     *
     * 同样收到基类：节奏图的高峰说明与时段页的逐行明细必须是同一套标签。
     */
    protected fun bucketLabel(range: WatchReport.Range, index: Int, nowMs: Long): String {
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
        return if (daysAgo == 0) getString(R.string.watch_bucket_today)
        else fmt.format(Date(nowMs - daysAgo * 86_400_000L))
    }

    /** 显示状态文字；retry = true 时点它重新统计一次。 */
    protected fun showStatus(text: String, retry: Boolean) {
        val view = statusView ?: return
        view.visibility = View.VISIBLE
        view.text = text
        view.isClickable = retry
        view.setOnClickListener(if (retry) View.OnClickListener { load() } else null)
    }

    companion object {
        /** 区间选择的存储键；值存枚举名而不是序号（插入新档位时序号会错位）。 */
        const val KEY_RANGE = "watch_report_range"

        /** 三格顺序必须与 `watch_range_bar.xml` 的摆放顺序一致。 */
        val RANGE_ORDER = listOf(
            WatchReport.Range.LAST_24_HOURS,
            WatchReport.Range.LAST_7_DAYS,
            WatchReport.Range.LAST_30_DAYS
        )
    }
}
