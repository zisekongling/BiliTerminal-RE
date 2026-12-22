package com.RobinNotBad.BiliClient.util.recommend

import android.content.Context
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.RecommendPagePolicy
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 推荐视频的跨刷新 / 跨会话去重记忆（按账号隔离，最多保留最近 [MAX_SIZE] 条，FIFO 淘汰）。
 *
 * ## 为什么单独落盘
 *
 * - 此前 `RecommendActivity` 只在实例内存里维护 `loadedBvids` / `loadedTitles`，且下拉刷新时直接清空；
 *   设置里的「推荐视频去重」开关（[com.RobinNotBad.BiliClient.util.SharedPreferencesUtil.RECOMMEND_DEDUP_ENABLE]）
 *   没有任何地方读取，导致刷新、切页重进或重启后依然频繁刷到重复视频。
 * - 1000 条 `bvid` + `titleKey` 序列化后约 50~70 KB，放进全局 SharedPreferences 会在每次刷新时全量重写
 *   整个配置 XML；拆成 `filesDir` 下按账号分文件的独立 JSON + 进程内热缓存 + 后台串行原子落盘，
 *   既不阻塞主线程，也不污染全局 SP。
 *
 * ## 覆盖范围与开关语义
 *
 * - 首页推荐（`RecommendActivity`）与短视频「推荐页视频」（`RecommendPageFeedSource`）共用同一份记录。
 * - 开关开启时：同时过滤「当前列表已上屏」和「历史 1000 条已显示」；按 `bvid` + `(upMid, 标题)` 双重判重。
 * - 开关关闭时：不读取也不拦截历史记录，但当前列表往下滑翻页仍保留列表内防重（见 [filterBatch]）。
 */
object RecommendDedupStore {

    private const val FILE_PREFIX = "recommend_dedup_seen_"
    private const val FILE_SUFFIX = ".json"
    private const val FORMAT_VERSION = 1

    /** 每个账号最多记住多少条已显示过的推荐视频（bvid 与标题键各自封顶，超出后按 FIFO 淘汰最旧记录）。 */
    const val MAX_SIZE: Int = 1000

    /** 不可变的历史去重快照。 */
    data class History(
        val bvids: Set<String>,
        val titles: Set<String>
    ) {
        val isEmpty: Boolean get() = bvids.isEmpty() && titles.isEmpty()

        companion object {
            @JvmField
            val EMPTY = History(emptySet(), emptySet())
        }
    }

    /**
     * 单批候选卡片的过滤结果。
     *
     * @property fresh 严格去重结果：排除空 bvid、批内重复、当前列表重复，以及（开启去重时）历史去重库重复。
     * @property sessionFresh 仅排除空 bvid、批内重复和当前列表重复的结果；用于首屏/刷新连续多页全命中历史去重时的防白屏兜底。
     * @property droppedByHistory 本批是否至少有一条卡片被历史去重库拦截。
     */
    data class FilterResult(
        val fresh: List<VideoCard>,
        val sessionFresh: List<VideoCard>,
        val droppedByHistory: Boolean
    )

    private class CacheEntry(
        val bvids: LinkedHashSet<String>,
        val titles: LinkedHashSet<String>,
        var writeSeq: Long = 0L
    )

    /** 短临界区锁：仅保护内存缓存、写序号和后台磁盘队列，绝不持锁执行 I/O。 */
    private val stateLock = Any()

    /** 磁盘读写串行锁：仅在后台线程或单测里持有。 */
    private val diskLock = Any()

    private val cacheByOwner = HashMap<Long, CacheEntry>()
    private val diskQueue = ArrayDeque<Runnable>()
    private var diskWorkerRunning = false

    /** 账号 mid 归一：未登录（<= 0）统一落到 0 号槽。 */
    @JvmStatic
    fun normalizeOwner(ownerMid: Long): Long = if (ownerMid > 0L) ownerMid else 0L

    internal fun fileIn(dir: File, ownerMid: Long): File =
        File(dir, "$FILE_PREFIX${normalizeOwner(ownerMid)}$FILE_SUFFIX")

    internal fun resetForTest() {
        synchronized(stateLock) {
            cacheByOwner.clear()
            diskQueue.clear()
            diskWorkerRunning = false
        }
    }

    /**
     * 过滤一批候选卡片（纯函数，不修改入参集合）。
     *
     * - 空 bvid 直接丢弃；
     * - 同一批内、以及与当前列表（[sessionBvids] / [sessionTitles]）重复的卡片一律丢弃；
     * - [dedupEnabled] 为 true 时，再剔除命中 [history]（bvid 或同 UP 同标题）的卡片；
     * - [dedupEnabled] 为 false 时，不做历史去重（`fresh == sessionFresh`）。
     */
    @JvmStatic
    fun filterBatch(
        cards: List<VideoCard>?,
        sessionBvids: Set<String>,
        sessionTitles: Set<String>,
        history: History,
        dedupEnabled: Boolean
    ): FilterResult {
        if (cards.isNullOrEmpty()) return FilterResult(emptyList(), emptyList(), droppedByHistory = false)
        val fresh = ArrayList<VideoCard>(cards.size)
        val sessionFresh = ArrayList<VideoCard>(cards.size)
        val batchBvids = HashSet<String>(cards.size)
        val batchTitles = HashSet<String>(cards.size)
        var droppedByHistory = false

        for (card in cards) {
            val bvid = card.bvid?.trim().orEmpty()
            if (bvid.isEmpty()) continue
            if (bvid in sessionBvids || bvid in batchBvids) continue
            val titleKey = RecommendPagePolicy.titleKey(card)
            if (titleKey != null && (titleKey in sessionTitles || titleKey in batchTitles)) continue

            batchBvids.add(bvid)
            if (titleKey != null) batchTitles.add(titleKey)
            sessionFresh.add(card)

            val hitHistory = dedupEnabled && (
                bvid in history.bvids || (titleKey != null && titleKey in history.titles)
            )
            if (hitHistory) {
                droppedByHistory = true
                continue
            }
            fresh.add(card)
        }
        return FilterResult(fresh, sessionFresh, droppedByHistory)
    }

    /**
     * 合并集合并按 FIFO 上限裁剪：保留从旧到新的顺序，新项追加到队尾（已存在项刷新至队尾），
     * 超出 [maxSize] 时从队头（最旧）淘汰。
     */
    @JvmStatic
    @JvmOverloads
    fun merge(
        current: Collection<String>,
        incoming: Collection<String>,
        maxSize: Int = MAX_SIZE
    ): LinkedHashSet<String> {
        val cap = maxSize.coerceAtLeast(1)
        val merged = LinkedHashSet<String>(minOf(current.size + incoming.size, cap + 16))
        for (raw in current) {
            val v = raw.trim()
            if (v.isNotEmpty()) merged.add(v)
        }
        for (raw in incoming) {
            val v = raw.trim()
            if (v.isEmpty()) continue
            // 兜底重展示同一条时刷新到队尾，避免下一批立刻再把它放出来
            if (merged.contains(v)) merged.remove(v)
            merged.add(v)
        }
        trimToSize(merged, cap)
        return merged
    }

    /** 编码为 JSON 字符串。 */
    @JvmStatic
    fun encode(bvids: Collection<String>, titles: Collection<String>): String {
        val root = JSONObject()
        root.put("v", FORMAT_VERSION)
        val bArr = JSONArray()
        for (b in bvids) {
            if (b.isNotEmpty()) bArr.put(b)
        }
        val tArr = JSONArray()
        for (t in titles) {
            if (t.isNotEmpty()) tArr.put(t)
        }
        root.put("b", bArr)
        root.put("t", tArr)
        return root.toString()
    }

    /** 解码 JSON；空串、版本不符或坏数据一律回落为空，不抛异常。 */
    @JvmStatic
    @JvmOverloads
    fun decode(raw: String?, maxSize: Int = MAX_SIZE): Pair<LinkedHashSet<String>, LinkedHashSet<String>> {
        val empty = LinkedHashSet<String>() to LinkedHashSet<String>()
        if (raw.isNullOrBlank()) return empty
        return try {
            val root = JSONObject(raw)
            if (root.optInt("v", -1) != FORMAT_VERSION) return empty
            val cap = maxSize.coerceAtLeast(1)
            val bvids = parseStringSet(root.optJSONArray("b"), cap)
            val titles = parseStringSet(root.optJSONArray("t"), cap)
            bvids to titles
        } catch (_: Throwable) {
            empty
        }
    }

    private fun parseStringSet(arr: JSONArray?, maxSize: Int): LinkedHashSet<String> {
        val out = LinkedHashSet<String>()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty()) out.add(s)
        }
        trimToSize(out, maxSize)
        return out
    }

    private fun trimToSize(set: LinkedHashSet<String>, maxSize: Int) {
        if (set.size <= maxSize) return
        val it = set.iterator()
        var toDrop = set.size - maxSize
        while (toDrop > 0 && it.hasNext()) {
            it.next()
            it.remove()
            toDrop--
        }
    }

    /**
     * 读取指定账号的历史去重快照（应在后台线程调用；热缓存命中时无磁盘 I/O）。
     */
    @JvmStatic
    fun load(context: Context?, ownerMid: Long): History {
        val ctx = context ?: return History.EMPTY
        val dir = ctx.applicationContext?.filesDir ?: ctx.filesDir ?: return History.EMPTY
        return loadFromDir(dir, ownerMid)
    }

    internal fun loadFromDir(dir: File, ownerMid: Long): History {
        val owner = normalizeOwner(ownerMid)
        synchronized(stateLock) {
            cacheByOwner[owner]?.let { return snapshotOf(it) }
        }
        val fromDisk = synchronized(diskLock) {
            synchronized(stateLock) {
                cacheByOwner[owner]?.let { return snapshotOf(it) }
            }
            readFileLocked(fileIn(dir, owner))
        }
        synchronized(stateLock) {
            cacheByOwner[owner]?.let { return snapshotOf(it) }
            val entry = CacheEntry(fromDisk.first, fromDisk.second)
            cacheByOwner[owner] = entry
            return snapshotOf(entry)
        }
    }

    /**
     * 记下新上屏的推荐卡片：热缓存已就绪时立即在内存中生效，磁盘写入排入串行后台队列。
     */
    @JvmStatic
    fun recordAsync(context: Context?, ownerMid: Long, cards: List<VideoCard>) {
        if (cards.isEmpty()) return
        val ctx = context ?: return
        val dir = ctx.applicationContext?.filesDir ?: ctx.filesDir ?: return
        recordAsyncToDir(dir, ownerMid, cards) { runnable -> CenterThreadPool.run(runnable) }
    }

    internal fun recordAsyncToDir(
        dir: File,
        ownerMid: Long,
        cards: List<VideoCard>,
        executor: (Runnable) -> Unit
    ) {
        if (cards.isEmpty()) return
        val newBvids = ArrayList<String>(cards.size)
        val newTitles = ArrayList<String>(cards.size)
        for (card in cards) {
            val bvid = card.bvid?.trim().orEmpty()
            if (bvid.isNotEmpty()) newBvids.add(bvid)
            val titleKey = RecommendPagePolicy.titleKey(card)
            if (!titleKey.isNullOrEmpty()) newTitles.add(titleKey)
        }
        if (newBvids.isEmpty() && newTitles.isEmpty()) return

        val owner = normalizeOwner(ownerMid)
        val immediatePayload: Pair<Long, String>? = synchronized(stateLock) {
            val cached = cacheByOwner[owner]
            if (cached != null) {
                val mergedBvids = merge(cached.bvids, newBvids)
                val mergedTitles = merge(cached.titles, newTitles)
                cached.bvids.clear()
                cached.bvids.addAll(mergedBvids)
                cached.titles.clear()
                cached.titles.addAll(mergedTitles)
                val seq = ++cached.writeSeq
                seq to encode(cached.bvids, cached.titles)
            } else {
                null
            }
        }

        if (immediatePayload != null) {
            val (seq, json) = immediatePayload
            enqueueDiskTask(executor, Runnable {
                synchronized(diskLock) {
                    val stillLatest = synchronized(stateLock) {
                        cacheByOwner[owner]?.writeSeq == seq
                    }
                    if (!stillLatest) return@Runnable
                    writeFileLocked(fileIn(dir, owner), json)
                }
            })
        } else {
            // 冷态首次直接写入：后台先读盘再合并，避免覆盖磁盘已有记录
            enqueueDiskTask(executor, Runnable {
                synchronized(diskLock) {
                    val existing = synchronized(stateLock) { cacheByOwner[owner] }
                    val base = if (existing == null) readFileLocked(fileIn(dir, owner)) else null
                    val (seq, json) = synchronized(stateLock) {
                        val entry = cacheByOwner.getOrPut(owner) {
                            CacheEntry(base?.first ?: LinkedHashSet(), base?.second ?: LinkedHashSet())
                        }
                        val mergedBvids = merge(entry.bvids, newBvids)
                        val mergedTitles = merge(entry.titles, newTitles)
                        entry.bvids.clear()
                        entry.bvids.addAll(mergedBvids)
                        entry.titles.clear()
                        entry.titles.addAll(mergedTitles)
                        val nextSeq = ++entry.writeSeq
                        nextSeq to encode(entry.bvids, entry.titles)
                    }
                    val stillLatest = synchronized(stateLock) {
                        cacheByOwner[owner]?.writeSeq == seq
                    }
                    if (stillLatest) writeFileLocked(fileIn(dir, owner), json)
                }
            })
        }
    }

    private fun snapshotOf(entry: CacheEntry): History =
        History(HashSet(entry.bvids), HashSet(entry.titles))

    private fun enqueueDiskTask(executor: (Runnable) -> Unit, task: Runnable) {
        val shouldStart: Boolean
        synchronized(stateLock) {
            diskQueue.addLast(task)
            if (diskWorkerRunning) {
                shouldStart = false
            } else {
                diskWorkerRunning = true
                shouldStart = true
            }
        }
        if (shouldStart) {
            executor(Runnable { drainDiskQueue() })
        }
    }

    private fun drainDiskQueue() {
        while (true) {
            val next = synchronized(stateLock) {
                if (diskQueue.isEmpty()) {
                    diskWorkerRunning = false
                    return
                }
                diskQueue.removeFirst()
            }
            next.run()
        }
    }

    private fun readFileLocked(target: File): Pair<LinkedHashSet<String>, LinkedHashSet<String>> {
        if (!target.isFile) return LinkedHashSet<String>() to LinkedHashSet<String>()
        return try {
            val raw = target.readText(Charsets.UTF_8)
            val parsed = decode(raw)
            if (raw.isNotBlank() && parsed.first.isEmpty() && parsed.second.isEmpty()) {
                // 坏文件或旧格式：静默删掉，避免每次冷启都反复解析失败
                runCatching { target.delete() }
            }
            parsed
        } catch (e: Throwable) {
            logWarn("读取推荐去重记录失败，已忽略：" + e)
            runCatching { target.delete() }
            LinkedHashSet<String>() to LinkedHashSet<String>()
        }
    }

    private fun writeFileLocked(target: File, json: String) {
        val temp = File(target.parentFile, target.name + ".tmp")
        try {
            target.parentFile?.mkdirs()
            temp.writeText(json, Charsets.UTF_8)
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                // 个别文件系统 renameTo 失败时直接覆盖目标文件并清掉临时文件
                target.writeText(json, Charsets.UTF_8)
                temp.delete()
            }
        } catch (e: Throwable) {
            logWarn("保存推荐去重记录失败：" + e)
            runCatching { temp.delete() }
        }
    }

    private fun logWarn(msg: String) {
        try {
            Logu.w(msg)
        } catch (_: Throwable) {
            // 纯 JVM 单测环境无 android.util.Log 实现时兜底忽略
        }
    }
}
