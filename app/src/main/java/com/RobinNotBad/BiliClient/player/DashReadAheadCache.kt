package com.RobinNotBad.BiliClient.player

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 单路点播的磁盘环形预读。索引用文件绝对位置，窗口只覆盖已消费的旧字节。
 * 播放器的分片请求共用一个生产者，重叠请求直接走原代理，避免两个读者互相移动窗口。
 */
internal class DashReadAheadCache(
    private val directory: File,
    private val capacity: Int = PlayerBufferPolicy.VOD_READ_AHEAD_BYTES
) : Closeable {
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "ijk-vod-cache").apply { isDaemon = true }
    }
    private val reading = AtomicBoolean()
    private val lock = Object()
    private val ioLock = Any()
    private val cleaned = AtomicBoolean(false)
    private var file: RandomAccessFile? = null
    private var path: File? = null
    @Volatile private var closed = false
    private var generation = 0L
    private var first = 0L
    private var written = 0L
    private var consumed = 0L
    private var running = false

    /** 建文件与关闭都串行在 ioLock 上；只在这里短暂拿 lock 发布字段，绝不在持 lock 时做磁盘 I/O。 */
    private fun ensureFile(): RandomAccessFile? {
        synchronized(lock) {
            if (closed) return null
            file?.let { return it }
        }
        synchronized(ioLock) {
            synchronized(lock) {
                if (closed) return null
                file?.let { return it }
            }
            var opened: RandomAccessFile? = null
            var temp: File? = null
            try {
                temp = File.createTempFile("vod-", ".tmp", directory)
                opened = RandomAccessFile(temp, "rw")
                // Android 允许打开后立即取消目录项，进程意外退出也能回收。
                if (temp.delete()) temp = null
            } catch (_: IOException) {
                runCatching { opened?.close() }
                runCatching { temp?.delete() }
                return null
            }
            var accepted = false
            synchronized(lock) {
                if (!closed) {
                    file = opened
                    path = temp
                    accepted = true
                }
            }
            if (!accepted) {
                runCatching { opened?.close() }
                runCatching { temp?.delete() }
                return null
            }
            return opened
        }
    }

    /** 返回尚未写给播放器的首个位置。磁盘不可用、网络提前结束时，调用方从此处续传。 */
    fun transfer(start: Long, end: Long, total: Long, out: OutputStream,
                 fetch: (Long, Long, OutputStream) -> Unit): Long {
        if (!reading.compareAndSet(false, true)) return start
        try {
            if (ensureFile() == null) return start
            // 换代也必须与写盘串行：旧一代已经算出环内偏移的写入不能落在新窗口的数据上。
            synchronized(ioLock) {
                synchronized(lock) {
                    if (closed) return start
                    if (start !in first..written || (running && start < consumed)) {
                        generation++
                        running = false
                        first = start
                        written = start
                    }
                    consumed = start
                    if (!running && written < total) {
                        running = true
                        val token = generation
                        worker.execute { fill(token, total, fetch) }
                    }
                    lock.notifyAll()
                }
            }
            val buffer = ByteArray(32 * 1024)
            var position = start
            while (position <= end) {
                try {
                    synchronized(lock) {
                        while (!closed && running && written <= position) lock.wait()
                    }
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return position
                }
                var offset = 0L
                var size = 0
                var source: RandomAccessFile? = null
                synchronized(lock) {
                    if (closed || position >= written) return position
                    source = file ?: return position
                    offset = position % capacity
                    val available = minOf(written, end + 1) - position
                    size = minOf(buffer.size.toLong(), capacity - offset, available).toInt()
                }
                val open = source ?: return position
                val count = size
                try {
                    synchronized(ioLock) {
                        if (closed || file !== open) return position
                        open.seek(offset)
                        open.readFully(buffer, 0, count)
                    }
                } catch (_: IOException) {
                    close()
                    return position
                }
                synchronized(lock) {
                    if (closed || file !== open) return position
                    consumed = position + size
                    lock.notifyAll()
                }
                out.write(buffer, 0, count)
                position += count
            }
            return position
        } finally {
            reading.set(false)
        }
    }

    private fun fill(token: Long, total: Long, fetch: (Long, Long, OutputStream) -> Unit) {
        val sink = object : OutputStream() {
            override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)

            override fun write(bytes: ByteArray, off: Int, len: Int) {
                var copied = 0
                while (copied < len) {
                    var offset = 0L
                    var size = 0
                    synchronized(lock) {
                        while (!closed && token == generation && written - consumed >= capacity) lock.wait()
                        if (closed || token != generation) throw IOException("预读已取消")
                        offset = written % capacity
                        val free = capacity - (written - consumed)
                        if (free <= 0L) throw IOException("预读窗口已满")
                        size = minOf(len - copied, capacity - offset.toInt(), free.toInt())
                    }
                    val target = synchronized(ioLock) {
                        val open = synchronized(lock) {
                            if (closed || token != generation) throw IOException("预读已取消")
                            file ?: throw IOException("预读文件已关闭")
                        }
                        try {
                            open.seek(offset)
                            open.write(bytes, off + copied, size)
                        } catch (_: IOException) {
                            close()
                            throw IOException("预读文件写入失败")
                        }
                        open
                    }
                    synchronized(lock) {
                        if (closed || token != generation || file !== target) throw IOException("预读已取消")
                        written += size
                        first = maxOf(first, written - capacity)
                        lock.notifyAll()
                    }
                    copied += size
                }
            }
        }
        try {
            // 每次取一段有界 Range，暂停时不长期占着上游连接。
            val batch = minOf(capacity.toLong(), 2L * 1024 * 1024)
            while (true) {
                val start = synchronized(lock) {
                    while (!closed && token == generation && written < total &&
                        capacity - (written - consumed) < minOf(batch, total - written)) lock.wait()
                    if (closed || token != generation || written >= total) return
                    written
                }
                val end = minOf(total - 1, start + batch - 1)
                fetch(start, end, sink)
                synchronized(lock) {
                    if (token != generation || written <= end) return
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (_: Exception) {
            // 读者会从最后一个成功写入的位置直接续传。
        } finally {
            synchronized(lock) {
                if (token == generation) running = false
                lock.notifyAll()
            }
        }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            lock.notifyAll()
        }
        worker.shutdownNow()
        if (!cleaned.compareAndSet(false, true)) return
        // 主线程只负责置位和唤醒；已经阻塞的磁盘读/写在后台收尾，不能拖住播放器切页。
        Thread({
            synchronized(ioLock) {
                val closing: RandomAccessFile?
                val deleting: File?
                synchronized(lock) {
                    closing = file
                    deleting = path
                    file = null
                    path = null
                }
                runCatching { closing?.close() }
                runCatching { deleting?.delete() }
            }
        }, "ijk-vod-cache-close").apply { isDaemon = true }.start()
    }
}
