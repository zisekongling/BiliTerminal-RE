package com.RobinNotBad.BiliClient.activity.reply

import java.io.File
import java.io.OutputStream

/** 生成一次，查看、分享、保存均借用同一张原图。退出或取消选文件时接收方可能仍在读取。 */
internal object ReplyCardFiles {
    const val DIRECTORY = "terminal/reply-cards"
    private val fileName = Regex("ReBili-[0-9A-Za-z_-]+\\.png")

    fun useGallery(sdk: Int) = sdk >= 29

    /** 查看器只接收内部文件名，不能通过 Intent 指定任意路径或网址。 */
    fun resolve(cache: File, name: String?): File? {
        if (name == null || !fileName.matches(name)) return null
        val file = File(File(cache, DIRECTORY), name)
        return file.takeIf { it.isFile && it.length() > 0 }
    }

    fun stage(cache: File, write: (File) -> Unit): File {
        val dir = File(cache, DIRECTORY)
        check(dir.isDirectory || dir.mkdirs())
        val cutoff = System.currentTimeMillis() - 86400000L
        dir.listFiles()?.filter { fileName.matches(it.name) && it.lastModified() < cutoff }
            ?.forEach { it.delete() }
        val png = File.createTempFile("ReBili-", ".png", dir)
        var complete = false
        try {
            write(png)
            check(png.length() > 0)
            complete = true
            return png
        } finally {
            if (!complete) png.delete()
        }
    }

    fun publish(file: File, insert: (File) -> String?) {
        checkNotNull(insert(file))
    }

    fun copyDocument(file: File, open: () -> OutputStream?) {
        file.inputStream().use { input ->
            checkNotNull(open()).use { output -> input.copyTo(output) }
        }
    }
}
