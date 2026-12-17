package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.player.PlayQueue
import com.RobinNotBad.BiliClient.player.PlayQueueItem
import com.RobinNotBad.BiliClient.player.PlayQueueMode
import com.RobinNotBad.BiliClient.player.PlayQueueSource

/** 管理当前列表的连播顺序和一次性恢复 token，不负责页面切换或取流。 */
internal class PlayerQueueSession {
    var queue: PlayQueue? = null
        private set
    var pendingToken: String? = null

    sealed interface RestoreResult {
        data object Ignored : RestoreResult
        data class Mismatch(val savedSize: Int, val playlistSize: Int) : RestoreResult
        data class Restored(val queue: PlayQueue) : RestoreResult
    }

    fun clear() {
        queue = null
    }

    fun replace(items: List<PlayQueueItem>, index: Int, mode: PlayQueueMode, source: PlayQueueSource) {
        queue = PlayQueue.create(items = items, currentIndex = index, mode = mode, source = source)
    }

    fun restore(index: Int, playlist: () -> List<PlayQueueItem>): RestoreResult {
        val token = pendingToken ?: return RestoreResult.Ignored
        pendingToken = null
        val restored = PlayQueue.decode(token) ?: return RestoreResult.Ignored
        if (restored.size <= 1) return RestoreResult.Ignored
        val items = playlist()
        // Activity 按播放列表的下标切页。恢复必须沿用逐项 aid 对齐的旧口径，而不是只匹配当前项。
        if (items.size != restored.size || !items.indices.all { items[it].aid == restored.itemAt(it)?.aid }) {
            return RestoreResult.Mismatch(restored.size, items.size)
        }
        restored.select(index.coerceIn(0, restored.size - 1))
        queue = restored
        return RestoreResult.Restored(restored)
    }

    fun tokenForPersistence(): String? = queue?.takeIf { it.size > 1 }?.encode()

    fun manualTarget(currentIndex: Int, forward: Boolean, canSwitch: () -> Boolean): Int? {
        val existing = queue ?: return null
        if (existing.size <= 1 || !canSwitch()) return null
        val step = (if (forward) existing.advance(auto = false) else existing.retreat()) ?: return null
        if ((forward && step.replayCurrent) || step.index == currentIndex) return null
        return step.index
    }

    companion object {
        fun playlistItems(names: List<String>?, ids: List<Long>?, aid: Long, idsAreAids: Boolean): List<PlayQueueItem> {
            if (names.isNullOrEmpty() || ids == null || ids.size != names.size) return emptyList()
            return names.mapIndexed { index, title ->
                val id = ids[index]
                if (idsAreAids) PlayQueueItem(id, 0L, title) else PlayQueueItem(aid, id, title)
            }
        }
    }
}
