package com.RobinNotBad.BiliClient.util.patch

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.Deflater

/**
 * [ApkPatch]（增量补丁应用器）的纯 JVM 单测。
 *
 * 这里不依赖 CI 产出的真补丁，而是在测试里手搓 APKDP1 字节（格式见
 * .github/scripts/make_delta_patch.py），用它钉住四件会静默出事的地方：
 * 1. COPY + RAW + 尾部能原样拼回新包；
 * 2. REBUILD 段的差分指令（从旧内容取 / 字面量）拼得对；
 * 3. 基座不是这一版时必须当场拒绝，不能拼出一个「能装但内容错了」的包；
 * 4. 任何失败都不许把半成品留在磁盘上（调用方靠「有没有产物」决定退回整包）。
 */
class ApkPatchTest {

    // 必须用 @get:Rule：Kotlin 的 @Rule 默认加在属性上，JUnit 只认 getter；
    // 再叠一个 @JvmField 会把 getter 干掉，于是报「the temporary folder has not yet been created」。
    @get:Rule
    val tmp = TemporaryFolder()

    // ==================== 手搓补丁 ====================

    /**
     * APKDP1 写入端（只够测试用）。
     *
     * [declaredNewSha] 可以改，用来模拟「补丁头里记的新包哈希与真实产出不符」——
     * 这是应用器的最后一道防线，必须被触发。
     */
    private class PatchWriter(private val old: ByteArray, private val new: ByteArray) {
        var declaredNewSha: ByteArray = sha256(new)

        private val segs = ByteArrayOutputStream()
        private var segCount = 0
        private var tailRaw: ByteArray = ByteArray(0)

        fun copy(oldOffset: Int, len: Int): PatchWriter {
            segs.u8(0)
            segs.u64(oldOffset.toLong())
            segs.u64(len.toLong())
            segCount++
            return this
        }

        fun raw(data: ByteArray): PatchWriter {
            val def = deflate(data)
            segs.u8(2)
            segs.u32(data.size)
            segs.u32(def.size)
            segs.u32(0) // 保留位，CI 侧恒为 0
            segs.write(def)
            segCount++
            return this
        }

        /**
         * REBUILD 段。[ops] 是差分指令流：0 + u64 旧内容偏移 + u32 长度 表示从旧条目取，
         * 1 + u32 长度 + 原始字节 是字面量。这里直接给明文（method=0），
         * 免得测试自己去猜打包机用的压缩级别。
         */
        fun rebuild(
            header: ByteArray,
            ops: ByteArray,
            newContent: ByteArray,
            oldRange: IntRange? = null,
        ): PatchWriter {
            val opsDef = deflate(ops)
            segs.u8(1)
            segs.u16(header.size)
            segs.write(header)
            segs.u8(0) // method：0 = 明文（不压缩）
            segs.u8(0) // level：明文时无意义
            if (oldRange == null) {
                segs.u8(0) // hasOld：ops 里不引用旧内容时不必带
            } else {
                // ops 里只要有一条「从旧条目取」，hasOld 就必须是 1 并给出旧条目在旧包里的位置，
                // 否则应用器只能报「该条目没有旧内容」——真实补丁里这一段指向旧包的压缩数据。
                val len = (oldRange.last - oldRange.first + 1).toLong()
                segs.u8(1)
                segs.u8(0) // 旧条目按明文读（测试里不压缩）
                segs.u64(oldRange.first.toLong())
                segs.u64(len) // 旧数据（压缩形态）长度
                segs.u64(len) // 旧内容解压后长度
            }
            segs.u64(newContent.size.toLong())
            segs.u32(ops.size)
            segs.u32(opsDef.size)
            segs.write(opsDef)
            segCount++
            return this
        }

        fun tail(bytes: ByteArray): PatchWriter {
            tailRaw = bytes
            return this
        }

        fun build(): ByteArray {
            val tailDef = deflate(tailRaw)
            val out = ByteArrayOutputStream()
            out.write("APKDP1".toByteArray(Charsets.US_ASCII))
            out.u32(1)
            out.u64(old.size.toLong())
            out.write(sha256(old))
            out.u64(new.size.toLong())
            out.write(declaredNewSha)
            out.u32(segCount)
            out.write(segs.toByteArray())
            out.u32(tailRaw.size)
            out.u32(tailDef.size)
            out.write(tailDef)
            return out.toByteArray()
        }
    }

    private fun file(name: String, bytes: ByteArray): File =
        tmp.newFile(name).apply { writeBytes(bytes) }

    // ==================== 正常路径 ====================

    @Test
    fun apply_copyRawAndTail_rebuildsPackage() {
        val old = ByteArray(256) { (it * 7).toByte() }
        val copied = old.copyOfRange(0, 160)
        val rawPart = "这一段是新增内容，旧包里没有".toByteArray(Charsets.UTF_8)
        val tailPart = "TAIL:签名块+中央目录+EOCD".toByteArray(Charsets.UTF_8)
        val new = copied + rawPart + tailPart

        val patch = PatchWriter(old, new).copy(0, 160).raw(rawPart).tail(tailPart).build()
        val outFile = File(tmp.root, "out.apk")

        val stats = ApkPatch.apply(file("old.apk", old), file("p.bin", patch), outFile)

        assertArrayEquals("重组产物的字节必须与 CI 侧新包一致", new, outFile.readBytes())
        assertEquals(1, stats.copySegments)
        assertEquals(1, stats.rawSegments)
        assertEquals(new.size.toLong(), stats.bytesWritten)
    }

    @Test
    fun apply_rebuildSegment_splicesOps() {
        val old = ByteArray(64) { it.toByte() }
        // REBUILD 段的产出：字面量 REB + 旧内容 64 字节 + 字面量 UILT
        val literal1 = "REB".toByteArray(Charsets.US_ASCII)
        val literal2 = "UILT".toByteArray(Charsets.US_ASCII)
        val rebuilt = literal1 + old + literal2

        val ops = ByteArrayOutputStream().apply {
            u8(1); u32(literal1.size); write(literal1)
            u8(0); u64(0L); u32(old.size)
            u8(1); u32(literal2.size); write(literal2)
        }.toByteArray()

        val header = byteArrayOf(1, 2, 3, 4) // 伪造的 zip 本地文件头
        val tailPart = "TAIL".toByteArray(Charsets.US_ASCII)
        // 整包 = 本地文件头 + 条目数据 + 尾巴，补丁头里的 newSize/newSha256 记的是这整个东西
        val new = header + rebuilt + tailPart

        val patch = PatchWriter(old, new)
            .rebuild(header, ops, rebuilt, 0 until old.size)
            .tail(tailPart)
            .build()
        val outFile = File(tmp.root, "out.apk")

        val stats = ApkPatch.apply(file("old.apk", old), file("p.bin", patch), outFile)

        assertArrayEquals("zip 头必须原样写回，否则条目偏移全错", header, outFile.readBytes().copyOfRange(0, 4))
        assertArrayEquals(new, outFile.readBytes())
        assertEquals(1, stats.rebuildSegments)
    }

    // ==================== 拒绝路径 ====================

    @Test
    fun apply_rejectsWrongMagic() {
        val patch = PatchWriter(ByteArray(8), ByteArray(8)).build()
        patch[0] = 'X'.code.toByte()
        val outFile = File(tmp.root, "out.apk")
        try {
            ApkPatch.apply(file("old.apk", ByteArray(8)), file("p.bin", patch), outFile)
            fail("magic 不符必须抛异常")
        } catch (e: IOException) {
            assertTrue("错误文案要能看出是格式问题：" + e.message, e.message!!.contains("magic"))
        }
        assertFalse("失败后不许留下半成品", outFile.exists())
    }

    @Test
    fun apply_rejectsDifferentBasePackage() {
        // 补丁是给 old 产的，设备上装的是另一份字节（商店重签 / 用户装的是更老的版本）
        val old = ByteArray(128) { it.toByte() }
        val new = old + "x".toByteArray()
        val patch = PatchWriter(old, new).copy(0, 128).tail("x".toByteArray()).build()

        val other = ByteArray(128) { 0x5A }
        val outFile = File(tmp.root, "out.apk")
        try {
            ApkPatch.apply(file("other.apk", other), file("p.bin", patch), outFile)
            fail("基座不一致必须拒绝")
        } catch (e: IOException) {
            assertTrue("错误文案要能看出是基座不对：" + e.message, e.message!!.contains("基座"))
        }
        assertFalse(outFile.exists())
    }

    @Test
    fun apply_rejectsWhenRebuiltHashDiffers() {
        val old = ByteArray(32) { it.toByte() }
        val tailPart = "T".toByteArray()
        val new = old + tailPart
        val writer = PatchWriter(old, new).copy(0, 32).tail(tailPart)
        // 补丁头声称的新包哈希对不上真实产出：绝不能交给安装器
        writer.declaredNewSha = sha256("别的包".toByteArray())

        val outFile = File(tmp.root, "out.apk")
        try {
            ApkPatch.apply(file("old.apk", old), file("p.bin", writer.build()), outFile)
            fail("重组产物与补丁头的 SHA-256 不符必须拒绝")
        } catch (e: IOException) {
            assertTrue("错误文案要能看出是校验失败：" + e.message, e.message!!.contains("校验失败"))
        }
        assertFalse(outFile.exists())
    }

    // ==================== 小工具 ====================

    private companion object {
        fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)

        fun deflate(data: ByteArray): ByteArray {
            val d = Deflater(9, true)
            try {
                d.setInput(data)
                d.finish()
                val buf = ByteArrayOutputStream()
                val chunk = ByteArray(4096)
                while (!d.finished()) {
                    val n = d.deflate(chunk)
                    buf.write(chunk, 0, n)
                }
                return buf.toByteArray()
            } finally {
                d.end()
            }
        }

        fun ByteArrayOutputStream.u8(v: Int) = write(v and 0xFF)

        fun ByteArrayOutputStream.u16(v: Int) {
            u8(v)
            u8(v ushr 8)
        }

        fun ByteArrayOutputStream.u32(v: Int) {
            u8(v)
            u8(v ushr 8)
            u8(v ushr 16)
            u8(v ushr 24)
        }

        fun ByteArrayOutputStream.u64(v: Long) {
            u32((v and 0xFFFFFFFFL).toInt())
            u32((v ushr 32).toInt())
        }
    }
}
