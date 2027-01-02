package com.RobinNotBad.BiliClient.activity.reply

import java.io.File

/** 只向接收方交付已完整写好的文件。公开相册发布后无需保留私有副本。 */
internal object ReplyCardFiles {
    const val DIRECTORY = "terminal/reply-cards"
    enum class Destination { SHARE, GALLERY, DOCUMENT }

    fun destination(save: Boolean, sdk: Int) = when {
        !save -> Destination.SHARE
        sdk >= 29 -> Destination.GALLERY
        else -> Destination.DOCUMENT
    }

    fun stage(cache: File, destination: Destination, write: (File) -> Unit, publish: (File) -> String?): File {
        val dir = File(cache, DIRECTORY)
        check(dir.isDirectory || dir.mkdirs())
        // 分享面板返回时目标应用可能还在读文件，次日再次生成时清理。
        val cutoff = System.currentTimeMillis() - 86400000L
        dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        val png = File.createTempFile("ReBili-", ".png", dir)
        var keep = false
        try {
            write(png)
            check(png.length() > 0)
            if (destination == Destination.GALLERY) checkNotNull(publish(png))
            keep = destination != Destination.GALLERY
            return png
        } finally {
            if (!keep) png.delete()
        }
    }
}
