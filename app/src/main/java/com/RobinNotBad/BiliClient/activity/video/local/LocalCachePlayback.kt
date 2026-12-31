package com.RobinNotBad.BiliClient.activity.video.local

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.LocalPlaylistEntry
import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.player.PlayQueueMode
import com.RobinNotBad.BiliClient.player.audio.AudioPlaylistSource
import com.RobinNotBad.BiliClient.player.audio.AudioTrack
import com.RobinNotBad.BiliClient.service.AudioPlayerService
import com.RobinNotBad.BiliClient.util.LocalAudioOnlyPolicy
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.VirtualCollectionStart
import java.io.File

/** 负责缓存视频起播和听歌队列，沿用页面当前的条目顺序与文件夹范围。 */
internal class LocalCachePlayback(
    private val activity: LocalListActivity,
    private val videoList: List<LocalVideo>,
    private val currentFolder: () -> String,
    private val folderIndices: (String) -> List<Int>,
    private val playSingleFallback: (Int) -> Boolean,
) {
    /**
     * 虚拟合集播放：把文件夹内的缓存视频组成**两层嵌套**的连播，与在线收藏夹的虚拟合集同构。
     *
     * ```
     * 根层   [视频A] [视频B(3个P)] [视频C]
     *                       └─ 选集卡片「进入分P（3）」→ [P1] [P2] [P3]，播完/返回回根层
     * ```
     *
     * 根层一项 = 夹里的一个缓存视频（[LocalPlaylistEntry]），多P 的那一项才能"进得去"。
     * 播放器按 [LocalPlaylistEntry.EXTRA_LOCAL_PLAYLIST] 里的文件组换页/换条。
     *
     * 26.11.13 之前根层每条只塞了一个文件（`pagenames.add(v.title)` + 取第一个 mp4），
     * `LocalVideo.pageList` 完全没用上，于是文件夹里的多P 缓存只能播 P1（用户报的问题）。
     *
     * @param folderName 文件夹名称
     * @param startVideoIdx 点击的视频在 videoList 中的索引（作为合集的起始播放位置）
     */
    fun playVirtualCollection(folderName: String, startVideoIdx: Int) {
        // 根层条目表（顺序即合集顺序）与各条在 videoList（全量列表）里的下标
        val entries = ArrayList<LocalPlaylistEntry>()
        val collectionIndices = ArrayList<Int>()
        var folderCount = 0

        // 一次遍历同时决定"合集有哪些条"与"按钮下标换算表"：
        // 没有文件的条目整条不进合集，否则下标会指到别的视频上（反馈 #104）。
        for (i in folderIndices(folderName)) {
            val v = videoList.getOrNull(i) ?: continue
            if (v.folderName.orEmpty() != folderName) continue
            // 互动视频的 cid_* 是剧情分镜，不是普通多 P；整夹连播时跳过，单点仍由缓存适配器交给离线互动播放器。
            if (OptionalFeatures.isOfflineInteractionCache(activity, v.title, v.externalRoot)) continue
            folderCount++

            // 归一逻辑（扁平文件表 → 每页一组）在模型里做成纯函数，单测盖得到
            val entry = LocalPlaylistEntry.build(
                v.title, v.pageList, v.videoFileList, v.danmakuFileList, v.cover
            ) ?: continue
            entries.add(entry)
            collectionIndices.add(i)
        }

        if (folderCount == 0) {
            fallbackToSingle(startVideoIdx, R.string.uitext_locallistactivity_004,
                "夹内没有任何条目 folder=" + folderName)
            return
        }
        if (entries.isEmpty()) {
            fallbackToSingle(startVideoIdx, R.string.uitext_locallistactivity_033,
                "夹内 " + folderCount + " 条但都构建不出可播条目 folder=" + folderName)
            return
        }

        // 起播位置：startVideoIdx 是 videoList 的全局索引，必须换算成合集下标。
        // 换算不出来就明说，不再静默从第一条开始（反馈 #104）
        val startPageIndex = VirtualCollectionStart.resolveLocal(startVideoIdx, collectionIndices)
        if (startPageIndex < 0) {
            fallbackToSingle(startVideoIdx, R.string.uitext_locallistactivity_034,
                "起始下标换算失败 start=" + startVideoIdx + " 可用下标表=" + collectionIndices)
            return
        }

        // 根层每一条都有至少一页（LocalPlaylistEntry.build 已过滤），起播取它的第一页
        val startMedia = entries[startPageIndex].mediaAt(0)
        if (startMedia == null) {
            fallbackToSingle(startVideoIdx, R.string.uitext_locallistactivity_033,
                "起始条目 mediaAt(0) 为空 合集下标=" + startPageIndex)
            return
        }

        startLocalCollection(folderName, entries, startPageIndex)
    }

    /** 把一条本地缓存虚拟合集项折成听歌曲目（优先取独立音轨 audio.m4a，保留本地多 P 子层）。 */
    private fun toLocalAudioTrack(entry: LocalPlaylistEntry, readOnly: Boolean): AudioTrack? {
        val first = entry.mediaAt(0) ?: return null
        val primaryPath = first.audioFile.ifEmpty { first.videoFile }
        val mediaDir = File(first.videoFile).parent ?: ""
        val subs = if (entry.pageCount() > 1) {
            (0 until entry.pageCount()).mapNotNull { idx ->
                val m = entry.mediaAt(idx) ?: return@mapNotNull null
                AudioTrack(
                    title = entry.pageNames.getOrElse(idx) { "P${idx + 1}" },
                    cover = entry.cover,
                    localAudioPath = m.audioFile.ifEmpty { m.videoFile },
                    localMediaDir = File(m.videoFile).parent ?: "",
                    localReadOnly = readOnly
                )
            }
        } else emptyList()
        return AudioTrack(
            title = entry.title,
            cover = entry.cover,
            localAudioPath = primaryPath,
            localMediaDir = mediaDir,
            localReadOnly = readOnly,
            subTracks = subs,
            enterableLabel = if (subs.size > 1) activity.getString(R.string.audio_enter_pages, subs.size) else "",
            enterableKind = if (subs.size > 1) AudioTrack.ENTERABLE_LOCAL_PAGES else AudioTrack.ENTERABLE_NONE
        )
    }

    /** 文件夹整夹/纯音频进入独立手表听歌模式（离线零流量 + 按文件夹独立断点 + 两层多 P 树）。 */
    fun listenFolderInAudioPlayer(folderName: String, audioOnlyFilter: Boolean, shuffle: Boolean) {
        val tracks = ArrayList<AudioTrack>()
        for (i in folderIndices(folderName)) {
            val v = videoList.getOrNull(i) ?: continue
            if (v.folderName.orEmpty() != folderName) continue
            if (OptionalFeatures.isOfflineInteractionCache(activity, v.title, v.externalRoot)) continue
            if (audioOnlyFilter && !LocalAudioOnlyPolicy.isAudioOnly(v)) continue
            val entry = LocalPlaylistEntry.build(
                v.title, v.pageList, v.videoFileList, v.danmakuFileList, v.cover
            ) ?: continue
            val track = toLocalAudioTrack(entry, !v.externalRoot.isNullOrEmpty()) ?: continue
            tracks.add(track)
        }
        if (tracks.isEmpty()) {
            MsgUtil.showMsg(activity.getString(R.string.uitext_locallistactivity_033))
            return
        }
        val source = AudioPlaylistSource.localFolder(folderName, audioOnlyFilter)
        AudioPlayerService.startQueue(
            context = activity,
            tracks = tracks,
            startIndex = 0,
            source = source,
            tryResume = !shuffle,
            initialMode = if (shuffle) PlayQueueMode.SHUFFLE else null,
            openPlayerUi = true
        )
    }

    /** 单条本地缓存视频/纯音频进入手表听歌模式（多 P 自动带子层）。 */
    fun listenSingleLocalVideo(video: LocalVideo) {
        if (OptionalFeatures.isOfflineInteractionCache(activity, video.title, video.externalRoot)) {
            MsgUtil.showMsg("互动视频请在缓存页直接点开游玩")
            return
        }
        val entry = LocalPlaylistEntry.build(
            video.title, video.pageList, video.videoFileList, video.danmakuFileList, video.cover
        )
        val track = entry?.let { toLocalAudioTrack(it, !video.externalRoot.isNullOrEmpty()) }
        if (track == null) {
            MsgUtil.showMsg(activity.getString(R.string.uitext_locallistactivity_033))
            return
        }
        val list = if (track.subTracks.size > 1) track.subTracks else listOf(track)
        val source = AudioPlaylistSource.localFolder(video.title, LocalAudioOnlyPolicy.isAudioOnly(video))
        AudioPlayerService.startQueue(
            context = activity,
            tracks = list,
            startIndex = 0,
            source = source,
            tryResume = true,
            openPlayerUi = true
        )
    }

    /**
     * 纯音频缓存连播：只把这一夹里「只有音轨」的条目串成一条队列。
     *
     * 缓存里的音乐以前只能一条条点、播完就停；给一条队列才谈得上听歌（反馈 #220 / #324）。
     * 判据见 [LocalAudioOnlyPolicy]：夹里混着视频时不会把视频也拉进来，只挑纯音频那几条。
     *
     * @param shuffle 为 true 时先打乱再起播（每点一次重新洗牌）
     */
    fun playAudioOnlyCollection(folderName: String, shuffle: Boolean) {
        val picked = ArrayList<LocalPlaylistEntry>()
        for (i in folderIndices(folderName)) {
            val v = videoList.getOrNull(i) ?: continue
            if (v.folderName.orEmpty() != folderName) continue
            if (OptionalFeatures.isOfflineInteractionCache(activity, v.title, v.externalRoot)) continue
            if (!LocalAudioOnlyPolicy.isAudioOnly(v)) continue
            val entry = LocalPlaylistEntry.build(
                v.title, v.pageList, v.videoFileList, v.danmakuFileList, v.cover
            ) ?: continue
            picked.add(entry)
        }
        if (picked.isEmpty()) {
            Logu.w("cache-page", "仅音频连播没有可用条目 folder=" + folderName)
            MsgUtil.showMsg(activity.getString(R.string.uitext_locallistactivity_033))
            return
        }
        if (shuffle) picked.shuffle()
        Logu.i(
            "cache-page",
            "仅音频" + (if (shuffle) "随机" else "连播") + " folder=" + folderName + " 首数=" + picked.size
        )
        startLocalCollection(folderName, picked, 0)
    }

    /**
     * 本地合集起播：缓存页所有「一夹连播」入口都从这里走。
     *
     * 收在一处是因为多 P 连播与纯音频连播要的 extras 完全一样（local_playlist /
     * local_playlist_title / audio_track_url / audio_only），漏一个就是「点了没反应」
     * 或「仅音频按视频模式起播」这类反馈（#307 / #325）。
     */
    private fun startLocalCollection(
        folderName: String,
        entries: ArrayList<LocalPlaylistEntry>,
        startIndex: Int
    ) {
        if (entries.isEmpty()) {
            MsgUtil.showMsg(activity.getString(R.string.uitext_locallistactivity_033))
            return
        }
        val startPageIndex = startIndex.coerceIn(0, entries.size - 1)
        // 根层每一条都有至少一页（LocalPlaylistEntry.build 已过滤），起播取它的第一页
        val startMedia = entries[startPageIndex].mediaAt(0)
        if (startMedia == null) {
            MsgUtil.showMsg(activity.getString(R.string.uitext_locallistactivity_033))
            return
        }
        // 构建 PlayerData。根层的 pagenames 是各条标题（= 选集卡片与自动连播用的「集」），
        // 换条时读哪个文件由 local_playlist 里那条自己的 mediaAt 决定。
        val playerData = PlayerData(PlayerData.TYPE_LOCAL)
        playerData.title = activity.getString(R.string.uitext_locallistactivity_035, folderName)
        // 起播地址必须跟 currentPageIndex 走同一个下标（反馈 #51）：原先固定取 [0]，
        // 点第 2 条时选集高亮在第 2 条、实际播的却是第 1 条
        playerData.videoUrl = startMedia.videoFile
        playerData.danmakuUrl = startMedia.danmakuFile
        playerData.pagenames = entries.mapTo(ArrayList()) { it.title }
        // cids 只给连播队列占位：本地条目没有 cid，填 0 即可（队列项里 aid 才是身份）。
        // 留空的话 playlistQueueItems 直接返回空表，缓存文件夹里就没有队列，
        // 「随机 / 倒序 / 单曲循环」也就永远用不上（反馈 #220 要的正是这几种）
        playerData.cids = ArrayList(entries.map { 0L })
        playerData.currentPageIndex = startPageIndex

        try {
            val player = PlayerApi.jumpToPlayer(playerData)
            // 根层条目表：播放器靠它判断「这条有几个P / 能否进入分P 层」并换到正确的文件
            player.putExtra(LocalPlaylistEntry.EXTRA_LOCAL_PLAYLIST, entries)
            // 合集标题另传一份纯文件夹名：playerData.title 带「合集」后缀，只适合播放页标题
            player.putExtra(LocalPlaylistEntry.EXTRA_LOCAL_PLAYLIST_TITLE, folderName)
            // DASH 未合并的缓存：主文件只有视频轨，起播这一页的声音在这条外部音轨里
            if (startMedia.audioFile.isNotEmpty()) {
                player.putExtra("audio_track_url", startMedia.audioFile)
            }
            // 纯音频缓存（下载时只留了音轨）必须显式告诉播放器：不然按视频模式起播，
            // 用户看到的是一块没有画面的黑屏（控制台反馈 #325）
            if (LocalAudioOnlyPolicy.isAudioOnlyFile(startMedia.videoFile)) {
                player.putExtra("audio_only", true)
            }
            activity.startActivity(player)
            Logu.i(
                "cache-page",
                "本地合集起播 folder=" + folderName + " 条数=" + entries.size +
                        " 起播下标=" + startPageIndex + " 文件=" + startMedia.videoFile
            )
            MsgUtil.showMsg(
                activity.getString(R.string.uitext_locallistactivity_032, folderName, entries.size)
            )
        } catch (e: Exception) {
            MsgUtil.err(e)
        }
    }

    /**
     * 合集起播失败时的降级：改播点中的那一条，并留下可诊断的日志（反馈 #307）。
     *
     * 以前三种失败都只弹一句提示就停在原地，用户看到的就是「点了没反应 / 被弹回」；
     * 而合集是「夹内连播」的附加能力，构不出来不该连单条都播不了。
     * 只有点中那条自己也不可用（下标越界）时，才沿用原来的提示放弃。
     */
    private fun fallbackToSingle(startVideoIdx: Int, reasonRes: Int, detail: String) {
        Logu.w("cache-page", "虚拟合集起播失败，降级单条：" + detail + " start=" + startVideoIdx)
        if (startVideoIdx < 0 || startVideoIdx >= videoList.size || !playSingleFallback(startVideoIdx)) {
            MsgUtil.showMsg(activity.getString(reasonRes))
            return
        }
    }

    /** 缓存文件夹内或缓存根目录直接点底栏「听全部」。 */
    fun listenCurrentPageAll() {
        val folderName = currentFolder()
        if (folderName.isNotEmpty()) {
            listenFolderInAudioPlayer(folderName, audioOnlyFilter = false, shuffle = false)
            return
        }
        val tracks = buildAudioTracks(videoList)
        if (tracks.isEmpty()) {
            MsgUtil.showMsg(activity.getString(R.string.uitext_locallistactivity_033))
            return
        }
        val source = AudioPlaylistSource.localFolder(activity.getString(R.string.audio_all_local_cache_title), false)
        AudioPlayerService.startQueue(
            context = activity,
            tracks = tracks,
            startIndex = 0,
            source = source,
            tryResume = true,
            openPlayerUi = true
        )
    }

    fun buildAudioTracks(videos: List<LocalVideo>): List<AudioTrack> {
        val tracks = ArrayList<AudioTrack>(videos.size)
        for (v in videos) {
            if (OptionalFeatures.isOfflineInteractionCache(activity, v.title, v.externalRoot)) continue
            val entry = LocalPlaylistEntry.build(
                v.title, v.pageList, v.videoFileList, v.danmakuFileList, v.cover
            ) ?: continue
            val track = toLocalAudioTrack(entry, !v.externalRoot.isNullOrEmpty()) ?: continue
            tracks.add(track)
        }
        return tracks
    }
}
