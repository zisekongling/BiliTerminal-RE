package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import java.io.File

/**
 * 判断一条缓存是不是纯音频（下载时只留了音轨，没有画面）。
 *
 * 为什么单独抽出来：这个判断散在缓存列表、选集页、续播还原、播放器切页四处，
 * 以前都写成 path.endsWith("audio.m4a")。散着写就有三处漏判——文件夹里起播仅音频、
 * 切到下一首时不重算模式、菜单里给仅音频条目摆「更新弹幕」/「切换分辨率」（控制台反馈 #325）。
 *
 * 判据只认文件名本身：DASH 双文件（video.mp4 + audio.m4a）是「视频 + 独立音轨」，
 * 有画面，不算纯音频；多 P 合集只要还有一页带画面就不算。
 */
object LocalAudioOnlyPolicy {

    /** 这一份文件是不是纯音频（audio.m4a）；路径可以是绝对路径或只有文件名，空值一律 false。 */
    fun isAudioOnlyFile(path: String?): Boolean {
        if (path.isNullOrEmpty()) return false
        return File(path).name == DownloadPathSpec.FILE_AUDIO
    }

    /**
     * 这条缓存是不是「整条都只有声音」——每一页的主文件都是 audio.m4a。
     *
     * 空列表、null、只要有一页是视频文件，都算 false：宁可多给一个按钮，也不要让用户点进
     * 一个把视频当音频播的入口。
     */
    fun isAudioOnly(video: LocalVideo?): Boolean {
        val files = video?.videoFileList ?: return false
        var count = 0
        for (file in files) {
            if (file.isNullOrEmpty()) continue
            if (!isAudioOnlyFile(file)) return false
            count++
        }
        return count > 0
    }

    /** 一组缓存里纯音频的有几条（给文件夹菜单算「连播（N 首）」用）。 */
    fun countAudioOnly(videos: List<LocalVideo>?): Int {
        if (videos.isNullOrEmpty()) return 0
        var count = 0
        for (video in videos) {
            if (isAudioOnly(video)) count++
        }
        return count
    }
}
