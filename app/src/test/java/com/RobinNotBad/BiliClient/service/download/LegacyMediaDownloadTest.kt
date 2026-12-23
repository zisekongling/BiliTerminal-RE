package com.RobinNotBad.BiliClient.service.download

import okhttp3.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LegacyMediaDownloadTest {
    @get:Rule val temp = TemporaryFolder()
    private val all = ByteArray(10000) { (it % 97).toByte() }
    private val ok = DownloadPathSpec.NORMAL
    private val incomplete = DownloadPathSpec.ERR_NETWORK
    private val etag = "\"audio-v1\""

    // 拦截器代替 CDN；走实际旧版响应写盘、断点存档及完整性校验，不要真实设备或账号。
    private fun run(file: File, tag: String?, bytes: ByteArray, code: Int = 200, length: Int = all.size,
                    marker: String? = etag, contentRange: String? = null, expectedAt: Int? = null): LegacyMediaDownload.Result {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            assertEquals(expectedAt?.let { "bytes=$it-${all.lastIndex}" }, chain.request().header("Range"))
            assertEquals(expectedAt?.let { etag }, chain.request().header("If-Range"))
            val response = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("fixture").body(ResponseBody.create(null, length.toLong(), okio.Buffer().write(bytes)))
            if (marker != null) response.header("ETag", marker)
            if (contentRange != null) response.header("Content-Range", contentRange)
            response.build()
        }.build()
        return LegacyMediaDownload.attempt(file, tag, { range, validator ->
            val request = Request.Builder().url("https://fixture.invalid/media")
            if (range != null) request.header("Range", range).header("If-Range", validator!!)
            client.newCall(request.build()).execute()
        }, { _, _ -> incomplete }, { true }, { false }, { _, _ -> })
    }

    @Test fun truncatedPrimaryContinuesAcrossTwoMirrorsAndNeverPromotesAShortFile() {
        val file = temp.newFile("audio_new.m4a")
        assertEquals(incomplete, run(file, "a", all.copyOf(1200)).code)
        assertEquals(1200L, file.length())
        assertEquals(incomplete, run(file, "a", all.copyOfRange(1200,3900), 206, 8800,
            contentRange = "bytes 1200-9999/10000", expectedAt = 1200).code)
        assertEquals(3900L, file.length())
        assertEquals(ok, run(file, "a", all.copyOfRange(3900,10000), 206, 6100,
            contentRange = "bytes 3900-9999/10000", expectedAt = 3900).code)
        assertArrayEquals(all, file.readBytes())
        assertNull(DownloadFileArtifacts.readResumeRecord(file))
    }
    @Test fun missingValidatorShorterBackupDoesNotDestroyLongerPrefix() {
        val file = temp.newFile("audio_new.m4a")
        run(file, "a", all.copyOf(7000), marker = null)
        assertEquals(incomplete, run(file, "a", all.copyOf(1500), marker = null).code)
        assertEquals(7000L, file.length())
        assertEquals(ok, run(file, "a", all, marker = null).code)
        assertArrayEquals(all, file.readBytes())
    }
    @Test fun rangeIgnoredAndDifferentBodyReplacesOldBytesRatherThanJoiningVersions() {
        val file = temp.newFile()
        run(file, "a", all.copyOf(8000))
        val changed = all.copyOf().also { it[1] = 109 }
        assertEquals(ok, run(file, "a", changed, marker = "\"audio-v2\"", expectedAt = 8000).code)
        assertArrayEquals(changed, file.readBytes())
    }
    @Test fun badPartialOrErrorCannotChangeDiskAndNextMirrorCanStillResume() {
        val f = temp.newFile()
        run(f, "a", all.copyOf(7000))
        for ((range,marker) in listOf("bytes 7001-9999/10000" to etag, "bytes 7000-9999/10001" to etag,
                "bytes 7000-9999/10000" to "\"other\"", "bytes 7000-9999/*" to etag)) {
            assertEquals(incomplete, run(f, "a", all.copyOfRange(7000,10000), 206, 3000, marker, range, 7000).code)
            assertArrayEquals(all.copyOf(7000), f.readBytes())
        }
        assertEquals(incomplete, run(f, "a", byteArrayOf(), code = 503, expectedAt = 7000).code)
        assertEquals(7000L, f.length())
    }
    @Test fun otherTrackSparseFilesAndUntaggedAttachmentsAreNotAppendable() {
        val f = temp.newFile()
        run(f, "a", all.copyOf(2500))
        assertEquals(ok, run(f, "b", all).code)
        f.writeBytes(ByteArray(all.size))
        DownloadFileArtifacts.writeResumeRecord(f, DownloadResumePolicy.Record("a", 10000, listOf(100,30)))
        assertEquals(ok, run(f, "a", all).code)
        assertArrayEquals(all, f.readBytes())
        assertEquals(incomplete, run(f, null, all.copyOf(1000)).code)
        assertFalse(f.exists())
    }
    @Test fun weakEtagsAreNeverUsedForAppendOrAsRequestHeaders() {
        for (value in listOf("W/\"abc\"", "a", "\"a\rb\"", "\"a\"b\"", "")) assertNull(LegacyMediaDownload.strongEtag(value))
        assertEquals("\"t1\"", LegacyMediaDownload.strongEtag("\"t1\""))
    }
}
