package com.RobinNotBad.BiliClient.player

import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class DashOwnedPoolCloseTest {
    @Test fun closingDefaultSessionRetiresIdleKeepAliveSocket() {
        ServerSocket(0, 2, InetAddress.getByName("127.0.0.1")).use { origin ->
            origin.soTimeout = 5000
            val peerResult = FutureTask(Callable {
                origin.accept().use { peer ->
                    peer.soTimeout = 1500
                    val lines = peer.getInputStream().bufferedReader()
                    while (!lines.readLine().isNullOrEmpty()) { }
                    peer.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 1\r\n\r\nX".toByteArray())
                    try {
                        peer.getInputStream().read()
                    } catch (_: java.net.SocketTimeoutException) {
                        // 共享连接池（6f3eef5）不会随单个会话关闭而 evictAll()
                        Int.MIN_VALUE
                    }
                }
            })
            Thread(peerResult, "dash-owned-fixture").apply { isDaemon = true }.start()
            // Android blocks direct HTTP to arbitrary hosts including localhost. Send an allowed
            // synthetic URL to the fixture via an explicit HTTP proxy, with no DNS or Internet IO.
            val endpoint = "http://fixture.afdiancdn.com/fixture"
            val previous = ProxySelector.getDefault()
            val loopback = Proxy(Proxy.Type.HTTP, InetSocketAddress(origin.inetAddress, origin.localPort))
            val proxy = try {
                ProxySelector.setDefault(object : ProxySelector() {
                    override fun select(uri: URI) = if (uri.host == "fixture.afdiancdn.com")
                        listOf(loopback) else previous?.select(uri) ?: listOf(Proxy.NO_PROXY)
                    override fun connectFailed(uri: URI, address: SocketAddress, failure: IOException) {}
                })
                // OkHttp snapshots the selector when the client is constructed.
                DashPlaybackProxy(listOf(endpoint), emptyList(), 0, null, muxed = true)
            } finally {
                ProxySelector.setDefault(previous)
            }
            val closedUrl: URL
            proxy.use { p ->
                closedUrl = URL(p.url())
                Socket(closedUrl.host, closedUrl.port).use { local ->
                    local.soTimeout = 5000
                    local.getOutputStream().write("GET ${closedUrl.file} HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
                    val response = local.getInputStream().readBytes().toString(Charsets.US_ASCII)
                    assertTrue(response.startsWith("HTTP/1.1 200"))
                    assertTrue(response.endsWith("\r\n\r\nX"))
                }
                assertFalse(peerResult.isDone)
            }
            // 默认会话关闭后必须同步停止监听端口，同时保留共享连接池里的空闲 keep-alive 连接。
            try {
                Socket(closedUrl.host, closedUrl.port).close()
                fail("proxy listener should be closed synchronously")
            } catch (_: IOException) {
                // expected
            }
            assertEquals(Int.MIN_VALUE, peerResult.get(4, TimeUnit.SECONDS))
        }
    }
}
