package com.RobinNotBad.BiliClient.adapter.video

import android.app.Activity
import android.app.Dialog
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.adapter.video.VideoBatch.Action
import com.RobinNotBad.BiliClient.adapter.video.VideoBatch.Result
import com.RobinNotBad.BiliClient.api.ApiErrorText
import com.RobinNotBad.BiliClient.api.VideoBatchGateway
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.service.DownloadService
import com.RobinNotBad.BiliClient.ui.widget.RotaryEncoderSupport
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.view.MultiSelectItem
import java.util.concurrent.atomic.AtomicBoolean

/** 弹窗有独立窗口，页面 DecorView 的表冠兜底收不到这里的事件。 */
internal fun Dialog.attachBatchRotary() {
    if (isShowing) window?.decorView?.setOnGenericMotionListener { root, event ->
        RotaryEncoderSupport.handlePage(root, event)
    }
}

internal class VideoBatchDialog(private val host: Activity) {
    private val generation = NetWorkUtil.getAccountGeneration()
    private fun mid() = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
    private val owner = mid()
    private val api = VideoBatchGateway(owner)
    private fun active() = !host.isFinishing && !host.isDestroyed &&
        generation == NetWorkUtil.getAccountGeneration() && owner == mid()

    private fun text(id: Int, vararg args: Any) = host.getString(id, *args)
    private fun alert(message: String) {
        val dialog = TerminalDialog.alert(host, text(R.string.batch_video_select), message)
        dialog.show()
        dialog.attachBatchRotary()
    }

    fun select(cards: List<VideoCard>, anchor: VideoCard) {
        val videos = cards.filter { VideoBatch.eligible(it) && !OptionalFeatures.skipQuickCache(it) }
            .distinctBy { it.aid }
        val index = videos.indexOfFirst { it.aid == anchor.aid }
        if (index < 0) return alert(text(R.string.batch_video_changed))
        val dialog = TerminalDialog.multiChoice(host, text(R.string.batch_video_scope),
            videos.map { MultiSelectItem(it.title?.take(40).orEmpty().ifBlank { "av${it.aid}" }, tag = it.aid) },
            initialChecked = setOf(index), swipeToSelect = true,
            confirmText = text(R.string.batch_video_next)) { items ->
            choose(items.map { it.tag as Long })
        }
        dialog.show()
        dialog.attachBatchRotary()
    }

    private fun choose(ids: List<Long>) {
        val labels = listOf(R.string.batch_video_like, R.string.batch_video_save, R.string.batch_video_download)
            .map { text(it) }
        val title = text(R.string.batch_video_count, ids.size)
        val dialog = TerminalDialog.menu(host, title, labels) { index ->
            if (!active()) return@menu alert(text(R.string.batch_video_account))
            if (index != 2 && owner <= 0) return@menu alert(ApiErrorText.loginRequired())
            when (index) {
                0 -> confirm(ids, Action.Like, labels[index])
                1 -> folders(ids, title)
                2 -> {
                    val qualities = listOf(16, 32, 64, 80)
                    val names = host.resources.getStringArray(R.array.batch_video_qualities).toList()
                    val qualityDialog = TerminalDialog.menu(host, title, names) { i ->
                        confirm(ids, Action.Download(qualities[i]), labels[index] + " " + names[i])
                    }
                    qualityDialog.show()
                    qualityDialog.attachBatchRotary()
                }
            }
        }
        dialog.show()
        dialog.attachBatchRotary()
    }

    private fun folders(ids: List<Long>, title: String) {
        val cancelled = AtomicBoolean()
        val loading = TerminalDialog.progress(host, title, text(R.string.batch_video_loading)) { cancelled.set(true) }
        loading.show()
        CenterThreadPool.run {
            val folders = runCatching { api.folders(ids.first()) }.getOrNull()
            host.runOnUiThread {
                loading.dismiss()
                if (cancelled.get()) return@runOnUiThread
                if (!active()) return@runOnUiThread alert(text(R.string.batch_video_account))
                if (folders.isNullOrEmpty()) return@runOnUiThread alert(text(R.string.batch_video_no_folder))
                val folderDialog = TerminalDialog.menu(host, title, folders.map { it.name }) { i ->
                    val folder = folders[i]
                    confirm(ids, Action.Save(folder.id), text(R.string.batch_video_target, folder.name))
                }
                folderDialog.show()
                folderDialog.attachBatchRotary()
            }
        }
    }

    private fun confirm(ids: List<Long>, action: Action, label: String) {
        val scope = if (action is Action.Download) R.string.batch_video_single else R.string.batch_video_add
        val confirmDialog = TerminalDialog.confirm(host, text(R.string.batch_video_count, ids.size),
            label + "\n" + text(scope), confirmText = text(R.string.batch_video_run), confirmIsDanger = false) executeConfirmed@{
            if (!active()) return@executeConfirmed alert(text(R.string.batch_video_account))
            if (!busy.compareAndSet(false, true)) return@executeConfirmed alert(text(R.string.batch_video_busy))
            val cancelled = AtomicBoolean()
            val progress = TerminalDialog.progress(host, label, text(R.string.batch_video_progress, ids.size)) {
                cancelled.set(true)
            }
            progress.show()
            CenterThreadPool.run {
                try {
                    val report = VideoBatch.execute(ids, action, api) { !cancelled.get() && active() }
                    val queued = action is Action.Download && report[Result.DONE] > 0
                    val started = !queued || runCatching { DownloadService.start(-1) }.isSuccess
                    host.runOnUiThread {
                        progress.dismiss()
                        val result = text(R.string.batch_video_summary,
                            report[Result.DONE], report[Result.EXISTS], report[Result.UNSUPPORTED],
                            report[Result.QUALITY], report[Result.FAILED], report[Result.STOPPED])
                        val detail = when {
                            !active() -> text(R.string.batch_video_account)
                            !started -> text(R.string.batch_video_start_failed)
                            report.code != null -> ApiErrorText.opFailed(report.code)
                            queued -> text(R.string.batch_video_queued)
                            else -> ""
                        }
                        val summaryDialog = TerminalDialog.alert(host, label, result + "\n" + detail)
                        summaryDialog.show()
                        summaryDialog.attachBatchRotary()
                    }
                } finally {
                    busy.set(false)
                }
            }
        }
        confirmDialog.show()
        confirmDialog.attachBatchRotary()
    }

    private companion object {
        val busy = AtomicBoolean()
    }
}
