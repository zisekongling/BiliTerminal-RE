package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
        assertTrue(folder.root.listFiles()!!.isEmpty())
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
        DashReadAheadCache(folder.newFile()).use { cache ->
            val next = cache.transfer(25, 90, 100, ByteArrayOutputStream()) { _, _, _ -> error("应走代理续传") }
            assertEquals(25L, next)
        }
    }
}
