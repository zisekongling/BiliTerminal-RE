package com.RobinNotBad.BiliClient.player

import okhttp3.HttpUrl

/**
 * 把 HLS 播放列表里的媒体地址改成回环代理地址。
 *
 * 只改 URI，不改标签、顺序和换行；每个 URI 都先按播放列表的最终地址解析成绝对地址，
 * 再交给 [resourceName] 登记。这样嵌套 m3u8、分片、密钥、init map、PART 等都能走同一条代理链路。
 */
internal object HlsPlaylistRewriter {
    private val URI_ATTRIBUTE = Regex("URI=\"([^\"]*)\"")

    fun rewrite(
        text: String,
        baseUrl: HttpUrl,
        localBase: String,
        resourceName: (HttpUrl) -> String
    ): String {
        val out = StringBuilder(text.length + 64)
        var start = 0
        while (start < text.length) {
            val lf = text.indexOf('\n', start)
            val end = if (lf < 0) text.length else lf
            var line = text.substring(start, end)
            val hasCr = line.endsWith('\r')
            if (hasCr) line = line.substring(0, line.length - 1)
            out.append(rewriteLine(line, baseUrl, localBase, resourceName))
            if (hasCr) out.append('\r')
            if (lf >= 0) out.append('\n')
            if (lf < 0) break
            start = lf + 1
        }
        return out.toString()
    }

    private fun rewriteLine(
        line: String,
        baseUrl: HttpUrl,
        localBase: String,
        resourceName: (HttpUrl) -> String
    ): String {
        if (line.isBlank()) return line
        if (line.startsWith("#")) {
            if (!line.contains("URI=\"")) return line
            return URI_ATTRIBUTE.replace(line) { match ->
                val raw = match.groupValues[1]
                val local = localUri(raw, baseUrl, localBase, resourceName)
                if (local == null) match.value else "URI=\"$local\""
            }
        }
        return localUri(line.trim(), baseUrl, localBase, resourceName) ?: line
    }

    private fun localUri(
        raw: String,
        baseUrl: HttpUrl,
        localBase: String,
        resourceName: (HttpUrl) -> String
    ): String? {
        if (raw.isBlank()) return null
        val resolved = baseUrl.resolve(raw) ?: return null
        if (resolved.scheme() != "http" && resolved.scheme() != "https") return null
        return localBase + resourceName(resolved)
    }
}
