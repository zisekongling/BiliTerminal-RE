package com.RobinNotBad.BiliClient.service.download

import java.io.ByteArrayOutputStream
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class DownloadTransferProgressGateTest {
    @Test
    fun `大文件低速连续写入时新版速度不再周期过期 且不掩盖断流`() {
        val expected = 281_265_099L
        val gate = DownloadProgressMath.TransferProgressGate(0, 10_000L)
        val old = SpeedSampler()
        val fixed = SpeedSampler()
        var time = 10_000L
        var lastOld = 0L
        var blocks = 0
        var oldExpired = 0
        val input = object : InputStream() {
            override fun read() = error("应使用批量读取")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (blocks == 30) return -1 // 模拟连接提前结束，仍须判失败
                blocks++
                time += 1_000L
                b.fill(42, off, off + len)
                return len
            }
        }
        val output = ByteArrayOutputStream()
        val result = DownloadStreamTransfer.copy(input, output, expected, { true }, { false }) { bytes, _ ->
            // 对照旧生产门槛：时钟相同、真实写入字节相同。
            if (bytes - lastOld >= expected / 1000) {
                lastOld = bytes
                old.sample(bytes, time)
            }
            if (gate.onBytesWritten(bytes, expected, time) != DownloadProgressMath.TransferProgressGate.Update.NONE) {
                fixed.sample(bytes, time)
            }
            if (blocks >= 11) {
                if (old.currentSpeed(time) == 0L) oldExpired++
                assertEquals(65_536L, fixed.currentSpeed(time))
            }
        }
        assertTrue("旧实现误以为连续下载已停", oldExpired > 0)
        assertEquals(30L * 65_536, result.downloadedBytes)
        assertEquals(DownloadPathSpec.ERR_NETWORK, result.code)
        assertEquals(result.downloadedBytes, output.size().toLong())
        assertEquals(0L, fixed.currentSpeed(time + 2_501L)) // 真停更照常归零
    }

    @Test
    fun `未知长度时间补报不增加伪进度且保留原有512KiB门槛`() {
        val gate = DownloadProgressMath.TransferProgressGate(0, 10_000L)
        var pseudoSteps = 0
        var updates = 0
        repeat(16) { n ->
            val update = gate.onBytesWritten((n + 1) * 65_536L, -1, 11_000L + n * 1_000L)
            if (update != DownloadProgressMath.TransferProgressGate.Update.NONE) updates++
            if (update == DownloadProgressMath.TransferProgressGate.Update.BYTES) pseudoSteps++
        }
        assertEquals(16, updates)
        assertEquals(2, pseudoSteps)
    }

    @Test
    fun `高速写入仍按原字节节奏 且重复字节不作时间补报`() {
        val gate = DownloadProgressMath.TransferProgressGate(0, 10_000L)
        assertEquals(DownloadProgressMath.TransferProgressGate.Update.NONE, gate.onBytesWritten(65_536, 281_265_099, 10_100))
        assertEquals(DownloadProgressMath.TransferProgressGate.Update.BYTES, gate.onBytesWritten(300_000, 281_265_099, 10_200))
        assertEquals(DownloadProgressMath.TransferProgressGate.Update.NONE, gate.onBytesWritten(300_000, 281_265_099, 15_200))
    }

    @Test
    fun `保留旧版首次上报与续传真实偏移`() {
        val legacy = DownloadProgressMath.TransferProgressGate(-1, 10_000L)
        assertEquals(DownloadProgressMath.TransferProgressGate.Update.BYTES, legacy.onBytesWritten(66_000, -1, 10_001))
        val resume = DownloadProgressMath.TransferProgressGate(10_000_000, 10_000L)
        assertEquals(DownloadProgressMath.TransferProgressGate.Update.NONE, resume.onBytesWritten(10_000_000, 281_265_099, 11_000))
        assertEquals(DownloadProgressMath.TransferProgressGate.Update.TIME_ONLY, resume.onBytesWritten(10_065_536, 281_265_099, 11_001))
    }
}
