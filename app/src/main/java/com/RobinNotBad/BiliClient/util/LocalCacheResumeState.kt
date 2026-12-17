package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.LocalPlaylistEntry
import com.RobinNotBad.BiliClient.model.LocalVideo
import java.io.File

/** 缓存卡片的逐页进度及派生标记。只处理已经映射到缓存条目的媒体路径，不访问磁盘。 */
internal object LocalCacheResumeState {
    data class Progress(val positionMs: Long, val durationMs: Long)

    fun replace(video: LocalVideo, candidates: List<LocalResumeMarkPolicy.Candidate>) {
        val mark = LocalResumeMarkPolicy.pick(candidates)
        video.resumeCandidates = candidates.toList()
        video.resumeMs = mark?.positionMs ?: 0L
        video.resumeDurationMs = mark?.durationMs ?: 0L
        video.resumePageIndex = mark?.pageIndex ?: -1
    }

    /** 单文件和多 P 都按真实媒体目录匹配，不拿标题/P 名跨缓存根套进度。 */
    fun update(video: LocalVideo, updates: Map<String, Progress>): Boolean {
        val files = video.videoFileList.orEmpty()
        if (files.isEmpty() || updates.isEmpty()) return false
        fun progressOf(path: String): Progress? =
            updates[CachePathResolver.normalizePath(File(path).parent)]

        val pages = video.pageList.orEmpty()
        if (pages.size <= 1) {
            val progress = progressOf(files.first()) ?: return false
            val candidates = listOfNotNull(LocalResumeMarkPolicy.ofSingle(progress.positionMs, progress.durationMs))
            if (candidates == video.resumeCandidates) return false
            replace(video, candidates)
            return true
        }
        // 先过滤无关条目，避免为整张缓存表都构建分 P 映射。
        if (files.none { progressOf(it) != null }) return false
        val entry = LocalPlaylistEntry.build(video.title, pages, files, video.danmakuFileList, video.cover)
            ?: return false
        val candidates = video.resumeCandidates.associateBy { it.pageIndex }.toMutableMap()
        for (i in 0 until entry.pageCount()) {
            val media = entry.mediaAt(i) ?: continue
            val progress = progressOf(media.videoFile) ?: continue
            val pageIndex = pages.indexOf(entry.pageNames[i])
            if (pageIndex < 0) continue
            val candidate = LocalResumeMarkPolicy.ofPage(pageIndex, progress.positionMs, progress.durationMs)
            if (candidate != null) candidates[pageIndex] = candidate else candidates.remove(pageIndex)
        }
        val ordered = candidates.values.sortedBy { it.pageIndex }
        if (ordered == video.resumeCandidates) return false
        replace(video, ordered)
        return true
    }

    /** 同步已打开的列表，只有显示标记真的发生变化的对象需要重绑。 */
    fun applyToRows(videos: List<LocalVideo>, updates: Map<String, Progress>): List<LocalVideo> =
        videos.filter { video ->
            val oldIndex = video.resumePageIndex
            val oldPosition = video.resumeMs
            val oldDuration = video.resumeDurationMs
            update(video, updates) &&
                (oldIndex != video.resumePageIndex || oldPosition != video.resumeMs ||
                    oldDuration != video.resumeDurationMs)
        }
}
