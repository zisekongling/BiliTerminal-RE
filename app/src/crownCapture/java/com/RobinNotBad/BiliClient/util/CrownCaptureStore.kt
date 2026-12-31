package com.RobinNotBad.BiliClient.util

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStreamWriter
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 表冠采集助手的 JSONL 导出。
 *
 * 文件故意放在公共 Download 根目录：用户即使没有文件管理器，也可以通过系统的下载
 * 提取链路取走它；Android 10 及以上通过 MediaStore 写入，避免直接访问公共目录被分区
 * 存储拦截。每次导出都先占用一个不重复的名字，写入失败会删除半成品，调用方可以直接
 * 重试而不会覆盖旧文件。
 */
internal object CrownCaptureStore {

    // 某些 MediaProvider 会按 application/json 的 MIME 强行把 `.jsonl` 改成 `.json`；
    // 二进制 MIME 保留调用方约定的可辨识 `.jsonl` 文件名。
    private const val MIME_TYPE = "application/octet-stream"
    private const val NAME_PREFIX = "ReBili-Crown-"
    private const val FREE_NAME_PREFIX = "ReBili-Crown-Free-"
    private const val MAX_FILE_COLLISION_ATTEMPTS = 100

    private val saveLock = Any()

    /**
     * 同步把调用方提供的 UTF-8 JSONL 写入公共 Download 根目录。
     *
     * [write] 在本方法持有的写入句柄上同步执行；它抛出的异常会在清理半成品后原样抛出。
     * [free] 为自由模式单独使用 `ReBili-Crown-Free-` 前缀，避免与普通采集混淆。
     *
     * @return 实际文件名（不含目录）
     */
    fun save(
        context: Context,
        startWallMs: Long,
        free: Boolean = false,
        write: (Writer) -> Unit
    ): String = synchronized(saveLock) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(context, startWallMs, free, write)
        } else {
            saveViaPublicFile(startWallMs, free, write)
        }
    }

    /**
     * 纯 JVM 可测的文件名生成：首个候选不带碰撞后缀，后续候选从 `-1` 开始。
     * [timeZone] 只为测试固定时区；生产调用使用设备默认时区。
     */
    internal fun fileNameFor(
        startWallMs: Long,
        free: Boolean = false,
        collisionIndex: Int = 0,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        require(collisionIndex >= 0) { "collisionIndex 不能为负数" }
        val format = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).apply {
            this.timeZone = timeZone
        }
        val collisionSuffix = if (collisionIndex == 0) "" else "-$collisionIndex"
        val prefix = if (free) FREE_NAME_PREFIX else NAME_PREFIX
        return prefix + format.format(Date(startWallMs)) + collisionSuffix + ".jsonl"
    }

    @Suppress("DEPRECATION")
    private fun saveViaPublicFile(
        startWallMs: Long,
        free: Boolean,
        write: (Writer) -> Unit
    ): String {
        val directory = try {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        } catch (error: Throwable) {
            throw IOException("无法取得公共 Download 目录", error)
        }
        if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("无法创建公共 Download 目录：${directory.absolutePath}")
        }
        if (!directory.isDirectory) {
            throw IOException("公共 Download 路径不是目录：${directory.absolutePath}")
        }

        for (collisionIndex in 0 until MAX_FILE_COLLISION_ATTEMPTS) {
            val fileName = fileNameFor(startWallMs, free, collisionIndex)
            val target = File(directory, fileName)
            // createNewFile 是原子的：同名文件存在时只返回 false，绝不覆盖它。
            if (!target.createNewFile()) continue
            return try {
                FileOutputStream(target).use { output ->
                    OutputStreamWriter(output, Charsets.UTF_8).use { writer ->
                        write(writer)
                        writer.flush()
                    }
                }
                fileName
            } catch (error: Throwable) {
                deleteQuietly(target)
                throw error
            }
        }
        throw IOException("Download 中可用的表冠导出文件名已耗尽")
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveViaMediaStore(
        context: Context,
        startWallMs: Long,
        free: Boolean,
        write: (Writer) -> Unit
    ): String {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI

        val requestedName = fileNameFor(startWallMs, free)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, requestedName)
            put(MediaStore.Downloads.MIME_TYPE, MIME_TYPE)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: throw IOException("MediaStore 拒绝创建表冠导出文件：$requestedName")

        // Provider 遇到同名记录可能静默改成 `(1)`；接受这个系统决定，但必须读回实际名，
        // 这样调用方拿到的返回值与用户在 Download 里看到的名字一致。
        val actualName = try {
            queryDisplayName(resolver, uri)
                ?: throw IOException("MediaStore 未返回表冠导出文件名：$requestedName")
        } catch (error: Throwable) {
            deleteQuietly(resolver, uri)
            throw IOException("无法确认 MediaStore 实际文件名：$requestedName", error)
        }

        return try {
            resolver.openOutputStream(uri)?.let { output ->
                OutputStreamWriter(output, Charsets.UTF_8).use { writer ->
                    write(writer)
                    writer.flush()
                }
            } ?: throw IOException("MediaStore openOutputStream 返回 null：$actualName")

            val updated = resolver.update(
                uri,
                ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                },
                null,
                null
            )
            if (updated <= 0) throw IOException("MediaStore 发布表冠导出文件失败：$actualName")
            actualName
        } catch (error: Throwable) {
            deleteQuietly(resolver, uri)
            throw error
        }
    }

    private fun queryDisplayName(
        resolver: android.content.ContentResolver,
        uri: android.net.Uri
    ): String? {
        resolver.query(
            uri,
            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getString(0)
        }
        return null
    }

    private fun deleteQuietly(file: File) {
        try {
            if (file.exists() && !file.delete()) file.deleteOnExit()
        } catch (_: Throwable) {
            file.deleteOnExit()
        }
    }

    private fun deleteQuietly(
        resolver: android.content.ContentResolver,
        uri: android.net.Uri
    ) {
        try {
            resolver.delete(uri, null, null)
        } catch (_: Throwable) {
        }
    }
}
