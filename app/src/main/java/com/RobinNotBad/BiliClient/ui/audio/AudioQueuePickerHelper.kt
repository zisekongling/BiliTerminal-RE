package com.RobinNotBad.BiliClient.ui.audio

import android.content.Context
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.player.audio.AudioMultiQueueStore
import com.RobinNotBad.BiliClient.player.audio.AudioPlaylistSource
import com.RobinNotBad.BiliClient.player.audio.AudioQueueSlot
import com.RobinNotBad.BiliClient.player.audio.AudioQueueWriteResult
import com.RobinNotBad.BiliClient.player.audio.AudioSourceType
import com.RobinNotBad.BiliClient.player.audio.AudioTrack
import com.RobinNotBad.BiliClient.service.AudioPlayerService
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog

/**
 * 多选列表「一键加入听歌队列」公共选择器。
 *
 * 供收藏夹多选、缓存列表多选、缓存文件夹多选统一复用：
 * 弹出所有已有队列（标注当前活跃队列）+「+ 新建歌单队列…」，选中后去重追加并即时同步给运行中的听歌服务。
 */
object AudioQueuePickerHelper {

    /** 统一处理队列页与多选列表的回执。新建空队列由调用处在切换成功后提示。 */
    fun showWriteResult(context: Context, result: AudioQueueWriteResult, created: Boolean): AudioQueueSlot? {
        val message = when (result) {
            AudioQueueWriteResult.QueueLimit -> context.getString(
                R.string.audio_queue_limit_reached, AudioMultiQueueStore.MAX_QUEUES
            )
            AudioQueueWriteResult.MissingQueue -> context.getString(R.string.audio_queue_missing)
            AudioQueueWriteResult.Failed -> context.getString(R.string.audio_queue_update_failed)
            is AudioQueueWriteResult.Success -> {
                val (slot, admission) = result
                val added = admission.accepted.size
                val duplicates = admission.duplicateCount
                val excess = admission.overLimitCount
                when {
                    created && added == 0 -> return slot
                    added == 0 && excess == 0 -> context.getString(R.string.audio_queue_all_duplicate, slot.name)
                    duplicates > 0 || excess > 0 -> context.getString(
                        if (created) R.string.audio_queue_created_counts else R.string.audio_queue_added_counts,
                        slot.name, added, duplicates, excess, AudioMultiQueueStore.MAX_TRACKS_PER_QUEUE
                    )
                    created -> context.getString(R.string.audio_queue_created_with_tracks, slot.name, added)
                    else -> context.getString(R.string.audio_queue_added_tracks, added, slot.name)
                }
            }
        }
        MsgUtil.showMsg(message)
        return (result as? AudioQueueWriteResult.Success)?.takeIf { it.admission.accepted.isNotEmpty() }?.slot
    }

    fun showAddToQueueDialog(
        context: Context,
        tracks: List<AudioTrack>,
        onDone: (() -> Unit)? = null
    ) {
        if (tracks.isEmpty()) {
            MsgUtil.showMsg(context.getString(R.string.audio_add_queue_empty_selection))
            return
        }
        val queues = AudioMultiQueueStore.listQueues()
        val activeId = AudioMultiQueueStore.activeQueueId()

        val items = ArrayList<String>(queues.size + 1)
        for (q in queues) {
            val tag = if (q.id == activeId) context.getString(R.string.audio_queue_current_tag) else ""
            items.add("${q.name}$tag (${q.tracks.size})")
        }
        items.add(context.getString(R.string.audio_queue_create_and_add))

        TerminalDialog.menu(
            context = context,
            title = context.getString(R.string.audio_add_queue_dialog_title, tracks.size),
            items = items
        ) { which ->
            if (which == queues.size) {
                TerminalDialog.input(
                    context = context,
                    title = context.getString(R.string.audio_queue_action_create),
                    hint = context.getString(R.string.audio_queue_name_hint),
                    maxLength = 20,
                    confirmText = context.getString(R.string.uitext_favoritevideolistactivity_016),
                    onConfirm = { name ->
                        val created = AudioMultiQueueStore.createQueue(
                            name = name,
                            initialTracks = tracks,
                            source = AudioPlaylistSource(
                                sourceType = AudioSourceType.SINGLE,
                                sourceKey = "custom_${System.currentTimeMillis()}",
                                title = name.trim().ifEmpty { context.getString(R.string.audio_default_queue_name) }
                            )
                        )
                        if (showWriteResult(context, created, created = true) != null) onDone?.invoke()
                    }
                ).show()
            } else {
                val target = queues.getOrNull(which) ?: return@menu
                val result = AudioPlayerService.enqueueTracksToQueue(target.id, tracks)
                if (showWriteResult(context, result, created = false) != null) onDone?.invoke()
            }
        }.show()
    }
}
