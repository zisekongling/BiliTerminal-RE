package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.VideoMeta
import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import org.json.JSONObject
import java.io.File

/**
 * 视频元数据管理器，负责单个视频的 .video_meta.json 文件读写
 */
object VideoMetaManager {

    private const val META_FILE = ".video_meta.json"

    /**
     * 获取视频元数据文件
     */
    private fun getMetaFile(videoFolder: File): File {
        return File(videoFolder, META_FILE)
    }

    /**
     * 读取视频元数据
     */
    @JvmStatic
    fun readMeta(videoFolder: File): VideoMeta {
        val metaFile = getMetaFile(videoFolder)
        if (!metaFile.exists()) {
            // 尝试从 .quality 文件读取补充信息
            val meta = VideoMeta()
            val qualityFile = File(videoFolder, ".quality")
            if (qualityFile.exists()) {
                try {
                    val qnStr = qualityFile.readText().trim()
                    if (qnStr != "audio_only") {
                        meta.qn = qnStr.toIntOrNull() ?: 0
                    }
                } catch (_: Exception) {}
            }
            return meta
        }

        return try {
            val content = metaFile.readText()
            if (content.isBlank()) VideoMeta()
            else VideoMeta.fromJson(JSONObject(content))
        } catch (e: Exception) {
            VideoMeta()
        }
    }

    /**
     * 按**缓存条目**读元数据：条目目录自己带着 aid 就用它，没有就从分 P 子目录里找一份补上。
     *
     * ## 为什么需要
     *
     * 多 P / 合集的元数据是写在**每个分 P 子目录**里的（`根/父/子/.video_meta.json`），
     * 而缓存列表把整部合集当一个条目、条目目录是 `根/父`（见 [CachePathResolver] 的类注释：
     * 「多 P 合集有子目录……缓存列表把整部合集当一个条目，它的目录是 <根>/<标题>」）。
     * 这个父目录里从来没有元数据，于是 [readMeta] 返回一份空 meta、aid=0，
     * 详情页那边只认 aid，于是弹「缺少视频信息，无法跳转详情页」——这就是「部分缓存跳不进详情」。
     *
     * ## 为什么只借 aid
     *
     * cid 是**每页自己的**。把它一起借过来会让「更新弹幕」把第 1 页的弹幕写进每一页
     * （见 `LocalListActivity.updateDanmakuFor`：它只读一份条目 meta，然后对每页写同一个 danmakuUrl）。
     * 所以这里 cid 保持条目自己那份（通常是 0），弹幕那条路继续因为 cid 缺失而不动，
     * 与修复前一致，不会凭空换掉用户已有的弹幕文件。
     *
     * ## 番剧 / 影视（多集）怎么借
     *
     * 这类条目的分集 meta 里 downloadType 是 [DownloadPathSpec.TYPE_VIDEO_PGC]，而详情页认的是
     * **整部作品的 media_id**（与 season_id、分集 aid 都是不同号段）。新写侧
     * （[com.RobinNotBad.BiliClient.service.download.DownloadRepository.saveEntryBangumi]）会把
     * media_id 直接写进条目；老缓存条目是空的，这里「分集里有什么就借什么」：
     * 借 media_id / epid，同时把条目 downloadType 也标成 PGC —— 缓存页据此知道这是番剧条目，
     * 不会拿分集的 aid 去开投稿视频的清晰度页（见 LocalListActivity.switchQuality）；
     * aid 仍照旧借上来，留给「番剧详情跳不过去时退回稿件详情」这条退路。
     *
     * @param entryDir 条目目录（单文件条目就是视频目录，多 P 是合集父目录）
     * @param pageNames 多 P 的分 P 子目录名（[com.RobinNotBad.BiliClient.model.LocalVideo.pageList]）；
     *        单文件条目为空，此时等同于 [readMeta]
     */
    @JvmStatic
    fun readEntryMeta(entryDir: File, pageNames: Collection<String>?): VideoMeta {
        val entry = readMeta(entryDir)
        if (entry.aid > 0L || entry.mediaId > 0L || pageNames.isNullOrEmpty()) return entry

        for (name in pageNames) {
            if (name.isEmpty()) continue
            val page = readMeta(File(entryDir, name))
            if (page.aid <= 0L && page.mediaId <= 0L) continue
            if (page.downloadType == DownloadPathSpec.TYPE_VIDEO_PGC) {
                entry.downloadType = DownloadPathSpec.TYPE_VIDEO_PGC
                if (page.mediaId > 0L) entry.mediaId = page.mediaId
                if (page.epid > 0L) entry.epid = page.epid
            }
            entry.aid = page.aid
            break
        }
        return entry
    }

    /**
     * 保存视频元数据
     */
    @JvmStatic
    @Synchronized
    fun saveMeta(videoFolder: File, meta: VideoMeta) {
        try {
            val metaFile = getMetaFile(videoFolder)
            metaFile.writeText(meta.toJson().toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * 读取本地视频的续播位置（毫秒，已按 [LocalVideoProgress] 归一化）。0 表示从头播。
     *
     * 本地视频没有服务端历史可读，进度就存在每视频目录的 `.video_meta.json` 里，
     * 所以文件夹重命名/移动时进度会跟着走（见 `FolderManager`）。
     */
    @JvmStatic
    fun readResumeMs(videoFolder: File): Long = readResumeMark(videoFolder)?.get(0) ?: 0L

    /**
     * 读「上次看到」标记：`[归一化后的位置, 当时的总时长]`（毫秒）；没有可续播位置时返回 null。
     *
     * 与 [readResumeMs] 读同一份数据、走同一条判定（[LocalVideoProgress.resumeTargetMs]），
     * 多带一个总时长只是为了让列表能显示「12:34 / 45:10」——播放器要 seek 的仍是第一个值。
     */
    @JvmStatic
    fun readResumeMark(videoFolder: File): LongArray? =
        readResumeCandidate(videoFolder, 0)?.let { longArrayOf(it.positionMs, it.durationMs) }

    /** 选集只标实际仍有媒体文件的行，不把只剩元数据的目录当成一集。 */
    internal fun readResumePage(mediaPath: String, pageIndex: Int): LocalResumeMarkPolicy.Candidate? {
        if (mediaPath.isEmpty()) return null
        val media = File(mediaPath)
        if (!media.isFile) return null
        return media.parentFile?.let { readResumeCandidate(it, pageIndex) }
    }

    private fun readResumeCandidate(videoFolder: File, pageIndex: Int): LocalResumeMarkPolicy.Candidate? {
        return try {
            val meta = readMeta(videoFolder)
            LocalResumeMarkPolicy.ofPage(pageIndex, meta.progressMs, meta.durationMs)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 落盘本地视频的播放位置。
     *
     * 与 [saveMeta] 一样是整份重写，但**必须先读旧 meta 再合并**：直接 new 一份会把
     * 画质列表、folderName、aid/cid 全冲掉。进度写 0 表示"从头/已看完"，
     * 同时把 durationMs 归零（没有可续播位置时留一个旧时长只会误导下次的判断）。
     */
    @JvmStatic
    @Synchronized
    fun saveProgress(videoFolder: File, positionMs: Long, durationMs: Long) {
        try {
            val target = LocalVideoProgress.progressToSave(positionMs, durationMs)
            val meta = readMeta(videoFolder)
            // 位置与时长都没变就不重复写盘（周期落盘会一直调到这里）
            if (meta.progressMs == target && (target == 0L || meta.durationMs == durationMs)) return
            meta.progressMs = target
            meta.durationMs = if (target > 0L) durationMs else 0L
            saveMeta(videoFolder, meta)
            // 同步更新共享索引中的续播标记，回到缓存页可 0ms 刷新显示而不必整盘重扫
            CacheIndexStore.updateProgressInMemory(videoFolder.absolutePath, positionMs, durationMs)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * 更新视频的文件夹归属。
     *
     * 按「缓存根 / 目录名」找目录，找不到就直接返回（**什么都不写**）。调用方如果手上已有真实目录
     * （外置卷、目录名与标题不同、根目录刚换过），必须用 [updateFolderNameIn]：靠这条路径写不进去时，
     * 归属只剩 `.folders_info.json` 里那一份，于是夹卡有数字、夹内为空（反馈 #254）。
     */
    @JvmStatic
    fun updateFolderName(videoDirName: String, folderName: String) {
        updateFolderNameIn(File(FileUtil.getVideoDownloadPath(), videoDirName), folderName)
    }

    /**
     * 更新视频的文件夹归属，目录由调用方给准（反馈 #254 的自愈路径用这个）。
     *
     * 与 [updateFolderName] 的差别只有「怎么找目录」：这里直接用传进来的 [videoFolder]，
     * 不再假设它长在「缓存根 / 目录名」上。目录不存在时同样什么都不做。
     */
    @JvmStatic
    @Synchronized
    fun updateFolderNameIn(videoFolder: File, folderName: String) {
        try {
            if (!videoFolder.isDirectory) return

            val meta = readMeta(videoFolder)
            meta.folderName = folderName
            meta.title = videoFolder.name
            saveMeta(videoFolder, meta)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * 更新视频的aid和cid（用于API调用）
     */
    @JvmStatic
    fun updateVideoIds(videoDirName: String, aid: Long, cid: Long) {
        try {
            val videoFolder = File(FileUtil.getVideoDownloadPath(), videoDirName)
            if (!videoFolder.exists()) return

            val meta = readMeta(videoFolder)
            meta.aid = aid
            meta.cid = cid
            saveMeta(videoFolder, meta)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * 更新视频画质
     */
    @JvmStatic
    fun updateQuality(videoDirName: String, qn: Int) {
        try {
            val videoFolder = File(FileUtil.getVideoDownloadPath(), videoDirName)
            if (!videoFolder.exists()) return

            val meta = readMeta(videoFolder)
            meta.qn = qn
            saveMeta(videoFolder, meta)

            // 同时更新 .quality 文件以保持兼容性
            val qualityFile = File(videoFolder, ".quality")
            qualityFile.writeText(qn.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * 获取视频所属文件夹名称
     */
    @JvmStatic
    fun getFolderName(videoDirName: String): String {
        try {
            val videoFolder = File(FileUtil.getVideoDownloadPath(), videoDirName)
            if (!videoFolder.exists()) return ""

            val meta = readMeta(videoFolder)
            return meta.folderName
        } catch (e: Exception) {
            return ""
        }
    }
}
