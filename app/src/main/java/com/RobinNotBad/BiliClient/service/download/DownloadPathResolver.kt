package com.RobinNotBad.BiliClient.service.download

import com.RobinNotBad.BiliClient.model.VideoInfo
import com.RobinNotBad.BiliClient.model.VideoMeta
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.VideoMetaManager
import java.io.File

/**
 * 标题只用于显示，不能证明目录归属。保留身份明确的旧目录；新目录给完整 ID 留足空间。
 * 解析、建目录和写入首份元数据共用一把进程锁；锁内不查数据库、不取流。
 */
object DownloadPathResolver {
    private const val MAX_NAME_LENGTH = 85
    private val lock = Any()

    /** 与 PlayerApi 入队时一致：单 P 直接落在条目目录，多 P 定位到指定页。 */
    fun resolve(info: VideoInfo, page: Int): File {
        val child = if (info.cids.size == 1) null else info.pagenames[page]
        return resolve(info.title, child, info.aid, info.cids[page])
    }

    /** 只读解析：不认领任何已有的空目录、无主成品或损坏的元数据。 */
    @JvmStatic
    fun resolve(title: String, child: String?, aid: Long, cid: Long, downloadType: String = ""): File =
        synchronized(lock) {
            if (child.isNullOrEmpty()) {
                choose(FileUtil.getVideoDownloadPath(), title, "__bili_${aid}_$cid") { owns(it, aid, cid) }
            } else {
                val parent = resolveParent(title, aid, downloadType = downloadType)
                resolvePage(parent, child, aid, cid)
            }
        }

    /** 批量计算页序时只解析一次父目录。 */
    internal fun resolvePage(parent: File, child: String, aid: Long, cid: Long): File = synchronized(lock) {
        choose(parent, child, "__bili_cid_$cid") { owns(it, aid, cid) }
    }

    /** 普通多 P 按 aid 共用父目录；番剧各集 aid 不同，按季标题共享 PGC 条目。 */
    @JvmStatic
    fun resolveParent(title: String, aid: Long = 0L, cid: Long = 0L, downloadType: String = ""): File =
        synchronized(lock) {
            val pgc = downloadType == DownloadPathSpec.TYPE_VIDEO_PGC
            val suffix = if (pgc) "__bili_pgc" else "__bili_$aid"
            choose(FileUtil.getVideoDownloadPath(), title, suffix) { ownsParent(it, title, aid, pgc) }
        }

    @JvmStatic
    fun prepareSingle(title: String, aid: Long, cid: Long, qn: Int, downloadType: String): File =
        synchronized(lock) {
            val folder = resolve(title, null, aid, cid, downloadType)
            prepare(folder, title, aid, cid, qn, downloadType)
        }

    /** 自动/账号批量任务不能接管手动任务的已有目录，即便身份相同。 */
    internal fun prepareNewSingle(title: String, aid: Long, cid: Long, qn: Int, downloadType: String): Boolean =
        synchronized(lock) {
            val folder = resolve(title, null, aid, cid, downloadType)
            if (folder.exists()) return@synchronized false
            prepare(folder, title, aid, cid, qn, downloadType)
            true
        }

    @JvmStatic
    fun preparePage(
        parentTitle: String, childTitle: String, aid: Long, cid: Long, qn: Int, downloadType: String
    ): File = synchronized(lock) {
        require(aid > 0 && cid > 0 && childTitle.isNotEmpty())
        val parent = prepareParent(parentTitle, aid, downloadType)
        val page = resolvePage(parent, childTitle, aid, cid)
        prepare(page, childTitle, aid, cid, qn, downloadType)
    }

    /** 写页序或分集前必须先确权父目录，不能先 mkdir 再等待第一集填充身份。 */
    internal fun prepareParent(title: String, aid: Long, downloadType: String = ""): File = synchronized(lock) {
        val pgc = downloadType == DownloadPathSpec.TYPE_VIDEO_PGC
        require(pgc || aid > 0)
        val parent = resolveParent(title, aid, downloadType = downloadType)
        if (!parent.exists()) check(parent.mkdirs())
        if (!File(parent, ".video_meta.json").exists()) {
            val meta = VideoMeta().apply {
                this.title = title
                if (pgc) this.downloadType = DownloadPathSpec.TYPE_VIDEO_PGC else this.aid = aid
            }
            VideoMetaManager.saveMeta(parent, meta)
        }
        check(ownsParent(parent, title, aid, pgc))
        parent
    }

    /** 缓存页与入队线程并行，两边必须在同一把锁内创建和补齐同一个季条目。 */
    internal fun saveBangumiEntry(title: String, mediaId: Long, epid: Long, aid: Long) = synchronized(lock) {
        if (mediaId <= 0) return@synchronized
        val parent = prepareParent(title, aid, DownloadPathSpec.TYPE_VIDEO_PGC)
        DownloadRepository.saveEntryBangumi(parent, mediaId, epid, aid)
        check(VideoMetaManager.readMeta(parent).mediaId == mediaId)
    }

    /** 只校验传入的固定目录，不在替换成品时另找一处落盘。 */
    @JvmStatic
    fun owns(folder: File?, aid: Long, cid: Long): Boolean = synchronized(lock) {
        if (folder == null || aid <= 0 || cid <= 0 || !folder.isDirectory) return@synchronized false
        val meta = VideoMetaManager.readMeta(folder)
        meta.aid == aid && meta.cid == cid
    }

    private fun prepare(folder: File, title: String, aid: Long, cid: Long, qn: Int, downloadType: String): File {
        require(aid > 0 && cid > 0)
        check(if (folder.exists()) owns(folder, aid, cid) else folder.mkdirs())
        DownloadRepository.saveVideoMeta(folder, title, aid, cid, qn, downloadType)
        // saveMeta 会吞掉 I/O 异常，必须读回确认，才能写标记、画质以及提交队列行。
        check(owns(folder, aid, cid))
        File(folder, DownloadPathSpec.FILE_DOWNLOADING).createNewFile()
        File(folder, DownloadPathSpec.FILE_QUALITY).writeText(
            MultiPageCacheQuality.qualityFileContent(qn, downloadType == DownloadPathSpec.TYPE_AUDIO_ONLY)
        )
        return folder
    }

    private fun ownsParent(folder: File, title: String, aid: Long, pgc: Boolean): Boolean {
        if (!folder.isDirectory) return false
        if (File(folder, ".video_meta.json").exists()) {
            val meta = VideoMetaManager.readMeta(folder)
            if (meta.cid > 0) return false // 同 aid 的单 P 叶目录也不能拿来当父目录
            return if (pgc) meta.downloadType == DownloadPathSpec.TYPE_VIDEO_PGC &&
                (meta.title.isNullOrEmpty() || meta.title == title)
            else aid > 0 && meta.aid == aid && meta.downloadType != DownloadPathSpec.TYPE_VIDEO_PGC
        }
        // 旧版多 P 只给子目录写元数据。父级无成品且已有分 P 身份一致时，兼容原地续传。
        if (File(folder, DownloadPathSpec.FILE_VIDEO).exists() || File(folder, DownloadPathSpec.FILE_AUDIO).exists()) return false
        val children = folder.listFiles()?.filter { it.isDirectory } ?: return false
        return children.isNotEmpty() && children.all {
            val page = VideoMetaManager.readMeta(it)
            page.cid > 0 && if (pgc) page.downloadType == DownloadPathSpec.TYPE_VIDEO_PGC
            else aid > 0 && page.aid == aid && page.downloadType != DownloadPathSpec.TYPE_VIDEO_PGC
        }
    }

    private inline fun choose(root: File, displayName: String, suffix: String, matches: (File) -> Boolean): File {
        val base = FileUtil.stringToFile(displayName).takeUnless { it.isEmpty() || it == "." || it == ".." } ?: "video"
        val legacy = File(root, base)
        if (matches(legacy)) return legacy
        var index = 1
        while (true) {
            val tail = if (index == 1) suffix else "${suffix}_$index"
            val prefix = base.take(MAX_NAME_LENGTH - tail.length).dropLastWhile { it.isHighSurrogate() }
            val candidate = File(root, prefix + tail)
            if (!candidate.exists() || matches(candidate)) return candidate
            index++
        }
    }
}
