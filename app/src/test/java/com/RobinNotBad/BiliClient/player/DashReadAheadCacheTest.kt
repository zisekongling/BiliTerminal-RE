package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class DashReadAheadCacheTest {
    @get:Rule val folder = TemporaryFolder()

    @Test(timeout = 5000) fun wrapsAndReopensAtAbsoluteOffsets() {
        val data = ByteArray(201) { it.toByte() }
        DashReadAheadCache(folder.root, 32).use { cache ->
            for (range in listOf(1..8, 9..155, 0..54, 197..200)) {
                val out = ByteArrayOutputStream()
                val next = cache.transfer(range.first.toLong(), range.last.toLong(), data.size.toLong(), out) { from, to, sink ->
                    sink.write(data, from.toInt(), (to - from + 1).toInt())
                }
                assertEquals(range.last + 1L, next)
                assertArrayEquals(data.copyOfRange(range.first, range.last + 1), out.toByteArray())
            }
        }
        awaitCleanup()
    }

    @Test(timeout = 10000) fun prefetchesThirtyMiBEvenForAShortFragment() {
        val bytes = 30L * 1024 * 1024
        val ready = CountDownLatch(1)
        val buffer = ByteArray(32 * 1024)
        DashReadAheadCache(folder.root).use { cache ->
            val out = ByteArrayOutputStream()
            cache.transfer(0, 15, bytes * 2, out) { from, to, sink ->
                var next = from
                while (next <= to) {
                    val length = minOf(buffer.size.toLong(), to - next + 1).toInt()
                    sink.write(buffer, 0, length)
                    next += length
                }
                if (next == bytes) ready.countDown()
            }
            assertEquals(16, out.size())
            assertTrue(ready.await(5, TimeUnit.SECONDS))
        }
        awaitCleanup()
    }

    @Test(timeout = 5000) fun incompleteInputAndUnavailableFileReturnExactFallbackOffset() {
        DashReadAheadCache(folder.root, 16).use { cache ->
            val out = ByteArrayOutputStream()
            val next = cache.transfer(25, 90, 100, out) { _, _, sink ->
                sink.write(byteArrayOf(25, 26, 27))
                throw IOException("模拟断流")
            }
            assertEquals(28L, next)
            assertArrayEquals(byteArrayOf(25, 26, 27), out.toByteArray())
        }
        awaitCleanup()
        DashReadAheadCache(folder.newFile()).use { cache ->
            val next = cache.transfer(25, 90, 100, ByteArrayOutputStream()) { _, _, _ -> error("应走代理续传") }
            assertEquals(25L, next)
        }
    }

    @Test(timeout = 6000) fun closeReturnsPromptlyAndCleansUpWhileFetchIsBlocked() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val cache = DashReadAheadCache(folder.root, 64 * 1024)
        val reader = Thread({
            runCatching {
                cache.transfer(0, 1023, 1024 * 1024, ByteArrayOutputStream()) { _, _, sink ->
                    entered.countDown()
                    release.await(3, TimeUnit.SECONDS)
                    sink.write(ByteArray(1024))
                }
            }
        }, "vod-cache-test-reader").apply {
            isDaemon = true
            start()
        }
        assertTrue("预读应已进入网络读取", entered.await(2, TimeUnit.SECONDS))
        val started = System.nanoTime()
        cache.close()
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        assertTrue("关闭不应等待预读网络请求，实际 ${elapsedMs}ms", elapsedMs < 1000)
        release.countDown()
        reader.join(2000)
        assertFalse("读者应随关闭退出", reader.isAlive)
        awaitCleanup()
    }

    private fun awaitCleanup() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (folder.root.listFiles().orEmpty().isNotEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
        assertTrue("关闭后临时文件应被回收", folder.root.listFiles().orEmpty().isEmpty())
    }
}
