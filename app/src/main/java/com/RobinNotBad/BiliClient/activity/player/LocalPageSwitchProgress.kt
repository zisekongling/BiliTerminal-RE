package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.model.LocalPageMedia
import java.io.File

/** 切页前同步保存旧页，再取目标断点。两步同序时，切到同一文件也不会读到刚被覆盖的旧进度。 */
internal object LocalPageSwitchProgress {
    data class Prepared(val media: LocalPageMedia, val directory: File, val historyMs: Long)

    fun prepare(
        media: LocalPageMedia?,
        previousReady: Boolean,
        autoAdvance: Boolean,
        resumeEnabled: Boolean,
        savePrevious: () -> Unit,
        readTarget: (File) -> Long,
    ): Prepared? {
        if (media == null || media.videoFile.isBlank()) return null
        val target = File(media.videoFile).absoluteFile
        val directory = target.parentFile ?: return null
        if (!runCatching { target.isFile && target.canRead() }.getOrDefault(false)) return null
        if (previousReady) savePrevious()
        return Prepared(media, directory, if (!autoAdvance && resumeEnabled) readTarget(directory) else 0L)
    }
}
