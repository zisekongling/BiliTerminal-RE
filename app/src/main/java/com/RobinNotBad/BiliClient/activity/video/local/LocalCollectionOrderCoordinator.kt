package com.RobinNotBad.BiliClient.activity.video.local

import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.adapter.video.CacheListAdapter
import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.VideoFolder
import com.RobinNotBad.BiliClient.util.CacheCollectionOrder
import com.RobinNotBad.BiliClient.util.CacheCollectionOrderStore
import com.RobinNotBad.BiliClient.util.CacheSortOrder
import com.RobinNotBad.BiliClient.util.CacheSortStore
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.LocalListSort

/**
 * 缓存列表「原合集顺序」协调器：
 * - 维护已加载与待应用的合集排名快照；
 * - 后台按范围增量补查未知稿件，结果停稳后再更新列表并保持可见锚点；
 * - 提供与列表显示一致的文件夹连播顺序下标。
 */
internal class LocalCollectionOrderCoordinator(
    private val isAlive: () -> Boolean,
    private val sortSpec: () -> CacheSortOrder.Spec,
    private val isBlocked: () -> Boolean,
    private val isSelectionMode: () -> Boolean,
    private val adapterProvider: () -> CacheListAdapter?,
    private val recyclerViewProvider: () -> RecyclerView,
    private val postOnUi: (() -> Unit) -> Unit
) {
    var ranks: Map<Long, CacheCollectionOrder.Rank> = emptyMap()
        private set

    private var syncRequest = 0L
    private var syncInProgress = false
    private var lastScope: Set<Long>? = null
    private var pendingRanks: Map<Long, CacheCollectionOrder.Rank>? = null

    fun loadInitial() {
        ranks = CacheCollectionOrderStore.ranks()
    }

    fun invalidate(resetScope: Boolean) {
        syncRequest++
        if (resetScope) lastScope = null
        pendingRanks = null
    }

    /** 按默认合集档自动补查未知稿件。首帧使用本地快照，不等待网络；只在范围变化时发起。 */
    fun discover() {
        if (sortSpec().field != CacheSortOrder.Field.COLLECTION || syncInProgress || !isAlive() || isBlocked()) return
        val ad = adapterProvider() ?: return
        val aids = ad.scopeVideoAids().filter { it > 0L }.toSet()
        if (aids.size < 2 || aids == lastScope) return
        lastScope = aids
        val request = ++syncRequest
        val folder = ad.currentFolderName
        syncInProgress = true
        CenterThreadPool.run {
            val fetched = CacheCollectionOrderStore.sync(aids.toList())
            postOnUi {
                syncInProgress = false
                if (isAlive() && request == syncRequest &&
                    adapterProvider()?.currentFolderName == folder &&
                    sortSpec().field == CacheSortOrder.Field.COLLECTION && !isBlocked()
                ) {
                    pendingRanks = fetched
                    applyPending()
                }
                // 扫描/切档期间新增了条目时，继续处理最新范围；同范围不会重复查。
                discover()
            }
        }
    }

    /** 异步结果不打断滚动、拖动或多选；停稳后保持当前可见卡片和像素偏移，顶部保持顶部。 */
    fun applyPending() {
        val next = pendingRanks ?: return
        val recyclerView = recyclerViewProvider()
        if (!isAlive() || sortSpec().field != CacheSortOrder.Field.COLLECTION ||
            isBlocked() || isSelectionMode() || recyclerView.scrollState != RecyclerView.SCROLL_STATE_IDLE
        ) return
        if (recyclerView.isComputingLayout) {
            recyclerView.post { applyPending() }
            return
        }
        pendingRanks = null
        if (ranks == next) return
        val ad = adapterProvider() ?: return
        val lm = recyclerView.layoutManager as? LinearLayoutManager
        val first = lm?.findFirstVisibleItemPosition() ?: RecyclerView.NO_POSITION
        val view = lm?.findViewByPosition(first)
        val title = if (first > 0) ad.videoTitleAtPosition(first) else null
        val offset = if (view != null && lm != null) lm.getDecoratedTop(view) - recyclerView.paddingTop else 0
        ranks = next
        val before = ad.displayedVideoTitles
        ad.updateCollectionRanks(next)
        if (before != ad.displayedVideoTitles && title != null && lm != null) {
            val anchor = ad.positionOfVideoTitle(title)
            if (anchor != RecyclerView.NO_POSITION) lm.scrollToPositionWithOffset(anchor, offset)
        }
    }

    /**
     * #955 原合集排序时，夹内连播遵循同款显示顺序，仍交给播放器原始扫描下标（起播换算不变）。
     * 手动记录缺漏的视频由 [LocalListSort.orderByStoredTitles] 补齐，不会漏播。
     */
    fun playbackFolderIndices(
        folderName: String,
        videoList: List<LocalVideo>,
        folderList: List<VideoFolder>
    ): List<Int> {
        val scanIndices = videoList.indices.filter { videoList[it].folderName.orEmpty() == folderName }
        // #955 原合集排序应与实际连播一致；其它排序的历史播放行为保持不变。
        val spec = if (adapterProvider()?.currentFolderName == folderName) sortSpec()
        else CacheSortStore.load(folderName.isNotEmpty())
        if (spec.field != CacheSortOrder.Field.COLLECTION) return scanIndices
        val stored = folderList.find { it.name == folderName }?.videoTitles ?: emptyList()
        val manualOrder = LocalListSort.orderByStoredTitles(scanIndices, stored) { videoList[it].title }
        return CacheSortOrder.order(
            scanIndices = manualOrder,
            spec = spec,
            titleAt = { videoList[it].title },
            timeAt = { videoList[it].lastModified },
            sizeAt = { videoList[it].size },
            durationAt = { videoList[it].totalDurationSeconds() },
            collectionRankAt = { ranks[videoList[it].aid] }
        )
    }
}
