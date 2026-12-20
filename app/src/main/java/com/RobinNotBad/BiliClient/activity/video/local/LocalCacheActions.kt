package com.RobinNotBad.BiliClient.activity.video.local

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.model.VideoMeta
import com.RobinNotBad.BiliClient.player.audio.AudioTrack
import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import com.RobinNotBad.BiliClient.util.CacheChangeSignal
import com.RobinNotBad.BiliClient.util.CachePageSources
import com.RobinNotBad.BiliClient.util.CacheSegmentFetcher
import com.RobinNotBad.BiliClient.util.DanmakuFileFetcher
import com.RobinNotBad.BiliClient.util.FolderManager
import com.RobinNotBad.BiliClient.util.LocalAudioOnlyPolicy
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.SerialTaskQueue
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.UiText
import com.RobinNotBad.BiliClient.util.VideoMetaManager
import java.io.File

/** 单条/批量的缓存维护与多选操作；复用页面的串行任务队列和刷新回调。 */
internal class LocalCacheActions(
    private val activity: LocalListActivity,
    private val cacheTasks: SerialTaskQueue,
    private val videoList: List<LocalVideo>,
    private val selectedFolderNames: Set<String>,
    private val selectedVideoTitles: Set<String>,
    private val currentFolder: () -> String,
    private val readVideoMeta: (LocalVideo) -> VideoMeta,
    private val videoDirectory: (LocalVideo) -> File,
    private val deleteVideoFiles: (LocalVideo) -> File?,
    private val confirmMigrate: (List<LocalVideo>) -> Unit,
    private val buildAudioTracks: (List<LocalVideo>) -> List<AudioTrack>,
    private val exitSelectionMode: () -> Unit,
    private val markFolderPageDirty: () -> Unit,
    private val refresh: () -> Unit,
) {
    private fun selectedVideos(): List<LocalVideo> = videoList.filter { it.title in selectedVideoTitles }

    fun updateDanmaku(videoIndex: Int) {
        if (videoIndex < 0 || videoIndex >= videoList.size) return
        val video = videoList[videoIndex]

        MsgUtil.showMsg(UiText.of("正在更新弹幕..."))
        cacheTasks.execute {
            // 读元数据也放在后台；缺少信息时沿用原来的专用提示，不走异常提示。
            val meta = readVideoMeta(video)
            if (meta.aid <= 0 || meta.cid <= 0) {
                activity.runOnUiThread {
                    if (!activity.isFinishing && !activity.isDestroyed) MsgUtil.showMsg(UiText.of("缺少视频信息，无法更新弹幕"))
                }
                return@execute
            }
            try {
                if (updateDanmakuFor(video)) {
                    activity.runOnUiThread {
                        if (!activity.isFinishing && !activity.isDestroyed) MsgUtil.showMsg(UiText.of("弹幕更新成功"))
                    }
                } else {
                    activity.runOnUiThread {
                        if (!activity.isFinishing && !activity.isDestroyed) MsgUtil.showMsg(UiText.of("弹幕地址获取失败"))
                    }
                }
            } catch (e: Exception) {
                activity.runOnUiThread {
                    if (!activity.isFinishing && !activity.isDestroyed) MsgUtil.showMsg(UiText.fmt("弹幕更新失败: %1\$s", e.message))
                }
            }
        }
    }

    /**
     * 把一条缓存的弹幕拉到本地（合集连每个分 P 一起更新），成功返回 true。
     *
     * 单条菜单与批量更新共用：自身不切线程、不弹提示，异常原样抛给调用方决定怎么报。
     * 返回 false 只有一种情况——线上取不到弹幕地址（对应旧实现的「弹幕地址获取失败」）。
     */
    private fun updateDanmakuFor(video: LocalVideo): Boolean {
        val meta = readVideoMeta(video)
        if (meta.aid <= 0 || meta.cid <= 0) {
            throw IllegalStateException(UiText.of("缺少视频信息，无法更新弹幕"))
        }

        val playerData = PlayerData()
        playerData.aid = meta.aid
        playerData.cid = meta.cid
        playerData.qn = meta.qn
        PlayerApi.getVideo(playerData, true)

        val danmakuUrl = playerData.danmakuUrl
        if (danmakuUrl.isEmpty()) return false

        // 下载弹幕到本地（外部条目按它自己的根算：写进对方目录是不允许的，调用方已经拦下了）
        val videoDir = videoDirectory(video)
        val danmakuFile = File(videoDir, DownloadPathSpec.FILE_DANMAKU)
        downloadDanmakuFile(danmakuUrl, danmakuFile)

        // 更新合集内的每个分页
        if (video.pageList != null && video.pageList!!.isNotEmpty()) {
            for (i in 0 until video.pageList!!.size) {
                val pageName = video.pageList!![i]
                // 混合来源的合集（反馈 #217）：外部分支里那几页写不得——那是在别人的数据上动手，
                // 只更新落在本机根下的页
                if (CachePageSources.rootOfPage(video, i).isNotEmpty()) continue
                val pageDir = File(videoDir, pageName)
                val pageDanmakuFile = File(pageDir, DownloadPathSpec.FILE_DANMAKU)

                val pagePlayerData = PlayerData()
                pagePlayerData.aid = meta.aid
                // 使用cid列表（如果有的话）
                pagePlayerData.cid = meta.cid
                pagePlayerData.qn = meta.qn
                PlayerApi.getVideo(pagePlayerData, true)

                if (pagePlayerData.danmakuUrl.isNotEmpty()) {
                    downloadDanmakuFile(pagePlayerData.danmakuUrl, pageDanmakuFile)
                }
            }
        }
        return true
    }

    private fun downloadDanmakuFile(url: String, file: File) {
        // 统一走 DanmakuFileFetcher：非 2xx 时 404/412 的错误页会被当成弹幕正文写进 danmaku.xml，
        // 用户看到的是「更新成功」但播放时依旧没有弹幕 —— 和下载服务里的审计 M11-f 是同一类坑，
        // 现在失败即抛 IOException、由上层提示「弹幕更新失败」（调研清单第 1 条收口 4 份副本）。
        DanmakuFileFetcher.fetchToFile(url, file)
    }

    private data class SegmentUpdateSummary(
        val hasValidTarget: Boolean,
        val anySucceeded: Boolean,
        val extCount: Int,
        val viewPointCount: Int,
    )

    fun updateSegments(videoIndex: Int) {
        if (videoIndex < 0 || videoIndex >= videoList.size) return
        val video = videoList[videoIndex]

        MsgUtil.showMsg(activity.getString(R.string.msg_cache_segments_updating))
        cacheTasks.execute {
            val summary = try {
                updateSegmentsFor(video)
            } catch (_: Exception) {
                SegmentUpdateSummary(hasValidTarget = true, anySucceeded = false, extCount = 0, viewPointCount = 0)
            }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                when {
                    !summary.hasValidTarget ->
                        MsgUtil.showMsg(activity.getString(R.string.msg_cache_segments_missing_meta))
                    !summary.anySucceeded ->
                        MsgUtil.showMsg(activity.getString(R.string.msg_cache_segments_failed))
                    summary.extCount == 0 && summary.viewPointCount == 0 ->
                        MsgUtil.showMsg(activity.getString(R.string.msg_cache_segments_updated_empty))
                    else ->
                        MsgUtil.showMsg(
                            activity.getString(
                                R.string.msg_cache_segments_updated,
                                summary.extCount,
                                summary.viewPointCount
                            )
                        )
                }
            }
        }
    }

    /**
     * 拉取并落盘一条缓存的片段标记（可选功能给的标注 + B站官方分段 `view_points`）。
     *
     * 多 P / 番剧多集逐页读各自子目录的 `.video_meta.json`（每页有自己的 cid，番剧每集连 aid 也不同），
     * 并跳过外部分支的只读页，避免改动对方目录。
     */
    private fun updateSegmentsFor(video: LocalVideo): SegmentUpdateSummary {
        val videoDir = videoDirectory(video)
        val pages = video.pageList
        if (pages.isNullOrEmpty()) {
            val meta = VideoMetaManager.readMeta(videoDir)
            if (meta.aid <= 0L || meta.cid <= 0L) {
                return SegmentUpdateSummary(hasValidTarget = false, anySucceeded = false, extCount = 0, viewPointCount = 0)
            }
            val isPgc = meta.downloadType == DownloadPathSpec.TYPE_VIDEO_PGC || meta.mediaId > 0L || meta.epid > 0L
            val result = CacheSegmentFetcher.fetchAndSave(videoDir, meta.aid, meta.cid, isPgc)
            return SegmentUpdateSummary(
                hasValidTarget = true,
                anySucceeded = result.anySucceeded,
                extCount = result.extCount,
                viewPointCount = result.viewPointCount,
            )
        }

        val entryMeta = readVideoMeta(video)
        var hasValidTarget = false
        var anySucceeded = false
        var totalExt = 0
        var totalViewPoints = 0
        for (i in 0 until pages.size) {
            if (CachePageSources.rootOfPage(video, i).isNotEmpty()) continue
            val pageDir = File(videoDir, pages[i])
            val pageMeta = VideoMetaManager.readMeta(pageDir)
            val pageAid = if (pageMeta.aid > 0L) pageMeta.aid else entryMeta.aid
            val pageCid = pageMeta.cid
            if (pageAid <= 0L || pageCid <= 0L) continue
            hasValidTarget = true
            val pageIsPgc = pageMeta.downloadType == DownloadPathSpec.TYPE_VIDEO_PGC ||
                pageMeta.mediaId > 0L ||
                pageMeta.epid > 0L ||
                entryMeta.downloadType == DownloadPathSpec.TYPE_VIDEO_PGC ||
                entryMeta.mediaId > 0L
            val result = CacheSegmentFetcher.fetchAndSave(pageDir, pageAid, pageCid, pageIsPgc)
            if (result.anySucceeded) {
                anySucceeded = true
                totalExt += result.extCount
                totalViewPoints += result.viewPointCount
            }
        }
        return SegmentUpdateSummary(
            hasValidTarget = hasValidTarget,
            anySucceeded = anySucceeded,
            extCount = totalExt,
            viewPointCount = totalViewPoints,
        )
    }

    /** 「操作」菜单：按勾中的是文件夹还是视频给不同入口；混选直接拦下来。 */
    fun showBatchMenu() {
        val count = selectedVideoTitles.size + selectedFolderNames.size
        if (count == 0) {
            MsgUtil.showMsg(UiText.of("先选几条吧~"))
            return
        }
        if (selectedVideoTitles.isNotEmpty() && selectedFolderNames.isNotEmpty()) {
            MsgUtil.showMsg(UiText.of("文件夹和视频不能一起操作，先取消一种"))
            return
        }

        val inFolder = currentFolder().isNotEmpty()
        // 勾选里混了外部条目：它们唯一能做的就是「迁移到本应用」（见 LocalVideo.externalRoot），
        // 所以菜单第一条按需给出来，其余批量操作照旧只作用于本机条目
        val externalSelected = if (selectedFolderNames.isEmpty()) {
            selectedVideos().filter { !it.externalRoot.isNullOrEmpty() }
        } else {
            emptyList()
        }
        val ops = ArrayList<Pair<String, () -> Unit>>()
        var dangerIdx = -1
        if (selectedFolderNames.isNotEmpty()) {
            ops.add(activity.getString(R.string.audio_entry_add_to_queue) to { addSelectedFoldersToAudioQueue() })
            dangerIdx = ops.size
            ops.add(UiText.of("拆散文件夹") to { confirmBatchDisband() })
        } else {
            ops.add(activity.getString(R.string.audio_entry_add_to_queue) to { addSelectedVideosToAudioQueue() })
            if (externalSelected.isNotEmpty()) {
                ops.add(
                    UiText.fmt("迁移到本应用（%1\$d 条）", externalSelected.size) to {
                        confirmMigrate(externalSelected)
                    }
                )
            }
            dangerIdx = ops.size
            ops.add(UiText.of("删除视频") to { confirmBatchDelete() })
            // 纯音频条目没有弹幕可更新（反馈 #325）；只要勾选里有一条带画面，这项就还留着
            if (selectedVideos().any { !LocalAudioOnlyPolicy.isAudioOnly(it) }) {
                ops.add(UiText.of("更新弹幕") to { performBatchUpdateDanmaku() })
            }
            if (selectedVideos().any { it.externalRoot.isNullOrEmpty() }) {
                ops.add(activity.getString(R.string.cache_update_segments) to { performBatchUpdateSegments() })
            }
            ops.add(
                (if (inFolder) UiText.of("移出文件夹") else UiText.of("添加到文件夹")) to {
                    if (inFolder) performBatchRemoveFromFolder() else showBatchMoveDialog()
                }
            )
        }
        val danger = if (dangerIdx >= 0) setOf(dangerIdx) else emptySet()

        TerminalDialog.menu(
            activity,
            UiText.fmt("已选 %1\$d 项", count),
            ops.map { it.first },
            danger = danger
        ) { which ->
            ops.getOrNull(which)?.second?.invoke()
        }.show()
    }

    private fun addSelectedVideosToAudioQueue() {
        val tracks = buildAudioTracks(selectedVideos())
        com.RobinNotBad.BiliClient.ui.audio.AudioQueuePickerHelper.showAddToQueueDialog(activity, tracks) {
            exitSelectionMode()
        }
    }

    private fun addSelectedFoldersToAudioQueue() {
        val names = selectedFolderNames.toSet()
        val matched = videoList.filter { it.folderName in names }
        val tracks = buildAudioTracks(matched)
        com.RobinNotBad.BiliClient.ui.audio.AudioQueuePickerHelper.showAddToQueueDialog(activity, tracks) {
            exitSelectionMode()
        }
    }

    // ---------- 批量删除 ----------

    private fun confirmBatchDelete() {
        val count = selectedVideoTitles.size
        if (count == 0) return
        TerminalDialog.confirm(
            activity,
            UiText.of("删除视频"),
            UiText.fmt("确定删除选中的 %1\$d 个视频吗？此操作不可恢复。", count),
            UiText.of("删除")
        ) {
            performBatchDelete()
        }.show()
    }

    private fun performBatchDelete() {
        val videos = selectedVideos()
        if (videos.isEmpty()) return
        // 外部条目只读（见 LocalVideo.externalRoot）：整批都是外部的就当没这回事，混选里跳过它们，
        // 免得「删除」按到别的分支的数据上、对方还不知道
        val targets = videos.filter { it.externalRoot.isNullOrEmpty() }
        val skipped = videos.size - targets.size
        if (targets.isEmpty()) {
            MsgUtil.showMsgLong(activity.getString(R.string.msg_cache_external_readonly))
            return
        }
        cacheTasks.execute {
            var ok = 0
            var failed = 0
            for (video in targets) {
                if (deleteVideoFiles(video) == null) ok++ else failed++
            }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                exitSelectionMode()
                markFolderPageDirty()
                refresh()
                when {
                    failed == 0 && skipped == 0 -> MsgUtil.showMsg(UiText.fmt("已删除 %1\$d 条", ok))
                    failed == 0 -> MsgUtil.showMsg(
                        activity.getString(R.string.msg_cache_deleted_skipped_external, ok, skipped)
                    )
                    skipped == 0 -> MsgUtil.showMsgLong(UiText.fmt("已删除 %1\$d 条，%2\$d 条失败", ok, failed))
                    else -> MsgUtil.showMsgLong(
                        activity.getString(R.string.msg_cache_deleted_failed_skipped_external, ok, failed, skipped)
                    )
                }
            }
        }
    }

    // ---------- 批量更新弹幕 ----------

    private fun performBatchUpdateDanmaku() {
        // 外部目录只读：更新弹幕要往对方目录写 danmaku.xml，与删除同一口径，跳过
        val videos = selectedVideos().filter { it.externalRoot.isNullOrEmpty() }
        if (videos.isEmpty()) return
        MsgUtil.showMsg(UiText.of("正在更新弹幕..."))
        cacheTasks.execute {
            var ok = 0
            var failed = 0
            for (video in videos) {
                try {
                    if (updateDanmakuFor(video)) ok++ else failed++
                } catch (_: Exception) {
                    failed++
                }
            }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                exitSelectionMode()
                refresh()
                if (failed == 0) {
                    MsgUtil.showMsg(UiText.of("弹幕更新成功"))
                } else {
                    MsgUtil.showMsgLong(UiText.fmt("弹幕更新完成：成功 %1\$d 个，失败 %2\$d 个", ok, failed))
                }
            }
        }
    }

    // ---------- 批量更新片段标记 ----------

    private fun performBatchUpdateSegments() {
        // 外部目录只读：片段标记要写入视频目录的 segments.json，与更新弹幕同一口径，跳过外部条目
        val videos = selectedVideos().filter { it.externalRoot.isNullOrEmpty() }
        if (videos.isEmpty()) {
            MsgUtil.showMsg(activity.getString(R.string.msg_cache_segments_batch_skipped_external))
            return
        }
        MsgUtil.showMsg(activity.getString(R.string.msg_cache_segments_batch_updating, videos.size))
        cacheTasks.execute {
            var ok = 0
            var failed = 0
            for (video in videos) {
                try {
                    if (updateSegmentsFor(video).anySucceeded) ok++ else failed++
                } catch (_: Exception) {
                    failed++
                }
            }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                exitSelectionMode()
                if (failed == 0) {
                    MsgUtil.showMsg(activity.getString(R.string.msg_cache_segments_batch_done, ok))
                } else {
                    MsgUtil.showMsgLong(activity.getString(R.string.msg_cache_segments_batch_partial, ok, failed))
                }
            }
        }
    }

    // ---------- 批量移动到文件夹 / 移出文件夹 ----------

    private fun showBatchMoveDialog() {
        // 外部条目只读（见 LocalVideo.externalRoot）：文件夹记录是按标题存的，把对方的标题写进来
        // 只会在本机凭空造出一条「夹里有、列表里没有」的记录，以后同名的本机视频还会被它拽进夹里
        val externalTitles = videoList.filter { !it.externalRoot.isNullOrEmpty() }.map { it.title }.toSet()
        val titles = selectedVideoTitles.filter { !externalTitles.contains(it) }
        if (titles.isEmpty()) {
            MsgUtil.showMsgLong(activity.getString(R.string.msg_cache_external_move_blocked))
            return
        }

        cacheTasks.execute {
            val folders = FolderManager.getAllFolders()
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (folders.isEmpty()) {
                    MsgUtil.showMsg(UiText.of("请先创建文件夹"))
                    return@runOnUiThread
                }
                val folderNames = folders.map {
                    UiText.fmt("%1\$s (%2\$d个视频)", it.name, it.getVideoCount())
                }
                // 同单条：menu 无选中态，当前所在位置（未分类）写进标题。
                TerminalDialog.menu(
                    activity,
                    activity.getString(R.string.text_cache_move_to_folder_title, UiText.of("未分类视频")),
                    folderNames
                ) { which ->
                    val target = folders.getOrNull(which) ?: return@menu
                    cacheTasks.execute {
                        for (title in titles) FolderManager.addVideoToFolder(title, target.name)
                        CacheChangeSignal.markChanged()
                        activity.runOnUiThread {
                            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                            exitSelectionMode()
                            markFolderPageDirty()
                            refresh()
                            MsgUtil.showMsg(UiText.fmt("已移动到「%1\$s」", target.name))
                        }
                    }
                }.show()
            }
        }
    }

    private fun performBatchRemoveFromFolder() {
        val titles = selectedVideoTitles.toList()
        if (titles.isEmpty()) return
        cacheTasks.execute {
            for (title in titles) FolderManager.removeVideoFromFolder(title)
            CacheChangeSignal.markChanged()
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                exitSelectionMode()
                markFolderPageDirty()
                refresh()
                MsgUtil.showMsg(UiText.of("已移出文件夹"))
            }
        }
    }

    // ---------- 批量拆散文件夹 ----------

    private fun confirmBatchDisband() {
        val count = selectedFolderNames.size
        if (count == 0) return
        TerminalDialog.confirm(
            activity,
            UiText.of("拆散文件夹"),
            UiText.fmt("确定拆散选中的 %1\$d 个文件夹吗？视频会移回未分类区域。", count),
            UiText.of("拆散")
        ) {
            performBatchDisband()
        }.show()
    }

    private fun performBatchDisband() {
        val names = selectedFolderNames.toList()
        if (names.isEmpty()) return
        cacheTasks.execute {
            for (name in names) FolderManager.deleteFolder(name)
            CacheChangeSignal.markChanged()
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                exitSelectionMode()
                // 文件夹行只在顶层出现，拆散期间不可能正停在某个被拆的夹里，这里不用 exitFolder
                refresh()
                MsgUtil.showMsg(UiText.of("文件夹已拆散"))
            }
        }
    }
}
