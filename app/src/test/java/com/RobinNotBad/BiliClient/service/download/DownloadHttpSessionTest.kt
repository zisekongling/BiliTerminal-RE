package com.RobinNotBad.BiliClient.service.download

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadHttpSessionTest {
    @Test fun preservesRangeHeadersAndTotalLengthInAnOfflineResponse() {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("GET", request.method())
            assertEquals("bytes=100-299", request.header("Range"))
            assertEquals("fixture", request.header("User-Agent"))
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(206)
                .message("Partial Content")
                .header("Content-Range", "bytes 100-299/300")
                .body(ResponseBody.create(null, ByteArray(200)))
                .build()
        }.build()

        val session = DownloadHttpSession()
        session.executeGet("https://offline.invalid/media", client, arrayListOf("User-Agent", "fixture"),
            100L, 300L).use { response ->
            assertEquals(206, response.code())
            assertEquals(300L, session.contentRangeTotal(response))
        }
    }
}
