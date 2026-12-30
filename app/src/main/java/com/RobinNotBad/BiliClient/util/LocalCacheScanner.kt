package com.RobinNotBad.BiliClient.util

import android.os.Build
import android.os.Environment
import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.VideoMeta
import com.RobinNotBad.BiliClient.service.download.DownloadPathSpec
import java.io.File
import java.util.IdentityHashMap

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

    /** 无权限外部根连续遇到空目录时早退的阈值。 */
    private const val UNREADABLE_EXTERNAL_ABORT_STREAK = 5

    /** 扫描阶段已知不可能为分 P 子目录的常见文件名，避免在列合集子项时额外 stat 它们。 */
    private val NON_PAGE_FILE_NAMES = hashSetOf(
        DownloadPathSpec.FILE_COVER,
        "cover.webp",
        "cover.jpg",
        "cover.jpeg",
        DownloadPathSpec.FILE_DANMAKU,
        DownloadPathSpec.FILE_QUALITY,
        DownloadPathSpec.FILE_VIDEO,
        DownloadPathSpec.FILE_AUDIO,
        CacheMediaPolicy.FILE_VIDEO_MERGED_TEMP,
        ".video_meta.json",
        ExternalCacheMetadataParser.WRIST_INFO_FILE,
        PageOrderStore.FILE_NAME,
        DownloadPathSpec.FILE_DOWNLOADING,
        ".nomedia",
        "lyrics.json",
        DownloadPathSpec.FILE_SEGMENTS
    )

    private const val META_FILE_NAME = ".video_meta.json"

    /** 扫描顺带读出的条目目录与元数据，供列表页直接复用，免去二次读盘。 */
    class ScannedMeta(
        val dir: File,
        val meta: VideoMeta
    )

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

    /** 扫描器按视频连续登记各页。串行读文件，同一条目的成功结果只交给主线程一次。 */
    internal fun probeDurations(
        jobs: List<DurationProbe>,
        probe: (File, Boolean) -> Long,
        onReady: (LocalVideo, List<Pair<Int, Long>>) -> Unit
    ): Int {
        var success = 0
        var index = 0
        while (index < jobs.size) {
            val video = jobs[index].video
            val pages = ArrayList<Pair<Int, Long>>(1)
            do {
                val job = jobs[index++]
                val seconds = probe(job.file, job.persist)
                if (seconds > 0L) pages.add(job.pageIndex to seconds)
            } while (index < jobs.size && jobs[index].video === video)
            if (pages.isNotEmpty()) {
                success += pages.size
                onReady(video, pages)
            }
        }
        return success
    }

    /**
     * 一次扫描的产物。
     *
     * @param videos 扫出来的条目，与改动前 videoList 里追加的那批是**同一批对象**（探针按身份找它）
     * @param durationProbes 还没探到时长的文件，调用方拿去后台补
     * @param audioRepairDirs DASH 双文件、播放只能 1 倍速的目录，调用方拿去后台重封装
     * @param metaByVideo 扫描阶段顺手读好的目录与元数据（按对象身份索引）
     */
    class ScanResult(
        val videos: List<LocalVideo>,
        val durationProbes: List<DurationProbe>,
        val audioRepairDirs: List<File>,
        val metaByVideo: Map<LocalVideo, ScannedMeta> = emptyMap()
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
        val metaByVideo = IdentityHashMap<LocalVideo, ScannedMeta>()
        val entries = root.listFiles()
        if (entries == null) {
            Logu.w(TAG, "scanVideos 列目录失败 " + root.absolutePath)
            return ScanResult(emptyList(), emptyList(), emptyList(), emptyMap())
        }
        Logu.i(
            TAG, "scanVideos 开始 " + root.absolutePath + " external=" + (externalRoot ?: "-")
                    + " 限定=" + (onlyTitles?.size ?: -1)
        )
        val startedAt = System.currentTimeMillis()
        val isExternalUnfiltered = externalRoot != null && onlyTitles == null
        val allFilesAccess = if (isExternalUnfiltered) hasAllFilesAccess() else true
        var consecutiveEmptyDirs = 0
        for (video in entries) {
            // 先按名字过滤，再碰目录状态：白名单外条目不应产生任何 MediaProvider 查询。
            if (!shouldInspectEntry(video.name, onlyTitles)) continue
            if (!video.isDirectory) continue
            val beforeCount = videos.size
            val emptyDir = scanDir(video, externalRoot, videos, probes, audioRepairs, metaByVideo)
            if (isExternalUnfiltered) {
                if (videos.size > beforeCount || !emptyDir) {
                    consecutiveEmptyDirs = 0
                } else {
                    consecutiveEmptyDirs++
                    if (shouldAbortUnreadableExternalRoot(true, allFilesAccess, consecutiveEmptyDirs, videos.size)) {
                        Logu.i(
                            TAG,
                            "外部根无读取权限，早退 " + root.absolutePath + " 空目录=" + consecutiveEmptyDirs
                        )
                        break
                    }
                }
            }
        }
        LocalDurationStore.flushIfDirty()
        // 耗时日志（反馈 #324）：续播标记是全量读盘的，L1 靠这条判断要不要改成「可见范围懒读」
        Logu.i(
            TAG, "scanVideos 结束 " + root.absolutePath + " 新增=" + videos.size
                    + " 耗时=" + (System.currentTimeMillis() - startedAt) + "ms"
                    + " 带标记=" + videos.count { it.resumeMs > 0L }
        )
        return ScanResult(videos, probes, audioRepairs.toList(), metaByVideo)
    }

    /**
     * 无全盘权限的 Android 11+ 设备在扫描他人 `Android/media/<pkg>` 时，能列出子目录名但看不到里面的媒体文件，
     * 连续遇到多个空/不可读目录且尚未命中任何条目前提下早退，避免空扫上百个目录。
     */
    internal fun shouldAbortUnreadableExternalRoot(
        isExternal: Boolean,
        hasAllFilesAccess: Boolean,
        consecutiveEmpty: Int,
        foundCount: Int
    ): Boolean = isExternal && !hasAllFilesAccess && foundCount == 0 &&
        consecutiveEmpty >= UNREADABLE_EXTERNAL_ABORT_STREAK

    private fun hasAllFilesAccess(): Boolean {
        if (Build.VERSION.SDK_INT < 30) return true
        return try {
            Environment.isExternalStorageManager()
        } catch (_: Throwable) {
            false
        }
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
        scanDir(videoDir, externalRoot, videos, ArrayList(), LinkedHashSet(), IdentityHashMap())
        LocalDurationStore.flushIfDirty()
        return videos.firstOrNull()
    }

    /**
     * 读一个缓存视频目录（单文件或多 P 合集），结果追加进 [videos]。
     *
     * 单遍读盘：只做一次 `video.list()` 获取目录名集合，后续存在性判断全走内存 Set，
     * `.video_meta.json` 最多读 1 次同时喂给元数据、续播位置和时长缓存。
     *
     * @return true = 目录空或不可读（供外部根无权限早退熔断使用）
     */
    private fun scanDir(
        video: File,
        externalRoot: String?,
        videos: MutableList<LocalVideo>,
        probes: MutableList<DurationProbe>,
        audioRepairs: MutableCollection<File>,
        metaByVideo: MutableMap<LocalVideo, ScannedMeta>
    ): Boolean {
        Logu.d(TAG, "扫描目录 " + video.absolutePath)
        val dirNames = video.list()?.toList()
        if (dirNames.isNullOrEmpty()) return true
        val nameSet = dirNames.toHashSet()

        // 第三方客户端缓存（Orbit / 腕上哔哩）：外部只读根或单目录还原均走统一解析器，
        // 避免把 BV 号 / 纯数字 aid / cid 当标题，并准确识别配套封面、弹幕、清晰度与多 P 结构。
        val thirdParty = ExternalCacheMetadataParser.parseThirdPartyDir(video, dirNames)
        if (thirdParty != null) {
            appendThirdPartyEntry(thirdParty, externalRoot, videos, probes, metaByVideo)
            return false
        }

        val localVideo = LocalVideo()
        localVideo.title = video.name
        localVideo.externalRoot = externalRoot
        localVideo.cover = ExternalCacheMetadataParser.findCoverFile(video, dirNames)?.toString() ?: ""
        localVideo.pageList = ArrayList()
        localVideo.danmakuFileList = ArrayList()
        localVideo.videoFileList = ArrayList()
        localVideo.sizeList = ArrayList()
        localVideo.qualityList = ArrayList()
        // 每页时长（26.11.29）：与 pageList 同下标，扫描时能直接读到的先填上
        localVideo.durationList = ArrayList()
        // 每页落在哪个根（反馈 #217）：合集可能一半在本机根、一半在别的分支的旧缓存根里
        localVideo.pageRootList = ArrayList()

        val qualityStr = if (DownloadPathSpec.FILE_QUALITY in nameSet) {
            try { File(video, DownloadPathSpec.FILE_QUALITY).readText().trim() } catch (_: Exception) { "" }
        } else ""

        val videoFile = File(video, DownloadPathSpec.FILE_VIDEO)
        val audioFile = File(video, DownloadPathSpec.FILE_AUDIO)
        val danmakuFile = File(video, DownloadPathSpec.FILE_DANMAKU)
        val tempMergeFile = File(video, CacheMediaPolicy.FILE_VIDEO_MERGED_TEMP)

        // 优先使用合并后的视频文件，其次视频流，最后音频流。
        // 认哪些文件名、下载中算不算缓存，统一问 CacheMediaPolicy（反馈 #164：与「已下载」判据同源）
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
            // 不再因为 .DOWNLOADING 隐藏：成品在就是能播的（26.12.10：重下期间继续显示旧文件）

            val mediaSize = mediaFile.length()
            val mediaModified = mediaFile.lastModified()
            localVideo.sizeList.add(mediaSize)
            // 「按更新时间」排序用（反馈 #94）：没有独立的更新时间字段，取媒体文件 mtime；
            // 0 表示未知，排序时会被当成最旧，不会让新缓存排到后面
            localVideo.lastModified = mediaModified
            localVideo.videoFileList.add(mediaFile.toString())
            localVideo.danmakuFileList.add(danmakuFile.toString())

            // 单次读取 .video_meta.json，同时满足元数据、续播位置与探测时长缓存
            val meta = if (META_FILE_NAME in nameSet) VideoMetaManager.readMeta(video) else VideoMeta()
            // 外部缓存若目录名是纯数字或 BV 号、但元数据记录了真实标题，则用元数据标题展示
            if (externalRoot != null && !meta.title.isNullOrBlank() && looksLikeOpaqueId(video.name)) {
                localVideo.title = meta.title.trim()
            }
            if (meta.cid <= 0L && DownloadPathSpec.FILE_DANMAKU in nameSet) {
                val chatId = ExternalCacheMetadataParser.extractDanmakuChatId(danmakuFile)
                if (chatId > 0L) meta.cid = chatId
            }
            localVideo.aid = meta.aid
            localVideo.cid = meta.cid

            val mediaSeconds = LocalDurationStore.cachedSeconds(
                mediaFile.absolutePath, mediaSize, mediaModified, meta.durationProbedMs
            )
            localVideo.durationList?.add(mediaSeconds)
            if (mediaSeconds <= 0L) {
                probes.add(DurationProbe(localVideo, 0, mediaFile, externalRoot == null))
            }

            // 如果合并失败，video.mp4和audio.m4a同时存在，把audio.m4a也加入列表供播放器使用
            val hasVideoFile = DownloadPathSpec.FILE_VIDEO in nameSet || mediaFile == videoFile
            val hasAudioFile = DownloadPathSpec.FILE_AUDIO in nameSet
            if (hasVideoFile && hasAudioFile && mediaFile == videoFile) {
                localVideo.videoFileList.add(audioFile.toString())
                // 反馈 #231：这种双文件播放时只能 1 倍速，排进后台重封装（外部根只读，绝不排；
                // 重下中的目录也不排：那份双文件是下载流程自己的中间态）
                if (externalRoot == null && !CacheMediaPolicy.isDownloading(nameSet)) audioRepairs.add(video)
            }

            // 「仅音频」这条文案与改动前逐字一致（缓存页的画质项，听歌队列也认这个标记）
            if (qualityStr == DownloadPathSpec.TYPE_AUDIO_ONLY ||
                meta.downloadType == DownloadPathSpec.TYPE_AUDIO_ONLY ||
                (hasAudioFile && !hasVideoFile)
            ) {
                localVideo.qualityList.add(UiText.of("仅音频"))
            } else {
                val qn = qualityStr.toIntOrNull() ?: meta.qn
                val label = LocalVideo.getQualityLabel(qn)
                if (label.isNotEmpty()) localVideo.qualityList.add(label)
            }

            // 续播标记（反馈 #324）：直接复用刚才读出的 meta，不再二次读盘
            val singleResume = LocalResumeMarkPolicy.ofSingle(meta.progressMs, meta.durationMs)
            if (singleResume != null && mediaFile.isFile) {
                LocalCacheResumeState.replace(localVideo, listOf(singleResume))
            }

            localVideo.calcTotalSize()
            metaByVideo[localVideo] = ScannedMeta(video, meta)
            videos.add(localVideo)
        } else {
            // 合集视频：基于已取得的 dirNames 筛除已知文件后检查子目录，不再调用 video.listFiles()
            val pageDirs = ArrayList<File>(dirNames.size)
            for (name in dirNames) {
                if (name.startsWith(".") || name in NON_PAGE_FILE_NAMES) continue
                val child = File(video, name)
                if (child.isDirectory) pageDirs.add(child)
            }
            if (pageDirs.isEmpty()) return false
            // 反馈 #98：只有 .page_order.json 存在时才读取，否则直接用扫描顺序
            val storedOrder = if (PageOrderStore.FILE_NAME in nameSet) {
                PageOrderStore.read(video)
            } else emptyList()
            val orderedNames = PageOrderStore.orderedPages(
                pageDirs.map { it.name },
                storedOrder
            )
            val dirByName = pageDirs.associateBy { it.name }
            // 每个分 P 子目录只 list() 一次并缓存结果，既供 pagesWithMedia 判断，又供下方存在性检查复用
            val pageNamesMap = HashMap<String, List<String>?>(pageDirs.size * 2)
            // includeDownloading = true：正在重新下载的页也列出，旧成品照常显示（26.12.10）
            val scannedPages = CacheMediaPolicy.pagesWithMedia(orderedNames, includeDownloading = true) { name ->
                val list = dirByName[name]?.list()?.toList()
                pageNamesMap[name] = list
                list
            }
            if (scannedPages.isEmpty()) return false
            // 收集各页进度，按分 P 列表顺序标出最后一个可续播的分 P（见 LocalResumeMarkPolicy）
            val resumeCandidates = ArrayList<LocalResumeMarkPolicy.Candidate>()
            var fallbackAid = 0L
            for (scannedPage in scannedPages) {
                val page = dirByName[scannedPage.name] ?: continue
                val pageNames = pageNamesMap[scannedPage.name].orEmpty()
                val pageNameSet = pageNames.toHashSet()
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

                // 合集父目录缺少封面时，回退借首个有封面的分 P 子目录封面
                if (localVideo.cover.isEmpty()) {
                    ExternalCacheMetadataParser.findCoverFile(page, pageNames)?.let {
                        localVideo.cover = it.toString()
                    }
                }

                localVideo.pageList.add(page.name)
                // 这一页真正落在哪个根：空串 = 本机下载根，否则是那个外部根。删除、写弹幕、
                // 写续播都按它判断（见 CachePageSources），不再拿整条条目的 externalRoot 一刀切
                localVideo.pageRootList?.add(externalRoot ?: "")
                val pageSize = pageMediaFile.length()
                val pageModified = pageMediaFile.lastModified()
                localVideo.sizeList.add(pageSize)
                // 合集取「最近修改的那一页」当更新时间（反馈 #94 的「按更新时间」排序）
                if (pageModified > localVideo.lastModified) {
                    localVideo.lastModified = pageModified
                }
                localVideo.videoFileList.add(pageMediaFile.toString())
                localVideo.danmakuFileList.add(pageDanmakuFile.toString())

                // 单次读取这一页的 .video_meta.json，同时给时长缓存、画质回退、aid 借用和续播标记使用
                val pageMeta = if (META_FILE_NAME in pageNameSet) VideoMetaManager.readMeta(page) else null
                if (fallbackAid <= 0L && pageMeta != null && pageMeta.aid > 0L) {
                    fallbackAid = pageMeta.aid
                }
                val pageSeconds = LocalDurationStore.cachedSeconds(
                    pageMediaFile.absolutePath,
                    pageSize,
                    pageModified,
                    pageMeta?.durationProbedMs ?: 0L
                )
                localVideo.durationList?.add(pageSeconds)
                if (pageSeconds <= 0L) {
                    probes.add(
                        DurationProbe(localVideo, localVideo.pageList.size - 1, pageMediaFile, externalRoot == null)
                    )
                }

                // 如果合并失败，video.mp4和audio.m4a同时存在，把audio.m4a也加入列表
                val hasPageVideo = DownloadPathSpec.FILE_VIDEO in pageNameSet || pageMediaFile == pageVideoFile
                val hasPageAudio = DownloadPathSpec.FILE_AUDIO in pageNameSet
                if (hasPageVideo && hasPageAudio && pageMediaFile == pageVideoFile) {
                    localVideo.videoFileList.add(pageAudioFile.toString())
                    // 反馈 #231：按「这一页」的根判断，本机根才排重封装（重下中的页不排）
                    if (externalRoot == null && !CacheMediaPolicy.isDownloading(pageNameSet)) audioRepairs.add(page)
                }

                val pqnStr = if (DownloadPathSpec.FILE_QUALITY in pageNameSet) {
                    try { File(page, DownloadPathSpec.FILE_QUALITY).readText().trim() } catch (_: Exception) { "" }
                } else ""
                if (pqnStr == DownloadPathSpec.TYPE_AUDIO_ONLY ||
                    pageMeta?.downloadType == DownloadPathSpec.TYPE_AUDIO_ONLY ||
                    (hasPageAudio && !hasPageVideo)
                ) {
                    localVideo.qualityList.add(UiText.of("仅音频"))
                } else {
                    val pqn = pqnStr.toIntOrNull() ?: (pageMeta?.qn ?: 0)
                    localVideo.qualityList.add(LocalVideo.getQualityLabel(pqn))
                }

                // 这一页的续播位置（反馈 #324）；复用刚读的 pageMeta
                if (pageMeta != null) {
                    LocalResumeMarkPolicy.ofPage(
                        localVideo.pageList.size - 1, pageMeta.progressMs, pageMeta.durationMs
                    )?.takeIf { pageMediaFile.isFile }?.let(resumeCandidates::add)
                }
            }
            LocalCacheResumeState.replace(localVideo, resumeCandidates)
            localVideo.calcTotalSize()
            if (localVideo.videoFileList.size > 0) {
                val parentMeta = if (META_FILE_NAME in nameSet) VideoMetaManager.readMeta(video) else VideoMeta()
                if (parentMeta.aid <= 0L && fallbackAid > 0L) parentMeta.aid = fallbackAid
                if (externalRoot != null && !parentMeta.title.isNullOrBlank() && looksLikeOpaqueId(video.name)) {
                    localVideo.title = parentMeta.title.trim()
                }
                localVideo.aid = parentMeta.aid
                localVideo.cid = parentMeta.cid
                metaByVideo[localVideo] = ScannedMeta(video, parentMeta)
                videos.add(localVideo)
            }
        }
        return false
    }

    /** 把解析出的 Orbit / 腕上哔哩条目组装成 [LocalVideo] 并登记时长探测与元数据。 */
    private fun appendThirdPartyEntry(
        parsed: ExternalCacheMetadataParser.ParsedCacheEntry,
        externalRoot: String?,
        videos: MutableList<LocalVideo>,
        probes: MutableList<DurationProbe>,
        metaByVideo: MutableMap<LocalVideo, ScannedMeta>
    ) {
        val localVideo = LocalVideo()
        localVideo.title = parsed.title
        localVideo.externalRoot = externalRoot
        localVideo.cover = parsed.coverFile?.toString() ?: ""
        localVideo.aid = parsed.aid
        localVideo.cid = parsed.cid
        localVideo.pageList = ArrayList()
        localVideo.danmakuFileList = ArrayList()
        localVideo.videoFileList = ArrayList()
        localVideo.sizeList = ArrayList()
        localVideo.qualityList = ArrayList()
        localVideo.durationList = ArrayList()
        localVideo.pageRootList = ArrayList()

        val multiPage = parsed.pages.size > 1
        for ((index, page) in parsed.pages.withIndex()) {
            val mediaSize = page.mediaFile.length()
            val mediaModified = page.mediaFile.lastModified()
            if (multiPage) {
                localVideo.pageList.add(page.pageName)
                localVideo.pageRootList?.add(externalRoot ?: "")
            }
            localVideo.sizeList.add(mediaSize)
            if (mediaModified > localVideo.lastModified) {
                localVideo.lastModified = mediaModified
            }
            localVideo.videoFileList.add(page.mediaFile.toString())
            localVideo.danmakuFileList.add(page.danmakuFile?.toString() ?: "")
            val qualityLabel = LocalVideo.getQualityLabel(page.qn)
            if (multiPage || qualityLabel.isNotEmpty()) {
                localVideo.qualityList.add(qualityLabel)
            }
            val seconds = LocalDurationStore.cachedSeconds(
                page.mediaFile.absolutePath, mediaSize, mediaModified, 0L
            )
            localVideo.durationList?.add(seconds)
            if (seconds <= 0L) {
                probes.add(DurationProbe(localVideo, index, page.mediaFile, persist = false))
            }
        }

        localVideo.calcTotalSize()
        val meta = VideoMeta().apply {
            aid = parsed.aid
            cid = parsed.cid
            qn = parsed.pages.firstOrNull { it.qn > 0 }?.qn ?: 0
            title = parsed.title
            downloadType = "video"
        }
        metaByVideo[localVideo] = ScannedMeta(parsed.sourceDir, meta)
        videos.add(localVideo)
    }

    /** 判断目录名是否只是纯数字 ID（aid）或 BV 号而非人类可读标题。 */
    private fun looksLikeOpaqueId(name: String): Boolean {
        if (name.isEmpty()) return false
        if (name.all { it.isDigit() }) return true
        return BvidCodec.bv2av(name) > 0L
    }
}
