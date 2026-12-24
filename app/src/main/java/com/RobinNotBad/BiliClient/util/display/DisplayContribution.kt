package com.RobinNotBad.BiliClient.util.display

import android.content.Context
import android.view.View
import com.RobinNotBad.BiliClient.BuildConfig
import com.RobinNotBad.BiliClient.api.TerminalApi
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import okhttp3.Response
import org.json.JSONObject
import java.io.File

/**
 * 屏幕数据贡献的门面：采集 → 本地自校验 → 入队 → 后台上传 → 记状态。
 *
 * 三条铁律：
 * 1. **授权闸**：[isEnabled]（同意过说明 **且** 开关开着）为假时，采集结果只给用户看、绝不入队、绝不上传。
 * 2. **不阻塞、不抛给 UI**：网络全在 [CenterThreadPool] 里；任何异常只写进「上次贡献状态」。
 * 3. **上传失败不影响本地校准**：这里一行都不碰校准的读写。
 *
 * 请求头自己组（[DisplayWire.buildHeaders]）：只有 `User-Agent` 与 `App-Info`，
 * **不带** Cookie / `X-Install-Id` / `X-Mid` / `Device-Info`——统计那套 header 一律不用。
 */
object DisplayContribution {

    private const val TAG = "display-contrib"

    /** 一轮最多上传几条（冷启动补传也按这个上限，别让启动期拖着一串请求）。 */
    const val MAX_UPLOAD_PER_ROUND = 3

    /** 入队结果。[duplicate] 为真表示同一份内容已经在队列里。 */
    data class EnqueueResult(val ok: Boolean, val duplicate: Boolean, val message: String)

    /** 「查看即将上传的数据」的结果：[text] 是**将要上传的那串 JSON 原文**。 */
    data class PreviewResult(val text: String?, val reason: String?, val validation: Validation?)

    fun isEnabled(): Boolean = DisplayContributionPrefs.isEnabled()

    fun pendingCount(context: Context): Int = try {
        DisplaySampleQueue.pendingCount(DisplaySampleQueue.dirOf(context.filesDir))
    } catch (t: Throwable) {
        0
    }

    // ==================== 采集 / 预览 ====================

    /** 采一份样本并生成**将要上传的 JSON 原文**（不入队、不上传）。 */
    fun previewSample(context: Context, rootView: View? = null): PreviewResult {
        val collected = DisplayCollector.collect(context, DisplayContributionPrefs.includeModel(), rootView)
        val input = collected.input ?: return PreviewResult(null, collected.reason ?: "采集失败", null)
        val text = DisplaySamplePayload.buildSampleText(input)
        val validation = DisplaySamplePayload.validateSampleText(text)
        return PreviewResult(text, if (validation.ok) null else validation.reason, validation)
    }

    // ==================== 入队 ====================

    /** 把当前屏幕状态采成一条样本入队。没过授权闸 / 本地自校验不过 / 体积超限都不入队。 */
    fun enqueueSample(context: Context, rootView: View? = null): EnqueueResult {
        if (!isEnabled()) return EnqueueResult(false, false, "还没有同意屏幕数据贡献")
        val collected = DisplayCollector.collect(context, DisplayContributionPrefs.includeModel(), rootView)
        val input = collected.input ?: return EnqueueResult(false, false, collected.reason ?: "采集失败")
        val text = DisplaySamplePayload.buildSampleText(input)
        val validation = DisplaySamplePayload.validateSampleText(text)
        if (!validation.ok) return EnqueueResult(false, false, "数据未通过本地自校验，不会上传：" + validation.reason)
        val saved = DisplaySampleQueue.save(
            DisplaySampleQueue.dirOf(context.filesDir),
            DisplaySampleQueue.KIND_SAMPLE,
            DisplaySamplePayload.contentKey(input),
            text
        )
        return finishEnqueue(saved, DisplaySampleQueue.KIND_SAMPLE, "屏幕数据")
    }

    /**
     * 把一条适配效果反馈入队。
     *
     * 刻意**不带** `sampleId`：关联到具体样本会让反馈变成可追溯到某次采集的记录，这里不需要。
     */
    fun enqueueFeedback(
        context: Context,
        page: String,
        issues: List<String>,
        rating: Int,
        comment: String
    ): EnqueueResult {
        if (!isEnabled()) return EnqueueResult(false, false, "还没有同意屏幕数据贡献")
        val input = FeedbackInput(
            client = DisplayCollector.clientInfo(),
            device = DisplayCollector.deviceInfo(context, DisplayContributionPrefs.includeModel()),
            page = page,
            issues = issues,
            rating = rating,
            comment = comment
        )
        val text = DisplaySamplePayload.buildFeedbackText(input)
        val validation = DisplaySamplePayload.validateFeedbackText(text)
        if (!validation.ok) return EnqueueResult(false, false, "反馈未通过本地自校验，不会上传：" + validation.reason)
        val saved = DisplaySampleQueue.save(
            DisplaySampleQueue.dirOf(context.filesDir),
            DisplaySampleQueue.KIND_FEEDBACK,
            DisplaySamplePayload.feedbackKey(input),
            text
        )
        return finishEnqueue(saved, DisplaySampleQueue.KIND_FEEDBACK, "反馈")
    }

    private fun finishEnqueue(
        saved: DisplaySampleQueue.SaveResult,
        kind: String,
        label: String
    ): EnqueueResult {
        if (saved.duplicate) return EnqueueResult(true, true, "这份${label}已经在待上传队列里了，不重复入队")
        if (saved.file == null) return EnqueueResult(false, false, saved.error ?: "入队失败")
        record(DisplayContributionStatus.STATE_QUEUED, kind, 0, "已加入待上传队列", null)
        return EnqueueResult(true, false, "已加入待上传队列，稍后自动上传")
    }

    // ==================== 上传 ====================

    /** 后台上传一轮（用户点「立即重试」时用，忽略退避时间）。 */
    fun uploadNow(context: Context, ignoreBackoff: Boolean = false) {
        CenterThreadPool.run {
            try {
                flush(context, MAX_UPLOAD_PER_ROUND, ignoreBackoff)
            } catch (t: Throwable) {
                Logu.w(TAG, "上传出错：" + t.javaClass.simpleName)
            }
        }
    }

    /** 冷启动补传：限量、过授权闸、任何异常只记日志——绝不能拖慢启动。 */
    fun retryPendingOnStart(context: Context?) {
        CenterThreadPool.run {
            try {
                // 冷启动时全局 context 可能还没准备好（调用方传的是可空字段），没有就什么都不做
                if (context == null) return@run
                if (!isEnabled()) return@run
                flush(context, MAX_UPLOAD_PER_ROUND)
            } catch (t: Throwable) {
                Logu.w(TAG, "冷启动补传失败：" + t.javaClass.simpleName)
            }
        }
    }

    /**
     * 上传一轮队列里的记录，返回这一轮实际发出的请求数。
     *
     * 每条都是「认领 → 发请求 → 按结果删 / 归还并记退避」；每条发之前**重新过一遍授权闸**，
     * 撤回授权后已经在途的那条会被直接丢弃。
     */
    fun flush(context: Context, max: Int = MAX_UPLOAD_PER_ROUND, ignoreBackoff: Boolean = false): Int {
        if (!isEnabled()) return 0
        val dir = DisplaySampleQueue.dirOf(context.filesDir) ?: return 0
        DisplaySampleQueue.recoverStaleInflight(dir)
        var sent = 0
        val now = System.currentTimeMillis()
        for (file in DisplaySampleQueue.list(dir)) {
            if (sent >= max) break
            if (!isEnabled()) break
            val entry = DisplaySampleQueue.read(file)
            if (entry == null) {
                DisplaySampleQueue.delete(file)
                continue
            }
            if (!ignoreBackoff && entry.nextAttemptAt > now) continue
            val inflight = DisplaySampleQueue.claim(file) ?: continue
            sent++
            uploadOne(inflight, entry)
        }
        return sent
    }

    private fun uploadOne(inflight: File, entry: DisplaySampleQueue.Entry) {
        if (!isEnabled()) {
            // 撤回授权：已经在途的这条直接丢，不再发请求
            DisplaySampleQueue.delete(inflight)
            return
        }
        val path = if (entry.kind == DisplaySampleQueue.KIND_FEEDBACK) {
            DisplayWire.PATH_FEEDBACK
        } else {
            DisplayWire.PATH_SAMPLE
        }
        var response: Response? = null
        var outcome: DisplayWire.UploadOutcome? = null
        var failure: String? = null
        try {
            response = NetWorkUtil.postJson(TerminalApi.BASE_URL + path, entry.payload, headers())
            outcome = DisplayWire.parseUpload(response.body()?.string())
        } catch (t: Throwable) {
            failure = t.javaClass.simpleName + (t.message?.let { "：$it" } ?: "")
        } finally {
            try {
                response?.close()
            } catch (t: Throwable) {
                // 关不掉就算了
            }
        }

        val result = outcome
        if (result == null) {
            handleRetryable(inflight, entry, -1, "网络失败" + (failure?.let { "（$it）" } ?: ""))
            return
        }
        if (result.ok) {
            DisplaySampleQueue.delete(inflight)
            record(
                DisplayContributionStatus.STATE_SUCCESS,
                entry.kind,
                result.code,
                if (result.duplicate) "服务端已有同一份数据" else result.message.ifBlank { "上传成功" },
                result.sampleId
            )
            return
        }
        if (result.retryable) {
            handleRetryable(inflight, entry, result.code, result.message)
            return
        }
        // 400 / 413：重试多少次都一样，直接丢
        DisplaySampleQueue.delete(inflight)
        record(DisplayContributionStatus.STATE_REJECTED, entry.kind, result.code, result.message, null)
    }

    private fun handleRetryable(inflight: File, entry: DisplaySampleQueue.Entry, code: Int, message: String) {
        if (!DisplaySampleQueue.release(inflight)) {
            // 归还失败：留着不动，等过期回收（`recoverStaleInflight`），别把用户的数据删了
            record(DisplayContributionStatus.STATE_FAILED, entry.kind, code, "$message（本地队列异常，稍后重试）", null)
            return
        }
        val file = originalOf(inflight)
        when (val failure = DisplaySampleQueue.markFailure(file)) {
            is DisplaySampleQueue.FailureResult.Retry -> record(
                if (code == DisplayWire.CODE_RATE_LIMITED) DisplayContributionStatus.STATE_RATE_LIMITED
                else DisplayContributionStatus.STATE_FAILED,
                entry.kind,
                code,
                "$message（第 ${failure.attempts} 次，稍后自动重试）",
                null
            )

            DisplaySampleQueue.FailureResult.Discarded -> record(
                DisplayContributionStatus.STATE_DISCARDED,
                entry.kind,
                code,
                "$message（重试次数用尽，已丢弃）",
                null
            )

            DisplaySampleQueue.FailureResult.Unreadable -> {
                DisplaySampleQueue.delete(file)
                record(DisplayContributionStatus.STATE_DISCARDED, entry.kind, code, "$message（本地记录损坏，已丢弃）", null)
            }
        }
    }

    private fun originalOf(inflight: File): File =
        File(inflight.parentFile, inflight.name.removeSuffix(DisplaySampleQueue.INFLIGHT_SUFFIX))

    /** 撤回授权：关开关、清同意记录、**清空待上传队列**（含正在上传的）。 */
    fun revoke(context: Context): Int {
        var removed = 0
        try {
            DisplayContributionPrefs.clearConsent()
            removed = DisplaySampleQueue.clear(DisplaySampleQueue.dirOf(context.filesDir))
            Logu.i(TAG, "已撤回屏幕数据贡献授权，清空待上传 $removed 条")
        } catch (t: Throwable) {
            Logu.w(TAG, "撤回授权时出错：" + t.javaClass.simpleName)
        }
        return removed
    }

    // ==================== 杂项 ====================

    /** 自组请求头：只有 `User-Agent` 与 `App-Info`。**不加** Cookie / `X-Install-Id` / `X-Mid`。 */
    private fun headers(): ArrayList<String> {
        val appInfo = try {
            JSONObject()
                .put("versionName", BuildConfig.VERSION_NAME)
                .put("versionCode", BuildConfig.VERSION_CODE)
                .put("channel", BuildConfig.UPDATE_CHANNEL)
                .toString()
        } catch (t: Throwable) {
            "{}"
        }
        return DisplayWire.buildHeaders("ReBiliClient/" + BuildConfig.VERSION_NAME, appInfo)
    }

    private fun record(state: String, kind: String, code: Int, message: String, sampleId: String?) {
        try {
            DisplayContributionPrefs.setStatus(
                DisplayContributionStatus(state, kind, code, message, System.currentTimeMillis(), sampleId)
            )
        } catch (t: Throwable) {
            Logu.w(TAG, "写状态失败：" + t.javaClass.simpleName)
        }
    }
}
