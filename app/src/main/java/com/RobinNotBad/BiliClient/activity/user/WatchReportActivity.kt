package com.RobinNotBad.BiliClient.activity.user

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.recommend.RecommendTasteStore
import com.RobinNotBad.BiliClient.util.watch.WatchReport
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 「观看报告」（26.12.06 新增，26.12.12 按「报告」体例重做）。
 *
 * <h3>为什么重做</h3>
 * 旧版拆成「观看时长 / 观看时段」两页，时长页又是一列 12sp 的纯文字行：在 300×300 的手表上
 * 既看不出重点，也得靠翻页把「看了多久」和「什么时候看」自己拼起来。重做后是**一页**报告：
 *
 * 1. 头条 —— 这一档看了多久、比紧挨着的上一档多还是少，再跟三格小指标（条数 / 条均 / 活跃）；
 * 2. 观看节奏 —— 一列柱条（24 小时档 24 根、天档 7/30 根），标出高峰时段与占比；
 * 3. 这一档 —— 高峰 / 完播率 / 秒退 / 连续观看 四个指标块，加「看得最久的一条」和番剧/投稿构成；
 * 4. 最常看的 UP、最近在看、推荐画像（长期口径）。
 *
 * 逐格的确切数字仍在 [WatchTimeActivity]（从节奏图下面的「逐格明细 →」进去）：
 * 柱图负责「形状」，列表负责「数字」，两页各司其职，不再让一张图同时承担两件事。
 *
 * <h3>指标从哪来</h3>
 * 全部由 [WatchReport.summarize] 一趟算完（纯函数、有单测），本页只负责排版与文案：
 * 不在这里做任何统计，换档也只重算内存里的那批记录。
 */
class WatchReportActivity : WatchReportBaseActivity() {

    override val contentLayoutRes: Int get() = R.layout.activity_watch_report
    override val pageTitleRes: Int get() = R.string.pagename_watch_report

    private var heroCard: View? = null
    private var heroRange: TextView? = null
    private var heroDuration: TextView? = null
    private var heroTrend: TextView? = null
    private var heroCount: TextView? = null
    private var heroAverage: TextView? = null
    private var heroActive: TextView? = null
    private var heroActiveLabel: TextView? = null

    private var usageCard: View? = null
    private var usageValue: TextView? = null
    private var usageVideo: TextView? = null
    private var usageDaily: TextView? = null

    private var rhythmCard: View? = null
    private var rhythmUnit: TextView? = null
    private var rhythmBars: LinearLayout? = null
    private var rhythmAxisStart: TextView? = null
    private var rhythmAxisMid: TextView? = null
    private var rhythmAxisEnd: TextView? = null
    private var rhythmPeak: TextView? = null
    private var openTime: View? = null

    private var insightCard: View? = null
    private var tilePeak: TextView? = null
    private var tilePeakSub: TextView? = null
    private var tileFinish: TextView? = null
    private var tileFinishSub: TextView? = null
    private var tileQuit: TextView? = null
    private var tileQuitSub: TextView? = null
    private var tileStreak: TextView? = null
    private var tileStreakSub: TextView? = null
    private var longestValue: TextView? = null
    private var sourceBar: LinearLayout? = null
    private var sourceLegend: TextView? = null

    private var upCard: View? = null
    private var upList: LinearLayout? = null
    private var recentCard: View? = null
    private var recentList: LinearLayout? = null
    private var profileCard: View? = null
    private var profileList: LinearLayout? = null
    private var definitionView: View? = null

    override fun onContentChanged() {
        super.onContentChanged()
        heroCard = findViewById(R.id.watch_hero_card)
        heroRange = findViewById(R.id.watch_hero_range)
        heroDuration = findViewById(R.id.watch_hero_duration)
        heroTrend = findViewById(R.id.watch_hero_trend)
        heroCount = findViewById(R.id.watch_hero_count)
        heroAverage = findViewById(R.id.watch_hero_average)
        heroActive = findViewById(R.id.watch_hero_active)
        heroActiveLabel = findViewById(R.id.watch_hero_active_label)

        usageCard = findViewById(R.id.watch_usage_card)
        usageValue = findViewById(R.id.watch_usage_value)
        usageVideo = findViewById(R.id.watch_usage_video)
        usageDaily = findViewById(R.id.watch_usage_daily)

        rhythmCard = findViewById(R.id.watch_rhythm_card)
        rhythmUnit = findViewById(R.id.watch_rhythm_unit)
        rhythmBars = findViewById(R.id.watch_rhythm_bars)
        rhythmAxisStart = findViewById(R.id.watch_rhythm_axis_start)
        rhythmAxisMid = findViewById(R.id.watch_rhythm_axis_mid)
        rhythmAxisEnd = findViewById(R.id.watch_rhythm_axis_end)
        rhythmPeak = findViewById(R.id.watch_rhythm_peak)
        openTime = findViewById(R.id.watch_open_time)
        openTime?.setOnClickListener {
            // REORDER_TO_FRONT：两页互相有这个入口，不这样写会一层层叠栈，返回要点很多次
            startActivity(
                Intent(this, WatchTimeActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            )
        }

        insightCard = findViewById(R.id.watch_insight_card)
        tilePeak = findViewById(R.id.watch_tile_peak)
        tilePeakSub = findViewById(R.id.watch_tile_peak_sub)
        tileFinish = findViewById(R.id.watch_tile_finish)
        tileFinishSub = findViewById(R.id.watch_tile_finish_sub)
        tileQuit = findViewById(R.id.watch_tile_quit)
        tileQuitSub = findViewById(R.id.watch_tile_quit_sub)
        tileStreak = findViewById(R.id.watch_tile_streak)
        tileStreakSub = findViewById(R.id.watch_tile_streak_sub)
        longestValue = findViewById(R.id.watch_longest_value)
        sourceBar = findViewById(R.id.watch_source_bar)
        sourceLegend = findViewById(R.id.watch_source_legend)

        upCard = findViewById(R.id.watch_up_card)
        upList = findViewById(R.id.watch_up_list)
        recentCard = findViewById(R.id.watch_recent_card)
        recentList = findViewById(R.id.watch_recent_list)
        profileCard = findViewById(R.id.watch_profile_card)
        profileList = findViewById(R.id.watch_profile_list)
        definitionView = findViewById(R.id.watch_definition)
    }

    override fun render(summary: WatchReport.Summary) {
        // 这一档没有观看记录、但有使用时长时（基类只在报告页会这么调），
        // 只画使用卡；观看相关的卡片全部收起，免得出现一堆「0 秒 / —」。
        val hasWatch = !summary.isEmpty
        if (hasWatch) {
            renderHero(summary)
            renderRhythm(summary)
            renderInsights(summary)
            renderTopUps(summary)
            renderRecent(summary)
            renderProfile()
        } else {
            hideWatchCards()
        }
        renderUsage()
        definitionView?.visibility = View.VISIBLE
    }

    /** 报告页在没有观看记录时也要画使用卡（逐格明细页不需要）。 */
    override fun showsUsageWithoutWatch(): Boolean = true

    // ==================== 用 App 的时间 ====================

    /**
     * 使用时长卡。
     *
     * 与观看时长的关系要写清楚：**使用时长包含看视频**，两者相减才是「刷动态 / 翻评论」的时间。
     * 但观看记录能靠历史补档补到本机没记过的日子，使用时长只从装上这一版开始记，所以
     * 会出现「观看时长 > 使用时长」——那时不写占比（会算出 >100%），改写成一句
     * 「刚开始统计」的说明，别让用户以为数字算错了。
     */
    private fun renderUsage() {
        val card = usageCard ?: return
        if (usage.isEmpty) {
            card.visibility = View.GONE
            return
        }
        card.visibility = View.VISIBLE
        usageValue?.text = formatDuration(usage.seconds)

        val watchSeconds = summary?.seconds ?: 0L
        usageVideo?.text = when {
            watchSeconds <= 0L -> getString(R.string.watch_usage_video_none)
            watchSeconds <= usage.seconds -> getString(
                R.string.watch_usage_video_share,
                formatDuration(watchSeconds),
                WatchReport.percentOf(watchSeconds, usage.seconds)
            )
            else -> getString(R.string.watch_usage_video_only, formatDuration(watchSeconds))
        }

        usageDaily?.text = when {
            // 观看补档跨到了统计开始之前：日均会被摊薄，这一档只说明情况
            watchSeconds > usage.seconds -> getString(R.string.watch_usage_partial)
            currentRange == WatchReport.Range.LAST_24_HOURS -> getString(
                R.string.watch_usage_daily_hours,
                formatDuration(usage.averagePerActiveDay),
                usage.activeHours
            )
            else -> getString(
                R.string.watch_usage_daily_days,
                formatDuration(usage.averagePerActiveDay),
                usage.activeDays
            )
        }
    }

    // ==================== 头条 ====================

    private fun renderHero(summary: WatchReport.Summary) {
        val range = currentRange
        val rangeText = getString(rangeTextRes(range))
        heroCard?.visibility = View.VISIBLE
        heroRange?.text = getString(R.string.watch_report_range_label, rangeText)
        heroDuration?.text = formatDuration(summary.seconds)
        heroCount?.text = getString(R.string.watch_report_count_value, summary.total)
        heroAverage?.text = formatDuration(summary.averageSeconds)

        // 活跃：24 小时档说「几个小时有看」，天档说「几天有看」——「1 天」在 24 小时档太没信息量
        if (range == WatchReport.Range.LAST_24_HOURS) {
            heroActiveLabel?.text = getString(R.string.watch_report_mini_active_hours)
            heroActive?.text = getString(R.string.watch_report_active_hours_value, summary.activeHours)
        } else {
            heroActiveLabel?.text = getString(R.string.watch_report_mini_active_days)
            heroActive?.text = getString(R.string.watch_report_active_days_value, summary.activeDays)
        }

        val trend = heroTrend ?: return
        trend.text = trendText(summary, rangeText)
        trend.setTextColor(
            if (summary.previousCount > 0 && summary.seconds > summary.previousSeconds) ColorScheme.SUCCESS
            else ColorScheme.TEXT_SECONDARY
        )
    }

    /**
     * 环比文案。
     *
     * 三个阈值都是有意为之：上一档一条都没有时说「还没有记录」，不硬算「多了 5 小时」；
     * 差值不到一分钟说「差不多」，避免「比前 7 天多看 12 秒」这种噪声。
     */
    private fun trendText(summary: WatchReport.Summary, rangeText: String): String {
        if (summary.previousCount <= 0) {
            return getString(R.string.watch_report_trend_new, rangeText)
        }
        val diff = summary.seconds - summary.previousSeconds
        return when {
            diff >= TREND_THRESHOLD_SECONDS -> getString(
                R.string.watch_report_trend_up, rangeText, formatDuration(diff)
            )
            diff <= -TREND_THRESHOLD_SECONDS -> getString(
                R.string.watch_report_trend_down, rangeText, formatDuration(-diff)
            )
            else -> getString(R.string.watch_report_trend_flat, rangeText)
        }
    }

    private fun rangeTextRes(range: WatchReport.Range): Int = when (range) {
        WatchReport.Range.LAST_24_HOURS -> R.string.watch_report_range_24h
        WatchReport.Range.LAST_7_DAYS -> R.string.watch_report_range_7d
        WatchReport.Range.LAST_30_DAYS -> R.string.watch_report_range_30d
    }

    // ==================== 观看节奏 ====================

    private fun renderRhythm(summary: WatchReport.Summary) {
        val range = currentRange
        rhythmCard?.visibility = View.VISIBLE
        rhythmUnit?.text = getString(
            if (range.bucketHours <= 1L) R.string.watch_report_rhythm_unit_hour
            else R.string.watch_report_rhythm_unit_day
        )

        renderBars(summary)

        // 轴标只给三个点：格子太多时逐个标在手表上必然糊成一片
        val days = range.bucketCount
        rhythmAxisStart?.text = if (range == WatchReport.Range.LAST_24_HOURS) {
            getString(R.string.watch_report_axis_hours_ago, 24)
        } else {
            getString(R.string.watch_report_axis_days_ago, days)
        }
        rhythmAxisMid?.text = if (range == WatchReport.Range.LAST_24_HOURS) {
            getString(R.string.watch_report_axis_hours_ago, 12)
        } else {
            getString(R.string.watch_report_axis_days_ago, days / 2)
        }
        rhythmAxisEnd?.text = getString(
            if (range == WatchReport.Range.LAST_24_HOURS) R.string.watch_report_axis_now
            else R.string.watch_report_axis_today
        )

        val peak = rhythmPeak ?: return
        if (summary.peakHour < 0) {
            peak.text = getString(R.string.watch_report_tile_none)
        } else {
            peak.text = getString(
                R.string.watch_report_rhythm_peak,
                hourRangeText(summary.peakHour),
                formatDuration(summary.peakHourSeconds),
                WatchReport.percentOf(summary.peakHourSeconds, summary.seconds)
            )
        }
    }

    /**
     * 画柱图。
     *
     * 每根柱子是一个竖 `LinearLayout`（weight=1 均分宽度、gravity=bottom）+ 一根按比例算高的
     * `View`：高度要按数据算，写死在布局里反而得逐个 findViewById 改。没数据的格子留 1.5dp
     * 的小墩子——30 天档没有基线时会看起来「图歪了」。
     */
    private fun renderBars(summary: WatchReport.Summary) {
        val container = rhythmBars ?: return
        container.removeAllViews()
        val buckets = summary.buckets
        if (buckets.isEmpty()) return

        val max = buckets.maxOfOrNull { it.seconds } ?: 0L
        val peakIndex = if (max <= 0L) -1 else buckets.indexOfFirst { it.seconds == max }
        val fullHeight = ToolsUtil.dp2px(BARS_HEIGHT_DP)
        val gap = maxOf(1, ToolsUtil.dp2px(BAR_GAP_DP))
        val stubHeight = maxOf(1, ToolsUtil.dp2px(BAR_STUB_DP))
        val radius = ToolsUtil.dp2px(BAR_RADIUS_DP).toFloat()

        buckets.forEachIndexed { index, bucket ->
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.BOTTOM
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setPadding(gap / 2, 0, gap / 2, 0)
            }
            val ratio = if (max <= 0L) 0f else bucket.seconds.toFloat() / max
            val height = if (bucket.seconds <= 0L) stubHeight
            else maxOf(stubHeight * 2, (fullHeight * ratio).toInt())
            val color = when {
                bucket.seconds <= 0L -> withAlpha(ColorScheme.TEXT_TERTIARY, EMPTY_ALPHA)
                index == peakIndex -> ColorScheme.PRIMARY
                else -> withAlpha(ColorScheme.PRIMARY, BAR_ALPHA)
            }
            column.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, height
                )
                background = GradientDrawable().apply {
                    cornerRadius = radius
                    setColor(color)
                }
            })
            container.addView(column)
        }
    }

    // ==================== 四个指标块 / 最久一条 / 内容构成 ====================

    private fun renderInsights(summary: WatchReport.Summary) {
        insightCard?.visibility = View.VISIBLE

        if (summary.peakHour >= 0) {
            tilePeak?.text = hourRangeText(summary.peakHour)
            tilePeakSub?.text = getString(
                R.string.watch_report_tile_peak_share,
                WatchReport.percentOf(summary.peakHourSeconds, summary.seconds)
            )
        } else {
            tilePeak?.text = getString(R.string.watch_report_tile_none)
            tilePeakSub?.text = ""
        }

        if (summary.finishPercent >= 0) {
            tileFinish?.text = getString(R.string.watch_report_percent_value, summary.finishPercent)
            tileFinishSub?.text = getString(
                R.string.watch_report_tile_finish_judged,
                summary.finishedJudgedCount,
                summary.judgedCount
            )
        } else {
            tileFinish?.text = getString(R.string.watch_report_tile_none)
            tileFinishSub?.text = getString(R.string.watch_report_tile_finish_none)
        }

        if (summary.judgedCount > 0) {
            tileQuit?.text = getString(R.string.watch_report_tile_quit_value, summary.quitCount)
            tileQuitSub?.text = getString(R.string.watch_report_tile_quit_sub)
        } else {
            tileQuit?.text = getString(R.string.watch_report_tile_none)
            tileQuitSub?.text = getString(R.string.watch_report_tile_quit_none)
        }

        if (summary.streakDays > 0) {
            tileStreak?.text = getString(R.string.watch_report_tile_streak_value, summary.streakDays)
            tileStreakSub?.text = getString(
                if (summary.watchedToday) R.string.watch_report_tile_streak_today
                else R.string.watch_report_tile_streak_yesterday
            )
        } else {
            tileStreak?.text = getString(R.string.watch_report_tile_none)
            tileStreakSub?.text = getString(R.string.watch_report_tile_streak_none)
        }

        val longest = summary.longest
        longestValue?.text = if (longest == null) {
            getString(R.string.watch_report_tile_none)
        } else {
            getString(
                R.string.watch_report_longest_value,
                longest.title,
                formatDuration(longest.seconds)
            )
        }
        longestValue?.ellipsize = TextUtils.TruncateAt.END

        renderSource(summary)
    }

    /** 内容构成：一条按条数分段的横条，番剧用实色、投稿用半透明——同一色系就不必再造两个颜色。 */
    private fun renderSource(summary: WatchReport.Summary) {
        val bar = sourceBar ?: return
        bar.removeAllViews()
        val pgc = summary.pgcCount
        val archive = summary.archiveCount
        if (pgc + archive <= 0 || summary.total <= 0) {
            bar.visibility = View.GONE
            sourceLegend?.visibility = View.GONE
            return
        }
        bar.visibility = View.VISIBLE
        sourceLegend?.visibility = View.VISIBLE
        val radius = ToolsUtil.dp2px(3f).toFloat()
        bar.addView(sourceSegment(pgc, ColorScheme.PRIMARY, radius))
        bar.addView(sourceSegment(archive, withAlpha(ColorScheme.PRIMARY, SEGMENT_ALPHA), radius))
        sourceLegend?.text = getString(
            R.string.watch_report_source_legend,
            pgc,
            archive,
            WatchReport.percentOf(pgc.toLong(), summary.total.toLong()),
            WatchReport.percentOf(archive.toLong(), summary.total.toLong())
        )
    }

    private fun sourceSegment(count: Int, color: Int, radius: Float): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, count.toFloat())
        background = GradientDrawable().apply {
            cornerRadius = radius
            setColor(color)
        }
    }

    // ==================== 最常看的 UP ====================

    private fun renderTopUps(summary: WatchReport.Summary) {
        val container = upList ?: return
        container.removeAllViews()
        val topUps = summary.topUps
        if (topUps.isEmpty()) {
            upCard?.visibility = View.GONE
            return
        }
        upCard?.visibility = View.VISIBLE
        val maxSeconds = topUps.maxOf { it.seconds }.coerceAtLeast(1L)

        topUps.forEachIndexed { index, stat ->
            val block = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                )
                val pad = ToolsUtil.dp2px(3f)
                setPadding(0, pad, 0, pad)
            }

            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            line.addView(TextView(this).apply {
                text = (index + 1).toString()
                textSize = 9f
                alpha = 0.6f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(ToolsUtil.dp2px(12f), LinearLayout.LayoutParams.WRAP_CONTENT)
            })
            line.addView(TextView(this).apply {
                text = nameOf(stat.upMid)
                textSize = 11f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            line.addView(TextView(this).apply {
                text = getString(R.string.watch_report_up_meta, stat.count, formatDuration(stat.seconds))
                textSize = 9f
                alpha = 0.75f
                maxLines = 1
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = ToolsUtil.dp2px(4f) }
            })
            block.addView(line)
            block.addView(proportionBar(stat.seconds, maxSeconds))
            container.addView(block)
        }
    }

    /** 2dp 的占比条：`weight` 撑满剩余宽度，左侧按比例，右侧留空。 */
    private fun proportionBar(value: Long, max: Long): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ToolsUtil.dp2px(2f)
            ).apply { topMargin = ToolsUtil.dp2px(2f) }
        }
        val ratio = if (max <= 0L || value <= 0L) 0f
        else (value.toFloat() / max).coerceIn(0.04f, 1f)
        row.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, ratio)
            background = GradientDrawable().apply {
                cornerRadius = ToolsUtil.dp2px(1f).toFloat()
                setColor(withAlpha(ColorScheme.PRIMARY, BAR_ALPHA))
            }
        })
        row.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f - ratio)
            background = GradientDrawable().apply {
                cornerRadius = ToolsUtil.dp2px(1f).toFloat()
                setColor(withAlpha(ColorScheme.TEXT_TERTIARY, EMPTY_ALPHA))
            }
        })
        return row
    }

    private fun nameOf(upMid: Long): String {
        val name = upNames[upMid]
        return if (!name.isNullOrEmpty()) name else getString(R.string.watch_report_up_unknown, upMid)
    }

    // ==================== 最近在看 ====================

    private fun renderRecent(summary: WatchReport.Summary) {
        val container = recentList ?: return
        container.removeAllViews()
        if (summary.recent.isEmpty()) {
            recentCard?.visibility = View.GONE
            return
        }
        recentCard?.visibility = View.VISIBLE
        val nowMs = System.currentTimeMillis()
        summary.recent.forEach { record ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val pad = ToolsUtil.dp2px(2.5f)
                setPadding(0, pad, 0, pad)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            row.addView(TextView(this).apply {
                text = record.title
                textSize = 10f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(this).apply {
                text = getString(
                    R.string.watch_report_recent_meta,
                    dayLabel(record.atMs, nowMs),
                    formatDuration(record.seconds)
                )
                textSize = 9f
                alpha = 0.7f
                maxLines = 1
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = ToolsUtil.dp2px(4f) }
            })
            container.addView(row)
        }
    }

    /** 这一条是哪天看的：今天 / 昨天 / MM-dd（时间部分在 10sp 的行里放不下）。 */
    private fun dayLabel(atMs: Long, nowMs: Long): String {
        val todayStart = startOfDay(nowMs)
        val dayStart = startOfDay(atMs)
        return when {
            dayStart >= todayStart -> getString(R.string.watch_report_recent_today)
            dayStart >= todayStart - 86_400_000L -> getString(R.string.watch_report_recent_yesterday)
            else -> SimpleDateFormat("MM-dd", Locale.getDefault()).apply {
                timeZone = TimeZone.getDefault()
            }.format(Date(atMs))
        }
    }

    private fun startOfDay(ms: Long): Long {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = ms
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    // ==================== 推荐画像（长期口径，与区间无关） ====================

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
        profileCard?.visibility = View.VISIBLE
        if (scores.isEmpty()) {
            container.addView(buildTextRow(getString(R.string.watch_report_profile_empty)))
        } else {
            scores.entries
                .sortedByDescending { it.value }
                .take(PROFILE_TOP_N)
                .forEach { entry ->
                    container.addView(
                        buildTextRow(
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
            container.addView(buildTextRow(getString(R.string.watch_report_profile_negative, negativeCount)))
        }
    }

    private fun buildTextRow(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 10f
        alpha = 0.9f
        val pad = ToolsUtil.dp2px(2f)
        setPadding(0, pad, 0, pad)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }

    // ==================== 状态 ====================

    override fun hideDetails() {
        hideWatchCards()
        usageCard?.visibility = View.GONE
        definitionView?.visibility = View.GONE
    }

    /** 收起所有「观看」相关卡片（使用卡与底部口径不在此列）。 */
    private fun hideWatchCards() {
        heroCard?.visibility = View.GONE
        rhythmCard?.visibility = View.GONE
        insightCard?.visibility = View.GONE
        upCard?.visibility = View.GONE
        recentCard?.visibility = View.GONE
        profileCard?.visibility = View.GONE
    }

    /** 「21–22 时」：格子覆盖 `h:00` 到 `h+1:00`，23 点档写「23–24 时」。 */
    private fun hourRangeText(hour: Int): String =
        getString(R.string.watch_report_tile_peak_hour_range, hour, hour + 1)

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)

    companion object {
        /** 柱图可用高度，必须与 `activity_watch_report.xml` 里 `watch_rhythm_bars` 的高度一致。 */
        private const val BARS_HEIGHT_DP = 52f

        /** 柱子之间的缝。30 格时柱子本身只有 7dp 左右，缝再大就全是空隙了。 */
        private const val BAR_GAP_DP = 0.8f

        /** 没数据的格子留多高的墩子（有基线，图才不会看起来是歪的）。 */
        private const val BAR_STUB_DP = 1.5f

        private const val BAR_RADIUS_DP = 1.5f

        /** 非高峰柱子的主色透明度：全不透明会分不清哪根是高峰。 */
        private const val BAR_ALPHA = 0x99

        /** 空柱 / 占比条底槽的透明度。 */
        private const val EMPTY_ALPHA = 0x33

        /** 内容构成里「投稿」那一段的透明度（番剧段用实色）。 */
        private const val SEGMENT_ALPHA = 0x59

        /** 环比至少差这么多秒才说「多/少了多少」，否则说「差不多」。 */
        private const val TREND_THRESHOLD_SECONDS = 60L

        private const val PROFILE_TOP_N = 5
    }
}
