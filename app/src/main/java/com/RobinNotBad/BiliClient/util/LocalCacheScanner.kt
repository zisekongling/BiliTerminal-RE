package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import java.io.File

/**
 * 把一个缓存目录读成 [LocalVideo]：**缓存页与「继续播放」共用同一份扫描实现**。
 *
 * ## 为什么抽出来（反馈 #324）
 *
 * 「继续播放」以前只认 aid/cid/epid，缓存视频根本进不去这个入口；要让它也能续播，还原时必须
 * 从**目录**现场重建条目（播放器要的是 videoUrl / 分 P 列表 / 仅音频标记，不是 aid）。这套重建
 * 逻辑原本整段长在 LocalListActivity.scanVideos 里：判据、分 P 折叠、画质文案、时长登记全缠在
 * Activity 的字段上，别处用不了，也不好放 JVM 单测。
 *
 * 所以这里只做**搬移**，行为与抽出来之前逐条对齐：
 *
 * - 「目录里有没有能播的东西」「是不是还在下载」一律问 [CacheMediaPolicy]（与「已下载」提示同源，反馈 #164）；
 * - 合集页顺序按 [PageOrderStore] 排（反馈 #98），老缓存没有 .page_order.json 时原样返回扫描顺序；
 * - 时长先读 [LocalDurationStore] 的索引，读不到就登记成 [DurationProbe] 交回调用方后台补。
 *
 * 扫描期间的三个副作用**不在这里收尾**，而是作为结果交回调用方：
 *
 * 1. 时长探测：探针里带着**对象身份**，调用方探回来时要按身份在它自己的列表里找回条目；
 * 2. DASH 双文件重封装：只登记本机根上的目录（外部根只读，见 [LocalVideo.externalRoot]）；
 * 3. 合并临时文件转正：改名会真的改盘面，所以照旧只在 externalRoot == null 时做。
 *
 * 续播进度（26.11.29，反馈 #324）：顺带读每页目录的 .video_meta.json，把归一化后的位置填进
 * [LocalVideo.resumeMs] / resumeDurationMs / resumePageIndex，供列表画「[上次看到]」。
 * 一个目录多花一次 readMeta（几 KB 的 JSON），扫完在日志里记一条耗时，L1 拿它判断要不要改懒读。
 */
object LocalCacheScanner {

    /** 日志标签沿用缓存页原来的 cache-page，L1 看日志时口径不变。 */
    private const val TAG = "cache-page"

    /**
     * 一条待探测时长的缓存文件。
     *
     * @param video 扫描出来的那条条目。探回来时按**对象身份**在调用方的列表里找回它
     *        （列表可能已被重扫换掉，见 LocalListActivity.fillDurations），不能用标题或下标
     * @param pageIndex 第几页（单文件条目恒为 0）
     * @param file 真正要读的那份媒体文件（DASH 双文件时是视频流）
     * @param persist false = 这一页在别的分支的缓存根上，只许进私有索引，一个字节都不能往那边写
     */
    class DurationProbe(
        val video: LocalVideo,
        val pageIndex: Int,
        val file: File,
        val persist: Boolean
    )

    /**
     * 一次扫描的产物。
     *
     * @param videos 扫出来的条目，与改动前 videoList 里追加的那批是**同一批对象**（探针按身份找它）
     * @param durationProbes 还没探到时长的文件，调用方拿去后台补
     * @param audioRepairDirs DASH 双文件、播放只能 1 倍速的目录，调用方拿去后台重封装
     */
    class ScanResult(
        val videos: List<LocalVideo>,
        val durationProbes: List<DurationProbe>,
        val audioRepairDirs: List<File>
    )

    /**
     * 扫一个根目录下的缓存视频。
     *
     * @param root 要扫的根目录（本机下载根，或别的分支的缓存根）
     * @param externalRoot 非空 = 这是别的分支的目录（只读来源）。扫出来的条目记下这个根，
     *        之后删除 / 写元数据 / 写续播都靠它避让，不再按「当前下载根」硬算 —— 那个根跟这条
     *        条目根本没关系。
     * @param onlyTitles 非空 = 只认这些目录名（文件夹页用）。名字按 [FileUtil.stringToFile] 的
     *        口径比较，磁盘上的目录名本来就是清洗过的。
     */
    fun scan(root: File, externalRoot: String? = null, onlyTitles: Collection<String>? = null): ScanResult {
        val videos = ArrayList<LocalVideo>()
        val probes = ArrayList<DurationProbe>()
        val audioRepairs = LinkedHashSet<File>()
        val entries = root.listFiles()
        if (entries == null) {
            Logu.w(TAG, "scanVideos 列目录失败 " + root.absolutePath)
            return ScanResult(emptyList(), emptyList(), emptyList())
        }
        Logu.i(
            TAG, "scanVideos 开始 " + root.absolutePath + " external=" + (externalRoot ?: "-")
                    + " 限定=" + (onlyTitles?.size ?: -1)
        )
        val startedAt = System.currentTimeMillis()
        for (video in entries) {
            // 先按名字过滤，再碰目录状态：白名单外条目不应产生任何 MediaProvider 查询。
            if (!shouldInspectEntry(video.name, onlyTitles)) continue
            if (!video.isDirectory) continue
            scanDir(video, externalRoot, videos, probes, audioRepairs)
        }
        // 耗时日志（反馈 #324）：续播标记是全量读盘的，L1 靠这条判断要不要改成「可见范围懒读」
        Logu.i(
            TAG, "scanVideos 结束 " + root.absolutePath + " 新增=" + videos.size
                    + " 耗时=" + (System.currentTimeMillis() - startedAt) + "ms"
                    + " 带标记=" + videos.count { it.resumeMs > 0L }
        )
        return ScanResult(videos, probes, audioRepairs.toList())
    }

    /** 是否值得读取这个根目录子项的状态；空集合是合法的「一个也不要读」。 */
    internal fun shouldInspectEntry(entryName: String, onlyTitles: Collection<String>?): Boolean =
        onlyTitles == null || FileUtil.stringToFile(entryName) in onlyTitles

    /** 只有已知非空夹在本轮一个也找不到时，才保留旧缓存的全量恢复兜底。 */
    internal fun shouldRecoverFull(onlyTitles: Collection<String>?, scannedCount: Int): Boolean =
        !onlyTitles.isNullOrEmpty() && scannedCount == 0

    /**
     * 只重建**一个**缓存条目，不扫它的兄弟目录。
     *
     * 给「继续播放」还原缓存用：会话里只存目录路径（见 PlaySession 的本地字段），点入口时现场把这
     * 一个目录读回 [LocalVideo]，比把整份条目表塞进会话省得多，也不会因为会话过期就指向一条早已
     * 删掉的缓存。
     *
     * @return null = 目录不在 / 里面没有能播的成品 / 还在下载中（三种都当「这条缓存没了」）
     */
    fun readEntry(videoDir: File, externalRoot: String? = null): LocalVideo? {
        if (!videoDir.isDirectory) return null
        val videos = ArrayList<LocalVideo>()
        scanDir(videoDir, externalRoot, videos, ArrayList(), LinkedHashSet())
        return videos.firstOrNull()
    }

    /**
     * 读一个缓存视频目录（单文件或多 P 合集），结果追加进 [videos]。
     *
     * 与 Activity 版本唯一的语义差异是：原来那处 continue 跳的是「下一个目录」，
     * 作用域收进本函数后变成 return。
     */
    private fun scanDir(
        video: File,
        externalRoot: String?,
        videos: MutableList<LocalVideo>,
        probes: MutableList<DurationProbe>,
        audioRepairs: MutableCollection<File>
    ) {
        Logu.d(TAG, "扫描目录 " + video.absolutePath)
        val localVideo = LocalVideo()
        localVideo.title = video.name
        localVideo.externalRoot = externalRoot
        localVideo.cover = File(video, DownloadPathSpec.FILE_COVER).toString()
        localVideo.pageList = ArrayList()
        localVideo.danmakuFileList = ArrayList()
        localVideo.videoFileList = ArrayList()
        localVideo.sizeList = ArrayList()
        localVideo.qualityList = ArrayList()
        // 每页时长（26.11.29）：与 pageList 同下标，扫描时能直接读到的先填上
        localVideo.durationList = ArrayList()
        // 每页落在哪个根（反馈 #217）：合集可能一半在本机根、一半在别的分支的旧缓存根里
        localVideo.pageRootList = ArrayList()

        val qualityFile = File(video, DownloadPathSpec.FILE_QUALITY)
        val qualityStr = if (qualityFile.exists()) {
            try { qualityFile.readText().trim() } catch (e: Exception) { "" }
        } else ""

        val videoFile = File(video, DownloadPathSpec.FILE_VIDEO)
        val audioFile = File(video, DownloadPathSpec.FILE_AUDIO)
        val danmakuFile = File(video, DownloadPathSpec.FILE_DANMAKU)
        val tempMergeFile = File(video, CacheMediaPolicy.FILE_VIDEO_MERGED_TEMP)

        // 优先使用合并后的视频文件，其次视频流，最后音频流。
        // 认哪些文件名、下载中算不算缓存，统一问 CacheMediaPolicy（反馈 #164：与「已下载」判据同源）
        val dirNames = video.list()?.toList()
        val mediaName = CacheMediaPolicy.pickMediaName(dirNames)
        val mediaFile = when (mediaName) {
            null -> null
            // 合并临时文件存在：能转正就转正（与改动前一致），转不了就当它本身是成品
            CacheMediaPolicy.FILE_VIDEO_MERGED_TEMP ->
                // 外部目录只读：转正就是改别人分支的文件，转不了就当它本身是成品
                if (externalRoot == null && tempMergeFile.renameTo(videoFile)) videoFile else tempMergeFile
            else -> File(video, mediaName)
        }

        if (mediaFile != null) {
            if (CacheMediaPolicy.isDownloading(dirNames)) return

            localVideo.sizeList.add(mediaFile.length())
            // 「按更新时间」排序用（反馈 #94）：没有独立的更新时间字段，取媒体文件 mtime；
            // 0 表示未知，排序时会被当成最旧，不会让新缓存排到后面
            localVideo.lastModified = mediaFile.lastModified()
            localVideo.videoFileList.add(mediaFile.toString())
            localVideo.danmakuFileList.add(danmakuFile.toString())
            // 时长（26.11.29）：先读扫盘索引 / 同目录元数据，都没有就排后台探测
            val mediaSeconds = LocalDurationStore.cachedSeconds(mediaFile)
            localVideo.durationList?.add(mediaSeconds)
            if (mediaSeconds <= 0L) {
                probes.add(DurationProbe(localVideo, 0, mediaFile, externalRoot == null))
            }

            // 如果合并失败，video.mp4和audio.m4a同时存在，把audio.m4a也加入列表供播放器使用
            if (videoFile.exists() && audioFile.exists() && mediaFile == videoFile) {
                localVideo.videoFileList.add(audioFile.toString())
                // 反馈 #231：这种双文件播放时只能 1 倍速，排进后台重封装（外部根只读，绝不排）
                if (externalRoot == null) audioRepairs.add(video)
            }

            // 「仅音频」这条文案与改动前逐字一致（缓存页的画质项，听歌队列也认这个标记）
            if (qualityStr == DownloadPathSpec.TYPE_AUDIO_ONLY || (audioFile.exists() && !videoFile.exists())) {
                localVideo.qualityList.add(UiText.of("仅音频"))
            } else if (qualityStr.isNotEmpty()) {
                val qn = try { qualityStr.toInt() } catch (e: Exception) { 0 }
                val label = LocalVideo.getQualityLabel(qn)
                if (label.isNotEmpty()) localVideo.qualityList.add(label)
            }

            // 续播标记（反馈 #324）：单文件条目只有一页，读这一页的 .video_meta.json 就够
            VideoMetaManager.readResumeMark(video)?.let { mark ->
                localVideo.resumeMs = mark[0]
                localVideo.resumeDurationMs = mark[1]
                localVideo.resumePageIndex = 0
            }

            localVideo.calcTotalSize()
            videos.add(localVideo)
        } else {
            // 合集视频：扫描子目录
            val pages = video.listFiles() ?: return
            // 反馈 #98：子目录的 listFiles() 顺序是文件系统顺序，不保证等于 UP 主发布合集的顺序，
            // 所以缓存完整个合集后「1~10 集」会乱。下载入队时写下的 .page_order.json 才是合集顺序，
            // 这里按它排；老缓存没有该文件时 orderedPages 原样返回扫描顺序（行为与改动前一致）。
            val pageDirs = pages.filter { it.isDirectory }
            val orderedNames = PageOrderStore.orderedPages(
                pageDirs.map { it.name },
                PageOrderStore.read(video)
            )
            val dirByName = pageDirs.associateBy { it.name }
            // 反馈 #164：「这一页缓存好了没有」也走同一套判据（有成品且不在下载中），
            // 不再每页各写一遍 exists() / 标记判断，免得与「已下载」提示走偏
            val scannedPages = CacheMediaPolicy.pagesWithMedia(orderedNames) { name ->
                dirByName[name]?.list()?.toList()
            }
            // 合集里每页各有一份进度，最后按「位置最靠后」挑一页标出来（见 LocalResumeMarkPolicy）
            val resumeCandidates = ArrayList<LocalResumeMarkPolicy.Candidate>()
            for (scannedPage in scannedPages) {
                val page = dirByName[scannedPage.name] ?: continue
                val pageVideoFile = File(page, DownloadPathSpec.FILE_VIDEO)
                val pageAudioFile = File(page, DownloadPathSpec.FILE_AUDIO)
                val pageDanmakuFile = File(page, DownloadPathSpec.FILE_DANMAKU)
                val pageTempMergeFile = File(page, CacheMediaPolicy.FILE_VIDEO_MERGED_TEMP)
                val pageMediaFile = if (scannedPage.mediaName == CacheMediaPolicy.FILE_VIDEO_MERGED_TEMP) {
                    // 合并临时文件存在：能转正就转正，转不了就当它本身是成品
                    // （外部目录只读，绝不动别人分支的文件）
                    if (externalRoot == null && pageTempMergeFile.renameTo(pageVideoFile)) pageVideoFile else pageTempMergeFile
                } else {
                    File(page, scannedPage.mediaName)
                }

                localVideo.pageList.add(page.name)
                // 这一页真正落在哪个根：空串 = 本机下载根，否则是那个外部根。删除、写弹幕、
                // 写续播都按它判断（见 CachePageSources），不再拿整条条目的 externalRoot 一刀切
                localVideo.pageRootList?.add(externalRoot ?: "")
                localVideo.sizeList.add(pageMediaFile.length())
                // 合集取「最近修改的那一页」当更新时间（反馈 #94 的「按更新时间」排序）
                if (pageMediaFile.lastModified() > localVideo.lastModified) {
                    localVideo.lastModified = pageMediaFile.lastModified()
                }
                localVideo.videoFileList.add(pageMediaFile.toString())
                localVideo.danmakuFileList.add(pageDanmakuFile.toString())
                // 每页各自的时长（26.11.29）：合集卡片显示的是这些值的和
                val pageSeconds = LocalDurationStore.cachedSeconds(pageMediaFile)
                localVideo.durationList?.add(pageSeconds)
                if (pageSeconds <= 0L) {
                    probes.add(
                        DurationProbe(localVideo, localVideo.pageList.size - 1, pageMediaFile, externalRoot == null)
                    )
                }

                // 如果合并失败，video.mp4和audio.m4a同时存在，把audio.m4a也加入列表
                if (pageVideoFile.exists() && pageAudioFile.exists() && pageMediaFile == pageVideoFile) {
                    localVideo.videoFileList.add(pageAudioFile.toString())
                    // 反馈 #231：按「这一页」的根判断，本机根才排重封装
                    if (externalRoot == null) audioRepairs.add(page)
                }

                val pageQualityFile = File(page, DownloadPathSpec.FILE_QUALITY)
                if (pageQualityFile.exists()) {
                    try {
                        val pqnStr = pageQualityFile.readText().trim()
                        if (pqnStr == DownloadPathSpec.TYPE_AUDIO_ONLY) {
                            localVideo.qualityList.add(UiText.of("仅音频"))
                        } else {
                            val pqn = pqnStr.toInt()
                            val label = LocalVideo.getQualityLabel(pqn)
                            if (label.isNotEmpty()) localVideo.qualityList.add(label)
                            else localVideo.qualityList.add("")
                        }
                    } catch (_: Exception) { localVideo.qualityList.add("") }
                } else { localVideo.qualityList.add("") }

                // 这一页的续播位置（反馈 #324）；没有可续播位置时 readResumeMark 返回 null
                VideoMetaManager.readResumeMark(page)?.let { mark ->
                    resumeCandidates.add(
                        LocalResumeMarkPolicy.Candidate(localVideo.pageList.size - 1, mark[0], mark[1])
                    )
                }
            }
            LocalResumeMarkPolicy.pick(resumeCandidates)?.let { mark ->
                localVideo.resumeMs = mark.positionMs
                localVideo.resumeDurationMs = mark.durationMs
                localVideo.resumePageIndex = mark.pageIndex
            }
            localVideo.calcTotalSize()
            if (localVideo.videoFileList.size > 0) videos.add(localVideo)
        }
    }
}
