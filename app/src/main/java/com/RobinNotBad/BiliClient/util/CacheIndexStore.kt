package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.adapter.video.LocalFolderAdapter.FolderRow
import com.RobinNotBad.BiliClient.model.LocalPlaylistEntry
import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.VideoFolder
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 缓存列表与文件夹页共用的「内存 + 应用私有落盘」索引仓库（反馈 #211）。
 *
 * ## 为什么需要它
 *
 * 1. **热路径零 I/O**：缓存页 → 文件夹收纳页 → 文件夹内页原本各自独立扫盘或只存页面私有快照，
 *    每次切换都要重走一轮 `list()` / `isDirectory` / `readMeta()`。收进同一个仓库后，
 *    任意一层扫过一次全量，其余两层直接毫秒级复用内存快照（< 5ms，0 次 FUSE 访问）。
 * 2. **冷启动秒开**：索引落盘在应用专属内部目录 `files/cache_index_v1.json`，不经过 FUSE/MediaProvider，
 *    杀进程冷启动后进页直接读这一份 JSON 上屏（< 20ms），后台再按 [CacheTreeSignature] 静默校验，
 *    无变化就什么都不做，有变化才无感更新。
 * 3. **与播放/删除/下载联动**：播放进度保存时同步更新内存与盘面索引中的 `resumeMs`；
 *    下载完成、删缓存、改夹触发 [CacheChangeSignal.markChanged] 并失效索引。
 */
object CacheIndexStore {

    /**
     * 索引内容格式版本：读到的版本对不上就整份丢弃、重新全量扫。
     *
     * 2（26.12.10）：1 版快照里的 `pageList` 是「首次扫描时的文件系统顺序」，页序文件
     * `.page_order.json` 之后才写入/改写时索引不会失效（见 [PageOrderStore.remember]），
     * 存量 1 版索引会让合集一直乱序，必须作废。文件名沿用 `v1` 只是历史原因，以本常量为准。
     */
    private const val INDEX_VERSION = 2
    private const val INDEX_FILE_NAME = "cache_index_v1.json"
    private const val MAX_ROOTS = 4

    /** 单套缓存根的完整全量快照。 */
    data class CacheIndexSnapshot(
        val rootPath: String,
        val signature: Long,
        val cacheVersion: Long,
        val folders: List<VideoFolder>,
        val videos: List<LocalVideo>,
        val externalRootPaths: List<String> = emptyList()
    )

    /** 命中结果，区分来自进程内存还是私有磁盘文件。 */
    data class LoadHit(
        val snapshot: CacheIndexSnapshot,
        val fromMemory: Boolean
    )

    private val lock = Any()
    private val diskWriteLock = Any()

    /** 缓存根路径 -> 快照（按插入/更新顺序淘汰，上限 [MAX_ROOTS]）。 */
    private val memoryCache = LinkedHashMap<String, CacheIndexSnapshot>()
    private var diskLoaded = false

    private fun defaultStoreFile(): File? {
        val ctx = BiliTerminal.context ?: return null
        return try {
            val dir = ctx.filesDir ?: return null
            File(dir, INDEX_FILE_NAME)
        } catch (_: Throwable) {
            null
        }
    }

    /** 仅查进程内存（0 次磁盘 I/O）。 */
    fun getInMemory(rootPath: String): CacheIndexSnapshot? {
        if (rootPath.isEmpty()) return null
        synchronized(lock) {
            return memoryCache[rootPath]?.let(::copySnapshot)
        }
    }

    /** 读取指定根目录的索引快照；先查内存，未命中时从私有索引文件加载。 */
    fun load(rootPath: String, storeFile: File? = defaultStoreFile()): CacheIndexSnapshot? =
        loadWithOrigin(rootPath, storeFile)?.snapshot

    /** 读取指定根目录的索引快照，并告知是否直接命中进程内存。 */
    fun loadWithOrigin(rootPath: String, storeFile: File? = defaultStoreFile()): LoadHit? {
        if (rootPath.isEmpty()) return null
        synchronized(lock) {
            memoryCache[rootPath]?.let {
                return LoadHit(copySnapshot(it), fromMemory = true)
            }
            if (diskLoaded) return null
        }
        val file = storeFile ?: return null
        val loadedMap = loadMapFromFile(file)
        val currentVersion = CacheChangeSignal.snapshot()
        synchronized(lock) {
            diskLoaded = true
            for ((path, snap) in loadedMap) {
                if (!memoryCache.containsKey(path)) {
                    // CacheChangeSignal 是进程内版本号（重启归零）：跨进程从磁盘读回的索引
                    // 须归一到当前进程版本，跨进程一致性由随后的 CacheTreeSignature 校验保证。
                    putMemoryLocked(path, snap.copy(cacheVersion = currentVersion))
                }
            }
            return memoryCache[rootPath]?.let { LoadHit(copySnapshot(it), fromMemory = false) }
        }
    }

    /**
     * 写入全量快照：立刻更新内存并（默认异步）落盘到应用私有目录。
     *
     * 调用方传入的列表会被深拷贝，后续 UI/后台线程改动物模型不影响已存快照。
     */
    @JvmOverloads
    fun save(
        snapshot: CacheIndexSnapshot,
        storeFile: File? = defaultStoreFile(),
        async: Boolean = true
    ) {
        if (snapshot.rootPath.isEmpty()) return
        val copy = copySnapshot(snapshot)
        val snapshotMap: Map<String, CacheIndexSnapshot>
        synchronized(lock) {
            diskLoaded = true
            putMemoryLocked(copy.rootPath, copy)
            snapshotMap = copyMapLocked()
        }
        persistMap(snapshotMap, storeFile, async)
    }

    /**
     * 失效指定根目录（或全部）的缓存索引。
     *
     * 同时清理内存并写回/删除私有索引文件，防止在重扫完成前杀进程导致下次冷启动读出旧数据。
     */
    @JvmOverloads
    fun invalidate(
        rootPath: String? = null,
        storeFile: File? = defaultStoreFile(),
        async: Boolean = true
    ) {
        val snapshotMap: Map<String, CacheIndexSnapshot>
        synchronized(lock) {
            if (rootPath == null) {
                memoryCache.clear()
                diskLoaded = true
                snapshotMap = emptyMap()
            } else {
                memoryCache.remove(rootPath)
                snapshotMap = copyMapLocked()
            }
        }
        if (rootPath == null && !async) {
            deleteStoreFile(storeFile)
            return
        }
        persistMap(snapshotMap, storeFile, async)
    }

    /** 测试重置或需要强制从盘面重新读时清空内存态。 */
    internal fun resetMemoryOnlyForTest() {
        synchronized(lock) {
            memoryCache.clear()
            diskLoaded = false
        }
    }

    /**
     * 在内存中同步一条视频的播放续播进度（由 `VideoMetaManager.saveProgress` 触发）。
     *
     * @param videoDirPath 这条视频（或分 P 子目录）的真实目录路径
     * @param positionMs   原始播放位置（毫秒）
     * @param durationMs   总时长（毫秒）
     */
    @JvmOverloads
    fun updateProgressInMemory(
        videoDirPath: String,
        positionMs: Long,
        durationMs: Long,
        storeFile: File? = defaultStoreFile(),
        async: Boolean = true
    ): Boolean {
        if (videoDirPath.isEmpty()) return false
        val normalizedTargetDir = CachePathResolver.normalizePath(videoDirPath)
        if (normalizedTargetDir.isEmpty()) return false
        val targetMs = LocalVideoProgress.progressToSave(positionMs, durationMs)
        val normalizedDuration = if (targetMs > 0L) durationMs.coerceAtLeast(0L) else 0L

        val snapshotMap: Map<String, CacheIndexSnapshot>?
        var changed = false
        synchronized(lock) {
            for (snapshot in memoryCache.values) {
                for (video in snapshot.videos) {
                    val matchedPageIndex = findPageIndexByDir(video, normalizedTargetDir)
                    if (matchedPageIndex < 0) continue
                    if (targetMs > 0L) {
                        if (matchedPageIndex >= video.resumePageIndex || video.resumeMs <= 0L) {
                            if (video.resumeMs != targetMs ||
                                video.resumeDurationMs != normalizedDuration ||
                                video.resumePageIndex != matchedPageIndex
                            ) {
                                video.resumeMs = targetMs
                                video.resumeDurationMs = normalizedDuration
                                video.resumePageIndex = matchedPageIndex
                                changed = true
                            }
                        }
                    } else if (video.resumePageIndex == matchedPageIndex && video.resumeMs != 0L) {
                        video.resumeMs = 0L
                        video.resumeDurationMs = 0L
                        video.resumePageIndex = -1
                        changed = true
                    }
                }
            }
            snapshotMap = if (changed) copyMapLocked() else null
        }
        if (snapshotMap != null) {
            persistMap(snapshotMap, storeFile, async)
        }
        return changed
    }

    /**
     * 把后台探测补齐的时长同步回内存索引，并可选立刻落盘。
     */
    @JvmOverloads
    fun updateDurationInMemory(
        rootPath: String,
        video: LocalVideo,
        flushDisk: Boolean = false,
        storeFile: File? = defaultStoreFile(),
        async: Boolean = true
    ) {
        if (rootPath.isEmpty()) return
        val newDurations = video.durationList ?: return
        val snapshotMap: Map<String, CacheIndexSnapshot>?
        synchronized(lock) {
            val snapshot = memoryCache[rootPath] ?: return
            var updated = false
            for (item in snapshot.videos) {
                if (item.title == video.title && item.externalRoot == video.externalRoot) {
                    item.durationList = ArrayList(newDurations)
                    updated = true
                    break
                }
            }
            snapshotMap = if (updated && flushDisk) copyMapLocked() else null
        }
        if (snapshotMap != null) {
            persistMap(snapshotMap, storeFile, async)
        }
    }

    /** 把当前内存快照落盘（供批量时长探测结束时写一次）。 */
    @JvmOverloads
    fun flushToDisk(storeFile: File? = defaultStoreFile(), async: Boolean = true) {
        val snapshotMap = synchronized(lock) {
            if (memoryCache.isEmpty()) return
            copyMapLocked()
        }
        persistMap(snapshotMap, storeFile, async)
    }

    /**
     * 纯内存派生「文件夹列表页」的每一行（0 次磁盘 I/O，耗时 < 2ms）。
     *
     * 视频数与封面均来自已经扫描并解析好归属的 [CacheIndexSnapshot.videos]，
     * 因而夹卡数字与点进文件夹实际看到的条目数完全同源（反馈 #209 / #254）。
     */
    fun deriveFolderRows(snapshot: CacheIndexSnapshot): List<FolderRow> {
        val counts = HashMap<String, Int>(snapshot.folders.size * 2)
        val covers = HashMap<String, String>(snapshot.folders.size * 2)
        for (video in snapshot.videos) {
            val folderName = resolveFolderForRow(video)
            if (folderName.isEmpty()) continue
            counts[folderName] = (counts[folderName] ?: 0) + 1
            if (!covers.containsKey(folderName)) {
                val cover = video.cover
                if (!cover.isNullOrEmpty()) covers[folderName] = cover
            }
        }
        val rows = ArrayList<FolderRow>(snapshot.folders.size)
        for (folder in snapshot.folders) {
            val name = folder.name ?: continue
            rows.add(FolderRow(name, counts[name] ?: 0, covers[name]))
        }
        return rows
    }

    private fun resolveFolderForRow(video: LocalVideo): String {
        val local = video.folderName
        if (!local.isNullOrEmpty()) return local
        val ext = video.externalFolder
        return if (!ext.isNullOrEmpty()) ext else ""
    }

    /** 找出 [normalizedTargetDir] 对应 [video] 的第几页（单文件时返回 0；不匹配返回 -1）。 */
    private fun findPageIndexByDir(video: LocalVideo, normalizedTargetDir: String): Int {
        val files = video.videoFileList ?: return -1
        val pageCount = video.pageList?.size ?: 0
        if (pageCount <= 1) {
            val firstFile = files.firstOrNull() ?: return -1
            val parent = CachePathResolver.normalizePath(File(firstFile).parent)
            return if (parent == normalizedTargetDir) 0 else -1
        }
        // 多 P 视频可能存在同一页里既有 video.mp4 又有 audio.m4a 的扁平列表，用 LocalPlaylistEntry 对应页下标
        val entry = LocalPlaylistEntry.build(
            video.title,
            video.pageList,
            video.videoFileList,
            video.danmakuFileList,
            video.cover
        ) ?: return -1
        for (i in 0 until entry.pageCount()) {
            val media = entry.mediaAt(i) ?: continue
            val parent = CachePathResolver.normalizePath(File(media.videoFile).parent)
            if (parent == normalizedTargetDir) {
                val pageName = entry.pageNames.getOrNull(i)
                val idx = if (pageName != null) video.pageList?.indexOf(pageName) ?: i else i
                return if (idx >= 0) idx else i
            }
        }
        return -1
    }

    private fun putMemoryLocked(rootPath: String, snapshot: CacheIndexSnapshot) {
        if (memoryCache.containsKey(rootPath)) memoryCache.remove(rootPath)
        memoryCache[rootPath] = snapshot
        while (memoryCache.size > MAX_ROOTS) {
            val it = memoryCache.keys.iterator()
            if (it.hasNext()) {
                it.next()
                it.remove()
            } else break
        }
    }

    private fun copyMapLocked(): Map<String, CacheIndexSnapshot> {
        val copy = LinkedHashMap<String, CacheIndexSnapshot>(memoryCache.size * 2)
        for ((k, v) in memoryCache) copy[k] = copySnapshot(v)
        return copy
    }

    private fun persistMap(
        map: Map<String, CacheIndexSnapshot>,
        storeFile: File?,
        async: Boolean
    ) {
        val file = storeFile ?: return
        val writeTask = Runnable {
            synchronized(diskWriteLock) {
                if (map.isEmpty()) {
                    deleteStoreFile(file)
                } else {
                    saveMapToFile(file, map)
                }
            }
        }
        if (async && BiliTerminal.context != null) {
            try {
                CenterThreadPool.run(writeTask)
                return
            } catch (_: Throwable) {
                // 调度失败时退回当前线程直接写盘
            }
        }
        writeTask.run()
    }

    private fun deleteStoreFile(file: File?) {
        if (file == null) return
        try {
            if (file.exists()) file.delete()
            val tmp = File(file.parentFile, file.name + ".tmp")
            if (tmp.exists()) tmp.delete()
        } catch (_: Exception) {
        }
    }

    internal fun serializeMap(map: Map<String, CacheIndexSnapshot>): String {
        val rootObj = JSONObject()
        rootObj.put("version", INDEX_VERSION)
        val rootsArray = JSONArray()
        for (snapshot in map.values) {
            rootsArray.put(snapshotToJson(snapshot))
        }
        rootObj.put("roots", rootsArray)
        return rootObj.toString()
    }

    internal fun parseMap(raw: String?): Map<String, CacheIndexSnapshot> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val obj = JSONObject(raw)
            if (obj.optInt("version", 0) != INDEX_VERSION) return emptyMap()
            val rootsArray = obj.optJSONArray("roots") ?: return emptyMap()
            val result = LinkedHashMap<String, CacheIndexSnapshot>(rootsArray.length() * 2)
            for (i in 0 until rootsArray.length()) {
                val item = rootsArray.optJSONObject(i) ?: continue
                val snapshot = snapshotFromJson(item) ?: continue
                result[snapshot.rootPath] = snapshot
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    internal fun saveMapToFile(file: File, map: Map<String, CacheIndexSnapshot>) {
        try {
            val parent = file.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val tmp = File(parent, file.name + ".tmp")
            tmp.writeText(serializeMap(map))
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }

    internal fun loadMapFromFile(file: File): Map<String, CacheIndexSnapshot> {
        if (!file.isFile) return emptyMap()
        return try {
            parseMap(file.readText())
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun snapshotToJson(snapshot: CacheIndexSnapshot): JSONObject {
        val obj = JSONObject()
        obj.put("rootPath", snapshot.rootPath)
        obj.put("signature", snapshot.signature)
        obj.put("cacheVersion", snapshot.cacheVersion)
        obj.put("externalRootPaths", stringListToJson(snapshot.externalRootPaths))

        val foldersArr = JSONArray()
        for (folder in snapshot.folders) {
            foldersArr.put(folder.toJson())
        }
        obj.put("folders", foldersArr)

        val videosArr = JSONArray()
        for (video in snapshot.videos) {
            videosArr.put(videoToJson(video))
        }
        obj.put("videos", videosArr)
        return obj
    }

    private fun snapshotFromJson(obj: JSONObject): CacheIndexSnapshot? {
        val rootPath = obj.optString("rootPath", "")
        if (rootPath.isEmpty()) return null
        val signature = obj.optLong("signature", 0L)
        val cacheVersion = obj.optLong("cacheVersion", 0L)
        val externalRootPaths = jsonToStringList(obj.optJSONArray("externalRootPaths"))

        val foldersArr = obj.optJSONArray("folders") ?: JSONArray()
        val folders = ArrayList<VideoFolder>(foldersArr.length())
        for (i in 0 until foldersArr.length()) {
            val folderObj = foldersArr.optJSONObject(i) ?: continue
            folders.add(VideoFolder.fromJson(folderObj))
        }

        val videosArr = obj.optJSONArray("videos") ?: JSONArray()
        val videos = ArrayList<LocalVideo>(videosArr.length())
        for (i in 0 until videosArr.length()) {
            val videoObj = videosArr.optJSONObject(i) ?: continue
            videos.add(videoFromJson(videoObj))
        }
        return CacheIndexSnapshot(rootPath, signature, cacheVersion, folders, videos, externalRootPaths)
    }

    private fun videoToJson(video: LocalVideo): JSONObject {
        val obj = JSONObject()
        obj.put("cover", video.cover ?: "")
        obj.put("title", video.title ?: "")
        obj.put("folderName", video.folderName ?: "")
        obj.put("externalRoot", video.externalRoot ?: "")
        obj.put("externalFolder", video.externalFolder ?: "")
        obj.put("size", video.size)
        obj.put("aid", video.aid)
        obj.put("cid", video.cid)
        obj.put("lastModified", video.lastModified)
        obj.put("resumeMs", video.resumeMs)
        obj.put("resumeDurationMs", video.resumeDurationMs)
        obj.put("resumePageIndex", video.resumePageIndex)
        obj.put("pageList", stringListToJson(video.pageList))
        obj.put("videoFileList", stringListToJson(video.videoFileList))
        obj.put("danmakuFileList", stringListToJson(video.danmakuFileList))
        obj.put("sizeList", longListToJson(video.sizeList))
        obj.put("qualityList", stringListToJson(video.qualityList))
        if (video.pageRootList != null) obj.put("pageRootList", stringListToJson(video.pageRootList))
        if (video.durationList != null) obj.put("durationList", longListToJson(video.durationList))
        return obj
    }

    private fun videoFromJson(obj: JSONObject): LocalVideo {
        val video = LocalVideo()
        video.cover = obj.optString("cover", "")
        video.title = obj.optString("title", "")
        video.folderName = obj.optString("folderName", "")
        val extRoot = obj.optString("externalRoot", "")
        video.externalRoot = if (extRoot.isEmpty()) null else extRoot
        video.externalFolder = obj.optString("externalFolder", "")
        video.size = obj.optLong("size", 0L)
        video.aid = obj.optLong("aid", 0L)
        video.cid = obj.optLong("cid", 0L)
        video.lastModified = obj.optLong("lastModified", 0L)
        video.resumeMs = obj.optLong("resumeMs", 0L)
        video.resumeDurationMs = obj.optLong("resumeDurationMs", 0L)
        video.resumePageIndex = obj.optInt("resumePageIndex", -1)
        video.pageList = jsonToStringList(obj.optJSONArray("pageList"))
        video.videoFileList = jsonToStringList(obj.optJSONArray("videoFileList"))
        video.danmakuFileList = jsonToStringList(obj.optJSONArray("danmakuFileList"))
        video.sizeList = jsonToLongList(obj.optJSONArray("sizeList"))
        video.qualityList = jsonToStringList(obj.optJSONArray("qualityList"))
        val pageRootsArr = obj.optJSONArray("pageRootList")
        if (pageRootsArr != null) video.pageRootList = jsonToStringList(pageRootsArr)
        val durationsArr = obj.optJSONArray("durationList")
        if (durationsArr != null) video.durationList = jsonToLongList(durationsArr)
        return video
    }

    private fun stringListToJson(list: List<String>?): JSONArray {
        val arr = JSONArray()
        if (list != null) {
            for (s in list) arr.put(s)
        }
        return arr
    }

    private fun longListToJson(list: List<Long>?): JSONArray {
        val arr = JSONArray()
        if (list != null) {
            for (v in list) arr.put(v)
        }
        return arr
    }

    private fun jsonToStringList(arr: JSONArray?): ArrayList<String> {
        if (arr == null) return ArrayList()
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) list.add(arr.optString(i, ""))
        return list
    }

    private fun jsonToLongList(arr: JSONArray?): ArrayList<Long> {
        if (arr == null) return ArrayList()
        val list = ArrayList<Long>(arr.length())
        for (i in 0 until arr.length()) list.add(arr.optLong(i, 0L))
        return list
    }

    internal fun copySnapshot(snapshot: CacheIndexSnapshot): CacheIndexSnapshot {
        val folders = ArrayList<VideoFolder>(snapshot.folders.size)
        for (f in snapshot.folders) folders.add(copyFolder(f))
        val videos = ArrayList<LocalVideo>(snapshot.videos.size)
        for (v in snapshot.videos) videos.add(copyVideo(v))
        return CacheIndexSnapshot(
            rootPath = snapshot.rootPath,
            signature = snapshot.signature,
            cacheVersion = snapshot.cacheVersion,
            folders = folders,
            videos = videos,
            externalRootPaths = ArrayList(snapshot.externalRootPaths)
        )
    }

    private fun copyFolder(src: VideoFolder): VideoFolder {
        val copy = VideoFolder()
        copy.name = src.name
        copy.createTime = src.createTime
        copy.videoTitles = if (src.videoTitles != null) ArrayList(src.videoTitles) else ArrayList()
        return copy
    }

    private fun copyVideo(src: LocalVideo): LocalVideo {
        val copy = LocalVideo()
        copy.cover = src.cover
        copy.title = src.title
        copy.folderName = src.folderName
        copy.externalRoot = src.externalRoot
        copy.externalFolder = src.externalFolder
        copy.size = src.size
        copy.aid = src.aid
        copy.cid = src.cid
        copy.lastModified = src.lastModified
        copy.resumeMs = src.resumeMs
        copy.resumeDurationMs = src.resumeDurationMs
        copy.resumePageIndex = src.resumePageIndex
        copy.pageList = if (src.pageList != null) ArrayList(src.pageList) else ArrayList()
        copy.videoFileList = if (src.videoFileList != null) ArrayList(src.videoFileList) else ArrayList()
        copy.danmakuFileList = if (src.danmakuFileList != null) ArrayList(src.danmakuFileList) else ArrayList()
        copy.sizeList = if (src.sizeList != null) ArrayList(src.sizeList) else ArrayList()
        copy.qualityList = if (src.qualityList != null) ArrayList(src.qualityList) else ArrayList()
        copy.pageRootList = src.pageRootList?.let { ArrayList(it) }
        copy.durationList = src.durationList?.let { ArrayList(it) }
        return copy
    }
}
