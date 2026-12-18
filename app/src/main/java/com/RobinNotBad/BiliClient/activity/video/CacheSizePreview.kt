package com.RobinNotBad.BiliClient.activity.video

import android.text.format.Formatter
import androidx.lifecycle.lifecycleScope
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.service.download.CacheSizeEstimate
import com.RobinNotBad.BiliClient.util.TerminalDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 只读所选内容的 playurl 元数据；不探测 CDN，不建缓存目录，也不拖住「开始缓存」。 */
internal object CacheSizePreview {
    fun read(data: PlayerData, audioOnly: Boolean = false, legacy: Boolean = false): Long? {
        when {
            data.isBangumi -> return CacheSizeEstimate.durl(PlayerApi.getBangumiCacheSegments(data))
            legacy -> {
                PlayerApi.getVideo(data, true)
                return CacheSizeEstimate.durl(data.videoSegments.orEmpty(), singleSegmentOnly = true)
            }
            audioOnly || data.qn > 64 -> PlayerApi.getVideoDash(data)
            else -> PlayerApi.getVideo(data, true)
        }
        return resolved(data, audioOnly)
    }

    fun resolved(data: PlayerData, audioOnly: Boolean): Long? {
        data.dashData?.let { return CacheSizeEstimate.dash(it, data.qn, audioOnly) }
        if (audioOnly) return null
        return CacheSizeEstimate.durl(data.videoSegments.orEmpty(), singleSegmentOnly = data.qn > 64)
    }

    fun confirm(
        activity: BaseActivity,
        label: String,
        selected: List<() -> Long?>,
        onClosed: () -> Unit = {},
        enqueue: () -> Unit
    ) {
        if (selected.isEmpty() || activity.isFinishing || activity.isDestroyed) return
        val preview = TerminalDialog.updatingConfirmation(
            activity, activity.getString(R.string.text_cache_size_selection, label, selected.size),
            activity.getString(R.string.text_cache_size_loading),
            activity.getString(R.string.btn_cache_size_start), onConfirm = enqueue
        )
        preview.show()
        if (!preview.dialog.isShowing) {
            onClosed()
            return
        }
        val estimate = activity.lifecycleScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                CacheSizeEstimate.total(selected.asSequence().map { load ->
                    ensureActive() // 多 P 串行；返回、开始缓存或销毁页面后不再请求下一 P。
                    try {
                        load()
                    } catch (_: Exception) {
                        null
                    }
                })
            }
            if (preview.dialog.isShowing) {
                val message = if (bytes == null) {
                    activity.getString(R.string.text_cache_size_unknown)
                } else {
                    activity.getString(R.string.text_cache_size_value, Formatter.formatFileSize(activity, bytes))
                }
                preview.update(message)
            }
        }
        preview.dialog.setOnDismissListener {
            estimate.cancel()
            onClosed()
        }
    }
}
