package com.RobinNotBad.BiliClient.util

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.CancellationException

/** 仅负责更新包的传输和断点。返回完整文件后，调用方才可以报完成、验签和另存。 */
internal object UpdateApkTransfer {
    class Incomplete(val actual: Long, val expected: Long) : IOException()

    fun metadataFile(file: File) = File(file.parentFile, "${file.name}.resume")

    fun download(
        client: OkHttpClient,
        url: String,
        versionName: String,
        file: File,
        canceled: () -> Boolean,
        progress: (Long, Long) -> Unit
    ): File {
        val sidecar = metadataFile(file)
        val size = file.length()
        var resume = if (size > 0 && sidecar.isFile) {
            try {
                UpdateResumePolicy.decode(sidecar.readText())?.takeIf {
                    UpdateResumePolicy.canResume(it, url, versionName, size)
                }
            } catch (_: IOException) {
                null
            }
        } else null

        // 只在响应不可用时重试一次。忽略 Range 的 200 已有完整正文，直接用它覆盖。
        var retried = false
        while (true) {
            if (canceled()) throw CancellationException()
            val request = Request.Builder().url(url).header("Accept-Encoding", "identity")
            if (resume != null) {
                request.header("Range", "bytes=$size-").header("If-Range", resume.etag)
            }
            client.newCall(request.build()).execute().use { response ->
                val body = response.body()
                val plan = UpdateResumePolicy.plan(
                    response.code(), response.header("Content-Range"), body?.contentLength() ?: -1L,
                    response.header("ETag"), if (resume == null) 0L else size, resume
                )
                if (body == null || plan == null || (plan.start > 0 && file.length() != plan.start)) {
                    if (retried) throw IOException("HTTP ${response.code()}")
                    return@use
                }
                if (canceled()) throw CancellationException()
                // 截断前先作废旧标记；截断后才允许新标记指向这份文件。
                if (plan.start == 0L && sidecar.exists() && !sidecar.delete()) throw IOException(sidecar.name)
                FileOutputStream(file, plan.start > 0).use { out ->
                    if (plan.start == 0L && plan.total > 0 && plan.etag != null) {
                        val metadata = UpdateResumePolicy.Metadata(url, versionName, plan.etag, plan.total)
                        try {
                            sidecar.writeText(UpdateResumePolicy.encode(metadata))
                        } catch (_: IOException) {
                            // 旁车不可写时仍可完成本次下载；下一次没有可用记录就从头请求。
                            sidecar.delete()
                        }
                    }
                    copy(body, out, plan, canceled, progress)
                }
                val actual = file.length()
                if (actual == 0L || (plan.total > 0 && actual != plan.total)) {
                    throw Incomplete(actual, plan.total)
                }
                sidecar.delete()
                return file
            }
            resume = null
            retried = true
        }
    }

    private fun copy(
        body: ResponseBody,
        out: FileOutputStream,
        plan: UpdateResumePolicy.Plan,
        canceled: () -> Boolean,
        progress: (Long, Long) -> Unit
    ) {
        val input = body.byteStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var position = plan.start
        var lastReport = System.currentTimeMillis()
        while (true) {
            if (canceled()) throw CancellationException()
            val count = input.read(buffer)
            if (canceled()) throw CancellationException()
            if (count < 0) break
            if (plan.total > 0 && count > plan.total - position) {
                throw Incomplete(position + count, plan.total)
            }
            out.write(buffer, 0, count)
            position += count
            val now = System.currentTimeMillis()
            if (now - lastReport >= 200 && position != plan.total) {
                progress(position, plan.total.coerceAtLeast(0L))
                lastReport = now
            }
        }
        if (plan.total > 0 && position != plan.total) throw Incomplete(position, plan.total)
    }
}
