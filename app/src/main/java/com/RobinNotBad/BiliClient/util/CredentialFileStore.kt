package com.RobinNotBad.BiliClient.util

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.StandardCopyOption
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
        var tmp: File? = null
        try {
            val bytes = content.toByteArray(UTF8)
            // 随机临时名避免并发导出撞车，也避免被目标目录里预置的同名文件影响。
            val temp = File.createTempFile(".credential-", ".tmp", dir)
            tmp = temp
            FileOutputStream(temp).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            if (!replaceFile(temp, target)) {
                throw IOException("无法替换目标文件")
            }
            // rename 成功后临时路径已不存在，不能再按临时文件清理。
            tmp = null
            runCatching {
                target.setReadable(false, false)
                target.setWritable(false, false)
                target.setReadable(true, true)
                target.setWritable(true, true)
            }
            target
        } catch (t: Throwable) {
            tmp?.let { runCatching { it.delete() } }
            throw t
        }
    }

    /**
     * 用同目录临时文件替换目标；失败时保留旧目标不动。
     *
     * Android/Linux 的 rename 本身可原子覆盖已有文件。Windows JVM（仅本地单测）的
     * renameTo 不覆盖已有目标，此时和 Android 8+ 的兜底一样走 NIO 的原子替换。
     */
    private fun replaceFile(tmp: File, target: File): Boolean {
        if (tmp.renameTo(target)) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O || File.separatorChar == '\\') {
            return runCatching { Api26FileReplace.move(tmp, target) }.getOrDefault(false)
        }
        return false
    }

    /** 单独成类，避免 Android 8 以下加载 java.nio.file。 */
    private object Api26FileReplace {
        @RequiresApi(Build.VERSION_CODES.O)
        fun move(tmp: File, target: File): Boolean {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
            return true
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
