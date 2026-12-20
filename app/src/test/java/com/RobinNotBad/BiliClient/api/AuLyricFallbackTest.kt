package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.player.audio.AudioLyricParser
import okhttp3.CookieJar
import okhttp3.MediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

/** 播放器使用的 AU 歌词入口，同时覆盖歌曲详情解析和无账号 CDN 请求。 */
class AuLyricFallbackTest {
    private val sid = 42L
    private val link = "http://i0.hdslb.com/bfs/music/example.lrc"
    private val lrc = "[00:01.25]一行歌词\n[00:02.00]下一行"

    private fun song(id: Long = sid, url: Any = link) =
        JSONObject().put("code", 0).put("data", JSONObject().put("id", id).put("lyric", url))

    private fun primary(data: Any?) = JSONObject().put("code", 0).put("data", data)

    private fun load(
        getPrimary: () -> JSONObject,
        getInfo: () -> JSONObject = { song() },
        getFile: (String) -> String = { lrc },
    ): String = resolve(getPrimary, getInfo, getFile).text

    private fun resolve(
        getPrimary: () -> JSONObject,
        getInfo: () -> JSONObject = { song() },
        getFile: (String) -> String = { lrc },
    ): AudioApi.ParsedLyric = AudioApi.resolveLyric(sid, { url ->
        when (url) {
            "https://www.bilibili.com/audio/music-service-c/web/song/lyric?sid=42" -> getPrimary()
            "https://www.bilibili.com/audio/music-service-c/web/song/info?sid=42" -> getInfo()
            else -> error("非预期 API: $url")
        }
    }, getFile)

    @Test fun inlineLyricsKeepFormattingAndSkipBothFallbackRequests() {
        val raw = "\n$lrc\n"
        assertEquals(raw, load({ primary(raw) }, { error("不该请求详情") }, { error("不该请求文件") }))
    }

    @Test fun emptyMissingNullAndNonTextDataFallBackToParsableLrc() {
        listOf(null, JSONObject.NULL, "", " \n\t", JSONArray(), JSONObject(), 0).forEach { empty ->
            var files = 0
            var details = 0
            val text = load({ primary(empty) }, { details++; song() }) {
                files++
                assertEquals(link, it)
                lrc
            }
            val lines = AudioLyricParser.parseLrc(text)
            assertEquals(listOf(1250L, 2000L), lines.map { it.startMs })
            assertEquals("一行歌词", lines.first().text)
            assertEquals(1, details)
            assertEquals(1, files)
        }
    }

    @Test fun nonblankButUndisplayablePrimaryTriesSameSongAndFileOnce() {
        for (bad in listOf("[ar:歌手]\n[ti:歌曲]", "[00:01.00]   ", "[0:x]损坏的时间戳", "没有时间轴的正文")) {
            val calls = mutableListOf<String>()
            val result = resolve({ calls += "歌词"; primary(bad) }, { calls += "详情"; song() }) {
                calls += "文件"
                assertEquals(link, it)
                lrc
            }
            assertEquals(listOf("歌词", "详情", "文件"), calls)
            assertEquals(lrc, result.text)
            assertEquals(listOf(1250L, 2000L), result.lines.map { it.startMs })
        }
    }

    @Test fun mixedMetadataAndTimedLinesStayOnPrimary() {
        val raw = "[ar:歌手]\n[00:01:5][00:03]副歌"
        val result = resolve({ primary(raw) }, { error("可显示时不查详情") }, { error("不下载备用") })
        assertEquals(raw, result.text)
        assertEquals(listOf(1500L, 3000L), result.lines.map { it.startMs })
    }

    @Test fun unusablePrimaryAndUnusableOrUnavailableFallbackGiveNoLyrics() {
        val bad = "[ar:歌手]"
        assertEquals("", load({ primary(bad) }) { "[00:02.50]   " })
        assertEquals("", load({ primary(bad) }) { throw IOException("文件无法下载") })
        assertEquals("", load({ primary(bad) }, { song(sid + 1) }, { error("不能请求其他歌曲的文件") }))
    }

    @Test fun primaryBusinessTransportAndJsonErrorsAlsoUseDetails() {
        assertEquals(lrc, load({ primary("不应显示").put("code", -1) }))
        assertEquals(lrc, load({ throw IOException("主接口暂时不可用") }))
        assertEquals(lrc, load({ throw JSONException("主接口响应不是 JSON") }))
    }

    @Test fun neverDownloadsAnotherSongOrAnAbsentLink() {
        for (info in listOf(song(sid + 1), song(url = " \t "), song(url = JSONObject.NULL),
                JSONObject().put("code", 0), song().put("code", -404))) {
            assertEquals("", load({ primary(null) }, { info }, { error("不该请求文件") }))
        }
    }

    @Test fun missingLyricsStayOptionalOnFailure() {
        assertEquals("", load({ primary(null) }, { throw IOException("详情不可用") }))
        assertEquals("", load({ throw IOException("主接口失败") }) { throw IOException("备用文件也失败") })
        assertTrue(AudioLyricParser.parseLrc(load({ primary(null) }) { "  \n" }).isEmpty())
        assertTrue(AudioApi.resolveLyric(-1, { error("无效 AU 不应请求") }, { error("不应请求") }).lines.isEmpty())
    }

    private fun client(
        reply: (Request, Response.Builder) -> Response,
    ) = AuLyricCdn.anonymousBuilder().addInterceptor { chain ->
        val req = chain.request()
        reply(req, Response.Builder().request(req).message("测试").protocol(Protocol.HTTP_1_1)
            .body(ResponseBody.create(null, "")))
    }.build()

    @Test fun upgradesLegacyLinkAndFollowsAllowedRedirectWithoutCredentials() {
        val requests = mutableListOf<Request>()
        val http = client { request, reply ->
            requests += request
            if (requests.size == 1)
                reply.code(302).header("Set-Cookie", "test=private; Secure; Domain=hdslb.com")
                    .header("Location", "//i2.hdslb.com/bfs/music/final.lrc").build()
            else reply.code(200).body(ResponseBody.create(MediaType.parse("text/plain; charset=utf-8"), lrc)).build()
        }
        assertSame(CookieJar.NO_COOKIES, http.cookieJar())
        assertFalse(http.followRedirects())
        assertFalse(http.followSslRedirects())
        assertEquals(lrc, load({ primary(null) }) { AuLyricCdn.read(it, http) })
        assertEquals(listOf("https://i0.hdslb.com/bfs/music/example.lrc",
            "https://i2.hdslb.com/bfs/music/final.lrc"), requests.map { it.url().toString() })
        requests.forEach {
            assertNull(it.header("Cookie"))
            assertNull(it.header("Authorization"))
            assertNull(it.header("Proxy-Authorization"))
        }
    }

    @Test fun refusesBadMetadataBeforeMakingAnyRequest() {
        val never = client { _, _ -> error("不应发请求") }
        for (url in listOf("", "not a URL", "file:///no", "https://example.com/lrc",
                "https://hdslb.com.invalid/lrc", "https://user:pass@i0.hdslb.com/lrc",
                "http://i0.hdslb.com:9000/file", "https://i0.hdslb.com:9000/file")) {
            assertEquals(url, "", AuLyricCdn.read(url, never))
        }
    }

    @Test fun rejectsCrossSiteOrInsecureRedirectAndCapsRedirectLoops() {
        for (location in listOf("https://example.com/lrc", "http://i2.hdslb.com/lrc",
                "https://user:pass@i2.hdslb.com/lrc")) {
            var calls = 0
            val http = client { _, reply -> calls++; reply.code(302).header("Location", location).build() }
            assertEquals("", AuLyricCdn.read("//i0.hdslb.com/a", http))
            assertEquals(1, calls)
        }
        var calls = 0
        val loop = client { _, reply -> calls++; reply.code(302).header("Location", "/again").build() }
        assertEquals("", AuLyricCdn.read(link, loop))
        assertEquals(4, calls)
    }

    @Test fun failedResponseAndOversizedStreamAreNotLyrics() {
        val missing = client { _, reply -> reply.code(404).body(ResponseBody.create(null, lrc)).build() }
        assertEquals("", AuLyricCdn.read(link, missing))
        val huge = ByteArray(AuLyricCdn.MAX_BYTES + 1)
        for (advertisedSize in listOf(-1L, huge.size.toLong())) {
            val http = client { _, reply -> reply.code(200)
                .body(ResponseBody.create(null, advertisedSize, okio.Buffer().write(huge))).build() }
            assertEquals("", AuLyricCdn.read(link, http))
        }
    }
}
