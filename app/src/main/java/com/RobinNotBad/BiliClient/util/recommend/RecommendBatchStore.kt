package com.RobinNotBad.BiliClient.util.recommend

import android.content.Context
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.RecommendBatchPolicy
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream

/**
 * 「上一批推荐」的本地存档（控制台反馈 #311）。
 *
 * ## 为什么落盘
 *
 * 推荐页每次进来都会换一批，用户想回头看一眼刚才那批就只能退出重进——重进又是新的一批。
 * 存档要跨进程保留：用户在推荐页按了刷新、退出去看视频、再回来，仍然能换回刷新前那一批。
 *
 * ## 存什么
 *
 * 除了卡片列表，还必须存**翻页游标**：
 * - [Snapshot.nextPage]：网页源的 fresh_idx；
 * - [Snapshot.appCursor]：APP 推荐流的游标（两套东西，见 RecommendActivity 的字段注释）；
 * - [Snapshot.freshType]：这一批用的 fresh_type（3 / 4 交替）。
 *
 * 只存卡片不存游标，恢复之后继续往下拉会用「最新那批」的游标，服务端又从头给一批，
 * 表现为「换回去之后下拉，全是重复内容」。
 *
 * ## 格式
 *
 * 文件里是一个 Java 序列化的 Object 数组（[VideoCard] 本来就是 Serializable），第一项是版本号。
 * 版本不符、读取抛异常、内容为空都当作「没有存档」并顺手删掉文件——绝不能因为一份坏存档让推荐页打不开。
 */
object RecommendBatchStore {

    private const val FILE_NAME = "recommend_prev_batch.bin"

    /** 存档格式版本；字段含义变了就 +1，老文件会被丢弃而不是误读。 */
    private const val VERSION = 1

    /** 内存快照与序号的短临界区锁：绝不在持锁期间执行磁盘 I/O。 */
    private val stateLock = Any()

    /** 磁盘读写删的串行锁：只在后台任务或同步持久化路径内持有。 */
    private val diskLock = Any()

    /** 串行化后台磁盘任务，避免并发读写删竞态及占用多个线程池线程。 */
    private val diskQueue = ArrayDeque<Runnable>()
    private var diskWorkerRunning = false

    /**
     * 进程内热缓存：在后台写盘尚未完成前或反复进出页面时，[load] / [peekCached] 可直接拿到最新快照。
     */
    private var cacheInitialized = false
    private var cachedSnapshot: Snapshot? = null

    /** 递增写序列号：每次保存或清空自增，过期异步任务拿到执行权时直接跳过，防止把已清空/已过期的存档写回磁盘或覆写内存。 */
    private var writeSeq: Long = 0L

    /** 一份「上一批」存档。 */
    data class Snapshot(
        val cards: List<VideoCard>,
        val nextPage: Int,
        val appCursor: String,
        val freshType: Int,
        val savedAt: Long
    )

    private fun fileIn(dir: File): File = File(dir, FILE_NAME)

    internal fun resetCacheForTest() {
        synchronized(stateLock) {
            cacheInitialized = false
            cachedSnapshot = null
            writeSeq = 0L
            diskQueue.clear()
            diskWorkerRunning = false
        }
    }

    /** 提交一个串行磁盘任务（不在 [stateLock] 内执行任务本身）。 */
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

    /**
     * 仅读取进程内热缓存；冷启动尚未完成读盘时返回 null，不触发磁盘 I/O。
     */
    @JvmStatic
    fun peekCached(): Snapshot? = synchronized(stateLock) {
        if (cacheInitialized) cachedSnapshot else null
    }

    /** 内存热缓存是否已就绪（含「已确认无存档」的 null 状态）。 */
    @JvmStatic
    fun isCacheInitialized(): Boolean = synchronized(stateLock) { cacheInitialized }

    /**
     * 保存存档（覆盖旧的：只留一份，用户口径 2026-11-28）。
     *
     * 先写 .tmp 再改名，写到一半被杀进程也不会留下半个文件把下一次读取坑掉。
     * 失败只记日志：存档丢了顶多少一个「回到上一批」，不能影响推荐流本身。
     */
    @JvmStatic
    fun save(context: Context?, snapshot: Snapshot) {
        val ctx = context ?: return
        if (!RecommendBatchPolicy.shouldRemember(snapshot.cards.size)) return
        val trimmed = snapshot.copy(cards = ArrayList(RecommendBatchPolicy.fit(snapshot.cards)))
        val dir = ctx.applicationContext?.filesDir ?: ctx.filesDir
        val seq: Long
        synchronized(stateLock) {
            cachedSnapshot = trimmed
            cacheInitialized = true
            seq = ++writeSeq
        }
        synchronized(diskLock) {
            val current = synchronized(stateLock) { writeSeq }
            if (seq != current) return
            writeToDirLocked(dir, trimmed)
        }
    }

    /**
     * 异步保存存档：先在调用线程完成轻量截断拷贝与热缓存更新，再放到串行后台队列写盘。
     *
     * 避免在 UI 线程（如 `RecommendActivity.onStop` 或下拉刷新）做 Java 序列化或等写盘锁阻塞界面，
     * 同时借助递增序列号保证后发起的 `clear` 或更新不会被早先排队的写盘覆盖。
     */
    @JvmStatic
    fun persistAsync(context: Context?, snapshot: Snapshot) {
        val ctx = context ?: return
        if (!RecommendBatchPolicy.shouldRemember(snapshot.cards.size)) return
        val dir = ctx.applicationContext?.filesDir ?: ctx.filesDir
        persistAsyncToDir(dir, snapshot) { runnable -> CenterThreadPool.run(runnable) }
    }

    internal fun persistAsyncToDir(dir: File, snapshot: Snapshot, executor: (Runnable) -> Unit) {
        if (!RecommendBatchPolicy.shouldRemember(snapshot.cards.size)) return
        // 在调用线程同步做浅拷贝与截断，避免后台线程并发遍历页面正在修改的列表。
        val trimmed = snapshot.copy(cards = ArrayList(RecommendBatchPolicy.fit(snapshot.cards)))
        val seq: Long
        synchronized(stateLock) {
            cachedSnapshot = trimmed
            cacheInitialized = true
            seq = ++writeSeq
        }
        enqueueDiskTask(executor, Runnable {
            synchronized(diskLock) {
                val stillLatest = synchronized(stateLock) { seq == writeSeq }
                if (!stillLatest) return@Runnable
                writeToDirLocked(dir, trimmed)
            }
        })
    }

    internal fun writeToDirLocked(dir: File, snapshot: Snapshot) {
        var out: ObjectOutputStream? = null
        try {
            val target = fileIn(dir)
            val temp = File(target.parentFile, target.name + ".tmp")
            out = ObjectOutputStream(FileOutputStream(temp))
            out.writeObject(
                arrayOf<Any>(
                    VERSION,
                    snapshot.savedAt,
                    snapshot.nextPage,
                    snapshot.appCursor,
                    snapshot.freshType,
                    ArrayList(RecommendBatchPolicy.fit(snapshot.cards))
                )
            )
            out.flush()
            out.close()
            out = null
            if (target.exists()) target.delete()
            temp.renameTo(target)
        } catch (e: Throwable) {
            logWarn("上一批推荐存档失败：" + e)
        } finally {
            try {
                out?.close()
            } catch (_: Throwable) {
            }
        }
    }

    /** 读存档；没有、坏了、版本不符都返回 null（坏文件顺手删掉）。 */
    @JvmStatic
    fun load(context: Context?): Snapshot? {
        val ctx = context ?: return null
        val dir = ctx.applicationContext?.filesDir ?: ctx.filesDir
        return loadFromDir(dir)
    }

    /**
     * 异步读存档：热命中时同步返回（不派发任务、不等写盘锁）；
     * 冷启动时把磁盘反序列化交给后台串行队列，回调在后台线程触发（若结果仍有效）。
     *
     * 返回值：`true` 表示已同步命中热缓存并立即回调；`false` 表示已发起后台冷读。
     */
    @JvmStatic
    fun loadAsync(context: Context?, onLoaded: (Snapshot?) -> Unit): Boolean {
        val ctx = context ?: run {
            onLoaded(null)
            return true
        }
        val dir = ctx.applicationContext?.filesDir ?: ctx.filesDir
        return loadAsyncFromDir(dir, { runnable -> CenterThreadPool.run(runnable) }, onLoaded)
    }

    internal fun loadAsyncFromDir(
        dir: File,
        executor: (Runnable) -> Unit,
        onLoaded: (Snapshot?) -> Unit
    ): Boolean {
        val hit: Snapshot?
        val isHit: Boolean
        val expectedSeq: Long
        synchronized(stateLock) {
            if (cacheInitialized) {
                isHit = true
                hit = cachedSnapshot
                expectedSeq = writeSeq
            } else {
                isHit = false
                hit = null
                expectedSeq = writeSeq
            }
        }
        if (isHit) {
            onLoaded(hit)
            return true
        }
        enqueueDiskTask(executor, Runnable {
            val snapshot = synchronized(diskLock) disk@{
                synchronized(stateLock) {
                    if (writeSeq != expectedSeq) return@Runnable
                    // 同一代的另一页可能已先读完。当前订阅者仍应收到结果，包括确认无存档的 null。
                    if (cacheInitialized) return@disk cachedSnapshot
                }
                val loaded = readFromDirLocked(dir)
                synchronized(stateLock) {
                    // 读盘时允许刷新和清空；写序列变化后不能把旧快照放回缓存。
                    if (writeSeq != expectedSeq) return@Runnable
                    if (!cacheInitialized) {
                        cachedSnapshot = loaded
                        cacheInitialized = true
                    }
                    cachedSnapshot
                }
            }
            if (synchronized(stateLock) { writeSeq == expectedSeq }) onLoaded(snapshot)
        })
        return false
    }

    internal fun loadFromDir(dir: File): Snapshot? {
        val expectedSeq: Long
        synchronized(stateLock) {
            if (cacheInitialized) return cachedSnapshot
            expectedSeq = writeSeq
        }
        val loaded = synchronized(diskLock) {
            synchronized(stateLock) {
                if (cacheInitialized) return cachedSnapshot
            }
            readFromDirLocked(dir)
        }
        synchronized(stateLock) {
            if (cacheInitialized) return cachedSnapshot
            if (writeSeq != expectedSeq) return cachedSnapshot
            cachedSnapshot = loaded
            cacheInitialized = true
            return loaded
        }
    }

    internal fun readFromDirLocked(dir: File): Snapshot? {
        val target = fileIn(dir)
        if (!target.exists()) return null
        var fis: FileInputStream? = null
        var input: ObjectInputStream? = null
        var shouldDiscard = false
        try {
            fis = FileInputStream(target)
            input = ObjectInputStream(fis)
            val raw = input.readObject() as? Array<*>
            if (raw == null || raw.size < 6 || (raw[0] as? Int) != VERSION) {
                shouldDiscard = true
                return null
            }
            val savedAt = raw[1] as? Long ?: 0L
            val nextPage = raw[2] as? Int ?: 1
            val appCursor = raw[3] as? String ?: ""
            val freshType = raw[4] as? Int ?: 3
            val cards = (raw[5] as? List<*>)?.filterIsInstance<VideoCard>() ?: emptyList()
            if (cards.isEmpty()) {
                shouldDiscard = true
                return null
            }
            return Snapshot(cards, nextPage, appCursor, freshType, savedAt)
        } catch (e: Throwable) {
            logWarn("上一批推荐存档读取失败，已丢弃：" + e)
            shouldDiscard = true
            return null
        } finally {
            try {
                input?.close()
            } catch (_: Throwable) {
            }
            try {
                fis?.close()
            } catch (_: Throwable) {
            }
            // 先关流再删文件：Windows 上句柄未释放时 delete() 会失败（ObjectInputStream 构造失败时 input 仍为 null）。
            if (shouldDiscard) discard(target)
        }
    }

    /** 换回上一批之后就没得再换了（只留一份），把文件删掉。 */
    @JvmStatic
    fun clear(context: Context?) {
        val ctx = context ?: return
        val dir = ctx.applicationContext?.filesDir ?: ctx.filesDir
        clearInDir(dir)
    }

    internal fun clearInDir(dir: File) {
        synchronized(stateLock) {
            cachedSnapshot = null
            cacheInitialized = true
            ++writeSeq
        }
        synchronized(diskLock) {
            try {
                fileIn(dir).delete()
            } catch (e: Throwable) {
                logWarn("上一批推荐存档清理失败：" + e)
            }
        }
    }

    private fun discard(target: File): Snapshot? {
        try {
            target.delete()
        } catch (_: Throwable) {
        }
        return null
    }

    private fun logWarn(msg: String) {
        try {
            Logu.w(msg)
        } catch (_: Throwable) {
            // 纯 JVM 单测环境无 android.util.Log 实现时兜底忽略
        }
    }
}
