package com.RobinNotBad.BiliClient.service.download

import java.io.File

/** 取消只删除传输器的工作文件，不递归删除目录，以免误删旧成品、备份或用户文件。 */
internal object SerialPageCleanup {
    private val part = Regex("""video_seg[0-9]+[.]part([.]done)?""")

    fun clean(dir: File): Boolean {
        if (!dir.exists()) return true
        val files = dir.listFiles() ?: return false
        var ok = true
        for (file in files) {
            val name = file.name
            val base = name.removeSuffix(DownloadPathSpec.SUFFIX_RESUME)
            val temporary = base == DownloadPathSpec.FILE_VIDEO_TMP || base == DownloadPathSpec.FILE_AUDIO_TMP ||
                part.matches(base) || name == DownloadPathSpec.FILE_DOWNLOADING ||
                name == DownloadPathSpec.FILE_VIDEO_MERGING
            if (temporary && !file.delete() && file.exists()) ok = false
        }
        return ok
    }
}
