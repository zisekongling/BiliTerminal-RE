package com.RobinNotBad.BiliClient.service.download

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class DownloadSingleFallbackTest {
    @Test fun 降级丢弃预分配文件随后两次断线都接着正确前缀() {
        val media = ByteArray(65536) { ((it * 17 + 31) % 251).toByte() }
        val file = File.createTempFile("fallback", ".tmp")
        val tag = "test-tag"
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val pool = Executors.newSingleThreadExecutor()
        try {
            RandomAccessFile(file, "rw").use { it.setLength(media.size.toLong()); it.seek(50000); it.write(42) }
            val seen = pool.submit(Callable {
                val ranges = mutableListOf<String>()
                for (limit in listOf(12000, 14000, media.size)) server.accept().use { socket ->
                    socket.soTimeout = 3000
                    val reader = socket.getInputStream().bufferedReader()
                    val headers = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                    val range = headers.first { it.startsWith("Range:", true) }.substringAfter(':').trim()
                    ranges += range
                    val start = range.substringAfter('=').substringBefore('-').toInt()
                    val remaining = media.size - start
                    val out = socket.getOutputStream()
                    out.write(("HTTP/1.1 206 Partial Content\r\nConnection: close\r\n" +
                        "Content-Length: $remaining\r\nContent-Range: bytes $start-${media.lastIndex}/${media.size}\r\n\r\n").toByteArray())
                    out.write(media, start, minOf(limit, remaining)); out.flush()
                }
                ranges
            })
            // 故意给整长稀疏文件配一份看似完整的旧单流存档：从分片降级首轮也绝不能信。
            var saved = DownloadResumePolicy.Record(tag, media.size.toLong())
            val attempts = DownloadResumePolicy.SingleAttempts(true)
            for (i in 0..2) {
                val plan = attempts.plan(saved, tag, file.length())
                assertEquals(if (i == 0) DownloadResumePolicy.Action.FRESH else DownloadResumePolicy.Action.APPEND, plan.action)
                val offset = plan.offset
                if (i == 0) FileOutputStream(file).use { }
                val conn = URL("http://127.0.0.1:${server.localPort}/test.m4a")
                    .openConnection(Proxy.NO_PROXY) as HttpURLConnection
                try {
                    conn.connectTimeout = 3000; conn.readTimeout = 3000
                    conn.setRequestProperty("Range", DownloadRangeSpec.headerFor(offset, media.size.toLong()))
                    assertEquals(206, conn.responseCode)
                    val length = conn.contentLength.toLong()
                    if (offset > 0) assertTrue(DownloadResumePolicy.canAppend(conn.responseCode, saved.total,
                        media.size.toLong(), offset, media.size.toLong(), conn.getHeaderField("Content-Range"), length))
                    saved = DownloadResumePolicy.Record(tag, media.size.toLong())
                    val result = conn.inputStream.use { input -> FileOutputStream(file, offset > 0).use { out ->
                        DownloadStreamTransfer.copy(input, out, saved.total, { true }, { false }, offset) { _, _ -> }
                    } }
                    assertEquals(if (i == 2) DownloadPathSpec.NORMAL else DownloadPathSpec.ERR_NETWORK, result.code)
                } finally { conn.disconnect() }
            }
            assertEquals(listOf("bytes=0-65535","bytes=12000-65535","bytes=26000-65535"), seen.get(4, TimeUnit.SECONDS))
            assertArrayEquals(media, file.readBytes())
        } finally { server.close(); pool.shutdownNow(); file.delete() }
    }

    @Test fun 总长变更或错误的区间不能拼接() {
        fun check(status: Int = 206, saved: Long = 100L, probe: Long = 100L, total: Long = 100L,
                  range: String = "bytes 40-99/100", length: Long = 60) =
            DownloadResumePolicy.canAppend(status, saved, probe, 40L, total, range, length)
        assertTrue(check())
        assertFalse(check(status = 200))
        assertFalse(check(saved = 101))
        assertFalse(check(probe = 101))
        assertFalse(check(range = "bytes 39-98/100"))
        assertFalse(check(length = 59))
        val attempts = DownloadResumePolicy.SingleAttempts(false)
        assertEquals(DownloadResumePolicy.Action.FRESH, attempts.plan(DownloadResumePolicy.Record("old", 100), "new", 40).action)
        assertEquals(DownloadResumePolicy.Action.FRESH, attempts.plan(DownloadResumePolicy.Record("old", 100), null, 40).action)
    }
}
