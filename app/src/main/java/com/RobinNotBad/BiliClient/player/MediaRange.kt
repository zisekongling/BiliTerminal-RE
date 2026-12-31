package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.util.NetWorkUtil
import okhttp3.HttpUrl
import okhttp3.Request

/** 本地播放只用单段字节范围。上游响应必须从请求的绝对偏移开始，禁止错位续传。 */
internal data class MediaRange(val start: Long, val end: Long?) {
    companion object {
        private val requestPattern = Regex("bytes=(\\d+)-(\\d*)", RegexOption.IGNORE_CASE)
        private val responsePattern = Regex("bytes (\\d+)-(\\d+)/(\\d+)", RegexOption.IGNORE_CASE)

        fun parse(value: String?): MediaRange? {
            if (value == null) return MediaRange(0, null)
            val fields = requestPattern.matchEntire(value)?.groupValues ?: return null
            val start = fields[1].toLongOrNull() ?: return null
            val end = if (fields[2].isEmpty()) null else fields[2].toLongOrNull() ?: return null
            if (end != null && end < start) return null
            return MediaRange(start, end)
        }

        fun responseTotal(value: String?, expectedStart: Long, length: Long): Long? =
            responseBounds(value, expectedStart, length)?.total

        data class ResponseBounds(val last: Long, val total: Long)

        fun responseBounds(value: String?, expectedStart: Long, length: Long): ResponseBounds? {
            val fields = responsePattern.matchEntire(value.orEmpty())?.groupValues ?: return null
            val start = fields[1].toLongOrNull() ?: return null
            val end = fields[2].toLongOrNull() ?: return null
            val total = fields[3].toLongOrNull() ?: return null
            if (start != expectedStart || end < start || end >= total) return null
            if (length >= 0L && length != end - start + 1) return null
            return ResponseBounds(end, total)
        }

        /** 慢速换线时备线必须恰好覆盖请求的整段 [expectedStart]..[expectedEnd] 且总长一致。 */
        fun covers(value: String?, expectedStart: Long, expectedEnd: Long, expectedTotal: Long): Boolean {
            val fields = responsePattern.matchEntire(value.orEmpty())?.groupValues ?: return false
            return fields[1].toLongOrNull() == expectedStart && fields[2].toLongOrNull() == expectedEnd &&
                fields[3].toLongOrNull() == expectedTotal
        }
    }
}

/** 每一跳按当前地址重新生成请求头。 */
internal fun mediaRequest(url: HttpUrl, range: String?, cookies: String?): Request {
    val builder = Request.Builder().url(url)
        .header("Accept-Encoding", "identity")
        .header("User-Agent", NetWorkUtil.USER_AGENT_WEB)
    val headers = PlayerRequestPolicy.buildHeaders(
        thirdParty = false,
        bilibiliHost = NetWorkUtil.isBilibiliHost(url.host()),
        secure = url.isHttps,
        cookies = cookies,
        thirdPartyReferer = null,
        thirdPartyUserAgent = null
    )
    for ((name, value) in headers) builder.header(name, value)
    if (range != null) builder.header("Range", range)
    return builder.build()
}
