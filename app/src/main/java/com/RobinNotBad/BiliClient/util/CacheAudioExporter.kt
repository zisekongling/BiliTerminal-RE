package com.RobinNotBad.BiliClient.util

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * 把已缓存的音频导出到公共音乐目录（Download/Re-BiliTerminal/Music/）。
 *
 * 为什么是「导出」而不是「直接下一个 MP3」：缓存里存的是 DASH 音轨重封装出来的 audio.m4a，
 * 换成真 MP3 要带一个编码器库（体积 + 许可 + 手表 CPU 全都要付代价），本条先按上游的描述
 * 把「音频 + 封面 + 歌词」三样一起搬出去，格式仍然是 m4a（26.12.05 用户选定，见任务 C1）。
 *
 * 原缓存一个字都不动：导出只是复制，删不删由用户在缓存页自己决定。
 *
 * 两条写入路径按系统版本分（与 [ApkDownloadStore] 同一套路）：
 * Android 10+ 走 MediaStore.Downloads，写公共目录不需要任何权限；Android 9 及以下只能裸写
 * getExternalStoragePublicDirectory，需要 WRITE_EXTERNAL_STORAGE，没有权限就只是导出失败。
 *
 * 单页失败不抛：一集出错不该让整套导出停下，失败数报给调用方去提示。
 */
object CacheAudioExporter {

    private const val TAG = "音频导出"

    /** 公共下载目录下的子目录（上游口径）。 */
    const val SUB_DIR = "Re-BiliTerminal/Music"

    /** MediaStore 的 RELATIVE_PATH 口径：必须以 Download/ 开头、以 / 结尾。 */
    const val RELATIVE_PATH = "Download/" + SUB_DIR + "/"

    /** 展示给用户的相对路径。 */
    const val DISPLAY_DIR = "Download/" + SUB_DIR

    private const val MIME_AUDIO = "audio/mp4"
    private const val MIME_COVER = "image/jpeg"
    private const val MIME_LRC = "text/plain"

    /** 挑歌词优先认这几个语种，都没有再退到「文件名带 zh」、最后按名字取第一个。 */
    private val PREFERRED_LANGS = listOf("zh-CN", "zh-Hans", "ai-zh", "zh")

    /** 一次导出的统计：成功几页、带上封面几份、带上歌词几份、失败几页。 */
    class Result(val exported: Int, val coverCount: Int, val lrcCount: Int, val failed: Int)

    /**
     * 从缓存条目里挑出「有 audio.m4a 的那几页」的目录。
     *
     * 用 audio.m4a 判断而不是用「是不是纯音频」：DASH 双文件（video.mp4 + audio.m4a）的普通视频
     * 同样能把音轨导出来——用户要的是「这首歌」，不要求当初下载时选的是仅音频。
     * 合并后的视频没有独立音轨，自然不会出现在这里（这是当前能力的边界，不多解释）。
     */
    fun audioPageDirs(videoFileList: List<String>?): List<File> {
        if (videoFileList.isNullOrEmpty()) return emptyList()
        val dirs = LinkedHashSet<File>()
        for (path in videoFileList) {
            if (!LocalAudioOnlyPolicy.isAudioOnlyFile(path)) continue
            val parent = File(path).parentFile ?: continue
            dirs.add(parent)
        }
        return ArrayList(dirs)
    }

    /**
     * 逐页导出。pageDirs 由 [audioPageDirs] 给出，pageList 是分P 名（可为空）。
     * 文件名主干由 [AudioExportNaming.baseName] 算，多 P 自动拼上分P 名。
     */
    fun export(context: Context, title: String?, pageList: List<String>?, pageDirs: List<File>): Result {
        if (pageDirs.isEmpty()) return Result(0, 0, 0, 0)
        val by = context.getString(R.string.app_name)
        var exported = 0
        var coverCount = 0
        var lrcCount = 0
        var failed = 0
        for (index in pageDirs.indices) {
            val dir = pageDirs[index]
            val audio = File(dir, DownloadPathSpec.FILE_AUDIO)
            if (!audio.isFile) {
                failed++
                continue
            }
            val base = AudioExportNaming.baseName(title, pageList?.getOrNull(index), index, pageDirs.size)
            val saved = writeTo(context, base + ".m4a", MIME_AUDIO) { out ->
                audio.inputStream().use { input -> input.copyTo(out) }
            }
            if (!saved) {
                failed++
                continue
            }
            exported++
            val cover = File(dir, DownloadPathSpec.FILE_COVER)
            if (cover.isFile && writeTo(context, base + ".jpg", MIME_COVER) { out ->
                    cover.inputStream().use { input -> input.copyTo(out) }
                }
            ) {
                coverCount++
            }
            val lrc = buildLrc(dir, title, by)
            if (lrc != null && writeTo(context, base + ".lrc", MIME_LRC) { out ->
                    out.write(lrc.toByteArray(Charsets.UTF_8))
                }
            ) {
                lrcCount++
            }
        }
        Logu.i(TAG, "导出完成：音频 " + exported + "，封面 " + coverCount + "，歌词 " + lrcCount + "，失败 " + failed)
        return Result(exported, coverCount, lrcCount, failed)
    }

    /** 把缓存里的字幕转成 LRC；没有字幕、字幕坏掉都返回 null（不算失败，只是没有歌词）。 */
    private fun buildLrc(dir: File, title: String?, by: String?): String? {
        val file = pickSubtitleFile(File(dir, DownloadPathSpec.DIR_SUBTITLES)) ?: return null
        val subtitles = try {
            PlayerApi.getSubtitle(file)
        } catch (t: Throwable) {
            Logu.w(TAG, "字幕解析失败：" + file.name + " " + t.message)
            return null
        }
        if (subtitles.isNullOrEmpty()) return null
        val lines = ArrayList<AudioExportNaming.LrcLine>(subtitles.size)
        for (subtitle in subtitles) {
            val content = subtitle?.content ?: continue
            if (content.isBlank()) continue
            lines.add(AudioExportNaming.LrcLine(subtitle.from, content))
        }
        if (lines.isEmpty()) return null
        return AudioExportNaming.lrcText(title, by, lines)
    }

    /** 字幕目录里挑一份：先按语种精确匹配，再退「带 zh」，最后按名字取第一个。 */
    private fun pickSubtitleFile(dir: File): File? {
        val files = dir.listFiles { file -> file.isFile && file.name.endsWith(".json", true) }
            ?.toList()
            .orEmpty()
        if (files.isEmpty()) return null
        for (lang in PREFERRED_LANGS) {
            val hit = files.firstOrNull { it.name.equals(lang + ".json", true) }
            if (hit != null) return hit
        }
        val zh = files.firstOrNull { it.name.contains("zh", true) }
        if (zh != null) return zh
        return files.minByOrNull { it.name }
    }

    /** 按系统版本选写入路径。 */
    private fun writeTo(context: Context, fileName: String, mime: String, write: (OutputStream) -> Unit): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            writeViaMediaStore(context, fileName, mime, write)
        } else {
            writeViaPublicDir(context, fileName, mime, write)
        }
    }

    /**
     * Android 10+：先登记成 pending 再写，写完转正；写失败就把这条空记录删掉，
     * 免得音乐库里留一堆 0 字节的「歌曲」。同名先删一次，重复导出才是覆盖而不是攒（1）（2）。
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun writeViaMediaStore(context: Context, fileName: String, mime: String, write: (OutputStream) -> Unit): Boolean {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        try {
            resolver.delete(
                collection,
                MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + "=?",
                arrayOf(fileName, RELATIVE_PATH)
            )
        } catch (t: Throwable) {
            Logu.w(TAG, "清理同名文件失败：" + t.message)
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_PATH)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri: Uri = try {
            resolver.insert(collection, values)
        } catch (t: Throwable) {
            Logu.e(TAG, "登记文件失败：" + fileName + " " + t.message)
            return false
        } ?: return false
        var ok = false
        try {
            val output = resolver.openOutputStream(uri) ?: throw IOException("openOutputStream 返回 null")
            output.use { out ->
                write(out)
                out.flush()
            }
            ok = true
        } catch (t: Throwable) {
            Logu.e(TAG, "写入失败：" + fileName + " " + t.message)
        }
        if (ok) {
            try {
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            } catch (t: Throwable) {
                Logu.w(TAG, "收尾失败：" + fileName + " " + t.message)
            }
        } else {
            try {
                resolver.delete(uri, null, null)
            } catch (ignored: Throwable) {
                // 删不掉也不过是留个空壳
            }
        }
        return ok
    }

    /** Android 9 及以下：直接写公共下载目录，写完扫一次媒体库（不扫的话部分文件管理器看不到新文件）。 */
    @Suppress("DEPRECATION")
    private fun writeViaPublicDir(context: Context, fileName: String, mime: String, write: (OutputStream) -> Unit): Boolean {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), SUB_DIR)
        if (!dir.exists() && !dir.mkdirs()) {
            Logu.w(TAG, "建不出目录：" + dir.absolutePath)
            return false
        }
        val target = File(dir, fileName)
        return try {
            target.outputStream().use { out ->
                write(out)
                out.flush()
            }
            try {
                MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mime), null)
            } catch (t: Throwable) {
                Logu.w(TAG, "扫描媒体库失败：" + t.message)
            }
            true
        } catch (t: Throwable) {
            Logu.e(TAG, "写入失败：" + target.name + " " + t.message)
            try {
                target.delete()
            } catch (ignored: Throwable) {
                // 没权限时连删都删不掉，忽略
            }
            false
        }
    }
}
