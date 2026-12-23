package com.RobinNotBad.BiliClient.util

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * RE:哔哩终端单步凭据二维码编解码（纯 Kotlin，无 Android 依赖，兼容 minSdk 19 与 JVM 单测）。
 *
 * 编码格式：
 * - 压缩更短时：`rebili://cred/v1?z=<base64url(gzip(json))>`
 * - 否则原文：`rebili://cred/v1?p=<base64url(json)>`
 *
 * 解码同时做解压大小上限保护（64 KB），防止恶意二维码触发解压炸弹。
 */
object CredentialQrCodec {

    const val PREFIX = "rebili://cred/v1?"
    private const val PARAM_GZIP = "z="
    private const val PARAM_PLAIN = "p="

    /** 单张二维码建议承载的字符上限（超过时手表小屏难以扫出，应改用 JSON 文件导出）。 */
    const val MAX_QR_CHARS = 2200

    /** 解压后的文本上限（64 KB）。 */
    const val MAX_DECOMPRESSED_BYTES = 64 * 1024

    private val UTF8: Charset = Charset.forName("UTF-8")

    private const val B64_ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    private val B64_DECODE_TABLE: IntArray = IntArray(128) { -1 }.apply {
        for (i in B64_ALPHABET.indices) {
            this[B64_ALPHABET[i].code] = i
        }
        // 兼容标准 Base64 字符（+ /），避免用户复制转码后失败
        this['+'.code] = 62
        this['/'.code] = 63
    }

    /** 是否为本应用的单步凭据二维码内容。 */
    fun isCredentialQr(raw: String?): Boolean {
        val text = raw?.trim().orEmpty()
        return text.startsWith(PREFIX)
    }

    /** 将凭据 JSON 编码为适合二维码展示的短串；空串返回 null。 */
    fun encode(rawJson: String?): String? {
        val text = rawJson?.trim().orEmpty()
        if (text.isEmpty()) return null
        val plainBytes = text.toByteArray(UTF8)
        val plainEncoded = PREFIX + PARAM_PLAIN + encodeBase64Url(plainBytes)
        val gzipBytes = gzipCompress(plainBytes)
        val gzipEncoded = PREFIX + PARAM_GZIP + encodeBase64Url(gzipBytes)
        return if (gzipEncoded.length < plainEncoded.length) gzipEncoded else plainEncoded
    }

    /**
     * 解码单步凭据二维码；非本格式、损坏或超限时返回 null。
     */
    fun decode(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (!text.startsWith(PREFIX)) return null
        val query = text.substring(PREFIX.length)
        val isGzip: Boolean
        val payload = when {
            query.startsWith(PARAM_GZIP) -> {
                isGzip = true
                query.substring(PARAM_GZIP.length)
            }
            query.startsWith(PARAM_PLAIN) -> {
                isGzip = false
                query.substring(PARAM_PLAIN.length)
            }
            else -> return null
        }
        if (payload.isEmpty()) return null
        val decoded = decodeBase64Url(payload) ?: return null
        val bytes = if (isGzip) {
            gzipDecompress(decoded, MAX_DECOMPRESSED_BYTES) ?: return null
        } else {
            if (decoded.size > MAX_DECOMPRESSED_BYTES) return null
            decoded
        }
        return String(bytes, UTF8)
    }

    /** 兼容 API 19 与纯 JVM 的无填充 Base64URL 编码。 */
    fun encodeBase64Url(input: ByteArray): String {
        if (input.isEmpty()) return ""
        val out = StringBuilder(((input.size + 2) / 3) * 4)
        var i = 0
        while (i < input.size) {
            val b0 = input[i].toInt() and 0xFF
            val hasB1 = i + 1 < input.size
            val hasB2 = i + 2 < input.size
            val b1 = if (hasB1) input[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) input[i + 2].toInt() and 0xFF else 0
            out.append(B64_ALPHABET[b0 ushr 2])
            out.append(B64_ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            if (hasB1) {
                out.append(B64_ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
            }
            if (hasB2) {
                out.append(B64_ALPHABET[b2 and 0x3F])
            }
            i += 3
        }
        return out.toString()
    }

    /** 兼容 API 19 与纯 JVM 的 Base64URL 解码（容忍尾部 `=` 填充）。 */
    fun decodeBase64Url(input: String): ByteArray? {
        val clean = input.trim().trimEnd('=')
        if (clean.isEmpty()) return ByteArray(0)
        if (clean.length % 4 == 1) return null
        val out = ByteArrayOutputStream((clean.length * 3) / 4)
        var i = 0
        while (i < clean.length) {
            val c0 = base64Value(clean[i])
            val c1 = if (i + 1 < clean.length) base64Value(clean[i + 1]) else -1
            if (c0 < 0 || c1 < 0) return null
            out.write((c0 shl 2) or (c1 ushr 4))
            if (i + 2 < clean.length) {
                val c2 = base64Value(clean[i + 2])
                if (c2 < 0) return null
                out.write(((c1 and 0x0F) shl 4) or (c2 ushr 2))
                if (i + 3 < clean.length) {
                    val c3 = base64Value(clean[i + 3])
                    if (c3 < 0) return null
                    out.write(((c2 and 0x03) shl 6) or c3)
                }
            }
            i += 4
        }
        return out.toByteArray()
    }

    private fun base64Value(ch: Char): Int {
        val code = ch.code
        return if (code in 0..127) B64_DECODE_TABLE[code] else -1
    }

    private fun gzipCompress(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(data) }
        return out.toByteArray()
    }

    private fun gzipDecompress(data: ByteArray, maxBytes: Int): ByteArray? = try {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        GZIPInputStream(ByteArrayInputStream(data)).use { gzip ->
            while (true) {
                val read = gzip.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) return null
                out.write(buf, 0, read)
            }
        }
        out.toByteArray()
    } catch (_: Throwable) {
        null
    }
}
