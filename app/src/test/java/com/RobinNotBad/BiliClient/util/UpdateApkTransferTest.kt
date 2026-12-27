package com.RobinNotBad.BiliClient.util

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class UpdateApkTransferTest {
    @get:Rule val temp = TemporaryFolder()
    private val url = "https://fixture.invalid/update.apk"
    private val tag = "\"v1\""
    private val requests = mutableListOf<Request>()
    private val apk by lazy { temp.newFile("update.apk") }
    private val sidecar get() = File(apk.parentFile, "update.apk.resume")

    private fun prefix() {
        apk.writeText("0123")
        sidecar.writeText(UpdateResumePolicy.encode(UpdateResumePolicy.Metadata(url, "1", tag, 10)))
    }

    private fun reply(
        request: Request, bytes: String, range: String? = null, etag: String = tag,
        length: Long = bytes.length.toLong()
    ): Response {
        val builder = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(if (range == null) 200 else 206).message("fixture").header("ETag", etag)
            .body(ResponseBody.create(null, length, Buffer().writeUtf8(bytes)))
        if (range != null) builder.header("Content-Range", range)
        return builder.build()
    }

    private fun download(respond: (Request) -> Response): File {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests.add(chain.request())
            respond(chain.request())
        }.build()
        return UpdateApkTransfer.download(client, url, "1", apk, { false }) { _, _ -> }
    }

    @Test fun ignoredRangeUsesTheSameResponseAndTruncates() {
        prefix()
        download { reply(it, "new", etag = "W/\"v2\"") }
        assertEquals("bytes=4-", requests.single().header("Range"))
        assertEquals(tag, requests.single().header("If-Range"))
        assertEquals("new", apk.readText())
        assertFalse(sidecar.exists())
    }

    @Test fun shortBodyLeavesResumablePrefixAndUnknownLength206CompletesIt() {
        assertThrows(IOException::class.java) { download { reply(it, "0123", length = 10) } }
        assertTrue(sidecar.isFile)
        assertEquals("0123", apk.readText())
        download { reply(it, "456789", "bytes 4-9/10", length = -1) }
        assertEquals(2, requests.size)
        assertEquals("bytes=4-", requests.last().header("Range"))
        assertEquals("0123456789", apk.readText())
        assertFalse(sidecar.exists())
    }

    @Test fun malformedOrChangedPartialGetsOneFullRetry() {
        for ((range, validator) in listOf("bytes 4-7/10" to tag, "bytes 4-9/10" to "\"v2\"")) {
            prefix()
            requests.clear()
            download {
                if (requests.size == 1) reply(it, "wrong!", range, validator, -1)
                else {
                    assertEquals("0123", apk.readText())
                    assertNull(it.header("Range"))
                    assertNull(it.header("If-Range"))
                    reply(it, "replacement")
                }
            }
            assertEquals(2, requests.size)
            assertEquals("replacement", apk.readText())
        }
    }

    @Test fun shortOrExcessChunkedRangeDoesNotComplete() {
        for (bytes in listOf("45", "4567890")) {
            prefix()
            assertThrows(IOException::class.java) {
                download { reply(it, bytes, "bytes 4-9/10", length = -1) }
            }
            assertTrue(sidecar.isFile)
            assertEquals(if (bytes.length == 2) "012345" else "0123", apk.readText())
        }
    }
}
