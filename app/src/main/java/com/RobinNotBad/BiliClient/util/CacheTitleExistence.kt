package com.RobinNotBad.BiliClient.util

import java.io.File

/**
 * 「这些缓存标题里，当下还有几个真在盘上」的批量判定（反馈 #211）。
 *
 * <h3>为什么要批量</h3>
 * 原来的写法是每个标题、每条候选路径各做一次 `File.isDirectory`：
 * 每个标题最多 3 次（[CachePathResolver.videoDirCandidates] 的三条候选）+ 每个外部缓存根各 1 次。
 * 缓存几百条时就是上千次 stat，而在**没有 `MANAGE_EXTERNAL_STORAGE`** 的设备上（反馈 #211 的
 * OPPO Watch 3 Pro / Android 11 正是这种），每次 stat 都要过一遍 MediaProvider，单次毫秒级，
 * 累计就是用户说的「点开文件夹收纳卡 10 秒」。
 *
 * <h3>为什么可以只 list() 一次</h3>
 * [CachePathResolver.videoDirCandidates] 的候选**全都是缓存根的直接子目录**——
 * `directChildOf` 只取媒体文件路径的第一段，另两条是「根/清洗后标题」「根/原始标题」。
 * 既然候选只落在根下面一层，那么一个根里有哪些条目，`list()` 一次就全拿到了，
 * 「存不存在」于是变成内存里的 Set 查表，与缓存深度无关。
 *
 * <h3>为什么命中后还要再确认一次</h3>
 * `list()` 返回的名字不区分文件与目录。缓存根下出现与视频标题同名的普通文件概率极低，
 * 但真出现时按名字判会把文件当目录、把夹里的视频数算多。所以**只有命中才补一次
 * `isDirectory`**，未命中（绝大多数情况）零 stat——既保留了原来的严格语义，又省掉了
 * 绝大部分磁盘访问。
 *
 * <h3>列不出来时怎么办</h3>
 * 没有权限时 `File.list()` 返回 null。这时本类退回逐条 `isDirectory` 的老路，
 * 不因为「列不出来」就把条目判成不存在（那会让缓存页显示 0 个视频，比慢更糟）。
 */
internal object CacheTitleExistence {

    /**
     * @param root 当前进程实际使用的缓存根目录
     * @param externalRoots 别的分支（改过包名的旧版本）也可能留缓存，这些根里同名的条目也算数
     * @param titles 待判定的标题集合（磁盘目录名）。**按传入内容逐条计数，不去重**——
     *        调用方（`LocalFolderListActivity.countExistingTitles`）传的就是 `LinkedHashSet`，
     *        去重是它那一层的职责，这里不重复做一次分配
     * @return 其中在盘上真有目录的条数
     */
    fun countExisting(root: File, externalRoots: List<File>, titles: Collection<String>): Int {
        if (titles.isEmpty()) return 0
        return prepare(root, externalRoots).countExisting(titles)
    }

    /** 建一份整页共享的目录名索引，多个夹复用同一批 list() 结果。 */
    fun prepare(root: File, externalRoots: List<File>): Index = Index(root, externalRoots)

    /** 同一轮文件夹列表使用的目录快照。 */
    class Index internal constructor(private val root: File, externalRoots: List<File>) {
        private val rootChildren = namesOf(root)
        private val externalIndex = externalRoots.map { it to namesOf(it) }

        fun countExisting(titles: Collection<String>): Int {
            var count = 0
            for (title in titles) {
                if (exists(title)) count++
            }
            return count
        }

        /** 单条标题在本机或外部候选根里是否存在目录。 */
        fun exists(title: String): Boolean = existsIn(root, rootChildren, externalIndex, title)
    }

    /** 单条标题是否在任一候选位置有目录。判据与重构前的 `existsVideoDir` 完全一致。 */
    private fun existsIn(
        root: File,
        rootChildren: Set<String>?,
        externalIndex: List<Pair<File, Set<String>?>>,
        title: String
    ): Boolean {
        for (path in CachePathResolver.videoDirCandidates(root.path, title)) {
            val candidate = File(path)
            val parent = candidate.parentFile
            if (rootChildren != null && parent != null && parent.absolutePath == root.absolutePath) {
                // 快路径：候选是根的直接子目录，查名字集合即可；命中才补一次类型确认
                if (candidate.name in rootChildren && candidate.isDirectory) return true
            } else if (candidate.isDirectory) {
                // 慢路径：标题里带分隔符时会落到更深一层，或这个根列不出来
                return true
            }
        }
        val normalized = FileUtil.stringToFile(title)
        for ((externalRoot, names) in externalIndex) {
            if (names != null) {
                if (normalized in names && File(externalRoot, normalized).isDirectory) return true
            } else if (File(externalRoot, normalized).isDirectory) {
                return true
            }
        }
        return false
    }

    /** @return 目录里的条目名；列不出来（无权限 / IO 失败）返回 null，调用方据此回退 */
    private fun namesOf(dir: File): Set<String>? = dir.list()?.toHashSet()
}
