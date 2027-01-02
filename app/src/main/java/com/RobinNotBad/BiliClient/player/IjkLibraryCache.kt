package com.RobinNotBad.BiliClient.player

import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/** 只在系统库目录缺失或加载失败时进入。安装包升级不会清空 filesDir。 */
internal object IjkLibraryCache {
    fun extract(apk: File, abi: String, dir: File): File {
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) throw IOException("创建播放库目录失败")
        val marker = File(dir, ".complete")
        ZipFile(apk).use { zip ->
            val entries = PlayerNativeLibPolicy.NATIVE_LIB_FILES.associateWith { name ->
                zip.getEntry("lib/$abi/$name")?.takeIf { it.size > 0 && it.crc >= 0 }
                    ?: throw IOException("安装包缺少有效的 $abi/$name")
            }
            // 即使新旧库长度相同，也要识别升级。旧版空标记只触发一次重解压。
            val stamp = entries.values.joinToString("\n") { "${it.name}:${it.size}:${it.crc}" }
            if (marker.isFile && marker.canRead() && marker.readText() == stamp &&
                entries.all { (name, entry) ->
                    File(dir, name).let { it.isFile && it.canRead() && it.length() == entry.size }
                }) return dir
            if (marker.exists() && !marker.delete()) throw IOException("清理旧播放库标记失败")
            for ((name, entry) in entries) {
                val tmp = File.createTempFile(name, ".tmp", dir)
                try {
                    zip.getInputStream(entry).use { input -> tmp.outputStream().use { input.copyTo(it) } }
                    if (tmp.length() != entry.size) throw IOException("解压不完整：$name")
                    tmp.setReadable(true, true)
                    tmp.setExecutable(true, true)
                    val target = File(dir, name)
                    if (!tmp.renameTo(target)) {
                        // renameTo 在目标已存在时并非所有实现都会覆盖（Windows 就会失败）；
                        // 先删旧文件再换一次。缓存目录丢了下次进这里会重新解压。
                        target.delete()
                        if (!tmp.renameTo(target)) throw IOException("替换失败：$name")
                    }
                } finally {
                    tmp.delete()
                }
            }
            marker.writeText(stamp)
        }
        return dir
    }
}
