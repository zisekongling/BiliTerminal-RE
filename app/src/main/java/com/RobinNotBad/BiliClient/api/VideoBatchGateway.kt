package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.adapter.video.VideoBatch
import com.RobinNotBad.BiliClient.adapter.video.VideoBatch.Result
import com.RobinNotBad.BiliClient.service.download.BatchQuality
import com.RobinNotBad.BiliClient.service.download.DownloadEnqueueWork
import com.RobinNotBad.BiliClient.util.NetWorkUtil

internal class VideoBatchGateway(private val owner: Long) : VideoBatch.Gateway {
    data class Folder(val id: Long, val name: String, val saved: Boolean)

    fun folders(aid: Long): List<Folder> {
        val names = arrayListOf<String>()
        val ids = arrayListOf<Long>()
        val states = arrayListOf<Boolean>()
        FavoriteApi.getFavoriteState(aid, names, arrayListOf(), ids, states, arrayListOf(), arrayListOf())
        return ids.indices.filter { ids[it] > 0 }.map { Folder(ids[it], names[it], states[it]) }
    }

    override fun saved(aid: Long, folder: Long) = folders(aid).first { it.id == folder }.saved

    override fun save(aid: Long, folder: Long) = FavoriteApi.addFavorite(aid, folder)

    override fun liked(aid: Long): Boolean {
        val response = NetWorkUtil.getJsonOnce("https://api.bilibili.com/x/web-interface/archive/relation?aid=$aid")
        val code = response.getInt("code")
        if (code != 0) throw VideoBatch.Rejected(code)
        return response.getJSONObject("data").getBoolean("like")
    }

    override fun like(aid: Long) = LikeCoinFavApi.like(aid, 1)

    override fun enqueue(aid: Long, quality: Int, active: () -> Boolean): Result {
        val info = VideoInfoApi.getVideoForDownload(aid) ?: return Result.FAILED
        if (info.aid != aid || info.epid > 0 || info.isSteinGate || info.cids.size != 1 ||
            info.cids[0] <= 0 || info.title.isNullOrBlank()) return Result.UNSUPPORTED
        if (!active()) return Result.STOPPED
        val data = info.toPlayerData(0)
        data.qn = quality
        try {
            if (quality <= 64) PlayerApi.getVideo(data, true) else PlayerApi.getVideoDash(data)
        } catch (e: PlayerApi.NoPlayUrlException) {
            // 87008 = 充电专属，无播放地址：批量缓存直接跳过该稿件，计入「不支持」，不阻断后续稿件。
            if (e.code == PlayerApi.CODE_UPOWER_EXCLUSIVE) return Result.UNSUPPORTED
            throw e
        }
        if (!BatchQuality.matches(data, quality)) return Result.QUALITY
        if (!active()) return Result.STOPPED
        return when (DownloadEnqueueWork.enqueueSingleNow(info.title, aid, info.cids[0],
            info.cover.orEmpty(), quality, "video", "", batchOwner = owner)) {
            DownloadEnqueueWork.SingleResult.ADDED -> Result.DONE
            DownloadEnqueueWork.SingleResult.SKIPPED -> Result.EXISTS
            else -> Result.FAILED
        }
    }
}
