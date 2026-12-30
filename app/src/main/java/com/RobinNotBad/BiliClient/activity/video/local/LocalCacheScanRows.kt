package com.RobinNotBad.BiliClient.activity.video.local

import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.VideoFolder
import com.RobinNotBad.BiliClient.util.CacheMigrator
import com.RobinNotBad.BiliClient.util.CachePageSources
import com.RobinNotBad.BiliClient.util.ExternalCacheRoots
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.FolderManager
import com.RobinNotBad.BiliClient.util.Logu
import java.io.File

/** 缓存列表扫描结果的比较、只读来源归并和文件夹扫描范围。 */
internal object LocalCacheScanRows {
    /** 判断后台静默校验后列表数据是否真有变化，无变化时不动已渲染的列表（防封面整屏闪烁）。 */
    fun hasSnapshotDifference(
        oldFolders: List<VideoFolder>,
        oldVideos: List<LocalVideo>,
        oldOrder: List<String>,
        newFolders: List<VideoFolder>,
        newVideos: List<LocalVideo>,
        newOrder: List<String>
    ): Boolean {
        if (oldOrder != newOrder) return true
        if (oldFolders.size != newFolders.size) return true
        for (i in oldFolders.indices) {
            if (oldFolders[i].name != newFolders[i].name ||
                oldFolders[i].videoTitles != newFolders[i].videoTitles
            ) return true
        }
        if (oldVideos.size != newVideos.size) return true
        val oldMap = HashMap<String, LocalVideo>(oldVideos.size * 2)
        for (v in oldVideos) {
            oldMap[(v.title ?: "") + "|" + (v.externalRoot ?: "")] = v
        }
        for (v in newVideos) {
            val prev = oldMap[(v.title ?: "") + "|" + (v.externalRoot ?: "")] ?: return true
            if (prev.cover != v.cover ||
                prev.folderName != v.folderName ||
                prev.externalFolder != v.externalFolder ||
                prev.size != v.size ||
                prev.lastModified != v.lastModified ||
                prev.resumeCandidates != v.resumeCandidates ||
                prev.resumeMs != v.resumeMs ||
                prev.resumePageIndex != v.resumePageIndex ||
                prev.resumeDurationMs != v.resumeDurationMs ||
                prev.pageList != v.pageList ||
                prev.durationList != v.durationList
            ) return true
        }
        return false
    }

    /**
     * 追加「别的分支的缓存目录」里的视频（只读）。
     *
     * 目录怎么找、为什么不认包名，见 [ExternalCacheRoots]。这里只做两件事：
     * 挨个扫（判据、多 P 折叠、画质文本全部复用 传入的扫描回调，不另写一套），
     * 以及**按标题去重** —— 从那个分支导入到本机的视频会同时出现在两边，列两遍最容易
     * 让人以为「没导干净」，所以本机已有同标题时保留本机那条。合集之间是例外：
     * 同名的两边都是合集时按**页**合并（见 [CachePageSources.mergePages]），因为番剧与多 P
     * 合集的落盘结构是「父目录 + 集名子目录」，改过缓存位置之后同一季的集常常一半在这边、
     * 一半留在那边，整条丢掉就是「第一季点开只有 6、7 两集」（反馈 #217）。
     */
    fun appendExternalSources(
        mainRoot: File,
        videoList: MutableList<LocalVideo>,
        onlyTitles: Set<String>? = null,
        preResolvedExternalRoots: List<File>? = null,
        scanVideos: (File, String?, Set<String>?) -> Unit
    ) {
        // 标题 → 已在 videoList 里的下标。按 FileUtil.stringToFile 归一比较：
        // 第三方外部缓存（如腕上哔哩 info.json）保留原始标题中的冒号/斜杠，导入本机后目录名会走清洗，
        // 统一归一才能在「复制导入保留原文件」后准确去重，不会列表出现两条重复条目。
        fun dedupeKey(rawTitle: String): String = FileUtil.stringToFile(rawTitle).ifEmpty { rawTitle }

        val indexByTitle = HashMap<String, Int>()
        for (index in videoList.indices) {
            val title = videoList[index].title
            if (!title.isNullOrEmpty()) {
                val key = dedupeKey(title)
                if (!indexByTitle.containsKey(key)) indexByTitle[key] = index
            }
        }
        val externalRoots = preResolvedExternalRoots ?: ExternalCacheRoots.candidateRoots(mainRoot)
        val own = File(ExternalCacheRoots.canonical(mainRoot))
        Logu.i("cache-page", "appendExternalSources 候选根数=" + externalRoots.size)
        for (dir in externalRoots) {
            // 降级到 files/video 时，files 本身仍可能有别的缓存。只排除本机根这一项，
            // 否则整棵 video 会被当作多 P 合集，已下载的每条视频都成了它的分 P。
            val titles = if (ExternalCacheRoots.canonical(dir) == own.parent) {
                val allowed = onlyTitles ?: dir.list()?.mapTo(HashSet()) { FileUtil.stringToFile(it) } ?: continue
                val remaining = allowed - FileUtil.stringToFile(own.name)
                if (remaining.isEmpty()) continue
                remaining
            } else onlyTitles
            Logu.i("cache-page", "appendExternalSources 扫描外部根 " + dir.absolutePath)
            // scanVideos 只往 videoList 尾巴追加，记下起点就能只处理这一批
            val before = videoList.size
            scanVideos(dir, dir.path, titles)
            // 对方也按文件夹整理过：把它的 .folders_info.json 读成「标题 → 夹名」，
            // 只用来显示和迁移时还原分类，不写进本机的 folderName（见 LocalVideo.externalFolder）
            val folderIndex = CacheMigrator.folderIndex(dir)
            var i = before
            while (i < videoList.size) {
                val video = videoList[i]
                val title = video.title
                if (title.isNullOrEmpty()) {
                    videoList.removeAt(i)
                    continue
                }
                val key = dedupeKey(title)
                val existing = indexByTitle[key]
                if (existing == null) {
                    video.externalFolder = CacheMigrator.folderOf(folderIndex, title)
                    indexByTitle[key] = i
                    i++
                    continue
                }
                // 同名：两边都是合集就按页并到本机那条尾巴上（页根一起记，删除 / 写弹幕才知道
                // 这几页不能按本机根算）；并进去之后外部这条不再单独显示（存量下标不受影响：
                // existing 一定小于 i，removeAt(i) 不会让它左移）
                videoList.getOrNull(existing)?.let { CachePageSources.mergePages(it, video) }
                videoList.removeAt(i)
            }
        }
    }

    /**
     * 文件夹页要扫的目录名集合，返回 null 表示不限（按全量扫）。
     *
     * 记录的来源有两个：本机 `.folders_info.json`（[FolderManager.getFolderVideos]），以及别的
     * 分支的缓存根（[CacheMigrator.folderIndex]，只要夹名对得上的）。本机记录存的是原始标题，
     * 磁盘目录名是清洗过的，所以统一按 [FileUtil.stringToFile] 归一。
     *
     * 已知夹记录为空时返回空集合：只列根目录，不读取任何视频目录，也不触发全量恢复。
     * 本机索引没有当前夹、或外部索引文件损坏时返回 null，保留旧缓存的全量恢复能力。
     */
    fun folderScanTitles(folderPageName: String, folderList: List<VideoFolder>, externalRoots: List<File>): Set<String>? {
        val titles = HashSet<String>()
        val localFolder = folderList.firstOrNull { it.name == folderPageName }
        for (title in localFolder?.videoTitles.orEmpty()) {
            if (!title.isNullOrEmpty()) titles.add(FileUtil.stringToFile(title))
        }
        for (external in externalRoots) {
            val index = CacheMigrator.readFolderIndex(external)
            if (!index.usable) {
                Logu.w("cache-page", "外部夹索引损坏，保留全量恢复")
                return null
            }
            for ((title, name) in index.titles) {
                if (name == folderPageName) titles.add(title)
            }
        }
        if (localFolder == null && titles.isEmpty()) return null
        Logu.i("cache-page", "folderScanTitles 命中目录数=" + titles.size + " 已知本机夹=" + (localFolder != null))
        return titles
    }

    /**
     * 解析外部条目的文件夹归属：
     * - [groupExternal] 为 true：统一归入内存虚拟文件夹 [externalFolderName]（不写盘，保留 `externalFolder` 供迁移还原）；
     * - [groupExternal] 为 false：按对方夹名在本机侧先建一份，再让外部条目归进去。
     *
     * @return 若生成了虚拟文件夹则返回其名称，否则返回空串。
     */
    fun resolveExternalFolders(
        folderList: MutableList<VideoFolder>,
        videoList: List<LocalVideo>,
        groupExternal: Boolean,
        externalFolderName: String
    ): String {
        if (groupExternal) {
            val added = com.RobinNotBad.BiliClient.util.ExternalCacheFolderPolicy.applyGrouping(
                folderList, videoList, externalFolderName
            )
            return if (added) externalFolderName else ""
        }
        val wanted = ArrayList<String>()
        for (video in videoList) {
            if (video.externalRoot.isNullOrEmpty()) continue
            val name = video.externalFolder
            if (!name.isNullOrEmpty()) wanted.add(name)
        }
        if (wanted.isEmpty()) return ""
        Logu.i("cache-page", "ensureExternalFolders 需要夹数=" + wanted.size)
        val existing = HashSet<String>(folderList.size * 2)
        for (folder in folderList) existing.add(folder.name)
        // 夹名不合法 / 建夹失败的不会进 existing，那些条目最后留在未分类，不会凭空消失
        for (name in CacheMigrator.foldersToCreate(existing, wanted)) {
            if (FolderManager.createFolder(name)) {
                folderList.add(VideoFolder(name))
                existing.add(name)
            }
        }
        for (video in videoList) {
            if (video.externalRoot.isNullOrEmpty()) continue
            val name = video.externalFolder
            video.folderName = if (!name.isNullOrEmpty() && existing.contains(name)) name else ""
        }
        return ""
    }
}
