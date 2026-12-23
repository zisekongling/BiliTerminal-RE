package com.RobinNotBad.BiliClient.util

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 登录凭据 JSON 文件的纯命名/校验与安全读写工具。
 *
 * 命名与校验函数不依赖 Android API，便于 JVM 单测直接覆盖。
 */
object CredentialFileStore {

    /** 单个凭据 JSON 文件的读取上限（防误选大文件导致 OOM）。 */
    const val MAX_IMPORT_BYTES = 256 * 1024

    private val UTF8: Charset = Charset.forName("UTF-8")

    /**
     * 生成默认导出文件名：`rebili-account-<mid>-<yyyyMMdd-HHmmss>.json`。
     * 取不到 mid 时省去 mid 段，保持文件名合法可读。
     */
    fun defaultExportFileName(mid: Long, epochMillis: Long = System.currentTimeMillis()): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(epochMillis))
        return if (mid > 0L) {
            "rebili-account-$mid-$stamp.json"
        } else {
            "rebili-account-$stamp.json"
        }
    }

    /**
     * 规范化并校验用户输入的文件名；不合法时返回 null。
     *
     * - 自动去掉首尾空白；
     * - 拒绝空串、路径分隔符、`.` / `..`、控制字符与 Windows/FAT 非法字符；
     * - 缺少 `.json` 后缀时自动补全（忽略大小写）。
     */
    fun sanitizeFileName(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") return null
        if (trimmed.contains("..")) return null
        if (trimmed.any { ch ->
                ch == '/' || ch == '\\' || ch == ':' || ch == '*' ||
                    ch == '?' || ch == '"' || ch == '<' || ch == '>' ||
                    ch == '|' || ch.code < 0x20
            }
        ) {
            return null
        }
        val normalized = if (trimmed.lowercase(Locale.ROOT).endsWith(".json")) {
            trimmed
        } else {
            "$trimmed.json"
        }
        // 只剩扩展名 ".json" 没有主文件名时也判非法
        if (normalized.length <= 5) return null
        return normalized
    }

    /**
     * 把 UTF-8 文本原子写入 `dir/fileName`：先写同目录临时文件，成功后再重命名覆盖。
     * 目标文件权限尽量收紧为仅应用可见（若文件系统支持）。
     */
    fun writeText(dir: File, fileName: String, content: String): kotlin.Result<File> = runCatching {
        val safeName = sanitizeFileName(fileName)
            ?: throw IllegalArgumentException("文件名不合法")
        if (!dir.exists() && !dir.mkdirs()) {
            throw IllegalStateException("无法创建目标目录")
        }
        if (!dir.isDirectory) {
            throw IllegalStateException("目标路径不是目录")
        }
        val target = File(dir, safeName)
        val tmp = File(dir, "$safeName.tmp")
        try {
            tmp.outputStream().use { out ->
                out.write(content.toByteArray(UTF8))
                out.flush()
            }
            if (target.exists() && !target.delete()) {
                throw IllegalStateException("无法覆盖已有文件")
            }
            if (!tmp.renameTo(target)) {
                // 部分外置存储卷对 renameTo 不友好，兜底直接写入目标文件
                target.outputStream().use { out ->
                    out.write(content.toByteArray(UTF8))
                    out.flush()
                }
                tmp.delete()
            }
            runCatching {
                target.setReadable(false, false)
                target.setWritable(false, false)
                target.setReadable(true, true)
                target.setWritable(true, true)
            }
            target
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            throw t
        }
    }

    /** 从 Uri 按 UTF-8 读取文本，带大小上限防 OOM。 */
    fun readText(context: Context, uri: Uri, maxBytes: Int = MAX_IMPORT_BYTES): kotlin.Result<String> =
        runCatching {
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("无法打开所选文件")
            stream.use { input ->
                val buffer = ByteArray(4096)
                val out = ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        throw IllegalStateException("文件过大，不是登录凭据文件")
                    }
                    out.write(buffer, 0, read)
                }
                String(out.toByteArray(), UTF8)
            }
        }
}
