package com.RobinNotBad.BiliClient.util

/**
 * 只看文件头判断一张表情图**是不是动图**（纯逻辑，便于 JVM 单测）。
 *
 * 为什么要自己嗅探而不是问 Glide：动图这条路刻意绕开了 Glide 的解码（见 [EmoteAnimationPolicy] 的说明），
 * 只借用它的下载缓存，所以拿不到 Glide 的 ImageHeaderParser 结论；而 ImageDecoder 虽然能直接解，
 * 但静态图也解一遍纯属浪费（一张静态表情要多读一次文件、多建一个 Drawable）。
 *
 * 只认三种容器，够覆盖 B 站表情的全部来源：
 * - GIF87a / GIF89a：整个文件就是动图；
 * - WebP：RIFF 容器里出现 ANIM 块才是动图，静态 WebP 没有；
 * - PNG：APNG 在普通 PNG 里插一个 acTL 块，没有它就是一个静态 PNG。
 */
object EmoteImageFormat {
    /** 嗅探窗口：三种容器的判定信息都在前 96 字节内（WebP 的 ANIM 块头在偏移 12 之后，APNG 的 acTL 在 IDAT 之前）。 */
    const val SNIFF_BYTES = 96

    /**
     * @param header 文件前若干字节（调用方按 [SNIFF_BYTES] 读，读不满也算）
     * @param length 实际读到的有效字节数，函数内部会再按 header.size 夹一次
     */
    @JvmStatic
    fun looksAnimated(header: ByteArray?, length: Int): Boolean {
        if (header == null || length <= 0) return false
        val len = minOf(length, header.size)
        // 三种容器的最短魔数长度不同（GIF 6 字节、PNG 8 字节、WebP 12 字节），
        // 所以最小长度放到各分支里判，这里只挡掉连 GIF 头都读不满的残片
        if (len < 6) return false

        // GIF：GIF87a / GIF89a，头三个字节是 "GIF"
        if (len >= 6 && header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte()) {
            return true
        }

        // WebP：RIFF....WEBP，且容器里有 ANIM 块（静态 WebP 只有 VP8/VP8L/VP8X 与可选 EXIF/ICCP）
        if (len >= 12
            && header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte()
            && header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte()
            && header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte()
            && header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
        ) {
            return containsAscii(header, len, "ANIM")
        }

        // PNG / APNG：PNG 魔数 + acTL 块（APNG 用它声明「这是一组动画帧」）
        if (len >= 8
            && header[0] == 0x89.toByte() && header[1] == 'P'.code.toByte()
            && header[2] == 'N'.code.toByte() && header[3] == 'G'.code.toByte()
        ) {
            return containsAscii(header, len, "acTL")
        }

        return false
    }

    /** 在 [len] 字节窗口里找一段 ASCII；调用方给的都是 4 字节的块名，线性扫足够。 */
    private fun containsAscii(header: ByteArray, len: Int, needle: String): Boolean {
        if (needle.isEmpty() || needle.length > len) return false
        val bytes = needle.toByteArray(Charsets.US_ASCII)
        var i = 0
        // 只需扫到 len - needle.length，避免越界
        while (i <= len - bytes.size) {
            var matched = true
            for (j in bytes.indices) {
                if (header[i + j] != bytes[j]) {
                    matched = false
                    break
                }
            }
            if (matched) return true
            i++
        }
        return false
    }
}
