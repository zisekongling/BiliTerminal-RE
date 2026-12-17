package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.model.LocalPageMedia
import com.RobinNotBad.BiliClient.model.LocalPlaylistEntry

/** 根列表、内层分 P 与旧三条对齐路径列表的文件选择，不负责切换播放器。 */
internal object PlayerLocalPageFiles {
    fun fromFolder(playlist: List<LocalPlaylistEntry>, layerIndex: Int, pageIndex: Int): LocalPageMedia? {
        val entry = playlist.getOrNull(if (layerIndex >= 0) layerIndex else pageIndex) ?: return null
        return entry.mediaAt(if (layerIndex >= 0) pageIndex else 0)
    }

    fun fromFlatLists(
        pageIndex: Int,
        videoFiles: List<String>?,
        danmakuFiles: () -> List<String>?,
        audioFiles: () -> List<String>?,
    ): LocalPageMedia? {
        if (videoFiles == null || pageIndex !in videoFiles.indices) return null
        val danmaku = danmakuFiles()
        val audio = audioFiles()
        return LocalPageMedia(
            videoFile = videoFiles[pageIndex],
            audioFile = audio?.getOrElse(pageIndex) { "" } ?: "",
            danmakuFile = danmaku?.getOrElse(pageIndex) { "" } ?: "",
        )
    }
}
