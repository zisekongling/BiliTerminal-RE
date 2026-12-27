package com.RobinNotBad.BiliClient.service.download

import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

/** 旧版引擎一次顺序传输：区间响应核实后才追加；整份响应绝不直接拼在断点后面。 */
internal object LegacyMediaDownload {
    data class Result(val code: Int, val downloaded: Long = 0, val expected: Long = -1)

    /** If-Range 需要强实体标记；不用弱标记或直接从磁盘读来的任意头值。 */
    fun strongEtag(value: String?): String? = value?.takeIf {
        it.length in 2..256 && it.first() == '"' && it.last() == '"' &&
            it.substring(1, it.lastIndex).all { c -> c == '!' || c in '#'..'~' }
    }

    fun attempt(file: File, tag: String?, fetch: (String?, String?) -> Response,
                onHttpError: (Int, String?) -> Int, isRunning: () -> Boolean, isPaused: () -> Boolean,
                onProgress: (Long, Long) -> Unit): Result {
        val record = if (tag != null) DownloadFileArtifacts.readResumeRecord(file) else null
        // 整长文件若未正常收尾，不在旧引擎里直接报完成；分片稀疏文件也绝不能当连续前缀。
        val offset = file.length().takeIf { record != null && record.tag == tag &&
            record.segments.isEmpty() && it > 0 && it < record.total } ?: 0L
        val validator = strongEtag(record?.etag).takeIf { offset > 0 }
        var range = validator?.let { DownloadRangeSpec.headerFor(offset, record!!.total) }
        fun fail(code: Int, size: Long = 0, total: Long = -1) =
            Result(DownloadStreamTransfer.failureCode(isRunning(), isPaused(), code), size, total)
        var response = try { fetch(range, validator) } catch (_: IOException) {
            return fail(DownloadPathSpec.ERR_NETWORK)
        }
        if (range != null && response.code() == 416) {
            response.close()
            range = null
            response = try { fetch(null, null) } catch (_: IOException) {
                return fail(DownloadPathSpec.ERR_NETWORK)
            }
        }
        response.use { res ->
            if (!res.isSuccessful) return fail(onHttpError(res.code(), res.header("Retry-After")))
            val body = res.body() ?: return fail(DownloadPathSpec.ERR_NETWORK)
            val etag = strongEtag(res.header("ETag"))
            val append = range != null && res.code() == 206 && record != null && etag == validator &&
                res.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() == record.total &&
                SegmentDownloadPolicy.matches(res.header("Content-Range"), offset, record.total - 1,
                    record.total, body.contentLength())
            if (!append && res.code() != 200) return fail(DownloadPathSpec.ERR_NETWORK)
            val expected = if (append) record!!.total else body.contentLength()
            var position = if (append) offset else 0L
            val input = body.byteStream()
            try {
                // 无强标记或服务端忽略 Range 时，完整响应从头校验。换线若断得更早，
                // 不把几十 MB 的完整前缀替换成几 KB；内容有差异就从第一块差异处重写。
                if (!append && offset > 0 && expected == record?.total) {
                    val incoming = ByteArray(16384)
                    val local = ByteArray(incoming.size)
                    RandomAccessFile(file, "rw").use { disk ->
                        while (position < offset) {
                            if (!isRunning() || isPaused()) return fail(DownloadPathSpec.ERR_NETWORK, offset, expected)
                            val count = try { input.read(incoming, 0, minOf(offset - position, incoming.size.toLong()).toInt()) }
                                catch (_: IOException) { return fail(DownloadPathSpec.ERR_NETWORK, offset, expected) }
                            if (count < 0) return fail(DownloadPathSpec.ERR_NETWORK, offset, expected)
                            if (count == 0) continue
                            disk.readFully(local, 0, count)
                            if ((0 until count).any { incoming[it] != local[it] }) {
                                DownloadFileArtifacts.clearResumeRecord(file)
                                disk.setLength(position)
                                disk.seek(position)
                                disk.write(incoming, 0, count)
                                position += count
                                break
                            }
                            position += count
                        }
                    }
                }
                if (!isRunning() || isPaused()) return fail(DownloadPathSpec.ERR_NETWORK)
                if (!append) DownloadFileArtifacts.clearResumeRecord(file)
                val copy = FileOutputStream(file, position > 0).use { out ->
                    if (tag != null && expected > 0) {
                        DownloadFileArtifacts.writeResumeRecord(file, DownloadResumePolicy.Record(tag, expected, etag = etag))
                    }
                    DownloadStreamTransfer.copy(input, out, expected, isRunning, isPaused, position) { bytes, _ ->
                        onProgress(bytes, expected)
                    }
                }
                // 关闭写入流后再清理残缺附件，避免文件仍被占用导致下次误用。
                if (copy.code != DownloadPathSpec.NORMAL) {
                    if (expected > 0 && copy.downloadedBytes >= expected) DownloadFileArtifacts.clearResumeRecord(file)
                    if (tag == null && copy.code != DownloadPathSpec.ERR_PAUSED) file.delete()
                    return Result(copy.code, copy.downloadedBytes, expected)
                }
                position = copy.downloadedBytes
            } catch (_: IOException) {
                DownloadFileArtifacts.clearResumeRecord(file)
                return fail(DownloadPathSpec.ERR_FILE)
            }
            DownloadFileArtifacts.clearResumeRecord(file)
            return Result(DownloadPathSpec.NORMAL, position, expected)
        }
    }
}
