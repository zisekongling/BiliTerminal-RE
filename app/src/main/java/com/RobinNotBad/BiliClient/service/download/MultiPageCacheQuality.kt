package com.RobinNotBad.BiliClient.service.download

/**
 * 多 P 缓存批量入队时「这一批是视频还是纯音频」的唯一口径。
 *
 * 写成纯函数是给单测守的：下载表 `download_type` 与页目录 `.quality` 两处必须同口径，
 * 而扫描缓存目录的那一侧靠 `.quality` 里的 audio_only 字面量认出纯音频条目——
 * 任何一处写错，缓存页就会把一条纯音频当成视频（或反过来）。
 */
object MultiPageCacheQuality {

    /** 投稿视频普通下载的 download_type 字面量，与 PlayerApi.startDownloading 保持一致。 */
    const val DOWNLOAD_TYPE_VIDEO = "video"

    /** 下载表 `download_type` 列：纯音频写 audio_only（下载时走仅音频取流分支），其余仍是投稿视频。 */
    fun downloadType(audioOnly: Boolean): String =
        if (audioOnly) DownloadPathSpec.TYPE_AUDIO_ONLY else DOWNLOAD_TYPE_VIDEO

    /**
     * 页目录 `.quality` 的内容：纯音频写字面量（qn 不参与，页面上的「已下载」判定与扫描都认它），
     * 其余仍写 qn 数字——老缓存就是这么存的。
     */
    fun qualityFileContent(qn: Int, audioOnly: Boolean): String =
        if (audioOnly) DownloadPathSpec.TYPE_AUDIO_ONLY else qn.toString()
}
