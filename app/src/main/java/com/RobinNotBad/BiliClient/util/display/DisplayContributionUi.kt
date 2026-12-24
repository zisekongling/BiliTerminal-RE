package com.RobinNotBad.BiliClient.util.display

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.View
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.SafeToast
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.view.MultiSelectItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 屏幕数据贡献的**界面层**：授权说明、贡献入口、查看即将上传的数据、上次贡献状态、适配效果反馈。
 *
 * 三条铁律（与 [DisplayContribution] 一致）：
 * 1. **授权闸**：没同意过说明就一行数据都不入队；「查看即将上传的数据」只给用户看，不上传。
 * 2. **不阻塞**：入队与上传都在 [com.RobinNotBad.BiliClient.util.CenterThreadPool] 里，界面只弹提示。
 * 3. **不碰本地校准**：这里任何一步失败都不影响校准结果。
 *
 * 弹窗一律用 [TerminalDialog]（项目唯一的弹窗出口）；提示一律用 [SafeToast]。
 */
object DisplayContributionUi {

    private const val TAG = "display-contrib-ui"

    private const val ACT_ENABLE = 0
    private const val ACT_PREVIEW = 1
    private const val ACT_UPLOAD = 2
    private const val ACT_FEEDBACK = 3
    private const val ACT_REVOKE = 4

    private val TIME = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)

    /** 取页面的根视图给 [DisplayInsets] 读系统栏；拿不到就传 null（退化成资源值）。 */
    private fun rootOf(context: Context): View? = try {
        (context as? Activity)?.window?.decorView
    } catch (t: Throwable) {
        null
    }

    // ==================== 授权 ====================

    /**
     * 首次贡献前弹**独立授权说明**：说明收集什么、不收集什么、怎么撤回。
     *
     * 已同意过就直接放行。[onDeclined] 覆盖「点不同意」与「点空白处/返回键关掉」两条路——
     * 开关行靠它把开关拨回去（弹窗按钮是先 dismiss 再回调，只有 `setOnCancelListener` 能接住取消）。
     */
    fun ensureConsent(context: Context, onGranted: () -> Unit, onDeclined: () -> Unit = {}) {
        if (DisplayContributionPrefs.consented()) {
            onGranted()
            return
        }
        val dialog = TerminalDialog.choice(
            context,
            title = context.getString(R.string.display_contrib_consent_title),
            message = context.getString(R.string.display_contrib_consent_message),
            primaryText = context.getString(R.string.display_contrib_consent_accept),
            secondaryText = context.getString(R.string.display_contrib_consent_decline),
            onPrimary = {
                DisplayContributionPrefs.acceptConsent()
                if (!DisplayContributionPrefs.consented()) {
                    // 偏好写不进去就当没同意：宁可不贡献，也不要在没记下同意的情况下上传
                    SafeToast.show(context.getString(R.string.display_contrib_consent_failed))
                    onDeclined()
                    return@choice
                }
                DisplayContributionPrefs.setEnabled(true)
                onGranted()
            },
            onSecondary = { onDeclined() }
        )
        try {
            dialog.setOnCancelListener { onDeclined() }
        } catch (t: Throwable) {
            // 挂不上取消监听就算了：还有「不同意」按钮这条路
        }
        // 工厂方法只 create 不 show：不接这一句弹窗根本不会出现
        dialog.show()
    }

    /** 撤回授权：关开关、清同意记录、**清空待上传队列**。 */
    fun revoke(context: Context) {
        val removed = DisplayContribution.revoke(context)
        SafeToast.show(context.getString(R.string.display_contrib_revoked, removed))
    }

    /**
     * 同意过但开关是关的：问一句再开，不替用户默默打开。
     *
     * [onCancelled] 覆盖「不开」与「点空白处/返回键关掉」两条路——调用方（比如校准完成页）
     * 有必须执行的收尾（刷新设置页），不能因为用户在这一步放弃就永远不跑。
     */
    private fun ensureEnabled(context: Context, onReady: () -> Unit, onCancelled: () -> Unit = {}) {
        if (DisplayContribution.isEnabled()) {
            onReady()
            return
        }
        val dialog = TerminalDialog.choice(
            context,
            title = context.getString(R.string.display_contrib_title),
            message = context.getString(R.string.display_contrib_enable_ask),
            primaryText = context.getString(R.string.display_contrib_enable),
            secondaryText = context.getString(R.string.display_contrib_close),
            onPrimary = {
                DisplayContributionPrefs.setEnabled(true)
                onReady()
            },
            onSecondary = { onCancelled() }
        )
        try {
            dialog.setOnCancelListener { onCancelled() }
        } catch (t: Throwable) {
            // 挂不上取消监听就算了：还有「不开」按钮这条路
        }
        dialog.show()
    }

    // ==================== 入口 ====================

    /** 贡献入口：状态 + 查看即将上传的数据 / 立即上传 / 适配效果反馈 / 撤回授权。 */
    fun openEntry(context: Context) {
        if (!DisplayContributionPrefs.consented()) {
            ensureConsent(context, onGranted = { openEntry(context) })
            return
        }
        val enabled = DisplayContribution.isEnabled()
        val labels = ArrayList<String>()
        val actions = ArrayList<Int>()
        if (!enabled) {
            labels.add(context.getString(R.string.display_contrib_enable))
            actions.add(ACT_ENABLE)
        }
        labels.add(context.getString(R.string.display_contrib_preview))
        actions.add(ACT_PREVIEW)
        if (enabled) {
            labels.add(context.getString(R.string.display_contrib_upload_now))
            actions.add(ACT_UPLOAD)
        }
        labels.add(context.getString(R.string.display_contrib_feedback))
        actions.add(ACT_FEEDBACK)
        labels.add(context.getString(R.string.display_contrib_revoke))
        actions.add(ACT_REVOKE)
        TerminalDialog.actionList(
            context,
            title = context.getString(R.string.display_contrib_title),
            message = statusDetail(context),
            items = labels,
            danger = setOf(labels.size - 1)
        ) { index ->
            when (actions[index]) {
                ACT_ENABLE -> {
                    DisplayContributionPrefs.setEnabled(true)
                    SafeToast.show(context.getString(R.string.display_contrib_enabled_yes))
                }
                ACT_PREVIEW -> showPreview(context)
                ACT_UPLOAD -> uploadNow(context)
                ACT_FEEDBACK -> showFeedback(context)
                ACT_REVOKE -> revoke(context)
            }
        }.show()
    }

    /** 「查看即将上传的数据」：把**将要上传的那串 JSON 原文**整段给用户看，可滚动、可复制。 */
    fun showPreview(context: Context) {
        val preview = try {
            DisplayContribution.previewSample(context, rootOf(context))
        } catch (t: Throwable) {
            DisplayContribution.PreviewResult(null, "预览出错：" + t.javaClass.simpleName, null)
        }
        val text = preview.text
        if (text == null) {
            TerminalDialog.confirm(
                context,
                title = context.getString(R.string.display_contrib_preview_title),
                message = context.getString(R.string.display_contrib_preview_none, preview.reason ?: ""),
                confirmText = context.getString(R.string.display_contrib_close),
                cancelText = "",
                confirmIsDanger = false
            ) { }.show()
            return
        }
        val head = if (preview.validation?.ok == false) {
            context.getString(R.string.display_contrib_preview_invalid, preview.reason ?: "")
        } else {
            context.getString(R.string.display_contrib_preview_ok)
        }
        TerminalDialog.choice(
            context,
            title = context.getString(R.string.display_contrib_preview_title),
            message = head + "\n\n" + text,
            primaryText = context.getString(R.string.display_contrib_preview_copy),
            secondaryText = context.getString(R.string.display_contrib_close),
            onPrimary = { copyToClipboard(context, text) },
            onSecondary = { }
        ).show()
    }

    /** 「上次贡献状态」：成功 / 失败 / 待重试 / 被限流 / 被拒（带 code 与时间），失败可手动重试。 */
    fun showStatus(context: Context) {
        TerminalDialog.confirm(
            context,
            title = context.getString(R.string.display_contrib_status_title),
            message = statusDetail(context),
            confirmText = context.getString(R.string.display_contrib_retry_now),
            cancelText = context.getString(R.string.display_contrib_close),
            confirmIsDanger = false
        ) { uploadNow(context) }.show()
    }

    /** 校准保存成功后问一句要不要贡献这次的数据；[onDone] 在整条流程走完后调用一次。 */
    fun offerAfterCalibration(context: Context, onDone: () -> Unit = {}) {
        var finished = false
        val finish = {
            if (!finished) {
                finished = true
                try {
                    onDone()
                } catch (t: Throwable) {
                    // 收尾（刷新设置页）失败不影响已经存好的校准
                }
            }
        }
        val dialog = TerminalDialog.choice(
            context,
            title = context.getString(R.string.display_contrib_saved_title),
            message = context.getString(R.string.display_contrib_saved_message),
            primaryText = context.getString(R.string.display_contrib_saved_primary),
            secondaryText = context.getString(R.string.display_contrib_saved_secondary),
            onPrimary = {
                ensureConsent(
                    context,
                    onGranted = {
                        // 这一步用户可能放弃（不开 / 关掉弹窗），但校准已经存好了，
                        // 收尾必须照跑，所以两条路都要接到 finish()。
                        ensureEnabled(
                            context,
                            onReady = {
                                contributeNow(context)
                                finish()
                            },
                            onCancelled = { finish() }
                        )
                    },
                    onDeclined = { finish() }
                )
            },
            onSecondary = { finish() }
        )
        try {
            dialog.setOnCancelListener { finish() }
        } catch (t: Throwable) {
            // 同上：挂不上就靠两个按钮收尾
        }
        dialog.show()
    }

    // ==================== 适配效果反馈 ====================

    /** 适配效果反馈：页面 → 问题类型（可多选）→ 评分 → ≤200 字备注，走契约 §2。 */
    fun showFeedback(context: Context) {
        if (!DisplayContributionPrefs.consented()) {
            ensureConsent(context, onGranted = { showFeedback(context) })
            return
        }
        // 反馈也要走同一个闸：没开开关就不入队（入队函数自己也会再挡一次，这里只是把话说在前面）
        // 注意用命名参数：尾随 lambda 会绑到最后一个形参（onCancelled），那就不是我们要的 onReady 了。
        ensureEnabled(context, onReady = { askPage(context) })
    }

    private fun askPage(context: Context) {
        val pages = DisplaySamplePayload.PAGES
        TerminalDialog.singleChoice(
            context,
            title = context.getString(R.string.display_contrib_feedback_title) + " · " +
                context.getString(R.string.display_contrib_feedback_page),
            items = pages.map { pageLabel(context, it) },
            checked = 0
        ) { sheet, index ->
            sheet.dialog.dismiss()
            askIssues(context, pages[index])
        }.show()
    }

    private fun askIssues(context: Context, page: String) {
        val issues = DisplaySamplePayload.ISSUES
        TerminalDialog.multiChoice(
            context,
            title = context.getString(R.string.display_contrib_feedback_issues),
            items = issues.map { MultiSelectItem(issueLabel(context, it), tag = it) },
            confirmText = context.getString(R.string.display_contrib_feedback_next),
            cancelText = context.getString(R.string.display_contrib_close),
            onEmptyConfirm = { SafeToast.show(context.getString(R.string.display_contrib_feedback_need_issue)) },
            onConfirm = { picked ->
                val chosen = picked.mapNotNull { it.tag as? String }
                if (chosen.isEmpty()) {
                    SafeToast.show(context.getString(R.string.display_contrib_feedback_need_issue))
                    return@multiChoice
                }
                askRating(context, page, chosen)
            }
        ).show()
    }

    private fun askRating(context: Context, page: String, issues: List<String>) {
        val labels = (0..5).map { ratingLabel(context, it) }
        TerminalDialog.singleChoice(
            context,
            title = context.getString(R.string.display_contrib_feedback_rating),
            items = labels,
            checked = 3
        ) { sheet, index ->
            sheet.dialog.dismiss()
            askComment(context, page, issues, index)
        }.show()
    }

    private fun askComment(context: Context, page: String, issues: List<String>, rating: Int) {
        TerminalDialog.input(
            context,
            title = context.getString(R.string.display_contrib_feedback_comment),
            hint = context.getString(R.string.display_contrib_feedback_comment_hint),
            maxLength = DisplaySamplePayload.MAX_COMMENT_CHARS,
            allowEmpty = true,
            confirmText = context.getString(R.string.display_contrib_feedback_submit)
        ) { text ->
            val result = try {
                DisplayContribution.enqueueFeedback(context, page, issues, rating, text)
            } catch (t: Throwable) {
                DisplayContribution.EnqueueResult(false, false, "反馈入队出错：" + t.javaClass.simpleName)
            }
            SafeToast.show(result.message)
            if (result.ok) DisplayContribution.uploadNow(context, ignoreBackoff = true)
        }.show()
    }

    // ==================== 动作 ====================

    /** 采一份样本入队并立刻在后台上传一轮。 */
    private fun contributeNow(context: Context) {
        val result = try {
            DisplayContribution.enqueueSample(context, rootOf(context))
        } catch (t: Throwable) {
            DisplayContribution.EnqueueResult(false, false, "入队出错：" + t.javaClass.simpleName)
        }
        SafeToast.show(result.message)
        if (result.ok) DisplayContribution.uploadNow(context, ignoreBackoff = true)
    }

    private fun uploadNow(context: Context) {
        DisplayContribution.uploadNow(context, ignoreBackoff = true)
        SafeToast.show(context.getString(R.string.display_contrib_upload_started))
    }

    /** 「立即重试」：忽略退避立刻在后台补传一轮（设置页与状态弹窗共用）。 */
    fun retryNow(context: Context) = uploadNow(context)

    private fun copyToClipboard(context: Context, text: String) {
        try {
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            if (manager == null) {
                SafeToast.show(context.getString(R.string.display_contrib_copy_failed))
                return
            }
            manager.setPrimaryClip(ClipData.newPlainText("display-sample", text))
            SafeToast.show(context.getString(R.string.display_contrib_copied))
        } catch (t: Throwable) {
            SafeToast.show(context.getString(R.string.display_contrib_copy_failed))
        }
    }

    // ==================== 文案 ====================

    /** 一行状态（设置页那行的描述用）。 */
    fun statusLine(context: Context): String {
        val enabled = context.getString(
            if (DisplayContribution.isEnabled()) R.string.display_contrib_enabled_yes
            else R.string.display_contrib_enabled_no
        )
        val status = DisplayContributionPrefs.status()
        val last = if (status == null) {
            context.getString(R.string.display_contrib_status_none)
        } else {
            stateLabel(context, status.state) + " · " + timeOf(status.at)
        }
        return context.getString(
            R.string.display_contrib_status_line_short,
            enabled,
            DisplayContribution.pendingCount(context),
            last
        )
    }

    /** 多行状态（弹窗正文用）。 */
    fun statusDetail(context: Context): String {
        val sb = StringBuilder()
        val status = DisplayContributionPrefs.status()
        if (status == null) {
            sb.append(context.getString(R.string.display_contrib_status_none))
        } else {
            sb.append(
                context.getString(
                    R.string.display_contrib_status_line,
                    stateLabel(context, status.state),
                    timeOf(status.at),
                    status.message,
                    status.code
                )
            )
        }
        sb.append('\n').append(
            context.getString(R.string.display_contrib_status_pending, DisplayContribution.pendingCount(context))
        )
        sb.append('\n').append(
            context.getString(
                R.string.display_contrib_status_consent,
                context.getString(
                    if (DisplayContribution.isEnabled()) R.string.display_contrib_enabled_yes
                    else R.string.display_contrib_enabled_no
                )
            )
        )
        return sb.toString()
    }

    private fun timeOf(at: Long): String = try {
        if (at <= 0L) "-" else TIME.format(Date(at))
    } catch (t: Throwable) {
        "-"
    }

    private fun stateLabel(context: Context, state: String): String = context.getString(
        when (state) {
            DisplayContributionStatus.STATE_QUEUED -> R.string.display_contrib_state_queued
            DisplayContributionStatus.STATE_SUCCESS -> R.string.display_contrib_state_success
            DisplayContributionStatus.STATE_FAILED -> R.string.display_contrib_state_failed
            DisplayContributionStatus.STATE_RATE_LIMITED -> R.string.display_contrib_state_rate_limited
            DisplayContributionStatus.STATE_REJECTED -> R.string.display_contrib_state_rejected
            DisplayContributionStatus.STATE_DISCARDED -> R.string.display_contrib_state_discarded
            else -> R.string.display_contrib_state_idle
        }
    )

    private fun pageLabel(context: Context, page: String): String = context.getString(
        when (page) {
            DisplaySamplePayload.PAGE_PLAYER -> R.string.display_contrib_page_player
            DisplaySamplePayload.PAGE_SHORTVIDEO -> R.string.display_contrib_page_shortvideo
            DisplaySamplePayload.PAGE_REPLY -> R.string.display_contrib_page_reply
            DisplaySamplePayload.PAGE_LIST -> R.string.display_contrib_page_list
            DisplaySamplePayload.PAGE_DIALOG -> R.string.display_contrib_page_dialog
            DisplaySamplePayload.PAGE_SETTINGS -> R.string.display_contrib_page_settings
            DisplaySamplePayload.PAGE_DISGUISE -> R.string.display_contrib_page_disguise
            else -> R.string.display_contrib_page_other
        }
    )

    private fun issueLabel(context: Context, issue: String): String = context.getString(
        when (issue) {
            DisplaySamplePayload.ISSUE_CLIPPED -> R.string.display_contrib_issue_clipped
            DisplaySamplePayload.ISSUE_UNCLICKABLE -> R.string.display_contrib_issue_unclickable
            DisplaySamplePayload.ISSUE_OVER_WHITESPACE -> R.string.display_contrib_issue_over_whitespace
            DisplaySamplePayload.ISSUE_MISALIGNED -> R.string.display_contrib_issue_misaligned
            DisplaySamplePayload.ISSUE_TEXT_TOO_SMALL -> R.string.display_contrib_issue_text_too_small
            else -> R.string.display_contrib_issue_other
        }
    )

    private fun ratingLabel(context: Context, rating: Int): String = context.getString(
        when (rating) {
            0 -> R.string.display_contrib_rating_0
            1 -> R.string.display_contrib_rating_1
            2 -> R.string.display_contrib_rating_2
            3 -> R.string.display_contrib_rating_3
            4 -> R.string.display_contrib_rating_4
            else -> R.string.display_contrib_rating_5
        }
    )
}
