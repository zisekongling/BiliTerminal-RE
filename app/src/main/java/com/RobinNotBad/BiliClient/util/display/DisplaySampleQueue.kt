package com.RobinNotBad.BiliClient.util.display

import org.json.JSONObject
import java.io.File
import kotlin.math.min
import kotlin.random.Random

/**
 * 屏幕数据的**本地待传队列**（纯文件操作，不碰 android.*，可单测）。
 *
 * 照 `util/PendingCrashStore.kt` 那套来：先落盘 → 再上传 → 成功才删；`.inflight` 改名认领防并发重复 POST；
 * 原子写（先写 `.tmp` 再改名）；条数与单文件体积都有上限。相对崩溃队列多出来的三件事：
 *
 * 1. **内容去重**：入队前按内容键（[DisplaySamplePayload.contentKey]）查重，同一份几何不重复入队；
 * 2. **有限重试 + 指数退避**：信封里记 `attempts` 与 `nextAttemptAt`，超 [MAX_ATTEMPTS] 次直接丢弃；
 * 3. **可整队清空**：[clear]，撤回授权时立刻把还没发出去的东西全删掉。
 *
 * 存的是**最终报文原文**（`payload`），补传时不再重新采集——采集到的屏幕状态下次启动已经不成立了。
 */
object DisplaySampleQueue {

    /** 暂存目录名（在 `filesDir` 下）。 */
    const val DIR_NAME = "display_pending"

    /** 最多保留几条，超了删最旧的。 */
    const val MAX_FILES = 12

    /** 单个信封文件的体积上限：报文上限 64 KiB，加上元数据与 JSON 转义，留一倍余量。 */
    const val MAX_FILE_BYTES = 192 * 1024

    /** 最多尝试几次（含首次），超了丢弃。 */
    const val MAX_ATTEMPTS = 4

    /** 退避基数：第一次失败后等 5 分钟。 */
    const val BASE_BACKOFF_MS = 5 * 60 * 1000L

    /** 退避上限：6 小时。 */
    const val MAX_BACKOFF_MS = 6 * 60 * 60 * 1000L

    /** 认领超过这么久还没结果，就当认领它的进程死在半路，回收重发。 */
    const val STALE_INFLIGHT_MS = 10 * 60 * 1000L

    const val KIND_SAMPLE = "sample"
    const val KIND_FEEDBACK = "feedback"

    const val INFLIGHT_SUFFIX = ".inflight"

    private const val SUFFIX = ".json"
    private const val TMP_SUFFIX = ".tmp"

    /** 队列里的一条：信封（`payload` 是最终上传的那串 JSON 原文）。 */
    data class Entry(
        val kind: String,
        val key: String,
        val payload: String,
        val attempts: Int,
        val nextAttemptAt: Long,
        val createdAt: Long
    )

    /** 入队结果。 */
    data class SaveResult(val file: File?, val duplicate: Boolean, val error: String?)

    /** 一次失败后的处置。 */
    sealed class FailureResult {
        /** 还在重试次数内，已写好退避时间。 */
        data class Retry(val attempts: Int, val nextAttemptAt: Long) : FailureResult()

        /** 次数用尽，已丢弃。 */
        object Discarded : FailureResult()

        /** 文件读不出来（坏文件），调用方应直接删掉。 */
        object Unreadable : FailureResult()
    }

    /** 取暂存目录。**不在这里 mkdirs**：读的时候目录不存在就是「没有待传」，写的时候才建。 */
    fun dirOf(filesDir: File?): File? = try {
        filesDir?.let { File(it, DIR_NAME) }
    } catch (t: Throwable) {
        null
    }

    /**
     * 入队一条。同一份内容键已排队（含正在上传的）时返回 `duplicate=true` 且**不写新文件**。
     */
    fun save(
        dir: File?,
        kind: String,
        key: String,
        payload: String,
        now: Long = System.currentTimeMillis()
    ): SaveResult {
        if (dir == null) return SaveResult(null, false, "没有可用的本地目录")
        if (payload.isBlank()) return SaveResult(null, false, "报文为空")
        val size = utf8Size(payload)
        if (size > DisplaySamplePayload.MAX_BYTES) {
            return SaveResult(null, false, "体积 $size 字节，超过上限 ${DisplaySamplePayload.MAX_BYTES} 字节")
        }
        return try {
            if (!dir.isDirectory && !dir.mkdirs()) return SaveResult(null, false, "本地目录建不出来")
            if (hasKey(dir, key)) return SaveResult(null, true, null)
            val entry = Entry(kind, key, payload, 0, 0L, now)
            val file = File(dir, newName())
            if (!writeAtomically(file, encode(entry))) return SaveResult(null, false, "写本地文件失败")
            prune(dir, MAX_FILES, file)
            SaveResult(file, false, null)
        } catch (t: Throwable) {
            SaveResult(null, false, "写本地文件出错：" + t.javaClass.simpleName)
        }
    }

    /** 队列里（含正在上传的）是否已经有这个内容键。 */
    fun hasKey(dir: File?, key: String): Boolean {
        if (dir == null || key.isBlank()) return false
        val all = try {
            dir.listFiles()
        } catch (t: Throwable) {
            null
        } ?: return false
        for (f in all) {
            if (!f.isFile) continue
            val name = f.name
            if (!name.endsWith(SUFFIX) && !name.endsWith(SUFFIX + INFLIGHT_SUFFIX)) continue
            val entry = read(f) ?: continue
            if (entry.key == key) return true
        }
        return false
    }

    /** 待传条目，**最旧的在前**（按修改时间，同一时间按文件名）。 */
    fun list(dir: File?): List<File> {
        if (dir == null) return emptyList()
        val all = try {
            dir.listFiles()
        } catch (t: Throwable) {
            null
        } ?: return emptyList()
        return all.filter { it.isFile && it.name.endsWith(SUFFIX) }
            .sortedWith(compareBy({ it.lastModified() }, { it.name }))
    }

    /** 待传条数（不含正在上传的）。 */
    fun pendingCount(dir: File?): Int = list(dir).size

    /** 读一条；文件不见了 / 体积超限 / 读失败 / 信封坏了都返回 null（调用方据此删文件）。 */
    fun read(file: File?): Entry? {
        if (file == null) return null
        return try {
            if (!file.isFile || file.length() > MAX_FILE_BYTES) return null
            val text = file.readText(Charsets.UTF_8)
            if (text.isBlank()) return null
            val root = JSONObject(text)
            val payload = root.stringValue("payload") ?: return null
            if (payload.isBlank()) return null
            val kind = root.stringValue("kind") ?: return null
            val key = root.stringValue("key") ?: return null
            Entry(
                kind = kind,
                key = key,
                payload = payload,
                attempts = root.intValue("attempts") ?: 0,
                nextAttemptAt = (root.opt("nextAttemptAt") as? Number)?.toLong() ?: 0L,
                createdAt = (root.opt("createdAt") as? Number)?.toLong() ?: 0L
            )
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * 认领一条：把 `x.json` 改名为 `x.json.inflight`，并把修改时间打成当前时间
     * （否则一条半小时前入队的记录一被认领就会被当成超时回收）。已被别人抢走返回 null。
     */
    fun claim(file: File?): File? {
        if (file == null) return null
        return try {
            if (!file.isFile) return null
            val inflight = File(file.parentFile, file.name + INFLIGHT_SUFFIX)
            if (inflight.exists()) return null
            if (!file.renameTo(inflight)) return null
            inflight.setLastModified(System.currentTimeMillis())
            inflight
        } catch (t: Throwable) {
            null
        }
    }

    /** 归还认领：把 `x.json.inflight` 改回 `x.json`。 */
    fun release(inflight: File?): Boolean {
        if (inflight == null) return false
        return try {
            val name = inflight.name
            if (!inflight.isFile || !name.endsWith(INFLIGHT_SUFFIX)) return false
            inflight.renameTo(File(inflight.parentFile, name.removeSuffix(INFLIGHT_SUFFIX)))
        } catch (t: Throwable) {
            false
        }
    }

    fun delete(file: File?): Boolean = try {
        file?.delete() == true
    } catch (t: Throwable) {
        false
    }

    /** 把文件推到队尾（失败后调，让下次先试别人）。 */
    fun touch(file: File?) {
        if (file == null) return
        try {
            file.setLastModified(System.currentTimeMillis())
        } catch (t: Throwable) {
            // 推不动就算了，最多是这条下次还被先试一次
        }
    }

    /** 回收「认领了但没结果」的文件，返回回收条数。 */
    fun recoverStaleInflight(
        dir: File?,
        now: Long = System.currentTimeMillis(),
        staleMs: Long = STALE_INFLIGHT_MS
    ): Int {
        if (dir == null) return 0
        val all = try {
            dir.listFiles()
        } catch (t: Throwable) {
            null
        } ?: return 0
        var recovered = 0
        for (f in all) {
            if (!f.isFile || !f.name.endsWith(INFLIGHT_SUFFIX)) continue
            try {
                if (now - f.lastModified() < staleMs) continue
                if (release(f)) recovered++
            } catch (t: Throwable) {
                // 单条回收获失败不影响其它
            }
        }
        return recovered
    }

    /** 只保留最新的 [max] 条。[keep] 是无论排序如何都要保住的那条（刚写进去的）。 */
    fun prune(dir: File?, max: Int = MAX_FILES, keep: File? = null) {
        if (max <= 0) return
        val files = list(dir)
        val overflow = files.size - max
        if (overflow <= 0) return
        files.asSequence()
            .filter { keep == null || it.absolutePath != keep.absolutePath }
            .take(overflow)
            .forEach { delete(it) }
    }

    /**
     * 记一次上传失败：次数 +1，并按指数退避写好下次可试时间；次数用尽就删掉。
     *
     * [file] 必须是**已归还**（不在 `.inflight`）的队列文件。
     */
    fun markFailure(file: File?, now: Long = System.currentTimeMillis()): FailureResult {
        val entry = read(file) ?: return FailureResult.Unreadable
        val attempts = entry.attempts + 1
        if (attempts >= MAX_ATTEMPTS) {
            delete(file)
            return FailureResult.Discarded
        }
        val next = now + backoffMs(attempts)
        val updated = entry.copy(attempts = attempts, nextAttemptAt = next)
        val ok = try {
            writeAtomically(file!!, encode(updated))
        } catch (t: Throwable) {
            false
        }
        if (!ok) {
            // 写不回去就只推队尾：宁可少记一次次数，也不要把这条弄丢
            touch(file)
        }
        return FailureResult.Retry(attempts, next)
    }

    /** 第 [attempts] 次失败后要等多久（指数退避，带上限）。 */
    fun backoffMs(attempts: Int): Long {
        val shift = (attempts - 1).coerceIn(0, 16)
        return min(BASE_BACKOFF_MS * (1L shl shift), MAX_BACKOFF_MS)
    }

    /** 清空整个队列（含正在上传的 `.inflight` 与残留 `.tmp`），返回删掉的条数。撤回授权时调。 */
    fun clear(dir: File?): Int {
        if (dir == null) return 0
        val all = try {
            dir.listFiles()
        } catch (t: Throwable) {
            null
        } ?: return 0
        var removed = 0
        for (f in all) {
            if (!f.isFile) continue
            if (delete(f)) removed++
        }
        return removed
    }

    private fun encode(entry: Entry): String = JSONObject()
        .put("kind", entry.kind)
        .put("key", entry.key)
        .put("payload", entry.payload)
        .put("attempts", entry.attempts)
        .put("nextAttemptAt", entry.nextAttemptAt)
        .put("createdAt", entry.createdAt)
        .toString()

    /** 先写 `.tmp` 再改名：同分区 rename 是原子的，写到一半断电不会留下半截信封。 */
    private fun writeAtomically(file: File, text: String): Boolean {
        val tmp = File(file.parentFile, file.name + TMP_SUFFIX)
        return try {
            tmp.writeText(text, Charsets.UTF_8)
            if (tmp.renameTo(file)) {
                true
            } else {
                // 有些文件系统不让改名覆盖已存在的文件：退回直接写（可能不原子，但总比丢掉强）
                tmp.delete()
                file.writeText(text, Charsets.UTF_8)
                true
            }
        } catch (t: Throwable) {
            tmp.delete()
            false
        }
    }

    /** 文件名 = 毫秒时间戳 + 随机后缀：时间戳让人肉一眼看出先后，随机后缀防同一毫秒撞名。 */
    private fun newName(): String =
        System.currentTimeMillis().toString() + "-" +
            Random.nextInt(0x10000).toString(16).padStart(4, '0') + SUFFIX
}
