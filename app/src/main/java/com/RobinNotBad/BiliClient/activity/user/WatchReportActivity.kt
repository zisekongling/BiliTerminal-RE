package com.RobinNotBad.BiliClient.activity.user

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.api.WatchHistoryApi
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.SegmentedBarStyle
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.recommend.RecommendTasteStore
import com.RobinNotBad.BiliClient.util.watch.WatchLogStore
import com.RobinNotBad.BiliClient.util.watch.WatchRecord
import com.RobinNotBad.BiliClient.util.watch.WatchReport
import java.util.Locale
import java.util.TimeZone

/**
 * 「观看报告」页（26.12.06 新增）。
 *
 * <h3>数据从哪来</h3>
 * 两路合并，规则全在纯函数里（[WatchReport.merge] / [WatchReport.summarize]，有 JVM 单测）：
 * - **本地会话日志**（[WatchLogStore]）：播放页每上报一次进度就累计一次，记的是实际看了多久；
 * - **历史补档**（[WatchHistoryApi]）：拉最近 30 天的观看记录，补上「本地开始记之前」的那段，
 *   让第一次打开这个页面的人也能看到内容。
 *
 * 本地优先：同一个视频同一天，本地那条算数，历史那条被丢掉（[WatchReport.merge] 的注释）。
 *
 * <h3>区间切换不重新联网</h3>
 * 顶部那排 24 小时 / 7 天 / 30 天只改 [WatchReport.Range]：合并后的记录已经留在
 * [mergedRecords] 里，换档就地重算一遍（纯内存、毫秒级），**不重新拉历史**。
 * 选择会落盘，下次进来还是那一档。
 *
 * <h3>为什么 UP 昵称要单独补</h3>
 * 本地记录里只有作者 mid（播放器拿得到 mid，拿不到昵称），昵称从历史补档的
 * `author_name` 建一张 mid→昵称的表来填；填不到的显示「UP &lt;mid&gt;」，
 * 宁可难看也不联网查一次用户主页。
 */
class WatchReportActivity : BaseActivity() {

    /** 防重复请求：连点重试时不要叠两份统计。 */
    private var loading: Boolean = false

    /** 合并后的记录（本地 + 补档）；换区间只重算它，不重新联网。 */
    private var mergedRecords: List<WatchRecord> = emptyList()

    /** mid → 昵称，来自历史补档。 */
    private var upNames: Map<Long, String> = emptyMap()

    /** 推荐画像（纯本地）。 */
    private var upScores: Map<Long, Double> = emptyMap()
    private var negativeCount: Int = 0

    /** 当前区间。 */
    private var currentRange: WatchReport.Range = WatchReport.Range.DEFAULT

    private var statusView: TextView? = null
    private var rangeBar: View? = null
    private var rangeItems: List<TextView> = emptyList()
    private var totalsCard: View? = null
    private var durationView: TextView? = null
    private var countView: TextView? = null
    private var hourTitle: View? = null
    private var hourChart: LinearLayout? = null
    private var hourAxis: View? = null
    private var qualityTitle: View? = null
    private var qualityText: TextView? = null
    private var sourceText: TextView? = null
    private var upTitle: View? = null
    private var upList: LinearLayout? = null
    private var profileTitle: View? = null
    private var profileList: LinearLayout? = null
    private var definitionView: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_watch_report)
        setPageName(getString(R.string.pagename_watch_report))
        // 从「我的」进来，左上角应当是返回上一页而不是展开主菜单
        setTopbarExit()

        statusView = findViewById(R.id.watch_status)
        totalsCard = findViewById(R.id.watch_totals_card)
        durationView = findViewById(R.id.watch_duration)
        countView = findViewById(R.id.watch_count)
        hourTitle = findViewById(R.id.watch_hour_title)
        hourChart = findViewById(R.id.watch_hour_chart)
        hourAxis = findViewById(R.id.watch_hour_axis)
        qualityTitle = findViewById(R.id.watch_quality_title)
        qualityText = findViewById(R.id.watch_quality_text)
        sourceText = findViewById(R.id.watch_source_text)
        upTitle = findViewById(R.id.watch_up_title)
        upList = findViewById(R.id.watch_up_list)
        profileTitle = findViewById(R.id.watch_profile_title)
        profileList = findViewById(R.id.watch_profile_list)
        definitionView = findViewById(R.id.watch_definition)

        setupRangeBar()
        currentRange = WatchReport.Range.of(SharedPreferencesUtil.getString(KEY_RANGE, null))
        load()
    }

    /**
     * 三档区间条：玻璃轨道 + 三格，按 [SegmentedBarStyle] 的统一做法刷选中态。
     *
     * 注意顺序：`applyTrack` 要在三格都已在父容器里之后再调（它按父容器宽度画轨道）；
     * `installDrag` 让整条可以按住横扫切档，和筛选条 / 排序条同一套手感。
     */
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

    /** 按 [currentRange] 刷三格的选中态。 */
    private fun refreshRangeItems() {
        rangeItems.forEachIndexed { index, item ->
            SegmentedBarStyle.applyItem(item, RANGE_ORDER[index] == currentRange)
        }
    }

    /** 换区间：落盘 + 刷选中态 + 就地重算（不联网）。 */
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
            // 本地记录永远读得到（读盘失败时 store 自己会退回空列表）
            val local = try {
                WatchLogStore.records()
            } catch (e: Exception) {
                Logu.w("观看报告", "读取本地观看记录失败：" + e.message)
                emptyList()
            }

            // 历史补档是「锦上添花」：失败就只用本地那份，不把整页判死
            var backfill: WatchHistoryApi.Backfill? = null
            var historyError: Exception? = null
            try {
                backfill = WatchHistoryApi.fetch()
            } catch (e: Exception) {
                historyError = e
                Logu.w("观看报告", "拉取观看历史失败：" + e.message)
            }

            // 推荐画像同样是纯本地读取
            val scores = try {
                RecommendTasteStore.snapshot()?.upScores ?: emptyMap()
            } catch (e: Exception) {
                emptyMap()
            }
            val negative = try {
                RecommendTasteStore.negative()
            } catch (e: Exception) {
                emptyMap()
            }

            CenterThreadPool.runOnUiThread {
                loading = false
                if (isDestroyed) return@runOnUiThread

                val history = backfill
                val historyRecords = history?.records ?: emptyList()
                if (local.isEmpty() && historyRecords.isEmpty()) {
                    // 两边都没有：历史拉失败时是可重试的失败态，否则是真的还没看过
                    val text = if (historyError != null) R.string.watch_report_fail else R.string.watch_report_empty
                    showStatus(getString(text), retry = true)
                    hideDetails()
                    return@runOnUiThread
                }

                val nowMs = System.currentTimeMillis()
                val offsetMs = TimeZone.getDefault().getOffset(nowMs).toLong()
                mergedRecords = WatchReport.merge(local, historyRecords, offsetMs)
                upNames = history?.upNames ?: emptyMap()
                upScores = scores
                negativeCount = negative.size
                // 有数据之后区间条才出现：空态时它没有可切换的东西，白占一行
                rangeBar?.visibility = View.VISIBLE
                renderRange()
            }
        }
    }

    /** 按 [currentRange] 重算并重画整页。 */
    private fun renderRange() {
        val nowMs = System.currentTimeMillis()
        val offsetMs = TimeZone.getDefault().getOffset(nowMs).toLong()
        val summary = WatchReport.summarize(mergedRecords, nowMs, offsetMs, currentRange)

        if (summary.isEmpty) {
            // 这一档里没有记录，但别的档可能有：保留区间条，让用户自己换一档
            showStatus(getString(R.string.watch_report_empty), retry = true)
            hideDetails()
            return
        }

        statusView?.visibility = View.GONE
        totalsCard?.visibility = View.VISIBLE
        durationView?.text = formatDuration(summary.seconds)
        countView?.text = getString(R.string.watch_report_count_value, summary.total)

        renderHourly(summary.hourly)
        renderQuality(summary)
        renderTopUps(summary.topUps)
        renderProfile()
        definitionView?.visibility = View.VISIBLE
    }

    /**
     * 24 根柱条。用代码建而不是 24 个 `<View>` 写进布局：
     * 高度要按当次数据算，写死在布局里反而要逐个 findViewById 再改。
     */
    private fun renderHourly(hourly: List<Int>) {
        val container = hourChart ?: return
        container.removeAllViews()
        val max = hourly.maxOrNull() ?: 0
        if (max <= 0) {
            hourTitle?.visibility = View.GONE
            container.visibility = View.GONE
            hourAxis?.visibility = View.GONE
            return
        }
        hourTitle?.visibility = View.VISIBLE
        container.visibility = View.VISIBLE
        hourAxis?.visibility = View.VISIBLE

        val maxHeight = ToolsUtil.dp2px(44f)
        val minHeight = ToolsUtil.dp2px(2f)
        val gap = ToolsUtil.dp2px(1f)
        for (count in hourly) {
            val bar = View(this)
            val height = if (count <= 0) minHeight else (maxHeight * count / max).coerceAtLeast(minHeight)
            val params = LinearLayout.LayoutParams(0, height, 1f)
            params.marginStart = gap
            params.marginEnd = gap
            bar.layoutParams = params
            // 没有观看的格子也要留一点淡影，否则看不出「这是一天 24 小时」
            bar.setBackgroundColor(if (count <= 0) 0x33888888 else ColorScheme.PRIMARY)
            container.addView(bar)
        }
    }

    private fun renderQuality(summary: WatchReport.Summary) {
        qualityTitle?.visibility = View.VISIBLE
        val text = qualityText ?: return
        text.visibility = View.VISIBLE
        text.text = if (summary.judgedCount <= 0) {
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

    /**
     * 推荐画像与区间无关（它是「X 式重排」在用的长期偏好），所以不吃 [currentRange]。
     */
    private fun renderProfile() {
        val container = profileList ?: return
        container.removeAllViews()
        profileTitle?.visibility = View.VISIBLE
        container.visibility = View.VISIBLE

        if (upScores.isEmpty()) {
            container.addView(buildRow(getString(R.string.watch_report_profile_empty)))
        } else {
            upScores.entries
                .sortedByDescending { it.value }
                .take(PROFILE_TOP_N)
                .forEach { entry ->
                    container.addView(
                        buildRow(
                            getString(
                                R.string.watch_report_profile_row,
                                nameOf(entry.key),
                                String.format(Locale.getDefault(), "%.1f", entry.value)
                            )
                        )
                    )
                }
        }
        if (negativeCount > 0) {
            container.addView(buildRow(getString(R.string.watch_report_profile_negative, negativeCount)))
        }
    }

    /** 昵称优先用历史补档里的 `author_name`，取不到就退回「UP <mid>」。 */
    private fun nameOf(upMid: Long): String {
        val name = upNames[upMid]
        return if (!name.isNullOrEmpty()) name else getString(R.string.watch_report_up_unknown, upMid)
    }

    /** 一行两段文字的小控件；只有一行字，不值得为它单开一个布局资源。 */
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

    /**
     * 秒数 → 人话。三档只挑一个：有小时就说「X 小时 Y 分」，否则「X 分」，再否则「X 秒」。
     * 文案全在 `watch_report_strings.xml` 里，这里只负责挑。
     */
    private fun formatDuration(seconds: Long): String {
        val parts = WatchReport.splitDuration(seconds)
        return when {
            parts.hours > 0 -> getString(R.string.watch_report_duration_hours, parts.hours, parts.minutes)
            parts.minutes > 0 -> getString(R.string.watch_report_duration_minutes, parts.minutes)
            else -> getString(R.string.watch_report_duration_seconds, parts.seconds)
        }
    }

    private fun hideDetails() {
        totalsCard?.visibility = View.GONE
        hourTitle?.visibility = View.GONE
        hourChart?.visibility = View.GONE
        hourAxis?.visibility = View.GONE
        qualityTitle?.visibility = View.GONE
        qualityText?.visibility = View.GONE
        sourceText?.visibility = View.GONE
        upTitle?.visibility = View.GONE
        upList?.visibility = View.GONE
        profileTitle?.visibility = View.GONE
        profileList?.visibility = View.GONE
        definitionView?.visibility = View.GONE
    }

    /** 显示状态文字；retry = true 时点它重新统计一次。 */
    private fun showStatus(text: String, retry: Boolean) {
        val view = statusView ?: return
        view.visibility = View.VISIBLE
        view.text = text
        view.isClickable = retry
        view.setOnClickListener(if (retry) View.OnClickListener { load() } else null)
    }

    companion object {
        /** 画像里最多列几个 UP（再多手表上就滚不完了）。 */
        private const val PROFILE_TOP_N = 5

        /** 区间选择的存储键；值存枚举名而不是序号（插入新档位时序号会错位）。 */
        private const val KEY_RANGE = "watch_report_range"

        /** 三格的顺序必须与布局里 `watch_range_24h / 7d / 30d` 的摆放顺序一致。 */
        private val RANGE_ORDER = listOf(
            WatchReport.Range.LAST_24_HOURS,
            WatchReport.Range.LAST_7_DAYS,
            WatchReport.Range.LAST_30_DAYS
        )
    }
}
