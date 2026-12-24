package com.RobinNotBad.BiliClient.util.live

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.Buffer
import java.nio.ByteBuffer
import java.util.zip.InflaterInputStream

/** WS 消息可以包含多个协议包，解压后的正文也仍是一组协议包。所有限制按本次回调共享。 */
internal object LiveDanmuFrames {
    const val LIMIT = 1024 * 1024
    private const val MAX_JSON = 64 * 1024

    fun read(bytes: ByteArray, consume: (Int, String) -> Unit) {
        if (bytes.size > LIMIT) return
        var remaining = LIMIT
        var framesLeft = 2048
        fun walk(raw: ByteArray, depth: Int) {
            val buf = ByteBuffer.wrap(raw)
            while (buf.remaining() >= 16 && --framesLeft >= 0) {
                val start = buf.position()
                val length = buf.int
                val header = buf.short.toInt() and 65535
                val version = buf.short.toInt() and 65535
                val op = buf.int
                if (header < 16 || length < header || length > raw.size - start) return
                val body = start + header
                val size = length - header
                // API 19/21 只有 Buffer.position(int): Buffer；避开新 JDK 的 ByteBuffer 协变桥。
                (buf as Buffer).position(start + length)
                when {
                    version == 2 && depth < 2 && remaining > 0 -> {
                        val output = ByteArrayOutputStream()
                        try {
                            InflaterInputStream(raw.inputStream(body, size)).use { input ->
                                val chunk = ByteArray(4096)
                                while (true) {
                                    val n = input.read(chunk)
                                    if (n < 0) break
                                    if (n > remaining) { remaining = 0; return@use }
                                    output.write(chunk, 0, n)
                                    remaining -= n
                                }
                            }
                            if (remaining > 0) walk(output.toByteArray(), depth + 1)
                        } catch (_: IOException) { /* 跳过坏压缩包，仍读取后续兄弟包。 */ }
                    }
                    version in 0..1 && op == 3 && size >= 4 -> consume(3, "")
                    version in 0..1 && (op == 5 || op == 8) && size in 1..MAX_JSON ->
                        consume(op, String(raw, body, size, Charsets.UTF_8))
                }
            }
        }
        walk(bytes, 0)
    }
}
