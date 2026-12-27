package com.RobinNotBad.BiliClient.util

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 本地设置 JSON 的限长读写；不使用登录凭据的文件命名/自动覆盖逻辑。 */
object SettingsTransferFiles {
    fun read(input: InputStream): String = input.use {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val count = it.read(buffer)
            if (count < 0) break
            if (count == 0) {
                val one = it.read()
                if (one < 0) break
                if (output.size() >= SettingsTransfer.MAX_IMPORT_BYTES) throw SettingsTransfer.Invalid(SettingsTransfer.Failure.FORMAT)
                output.write(one)
                continue
            }
            if (output.size() + count > SettingsTransfer.MAX_IMPORT_BYTES)
                throw SettingsTransfer.Invalid(SettingsTransfer.Failure.FORMAT)
            output.write(buffer, 0, count)
        }
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(output.toByteArray())).toString().removePrefix("\uFEFF")
    }

    /** 由系统创建唯一新文件（不覆盖旧备份）；未完成写入不报告成功并尽力删除残留。 */
    fun write(directory: File, json: String, epochMillis: Long = System.currentTimeMillis()): File {
        val bytes = json.toByteArray(Charsets.UTF_8)
        require(bytes.size <= SettingsTransfer.MAX_IMPORT_BYTES)
        require(directory.isDirectory)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(epochMillis))
        val target = File.createTempFile("rebili-settings-$stamp-", ".json", directory)
        try {
            FileOutputStream(target).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            return target
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }
}
