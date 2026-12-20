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
    private var file: RandomAccessFile? = null
    private var path: File? = null
    private var closed = false
    private var generation = 0L
    private var first = 0L
    private var written = 0L
    private var consumed = 0L
    private var running = false

    /** 返回尚未写给播放器的首个位置。磁盘不可用、网络提前结束时，调用方从此处续传。 */
    fun transfer(start: Long, end: Long, total: Long, out: OutputStream,
                 fetch: (Long, Long, OutputStream) -> Unit): Long {
        if (!reading.compareAndSet(false, true)) return start
        try {
            synchronized(lock) {
                if (closed) return start
                if (file == null) {
                    try {
                        val temp = File.createTempFile("vod-", ".tmp", directory)
                        path = temp
                        file = RandomAccessFile(temp, "rw")
                        // Android 允许打开后立即取消目录项，进程意外退出也能回收。
                        if (temp.delete()) path = null
                    } catch (_: IOException) {
                        close()
                        return start
                    }
                }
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
            val buffer = ByteArray(32 * 1024)
            var position = start
            while (position <= end) {
                val count = synchronized(lock) {
                    while (!closed && running && written == position) lock.wait()
                    if (closed || position >= written) return position
                    val offset = position % capacity
                    val available = minOf(written, end + 1) - position
                    val size = minOf(buffer.size.toLong(), capacity - offset, available).toInt()
                    try {
                        val source = file ?: return position
                        source.seek(offset)
                        source.readFully(buffer, 0, size)
                    } catch (_: IOException) {
                        close()
                        return position
                    }
                    consumed = position + size
                    lock.notifyAll()
                    size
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
                synchronized(lock) {
                    if (closed || token != generation) throw IOException("预读已取消")
                    val target = file ?: throw IOException("预读文件已关闭")
                    var copied = 0
                    while (copied < len) {
                        val offset = written % capacity
                        val size = minOf(len - copied, capacity - offset.toInt())
                        target.seek(offset)
                        target.write(bytes, off + copied, size)
                        written += size
                        copied += size
                    }
                    first = maxOf(first, written - capacity)
                    lock.notifyAll()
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
            worker.shutdownNow()
            runCatching { file?.close() }
            path?.delete()
        }
    }
}
