package com.RobinNotBad.BiliClient.util.dlna

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** 局域网裸 HTTP 响应解析与 chunked 解码测试。 */
class LocalHttpParserTest {

    private fun bytes(text: String) = text.toByteArray(Charsets.UTF_8)

    @Test
    fun parse_simpleResponse() {
        val raw = bytes("HTTP/1.1 200 OK\r\nContent-Type: text/xml\r\nContent-Length: 5\r\n\r\nhello")
        val res = LocalHttpParser.parse(raw)
        assertNotNull(res)
        assertEquals(200, res!!.statusCode)
        assertEquals("text/xml", res.headers["CONTENT-TYPE"])
        assertEquals("hello", res.body)
    }

    @Test
    fun parse_utf8BodyWithChinese() {
        val body = "<friendlyName>客厅电视</friendlyName>"
        val raw = bytes("HTTP/1.1 200 OK\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body")
        assertEquals(body, LocalHttpParser.parse(raw)!!.body)
    }

    @Test
    fun parse_non200AndMalformed() {
        assertEquals(500, LocalHttpParser.parse(bytes("HTTP/1.1 500 Internal Server Error\r\n\r\nboom"))!!.statusCode)
        assertNull(LocalHttpParser.parse(bytes("garbage")))
    }

    @Test
    fun parse_chunkedResponse() {
        val body = "hello world"
        val raw = bytes(
            "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n" +
                "5\r\nhello\r\n6\r\n world\r\n0\r\n\r\n"
        )
        val res = LocalHttpParser.parse(raw)
        assertNotNull(res)
        assertEquals(body, res!!.body)
    }

    @Test
    fun decodeChunked_handlesExtensionsAndMalformed() {
        assertEquals(
            "abc",
            String(LocalHttpParser.decodeChunked(bytes("3;ext=1\r\nabc\r\n0\r\n\r\n"))!!)
        )
        assertNull(LocalHttpParser.decodeChunked(bytes("zz\r\nabc\r\n")))
        assertNull(LocalHttpParser.decodeChunked(bytes("10\r\nabc")))
    }
}
