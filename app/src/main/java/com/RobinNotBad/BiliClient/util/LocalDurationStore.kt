package com.RobinNotBad.BiliClient.util

import android.media.MediaMetadataRetriever
import org.json.JSONObject
import java.io.File

/**
 * 缓存视频的**时长**取数与缓存（26.11.29，卡片时长功能）。
 *
 * ## 为什么不能直接用元数据里现成的值
 *
 * `.video_meta.json` 里只有一个 `durationMs`，而且**只有播放并保存过进度之后才有值**
 * （见 [VideoMetaManager.saveProgress]）。也就是说：一个刚下载完、还没点开过的缓存，
 * 卡片上根本无从知道时长；多 P 合集里的其他集更加不可能有。
 *
 * 所以这里的做法是「**扫盘探一次、结果落盘**」：
 *
 * 1. 扫描缓存时先用 [cachedSeconds] 读缓存（不碰视频文件本身，很快）；
 * 2. 没读到的交给后台线程 [probeAndStore]，用系统 [MediaMetadataRetriever] 读一次容器头；
 * 3. 探测结果同时写进**该页目录的 `.video_meta.json`**（`durationProbedMs`）和
 *    应用私有索引（见下），下次进缓存页直接命中，不再探测。
 *
 * ## 两级缓存的理由
 *
 * - **写元数据**：跟着缓存目录走。用户改缓存位置 / 迁移目录后时长还能读到，卸载重装也不丢。
 * - **私有索引**（SharedPreferences 里的 JSON）：扫自**别的分支**的缓存目录是只读的
 *   （见 [com.RobinNotBad.BiliClient.model.LocalVideo.externalRoot]），一个字节都不能往那边写；
 *   这些条目就只存在私有索引里。
 *
 * 索引键带 `size + mtime`：同一路径重新下载成别的视频（或换了清晰度）时，旧值自动失效。
 *
 * ## 线程
 *
 * 除 [probeAndStore] / [probe] 外都可以在主线程调用（只是查表 + 偶尔读一个小 JSON）；
 * 探测本身会打开视频文件，**必须在后台线程**调用（见 [CenterThreadPool]）。
 */
object LocalDurationStore {

    /** 私有索引在 SharedPreferences 里的键；带版本号，格式变了直接换键即可。 */
    private const val PREF_KEY = "cache_duration_index_v1"

    /** 与 [VideoMetaManager] 用的文件名一致：元数据永远在本级目录里。 */
    private const val META_FILE = ".video_meta.json"

    /**
     * 索引上限。缓存页正常几十条、多 P 一集一条，正常情况下远到不了；
     * 到顶时按「最久没更新的先丢」截断，丢掉只是下次重新探测一次，不影响正确性。
     */
    private const val MAX_ENTRIES = 800

    private class Entry(val size: Long, val modified: Long, val seconds: Long)

    private val entries = HashMap<String, Entry>()

    private var loaded = false

    /** 扫描期间从元数据回填内存表后延迟落盘，扫完再统一 flush 一次，避免 O(N²) 写 SharedPreferences。 */
    private var dirty = false

    /** 读缓存过的时长（秒）。0 = 还不知道，调用方应排进后台探测。 */
    @Synchronized
    fun cachedSeconds(file: File): Long {
        if (!file.isFile) return 0L
        val size = file.length()
        val modified = file.lastModified()
        val path = file.absolutePath

        ensureLoaded()
        val hit = entries[path]
        if (hit != null) {
            // 文件被重新下载过（大小或时间变了）就当没缓存过
            if (hit.size == size && hit.modified == modified && hit.seconds > 0L) return hit.seconds
            entries.remove(path)
        }

        // 退回页面目录里的元数据（别的分支扫来的条目也可能带，读它不算写他人目录）
        val fromMeta = metaSeconds(file)
        if (fromMeta > 0L) {
            remember(path, size, modified, fromMeta)
            return fromMeta
        }
        return 0L
    }

    /**
     * 纯内存查表版（零磁盘 I/O）：供单遍扫描复用已知的 [size]、[modified] 与已读出的 [metaDurationProbedMs]。
     *
     * 回填进私有索引时默认不立刻写盘，调用方在整轮扫描结束后统一调 [flushIfDirty]。
     */
    @Synchronized
    fun cachedSeconds(
        path: String,
        size: Long,
        modified: Long,
        metaDurationProbedMs: Long
    ): Long {
        if (path.isEmpty()) return 0L
        ensureLoaded()
        val hit = entries[path]
        if (hit != null) {
            if (hit.size == size && hit.modified == modified && hit.seconds > 0L) return hit.seconds
            entries.remove(path)
        }
        val fromMeta = if (metaDurationProbedMs > 0L) metaDurationProbedMs / 1000L else 0L
        if (fromMeta > 0L) {
            remember(path, size, modified, fromMeta, flushNow = false)
            return fromMeta
        }
        return 0L
    }

    /** 若扫描过程中有新回填的时长条目，统一落盘一次。 */
    @Synchronized
    fun flushIfDirty() {
        if (!dirty) return
        flush()
        dirty = false
    }

    /**
     * 探测并落盘，返回秒数（0 = 探测失败，例如文件不完整、容器不认识）。
     *
     * **必须在后台线程调用**：它会打开视频文件读容器头。
     */
    fun probeAndStore(file: File): Long = probeAndStore(file, true)

    /**
     * 同上，且可以只进私有索引、不碰那个目录。
     *
     * @param persist false = 扫自**别的分支**的缓存目录（见 [LocalVideo.externalRoot] 的口径：
     *        那里一个字节都不能写），只记住时长供本次显示，元数据留给那个分支自己写。
     */
    fun probeAndStore(file: File, persist: Boolean): Long {
        val seconds = probe(file)
        if (seconds <= 0L) return 0L
        val size = file.length()
        val modified = file.lastModified()
        remember(file.absolutePath, size, modified, seconds)
        if (persist) writeMeta(file, seconds)
        return seconds
    }

    /**
     * 纯探测，不写任何东西。失败一律返回 0（缓存里什么格式都有，坏文件不该让整页崩）。
     */
    fun probe(file: File): Long {
        var retriever: MediaMetadataRetriever? = null
        return try {
            retriever = MediaMetadataRetriever()
            retriever.setDataSource(file.absolutePath)
            val text = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val ms = text?.trim()?.toLongOrNull() ?: 0L
            if (ms > 0L) ms / 1000L else 0L
        } catch (_: Exception) {
            0L
        } finally {
            try {
                retriever?.release()
            } catch (_: Exception) {
                // release 在个别机型上会抛 RuntimeException，吞掉即可
            }
        }
    }

    /** 从页面目录的 `.video_meta.json` 里读探测值（毫秒 → 秒）。读不到返回 0。 */
    private fun metaSeconds(file: File): Long {
        val dir = file.parentFile ?: return 0L
        if (!File(dir, META_FILE).isFile) return 0L
        val ms = try {
            VideoMetaManager.readMeta(dir).durationProbedMs
        } catch (_: Exception) {
            0L
        }
        return if (ms > 0L) ms / 1000L else 0L
    }

    /**
     * 把探测结果写回本级目录的元数据。
     *
     * **只在元数据文件已经存在时写**：`readMeta` 在文件缺失时会 new 一份空 meta，
     * 直接 save 会把 `folderName` 冲成空串 —— 那正好是反馈 #254「夹卡有数字、夹内为空」的形态。
     * 目录不可写（别的分支的缓存）同样跳过，只能留在私有索引里。
     */
    private fun writeMeta(file: File, seconds: Long) {
        val dir = file.parentFile ?: return
        if (!File(dir, META_FILE).isFile) return
        try {
            val meta = VideoMetaManager.readMeta(dir)
            val ms = seconds * 1000L
            if (meta.durationProbedMs == ms) return
            meta.durationProbedMs = ms
            VideoMetaManager.saveMeta(dir, meta)
        } catch (_: Exception) {
            // 时长只是显示优化，写不进去不影响缓存本身
        }
    }

    @Synchronized
    private fun remember(
        path: String,
        size: Long,
        modified: Long,
        seconds: Long,
        flushNow: Boolean = true
    ) {
        ensureLoaded()
        entries[path] = Entry(size, modified, seconds)
        if (entries.size > MAX_ENTRIES) {
            // 超上限时整表退化为「只留最近写的一半」，避免无界增长；丢掉的值下次重新探测
            val keep = entries.entries.toList().takeLast(MAX_ENTRIES / 2)
            entries.clear()
            for ((key, value) in keep) entries[key] = value
        }
        if (flushNow) {
            flush()
            dirty = false
        } else {
            dirty = true
        }
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val raw = try {
            SharedPreferencesUtil.getString(PREF_KEY, "")
        } catch (_: Exception) {
            ""
        }
        if (raw.isNullOrBlank()) return
        try {
            val json = JSONObject(raw)
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val array = json.optJSONArray(key) ?: continue
                if (array.length() < 3) continue
                val seconds = array.optLong(2, 0L)
                if (seconds <= 0L) continue
                entries[key] = Entry(array.optLong(0, 0L), array.optLong(1, 0L), seconds)
            }
        } catch (_: Exception) {
            entries.clear()
        }
    }

    private fun flush() {
        try {
            val json = JSONObject()
            for ((key, value) in entries) {
                val array = org.json.JSONArray()
                array.put(value.size)
                array.put(value.modified)
                array.put(value.seconds)
                json.put(key, array)
            }
            SharedPreferencesUtil.putString(PREF_KEY, json.toString())
        } catch (_: Exception) {
            // 索引只是加速，写失败就当没缓存
        }
    }
}
