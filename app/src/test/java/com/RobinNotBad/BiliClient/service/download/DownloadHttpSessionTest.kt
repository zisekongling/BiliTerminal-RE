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

    @Test fun followsCdnRedirectStripsCredentialsAndPreservesRange() {
        val seen = ArrayList<okhttp3.Request>()
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .addInterceptor { chain -> DownloadHttpSession.followDownloadRedirects(chain) }
            .addInterceptor { chain ->
                val req = chain.request()
                seen.add(req)
                if (req.url().host() == "upos.bilivideo.com") {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "https://edge.bilivideo.cn/chunk.m4s?token=ok")
                        .body(ResponseBody.create(null, ByteArray(0)))
                        .build()
                } else {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(206)
                        .message("Partial Content")
                        .header("Content-Range", "bytes 10-19/20")
                        .body(ResponseBody.create(null, ByteArray(10)))
                        .build()
                }
            }
            .build()

        val request = okhttp3.Request.Builder()
            .url("https://upos.bilivideo.com/chunk.m4s")
            .header("Range", "bytes=10-19")
            .header("Cookie", "SESSDATA=secret")
            .header("Authorization", "Bearer secret")
            .build()
        client.newCall(request).execute().use { res ->
            assertEquals(206, res.code())
        }
        assertEquals(2, seen.size)
        assertEquals("edge.bilivideo.cn", seen[1].url().host())
        assertEquals("bytes=10-19", seen[1].header("Range"))
        assertEquals(null, seen[1].header("Cookie"))
        assertEquals(null, seen[1].header("Authorization"))
    }

    @Test fun refusesHttpsToHttpDowngradeRedirect() {
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .addInterceptor { chain -> DownloadHttpSession.followDownloadRedirects(chain) }
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", "http://insecure.bilivideo.cn/chunk.m4s")
                    .body(ResponseBody.create(null, ByteArray(0)))
                    .build()
            }
            .build()

        val request = okhttp3.Request.Builder().url("https://upos.bilivideo.com/chunk.m4s").build()
        client.newCall(request).execute().use { res ->
            assertEquals(302, res.code())
        }
    }
}
