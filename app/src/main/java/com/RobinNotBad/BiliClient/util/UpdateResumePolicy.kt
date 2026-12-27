package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.service.download.LegacyMediaDownload
import com.RobinNotBad.BiliClient.service.download.SegmentDownloadPolicy
import org.json.JSONException
import org.json.JSONObject

/** 更新包只允许续传连续前缀，不能复用其他版本、其他地址或无法逐字节匹配的残片。 */
internal object UpdateResumePolicy {
    data class Metadata(val url: String, val versionName: String, val etag: String, val totalBytes: Long)
    data class Plan(val start: Long, val total: Long, val etag: String?)

    fun strongEtag(value: String?): String? = LegacyMediaDownload.strongEtag(value?.trim())

    fun encode(metadata: Metadata): String = JSONObject()
        .put("url", metadata.url)
        .put("version_name", metadata.versionName)
        .put("etag", metadata.etag)
        .put("total_bytes", metadata.totalBytes)
        .toString()

    fun decode(raw: String): Metadata? {
        val json = try {
            JSONObject(raw)
        } catch (_: JSONException) {
            return null
        }
        val url = json.opt("url") as? String ?: return null
        val version = json.opt("version_name") as? String ?: return null
        val etag = strongEtag(json.opt("etag") as? String) ?: return null
        val total = when (val value = json.opt("total_bytes")) {
            is Long -> value
            is Int -> value.toLong()
            else -> return null
        }
        if (url.isBlank() || total <= 0L) return null
        return Metadata(url, version, etag, total)
    }

    fun canResume(metadata: Metadata, url: String, versionName: String, offset: Long): Boolean =
        url.isNotBlank() && metadata.url == url && metadata.versionName == versionName &&
            offset > 0 && offset < metadata.totalBytes && strongEtag(metadata.etag) == metadata.etag

    /** 200 表示从零写入；206 必须覆盖剩余全部字节。无法安全使用时返回 null。 */
    fun plan(
        code: Int, contentRange: String?, contentLength: Long, etag: String?,
        offset: Long, metadata: Metadata?
    ): Plan? {
        if (contentLength < -1 || contentLength == 0L) return null
        val validator = strongEtag(etag)
        if (code == 200) return Plan(0, contentLength, validator)
        if (code != 206 || metadata == null || validator != metadata.etag || offset <= 0) return null
        val total = metadata.totalBytes
        // 分片工具允许总长为 *，但安装包必须与旁车中的已知总长一致。
        if (total <= offset || contentRange?.trim()?.substringAfterLast('/')?.toLongOrNull() != total ||
            !SegmentDownloadPolicy.matches(contentRange, offset, total - 1, total, contentLength)
        ) return null
        return Plan(offset, total, validator)
    }
}
