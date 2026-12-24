package com.RobinNotBad.BiliClient.player

import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class DashSessionCloseTest {
    /** One actual loopback HTTP connection; only synthetic bytes. */
    private class Origin : Closeable {
        private val listener = ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${listener.localPort}/fixture"
        fun <T> serve(block: (Socket) -> T): FutureTask<T> = FutureTask(Callable {
            listener.soTimeout = 5000
            listener.accept().use { peer ->
                peer.soTimeout = 5000
                val lines = peer.getInputStream().bufferedReader()
                while (!lines.readLine().isNullOrEmpty()) { /* consume request */ }
                block(peer)
            }
        }).also { Thread(it, "dash-fixture").apply { isDaemon = true }.start() }
        override fun close() = listener.close()
    }

    private fun get(address: String, action: (Socket) -> Unit) {
        val u = URL(address)
        Socket(u.host, u.port).use { s ->
            s.soTimeout = 5000
            s.getOutputStream().write("GET ${u.file} HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
            val lines = s.getInputStream().bufferedReader()
            assertTrue(lines.readLine().startsWith("HTTP/1.1 200"))
            while (!lines.readLine().isNullOrEmpty()) { }
            action(s)
        }
    }

    @Test fun closeCancelsOnlyItsOwnStalledBodyNotOtherClientsRequests(): Unit = Origin().use { stalled ->
        Origin().use { unrelated ->
            // Keep one request active *before* headers on the same injected dispatcher.
            val client = OkHttpClient.Builder().readTimeout(15, TimeUnit.SECONDS).build()
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val otherServer = unrelated.serve { s ->
                entered.countDown()
                assertTrue(release.await(5, TimeUnit.SECONDS))
                s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 1\r\n\r\nY".toByteArray())
            }
            val otherCall = client.newCall(Request.Builder().url(unrelated.url).build())
            val other = FutureTask(Callable { otherCall.execute().use { it.body()!!.string() } })
            Thread(other, "dash-unrelated").apply { isDaemon = true }.start()
            try {
                assertTrue(entered.await(3, TimeUnit.SECONDS))
                val originClosed = stalled.serve { s ->
                    s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 1024\r\n\r\nX".toByteArray())
                    s.getInputStream().read()
                }
                DashPlaybackProxy(listOf(stalled.url), emptyList(), 0, null, muxed = true, client = client).use { p ->
                    get(p.url()) {
                        // Its synchronous execute() is finished, only unrelated is visible to cancelAll().
                        assertEquals(listOf(otherCall), client.dispatcher().runningCalls())
                        p.close()
                        p.close()
                        assertEquals(-1, originClosed.get(2, TimeUnit.SECONDS))
                    }
                }
                release.countDown()
                assertEquals("Y", other.get(3, TimeUnit.SECONDS))
                otherServer.get(3, TimeUnit.SECONDS)
            } finally {
                release.countDown()
                otherCall.cancel()
                client.connectionPool().evictAll()
            }
        }
    }

    @Test fun failedListenerStartClosesAlreadyBoundSocket() {
        ServerSocket(0, 2, InetAddress.getByName("127.0.0.1")).use { bound ->
            val failure = IllegalStateException("fixture: listener could not start")
            try {
                DashPlaybackProxy.startBoundListener(bound) { throw failure }
                fail("startup failure not propagated")
            } catch (actual: IllegalStateException) {
                assertSame(failure, actual)
            }
            assertTrue(bound.isClosed)
        }
    }

    @Test fun injectedIdlePoolSurvivesSessionAndReusesSameSocket(): Unit = Origin().use { origin ->
        val client = OkHttpClient()
        val fixture = origin.serve { s ->
            val out = s.getOutputStream()
            out.write("HTTP/1.1 200 OK\r\nContent-Length: 1\r\n\r\nX".toByteArray())
            val lines = s.getInputStream().bufferedReader()
            check(lines.readLine()?.startsWith("GET ") == true)
            while (!lines.readLine().isNullOrEmpty()) { }
            out.write("HTTP/1.1 200 OK\r\nContent-Length: 1\r\n\r\nY".toByteArray())
        }
        try {
            DashPlaybackProxy(listOf(origin.url), emptyList(), 0, null, muxed = true, client = client).use { p ->
                // Read through EOF so that OkHttp has returned this connection to the pool.
                assertTrue(URL(p.url()).openStream().use { it.readBytes() }.contentEquals(byteArrayOf(88)))
            }
            val request = Request.Builder().url(origin.url).build()
            client.newCall(request).execute().use { assertEquals("Y", it.body()!!.string()) }
            fixture.get(2, TimeUnit.SECONDS)
        } finally {
            client.connectionPool().evictAll()
        }
    }
}
