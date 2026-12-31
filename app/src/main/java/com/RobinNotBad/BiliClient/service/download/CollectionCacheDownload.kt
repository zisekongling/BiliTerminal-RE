package com.RobinNotBad.BiliClient.service.download

import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.VideoInfoApi
import com.RobinNotBad.BiliClient.service.DownloadService
import com.RobinNotBad.BiliClient.util.CacheMediaPolicy
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.VideoMetaManager
import com.RobinNotBad.BiliClient.util.CacheCollectionOrder
import com.RobinNotBad.BiliClient.util.CacheCollectionOrderStore

internal object CollectionCacheDownload {
    /** 仅在用户确认后串行解析所选投稿，不预取整个合集的稿件详情或下载地址。 */
    fun start(targets: List<CollectionCachePolicy.Target>, qn: Int, audioOnly: Boolean,
              sourceOrder: CacheCollectionOrder.Group? = null) {
        val context = BiliTerminal.context ?: return
        CenterThreadPool.run {
            if (FileUtil.resolveVideoDownloadDir(context) == null) {
                MsgUtil.showMsg(context.getString(R.string.collection_download_all_audio_no_dir))
                return@run
            }
            CacheCollectionOrderStore.remember(sourceOrder)
            val fallback = context.getString(R.string.uitext_multipagecache_006)
            val result = CollectionCachePolicy.submit(targets, { target ->
                val info = VideoInfoApi.getVideoInfo(target.aid)
                if (info == null || info.aid != target.aid || info.title.isNullOrBlank())
                    return@submit CollectionCachePolicy.Outcome.FAILED
                val page = CollectionCachePolicy.pageIndex(target.cid, info.cids)
                if (page < 0) return@submit CollectionCachePolicy.Outcome.FAILED
                val cid = info.cids[page]
                val names = info.cids.indices.map {
                    MultiPageCacheEntry.childNameOf(info.pagenames.getOrNull(it).orEmpty(), it, fallback)
                }
                val multi = names.size > 1
                val folder = FileUtil.getVideoDownloadPath(info.title, if (multi) names[page] else null)
                val meta = VideoMetaManager.readMeta(folder)
                // 同名稿不能覆盖另一个投稿或分 P 的缓存。
                if ((meta.aid > 0 && meta.aid != target.aid) || (meta.cid > 0 && meta.cid != cid))
                    return@submit CollectionCachePolicy.Outcome.FAILED
                val files = folder.list()?.toList()
                if (!CacheMediaPolicy.isDownloading(files) && !VideoCacheClearStore.isCleared(cid)
                    && CollectionCachePolicy.meetsRequest(CacheMediaPolicy.pickMediaName(files), audioOnly))
                    return@submit CollectionCachePolicy.Outcome.SKIPPED
                val outcome = if (multi) {
                    val result = DownloadEnqueueWork.enqueueMultiPageNow(info.aid, info.title,
                        info.cover.orEmpty(), qn, listOf(MultiPageCacheEntry(cid, names[page])), names, audioOnly)
                    when {
                        result == null -> CollectionCachePolicy.Outcome.FAILED
                        result.added > 0 -> {
                            folder.parentFile?.let { DownloadRepository.saveEntryAid(it, info.aid) }
                            CollectionCachePolicy.Outcome.ADDED
                        }
                        else -> CollectionCachePolicy.Outcome.SKIPPED
                    }
                } else {
                    when (DownloadEnqueueWork.enqueueSingleNow(info.title, info.aid, cid, info.cover.orEmpty(),
                        qn, MultiPageCacheQuality.downloadType(audioOnly), "")) {
                        DownloadEnqueueWork.SingleResult.ADDED, DownloadEnqueueWork.SingleResult.HANDLED ->
                            CollectionCachePolicy.Outcome.ADDED
                        DownloadEnqueueWork.SingleResult.SKIPPED -> CollectionCachePolicy.Outcome.SKIPPED
                        null -> CollectionCachePolicy.Outcome.FAILED
                    }
                }
                if (outcome == CollectionCachePolicy.Outcome.ADDED) VideoCacheClearStore.restore(listOf(cid))
                outcome
            }, { target, e -> Logu.e("CollectionCache", "合集缓存入队失败：aid=" + target.aid + "：" + e.message) })
            if (result.added > 0) DownloadService.start(-1)
            MsgUtil.showMsg(context.getString(R.string.collection_download_all_audio_result,
                result.added, result.skipped, result.failed))
        }
    }
}
