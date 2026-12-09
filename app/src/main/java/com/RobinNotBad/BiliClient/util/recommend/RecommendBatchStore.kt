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

    /** 读写删串行锁，防止异步落盘与退出/恢复并发读写同一文件。 */
    private val ioLock = Any()

    /**
     * 进程内热缓存：在后台写盘尚未完成前或反复进出页面时，[load] 可直接拿到最新快照。
     */
    private var cacheInitialized = false
    private var cachedSnapshot: Snapshot? = null

    /** 递增写序列号：每次保存或清空自增，过期异步任务拿到锁时直接跳过，防止把已清空的存档写回磁盘。 */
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
        synchronized(ioLock) {
            cacheInitialized = false
            cachedSnapshot = null
            writeSeq = 0L
        }
    }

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
        synchronized(ioLock) {
            cachedSnapshot = trimmed
            cacheInitialized = true
            ++writeSeq
            writeToDirLocked(dir, trimmed)
        }
    }

    /**
     * 异步保存存档：先在调用线程完成轻量截断拷贝与热缓存更新，再放到后台线程写盘。
     *
     * 避免在 UI 线程（如 `RecommendActivity.onStop` 或下拉刷新）做 Java 序列化阻塞界面，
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
        synchronized(ioLock) {
            cachedSnapshot = trimmed
            cacheInitialized = true
            seq = ++writeSeq
        }
        executor(Runnable {
            synchronized(ioLock) {
                if (seq != writeSeq) return@Runnable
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

    internal fun loadFromDir(dir: File): Snapshot? {
        synchronized(ioLock) {
            if (cacheInitialized) return cachedSnapshot
            val loaded = readFromDirLocked(dir)
            cachedSnapshot = loaded
            cacheInitialized = true
            return loaded
        }
    }

    internal fun readFromDirLocked(dir: File): Snapshot? {
        val target = fileIn(dir)
        if (!target.exists()) return null
        var input: ObjectInputStream? = null
        try {
            input = ObjectInputStream(FileInputStream(target))
            val raw = input.readObject() as? Array<*> ?: return discard(target)
            if (raw.size < 6) return discard(target)
            if ((raw[0] as? Int) != VERSION) return discard(target)
            val savedAt = raw[1] as? Long ?: 0L
            val nextPage = raw[2] as? Int ?: 1
            val appCursor = raw[3] as? String ?: ""
            val freshType = raw[4] as? Int ?: 3
            val cards = (raw[5] as? List<*>)?.filterIsInstance<VideoCard>() ?: emptyList()
            if (cards.isEmpty()) return discard(target)
            return Snapshot(cards, nextPage, appCursor, freshType, savedAt)
        } catch (e: Throwable) {
            logWarn("上一批推荐存档读取失败，已丢弃：" + e)
            return discard(target)
        } finally {
            try {
                input?.close()
            } catch (_: Throwable) {
            }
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
        synchronized(ioLock) {
            cachedSnapshot = null
            cacheInitialized = true
            ++writeSeq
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
